/// <reference lib="webworker" />
// The routing engine in a Web Worker: the app's own Kotlin + BRouter, compiled to Wasm by TeaVM (web/engine).
// It fetches what BRouter reads – the profiles once, the rd5 1° parts a plan needs via HTTP range (the phone's rule,
// Rd5Parts.forCorridor, decided inside the engine) – then routes. The page never blocks while it computes.
import type { EngineRequest, EngineReply, RouteStats } from './types';
import { fetchPacked } from '../b64';
import { tourText } from '../tourtext';
import { LegStoreIdb } from './legstore';
import { dataFits, heapNeedMb } from './heapfit';

declare const __BUILD_ID__: string;
const BUILD = typeof __BUILD_ID__ === 'string' ? __BUILD_ID__ : 'dev';

interface WasmEngine {
  init(root: string): void;
  setLanguage(lang: string): string;
  putFile(path: string, data: Int8Array): void;
  partsNeeded(points: string, activity: string): string;
  /** Routing data [points] need, there is some, and it is not here (Engine.dataMissing). */
  partsMissing(points: string, activity: string): boolean;
  putLayout(tile: string, index: Int8Array, tail: Int8Array): void;
  noTile(tile: string): void;
  putPart(tile: string, index: number, data: Int8Array): boolean;
  writeParts(): void;
  route(points: string, activity: string, sac: number): string;
  plan(points: string, activity: string, sac: number, pinned: string, names: string, rounds: number): string;
  planKept(points: string, activity: string, sac: number, pinned: string, names: string): string;
  planIdle(points: string, activity: string, sac: number, pinned: string, anchors: string): string;
  historySnap(routed: string, snapped: string): void;
  planCode(points: string, activity: string, sac: number, pinned: string, names: string, title: string, anchors: string, trails: number): string;
  anchorsNow(): string;
  historyReplace(before: string, after: string): void;
  anchorsLive(points: string, kept: string): string;
  planArrive(points: string, json: string): void;
  planParse(text: string): string;
  edit(op: string, points: string, index: number, to: number): string;
  rows(points: string, names: string): string;
  placePreview(points: string, lat: number, lon: number): string;
  searchAddArea(key: string, dir: string): number;
  searchHasArea(key: string): boolean;
  searchTowns(data: Int8Array): void;
  search(text: string, lat: number, lon: number, route: string, category: string): string;
  searchOnline(text: string, answer: string, category: string): string;
  searchCategories(): string;
  searchReset(): void;
  keptState(home: string, favourites: string, code: string): string;
  routePointCode(name: string, lat: number, lon: number): string;
  keptApply(home: string, favourites: string, op: string, code: string): string;
  keptStart(home: string, favourites: string, recent: string, all: boolean, lat: number, lon: number, fresh: boolean): string;
  keptStarTapped(code: string, on: boolean): string;
  recentAdd(recent: string, code: string, text: string): string;
  keptForSearch(home: string, favourites: string, recent: string): string;
  searchSubmitted(text: string, category: string): string;
  insertIndex(points: string, lat: number, lon: number, lineSnapM: number): number;
  historyRecord(before: string, after: string): void;
  historyStep(op: string, points: string): string;
  historyState(): string;
  historyExport(): string;
  historyImport(text: string): void;
  gesture(menuOpen: boolean, marker: number, poi: boolean, planEmpty: boolean, onPosition: boolean): string;
  pointMenu(index: number, count: number, isPlace: boolean, roundTrip: boolean, points: string, keep: boolean): string;
  planMovesWith(points: string): string;
  fromMeBlocked(status: string, hasFix: boolean): string;
  googleMaps(name: string, lat: number, lon: number, label: string): string;
  poiMenu(kind: string, name: string, ele: string, lat: number, lon: number): string;
  gpx(name: string, activity: string, sac: number, points: string, names: string): string;
  activities(): string;
  problems(): string;
  longRoute(points: string, activity: string, multiDay: boolean): string;
  planCancel(cause: string, points: string, activity: string, sac: number, why: string): string;
  runHead(points: string, activity: string, sac: number, askLong: boolean, pinned: string): string;
  runLongAnswer(yes: boolean, points: string): void;
  runEnd(gen: number, outcome: string, rounds: number, names: string): void;
  settleStep(names: string): string;
  runSlowAnswer(wait: boolean): void;
  runPlanAnyway(points: string): void;
  runRoutedBefore(points: string): void;
  gpxRead(data: Int8Array, fileName: string, activity: string, sac: number): string;
  planFromTrack(track: string, activity: string, sac: number): string;
  importBegin(track: string): void;
  importLoad(answered: number, asked: number, bytes: number, total: number, ms: number): void;
  trackReasons(stretches: string, activity: string, sac: number): string;
  trackToPlan(plan: string, segments: string, waypoints: string, activity: string, sac: number): string;
  paceSet(hike: string, bike: string): string;
  paceChoices(activity: string): string;
  planTime(points: string, activity: string, sac: number): string;
  rangeStats(points: string, activity: string, sac: number, fromM: number, toM: number): string;
  mapTexts(): string;
  suggest(op: string, json: string): string;
  planCodeTour(points: string, activity: string, sac: number, pinned: string, names: string, title: string, tour: string, anchors: string,
    trails: number, ends: string, facts: boolean): string;
  legsWanted(points: string, activity: string, sac: number): string;
  legGive(name: string, text: string): void;
  /** The phone's leg store bounds (LegFiles.MAX_FILES / MAX_BYTES): `{"files":…,"bytes":…}`. */
  legLimits(): string;
  legsTaken(): string;
  legText(name: string): string;
  legsLast(): string;
  detourStart(): string;
  detourAt(i: number): string;
  detourGaps(names: string): string;
}

/** Small synchronous calls the page may make by name (the app's pure UI rules – see client.ts). */
const CALLS = new Set(['planArrive', 'anchorsCounting', 'historyReplace', 'historyRecord', 'historySnap', 'historyStep', 'historyState', 'historyImport', 'gesture', 'pointMenu', 'planMovesWith', 'placeMenu', 'placeEdit', 'holdOnMap', 'placeBeside', 'locateLabel', 'fromMeBlocked', 'googleMaps', 'poiMenu', 'gpx', 'activities',
  // web UI rules (WebUi.kt): route name proposal (Save), POI kind filters (Map content)
  'routeName', 'poiKinds', 'poiFilter', 'poiHidden',
  // the most points a plan code holds (PlanCode.MAX_POINTS): over it the page saves, shares and keeps nothing
  'planMaxPoints',
  // the online search's request (the app's OwnSearchProvider.query – the page sends exactly this)
  'onlineQuery', 'onlineWait', 'searchSubmitted',
  // the app's map look per activity (map/ActivityLayers.kt): layer visibility + hiking band filter
  'activityLayers',
  // the app's pace setting (WebPace.kt): set the two levels, the drop-down's pace section, the last plan's time again
  'paceSet', 'paceChoices', 'planTime', 'rangeStats',
  // the app's plan rules before routing (WebPlanRules.kt): long-route question, what Cancel does
  'longRoute', 'planCancel',
  // the route run's head (the app's PlanRecalcState.begin + RouteRun in WebPlanChain): asked before each run
  'runHead', 'runLongAnswer', 'runEnd', 'runSlowAnswer', 'runPlanAnyway', 'runRoutedBefore',
  // the browser's routing speed + memory for the long-leg question (RouteCost, owner 2026-11-27)
  'costSet', 'costFactor',
  // the idle settling of a plan with detour points (WebApi.settleStep – the app's PlanSettle, one leg a call)
  'settleStep',
  // the app's texts for map areas on demand and waits (WebMaps.kt)
  'mapTexts',
  // plan sync (WebSync.kt – the app's com.onpath.app.sync)
  'syncPairNew', 'syncPairParse', 'syncKeys', 'syncNewId', 'syncNewDevice', 'syncList', 'syncDevices', 'syncState', 'syncLimits', 'syncSave',
  'syncRename', 'syncDelete', 'syncHello', 'syncForget', 'syncApply', 'syncOutbox', 'syncAcked',
  // A-017 folders (web-sync.md): JOIN, role, tracks, push only on Save
  'syncOutboxOf', 'syncHelloAs', 'syncHelloTours', 'syncPeek', 'syncJoinBlob', 'syncHelloId', 'syncRebase', 'syncSaveTrack', 'syncTrackFit', 'syncTrackGpx', 'syncTrackLine',
  // moving tours between folders is not an edit (owner 2026-11-12): never stamped newer
  'syncTake',
  // My routes (owner 2026-11-13): the star (field 9) and a Zuletzt draft's activity line
  'syncSetFavourite', 'syncPlanFacts',
  // sync fields 7 / 8 (web-sync.md): Save with this engine's routing; the diagnostics line
  'syncSaveRouted', 'syncItemDerived', 'routingInfo', 'planRetryAsked',
  // Share: QR code only up to the app's PlanLinks.QR_MAX_POINTS (share.ts)
  'shareQrMax',
  // the detour hint (WebApi detourStart / detourAt / detourGaps – the app's PlanDetourCheck), point by point after a route
  'detourStart', 'detourAt', 'detourGaps',
  // the app's search chips and a fresh search (WebSearch.kt: SearchKinds.Category, SearchSession's kept list)
  'searchCategories', 'searchReset',
  // kept places and „Zuletzt gesucht“ (WebKept.kt – the app's SavedPlaces / SearchStore.addRecent, owner 2026-11-15)
  'keptState', 'routePointCode', 'keptApply', 'keptStart', 'keptStarTapped', 'recentAdd', 'keptForSearch',
  // kept places ⇄ the sync (web-sync.md: the shared PlaceSync)
  'syncPlacesExport', 'syncPlacesImport', 'syncPlacesChanged', 'syncPlaceItems', 'syncPlacesForget',
  // the phone unpaired itself (its hello deleted – the app's guard)
  'syncPhoneGone',
  // the app's shared rules wired since main 2e50efbc: mailbox restart (M4), save as copy (H3), route names, route fit
  'syncRestart', 'saveKeepsOtherEdit', 'planNewRouteName', 'planCopyName', 'routeFirst', 'routeFitAfterPlace', 'markedTrailsSet', 'trackReasons',
  // multi-day tours (WebDays.kt, stages 2 + 3): days, rules R1–R7, a pasted hotel, the trim and the append of a GPX track
  'daysView', 'daysRule', 'hotelText', 'trackCut', 'trackAppend', 'importBegin', 'importLoad']);

declare const TeaVM: { wasmGC: { load(url: string): Promise<{ exports: WasmEngine }> } };

let base = '';
let segments = '';
let lang = 'en'; // the text language (Txt.setLanguage), from the page's config before the engine loads
let packed = false; // preview host: rd5 published as <name>.b64.txt (see packed.ts)
/** Tests only (?slowRoute=ms): the router held this long before it routes and at every leg – a slow router, blocking the
 * worker like BRouter on a 600 km plan (robust-smoke 9: the calculation phase of the load card, Cancel). 0 = off. */
let slowMs = 0;
/** Tests only (?slowDetour=ms): each step of the detour check held this long – a check that runs long (stop-smoke). */
let slowDetourMs = 0;
/** The browser's JS heap limit in MB (config heapMb – Chromium's jsHeapSizeLimit); 0 = not known (Firefox, Safari). */
let heapMb = 0;
/** Routing data bytes put into the engine by this worker (they stay in its memory): the memory check counts them too. */
let loadedBytes = 0;
const hold = () => { if (!slowMs) return; const end = performance.now() + slowMs; while (performance.now() < end) { /* expected: a test's slow router */ } };
const loadMs = { engine: 0 };

/**
 * The engine, loaded once. The promise is kept (not only the result): the page's first calls arrive while the Wasm
 * file is still loading, and each would otherwise load its own engine – parts stored in one were then missing in the
 * other ("part does not fit its index" on a slow line).
 */
let loading: Promise<WasmEngine> | null = null;
function getEngine(): Promise<WasmEngine> {
  if (loading) return loading;
  const p = (async () => {
    const t0 = performance.now();
    // ?v=<build>: a new page never runs an old engine (or old profiles) from a cache (version.ts)
    await import(/* @vite-ignore */ new URL('engine/onpath-web-engine.wasm-runtime.js?v=' + BUILD, base).href);
    const { exports } = await TeaVM.wasmGC.load(new URL('engine/onpath-web-engine.wasm?v=' + BUILD, base).href);
    exports.init('/onpath');
    exports.setLanguage(lang); // the page's language (i18n.ts) for the app's texts the engine writes
    try { const l = JSON.parse(exports.legLimits()); legStore.setLimits(Number(l.files), Number(l.bytes)); }
    catch (e) { note('routing', 'Leg store: no bounds from the engine – legs are not stored', e); }
    const list: string[] = await (await fetch(new URL('brouter/index.json?v=' + BUILD, base))).json();
    await Promise.all(list.map(async (f) => {
      const buf = await (await fetch(new URL('brouter/' + f + '?v=' + BUILD, base))).arrayBuffer();
      exports.putFile('assets/brouter/' + f, new Int8Array(buf));
    }));
    loadMs.engine = performance.now() - t0;
    return exports;
  })();
  // a failed load (network blip) is not kept: the next request loads again (review 2026-11-01, web B1)
  p.catch(() => { if (loading === p) loading = null; });
  loading = p;
  return p;
}

/**
 * Keeps [p] in [cache] under [key] while it is running or succeeded; a failure (network blip, HTTP 429 / 5xx) is
 * forgotten, so the next plan downloads again instead of getting the same error until a reload (review 2026-11-01, web B1).
 */
function keep<T>(cache: Map<string, Promise<T>>, key: string, p: Promise<T>): Promise<T> {
  cache.set(key, p);
  p.catch(() => { if (cache.get(key) === p) cache.delete(key); });
  return p;
}

/** A download that failed for a reason that may pass (offline, timeout, 429, 5xx) – tried once more after a moment. */
class Transient extends Error {}

/** The page stopped this download on purpose (Abbrechen, a newer edit – owner 2026-11-27 „Laden stoppt auch“). */
const isAbort = (e: unknown) => (e as { name?: string } | null)?.name === 'AbortError';

/** How long a busy server (429) is waited for in all before the part counts as failed (Chriss 2026-12-09: a long GPX). */
const BUSY_MAX_MS = 180_000;
/** The wait the server asks for (Retry-After: seconds or a date), else [fallback]; never more than a minute. */
function retryAfter(r: Response, fallback: number): number {
  const h = r.headers.get('Retry-After');
  const s = h != null && /^\d+$/.test(h.trim()) ? Number(h) * 1000 : h ? Date.parse(h) - Date.now() : NaN;
  return Math.min(60_000, Math.max(500, Number.isFinite(s) ? s : fallback));
}
/** [ms] of waiting that ends early when [signal] aborts (Abbrechen) – then it throws the abort. */
function wait(ms: number, signal?: AbortSignal | null): Promise<void> {
  return new Promise((done, fail) => {
    if (signal?.aborted) { fail(signal.reason ?? new DOMException('aborted', 'AbortError')); return; }
    const t = setTimeout(() => { signal?.removeEventListener('abort', stop); done(); }, ms);
    const stop = () => { clearTimeout(t); fail(signal?.reason ?? new DOMException('aborted', 'AbortError')); };
    signal?.addEventListener('abort', stop, { once: true });
  });
}

/**
 * fetch that waits out a busy server: HTTP 429 → the Retry-After it names (else 1.5 s, doubling up to 20 s), again until
 * the data comes or [BUSY_MAX_MS] have passed (a long GPX import asks for many parts at once – the map server's doorman
 * answers 429; Chriss 2026-12-09); 5xx and a network failure → once more after 1.5 s. An abort is never tried again.
 */
async function fetchRetry(url: string, init?: RequestInit): Promise<Response> {
  const start = Date.now();
  let backoff = 1500;
  for (let attempt = 0; ; attempt++) {
    try {
      if (segments && url.startsWith(segments)) await segmentsSlot(init?.signal);
      const r = await fetch(url, init);
      if (r.status === 429) {
        const ms = retryAfter(r, backoff);
        if (Date.now() - start + ms > BUSY_MAX_MS) throw new Transient(`${url}: HTTP 429 for ${Math.round((Date.now() - start) / 1000)} s`);
        await wait(ms, init?.signal);
        backoff = Math.min(20_000, backoff * 2);
        continue;
      }
      if (r.status >= 500 && attempt === 0) { await wait(1500, init?.signal); continue; }
      if (r.status >= 500) throw new Transient(`${url}: HTTP ${r.status}`);
      return r;
    } catch (e) {
      if (e instanceof Transient || attempt > 0 || isAbort(e)) throw e; // an abort (Abbrechen) is never tried again
      await wait(1500, init?.signal); // expected: offline for a moment – once more
    }
  }
}

/**
 * The page's own brake on the routing data (captain): at most [SEGMENTS_PER_MINUTE] go out in any
 * minute, the rest wait their turn – far below what the host lets through per IP (web/host wrangler.toml SEGMENTS_RATE), so
 * a household's page and phones never run into its 60-s 429. Each request (also a retry) takes a slot.
 */
const SEGMENTS_PER_MINUTE = 25;
const segmentsSent: number[] = [];
let segmentsQueue: Promise<void> = Promise.resolve();
function segmentsSlot(signal?: AbortSignal | null): Promise<void> {
  const turn = segmentsQueue.then(async () => {
    for (;;) {
      const now = Date.now();
      while (segmentsSent.length && segmentsSent[0] <= now - 60_000) segmentsSent.shift();
      if (segmentsSent.length < SEGMENTS_PER_MINUTE) { segmentsSent.push(now); return; }
      await wait(segmentsSent[0] + 60_000 - now + 5, signal);
    }
  });
  segmentsQueue = turn.catch(() => {}); // an aborted wait gives its place to the next
  return turn;
}

/** Whole files: the packed preview host (base64, no ranges) and servers that ignore ranges. Kept as promises, so
 * a prefetch and a plan asking at the same time download once. */
const whole = new Map<string, Promise<Uint8Array | null>>();

/**
 * Bytes [from, to] of a file. Uses an HTTP range request; a server that ignores ranges (answers 200 with the whole
 * file, e.g. a simple static host for a small test area) still works – the file is kept once and sliced.
 */
async function range(url: string, from: number, to: number, onBytes?: (n: number) => void, signal?: AbortSignal): Promise<{ bytes: Uint8Array; total: number } | null> {
  if (packed && !whole.has(url)) keep(whole, url, fetchPacked(url));
  let all = await whole.get(url);
  if (whole.has(url) && !all) return null;
  if (!all) {
    const r = await fetchRetry(url, { headers: { Range: `bytes=${from}-${to}` }, signal });
    if (r.status === 404) return null;
    if (r.status === 206) {
      const total = Number((r.headers.get('Content-Range') ?? '').split('/')[1] ?? NaN);
      return { bytes: await body(r, onBytes), total };
    }
    if (r.status !== 200) throw new Error(`${url}: HTTP ${r.status}`);
    all = new Uint8Array(await r.arrayBuffer());
    whole.set(url, Promise.resolve(all));
  }
  return { bytes: all.slice(from, Math.min(to, all.length - 1) + 1), total: all.length };
}

/** A response's bytes; with [onBytes] read as they come, so the page can show how far a part is (the load overlay). */
async function body(r: Response, onBytes?: (n: number) => void): Promise<Uint8Array> {
  if (!onBytes || !r.body) return new Uint8Array(await r.arrayBuffer());
  const reader = r.body.getReader();
  const chunks: Uint8Array[] = [];
  let n = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value); n += value.length; onBytes(value.length);
  }
  const out = new Uint8Array(n);
  let o = 0;
  for (const c of chunks) { out.set(c, o); o += c.length; }
  return out;
}

/**
 * Parts asked for within the same moment, one range request per file for those side by side (captain 2026-12-09:
 * Chriss' 2 716 km import asked 46 single ranges in 0.1 s). A gap of parts nobody
 * asked for is fetched along only when it is small ([GAP_MAX] bytes; those bytes are dropped). Only asks with the same
 * [AbortSignal] share a request (Abbrechen stops one plan's downloads, never another's).
 */
const GAP_MAX = 256 * 1024;
type PartAsk = { tile: string; from: number; to: number; signal?: AbortSignal; onBytes?: (n: number) => void;
  done: (b: Uint8Array | null) => void; fail: (e: unknown) => void };
let partAsks: PartAsk[] = [];
function partRange(tile: string, from: number, to: number, onBytes?: (n: number) => void, signal?: AbortSignal): Promise<Uint8Array | null> {
  return new Promise((done, fail) => {
    partAsks.push({ tile, from, to, signal, onBytes, done, fail });
    if (partAsks.length === 1) setTimeout(sendPartAsks, 0); // the asks of this moment (one plan's parts come together)
  });
}
function sendPartAsks() {
  const asks = partAsks; partAsks = [];
  const groups = new Map<string, PartAsk[]>();
  for (const a of asks) {
    const g = groups.get(a.tile) ?? []; g.push(a); groups.set(a.tile, g);
  }
  for (const list of groups.values()) {
    list.sort((a, b) => a.from - b.from);
    let run: PartAsk[] = [];
    for (const a of list) {
      const last = run[run.length - 1];
      if (last && (a.signal !== last.signal || a.from - last.to - 1 > GAP_MAX)) { void fetchRun(run); run = []; }
      run.push(a);
    }
    if (run.length) void fetchRun(run);
  }
}
/** One range for [run] (sorted, same file and signal); each ask gets its own bytes, its progress as they come. */
async function fetchRun(run: PartAsk[]) {
  const from = run[0].from, to = Math.max(...run.map((a) => a.to));
  let seen = 0; // bytes of the run received so far: handed to the asks whose span they fall in
  const onBytes = (n: number) => {
    const a0 = seen, a1 = seen + n; seen = a1;
    for (const a of run) {
      const s = Math.max(a0, a.from - from), e = Math.min(a1, a.to - from + 1);
      if (e > s) a.onBytes?.(e - s);
    }
  };
  try {
    const got = await range(new URL(run[0].tile, segments).href, from, to, onBytes, run[0].signal);
    for (const a of run) a.done(got ? got.bytes.slice(a.from - from, a.to - from + 1) : null);
  } catch (e) { for (const a of run) a.fail(e); }
}

/** End offsets of the 25 parts (low 48 bits of each big-endian long in the 200-byte index). */
function partEnds(index: Uint8Array): number[] {
  const v = new DataView(index.buffer, index.byteOffset, 200);
  const ends: number[] = [];
  for (let i = 0; i < 25; i++) ends.push(Number(v.getBigUint64(i * 8) & 0xffffffffffffn));
  return ends;
}

const layoutLoads = new Map<string, Promise<number[] | null>>();
const partLoads = new Map<string, Promise<number>>();
/** Bytes each part download has received so far (tile#i), and the parts that are settled (in the engine, empty or failed). */
const partGot = new Map<string, number>();
const partSettled = new Set<string>();
/** The plans waiting for parts, told when bytes arrive (each throttles itself). */
const byteListeners = new Set<() => void>();
const heard = () => { for (const f of byteListeners) f(); };

/** The tile's part layout (its head and tail go to the engine once); null when there is no such file. */
function layout(e: WasmEngine, tile: string, signal?: AbortSignal): Promise<number[] | null> {
  let p = layoutLoads.get(tile);
  if (!p) {
    p = (async () => {
      const url = new URL(tile, segments).href;
      const head = await range(url, 0, 199, undefined, signal);
      // no data there: BRouter answers "no routing data"; the engine knows it is no missing data (the routing-data notice)
      if (!head) { e.noTile(tile); return null; }
      const ends = partEnds(head.bytes);
      const tail = await range(url, ends[24], head.total - 1, undefined, signal);
      e.putLayout(tile, new Int8Array(head.bytes.buffer), new Int8Array(tail?.bytes.buffer ?? new ArrayBuffer(0)));
      return ends;
    })();
    keep(layoutLoads, tile, p);
  }
  return p;
}

/**
 * The routing data bytes [points] still need (parts not in the engine yet – sizes from the files' own index; the small
 * layouts are fetched for it). For the memory check before a plan (heapfit.ts).
 */
async function newDataBytes(e: WasmEngine, points: string, activity: string, signal?: AbortSignal): Promise<number> {
  const need: [string, number][] = JSON.parse(e.partsNeeded(points, activity));
  const ends = await Promise.all(need.map(([tile]) => layout(e, tile, signal).catch(() => null)));
  let sum = 0;
  need.forEach(([tile, i], k) => {
    const en = ends[k];
    if (!en || partSettled.has(tile + '#' + i)) return;
    sum += Math.max(0, en[i] - (i === 0 ? 200 : en[i - 1]));
  });
  return sum;
}

/**
 * Fetches the parts [points] need that the engine does not have yet (each part once, also when a prefetch and a plan
 * ask at the same time). Returns bytes downloaded by this call.
 */
async function ensureParts(e: WasmEngine, points: string, activity: string, onNeed?: (bytes: number, done: number) => void,
  given?: [string, number][], signal?: AbortSignal): Promise<number> {
  // the phone's corridor for the activity (OfflineCorridor: 10 km on foot, 20 km by bike; '' = not known → the largest);
  // [given] = the parts a caller worked out itself (round-trip suggestions: all within reach of the start)
  const need: [string, number][] = given ?? JSON.parse(e.partsNeeded(points, activity));
  let stop = () => {};
  if (onNeed) {
    // what is still to download (the layouts are small and fetched first), so the page can say how far it is (the load
    // overlay's percent): the sizes come from the files' own index – an honest total, no guess. A part another request
    // is downloading (the prefetch) counts too: this plan waits for it as well.
    const ends = await Promise.all(need.map(([tile]) => layout(e, tile, signal).catch(() => null)));
    const open = new Map<string, number>();
    need.forEach(([tile, i], k) => {
      const en = ends[k], key = tile + '#' + i;
      if (!en || partSettled.has(key)) return;
      const size = Math.max(0, en[i] - (i === 0 ? 200 : en[i - 1]));
      if (size > 0) open.set(key, size);
    });
    const total = [...open.values()].reduce((a, b) => a + b, 0);
    if (total > 0) {
      const got = () => [...open].reduce((sum, [key, size]) => sum + (partSettled.has(key) ? size : Math.min(size, partGot.get(key) ?? 0)), 0);
      let last = 0;
      const tell = () => { const now = performance.now(); if (now - last < 100) return; last = now; onNeed(total, got()); };
      onNeed(total, got());
      byteListeners.add(tell);
      stop = () => { byteListeners.delete(tell); onNeed(total, total); };
    }
  }
  const sizes = await Promise.all(need.map(([tile, i]) => {
    const k = tile + '#' + i;
    let p = partLoads.get(k);
    if (!p) {
      partGot.set(k, 0);
      p = (async () => {
        try {
          // a layout another (now stopped) run was loading: fetched again for this run, not lost
          const ends = await layout(e, tile, signal).catch((err) => (isAbort(err) && !signal?.aborted ? layout(e, tile, signal) : Promise.reject(err)));
          if (!ends) return 0;
          const start = i === 0 ? 200 : ends[i - 1];
          if (ends[i] <= start) return 0; // empty part (sea / no ways)
          const bytes = await partRange(tile, start, ends[i] - 1, (n) => { partGot.set(k, (partGot.get(k) ?? 0) + n); heard(); }, signal);
          if (!bytes) return 0;
          const part = { bytes };
          if (!e.putPart(tile, i, new Int8Array(part.bytes.buffer))) {
            partLoads.delete(k); // a later plan may try again
            throw new Error(`${tile} part ${i} does not fit its index (${part.bytes.length} bytes, expected ${ends[i] - start})`);
          }
          loadedBytes += part.bytes.length;
          return part.bytes.length;
        } finally { partSettled.add(k); partGot.delete(k); heard(); }
      })();
      keep(partLoads, k, p);
      // expected: a failed part is reported by noPart below; it is not settled for the next plan, which tries it again
      p.catch(() => { partSettled.delete(k); });
      return p.catch((err) => noPart(tile, i, err));
    }
    // someone else's download – counted there; one a stopped run started (Abbrechen) is fetched again for this run
    return p.then(() => 0, (err) => (isAbort(err) && !signal?.aborted ? ensureParts(e, '', '', undefined, [[tile, i]], signal) : noPart(tile, i, err)));
  })).finally(stop);
  return sizes.reduce((a, b) => a + b, 0);
}

/**
 * A track's import: its bar (the shared ImportBar, in the engine) runs from the first request on – which files, how big
 * their parts are, then the bytes – and goes on with the routing (Chriss 2026-12-30: 45 s of loading without a sign).
 */
function importLoading(e: WasmEngine, id: number, points: string) {
  const g = globalThis as unknown as { onpathPlanProgress?: (text: string) => void };
  const t0 = performance.now();
  // the bar's word goes out at once; other requests of this worker run in between, so it is set only for the call
  // (still „download“: nothing routes yet, so Cancel stops the loading and keeps this worker, client.ts dropPlans)
  const tell = (f: () => void, bytes = 0, done = 0) => { const before = g.onpathPlanProgress;
    g.onpathPlanProgress = (text) => reply({ id, ok: true, progress: { phase: 'download', bytes, done, text } });
    try { f(); } finally { g.onpathPlanProgress = before; } };
  const load = (answered: number, asked: number, done: number, bytes: number) => tell(() => e.importLoad(answered, asked, done, bytes, performance.now() - t0), bytes, done);
  tell(() => e.importBegin(points));
  load(0, 1, 0, 0);
  return {
    async layouts(activity: string, signal: AbortSignal) {
      const tiles = [...new Set((JSON.parse(e.partsNeeded(points, activity)) as [string, number][]).map(([tile]) => tile))];
      let n = 0;
      // a file's layout that fails is told and tried again by ensureParts
      await Promise.all(tiles.map((tile) => layout(e, tile, signal).catch(() => null).then(() => load(++n, tiles.length, 0, 0))));
    },
    bytes: (bytes: number, done: number) => load(1, 1, done, bytes),
  };
}

/**
 * A part that could not be downloaded (offline, server busy): a track's import makes no plan then (Engine.partsMissing –
 * the app's „still loading – try again“); a plan goes on without it – the engine then draws a
 * straight line with the app's grey "Map loads when online" line (RoutingDataNotice NOT_YET), never "Planning failed:
 * TypeError…". The next plan tries the part again (it is not kept as failed).
 */
function noPart(tile: string, i: number, err: unknown): number {
  if (isAbort(err)) return 0; // expected: the page stopped the run (Abbrechen) – a half part is not kept, the next run fetches it
  console.warn(`[Problems] WARN routing: ${tile} part ${i} not downloaded – planned without it`, err);
  return 0;
}

/**
 * After a track's import without all its routing data („The map for this tour is still loading – try again in a moment“):
 * the missing parts are asked for again by themselves, after [fetchRetry]'s pauses, as long as it waits for a busy server.
 * The next try joins these downloads. Still failing at the end (offline): that try asks again itself and says the same.
 * Abbrechen and a newer import stop it.
 */
let missingLoad: AbortController | null = null;
async function loadMissing(e: WasmEngine, points: string, activity: string) {
  const ctl = new AbortController(), id = -1; // no request of the page's (their ids begin at 1)
  missingLoad?.abort(); missingLoad = ctl;
  const start = Date.now();
  try {
    for (let pause = 1500; e.partsMissing(points, activity) && Date.now() - start < BUSY_MAX_MS; pause = Math.min(20_000, pause * 2)) {
      loads.set(id, ctl);
      await wait(pause, ctl.signal);
      await ensureParts(e, points, activity, undefined, undefined, ctl.signal);
    }
  } catch (err) { if (!isAbort(err)) note('routing', 'Routing data for a track not loaded again', err); }
  finally { if (missingLoad === ctl) { missingLoad = null; loads.delete(id); } }
}

/** A whole file (the packed preview host keeps binaries as base64 text). Null when it is not there. */
async function fileBytes(url: string): Promise<Uint8Array | null> {
  if (packed && !url.endsWith('.geojson')) return fetchPacked(url);
  const r = await fetchRetry(url);
  return r.ok ? new Uint8Array(await r.arrayBuffer()) : null;
}

const indexing = new Map<string, Promise<void>>();
/** One map area into the app's search index: its POIs, base map (peaks, places) and overlays (trail names). */
function indexArea(e: WasmEngine, key: string, dir: string): Promise<void> {
  let p = indexing.get(key);
  if (!p) {
    p = (async () => {
      const folder = 'search/' + key.replace(/[^\w-]/g, '_');
      await Promise.all(['pois.geojson', 'base.pmtiles', 'overlays.pmtiles'].map(async (f) => {
        const b = await fileBytes(dir + f);
        if (b) e.putFile(folder + '/' + f, new Int8Array(b.buffer, b.byteOffset, b.length));
      }));
      e.searchAddArea(key, '/onpath/' + folder);
    })();
    keep(indexing, key, p);
  }
  return p;
}

// ---- the finished legs in the browser (legstore.ts – IndexedDB; the engine's WebLegStore decides what counts) ----
/** Problems of this worker's own (the leg store), sent with the next answer to the page's problem log. */
const notes: { area: string; message: string; detail: string }[] = [];
const note = (area: string, message: string, e?: unknown) => {
  notes.push({ area, message, detail: e == null ? '' : e instanceof Error ? `${e.name}: ${e.message}` : String(e) });
};
const legStore = new LegStoreIdb((m, e) => note('routing', m, e));

/** Before a plan: its legs not in the engine's memory, read from the browser and handed over (fresh or not – the engine checks). */
async function legsIn(e: WasmEngine, points: string, activity: string, sac: number): Promise<number> {
  try {
    const names: string[] = JSON.parse(e.legsWanted(points, activity, sac));
    const got = await legStore.read(names);
    for (const [n, text] of got) e.legGive(n, text);
    return got.size;
  } catch (err) { note('routing', 'Leg store: legs not handed over – routed again', err); return 0; }
}

/** After an answer: the legs the engine routed (or kept under snapped points) into the browser. */
let legsWriting: Promise<void> = Promise.resolve();
function legsOut(e: WasmEngine) {
  try {
    const names: string[] = JSON.parse(e.legsTaken());
    if (!names.length) return;
    const legs = names.map((n) => [n, e.legText(n)] as [string, string]).filter(([, t]) => t);
    legsWriting = legsWriting.then(() => legStore.write(legs));
  } catch (err) { note('routing', 'Leg store: routed legs not taken – routed again next time', err); }
}

/** Plans the page dropped (a newer edit, Neu, Abbrechen) while they still waited for routing data: never routed. */
const dropped = new Set<number>();
/** The routing-data downloads of each plan still waiting for them: a drop stops them (owner 2026-11-27 „Laden stoppt auch“). */
const loads = new Map<number, AbortController>();
/** The calls that change the undo / redo history: their reply carries it, for a fresh worker (client.ts restart). */
// planCancel: its Undo / Redo is a step; the run* calls: the route run's memory travels with it („Plan anyway“, why not routed,
// an open „Weiter warten?“ – WebPlanChain.runExport)
const HISTORY = new Set(['planArrive', 'historyReplace', 'historyRecord', 'historySnap', 'historyStep', 'historyImport', 'planCancel',
  'runHead', 'runLongAnswer', 'runEnd', 'runSlowAnswer', 'runPlanAnyway', 'runRoutedBefore']);

self.onmessage = async (ev: MessageEvent<EngineRequest>) => {
  const req = ev.data;
  if (req.type === 'drop') { dropped.add(req.target); loads.get(req.target)?.abort(); return; } // no answer: the page already stopped waiting
  if (req.type === 'stopLoads') { for (const c of loads.values()) c.abort(); return; }
  try {
    if (req.type === 'config') {
      base = req.base; segments = req.segments; packed = !!req.packed; lang = req.lang ?? 'en'; slowMs = req.slowMs ?? 0; slowDetourMs = req.slowDetourMs ?? 0;
      heapMb = req.heapMb ?? 0;
      let e: WasmEngine;
      try { e = await getEngine(); } catch (err) {
        // the browser cannot compile the engine (Safari < 18.2 has no WasmGC): no reload helps – the page says so
        const unsupported = err instanceof WebAssembly.CompileError || err instanceof WebAssembly.LinkError ||
          typeof WebAssembly.validate !== 'function';
        reply({ id: req.id, ok: false, error: String(err), unsupported });
        return;
      }
      reply({ id: req.id, ok: true, stats: { engineLoadMs: loadMs.engine } as RouteStats, problems: JSON.parse(e.problems()) });
      return;
    }
    const e = await getEngine();
    if (req.type === 'legsGive') {
      // a stopped / crashed worker's finished legs (the page kept them from its progress replies): into the browser's leg
      // store, so the next plan (planKept, or a new run) reads them instead of routing them again
      try { await legStore.write(req.legs); } catch (err) { note('routing', 'Leg store: a stopped run\'s legs not kept – routed again', err); }
      reply({ id: req.id, ok: true });
      return;
    }
    if (req.type === 'encode') {
      const p = req.plan;
      const names = Object.entries(p.names).map(([i, n]) => `${i}\t${n.replace(/[\t\n]/g, ' ')}`).join('\n');
      const pts = p.points.map(([la, lo]) => `${la.toFixed(6)},${lo.toFixed(6)}`).join(';');
      const anchors = p.live ? e.anchorsLive(pts, p.anchors ?? '') : p.anchors ?? '';
      // a multi-day tour carries its days and night marks (tourText, WebDays.parseTour)
      // its own marked-trails level (-1 = none, an old plan's); the open plan's day ends are worked out from its line, a stored one's carried
      const trails = p.trails ?? -1;
      reply({ id: req.id, ok: true, code: p.tour ? e.planCodeTour(pts, p.activity, p.sac, p.pinned.join(','), names, p.title ?? '', tourText(p.tour), anchors,
        trails, p.live ? '' : p.ends ?? '', !!p.derived)
        : e.planCode(pts, p.activity, p.sac, p.pinned.join(','), names, p.title ?? '', anchors, trails) });
      return;
    }
    if (req.type === 'parse') {
      reply({ id: req.id, ok: true, shared: JSON.parse(e.planParse(req.text)) });
      return;
    }
    if (req.type === 'edit') { reply({ id: req.id, ok: true, text: e.edit(req.op, req.points, req.index, req.to) }); return; }
    if (req.type === 'rows') { reply({ id: req.id, ok: true, text: e.rows(req.points, req.names) }); return; }
    if (req.type === 'placePreview') { reply({ id: req.id, ok: true, text: e.placePreview(req.points, req.lat, req.lon) }); return; }
    if (req.type === 'searchAreas') {
      for (const a of req.areas) await indexArea(e, a.key, a.dir);
      reply({ id: req.id, ok: true });
      return;
    }
    if (req.type === 'searchTowns') {
      const r = await fetchRetry(new URL('search/towns.bin?v=' + BUILD, base).href);
      if (!r.ok) throw new Error(`town list: HTTP ${r.status}`);
      e.searchTowns(new Int8Array(await r.arrayBuffer()));
      reply({ id: req.id, ok: true });
      return;
    }
    if (req.type === 'search') { reply({ id: req.id, ok: true, text: e.search(req.text, req.lat, req.lon, req.route, req.category ?? '') }); return; }
    if (req.type === 'searchOnline') { reply({ id: req.id, ok: true, text: e.searchOnline(req.text, req.answer, req.category ?? '') }); return; }
    if (req.type === 'call') {
      if (!CALLS.has(req.fn)) throw new Error(`unknown engine call ${req.fn}`);
      const fn = (e as unknown as Record<string, (...a: unknown[]) => unknown>)[req.fn];
      // the long-leg question counts a leg kept in the browser as routed: the stored legs are read first (as before a plan)
      if (req.fn === 'runHead') await legsIn(e, String(req.args[0]), String(req.args[1]), Number(req.args[2]));
      if (req.fn === 'detourAt' && slowDetourMs) { const end = performance.now() + slowDetourMs; while (performance.now() < end) { /* expected: a test's slow check */ } }
      const out = fn(...req.args);
      reply({ id: req.id, ok: true, text: out == null ? '' : String(out), history: HISTORY.has(req.fn) ? e.historyExport() : undefined,
        anchors: HISTORY.has(req.fn) ? e.anchorsNow() : undefined });
      // the legs kept under the snapped points (the plan as saved), each settled leg; after a run's end the pieces its
      // support points cut from a long leg (owner 2026-11-27 – a reload routes them from the browser's store)
      if (req.fn === 'historySnap' || req.fn === 'settleStep' || req.fn === 'runEnd') legsOut(e);
      return;
    }
    if (req.type === 'prefetch') {
      // the routing data around the map view, while the user looks at the map (the first plan then starts at once)
      const ctl = new AbortController(); // Abbrechen stops it too (stopLoads)
      loads.set(req.id, ctl);
      let bytes = 0;
      try { bytes = await ensureParts(e, `${req.lat.toFixed(6)},${req.lon.toFixed(6)}`, '', undefined, undefined, ctl.signal); } // no plan yet: the largest corridor
      finally { loads.delete(req.id); }
      reply({ id: req.id, ok: true, stats: { bytesFetched: bytes } as RouteStats });
      return;
    }
    if (req.type === 'insert') {
      reply({ id: req.id, ok: true, index: e.insertIndex(req.points, req.lat, req.lon, req.lineSnapM) });
      return;
    }
    if (req.type === 'gpxRead') {
      // GPX import (WebImport.kt – the app's GpxParser + SportType)
      reply({ id: req.id, ok: true, text: e.gpxRead(new Int8Array(req.data.buffer, req.data.byteOffset, req.data.length), req.fileName, req.activity, req.sac) });
      return;
    }
    if (req.type === 'suggest') { await suggest(e, req); return; }
    if (req.type === 'planFromTrack' && req.segments != null && req.isPlan) {
      // an exported plan GPX: the app's TrackToPlanState takes its own points – nothing to route, no routing data
      reply({ id: req.id, ok: true, text: e.trackToPlan(req.plan ?? '', req.segments, req.waypoints ?? '[]', req.activity, req.sac),
        problems: JSON.parse(e.problems()) });
      return;
    }
    if (req.type === 'planIdle') {
      // Meine Touren's quiet route (plans.ts idle fill, Chriss 2026-12-13): no download at all – the engine answers
      // {missing} when a part of the corridor is not here; the legs it routes go to the browser's store like a plan's
      await legsIn(e, req.points, req.activity, req.sac);
      if (dropped.delete(req.id)) { reply({ id: req.id, ok: false, error: 'dropped', cancelled: true }); return; }
      reply({ id: req.id, ok: true, progress: { phase: 'route' } }); // from here it can be stopped (client.ts dropPlans)
      const json = e.planIdle(req.points, req.activity, req.sac, req.pinned, req.anchors);
      reply({ id: req.id, ok: true, plan: JSON.parse(json), problems: JSON.parse(e.problems()) });
      legsOut(e);
      return;
    }
    if (req.type === 'plan' && req.kept) {
      // only the legs routed already (the leg store – a stopped run's legs were given to it), the rest straight: nothing
      // downloaded, nothing routed (Abbrechen / a crashed run, owner 2026-11-29 12:52). Only the files' small layouts: a
      // stored leg is used only while its data has the version it had (WebLegStore – the layout says the tile's date)
      try { await newDataBytes(e, req.points, req.activity); } catch (err) { note('routing', 'Kept legs: the routing data\'s dates not read', err); }
      await legsIn(e, req.points, req.activity, req.sac);
      reply({ id: req.id, ok: true, plan: JSON.parse(e.planKept(req.points, req.activity, req.sac, req.pinned ?? '', req.names ?? '')),
        problems: JSON.parse(e.problems()) });
      return;
    }
    const t0 = performance.now();
    const ctl = new AbortController();
    loads.set(req.id, ctl);
    let fetched = 0;
    try {
      if (req.type === 'plan' && heapMb > 0) {
        // Chromium: the routing data must fit the JS heap – out of memory there takes the whole tab down (heapfit.ts)
        const more = await newDataBytes(e, req.points, req.activity ?? '', ctl.signal);
        if (!dataFits(loadedBytes + more, heapMb)) {
          note('routing', `Plan refused before its download: ${Math.round((loadedBytes + more) / 1e6)} MB routing data need ` +
            `~${Math.round(heapNeedMb(loadedBytes + more))} MB of a ${heapMb} MB heap`);
          reply({ id: req.id, ok: false, error: 'memory', memory: true });
          return;
        }
      }
      const track = req.type === 'planFromTrack' ? importLoading(e, req.id, req.points) : null;
      if (track) await track.layouts(req.activity ?? '', ctl.signal);
      fetched = await ensureParts(e, req.points, req.activity ?? '', (bytes, done) => { if (track) track.bytes(bytes, done);
        else reply({ id: req.id, ok: true, progress: { phase: 'download', bytes, done } }); }, undefined, ctl.signal);
    } finally { loads.delete(req.id); }
    if (dropped.delete(req.id)) { reply({ id: req.id, ok: false, error: 'dropped', cancelled: true }); return; } // superseded while downloading
    if (req.type === 'plan') reply({ id: req.id, ok: true, progress: { phase: 'route' } });
    if (req.type === 'planFromTrack') {
      // a shown track → plan (the app's TrackToPlan): the routing data along the whole track first, like the app
      e.writeParts();
      reply({ id: req.id, ok: true, progress: { phase: 'route' } }); // from here it can be stopped (client.ts dropPlans)
      const gp = globalThis as unknown as { onpathPlanProgress?: (text: string) => void };
      gp.onpathPlanProgress = (text) => reply({ id: req.id, ok: true, progress: { phase: 'legs', text } }); // "37.2 %"
      try {
      reply({ id: req.id, ok: true, text: req.segments != null
        ? e.trackToPlan(req.plan ?? '', req.segments, req.waypoints ?? '[]', req.activity, req.sac)
        : e.planFromTrack(req.points, req.activity, req.sac), stats: { bytesFetched: fetched } as RouteStats,
        problems: JSON.parse(e.problems()) });
      } finally { gp.onpathPlanProgress = undefined; }
      void loadMissing(e, req.points, req.activity ?? '');
      // its legs into the browser like a plan's (owner 2026-11-26: a tour made from a track, opened again, routed every leg)
      legsOut(e);
      return;
    }
    // the plan's legs kept in the browser (a reopened tour, a reload): read before routing – the router then skips them
    const tl = performance.now();
    const legsRead = req.type === 'plan' ? await legsIn(e, req.points, req.activity, req.sac) : 0;
    const legsMs = performance.now() - tl;
    if (dropped.delete(req.id)) { reply({ id: req.id, ok: false, error: 'dropped', cancelled: true }); return; }
    const t1 = performance.now();
    e.writeParts(); // new parts into the local rd5 files (once per plan, not per part)
    const storeMs = performance.now() - t1;
    // the engine's progress while it plans (WebApi planProgress): the legs routed of the legs to route – the wait
    // window's steps (WebWait, the app's RouteWait)
    const g = globalThis as unknown as { onpathPlanProgress?: (text: string) => void };
    g.onpathPlanProgress = req.type === 'plan' ? (text) => {
      const j = JSON.parse(text) as { done: number; total: number };
      // the legs finished so far go to the page with the report (a message leaves even while the router goes on): a run
      // stopped (Abbrechen) or crashed later keeps them (owner 2026-11-29 12:52); queued for the store as after the run
      let legs: [string, string][] | undefined;
      if (j.done > 0) {
        try {
          const names: string[] = JSON.parse(e.legsTaken());
          legs = names.map((n) => [n, e.legText(n)] as [string, string]).filter(([, t]) => t);
          if (legs.length) { const l = legs; legsWriting = legsWriting.then(() => legStore.write(l)); } else legs = undefined;
        } catch (err) { note('routing', 'Leg store: a finished leg not taken – routed again next time', err); }
      }
      reply({ id: req.id, ok: true, progress: { phase: 'legs', text: '', done: j.done, total: j.total, legs } });
      hold();
    } : undefined;
    let json: string;
    try {
      if (req.type === 'plan') hold();
      json = req.type === 'plan' ? e.plan(req.points, req.activity, req.sac, req.pinned ?? '', req.names ?? '', req.rounds ?? 0) : e.route(req.points, req.activity, req.sac);
    } finally { g.onpathPlanProgress = undefined; }
    const t2 = performance.now();
    const legs = req.type === 'plan' ? { ...JSON.parse(e.legsLast()), read: legsRead, readMs: Math.round(legsMs) } : undefined;
    reply({
      id: req.id, ok: true, [req.type === 'plan' ? 'plan' : 'result']: JSON.parse(json),
      stats: { engineLoadMs: loadMs.engine, fetchMs: t1 - t0 - legsMs, storeMs, routeMs: t2 - t1 - storeMs, bytesFetched: fetched, legs },
      problems: JSON.parse(e.problems()),
    });
    if (req.type === 'plan') legsOut(e);
  } catch (err) {
    reply({ id: req.id, ok: false, error: String(err) });
  }
};

// ---- round-trip suggestions (WebSuggest.kt, docs/design/tour-suggestions.md stage 3) ----
const suggestFiles = new Map<string, Promise<void>>();
let suggestSettings: Promise<void> | null = null;

/** The method's numbers (tools/suggest-poc/settings.json, copied at build time) – once per engine. */
function settingsFor(e: WasmEngine): Promise<void> {
  if (!suggestSettings) {
    const p = (async () => {
      const r = await fetchRetry(new URL('suggest/settings.json?v=' + BUILD, base).href);
      if (!r.ok) throw new Error(`suggest settings: HTTP ${r.status}`);
      e.putFile('assets/suggest/settings.json', new Int8Array(await r.arrayBuffer()));
    })();
    p.catch(() => { if (suggestSettings === p) suggestSettings = null; });
    suggestSettings = p;
  }
  return suggestSettings;
}

/**
 * One map cell's suggest file ([root]cells/f2/10/x/y/<version>/suggest.bin, the cell's current version) into the
 * engine; a cell without one (not built, or built before the suggest layer) stays without – the engine then says
 * „Die Karte wird hier gerade aktualisiert“. Each cell once per page (a failed read is tried again next time).
 */
function suggestCell(e: WasmEngine, root: string, x: number, y: number): Promise<void> {
  const key = `${x}/${y}`;
  let p = suggestFiles.get(key);
  if (!p) {
    p = (async () => {
      const dir = new URL(`cells/f2/10/${x}/${y}/`, root).href;
      const cur = await fetchRetry(dir + 'current.json', { cache: 'no-cache' });
      if (cur.status === 404) return; // no map here
      if (!cur.ok) throw new Transient(`cell ${key}: current.json HTTP ${cur.status}`);
      const version = ((await cur.json()) as { version?: string }).version;
      if (!version) return;
      const b = await fileBytes(`${dir}${version}/suggest.bin`);
      if (b) e.putFile(`suggest/10-${x}-${y}/suggest.bin`, new Int8Array(b.buffer, b.byteOffset, b.length));
    })();
    keep(suggestFiles, key, p);
  }
  return p.catch((err) => console.warn(`[Problems] WARN suggest: suggest file of cell ${key} not read`, err));
}

async function suggest(e: WasmEngine, req: Extract<EngineRequest, { type: 'suggest' }>) {
  const t0 = performance.now();
  await settingsFor(e);
  const need: { parts: [string, number][]; cells: [number, number][]; error?: string } = JSON.parse(e.suggest('need', req.wish));
  if (need.error) { reply({ id: req.id, ok: true, text: JSON.stringify({ error: need.error }) }); return; }
  const progress = (bytes: number, done: number) => reply({ id: req.id, ok: true, progress: { phase: 'download', bytes, done } });
  const [fetched] = await Promise.all([ensureParts(e, '', '', progress, need.parts),
    ...need.cells.map(([x, y]) => suggestCell(e, req.cells, x, y))]);
  if (dropped.delete(req.id)) { reply({ id: req.id, ok: false, error: 'dropped', cancelled: true }); return; }
  reply({ id: req.id, ok: true, progress: { phase: 'route' } });
  const t1 = performance.now();
  const text = e.suggest('run', req.wish);
  const t2 = performance.now();
  reply({ id: req.id, ok: true, text, stats: { engineLoadMs: loadMs.engine, fetchMs: t1 - t0, routeMs: t2 - t1, bytesFetched: fetched },
    problems: JSON.parse(e.problems()) });
}

function reply(r: EngineReply) {
  if (notes.length) r = { ...r, notes: notes.splice(0) }; // the worker's own problems ride along to the page's log
  (self as unknown as DedicatedWorkerGlobalScope).postMessage(r);
}
