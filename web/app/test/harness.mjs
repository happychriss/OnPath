// What every planner smoke repeats, in one place (code audit WD10/WD11, 2026-12-15): where the routing data and the
// map cell store are, the page server, Chromium with software GL, check / fails / errors, the page-error hooks and the
// end with its exit code. Only node built-ins at the top: plan-parity.mjs and the engine checks import the paths from
// here in jobs without Playwright; the browser parts load it when a smoke asks for them.
//   import { start, finish } from './harness.mjs';
//   const { server, url, browser, page, check, fails, errors } = await start({ segments: segmentsDir(process.argv[2]) });
//   …
//   await finish({ browser, server, fails, errors });
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const here = path.dirname(fileURLToPath(import.meta.url));
/** The built page (npm run build). */
export const dist = path.resolve(here, '../dist');

/** The routing data (E10_N45.rd5, E5_N50.rd5): ONPATH_SEGMENTS, else ~/onpath-routing/segments (CLAUDE.md). A path on
 *  the command line always wins (CI passes $GITHUB_WORKSPACE/segments). */
export const SEGMENTS = process.env.ONPATH_SEGMENTS || path.join(os.homedir(), 'onpath-routing/segments');
/** A map cell store (cells/f2/…, like the R2 bucket): ONPATH_CELL_STORE, else ~/onpath-cells-work/store. */
export const CELL_STORE = process.env.ONPATH_CELL_STORE || path.join(os.homedir(), 'onpath-cells-work/store');
/** The routing data folder: [arg] (the smoke's command line), else [SEGMENTS]. */
export const segmentsDir = (arg) => path.resolve(arg ?? SEGMENTS);
/** The map cell store: [arg], else [CELL_STORE]. */
export const cellStoreDir = (arg) => path.resolve(arg ?? CELL_STORE);

/** Software GL as on the GitHub runners (no GPU there): the map draws the same everywhere. */
export const GL_ARGS = ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'];

/** Chromium with [GL_ARGS]; [options] are added (proxy, ignoreDefaultArgs …). serve.mjs is loaded first, so slow mode
 *  (slow.mjs) and the click wait (drawing.mjs) hook this launch. */
export async function launch(options = {}) {
  await import('./serve.mjs');
  const { chromium } = await import('@playwright/test');
  return chromium.launch({ args: GL_ARGS, ...options });
}

/** check(ok, what) prints „ok“ / „FAIL“ and keeps every FAIL in [fails]; [errors] collects what the pages reported. */
export function checks() {
  const fails = [];
  const errors = [];
  const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
  return { check, fails, errors };
}

/** [page]'s uncaught errors into [errors]; with [console] also its console.error lines. */
export function watchErrors(page, errors, { console: logs = true } = {}) {
  page.on('pageerror', (e) => errors.push(String(e)));
  if (logs) page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  return page;
}

/**
 * The usual beginning: the page server on [segments] (+ [dataDir] and any other serve.mjs option), Chromium, and – with
 * [viewport] – one page whose errors (and console errors unless [console] is false) go to [errors].
 */
export async function start({ segments, viewport = null, console: logs = true, launchOptions = {}, ...serveOptions } = {}) {
  const { serve } = await import('./serve.mjs');
  const { server, url } = await serve({ dist, segments: segments ?? segmentsDir(undefined), ...serveOptions });
  const browser = await launch(launchOptions);
  const page = viewport ? await browser.newPage({ viewport }) : null;
  const { check, fails, errors } = checks();
  if (page) watchErrors(page, errors, { console: logs });
  return { server, url, browser, page, check, fails, errors };
}

/** The page errors that count: a 404 ([ignore], a RegExp, adds more) and the planner's own INFO / WARN / TRACE lines never do. */
export const realErrors = (errors, ignore = null) =>
  errors.filter((e) => !/status of 404/.test(e) && !(ignore && ignore.test(e)) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));

/**
 * The usual end: browser and server closed, the real page errors fail the smoke, [name] (when given) prints the summary
 * line, exit 1 on any FAIL.
 */
export async function finish({ browser, server, fails, errors, ignore = null, name = null }) {
  await browser?.close(); server?.close();
  const real = realErrors(errors, ignore);
  if (real.length) { console.log('errors:', real); fails.push('page errors'); }
  if (name) console.log(fails.length ? `${name}: ${fails.length} FAILED` : `${name}: all ok`);
  process.exit(fails.length ? 1 : 0);
}

/** Metres between two [lat, lon] points (equirectangular; the smokes' distances are short). */
export const metres = (a, b) => {
  const k = Math.PI / 180, x = (b[1] - a[1]) * k * Math.cos(((a[0] + b[0]) / 2) * k), y = (b[0] - a[0]) * k;
  return Math.sqrt(x * x + y * y) * 6371000;
};

let texts = null;
/** A page text by its key, English (src/gen/texts.ts, written by npm run build): a check that names the key stays green
 *  when the wording changes (testing.md). */
export function t(key) {
  texts ??= fs.readFileSync(path.resolve(here, '../src/gen/texts.ts'), 'utf8');
  const m = new RegExp(`"${key}": ("(?:[^"\\\\]|\\\\.)*")`).exec(texts);
  if (!m) throw new Error(`no text ${key} in src/gen/texts.ts`);
  return JSON.parse(m[1]);
}
