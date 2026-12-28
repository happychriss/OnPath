// Map areas on demand (docs/design/web-planner.md; the app: map-cells.md, cells/CellTriggers + MapCells,
// ui/CellCard.kt CellCards.build – mirrored, web/parity.json). Where a map area (a zoom-10 cell) is not built yet, the
// page asks the doorman to build it – through the host's proxy (/maps/v1/cells/…, web/host/src/maps.js: the host adds
// the app key, the browser never holds it), polls its status every poll_s while the page is visible, shows the app's
// strip texts ("Preparing map for this area – about 6 min", rows, "2 more areas · waiting") and, when a cell is ready,
// reloads the cell sources – the files are read in place from R2 (/data/), so only its current.json appears.
// Triggers, mirrored for a desktop: a point set in the plan (T1, own cell), the position after Locate (T3), a search
// result shown (T2) and the computed route (T4, the cells the line crosses, at most 12) – only explicit needs, like the
// app. The map resting at zoom >= 10 on a spot without detailed map orders nothing (public page, A-011: idle panning
// must not build map areas); the strip then says "Overview only – set a point here to load the detailed map". Each cell
// is asked for once per page (dedupe); cells already built are never asked for. The browser sends its random id
// (X-OnPath-Browser, browserId) so the host can count new builds per browser (web/host/src/maps.js quotas).
import { tileLat, tileLon, tileX, tileY } from './geo';
import type * as maplibregl from 'maplibre-gl';
import type { Cells } from './cells';
import type { MapNotices, Notice } from './mapnotice';
import { t, tp, fill } from './i18n';
import { prefGet, prefSet } from './prefs';

export type Why = 'here' | 'planned' | 'searched';
type Reason = 'point' | 'near' | 'corridor';
type State =
  // queued: wait / retryAt = the doorman's reason a limit holds it ("hour" / "day" / "off") and when it goes on (ms) –
  // passed on to the wait window (the engine's WebWait.Area), not shown (map-hosting.md)
  | { s: 'requested' } | { s: 'queued'; eta?: number; wait?: string; retryAt?: number } | { s: 'building'; progress: number; eta?: number }
  | { s: 'ready' } | { s: 'failed'; reason: string; retry: boolean } | { s: 'offline'; message: string };
export type MapTexts = Record<string, string | { one: string | null; other: string }>;

const CELL_Z = 10;
/** A route crossing more areas than this says how many are there while the rest is built (web_maps_long_tour). */
const LONG_TOUR = 12;
/** Areas per build request (the host's MAX_IDS): a long route goes out in steps. */
const PER_CALL = 12;
const MAX_ROWS = 3; // CellCards.MAX_ROWS
const BACKOFF_S = [30, 60, 120, 300]; // server down / 5xx (the app: 1, 2, 5, 10 min – shorter while the page is open)
const BROWSER_KEY = 'onpath.browserId';

/**
 * A random id of this browser (16 random bytes, hex; kept in localStorage) – sent with map-area requests so the host
 * can limit new builds per browser and day / month. Nothing else: no position, no name, never joined with anything.
 */
export function browserId(): string {
  const have = prefGet(BROWSER_KEY); // storage blocked: a new id per page load (the per-IP limits still apply)
  if (have && /^[0-9a-f]{32}$/.test(have)) return have;
  const b = new Uint8Array(16);
  crypto.getRandomValues(b);
  const id = [...b].map((x) => x.toString(16).padStart(2, '0')).join('');
  prefSet(BROWSER_KEY, id);
  return id;
}

export const cellOf = (lat: number, lon: number) => `10-${tileX(lon, CELL_Z)}-${tileY(lat, CELL_Z)}`;
const xy = (id: string) => id.split('-').slice(1).map(Number) as [number, number];
/** The app's CellTriggers.NEAR_M: the areas within this distance of a point set come with it (reason near). */
const NEAR_M = 5_000;
/** The areas other than [lat], [lon]'s own whose edge lies within [m] metres of it (the app's MapCells.cellsAround, minus the own). */
export function neighboursOf(lat: number, lon: number, m = NEAR_M): string[] {
  const x0 = tileX(lon, CELL_Z), y0 = tileY(lat, CELL_Z), out: string[] = [];
  for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) {
    if (!dx && !dy) continue;
    const x = x0 + dx, y = y0 + dy;
    // the nearest point of the area to [lat], [lon] (the area: lon x..x+1, lat y+1..y)
    const nLon = Math.min(Math.max(lon, tileLon(x, CELL_Z)), tileLon(x + 1, CELL_Z));
    const nLat = Math.min(Math.max(lat, tileLat(y + 1, CELL_Z)), tileLat(y, CELL_Z));
    const k = 111_320, d = Math.hypot((nLat - lat) * k, (nLon - lon) * k * Math.cos((lat * Math.PI) / 180));
    if (d <= m) out.push(`10-${x}-${y}`);
  }
  return out;
}

/** Region packages (map-cells.md): z7 tiles, 8 × 8 areas each. */
const PACKAGE_SHIFT = CELL_Z - 7;
/** The app's CellMath.packagesFor: the package of each area, then the packages of its eight neighbours (an area on a
 *  package's edge brings the one across it). */
export function packagesFor(ids: string[]): string[] {
  const out = new Set<string>(), n = 2 ** CELL_Z;
  const add = (x: number, y: number) => { if (y >= 0 && y < n) out.add(`7-${((x + n) % n) >> PACKAGE_SHIFT}-${y >> PACKAGE_SHIFT}`); };
  for (const id of ids) add(...xy(id));
  for (const id of ids) { const [x, y] = xy(id); for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) add(x + dx, y + dy); }
  return [...out];
}

/** XmlStrings.format: `%N$s` / `%N$d` → the N-th argument. */
export const fmt = fill;

export class MapAreas {
  private states = new Map<string, State>();
  /** The open job (the app's CellJob): what the strip shows; later triggers join it. */
  private job: { why: Why; own: string | null; ids: string[] } | null = null;
  private hidden = false;
  /** Stopped with „Abbrechen“: a route computed again does not ask for them again (the app's CellTriggers.stopped). */
  private stopped = new Set<string>();
  /** False once the proxy says the web has no key (owner step open): nothing more is asked. */
  private available = true;
  private pollTimer = 0;
  private failures = 0;
  /** The map rests at zoom >= 10 on this area without detailed map, not asked for: "Overview only – set a point here". */
  private restAbsent: string | null = null;
  /** The host's quota for new map areas is used up (429 with a "quota" answer): said once, nothing more is asked. */
  private quota: string | null = null;
  /** …and its line: the app's maps_err_quota_day with the host's number and time (captain 2026-12-05), said in the
   *  paused window or on the map – never a window that stands at „wird vorbereitet“, never nothing (M4, live). */
  private quotaText: string | null = null;
  /** The map rests at zoom >= 10 on a spot without detailed map (what "not available on the web" refers to). */
  private centreAbsent = false;
  /** Counts the map's rests: a late answer about an earlier rest changes nothing. */
  private restCount = 0;
  private naHidden = false;
  private t: MapTexts = {};

  constructor(private map: maplibregl.Map, private cells: Cells, private api: string, texts: Promise<MapTexts>,
    private notices: MapNotices, private fetchImpl: typeof fetch = (...a) => fetch(...a)) {
    texts.then((t) => { this.t = t; this.show(); }).catch((e) => console.warn('map texts not loaded', e));
    map.on('movestart', () => { if (this.restAbsent) { this.restAbsent = null; this.show(); } });
    map.on('moveend', () => this.rested());
    map.once('idle', () => this.rested()); // the page may open on a spot without detailed map
    // … and says so at once, not only once every tile of the first view is in (map „idle“ waited for the whole overview:
    // 30 s at 8 Mbit/s on a first visit – planer-erstkontakt 2026-12-06)
    setTimeout(() => this.rested(), 0);
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && this.pending().length) this.poll(); });
  }

  private s(key: string, ...args: (string | number)[]) {
    const v = this.t[key];
    return typeof v === 'string' ? fmt(v, ...args) : t(key, ...args); // the engine's texts not there: the page's own (never a raw key)
  }
  private p(key: string, count: number, ...args: (string | number)[]) {
    const v = this.t[key];
    return v && typeof v === 'object' ? fmt((count === 1 ? v.one : null) ?? v.other, ...args) : tp(key, count, ...args);
  }

  /**
   * The text for a 429, the same as the app's CellApi.busyText (owner 2026-12-02, choices 1B / 2B / 3A): the doorman's
   * code – "ip-day" (new areas a day: the quota and the local clock time of retry_at), "queue" (build queue full), else
   * a short pause; Retry-After gives the minutes.
   */
  private busyText(b: { code?: string; error?: string; limit?: number; retry_at?: string }, retryAfterS: number | null): string {
    const minutes = Math.max(1, Math.ceil((retryAfterS ?? 60) / 60));
    const until = b.retry_at ? new Date(b.retry_at) : null;
    if (b.code === 'ip-day' && until && !isNaN(until.getTime()) && (b.limit ?? 0) > 0)
      return this.s('maps_err_quota_day', b.limit!, `${until.getHours()}:${String(until.getMinutes()).padStart(2, '0')}`);
    if (b.code === 'queue' || (!b.code && (b.error ?? '').startsWith('The map server is busy')))
      return this.p('maps_err_queue_full', minutes, minutes);
    return this.p('maps_err_pause', minutes, minutes);
  }

  /**
   * The quota's line: the app's maps_err_quota_day („Heute schon 40 neue Gebiete angefragt – mehr ab 1:00 Uhr.“) when the
   * host says how many and until when for a day's limit of this browser or connection; the limit for everyone and a month's
   * limit keep their own lines (a host without numbers too).
   */
  private quotaLine(b: { quota: string; limit?: number; period?: string; retry_at?: string }): string {
    const until = b.retry_at ? new Date(b.retry_at) : null;
    if (b.quota === 'global') return t('web_maps_quota_all');
    if (b.period === 'day' && (b.limit ?? 0) > 0 && until && !isNaN(until.getTime()))
      return this.s('maps_err_quota_day', b.limit!, `${until.getHours()}:${String(until.getMinutes()).padStart(2, '0')}`);
    return t('web_maps_quota');
  }

  /**
   * A shared plan link opened where no detailed map is built (captain 2026-12-09, owner 2026-12-06: nothing is built before
   * a tap – link previews and crawlers load such links): every wish is kept, none is sent, until the person answers the
   * question. [release] with true sends what was kept (the plan's areas), with false drops it.
   */
  private held: (() => Promise<void>)[] | null = null;
  hold() { this.held ??= []; }
  get holding() { return this.held != null; }
  async release(send: boolean) {
    const kept = this.held ?? [];
    this.held = null;
    if (send) for (const w of kept) await w();
  }

  /** T1 / T2 / T3: the area of a point set, a search result shown, the own position. */
  async wantPoint(lat: number, lon: number, why: Why) {
    if (this.held) { this.held.push(() => this.wantWithNeighbours(lat, lon, 'point', why)); return; }
    await this.wantWithNeighbours(lat, lon, 'point', why);
  }

  /** The first visit's area at the rough place, asked for on the user's tap (main.ts „Karten laden“): reason near. */
  async wantNear(lat: number, lon: number) {
    // the user tapped „Karten laden“: the area is asked also when its look-up has no answer yet (the cell index still
    // loading on a first visit) – the map server says whether it builds or has it; never a plain map window instead
    await this.wantWithNeighbours(lat, lon, 'near', 'here', true);
  }

  /**
   * As the app's CellTriggers.pointSet (Chriss 2026-12-06 18:01): the own area ([reason]) and, at the same moment, the
   * areas within [NEAR_M] that are not built (reason near) – one job, one window. Sent together as the app queues them:
   * a neighbour asked only after the own area's answer had no estimate meanwhile, and the window's time stood empty
   * (the app's etaAll; captain 2026-12-06, run 47700829739). Nothing when the own area is built or not known now.
   */
  private async wantWithNeighbours(lat: number, lon: number, reason: Reason, why: Why, askUnknown = false) {
    const id = cellOf(lat, lon), around = neighboursOf(lat, lon);
    // asked for by the user (a point, a search, „Karten laden“): a stopped area comes again; the own position alone never brings it back
    if (why === 'here' && reason === 'point') { if (this.stopped.has(id)) return; } else for (const c of [id, ...around]) this.stopped.delete(c);
    // while it is looked up whether the area is built, the wait window holds back (loadoverlay.ts asking): an area to
    // prepare would otherwise follow a window for the map's tiles that just closed – one window, not two (2026-12-11)
    this.onAsking?.(true);
    let own: boolean | null | undefined, built: (boolean | null | undefined)[];
    let looked = false;
    try { [own, ...built] = await Promise.all([id, ...around].map((c) => this.cells.exists(...xy(c)))); looked = true; }
    finally { if (!looked || own === true || (own !== false && !askUnknown)) this.onAsking?.(false); }
    if (own === true || (own !== false && !askUnknown)) return; // built, or not known now (server busy): nothing asked
    const missing = around.filter((_, i) => built[i] === false);
    try { await Promise.all([this.request([id], reason, why, id), missing.length ? this.request(missing, 'near', why, null) : undefined]); }
    finally { this.onAsking?.(false); }
    // then, quietly, the region packages under them (only when the server took them – a limit asks nothing more)
    await this.wantPackages([id, ...missing]);
  }

  /** While the first visit's question stands it says it all: no „Overview only“ line beside it (one message at a time). */
  private restQuiet = false;
  quietRest(on: boolean) { this.restQuiet = on; this.show(); }

  /** True only when the area at [lat], [lon] is known not to be built (its cell answered „not there“). */
  async absentAt(lat: number, lon: number): Promise<boolean> {
    return (await this.cells.exists(...xy(cellOf(lat, lon)))) === false;
  }

  /** T4: every area the computed route crosses, nearest the start first (asked in steps of [PER_CALL]). */
  async wantLine(line: [number, number][]) {
    if (this.held) { this.held.push(() => this.wantLine(line)); return; }
    const ids: string[] = [];
    for (const [la, lo] of line) {
      const id = cellOf(la, lo);
      if (!ids.includes(id) && !this.stopped.has(id)) ids.push(id);
    }
    const built = await Promise.all(ids.map((id) => this.cells.exists(...xy(id))));
    const missing = ids.filter((_, i) => built[i] === false);
    if (!missing.length) return;
    await this.request(missing, 'corridor', 'planned', null);
    if (!this.quota) await this.wantPackages(missing);
  }

  // ---- region packages (map-cells.md): the z7 tiles under the areas asked for, quietly ----
  /** Packages asked for on this page: never asked twice, never in the strip or the wait window (the app: no card). */
  private packagesAsked = new Set<string>();
  private packageTimer = 0;

  /**
   * As the app's MapCells.ensurePackages: the region packages under [ids] (and across an edge next to them,
   * CellMath.packagesFor) that are not built are asked for with reason refresh (background on the server). Only for
   * areas this page asks for – a package counts like an area in the host's quota (captain 2026-12-06).
   */
  private async wantPackages(ids: string[]) {
    if (!this.available || this.quota) return;
    // only under areas the server took: one held by a limit or not reached asks nothing more (its line says why)
    ids = ids.filter((id) => { const st = this.states.get(id)?.s; return st !== 'offline' && st !== 'failed' && !this.stopped.has(id); });
    const want = packagesFor(ids).filter((p) => !this.packagesAsked.has(p));
    const built = await Promise.all(want.map((p) => this.cells.packageExists(...xy(p))));
    const missing = want.filter((_, i) => built[i] === false);
    for (const p of missing) this.packagesAsked.add(p);
    for (let i = 0; i < missing.length; i += 12) await this.sendPackages('request', missing.slice(i, i + 12));
  }

  /** One quiet call for packages: a failure only logs (asked again on a later page); ready ones are drawn. */
  private async sendPackages(kind: 'request' | 'status', ids: string[]) {
    let r: Response;
    try {
      r = kind === 'request'
        ? await this.fetchImpl(this.api + 'cells/request', { method: 'POST', headers: { 'content-type': 'application/json', 'x-onpath-browser': browserId() },
          body: JSON.stringify({ cells: ids, reason: 'refresh', formats: [2] }) })
        : await this.fetchImpl(this.api + 'cells/status?ids=' + ids.join(','));
    } catch (e) {
      console.info('region packages: no connection to the map server', e); // expected offline: quiet, the areas say it
      return;
    }
    if (!r.ok) { console.info(`region packages: ${kind} not answered (HTTP ${r.status}) – left for a later page`); return; }
    const a = (await r.json().catch(() => ({}))) as { cells?: { id: string; state: string }[]; poll_s?: number };
    const ready: [number, number][] = [], open: string[] = [];
    for (const c of a.cells ?? []) {
      if (!ids.includes(c.id)) continue;
      if (c.state === 'ready') ready.push(xy(c.id));
      else if (c.state === 'queued' || c.state === 'building') open.push(c.id);
    }
    if (ready.length) await this.cells.refreshPackages(this.map, ready);
    if (!open.length) return;
    clearTimeout(this.packageTimer);
    this.packageTimer = window.setTimeout(() => {
      if (document.visibilityState === 'visible') void this.sendPackages('status', open);
    }, Math.min(120, Math.max(30, a.poll_s ?? 60)) * 1000);
  }

  /** The map rests: at zoom >= 10 on a spot without detailed map the strip says so (nothing is asked for). */
  private rested() {
    const rest = ++this.restCount;
    const c = this.map.getCenter();
    const id = cellOf(c.lat, c.lng);
    this.cameBack(id);
    if (this.map.getZoom() < CELL_Z) { this.centreAbsent = false; this.show(); return; }
    this.cells.exists(...xy(id)).then((there) => {
      if (rest !== this.restCount) return; // the map has rested again since (zoomed out on the same spot): that one counts
      const now = this.map.getCenter();
      if (cellOf(now.lat, now.lng) !== id) return; // moved on meanwhile
      if (there == null) return; // not known now (server busy): the cells' own line says so
      this.centreAbsent = !there;
      this.restAbsent = there || this.states.has(id) || !this.available ? null : id;
      this.show();
    });
  }

  /** Ids not asked for yet; joins the open job (several triggers, one strip) or starts one. */
  private request(ids: string[], reason: Reason, why: Why, own: string | null): Promise<void> | undefined {
    const fresh = ids.filter((id) => !this.states.has(id));
    if (!fresh.length) return;
    if (!this.job || this.job.ids.every((id) => this.done(id))) {
      this.job = { why, own, ids: [] }; this.hidden = false; this.handedOver = false; this.background = [];
    }
    for (const id of fresh) { this.job.ids.push(id); this.states.set(id, { s: 'requested' }); }
    if (!this.job.own && own) { this.job.own = own; this.job.why = why; }
    if (this.quota) { // the limit is reached: these are not asked either, the line says why (they stood „asked“ for good)
      for (const id of fresh) this.states.set(id, { s: 'offline', message: this.quotaText ?? t('web_maps_quota') });
      this.show(); return;
    }
    if (!this.available) { this.show(); return; }
    this.show();
    return this.sendSteps(fresh, reason);
  }

  /** [ids] in calls of [PER_CALL], one after the other (a long route: the first areas are on their way at once). */
  private async sendSteps(ids: string[], reason: Reason) {
    for (let i = 0; i < ids.length && !this.quota; i += PER_CALL) {
      const now = ids.slice(i, i + PER_CALL).filter((id) => this.states.has(id)); // stopped meanwhile: not asked any more
      if (now.length) await this.send('request', now, reason);
    }
  }

  /** „Erneut versuchen“: the failed areas are asked for again, the same job (its wait or sign follows). */
  private retry(ids: string[]) {
    for (const id of ids) this.states.set(id, { s: 'requested' });
    this.hidden = false;
    this.show();
    void this.sendSteps(ids, 'point');
  }

  private done(id: string) { const s = this.states.get(id)?.s; return s === 'ready' || s === 'failed'; }
  private pending() { return [...this.states.entries()].filter(([, v]) => v.s !== 'ready' && v.s !== 'failed').map(([k]) => k); }

  /** One call through the proxy; [ids] at most 12 for a request, 40 for a status poll (the proxy's limits). */
  private async send(kind: 'request' | 'status', ids: string[], reason: Reason = 'point') {
    let r: Response;
    try {
      r = kind === 'request'
        ? await this.fetchImpl(this.api + 'cells/request', { method: 'POST', headers: { 'content-type': 'application/json', 'x-onpath-browser': browserId() },
          body: JSON.stringify({ cells: ids, reason, formats: [2] }) })
        : await this.fetchImpl(this.api + 'cells/status?ids=' + ids.join(','));
    } catch (e) {
      // the browser offline: no connection; online, the call to the map server broke – the server is not reachable (the
      // app's Failure.OFFLINE / UNREACHABLE), never „no internet“ while the browser has its network
      const offline = typeof navigator !== 'undefined' && navigator.onLine === false;
      console.info(`map areas: ${offline ? 'offline' : 'the map server not reachable'}`, e); // expected: INFO, the strip says it
      return this.offline(ids, this.s(offline ? 'maps_err_no_connection' : 'maps_err_unreachable'));
    }
    if (r.status === 503 || r.status === 404) { // no key on this host (owner step open), or no proxy at all (a static host)
      console.info(`map areas: not available on this host (HTTP ${r.status})`);
      this.available = false;
      clearTimeout(this.pollTimer);
      return this.show();
    }
    const body = r.status === 429 ? await r.clone().json().catch(() => ({})) as { code?: string; quota?: string; error?: string; limit?: number; retry_at?: string } : {};
    if (r.status === 429 && kind === 'request' && body.quota && body.quota !== 'ip-day') {
      // the host's limit for new map areas (per browser / per IP / for everyone, per day or month): said plainly, once;
      // its areas pause with that line (the app's Kind.SERVER) – nothing more is asked on this page
      console.info(`map areas: quota reached (${body.quota})`);
      this.quota = body.quota;
      this.quotaText = this.quotaLine(body as { quota: string; limit?: number; period?: string; retry_at?: string });
      for (const id of ids) if (this.states.has(id) && !this.done(id)) this.states.set(id, { s: 'offline', message: this.quotaText });
      clearTimeout(this.pollTimer);
      return this.show();
    }
    if (r.status === 429 || r.status >= 500) {
      const after = Number(r.headers.get('retry-after')) || 0;
      // 429 = a limit, not unreachable: which one and when it goes on, as the app's CellApi.busyText (owner 2026-12-02)
      return this.offline(ids, r.status === 429 ? this.busyText(body, after || null) : this.s('maps_err_unreachable'), after);
    }
    if (!r.ok) { // 400: a bug on our side – said once, not retried
      console.error(`map areas: ${kind} refused (HTTP ${r.status}): ${(await r.text()).slice(0, 200)}`);
      for (const id of ids) if (this.states.has(id)) this.states.set(id, { s: 'failed', reason: this.s('maps_err_area_failed'), retry: false }); // asking again would fail the same (the app's REFUSED)
      return this.show();
    }
    this.failures = 0;
    const a = (await r.json()) as { cells: { id: string; state: string; eta_s?: number; progress?: number; reason?: string; wait?: string; retry_at?: string }[]; poll_s?: number };
    const ready: [number, number][] = [];
    for (const c of a.cells ?? []) {
      const was = this.states.get(c.id);
      if (!was) continue;
      if (c.state === 'ready') { if (was.s !== 'ready') ready.push(xy(c.id)); this.states.set(c.id, { s: 'ready' }); }
      else if (c.state === 'queued') {
        const at = c.retry_at ? Date.parse(c.retry_at) : NaN;
        this.states.set(c.id, { s: 'queued', eta: c.eta_s, wait: c.wait || undefined, retryAt: Number.isFinite(at) ? at : undefined });
      }
      else if (c.state === 'building') this.states.set(c.id, { s: 'building', progress: c.progress ?? 0, eta: c.eta_s });
      else if (c.state === 'failed') this.states.set(c.id, { s: 'failed', reason: c.reason || this.s('maps_err_area_failed'), retry: true }); // the server's build: later may work
      else this.states.set(c.id, { s: 'requested' }); // "none": the next poll asks again
    }
    // "none" after a request = the doorman lost it: asked again with the next poll
    if (ready.length) await this.cells.refresh(this.map, ready);
    this.show();
    this.schedule(Math.min(60, Math.max(5, a.poll_s ?? 15)));
  }

  private offline(ids: string[], message: string, afterS = 0) {
    for (const id of ids) if (this.states.has(id) && !this.done(id)) this.states.set(id, { s: 'offline', message });
    this.show();
    this.schedule(Math.max(afterS, BACKOFF_S[Math.min(this.failures++, BACKOFF_S.length - 1)]));
  }

  private schedule(seconds: number) {
    clearTimeout(this.pollTimer);
    if (!this.pending().length) return;
    this.pollTimer = window.setTimeout(() => this.poll(), seconds * 1000);
  }

  /** Status of every open cell (cells never requested because the server was down are requested now). */
  private poll() {
    clearTimeout(this.pollTimer);
    if (document.visibilityState !== 'visible') return; // the app polls only in the foreground; visible again → poll
    const open = this.pending();
    // over the host's limit nothing is asked again on this page (its areas wait offline with the quota's line)
    const ask = this.quota ? [] : open.filter((id) => { const s = this.states.get(id)!.s; return s === 'requested' || s === 'offline'; });
    const watch = open.filter((id) => !ask.includes(id) && !(this.quota && this.states.get(id)!.s === 'offline'));
    for (let i = 0; i < ask.length; i += 12) this.send('request', ask.slice(i, i + 12), 'point');
    // only the areas still waited for; a status poll takes 40 (the proxy's MAX_STATUS_IDS), a request 12
    for (let i = 0; i < watch.length; i += 40) this.send('status', watch.slice(i, i + 40));
  }

  /**
   * The strip (mirror of CellCards.build) for what is said in place (failed, offline, quota, overview only); areas the
   * server prepares are a wait (the app's MapLoadWait.waits: the user's own point / search / position, or a job while
   * the view has no detailed map – the pill, then the wait window, loadoverlay.ts) or a quiet load in the background
   * (along the route: no sign, Chriss 2026-11-29).
   */
  private show() {
    const n = this.build();
    const busy = n?.kind === 'busy';
    this.notices.set('areas', busy ? null : n);
    const job = this.job;
    // every area still open was refused or failed, and the line says why: it stays in sight (loadoverlay.ts answered)
    this.onAnswered?.(!!n && !busy && !!job && !this.hidden && job.ids.some((id) => { const x = this.states.get(id)?.s; return x === 'offline' || x === 'failed'; }));
    const open = busy && job ? job.ids.filter((id) => !this.done(id) || this.states.get(id)?.s === 'ready') : [];
    const lines = open.map((id) => {
      const x = this.states.get(id)!;
      return `${id}\t${x.s}\t${x.s === 'building' ? x.progress : x.s === 'ready' ? 1 : 0}\t${(x.s === 'queued' || x.s === 'building') && x.eta != null ? x.eta : -1}`;
    });
    const wait = busy && !!job && (job.own != null || (this.centreAbsent && job.why !== 'here')) && !this.handedOver;
    this.onWait?.(wait ? lines.map((l) => { const [id, state, progress, eta] = l.split('\t'); const x = this.states.get(id);
      return { id, state, progress: Number(progress), eta: Number(eta) >= 0 ? Number(eta) : undefined, message: x?.s === 'offline' ? x.message : undefined,
        wait: x?.s === 'queued' ? x.wait : undefined, retryAt: x?.s === 'queued' ? x.retryAt : undefined }; }) : [],
      job?.why !== 'searched' && job?.why !== 'planned');
    // a map the user sent to the background (the window's „OK“): its sign top right (the app's
    // MapBackground, F-PLAN-33); the route's quiet margin shows none
    if (this.background.length && !wait) {
      // the handed areas and those of the same job that joined later (the route's corridor): „Karte geladen“ only when
      // all of them are there
      const ids = [...new Set([...this.background, ...(job ? job.ids : [])])];
      const states = ids.map((id) => { const x = this.states.get(id);
        return !x ? 'requested' : x.s === 'offline' ? (x.message === this.s('maps_err_no_connection') ? 'offline' : 'server')
          : x.s === 'queued' && x.wait ? `queued ${x.wait}` : x.s; });
      this.onBackground?.(states.join('\n'), !!n && !busy);
    } else this.onBackground?.('', false);
  }

  /** The wait (the pill, then the window – loadoverlay.ts) takes the areas the user waits for; [] = none. */
  /** A look-up whether an asked area is built runs (true) or ended (false) – the wait window holds back meanwhile. */
  onAsking: ((on: boolean) => void) | null = null;
  onWait: ((areas: { id: string; state: string; progress: number; eta?: number; message?: string; wait?: string; retryAt?: number }[], here: boolean) => void) | null = null;
  /** The line says why the asked areas do not come now (a limit, the server away, a failed build): true while it stands. */
  onAnswered: ((on: boolean) => void) | null = null;
  /** The window's Cancel: the job's areas load on quietly until they are there. */
  private handedOver = false;
  /** The areas sent to the background with „OK“ (the app's MapBackground): their sign top right. */
  private background: string[] = [];
  handOver() { this.handedOver = true; this.away = false; this.background = this.job ? [...this.job.ids] : []; this.show(); }
  /** The map left the areas sent behind the sign since the last „OK“ (their window comes again on the way back). */
  private away = false;
  /**
   * Back at an area whose map is still being built after „OK“ (Chriss 2026-12-27): its window comes again – once each time the
   * map comes back to it; after „OK“ not again while the map stays there ([id]: the area under the map's centre).
   */
  private cameBack(id: string) {
    if (!this.handedOver || !this.job) return;
    const building = this.background.filter((x) => !this.done(x));
    if (!building.length) return;
    if (!building.includes(id)) { this.away = true; return; }
    if (this.away) { this.away = false; this.reopen(); }
  }
  /**
   * „Abbrechen“ at a new map (Chriss 2026-12-27, the app's PlaceLoad.stopPlan): its open areas are neither asked for nor watched any more;
   * a point set there, a search or a reload asks again. What the server has begun it finishes for everyone.
   */
  stop() {
    // a map sent behind the sign with „OK“ before loads on when another wait's window is cancelled (Chriss 2026-12-27, the
    // app's PlaceLoad.stopWaited); the sign's own window (reopen) stops everything behind it
    const keep = this.handedOver ? this.background.filter((id) => !this.done(id)) : [];
    for (const id of this.job?.ids ?? []) if (!this.done(id) && !keep.includes(id)) { this.states.delete(id); this.stopped.add(id); }
    if (keep.length && this.job) { this.job = { ...this.job, ids: keep }; this.background = keep; }
    else { this.job = null; this.handedOver = false; this.background = []; }
    this.hidden = false;
    if (!this.pending().length) clearTimeout(this.pollTimer);
    this.show();
    this.rested(); // „Nur Übersichtskarte“ where the map rests now
  }
  /** The grey „Karte geladen“ goes once the map is touched (the app's MapBackgroundState.touched). */
  backgroundSeen() { this.background = []; this.show(); }
  /** The sign's tap: the window comes back for the same areas (the app's sign opens the progress window). */
  reopen() { if (this.job) { this.handedOver = false; this.hidden = false; this.show(); } }
  /** The background areas' sign: one state per area (requested, queued, building, ready, failed, offline, server), and
   *  whether the map's notice says it already (then no sign – the app's MapBackground.label, never twice). */
  onBackground: ((states: string, notice: boolean) => void) | null = null;

  build(): Notice | null {
    const close = { label: t('web_hide_loading'), onClose: () => { this.hidden = true; } };
    const job = this.job;
    const hide = { label: t('web_hide'), onClose: () => { this.naHidden = true; } };
    // no key on this host (owner step open): said while the map rests on a spot without detailed map – nothing hangs
    if (!this.available) return this.centreAbsent && !this.naHidden ? { kind: 'info', title: t('web_maps_not_on_web'), close: hide } : null;
    // the host's limit for new map areas reached: one grey line with the way on (the app has every area)
    if (this.quota && !this.naHidden && (!job || job.ids.every((id) => this.done(id)))) {
      return { kind: 'info', title: this.quotaText ?? t('web_maps_quota'), close: hide };
    }
    if (!job || this.hidden || job.ids.length === 0) return this.restAbsent && !this.restQuiet ? { kind: 'info', title: t('web_maps_overview_only') } : null;
    const all = job.ids;
    const st = (id: string) => this.states.get(id)!;
    if (all.every((id) => st(id).s === 'ready')) return null; // closes by itself when every area is there (MapLoad)
    const open = all.filter((id) => !this.done(id));
    const failed = all.filter((id) => st(id).s === 'failed');
    if (!open.length && failed.length) {
      const reason = (st(failed[0]) as { reason: string }).reason;
      // „Erneut versuchen“ as on the app's failed card (CellCards.Failed / BackgroundDownloads, captain 2026-12-04)
      return { kind: 'error', title: failed.length === 1 ? reason : this.s('maps_card_failed_many', failed.length, reason), close: { ...close, label: t('web_hide') },
        // only when asking again may work (the app's CellState.Failed.retryable): else „Ausblenden“ alone
        action: failed.some((id) => (st(id) as { retry: boolean }).retry) ? { label: t('common_try_again'), run: () => this.retry(failed) } : undefined };
    }
    const busy = open.filter((id) => st(id).s !== 'offline');
    // over the quota while the user waits in the window: it stays, paused, with the quota's line (the app's Kind.SERVER)
    const waitsHere = (job.own != null || (this.centreAbsent && job.why !== 'here')) && !this.handedOver && !this.hidden;
    const quotaPause = !!this.quota && waitsHere && open.every((id) => st(id).s === 'offline' && (st(id) as { message: string }).message === this.quotaText);
    // a route's areas nothing runs for (the app's MapBackground.holding, fix/held-areas-say-why, captain 2026-12-14): the
    // server's day limit / builds off hold them, or there is no network – the line says what it waits for, as the app's
    // pill, never „… folgen“ as if they loaded; the window the user waits in has its own words (loadoverlay.ts serverHold)
    const held = !waitsHere && !job.own && job.why === 'planned' ? this.heldBy(open.map(st)) : null;
    if (held) return { kind: 'info', title: this.s(held === 'offline' ? 'maps_sign_offline' : 'maps_sign_server'), close };
    if (!busy.length && !quotaPause) {
      const msg = (st(open[0]) as { message: string }).message;
      return { kind: 'info', title: msg === this.s('maps_err_no_connection') ? this.s('maps_card_offline') : msg, close };
    }
    // a long route loading quietly: how many of its areas are there, the rest follows (nobody waits in a window for it);
    // sent to the background, its sign „Karte lädt …“ says it – one message at a time
    if (!waitsHere && !this.background.length && !job.own && job.why === 'planned' && all.length > LONG_TOUR) {
      const there = all.filter((id) => st(id).s === 'ready').length;
      return { kind: 'info', title: tp('web_maps_long_tour', all.length - there, there, all.length, all.length - there), close };
    }
    const eta = open.map((id) => st(id)).map((x) => (x.s === 'queued' || x.s === 'building' ? x.eta : undefined)).filter((e): e is number => e != null);
    const title = eta.length ? this.s('maps_card_preparing_min', Math.max(1, Math.ceil(Math.max(...eta) / 60))) : this.s('maps_card_preparing');
    const ordered = [...all].sort((a, b) => (a === job.own ? -1 : b === job.own ? 1 : 0));
    const lines = ordered.slice(0, MAX_ROWS).map((id, i) => `${this.name(id, job, i)} · ${this.rowState(st(id))}`);
    const rest = ordered.slice(MAX_ROWS);
    if (rest.length) {
      const r = rest.filter((id) => st(id).s === 'ready').length;
      lines.push(r === rest.length ? this.p('maps_card_more_ready', rest.length, rest.length)
        : r > 0 ? this.p('maps_card_more_some_ready', rest.length, rest.length, r) : this.p('maps_card_more_waiting', rest.length, rest.length));
    }
    return { kind: 'busy', title, lines, close };
  }

  /**
   * Why nothing of [xs] runs (the app's MapBackground.holding): 'offline' = no connection, 'server' = the map server builds
   * none now (its day limit, builds off – MapLoadUi.holds; at „hour“ it goes on by itself, that is loading); null = some
   * area is asked, queued or built on.
   */
  private heldBy(xs: State[]): 'offline' | 'server' | null {
    const holds = (x: State) => x.s === 'queued' && (x.wait === 'day' || x.wait === 'off');
    if (xs.some((x) => x.s === 'offline' && x.message === this.s('maps_err_no_connection'))) return 'offline';
    if (xs.some((x) => x.s === 'requested' || x.s === 'building' || (x.s === 'queued' && !holds(x)))) return null;
    return xs.some(holds) ? 'server' : null;
  }

  private rowState(x: State): string {
    switch (x.s) {
      case 'ready': return this.s('maps_row_ready');
      case 'queued': return x.eta != null ? this.s('maps_state_waiting_min', Math.ceil(x.eta / 60)) : this.s('maps_state_waiting');
      case 'building': {
        const pct = Math.round(x.progress * 100);
        return x.eta != null ? this.s('maps_state_building_min', pct, Math.ceil(x.eta / 60)) : this.s('maps_state_building', pct);
      }
      case 'failed': return x.reason;
      case 'offline': return x.message;
      default: return this.s('maps_state_waiting');
    }
  }

  /** CellCards.name: "Your point" / "Your position" for the own area, a direction for a neighbour, "Map area 2" else. */
  private name(id: string, job: { why: Why; own: string | null }, index: number): string {
    if (id === job.own) return this.s(job.why === 'here' ? 'maps_row_your_position' : 'maps_row_your_point');
    if (!job.own) return this.s('maps_row_area_n', index + 1);
    const [cx, cy] = xy(id), [ox, oy] = xy(job.own);
    const a = ((Math.atan2(oy - cy, cx - ox) * 180) / Math.PI + 360) % 360;
    const dirs = ['east', 'north_east', 'north', 'north_west', 'west', 'south_west', 'south', 'south_east'];
    return this.s('maps_row_area_' + dirs[Math.floor((a + 22.5) / 45) % 8]);
  }
}
