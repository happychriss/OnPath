import type { Tour } from '../tourtext';
export type Activity = 'BIKE_TOURING' | 'BIKE_TREKKING' | 'EBIKE' | 'MTB' | 'EMTB' | 'HIKE';

export type EngineRequest =
  | { id: number; type: 'config'; base: string; segments: string; packed?: boolean; lang?: string; slowMs?: number; slowDetourMs?: number;
      /** The browser's JS heap limit in MB (Chromium's performance.memory.jsHeapSizeLimit); 0 = not told (Firefox, Safari). */
      heapMb?: number }
  // [kept] = only the legs routed already, the rest straight (Abbrechen / a crashed run – WebApi.planKept): nothing downloaded
  | { id: number; type: 'route' | 'plan'; points: string; activity: Activity; sac: number; pinned?: string; names?: string; rounds?: number; kept?: boolean }
  /** Meine Touren's quiet route of a saved plan (plans.ts idle fill, WebApi.planIdle): only on routing data already here –
   *  nothing downloaded; [anchors] = the plan's own (the parsed code's text, "" = none). */
  | { id: number; type: 'planIdle'; points: string; activity: Activity; sac: number; pinned: string; anchors: string }
  /** Legs a stopped worker had routed (its progress replies): into the browser's leg store of the fresh worker. */
  | { id: number; type: 'legsGive'; legs: [string, string][] }
  | { id: number; type: 'encode'; plan: SharedPlan }
  | { id: number; type: 'parse'; text: string }
  | { id: number; type: 'edit'; op: string; points: string; index: number; to: number }
  | { id: number; type: 'rows'; points: string; names: string }
  | { id: number; type: 'searchTowns' }
  | { id: number; type: 'searchAreas'; areas: { key: string; dir: string }[] }
  | { id: number; type: 'search'; text: string; lat: number; lon: number; route: string; category: string }
  | { id: number; type: 'searchOnline'; text: string; answer: string; category: string }
  | { id: number; type: 'placePreview'; points: string; lat: number; lon: number }
  | { id: number; type: 'prefetch'; lat: number; lon: number }
  | { id: number; type: 'call'; fn: string; args: (string | number | boolean)[] }
  | { id: number; type: 'insert'; points: string; lat: number; lon: number; lineSnapM: number }
  | { id: number; type: 'gpxRead'; data: Uint8Array; fileName: string; activity: Activity; sac: number }
  // [segments] / [waypoints] / [plan] given = the track panel's „Als Plan übernehmen“ (WebTrackToPlan: the app's
  // TrackToPlanState); [isPlan] = an exported plan GPX (its points come back as they are – no routing data needed)
  | { id: number; type: 'planFromTrack'; points: string; activity: Activity; sac: number; plan?: string; segments?: string;
      waypoints?: string; isPlan?: boolean }
  // round-trip suggestions (suggest.ts): the wish as JSON (WebSuggest.kt), [cells] = the map store root (cells/f2/…)
  | { id: number; type: 'suggest'; wish: string; cells: string }
  /** The page dropped plan [target] (superseded): skip it if it has not started routing yet. No answer. */
  | { id: number; type: 'drop'; target: number }
  /** Abbrechen (owner 2026-11-27 „Laden stoppt auch“): every routing-data download stops, the map view's prefetch too. */
  | { id: number; type: 'stopLoads' };

/** A plan as it travels in a QR code or link (the app's SharedPlan / PlanCode). */
export interface SharedPlan {
  points: [number, number][]; activity: Activity; sac: number;
  pinned: number[]; names: Record<string, string>; title: string | null;
  /** A multi-day tour (WebDays.kt): days, limits, night marks; null / missing = a normal plan. */
  tour?: Tour | null;
  /** The hidden via points with their profile (the engine's text, detour-stitch.md): carried along, never read here. */
  anchors?: string | null;
  /** Its own „Markierten Wegen folgen“ level 0..2 (PlanCode tag 8); null / missing = this browser's setting. */
  trails?: number | null;
  /** The open day ends it came with (PlanCode tag 9, the engine's text): carried along for a plan that is not open, never read here. */
  ends?: string | null;
  /** This is the open plan: the worker takes its anchors as they are by then, [anchors] only if the plan has moved on. */
  live?: boolean;
  /** The code leaves the page (Save, a link): with the day numbers (plan code tag 10) – never for the page's own compares. */
  derived?: boolean;
}

export interface PlanResult {
  error: string | null;
  /** Legs not worked out (an engine failure, never a „no route“): "again" = once more by itself, "ask" = „Erneut versuchen“ (NotRoutedRetry). */
  retry?: 'again' | 'ask' | null;
  distanceM: number; ascentM: number; descentM: number; timeS: number; difficulty: string; ms: number;
  /** Why the badge is raised (RouteSummary.Rating.because), or null. */
  because: string | null;
  /** The plan sheet's texts from the app's Format: "4 h 36 min", "12.5 km", "↑ 842 m  ↓ 310 m  ·  max 954 m". */
  texts: { time: string; distance: string; climb: string };
  /** The app's amber route warning line (RouteWarnings.text) and its "On this route" rows, or null / []. */
  warning: string | null;
  spots: { title: string; detail: string; zoom: number | null; line: [number, number][] }[];
  /** The route's ferry crossings [lat, lon] (RouteWarnings.ferryLines): drawn as a ferry over the route line. */
  ferries?: [number, number][][];
  wayTypes: [string, number][]; surfaces: [string, number][];
  /** [direct] = a leg under 20 m without a way, counted as the direct line (DirectLegs): drawn red dashed, said in [directText]. */
  legs: { straight: boolean; direct?: boolean; noWay?: boolean; points: [number, number, number | null][] }[];
  /** The red sentence for a direct leg (the app's DirectLegs.text), or null. */
  directText?: string | null;
  /** The app's ProfileData (null = not enough elevation: "No elevation data"). */
  /** up: metres climbed to each point with the plan's 10 m filter (the engine's ProfileData.climbAlong). */
  /** total: the whole way's metres – more than the last dist where the way ends without heights (ProfileData.total). */
  profile: { total?: number; dist: number[]; ele: number[]; up?: number[]; steep: number[]; /** the area's colour: short stretches joined (ProfileData.fillSteps) */ fill?: number[] } | null;
  /** The plan points after snapping (the app's PlanResult.points, same order as asked); [moved] = some point moved. */
  points: [number, number][]; moved: boolean;
  /** Points the route does not reach or skips (the app's PlanGaps via PlanResult.gaps): the red line + grey pieces. */
  gaps: { text: string | null; gaps: { index: number; point: [number, number]; end: [number, number]; show: [number, number, number] }[] };
  /** The app's RoutingDataNotice: routing data missing → the plain grey line [noticeText] instead of the router's error. */
  notice: 'LOADING' | 'NOT_YET' | null; noticeText: string | null;
  /** The rating's level for the badge colour (RouteSummary.Difficulty): easy / moderate / difficult. */
  level?: 'easy' | 'moderate' | 'difficult';
  /** The engine failed unexpectedly (WebApi.plan's catch-all): no plan; [detail] only for the diagnostics. */
  failed?: boolean; detail?: string;
  /** The time limit was reached after this many periods (SlowPlan): the page asks "Weiter warten?". */
  slow?: number;
  /** After an activity / T level change the route differs noticeably: the app's grey "New route for … – check it". */
  changed: string | null;
  /** The app's BreakdownRules: the summary line and the bars' parts [key, label, colour, metres]. */
  breakdown: { line: string; ways: [string, string, string, number][]; surfaces: [string, string, string, number][] };
}

export interface RouteResult {
  error?: string;
  distanceM: number; ascentM: number; descentM: number; durationS: number; timeS: number; ms: number;
  wayTypes: [string, number][]; surfaces: [string, number][];
  points: [number, number, number | null][];
}

export interface RouteStats { engineLoadMs: number; fetchMs: number; storeMs?: number; routeMs: number; bytesFetched: number;
  /** A plan's legs (WebLegStore): routed by the router, not routed (memory or the browser's store), of them fresh from
   * the browser's store; read = legs read from IndexedDB in readMs (fresh or not). */
  legs?: { routed: number; cached: number; stored: number; read: number; readMs: number } }

export interface EngineReply { id: number; ok: boolean; result?: RouteResult; plan?: PlanResult; index?: number; code?: string; text?: string; shared?: SharedPlan | null; stats?: RouteStats; problems?: string[]; error?: string;
  /** Sent before the answer while a request waits (worker → page): routing data to download, then routing. */
  progress?: Progress;
  /** config only: the engine cannot run in this browser (no WasmGC / Wasm exceptions – a CompileError / LinkError). */
  unsupported?: boolean;
  /** A plan the page dropped (superseded): never routed, or its worker was stopped (client.ts restart). */
  cancelled?: boolean;
  /**
   * A plan refused before anything was downloaded: its routing data needs more memory than this browser's JS heap has
   * (Chromium – an engine out of memory there takes the whole tab down, the page cannot catch it).
   */
  memory?: boolean;
  /** After a call that changed the undo / redo history: the history as text (Engine.historyExport), for a fresh worker. */
  history?: string;
  /** With [history]: the open plan's anchors as the engine keeps them now ("" = none). */
  anchors?: string;
  /** Problems the worker met itself (the leg store's IndexedDB) – for the page's problem log (diag.ts). */
  notes?: { area: string; message: string; detail: string }[] }
/** What a plan waits for: the routing data under it ([bytes] still to download when it started, [done] of them
 * received so far – sizes from the rd5 files' index), then the router. */
export type Progress = { phase: 'download'; bytes: number; done: number; /** A GPX track's import: its bar while the data loads, "3.4 %". */ text?: string } | { phase: 'route' }
  /** A plan: [done] of [total] legs to route (the wait window's steps); a GPX track's import (loading, then routing): [text] "37.2 %". */
  | { phase: 'legs'; text: string; done?: number; total?: number;
      /** The legs finished since the last report (leg store name, text): kept by the page – a stopped or crashed worker's
       *  finished legs stay (owner 2026-11-29 12:52) */
      legs?: [string, string][] };

/** One row of the Points list (the app's PlanPoints.rows). */
export interface PointRow { i: number; role: 'START' | 'STOP' | 'GOAL'; name: string; legM: number | null; /** metres from the start along the route (its place on the profile), null without a line */ atM: number | null; approx: boolean; loop: boolean;
  /** The app's PlanPoints.roleText / legText: the role under the name (null = none) and "+2.3 km" / "~850 m" / "↺ 1.2 km". */
  roleText: string | null; legText: string | null }
/** roundTrip: the plan is one; canRoundTrip / canReverse: the plan row's switches as the app's PlanUi (onpath.private#40). */
export interface PointRows { roundTrip: boolean; canRoundTrip?: boolean; canReverse?: boolean; rows: PointRow[] }

/** One search result (the app's SearchHit, with the app's row texts). */
export interface Hit {
  id: string; title: string; name: string | null; kind: string; lat: number; lon: number;
  subtitle: string; /** before the distance, the distance, after it */ parts?: string[]; address: string | null; glyph: string; /** The map's pictogram of the kind (KindSigns, an SVG path); none: the glyph. */ sign?: string; color: string; online: boolean;
  /** The place as the app's SearchStore line – what a kept place / „Zuletzt gesucht“ stores (keptplaces.ts). */
  code?: string;
  /** Shared into OnPath (the app's Place.shared): „Zuletzt gesucht“ shows the share sign. */
  shared?: boolean;
  /** A park's area [west, south, east, north] (the app's Place.extent): picking it fits the whole park. */
  extent?: [number, number, number, number];
}
/** The place card's "Add to route" line (the app's AddPreview). */
/** What adding a place does (the app's AddPreview / placeCardUi): button text, reason, index; or its role when planned. */
export interface PlacePreview {
  index?: number; existing?: number; /** WaypointInsertion.Kind: START, DESTINATION, VIA_ON_LINE, VIA_BEST_FIT, ON_THE_WAY */ kind?: string; label?: string; subtitle: string; addIsStart?: boolean; addIsDestination?: boolean;
  /** Where adding it would join the route (WaypointInsertion.joinPoint) – the candidate's dashed preview line; null without a route. */
  join?: [number, number] | null;
}
