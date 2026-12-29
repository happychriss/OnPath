// The wait window (form A, owner 2026-11-19: „ich muss warten“ – one window over the map, always the same; „A, aber nie
// mehr als 3 Häkchen“): the app's WaitWindow (ui/progress/WaitWindow.kt, ui/MapLoad.kt MapWait, ui/progress/RouteWait.kt –
// mirrored, web/parity.json). In the planner a new place's map, its routing data and the route calculation are steps of
// ONE window: the floating card (floatcard.ts) with the title and the time left, ONE bar over all steps without a number
// (never back, never standing – the shares learned in this browser, progressmemory.ts), one status line (how much it is, or
// what runs now), why a map takes longer to fold out, and one button. The math is the app's own code in the engine
// (WebWait.kt via waitengine.ts); this file only collects what is measured and draws.
//
// What is measured (the page's honest numbers): a map area the server prepares – its own progress and time left
// (areas.ts); map tiles of the view still loading (counted as they load, TILE_UNITS each – their size is not known
// before they come); the routing data's bytes (sizes from the rd5 files' own index, worker.ts ensureParts); the engine's
// files while it starts (ENGINE_UNITS); a shared link before its routing data is known (LINK_UNITS); the routing data
// written into the engine (join); the legs the router works on and the check (the engine's Planner reports each leg).
// When it comes: the three faces of waiting (waitfaces.ts, the app's WaitForm – Chriss 2026-11-29): nothing under 0.4 s,
// the white pill in the window's words up to 5 s, then the window; never two signs at once. It goes by itself when
// everything is there (a moment at 100 %); Cancel stops a route, and a map that loads on goes on loading quietly (no
// sign for background loads on the map, as on the Plan map in the app).
import type * as maplibregl from 'maplibre-gl';
import { t } from './i18n';
import { readProgress, writeProgress } from './progressmemory';
import { waitStart, waitTick, waitEnd, waitEngineReady, waitEngineSettled, type WaitUi } from './waitengine';
import type { WaitFaces } from './waitfaces';
import { FloatCard, okButton, cancelButton } from './floatcard';
import { problem } from './diag';

export const TILE_UNITS = 40_000; // a typical vector tile, bytes
export const ENGINE_UNITS = 3_000_000; // the Wasm engine and its profiles
export const LINK_UNITS = 4_000_000; // a link's routing data before its size is known (a typical 10 km corridor)
/** How often the window moves (its bar creeps smoothly between two reports – the app's RouteWait TICK_MS). */
export const TICK_MS = 500;
/** A first visit: the window waits this long at most for its engine before it shows a plain bar (meanwhile the
 * sheet's status line says the engine loads). */
const ENGINE_WAIT_MS = 15_000;
/** A map tile still loading after this long no longer holds the window (watchTiles) – as long as the window waits for its engine. */
const TILE_STUCK_MS = ENGINE_WAIT_MS;
/** The map server's first answer for the areas asked: the window waits this long for it at most (boxable) – 3 s, the
 *  same in the app (captain 2026-12-12: a sign within about a second is the standard, 8 s of nothing is too long). */
const ANSWER_WAIT_MS = 3_000;

/** One map area the server prepares for this wait (areas.ts states). */
export interface AreaIn { id: string; state: string; progress: number; eta?: number; /** an 'offline' area: why, in plain words (no network / the server busy / not reachable) */ message?: string;
  /** a queued area: the doorman's reason a limit holds it ("hour" / "day" / "off") and when it goes on (ms) – the engine
   *  says it (day / off: the paused window, MapLoadUi.serverHold), the time in this browser's clock */
  wait?: string; retryAt?: number }
/** The route run of this wait: [total] 0 = its legs not known yet; [join] = the routing data written (0..1), null = none / done. */
export interface PlanIn {
  done: number; total: number; checking: boolean; join: number | null; names: string; points: number;
  /** The worker's first report came (routing data to load, or the router starts): until then nothing is known – the plan
   * neither brings the window nor shows as steps (a route's steps first, then the map's before them, would read as going back). */
  known: boolean;
}

type Kind = 'map' | 'routing' | 'engine';
interface Job { done: number; total: number; kind: Kind; opens: boolean }

/** The window's sign without a connection (the app's CloudOff); any other wait has none. */
const OFFLINE = '<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M24 15c0-2.64-2.05-4.78-4.65-4.96A7.49 7.49 0 0 0 12 4c-1.33 0-2.57.36-3.65.97l1.49 1.49C10.51 6.17 11.23 6 12 6c3.04 0 5.5 2.46 5.5 5.5v.5H19a2.996 2.996 0 0 1 1.66 5.49l1.42 1.42A4.982 4.982 0 0 0 24 15zM4.41 3.86 3 5.27l2.77 2.77h-.42A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h11.73l2 2 1.41-1.41L4.41 3.86zM6 18c-2.21 0-4-1.79-4-4s1.79-4 4-4h1.73l8 8H6z"/></svg>';

export class LoadOverlay {
  private jobs = new Map<string, Job>();
  private areaList: AreaIn[] = [];
  /** The map waited for is the user's own area (first map, own position); false = a searched / set place – „Karte für
   *  diesen Ort“, not „deine Gegend“ (owner 2026-11-27, the app's MapLoadUi.here). */
  private here = true;
  private planIn: PlanIn | null = null;
  private onCancelPlan: (() => void) | null = null;
  /**
   * The page opened with a plan link whose plan is not in the page yet (the engine still loads – Chriss 2026-12-06 „Nur ein
   * Fenster“): the window is the route's from the start – „Karte für diesen Ort“ with „Abbrechen“, never the map's own
   * „OK“ and a second window after it.
   */
  private linkWait = false;
  /** Cancel was pressed in that early window: the link's route run stops as soon as it starts ([plan]). */
  private cancelAhead = false;
  /**
   * When that early Cancel came (0 = none): the link place's map areas, asked for only after it, load on quietly in the
   * background like the window's „OK“ – no second window after Cancel. A minute at most, or until the
   * user's next route run.
   */
  private linkCancelledAt = 0;
  /**
   * Map areas sent to the background („OK“) and the bar's percent then: the bar belongs to the loading,
   * not to the window (Chriss 2026-12-06 16:39) – the sign's window for the same areas starts there, never lower; new
   * areas start a new count.
   */
  private handed: { ids: Set<string>; pct: number } | null = null;
  /** A wait runs (the engine's WebWait ticks from its first moment, also before the window shows). */
  private active = false;
  /** Cancel closed the window: it stays away until this wait is over. */
  private dismissed = false;
  private visible = false;
  private showTimer = 0;
  private hideTimer = 0;
  private tickTimer = 0;
  private soon = 0;
  private ui: WaitUi | null = null;
  private fallbackPct = 0;
  /** Paused by the map server (a limit, busy) rather than by the connection: the map's sign stays. */
  private serverPause = false;
  /** The highest percent this wait's window drew – what may never be undercut (the engine may come while it waits). */
  private drawn = 0;
  /** The drawn percent the engine's bar goes on from: a window taken over or opened again fills on evenly, it neither falls nor stands. */
  private from = 0;
  /** The part of the bar drawn so far, 0..1 – over the maps and into the route it never goes back (Chriss 2026-12-27). */
  private filled = 0;
  private since = 0;
  /** When the run's wait began, if before the run ([plan]). */
  private waitFrom: number | undefined;
  /** The engine's WebWait got this wait's learned shares (the engine may load while a first wait runs). */
  private started = false;
  /** A new wait takes the window over that is up (a map area joined a wait that had none). */
  private carry = false;
  /** The window; modal while it waits (owner 2026-11-22), under the message cards: a FRAGE asked meanwhile stays answerable. */
  private card: FloatCard | null = null;

  /**
   * [faces]: when the window comes – the three faces of waiting (waitfaces.ts, the app's WaitForm: nothing, the pill in
   * the window's words, the window from 5 s; a paused wait after WaitForm.PAUSE_MS); [testBoxMs]: the browser tests' `?waitMs=` –
   * the window after exactly this long, no pill (null = the faces); [onVisible]: the page's other waits step back; [onHandover]: Cancel while map areas load on – they go on
   * loading quietly (the app shows no sign for background loads on the Plan map, Chriss 2026-11-29).
   */
  constructor(private faces: WaitFaces, private testBoxMs: number | null, private onVisible: (on: boolean) => void,
    private onHandover: (percent: number) => void = () => {}, private onStopMap: () => void = () => {}) {}

  get shown() { return this.visible; }
  /** Routing data the user waited for loads on and its window is gone (closed when the map stood, or „OK“): for the user
   *  that is the map still loading – the sign top right says „Karte lädt“ (main.ts bgSign asks the engine). */
  get routingBehind() { return (this.dismissed || !this.visible) && this.openJobs().some((j) => j.kind === 'routing'); }
  /** The window is coming (its pill / delay runs) – onewait.ts brings it at once when two other waits would show meanwhile. */
  get due() { return !this.visible && (!!this.showTimer || this.facing); }
  showNow() { if (!this.due) return; clearTimeout(this.showTimer); this.showTimer = 0; this.boxWanted = true; this.show(); }
  /** The wait runs on the faces' clock (waitfaces.ts 'load'). */
  private facing = false;
  /** The faces said: the box now (it opens as soon as there is something to show – a route's first report). */
  private boxWanted = false;
  /** Called when the window becomes due (the arbiter decides again). */
  onDue: (() => void) | null = null;
  /** The window now (for the tests and the diagnostics). */
  get now(): WaitUi | null { return this.visible ? this.ui : null; }

  /** A download of this wait: [done] / [total] bytes; [opens]: it alone brings the window up (the engine only joins one). */
  job(id: string, done: number, total: number, kind: Kind, opens = true) {
    total = Math.max(0, total);
    const old = this.jobs.get(id);
    this.jobs.set(id, { done: Math.min(Math.max(done, old?.total === total ? old.done : 0), total), total, kind, opens });
    this.update();
  }
  /**
   * How much the routing data is, „8 von 23 MB“ (owner 2026-12-25: every download says its size; the app's LoadAmount) – the one
   * download of the page whose bytes are known; map tiles come by the view, never as a whole area.
   */
  private size(): string {
    const j = this.jobs.get('route');
    if (!j || j.total <= 0 || j.done >= j.total) return '';
    const all = Math.ceil(j.total / 1_048_576);
    return j.done > 0 ? t('maps_bytes_count', Math.floor(j.done / 1_048_576), all) : t('maps_bytes', all);
  }
  /** The page opens with a plan link (#p=): until its route run starts ([plan]) the window is that run's. */
  linkOpening() { this.linkWait = true; this.update(); }
  /** The link brings no route run (unreadable, one point, the plan already shown): an early Cancel has nothing left to stop. */
  private linkOver(id: string) { if (id === 'link') { this.linkWait = false; this.cancelAhead = false; } }
  // the link's own part is over (its plan ran, or was refused / asked first and turned down – main.ts openLink, cancelLongRoute):
  // an early Cancel never reaches a later run
  finish(id: string) { this.linkOver(id); const j = this.jobs.get(id); if (j) { j.done = j.total; this.update(); } }
  remove(id: string) { this.linkOver(id); if (this.jobs.delete(id)) this.update(); }
  /**
   * The load of [id] failed (a map that cannot be loaded – its red line says so): its step is over. Nothing else open:
   * the wait ends at once – no full bar (nothing came), no window beside the red line, never stuck at 88 %.
   */
  fail(id: string) {
    this.linkOver(id);
    if (!this.jobs.delete(id)) return;
    this.failing = true;
    try { this.update(); } finally { this.failing = false; }
  }
  private failing = false;
  /** The route run ended without a route (plan(null) not [routed]): the wait ends unfinished. */
  private unfinished = false;
  isOpen(id: string) { const j = this.jobs.get(id); return !!j && j.done < j.total; }

  /** The map areas the server prepares that this wait waits for (the user's own point / search; [] = none). */
  areas(list: AreaIn[], here = true) {
    if (this.linkCancelledAt && performance.now() - this.linkCancelledAt > 60_000) this.linkCancelledAt = 0;
    if (this.linkCancelledAt && list.some((a) => a.state !== 'ready' && a.state !== 'failed')) { this.onHandover(0); return; }
    this.here = here;
    const open = (l: AreaIn[]) => l.some((a) => a.state !== 'ready' && a.state !== 'failed');
    // a map area to prepare joins a wait that had none (the page's first map, tiles): a wait of its own – its
    // „vorbereiten“ step would otherwise stand before steps already done (the app's MapWait is one per place)
    // A window already up stays up (no gap, no second window: the user sees one wait) and its number never goes back
    if (this.active && open(list) && !open(this.areaList)) { this.carry = this.visible; this.end(false); this.dismissed = false; }
    if (list.length && !open(list)) this.handed = null; // all there: the next areas count afresh ([] = none waited for now, they may load on beside the map)
    this.areaList = list;
    this.update();
  }

  /**
   * The route run of this wait (null = none / over); [onCancel] = Cancel stops it (the app's cancelRouting). A run that
   * is over without a route ([routed] false: failed, too slow, stopped, superseded) ends the wait unfinished – never a
   * full bar, nothing learned. [since]: the wait began before the run (a held spot measured on the paths): the faces count from there.
   */
  plan(p: PlanIn | null, onCancel?: () => void, routed = false, since?: number) {
    this.waitFrom = since;
    if (p) this.linkWait = false;
    if (p && !this.cancelAhead) this.linkCancelledAt = 0; // the user's own next run: its maps wait as ever
    // the link's run after Cancel in its early window: it stops at once, its window does not come back
    if (p && this.cancelAhead) {
      this.cancelAhead = false;
      this.unfinished = false;
      this.planIn = p;
      this.onCancelPlan = onCancel ?? null;
      this.dismissed = true;
      this.update();
      if (onCancel) window.setTimeout(onCancel, 0);
      return;
    }
    // a new route the user starts after Cancel brings its window although another job still held the wait open
    if (p && !this.planIn && this.dismissed) this.dismissed = false;
    if (p) this.unfinished = false;
    else if (this.planIn && !routed) this.unfinished = true;
    this.planIn = p;
    if (onCancel) this.onCancelPlan = onCancel;
    if (!p) this.onCancelPlan = null;
    this.update();
  }

  private openJobs() { return [...this.jobs.values()].filter((j) => j.done < j.total); }
  private areasOpen() { return this.areaList.some((a) => a.state !== 'ready' && a.state !== 'failed'); }
  private get open() { return this.openJobs().length > 0 || this.areasOpen() || !!this.planIn; }

  private update() {
    // the map's own window is up and the user's area is being looked up / asked: it stays (no gap before the build window)
    if (!this.open && this.active && this.visible && this.askingNow) return;
    if (!this.open) { if (this.active) this.end(!this.failing && !this.unfinished); this.dismissed = false; return; }
    if (!this.active) this.begin();
    // a new measurement: the bar follows it soon (not only on the half-second tick – bytes come in steps)
    else if (!this.soon) this.soon = window.setTimeout(() => { this.soon = 0; this.tick(); }, 100);
    if (this.dismissed) return;
    const mapOpens = this.openJobs().some((j) => j.opens) || this.areasOpen();
    if (this.visible) return;
    if (this.testBoxMs != null) {
      if (!this.showTimer && (mapOpens || this.planIn?.known)) {
        this.showTimer = window.setTimeout(() => {
          this.showTimer = 0;
          if (this.open && !this.dismissed && this.boxable()) this.show();
        }, this.testBoxMs);
        this.onDue?.();
      }
      return;
    }
    // the faces' clock starts with the wait the user waits for: a map that opens the window, or the route run (from its
    // start, the app's RouteWait – its window waits for the run's first report: before it nothing is known to show)
    if (!this.facing && (mapOpens || this.planIn)) {
      this.facing = true;
      this.faces.start('load', {
        text: () => (this.planIn && !this.planIn.known && !this.mapOpens()) ? t('wait_title_route') : this.ui?.title ?? null,
        box: () => { this.boxWanted = true; if (this.boxable()) this.show(); },
        boxShown: () => this.visible,
        paused: () => !!this.ui?.paused,
        map: () => this.mapAsked(),
      }, this.waitFrom);
      this.onDue?.();
    }
    if (this.boxWanted && this.boxable()) this.show();
  }
  /** Map areas the user waits for (not only routing data, not a route run) – the app's MapLoadUi.asked. */
  // an area the map server prepares is known to take long from its first moment – also while a route runs beside it: its
  // window at once, no pill first that the window replaces a few seconds later (Chriss 2026-12-06 16:32)
  private mapAsked() { return this.areasOpen() || (!this.planIn && this.openJobs().some((j) => j.opens && j.kind === 'map')); }
  private mapOpens() { return this.openJobs().some((j) => j.opens) || this.areasOpen(); }
  /** There is something for the window to show: a map that opens it, a route run that reported – or one that the faces
   *  gave the box (from 5 s, the app's RouteWait): then its legs, not known yet, are its steps. */
  private boxable() {
    // the map server has not answered yet for any of the areas waited for: what it will do (build a new map, or send one
    // it has) is not known – the window waits for the answer, so it comes once with its right title and stays (Chriss /
    // captain 2026-12-11: never „Karte für deine Gegend“ turning into „Detailkarten für diese Gegend“, never a window that
    // closes and opens again). A server that does not answer within [ANSWER_WAIT_MS]: the window comes as it is
    if (this.unanswered()) return false;
    if (this.questionUp) return false; // the first visit's „Karten laden?“ is the one message while it stands (captain 2026-12-12)
    return this.mapOpens() || !!this.planIn?.known || (this.boxWanted && !!this.planIn);
  }
  /** Nothing but maps is waited for: no route, no routing data. */
  private mapsOnly() { return !this.planIn && !this.openJobs().some((j) => j.opens && j.kind !== 'map'); }
  /** The map server's answer to the user's ask stands on the map (areas.ts onAnswered: a limit, not reachable, failed). */
  private answerUp = false;
  answered(on: boolean) {
    this.answerUp = on;
    if (on && this.visible && this.mapsOnly()) this.hide(); // nothing came: no window, no full bar over the answer
  }
  /** The first visit's question „Karten laden?“ stands (true): it is the one message – the first map's window waits
   *  (captain 2026-12-12: never a „Map for your area“ window beside the question that then turns into the build window). */
  private questionUp = false;
  /** „Karten laden?“ was answered with „Schließen“: the tiles still loading are the overview's – no „Map for your area“
   *  window for them over the line „Overview only – …“, the way on. A map asked for later has its window as ever. */
  private declined = false;
  question(up: boolean, declined = false) {
    this.questionUp = up;
    if (declined) this.declined = true;
    if (up && this.visible && !this.askingNow) this.hide();
    if (!up && this.active) this.update();
  }
  /** The search list is open (true): no window over it, everything loads on; closed, the window comes if there is still
   *  something to wait for (Chriss 2026-12-28; the app's PlanWait blocked). */
  private searchUp = false;
  searching(up: boolean) {
    if (up === this.searchUp) return;
    this.searchUp = up;
    if (up && this.visible) { clearTimeout(this.hideTimer); this.hide(); }
    if (!up && this.active) this.update();
  }
  /** areas.ts looks up whether an area the user asked for is built (true): its answer decides the window – it holds back. */
  private askingNow = false;
  asking(on: boolean, timedOut = false) {
    this.askingNow = on;
    if (on) this.declined = false; // the user asks for a map after all
    clearTimeout(this.askingTimer); this.askingTimer = 0;
    if (on) {
      if (!this.holdFrom) this.holdFrom = performance.now();
      // a look-up that never answers holds nothing for longer than the server's answer would (ANSWER_WAIT_MS)
      this.askingTimer = window.setTimeout(() => { this.askingTimer = 0; this.asking(false, true); }, ANSWER_WAIT_MS);
      if (this.visible) {
        // the map's window is up – or just at its last moment (100 %, about to go): it stays for the area being asked, no gap
        if (this.hideTimer) { clearTimeout(this.hideTimer); this.hideTimer = 0; }
        this.carry = true;
      }
      return;
    }
    // the look-up ended: the carry was only its bridge – a window still running ends by its own jobs again (train 1241:
    // a carry left set kept the window and its veil for ever), one kept only for the look-up goes now
    const kept = this.carry;
    this.carry = false;
    // nothing asked after all (built, or answered): the next ask has its own clock – never when only the look-up's time ran
    // out (the request may still be on its way: its hold counts from the same tap)
    if (!timedOut && !this.areaList.some((a) => a.state === 'requested')) this.holdFrom = 0;
    if (this.active) this.update();
    else if (this.visible && kept) this.hide();
  }
  private askingTimer = 0;
  /** When the user's look-up / ask began (asking on) – the hold counts from here, once, also across the request. */
  private holdFrom = 0;
  /** When the areas waited for were first all without the server's answer (0 = not so now). */
  private askedAt = 0;
  private answerTimer = 0;
  private unanswered() {
    const open = this.areaList.filter((a) => a.state !== 'ready' && a.state !== 'failed');
    const waiting = open.length ? open.every((a) => a.state === 'requested') : this.askingNow; // asked, no answer yet – or being looked up
    if (!waiting || this.openJobs().some((j) => j.kind === 'routing') || this.planIn) {
      this.askedAt = 0;
      if (open.length) this.holdFrom = 0; // the server answered: the next ask starts its own clock
      return false;
    }
    // one clock from the tap (captain 2026-12-12, train 1334: the look-up's 3 s and then the request's 3 s made 5.9 s)
    if (!this.askedAt) this.askedAt = this.holdFrom || performance.now();
    const left = ANSWER_WAIT_MS - (performance.now() - this.askedAt);
    if (left <= 0) return false;
    // the hold over: the window comes now – for areas the user asked for it is wanted from their first moment (mapAsked),
    // never a second wait for the faces' own timing (train 1334 under load: 4.5–5.9 s instead of 3)
    if (!this.answerTimer) this.answerTimer = window.setTimeout(() => {
      this.answerTimer = 0;
      if (!this.open || !this.boxable()) return;
      if (this.mapAsked()) this.boxWanted = true;
      if (this.boxWanted) this.show();
    }, left + 10);
    return true;
  }
  /** The faces' clock stops (the wait ended, Cancel). */
  private unface() { if (this.facing) { this.facing = false; this.faces.stop('load'); } this.boxWanted = false; }

  /** The build window's title, once the server built an area in this window (kept to its end). */
  private buildTitle: string | null = null;
  private begin() {
    // the last wait's full bar still shows: it goes now – the new wait gets its own window (never 100 → 0 in one)
    const carry = this.carry && this.visible;
    if (!carry) this.buildTitle = null; // a window carried on keeps its build title (one window, one title)
    this.carry = false;
    if (this.visible && !carry) { clearTimeout(this.hideTimer); this.hideTimer = 0; this.hide(); }
    this.active = true;
    this.since = performance.now();
    // a carried window keeps its picture and its number until the new wait's first tick (never back from it)
    if (!carry) { this.ui = null; this.drawn = this.resumed(); this.filled = this.drawn / 100; }
    this.fallbackPct = this.from = this.drawn; this.started = false;
    this.tick();
    this.tickTimer = window.setInterval(() => this.tick(), TICK_MS);
  }

  /** The handed areas' percent when this wait is for them again (none of them new), else 0. */
  private resumed(): number {
    const h = this.handed;
    const ids = this.areaList.filter((a) => a.state !== 'ready' && a.state !== 'failed').map((a) => a.id);
    if (!h || !ids.length) return 0;
    if (ids.some((id) => !h.ids.has(id))) { this.handed = null; return 0; }
    return h.pct;
  }

  /** The wait is over ([finished]: everything is there – a moment at 100 %, and what it teaches is kept). */
  private end(finished: boolean) {
    if (!this.carry) this.buildTitle = null; // a carried window goes on with its title
    // the user's ask keeps its clock while it runs (train 1334: the first map's tiles ended meanwhile and started it again)
    if (!this.carry && !this.askingNow && !this.areaList.some((a) => a.state === 'requested')) this.holdFrom = 0;
    this.active = false;
    this.unfinished = false;
    clearInterval(this.tickTimer); this.tickTimer = 0;
    clearTimeout(this.soon); this.soon = 0;
    clearTimeout(this.showTimer); this.showTimer = 0;
    this.unface();
    const r = this.started ? waitEnd(performance.now(), finished) : { full: null } as ReturnType<typeof waitEnd>;
    this.started = false;
    this.areaList = this.areaList.filter((a) => a.state !== 'ready' && a.state !== 'failed');
    if (finished) writeProgress({ shares: r.shares, check: r.check, part: r.part });
    for (const [id, j] of this.jobs) if (j.done >= j.total) this.jobs.delete(id);
    if (!this.visible || this.carry) return;
    if (finished && (r.full || this.ui)) {
      // the engine's last picture has its own title, not the one shown (the held build title, a place's): the full bar keeps
      // the title the window had – it never turns at its last moment (onboarding-smoke B1b on a slow machine, 2026-12-12)
      const shown = this.ui?.title;
      this.ui = r.full ? { ...r.full, title: shown ?? r.full.title } : { ...this.ui!, percent: 100, line: null, late: false };
      this.draw();
      this.hideTimer = window.setTimeout(() => this.hide(), 350);
    } else this.hide();
  }

  private tick() {
    if (!this.active) return;
    if (!this.started && waitEngineReady()) {
      const m = readProgress();
      waitStart(m.shares, m.check, m.part);
      this.started = true;
      this.from = this.drawn; // the engine came while the plain bar showed: on from there
    }
    const jobs = [...this.jobs.values()];
    const sum = (k: (j: Job) => boolean, f: (j: Job) => number) => jobs.filter(k).reduce((s, j) => s + f(j), 0);
    const p = this.planIn?.known || (this.boxWanted && this.planIn) ? this.planIn : null;
    // the 7th field: this browser's UTC offset at retryAt (minutes) – the engine says its local clock time („ab 9:14 Uhr“)
    const areas = this.areaList.map((a) => `${a.id}\t${a.state}\t${a.progress}\t${a.eta ?? -1}\t${a.wait ?? ''}\t${a.retryAt ?? -1}`
      + `\t${a.retryAt != null ? -new Date(a.retryAt).getTimezoneOffset() : ''}`).join('\n');
    // while the server still prepares an area its map cannot come yet: the tiles loading now are the overview's, not
    // the area's download (it comes when the area is ready – the cells' sources reload)
    const preparing = this.areasOpen();
    const ui = waitTick(performance.now(), areas, sum(() => true, (j) => (preparing && j.kind === 'map' ? 0 : j.done)), sum(() => true, (j) => j.total),
      jobs.some((j) => j.kind === 'map') || this.areaList.length > 0, jobs.some((j) => j.kind === 'routing'),
      // the routing data is written into the engine before the route: its join step waits while it downloads
      p ? (p.join ?? -1) : jobs.some((j) => j.kind === 'routing' && j.done < j.total) ? 0 : -1,
      // offline (the browser, or the map server not reachable for an area): the bar stands grey and says why
      p?.done ?? 0, p ? p.total : -1, !!p?.checking, p?.names ?? '', p?.points ?? 0,
      (typeof navigator !== 'undefined' && navigator.onLine === false) || this.areaList.some((a) => a.state === 'offline'));
    this.ui = ui ? { ...ui, percent: Math.floor(this.from + (100 - this.from) * ui.percent / 100) } : this.fallback(jobs, p);
    // paused while the browser is online: the map server answered busy / failed – said as such, never „Keine
    // Internetverbindung“ (owner 2026-11-27, the app's MapLoadUi.Kind.SERVER); the area's own words
    const said = typeof navigator !== 'undefined' && navigator.onLine === false ? null
      : this.areaList.find((a) => a.state === 'offline' && a.message && a.message !== t('maps_err_no_connection'))?.message;
    if (this.ui.paused && said) this.ui = { ...this.ui, line: said };
    // the sign says the fact too: offline only when there is no connection – a server's limit or pause keeps the map's
    // sign, as the app's window (MapLoadUi.window: WaitSign.OFFLINE only for Kind.OFFLINE)
    this.serverPause = this.ui.paused && (!!said || !!this.ui.serverHold);
    if ((!this.here || this.linkWait) && this.ui.title === t('wait_title_map')) this.ui = { ...this.ui, title: t('wait_title_map_place') };
    // one window, one title (Chriss / captain 2026-12-11): a window that said the server builds the map keeps that title
    // to its end – also while the built area's own files download after „ready“ (it never turns into „Map for your area“)
    if (this.areaList.some((a) => a.state === 'queued' || a.state === 'building')) this.buildTitle = this.ui.title;
    else if (this.buildTitle && (this.ui.title === t('wait_title_map') || this.ui.title === t('wait_title_map_place'))) this.ui = { ...this.ui, title: this.buildTitle };
    // never back from what was drawn
    if (this.ui.percent < this.drawn) this.ui = { ...this.ui, percent: this.drawn };
    if (this.visible) this.draw();
  }

  /** No engine for the window (it did not load): a plain bar by what is measured, never back, never 100 before the end. */
  private fallback(jobs: Job[], p: PlanIn | null): WaitUi {
    const total = jobs.reduce((s, j) => s + j.total, 0), done = jobs.reduce((s, j) => s + j.done, 0);
    const legs = p && p.total > 0 ? p.done / p.total : 0;
    const f = p ? (total > 0 ? 0.6 * done / total + 0.4 * legs : legs) : total > 0 ? done / total : 0;
    this.fallbackPct = Math.max(this.fallbackPct, Math.min(99, Math.floor(f * 100)));
    const route = !!p && (total === 0 || done >= total);
    return { title: t(route ? 'wait_title_route' : 'wait_title_map'), route, percent: this.fallbackPct, steps: [], line: null, paused: false, late: false };
  }

  private show() {
    if (this.visible || !this.active || this.dismissed || this.searchUp) return;
    if (this.declined && !this.areasOpen() && this.mapsOnly()) return;
    if (this.answerUp && this.mapsOnly()) return; // the line says why the asked map does not come: tiles loading beside it never cover it
    // the window's engine is still loading (a first visit): a moment more – its rows and words, not a bare bar first
    if (!waitEngineSettled() && performance.now() - this.since < ENGINE_WAIT_MS) { this.showTimer = window.setTimeout(() => { this.showTimer = 0; this.show(); }, 150); return; }
    this.tick(); // fresh: the engine may have come since the last tick
    if (!this.ui) return;
    this.visible = true;
    this.onVisible(true);
    this.draw();
  }

  private hide() {
    this.hideTimer = 0;
    this.visible = false;
    this.card?.close(); this.card = null;
    this.onVisible(false);
  }

  /** The server built a map in this window („Neue Karte für diese Gegend“, the app's MapLoadUi.newMap). */
  private get newMap() { return this.buildTitle != null && this.areasOpen(); }

  /**
   * „OK“ / Cancel: a route stops (the app's cancelRouting); map areas that load on go on beside the map (form B). [stopMap]:
   * „Abbrechen“ at a new map (Chriss 2026-12-27) – its areas stop too.
   */
  private cancel(stopMap = false) {
    const pct = this.ui?.percent ?? 0;
    const plan = this.onCancelPlan;
    // the link's plan is not in the page yet: its run stops as soon as it starts
    if (!plan && this.linkWait) { this.cancelAhead = true; this.linkCancelledAt = performance.now(); }
    const handover = this.areasOpen() && !stopMap;
    if (stopMap) this.handed = null;
    if (handover) this.handed = { ids: new Set(this.areaList.filter((a) => a.state !== 'ready' && a.state !== 'failed').map((a) => a.id)), pct: Math.max(pct, this.handed?.pct ?? 0) };
    this.dismissed = true;
    this.end(false);
    this.hide();
    if (handover) this.onHandover(pct);
    if (stopMap) this.onStopMap();
    plan?.();
  }

  /** The window's one button is „Abbrechen“: a route runs. */
  private get stops() { return !!this.planIn || this.linkWait; }

  /** The window, updated in place (a click on Cancel never falls between two windows). */
  private draw() {
    const u = this.ui;
    if (!u) return;
    this.drawn = Math.max(this.drawn, u.percent);
    const c = this.card ??= new FloatCard('waitwin', () => this.cancel(this.newMap && this.stops), () => this.cancel(true));
    c.el.dataset.pct = String(u.percent);
    // „OK“ while only maps load (the window goes, they load on – F-PLAN-33); „Abbrechen“ while a route runs: it stops it
    // – a new map beside it too; alone it has „Abbrechen“ beside „OK“ (Chriss 2026-12-27)
    const stops = this.stops;
    const now = u.steps.length > 1 ? u.steps.find((r) => r.state === 'now')?.label : undefined;
    const loads = this.active && !stops && !u.paused;
    // one bar over building, loading and joining (Chriss 2026-12-27); a route beside has the second piece (u.maps), a route
    // alone a piece per leg
    const bar = { percent: u.percent, paused: u.paused, pieces: u.pieces, filled: u.filled, running: u.running };
    if (!u.pieces) this.filled = Math.max(this.filled, u.percent / 100);
    else if (u.maps) {
      const was = this.filled * u.pieces;
      if (was > (u.filled ?? 0)) { bar.filled = was; if (was > (u.running ?? -1)) bar.running = -1; }
      this.filled = Math.max(this.filled, (u.filled ?? 0) / u.pieces);
    }
    c.set({
      title: u.title, sign: u.paused && !this.serverPause ? OFFLINE : undefined, time: u.barLabel ?? undefined,
      bar,
      status: this.size() || now, text: u.line ?? undefined,
      // the server builds the map first: why it takes longer folds out
      question: u.note ? t('maps_first_ask_longer') : undefined, answer: u.note ?? undefined,
      hint: loads ? t(this.areaList.length > 1 ? 'maps_goes_on_many' : 'maps_first_goes_on') : undefined,
      button: !this.active ? null : stops ? cancelButton() : okButton(), stop: this.active && !stops && this.newMap ? t('common_cancel') : undefined, // the last picture at 100 %: nothing to cancel
    });
    c.el.classList.toggle('done', !this.active); // … and it lets a click through to the map while it goes
    c.open();
    c.modal(this.active);
  }
}

/**
 * The map tiles of the view that are still loading, as one job: every tile seen loading counts; it is done when it is
 * there (or failed, or no longer in the view – then nobody waits for it). Read from maplibre's tile managers (no public
 * API for the tiles in view); without them the job is just "loading / loaded".
 */
export function watchTiles(map: maplibregl.Map, overlay: LoadOverlay, opens: () => boolean, failed: () => boolean = () => false) {
  const seen = new Set<string>();
  const done = new Set<string>();
  /** When each tile was first seen loading: one that never comes counts as done after [TILE_STUCK_MS], said as a problem. */
  const since = new Map<string, number>();
  let timer = 0;
  const tick = () => {
    timer = 0;
    // the view's detailed map cannot be loaded (cells.ts: left out, the red line says so): nothing to wait for
    if (failed()) { overlay.fail('tiles'); seen.clear(); done.clear(); return; }
    type Tile = { state: string; tileID?: { key?: string } };
    const managers = (map as unknown as { style?: { tileManagers?: Record<string, { _inViewTiles?: { getAllTiles?: () => Tile[] } }> } }).style?.tileManagers;
    const inView = new Set<string>();
    let known = !!managers;
    for (const [sid, m] of Object.entries(managers ?? {})) {
      const tiles = m._inViewTiles?.getAllTiles?.();
      if (!tiles) { known = false; break; }
      for (const tile of tiles) {
        const key = sid + '/' + (tile.tileID?.key ?? '');
        inView.add(key);
        // „reloading“: the tile is drawn already and only refreshed (a source reloaded) – nothing to wait for on screen
        const ready = tile.state === 'loaded' || tile.state === 'errored' || tile.state === 'reloading';
        if (!ready) { seen.add(key); if (!since.has(key)) since.set(key, performance.now()); }
        if (ready && seen.has(key)) done.add(key);
        // a tile that never comes must not hold the window – which blocks the map – for ever: it counts as there, said once
        if (!ready && !done.has(key) && performance.now() - (since.get(key) ?? performance.now()) > TILE_STUCK_MS) {
          done.add(key);
          problem('map', `tile ${key} still ${tile.state} after ${TILE_STUCK_MS / 1000} s – the wait window no longer waits for it`);
        }
      }
    }
    const loaded = map.areTilesLoaded();
    if (!known) {
      if (loaded) { overlay.finish('tiles'); } else overlay.job('tiles', 0, TILE_UNITS, 'map', opens());
    } else {
      for (const key of seen) if (!inView.has(key)) done.add(key);
      if (seen.size && (loaded || done.size >= seen.size)) {
        overlay.job('tiles', seen.size * TILE_UNITS, seen.size * TILE_UNITS, 'map', opens());
        seen.clear(); done.clear(); since.clear();
      } else if (seen.size) overlay.job('tiles', done.size * TILE_UNITS, seen.size * TILE_UNITS, 'map', opens());
    }
    if (!loaded) timer = window.setTimeout(tick, 200);
  };
  const soon = () => { if (!timer) timer = window.setTimeout(tick, 50); };
  map.on('dataloading', soon);
  map.on('data', soon);
  map.on('idle', () => { clearTimeout(timer); tick(); });
}
