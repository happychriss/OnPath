// Promise API around the engine worker. Newer requests supersede older ones in the UI (the caller keeps the last id).
import type { Activity, EngineReply, EngineRequest, Hit, PlacePreview, PointRows, Progress, RouteStats, SharedPlan } from './types';
import { t } from '../i18n';
import { problem } from '../diag';

type NoId<T> = T extends unknown ? Omit<T, 'id'> : never;

export class EngineClient {
  private worker!: Worker;
  private next = 1;
  private waiting = new Map<number, (r: EngineReply) => void>();
  private progress = new Map<number, (p: Progress) => void>();
  /** Every unanswered request as sent – a fresh worker gets them again in their order ([restart]). */
  private sent = new Map<number, EngineRequest>();
  /** Running plans: id → when it started routing (0 = still waiting for routing data). */
  private plans = new Map<number, number>();
  /** Per open request: its no-answer timer started again – a progress reply says the worker is alive (a long GPX fit). */
  private rearm = new Map<number, () => void>();
  /** What a fresh worker must be told first: the page's config, the pace levels, the undo / redo history. */
  private cfg: NoId<EngineRequest> | null = null;
  private pace: (string | number | boolean)[] | null = null;
  /** The browser's routing factor + memory (costSet): a fresh worker is told them before any plan. */
  private cost: (string | number | boolean)[] | null = null;
  /** „Markierten Wegen folgen“ (markedTrailsSet): a fresh worker is told it before any plan. */
  private trails: (string | number | boolean)[] | null = null;
  private history = '';
  /** The open plan's anchors as of the engine's last history answer: what the page's plan code carries ("" = none). */
  anchors = '';
  /** For the tests and the diagnostics: how often a long plan was stopped, and how long the last fresh worker took. */
  readonly restarts = { count: 0, lastMs: 0 };
  /** For the tests: the last answered plan's stats (its legs routed / from the browser's store – legcache-smoke). */
  lastPlanStats: RouteStats | null = null;
  lastPlan: unknown = null;

  constructor() { this.spawn(); }

  private spawn() {
    const w = new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' });
    this.worker = w;
    w.onmessage = (ev: MessageEvent<EngineReply>) => {
      if (w !== this.worker) return; // a stopped worker's last words
      const r = ev.data;
      for (const n of r.notes ?? []) problem(n.area, n.message, n.detail || undefined);
      if (r.progress) {
        if (r.progress.phase !== 'download' && this.plans.get(r.id) === 0) this.plans.set(r.id, performance.now());
        // a finished leg: kept here until the run answers – a stopped or crashed worker's legs go to the fresh one ([restart])
        if (r.progress.phase === 'legs' && r.progress.legs?.length) this.keptLegs.push(...r.progress.legs);
        this.rearm.get(r.id)?.();
        this.progress.get(r.id)?.(r.progress); return; // not the answer yet
      }
      if (this.plans.has(r.id)) this.keptLegs = []; // the run answered: its legs are in this worker's store
      if (r.history != null) this.history = r.history;
      if (r.anchors != null) this.anchors = r.anchors;
      this.waiting.get(r.id)?.(r);
      this.waiting.delete(r.id);
      this.progress.delete(r.id);
      this.sent.delete(r.id);
      this.plans.delete(r.id);
      this.rearm.delete(r.id);
    };
    // robust first: a crashed worker (failed engine load, a trap the worker could not catch) must never leave the
    // page waiting forever – every open request gets a plain failure the caller already shows
    w.onerror = (e) => { if (w === this.worker) this.failAll('worker error: ' + (e.message || 'unknown')); };
    w.onmessageerror = () => { if (w === this.worker) this.failAll('worker message could not be read'); };
  }

  /** When the worker crashed last ([failAll]): a worker that crashes again at once is not started over and over. */
  private crashTimes: number[] = [];

  /**
   * The worker crashed (out of memory in Firefox, a trap it could not catch): every open request gets a plain failure the
   * caller shows, and – robust first, owner 2026-11-29 – a fresh worker is started with the page's config, the history
   * and a stopped run's finished legs ([restart]): the plan stays, the page goes on (main.ts shows the legs routed so far).
   * At most [CRASH_RESTARTS] in a minute (a worker that cannot even load stays down; its error line says why).
   */
  private failAll(why: string) {
    console.error('[engine] ' + why); // reported like the app's Problems log (console in the browser)
    const open = [...this.waiting];
    this.waiting.clear(); this.sent.clear(); this.plans.clear(); this.progress.clear(); this.rearm.clear();
    for (const [id, resolve] of open) resolve({ id, ok: false, error: t('web_engine_stopped') });
    const now = performance.now();
    this.crashTimes = this.crashTimes.filter((at) => now - at < 60_000);
    if (this.crashTimes.length >= EngineClient.CRASH_RESTARTS) { console.error('[engine] crashed again – not started once more'); return; }
    this.crashTimes.push(now);
    this.restart([]);
  }
  private static readonly CRASH_RESTARTS = 3;
  /** Finished legs of the running plan (its progress replies) – given to a fresh worker after a stop or a crash. */
  private keptLegs: [string, string][] = [];
  /** A fresh worker got a stopped run's finished legs ([restart]) and nobody asked for its kept plan yet. */
  private keptGiven = false;
  /** Whether the last stop / crash left finished legs (main.ts then asks for the plan from them – planKept); asked once. */
  takeKeptGiven(): boolean { const k = this.keptGiven; this.keptGiven = false; return k; }

  /** Tests only: the worker dies as it does out of memory (terminated, its error) – the page's crash path ([failAll]). */
  crashForTest() { const w = this.worker; w.terminate(); w.onerror?.(new ErrorEvent('error')); }

  /** No answer at all after this long (routing has its own, shorter time limit in the engine) = the worker hangs. */
  private static readonly NO_ANSWER_MS = 180_000;
  /**
   * A plan's watchdog: one long leg reports nothing until it is done (Budapest 966 km straight: 128 s on hp, a slower
   * computer twice that) – the engine's own time limit (twice the leg's estimate) ends it first, the wait window's
   * [Abbrechen] at any time (owner 2026-11-29: the planner starts what it can route).
   */
  private static readonly NO_ANSWER_PLAN_MS = 20 * 60_000;
  /** A dropped plan still routing this long after the drop blocks the one worker: it is stopped ([restart]). */
  static readonly DROP_GRACE_MS = 1000;

  private ask(req: NoId<EngineRequest>, onProgress?: (p: Progress) => void): Promise<EngineReply> {
    const id = this.next++;
    if (onProgress) this.progress.set(id, onProgress);
    if (req.type === 'config') this.cfg = req;
    if (req.type === 'call' && req.fn === 'paceSet') this.pace = req.args;
    if (req.type === 'call' && req.fn === 'markedTrailsSet') this.trails = req.args;
    if (req.type === 'call' && req.fn === 'costSet') this.cost = req.args;
    // a GPX track's fit routes for minutes on a long tour (multi-day tours stage 3): stoppable like a plan (dropPlans)
    // a quiet route for Meine Touren (planIdle) as well: the user's next plan drops it, never waits behind it
    if (req.type === 'plan' || req.type === 'planFromTrack' || req.type === 'planIdle') this.plans.set(id, 0);
    // a step of the detour check (WebApi.detourAt, the app's PlanDetourCheck) or of the idle settling (WebApi.settleStep, the
    // app's PlanSettle – one leg a step as well): the next edit stops it at once like the app's detourCheck.stop() / stopSettle()
    // – it counts as routing for longer than the grace already, so dropPlans replaces a worker still in it
    if (req.type === 'call' && EngineClient.STEPS.includes(req.fn)) this.plans.set(id, performance.now() - EngineClient.DROP_GRACE_MS);
    // … and so does every request an edit, a link, Neu or Undo begins with (they come before the plan's dropPlans and would
    // wait behind the step). A hold's measure, a menu or a tap on the map does not: it waits one step at most, and the
    // check gives way to a hold by itself (main.ts checkDetours, settleLine)
    else this.stopSteps([...(EngineClient.endsDetour(req) ? ['detourAt'] : []), ...(EngineClient.endsSettle(req) ? ['settleStep'] : [])]);
    return new Promise((resolve) => {
      const noAnswer = () => {
        if (!this.waiting.delete(id)) return;
        this.sent.delete(id); this.plans.delete(id); this.rearm.delete(id);
        console.error(`[engine] no answer to "${req.type}" in ${EngineClient.NO_ANSWER_MS / 1000} s`);
        resolve({ id, ok: false, error: t('web_engine_no_answer') });
        // a plan with no answer still holds the one worker: a fresh one, the plan and its finished legs stay (as after a crash)
        if (req.type === 'plan') this.restart([]);
      };
      const limit = req.type === 'plan' ? EngineClient.NO_ANSWER_PLAN_MS : EngineClient.NO_ANSWER_MS;
      let timer = setTimeout(noAnswer, limit);
      this.rearm.set(id, () => { clearTimeout(timer); timer = setTimeout(noAnswer, limit); });
      this.waiting.set(id, (r) => { clearTimeout(timer); resolve(r); });
      const full = { ...req, id } as EngineRequest;
      this.sent.set(id, full);
      this.worker.postMessage(full);
    });
  }

  /** The background steps an edit stops (detour check, idle settling): one leg each, never waited for. */
  private static readonly STEPS = ['detourAt', 'settleStep'];

  /**
   * A request that begins a new plan or an edit (the app's newRunStarts → detourCheck.stop()). Not a code read (parse): the
   * page reads a saved route's code to compare it, with the plan as it is (Chriss' H6 2026-12-11: after Save and a reload
   * that read stopped the detour check and the line „② macht 1,3 km Umweg“ was gone for good – the fresh worker has no
   * plan to check); a link's own plan stops the check when it comes. A read waits one step at most.
   */
  private static endsDetour(req: NoId<EngineRequest>): boolean {
    if (req.type === 'plan' || req.type === 'edit' || req.type === 'planFromTrack' || req.type === 'gpxRead') return true;
    return req.type === 'call' && ['historyRecord', 'historyImport', 'historyStep', 'planCancel', 'runHead'].includes(req.fn);
  }

  /**
   * A request that begins a run of a changed plan (the app's PlanRecalcState.begin → stopSettle()): the settling of the plan
   * before it would only be dropped. A link read, a GPX file opened or fitted (parse, gpxRead, planFromTrack – a suggestion
   * fits tracks while the plan stays) may leave the plan as it is: they wait their one leg instead of throwing the settle away.
   */
  private static endsSettle(req: NoId<EngineRequest>): boolean {
    if (req.type === 'plan' || req.type === 'edit') return true;
    return req.type === 'call' && ['historyRecord', 'historyImport', 'historyStep', 'planCancel', 'runHead'].includes(req.fn);
  }

  /** The steps [fns] still in the worker are stopped at once: one fresh worker ([restart]); their promises answer {cancelled}. */
  private stopSteps(fns: string[]) {
    if (!fns.length) return;
    const ids = [...this.plans.keys()].filter((i) => { const r = this.sent.get(i); return r?.type === 'call' && fns.includes(r.fn); });
    if (ids.length) this.restart(ids);
  }

  /** Abbrechen (owner 2026-11-27 „Laden stoppt auch“): the routing-data downloads stop – the plans' and the map view's. */
  stopLoads() { this.worker.postMessage({ type: 'stopLoads', id: 0 } as EngineRequest); }

  /**
   * The page dropped every running plan (a newer edit, Neu, Abbrechen – the app's cancelRun). BRouter in the worker
   * cannot be stopped mid-way and the one worker answers in order, so a long dropped plan (Meran → Hilden: minutes)
   * would hold every later call. A plan still waiting for routing data is skipped by the worker; one still routing
   * [DROP_GRACE_MS] after the drop is stopped by starting a fresh worker ([restart]). Its promise answers
   * {cancelled: true} – the page ignores it as it ignores every superseded plan.
   */
  dropPlans() {
    // not a settling step: it waits one leg at most, and every change of the plan ends it by its first request ([endsSettle]) –
    // a GPX import's Cancel (gpximport.ts) must not throw away the settling of the plan it leaves as it is
    const ids = [...this.plans.keys()].filter((i) => { const r = this.sent.get(i); return !(r?.type === 'call' && r.fn === 'settleStep'); });
    if (!ids.length) return;
    for (const target of ids) this.worker.postMessage({ type: 'drop', id: 0, target } as EngineRequest);
    const blocking = () => ids.some((i) => { const at = this.plans.get(i) ?? 0; return at > 0 && performance.now() - at >= EngineClient.DROP_GRACE_MS; });
    // routing for a while already: stopped at once; just started: a moment to finish by itself (a short route)
    if (blocking()) { this.restart(ids.filter((i) => this.plans.has(i))); return; }
    setTimeout(() => {
      if (ids.some((i) => (this.plans.get(i) ?? 0) > 0)) this.restart(ids.filter((i) => this.plans.has(i)));
    }, EngineClient.DROP_GRACE_MS);
  }

  /**
   * A fresh worker in place of one blocked by the dropped plans [ids]: those answer {cancelled}, the new worker is told
   * the config, the pace levels and the undo / redo history first, then every other open request again, in its order.
   * The routing data it needs is read again (the browser's cache); the plan's leg cache is rebuilt by the next plan.
   */
  private restart(ids: number[]) {
    const t0 = performance.now();
    this.worker.terminate();
    for (const id of ids) {
      this.waiting.get(id)?.({ id, ok: false, error: 'dropped', cancelled: true });
      this.waiting.delete(id); this.sent.delete(id); this.plans.delete(id); this.progress.delete(id);
    }
    this.spawn();
    this.restarts.count++;
    console.info(`[engine] a dropped plan blocked the engine – fresh worker (${this.restarts.count})`);
    const internal = (req: NoId<EngineRequest>, after?: (r: EngineReply) => void) => {
      const id = this.next++;
      this.waiting.set(id, (r) => after?.(r));
      this.worker.postMessage({ ...req, id } as EngineRequest);
    };
    if (this.cfg) internal(this.cfg, () => {
      this.restarts.lastMs = Math.round(performance.now() - t0);
      console.info(`[engine] fresh worker ready in ${this.restarts.lastMs} ms`);
    });
    if (this.history) internal({ type: 'call', fn: 'historyImport', args: [this.history] });
    if (this.pace) internal({ type: 'call', fn: 'paceSet', args: this.pace });
    if (this.trails) internal({ type: 'call', fn: 'markedTrailsSet', args: this.trails });
    if (this.cost) internal({ type: 'call', fn: 'costSet', args: this.cost });
    // the stopped run's finished legs (owner 2026-11-29 12:52): into the fresh worker's leg store before anything else plans
    if (this.keptLegs.length) { internal({ type: 'legsGive', legs: this.keptLegs }); this.keptLegs = []; this.keptGiven = true; }
    for (const id of [...this.sent.keys()].sort((a, b) => a - b)) this.worker.postMessage(this.sent.get(id)!);
  }

  /** [base] = where engine/ and brouter/ are served; [segments] = rd5 files with HTTP range support. */
  configure(base: string, segments: string, packed = false, lang = 'en', slowMs = 0, slowDetourMs = 0, heapMb = 0) { return this.ask({ type: 'config', base, segments, packed, lang, slowMs, slowDetourMs, heapMb }); }

  route(points: [number, number][], activity: Activity, sac: number) {
    return this.ask({ type: 'route', points: encPoints(points), activity, sac });
  }

  /** [pinned] = indices of points the route passes exactly (POI / place), as in the app's Planner;
   *  [rounds] ≥ 1 = a plan the user started: at the time limit the reply's plan is {slow: rounds} (SlowPlan); 0 = never asks. */
  plan(points: [number, number][], activity: Activity, sac: number, pinned: number[] = [], onProgress?: (p: Progress) => void, names = '', rounds = 0) {
    this.dropPlans(); // a new plan supersedes every running one (the page keeps the newest)
    this.keptGiven = false; // legs of a run dropped by this one are in the store – no kept plan is asked for them
    return this.ask({ type: 'plan', points: encPoints(points), activity, sac, pinned: pinned.join(','), names, rounds }, onProgress)
      .then((r) => { if (r.ok && r.stats && r.plan) { this.lastPlanStats = r.stats; this.lastPlan = r.plan; } return r; });
  }

  /**
   * Meine Touren's quiet route of a saved plan this browser has no line for (plans.ts idle fill, WebApi.planIdle): only on
   * routing data already here – {missing: true} as its plan otherwise, nothing downloaded. It drops no running plan; the
   * user's next plan drops it ([dropPlans]).
   */
  planIdle(points: [number, number][], activity: Activity, sac: number, pinned: number[] = [], anchors = '') {
    return this.ask({ type: 'planIdle', points: encPoints(points), activity, sac, pinned: pinned.join(','), anchors });
  }

  /**
   * The plan from the legs routed already – the rest straight dashed (WebApi.planKept): after Abbrechen or a crashed run the
   * finished legs stay (owner 2026-11-29 12:52). Nothing is downloaded or routed.
   */
  planKept(points: [number, number][], activity: Activity, sac: number, pinned: number[] = [], names = '') {
    return this.ask({ type: 'plan', points: encPoints(points), activity, sac, pinned: pinned.join(','), names, kept: true });
  }

  /** The plan code (QR code, link) – the app's PlanCode. */
  async encode(plan: SharedPlan): Promise<string> {
    const r = await this.ask({ type: 'encode', plan });
    if (!r.ok || r.code == null) throw new Error(r.error ?? 'no plan code');
    return r.code;
  }

  /** One of the app's plan edits (PlanEdits): the new point list. */
  async edit(op: string, points: [number, number][], index = 0, to = 0): Promise<[number, number][]> {
    const r = await this.ask({ type: 'edit', op, points: encPoints(points), index, to });
    if (!r.ok || r.text == null) return points;
    return decPoints(r.text);
  }

  /** The Points list rows (the app's PlanPoints.rows); [names] = lines "index<TAB>name". */
  async rows(points: [number, number][], names: string): Promise<PointRows> {
    const r = await this.ask({ type: 'rows', points: encPoints(points), names });
    return r.ok && r.text ? JSON.parse(r.text) : { roundTrip: false, rows: [] };
  }

  /** Indexes the map areas (cells) not indexed yet; [dir] = folder URL with pois.geojson, base/overlays.pmtiles. */
  async searchAreas(areas: { key: string; dir: string }[]): Promise<void> { await this.ask({ type: 'searchAreas', areas }); }

  /** Offline hits (the app's index + ranking). */
  async search(text: string, lat: number, lon: number, route: [number, number][], category = ''): Promise<Hit[]> {
    const r = await this.ask({ type: 'search', text, lat, lon, route: encPoints(route), category });
    return r.ok && r.text ? JSON.parse(r.text) : [];
  }

  /** Offline + online hits for the last query, given Photon's answer (the app's merge). */
  private townsAsk: Promise<boolean> | null = null;
  /**
   * The world's towns (the app's TownList, ~1.2 MB): fetched with the first search, never with the page. Resolves with true
   * once the engine has them; a failed fetch is tried again with the next search.
   */
  loadTowns(): Promise<boolean> {
    this.townsAsk ??= this.ask({ type: 'searchTowns' }).then((r) => { if (!r.ok) throw new Error(r.error ?? 'no answer'); return true; })
      .catch((e) => { problem('search', 'Town list not loaded; searched without it', e); this.townsAsk = null; return false; });
    return this.townsAsk;
  }

  /**
   * The online search (the app's PhotonProvider.search): the shared code's requests fetched here, each with the app's 6 s,
   * then read, merged and ranked in the engine (OnlineServices). The normal or the places-only answer is enough.
   * null = the service did not answer. [again]: once more after it failed at once – the normal request alone (the app's
   * searchAgain). [submitted] is asked when the answer is there: true = the list is ranked afresh once with it.
   */
  async searchOnlineFetch(text: string, lat: number, lon: number, category = '', submitted = () => false, again = false): Promise<Hit[] | null> {
    const urls = (JSON.parse(await this.call('photonUrls', text, lat, lon)) as string[]).slice(0, again ? 1 : undefined);
    const failed: string[] = [];
    const bodies = await Promise.all(urls.map((u, i) => fetch(u, { signal: AbortSignal.timeout(ONLINE_TIMEOUT_MS) })
      .then((r) => (r.ok ? r.text() : Promise.reject(new Error(`HTTP ${r.status}`))))
      .catch((e) => { failed.push(`${['normal', 'places', 'parks'][i]}: ${e instanceof Error ? e.message : e}`); return ''; })));
    if (failed.length) problem('search', `Online search: ${failed.length} of ${urls.length} requests failed; shown without them`, new Error(failed.join(' · ')));
    if (submitted()) await this.call('searchSubmitted', text, category);
    return this.searchOnline(text, bodies[0], category, bodies[1], bodies[2]);
  }

  /**
   * The stand-in for a SUBMITTED search when Photon did not answer (Chriss 2026-12-09; the app's NominatimProvider): the
   * shared code's request, kept on Nominatim's policy – one request a second ([nominatimNext]), answers kept 10 minutes,
   * the position on the same ~3 km grid; the browser sends the page's origin as Referer. null = no answer.
   */
  async searchNominatimFetch(text: string, lat: number, lon: number, category = ''): Promise<Hit[] | null> {
    const url = await this.call('nominatimUrl', text, lat, lon);
    let body = nominatimKept.get(url);
    if (!body || Date.now() - body.at > NOMINATIM_KEEP_MS) {
      const now = Date.now(), at = Math.max(now, nominatimNext);
      nominatimNext = at + NOMINATIM_GAP_MS;
      if (at > now) await new Promise((ok) => setTimeout(ok, at - now));
      const r = await fetch(url, { headers: { Accept: 'application/json' }, referrerPolicy: 'strict-origin-when-cross-origin' });
      if (!r.ok) return null;
      body = { at: Date.now(), text: await r.text() };
      nominatimKept.set(url, body);
      if (nominatimKept.size > NOMINATIM_KEEP_MAX) nominatimKept.delete(nominatimKept.keys().next().value!);
    }
    await this.call('searchSubmitted', text, category); // asked for a submitted search only: its list is ranked afresh once
    const out = await this.call('searchNominatim', text, body.text, category);
    return out ? JSON.parse(out) : null;
  }

  async searchOnline(text: string, photon: string, category = '', places = '', parks = ''): Promise<Hit[] | null> {
    const r = await this.ask({ type: 'searchOnline', text, photon, category, places, parks });
    return r.ok && r.text ? JSON.parse(r.text) : null;
  }

  async placePreview(points: [number, number][], lat: number, lon: number): Promise<PlacePreview> {
    const r = await this.ask({ type: 'placePreview', points: encPoints(points), lat, lon });
    return r.ok && r.text ? JSON.parse(r.text) : { subtitle: '' };
  }

  /** The plan in a link or code, or null when there is none. */
  async parse(text: string): Promise<SharedPlan | null> {
    const r = await this.ask({ type: 'parse', text });
    return r.ok ? r.shared ?? null : null;
  }

  /** One of the app's small UI rules by name (worker CALLS): undo / redo, gestures, menus, Google link. */
  async call(fn: string, ...args: (string | number | boolean)[]): Promise<string> {
    const r = await this.ask({ type: 'call', fn, args });
    if (!r.ok) throw new Error(r.error ?? fn + ' failed');
    return r.text ?? '';
  }

  /** Downloads the routing data around [lat],[lon] ahead of the first plan; resolves with the bytes fetched. */
  async prefetch(lat: number, lon: number): Promise<number> {
    const r = await this.ask({ type: 'prefetch', lat, lon });
    return r.stats?.bytesFetched ?? 0;
  }

  /** A GPX file read with the app's GpxParser + SportType (WebImport.kt): the track panel's JSON, or {error}. */
  async gpxRead(data: Uint8Array, fileName: string, activity: Activity, sac: number): Promise<string> {
    const r = await this.ask({ type: 'gpxRead', data, fileName, activity, sac });
    if (!r.ok || r.text == null) throw new Error(r.error ?? 'GPX not read');
    return r.text;
  }

  /** The app's TrackToPlan for [track] (routing data along it fetched first): {points} or {error}. */
  /**
   * A track → plan points: [track] fitted with our router ({points} or {error}); with [panel] the track panel's „Als Plan
   * übernehmen“ – the app's TrackToPlanState on the page's [panel.plan] points (WebTrackToPlan: {points, names, pinned,
   * keepDraft} or {error}).
   */
  async planFromTrack(track: [number, number][], activity: Activity, sac: number, onProgress?: (p: Progress) => void,
    panel?: { plan: [number, number][]; segments: [number, number][][]; waypoints: object[]; isPlan: boolean }): Promise<string> {
    const r = await this.ask({ type: 'planFromTrack', points: encPoints(track), activity, sac, ...(panel ? {
      plan: encPoints(panel.plan), segments: JSON.stringify(panel.segments), waypoints: JSON.stringify(panel.waypoints), isPlan: panel.isPlan } : {}) },
    onProgress);
    if (r.cancelled) return JSON.stringify({ cancelled: true });
    if (!r.ok || r.text == null) throw new Error(r.error ?? 'track not planned');
    return r.text;
  }

  /** Round-trip suggestions for [wish] (WebSuggest.kt): the cards JSON, or {error}; the routing data and the cells'
   *  suggest files within reach are fetched first ([onProgress]: the download, then 'route' while it computes). */
  async suggest(wish: object, cells: string, onProgress?: (p: Progress) => void): Promise<string> {
    const r = await this.ask({ type: 'suggest', wish: JSON.stringify(wish), cells }, onProgress);
    if (!r.ok || r.text == null) throw new Error(r.error ?? 'no suggestions');
    return r.text;
  }

  /** Index where a clicked point goes (the app's WaypointInsertion rule). */
  async insertIndex(points: [number, number][], lat: number, lon: number, lineSnapM: number): Promise<number> {
    const r = await this.ask({ type: 'insert', points: encPoints(points), lat, lon, lineSnapM });
    return r.index ?? points.length;
  }
}

/** Points ↔ the engine's wire text „lat,lon;lat,lon“ (6 decimals) – the one copy; main.ts and multiday.ts use it too. */
export const encPoints = (points: [number, number][]) => points.map(([lat, lon]) => `${lat.toFixed(6)},${lon.toFixed(6)}`).join(';');
export const decPoints = (text: string): [number, number][] =>
  text ? text.split(';').map((p) => p.split(',').map(Number) as [number, number]) : [];

/** The online search gives up after this long (the app's OnlineSearch timeoutMs): the spinner always stops (owner 2026-12-06). */
export const ONLINE_TIMEOUT_MS = 6000;

/** Nominatim's policy in the page (the app's NominatimGate): one request a second, answers kept a while. */
const NOMINATIM_GAP_MS = 1000, NOMINATIM_KEEP_MS = 10 * 60_000, NOMINATIM_KEEP_MAX = 30;
let nominatimNext = 0;
const nominatimKept = new Map<string, { at: number; text: string }>();
