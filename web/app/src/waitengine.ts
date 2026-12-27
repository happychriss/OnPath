// The wait window's engine: the app's shared progress math (core domain/WaitProgress.kt via WebWait.kt) in a second
// instance of the Wasm engine on the page's own thread. The routing worker cannot do it: BRouter blocks it while it
// routes, and the window's bar must move every half second meanwhile (never standing). Only the wait calls are used
// here – the instance holds no routing data. The app's screen-state slices run in it too (WebState.kt, slices.ts): the
// page's thread is where My routes and Save's dialog live. Robust first: until it is loaded, or when it cannot load, the window still
// shows a bar that never goes back (fallback below), and a failed call is reported, never thrown at the page.
import { problem } from './diag';

declare const __BUILD_ID__: string;
const BUILD = typeof __BUILD_ID__ === 'string' ? __BUILD_ID__ : 'dev';

export interface WaitStepUi { label: string; state: 'done' | 'now' | 'later' }
export interface WaitUi { title: string; route: boolean; percent: number; steps: WaitStepUi[]; line: string | null; paused: boolean; late: boolean;
  /** A sentence under the title (the server builds the map first – the engine's WebWait note). */
  note?: string | null;
  /** The bar in pieces (the app's step bar, owner 2026-11-27, no percent): pieces drawn (0 = one plain bar), how many are
   *  filled (the running one partly when measured), the piece with the calm indeterminate bar (-1 = none). */
  pieces?: number; filled?: number; running?: number;
  /** Two pieces: the maps' one bar, then the route (the app's flow window). */
  maps?: boolean;
  /** A limit of the map server starts no build (doorman wait "day" / "off"): the paused window, its line the engine's words – the map's sign, never offline. */
  serverHold?: boolean;
  /** The time left at the bar's right end, „7 min“ (Chriss 2026-12-06, Fassung C – the app's barLabel); null = none. */
  barLabel?: string | null }
export interface WaitEnd { full: WaitUi | null; shares?: string; check?: string; part?: string }

interface Exports {
  setLanguage(lang: string): string;
  waitStart(shares: string, check: string, part: string): void;
  waitTick(now: number, areas: string, dlDone: number, dlTotal: number, map: boolean, routing: boolean, join: number,
    routeDone: number, routeTotal: number, checking: boolean, names: string, points: number, paused: boolean): string;
  waitEnd(now: number, finished: boolean): string;
  waitEstimate(seconds: number): void;
  /** The three faces of waiting (the app's WaitForm via WebWaitFaces): "NOTHING" / "LOOP" / "BOX". */
  waitForm(waitedMs: number, background: boolean, menu: boolean, question: boolean, paused: boolean, map: boolean): string;
  /** "LOOP_MS,BOX_MS" (WaitForm). */
  waitLimits(): string;
  /** The background map's sign (WebBgSign / MapBackground.label): "text\tLOOK\tturning\topens", "" = none. */
  bgSign(areas: string, notice: boolean, now: number, routing: boolean): string;
  /** The pill's top (WaitPillPlace). */
  waitPillTop(top: number, bottom: number, width: number, pillW: number, pillH: number, hasDot: boolean, dotX: number, dotY: number, gap: number): number;
  /** The app's screen-state slices (WebState.kt) – slices.ts drives them. */
  WebStateApi: unknown;
}
declare const TeaVM: { wasmGC: { load(url: string): Promise<{ exports: Exports }> } };

let ex: Exports | null = null;
let failed = false;
let settle: (ok: boolean) => void = () => {};
/** Resolves once the instance loaded (true) or could not load (false). */
export const waitEngineLoaded: Promise<boolean> = new Promise((r) => { settle = r; });
/** The instance's slice exports (WebState.kt, slices.ts), null until it loaded. */
export const sliceExports = (): unknown => ex?.WebStateApi ?? null;
/** How long the instance took to load (ms; −1 = not yet) – for the tests and the diagnostics. */
export let loadMs = -1;

/** Loads the instance once (after the page's engine, so the two do not compete for the first second). */
export async function loadWaitEngine(base: string, lang: string): Promise<void> {
  if (ex || failed) return;
  const t0 = performance.now();
  try {
    const g = globalThis as unknown as { TeaVM?: unknown };
    if (!g.TeaVM) await import(/* @vite-ignore */ new URL('engine/onpath-web-engine.wasm-runtime.js?v=' + BUILD, base).href);
    const { exports } = await TeaVM.wasmGC.load(new URL('engine/onpath-web-engine.wasm?v=' + BUILD, base).href);
    exports.setLanguage(lang);
    ex = exports;
    loadMs = Math.round(performance.now() - t0);
    console.info(`[wait] the window's engine ready in ${loadMs} ms`);
    settle(true);
  } catch (e) {
    failed = true;
    problem('progress', 'The wait window engine did not load – the window shows a plain bar', e);
    settle(false);
  }
}

/** The instance is there (the window's rows and words come from it). */
export const waitEngineReady = () => !!ex;
/** Loaded or given up: the window need not wait for it any longer. */
export const waitEngineSettled = () => !!ex || failed;

function guard<T>(what: string, f: (e: Exports) => T, fallback: T): T {
  if (!ex) return fallback;
  try { return f(ex); } catch (e) {
    problem('progress', `wait engine: ${what} failed`, e);
    return fallback;
  }
}

export const waitStart = (shares: string, check: string, part: string) => guard('start', (e) => e.waitStart(shares, check, part), undefined);
/** The search estimate of the run the page starts (the run head's estimateS; −1 = none): the route wait's „· etwa 1–2 min“. */
export const waitEstimate = (seconds: number) => guard('estimate', (e) => e.waitEstimate(seconds), undefined);
export function waitTick(...a: Parameters<Exports['waitTick']>): WaitUi | null {
  return guard('tick', (e) => JSON.parse(e.waitTick(...a)) as WaitUi, null);
}
export function waitEnd(now: number, finished: boolean): WaitEnd {
  return guard('end', (e) => JSON.parse(e.waitEnd(now, finished)) as WaitEnd, { full: null });
}

/** The sign of a map sent to the background (the app's MapBackground through the engine); null = none. */
export interface BgSign { text: string; look: 'ORANGE' | 'GREEN' | 'GREY'; turning: boolean; opens: boolean }
export function bgSign(areas: string, notice: boolean, now: number, routing = false): BgSign | null {
  const s = guard('bgSign', (e) => e.bgSign(areas, notice, now, routing), '');
  if (!s) return null;
  const [text, look, turning, opens] = s.split('\t');
  return { text, look: look as BgSign['look'], turning: turning === 'true', opens: opens === 'true' };
}

export type WaitFace = 'NOTHING' | 'LOOP' | 'BOX';
/**
 * What shows [waitedMs] after a wait began – the app's WaitForm, never a number of the page's own. Robust first: until the
 * instance loaded nothing (the clock runs on: once it is there a long wait gets its box at once); when it cannot load the
 * box (its plain bar), as before the three faces.
 */
/** [map]: a map the user waits for (the app's MapLoadUi.asked): nothing up to WaitForm.MAP_MS (1 s), then the box – no pill before it. */
export function waitForm(waitedMs: number, background = false, menu = false, question = false, paused = false, map = false): WaitFace {
  if (!ex) return failed && !background && !question ? 'BOX' : 'NOTHING';
  const f = guard('form', (e) => e.waitForm(waitedMs, background, menu, question, paused, map), 'BOX');
  return f === 'LOOP' || f === 'BOX' ? f : 'NOTHING';
}
/** [LOOP_MS, BOX_MS] of the app's WaitForm; null until the instance loaded. */
export function waitLimits(): [number, number] | null {
  const s = guard('limits', (e) => e.waitLimits(), '');
  const [a, b] = s.split(',').map(Number);
  return Number.isFinite(a) && Number.isFinite(b) && b > 0 ? [a, b] : null;
}
/** The pill's top in CSS px (the app's WaitPillPlace); −1 = no engine (no pill then). */
export const waitPillTop = (top: number, bottom: number, width: number, pillW: number, pillH: number, dot: { x: number; y: number } | null, gap: number): number =>
  guard('pill', (e) => e.waitPillTop(Math.round(top), Math.round(bottom), Math.round(width), Math.round(pillW), Math.round(pillH), !!dot, dot?.x ?? 0, dot?.y ?? 0, Math.round(gap)), -1);
