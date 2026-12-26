// The app's screen-state slices on the page (rebuild phase 2, docs/design/umbau-phase-2.md): the web-ready files of
// :state (state/web-ready.txt – RoutesState, SaveDialog, the pure rules of WebRules) compiled as they are into the Wasm engine and driven here, in
// the wait window's instance on the page's own thread (waitengine.ts; the routing worker is blocked while it routes).
// The page keeps its storage and its drawing; the decisions are the app's (web/engine/…/WebState.kt). Robust first:
// until the instance is there, or when it cannot load, every call returns null – the caller keeps what it has and
// loses nothing – and a failed call is reported, never thrown at the page.
import * as maplibregl from 'maplibre-gl';
import { problem } from './diag';
import { farFlight } from './softdetail';
import { sliceExports, waitEngineLoaded } from './waitengine';

interface Slices {
  routesKeep(tours: string, recent: number, now: number, points: string, unsaved: boolean, savedId: number, newId: number): string;
  routesAfterSaved(tours: string, recent: number, now: number, savedId: number, fromId: number, points: string): string;
  routesTakePlace(tours: string, recent: number, now: number, id: number): string;
  routesToBin(tours: string, recent: number, now: number, id: number): string;
  routesRestore(tours: string, recent: number, now: number, id: number): string;
  routesTrim(tours: string, recent: number, now: number): string;
  routesRenameDraft(tours: string, recent: number, id: number, dated: string, proposed: string): string;
  routesRow(tours: string, recent: number, livePoints: number, liveLinked: number, liveUnsaved: boolean): string;
  routesOpen(fresh: boolean): string;
  routesTapSort(key: string): string;
  saveRequest(savedId: number, savedName: string, plannedIds: string, dated: string, taken: string, savedCode: string, nowCode: string): string;
  saveRequestCopy(name: string, id: number, taken: string): string;
  saveProposed(no: number, proposal: string): string;
  saveCancel(): void;
  saveConfirm(input: string, savedId: number): string;
  /** The app's LongRouteCancelCamera.after (WebRules): `[[lat, lon], …]` to fit, or null = the map stays. */
  cancelCamera(points: string, routeLine: string): string;
  /** The app's MapFlight.aboveMs (WebRules): when the flight is above the zoom of its detailed map; "null" = never. */
  flightAboveMs(lat: number, lon: number, zoom: number, toLat: number, toLon: number, toZoom: number, view: number, ms: number): string;
  /** The app's MapFlight.ms (WebRules). */
  flightMs(lat: number, lon: number, zoom: number, toLat: number, toLon: number, toZoom: number, view: number, base: number): string;
  /** The app's FlightLook (WebRules). */
  flightLook(): string;
  /** The app's WholeRoute.SETTLE_MS (WebRules). */
  wholeRouteSettleMs(): string;
  /** The app's WholeRoute.fitsFirstRoute (mode Plan, nothing shown): `true` / `false`. */
  wholeRouteFitsFirst(touchedSince: boolean, sameLine: boolean): string;
  /** The app's RoutesTab.search (WebRoutesOrder): the indices of the names (one per line) the query finds. */
  routesSearch(names: string, query: string): string;
  /** The app's RouteSort.sort: the rows' ("rank\tat\tm\ts\tup") indices in the order of the sort ("LENGTH:down"). */
  routesSort(rows: string, sort: string): string;
  /** The app's RouteSort.decode: `{ key, biggestFirst }`. */
  routesSortChoice(sort: string): string;
  /** RouteSort.Key in its order: `[{ key, dir }]`. */
  routesSortKeys(): string;
  /** The app's PlanPoints.dropIndex / shift for a drag of the Points list: `{ to, shift: [per row] }`. */
  pointsDrag(from: number, offsetPx: number, rowPx: number, count: number): string;
  /** The app's PinMenuPlace.GAP_DP / TIP_ROOM_DP: `{ gap, tipRoom }`. */
  pinMenuSizes(): string;
  /** The app's PinMenuPlace.decide: `{ kind, panPx }`. */
  pinMenuDecide(headY: number, tipY: number, menuH: number, top: number, bottom: number, gap: number, tipRoom: number, mayPan: boolean): string;
  /** The app's PinMenuPlace.cardPan. */
  pinMenuCardPan(headY: number, tipY: number, cardTop: number, top: number, tipRoom: number): string;
  /** The app's PinMenuItems.of for the add entries ("ADD_STOP,NEW_DESTINATION"): the rows' names in order. */
  pinMenuRows(main: string, pin: boolean, keep: boolean, fromMe: boolean): string;
  /** The app's PlaceAddMenu.Menu.emphasised: the tinted row's name or null. */
  addMenuEmphasised(main: string): string;
  /** The app's Format.duration of [s] seconds (My routes' row facts): a JSON string, "4 h 05 min" / "25 min". */
  formatDuration(s: number): string;
  /** The app's PlannedNumbers.time: a planned time, rounded as every planned time (under 20 min to the minute, else to 5). */
  formatPlannedDuration(s: number): string;
  /** The app's PlannedNumbers.shown: an already shown (summed) planned time, not rounded again. */
  formatShownDuration(s: number): string;
  /** The app's RouteShape.of – the row's preview line in [w] × [h] with [pad]: `{ lines, sx, sy, ex, ey }` or null.
   * [segs] = "lat,lon;lat,lon|lat,lon;…" (one "|" between two segments). */
  routeShape(segs: string, w: number, h: number, pad: number): string;
}

/** The slices are there (loaded) or will never be (failed): resolves true / false. */
export const slicesLoaded = waitEngineLoaded;
/** [slicesLoaded], but never waits longer than [ms] (a stalled download must not hold My routes or Save): false then. */
export const slicesReady = (ms = 8_000): Promise<boolean> =>
  Promise.race([slicesLoaded, new Promise<boolean>((r) => setTimeout(() => r(false), ms))]);

/** Calls slice function [fn]; its JSON answer parsed. Null = no instance, or the call failed (reported). */
export function slice<T>(fn: keyof Slices, ...args: (string | number | boolean)[]): T | null {
  const s = sliceExports() as Slices | null;
  if (!s) { problem('routes', `the app's slices are not loaded – ${fn} skipped (nothing changed)`); return null; }
  try {
    const out = (s[fn] as (...a: unknown[]) => string | void)(...args);
    return (typeof out === 'string' ? JSON.parse(out) : true) as T;
  } catch (e) {
    problem('routes', `slice call ${fn} failed – nothing changed`, e);
    return null;
  }
}

/** For the flight that starts now: the app's MapFlight.ms from the map's view to [center] (lon, lat) at [zoom]; [base] = a short move, also until the instance is there. */
export function flightMs(map: maplibregl.Map, center: maplibregl.LngLatLike, zoom: number, base: number): number {
  if (!sliceExports()) return base;
  const c = map.getCenter(), to = maplibregl.LngLat.convert(center), box = map.getContainer();
  const way = [c.lat, c.lng, map.getZoom(), to.lat, to.lng, zoom, Math.max(box.clientWidth, box.clientHeight)] as const;
  const ms = slice<number>('flightMs', ...way, base) ?? base;
  farFlight(map, to, slice<number>('flightAboveMs', ...way, ms));
  return ms;
}

let settle: number | null = null;
/**
 * The app's WholeRoute.SETTLE_MS (read once). Until the instance is there – the first route can come before it – the
 * same 500 ms, unreported: nothing is lost by it, the fit only waits.
 */
export function settleMs(): number {
  if (settle == null && sliceExports()) settle = slice<number>('wholeRouteSettleMs');
  return settle ?? 500;
}

/**
 * The app's WholeRoute.fitsFirstRoute (MapViewSlice.fitFirstRoute asks it): fit the first route after the settle wait –
 * not when the map was touched meanwhile or the plan moved on. Without the instance (the first route can come before
 * it): the same two conditions by hand, unreported – nothing is lost, it is only a camera move.
 */
export function fitsFirstRoute(touchedSince: boolean, sameLine: boolean): boolean {
  if (!sliceExports()) return !touchedSince && sameLine;
  return slice<boolean>('wholeRouteFitsFirst', touchedSince, sameLine) === true;
}

// ---- ids: the slices know tours by number; the page's plans have string ids. One number per plan for this page ----
const numbers = new Map<string, number>();
const names: string[] = [''];
/** The number of the stored plan [key] ("d:<id>" a Zuletzt draft, "s:<id>" a saved route), the same all page long. */
export function numOf(key: string): number {
  let n = numbers.get(key);
  if (n == null) { n = names.length; names.push(key); numbers.set(key, n); }
  return n;
}
/** Back from [numOf]; null = none (-1) or unknown. */
export const keyOf = (n: number): string | null => (n > 0 && n < names.length ? names[n] : null);

/** One plan as the slice's store lists it (WebState.parseTours): a line. Tabs / line ends in a name become spaces. */
export function tourLine(key: string, draft: boolean, deletedAt: number | null | undefined, at: number, name: string, points: string): string {
  return [numOf(key), draft ? 1 : 0, deletedAt ?? -1, Math.round(at), name.replace(/[\t\n\r]/g, ' '), points].join('\t');
}

/** What a My routes action of the slice wrote: [writes] for the page's store, [recent] the Zuletzt place now. */
export interface RoutesAnswer<R> { result: R; recent: number; /** The tour that holds the plan a keep just wrote (RoutesState.keptAs, -1 = none). */ kept?: number; writes: ({ op: 'bin'; id: number; ms: number } | { op: 'unbin' | 'gone'; id: number }
  | { op: 'rename'; id: number; name: string } | { op: 'draft'; id: number; draft: boolean })[] }

/** Save's name dialog as the slice holds it: [no] = which opening, [kind] NEW / OVERWRITE / COPY. */
/** [copy]: a new route made of the saved one whose kind changed – its name is a copy's, no place proposal replaces it. */
export interface SaveAsk { no: number; kind: 'NEW' | 'OVERWRITE' | 'COPY'; name: string; routeId: number; copy?: boolean }
/** What the dialog's Save decided (SaveFlow.Write). */
export interface SaveWrite { write: 'NEW' | 'OVERWRITE' | 'COPY'; routeId: number; name: string }
