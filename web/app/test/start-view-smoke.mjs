// Where the planner opens (owner 2026-12-06 09:48, „mit meran starten ist irgendwie seltsam“): a second visit opens where
// the map was left (the last view, kept in this browser); a first visit without one opens as before (Meran); a link with a
// place (?at=) goes first. Usage: node test/start-view-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
// /near answered by the test server itself, not by a Playwright route: a route's answer goes through Node and CDP, which
// under CI load took longer than the page's 800 ms wait for the rough place (red once in a full run, 2026-12-09)
let nearAnswer = null; // null: no /near on this host (404), as before
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, intercept: (req, res) => {
  if (!req.url.split('?')[0].endsWith('/near') || nearAnswer == null) return false;
  if (nearAnswer === 204) res.writeHead(204, { 'cache-control': 'no-store' }).end();
  else res.writeHead(200, { 'content-type': 'application/json', 'cache-control': 'no-store' }).end(nearAnswer);
  return true;
} });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const ready = (p) => p.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
const view = (p) => p.evaluate(() => { const c = window.__map.getCenter(); return { lng: c.lng, lat: c.lat, zoom: window.__map.getZoom() }; });
const near = (a, b) => Math.abs(a.lng - b.lng) < 0.01 && Math.abs(a.lat - b.lat) < 0.01 && Math.abs(a.zoom - b.zoom) < 0.1;
const MERAN = { lng: 11.16, lat: 46.67, zoom: 12 };

const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
let p = await ctx.newPage();
await p.goto(url + 'index.html'); await ready(p);
check(near(await view(p), MERAN), `first visit, nothing kept: opens as before (Meran) ${JSON.stringify(await view(p))}`);
// the user moves the map somewhere else
const there = { lng: 6.9578, lat: 50.9413, zoom: 11.5 }; // Köln
await p.evaluate((v) => window.__map.jumpTo({ center: [v.lng, v.lat], zoom: v.zoom }), there);
await p.waitForTimeout(1500);
await p.close();
p = await ctx.newPage();
await p.goto(url + 'index.html'); await ready(p);
check(near(await view(p), there), `second visit: opens where the map was left ${JSON.stringify(await view(p))}`);
// a link with a place goes first
await p.goto(url + 'index.html?at=11.30,47.26,13'); await ready(p);
check(near(await view(p), { lng: 11.30, lat: 47.26, zoom: 13 }), `a link with a place (?at=) goes first ${JSON.stringify(await view(p))}`);
// the pages above are closed first: while they keep loading their map the test server (in this Node process) answers
// /near later than the page's 800 ms wait – red in full CI runs, green alone (2026-12-09)
await ctx.close();
// a first visit asks the host for the request's rough place (/near, owner 2026-12-06 09:48): with an answer it opens there
{
  const c2 = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  nearAnswer = '{"lon":7,"lat":50.9}';
  const q = await c2.newPage();
  await q.goto(url + 'index.html'); await ready(q);
  nearAnswer = null;
  check(near(await view(q), { lng: 7, lat: 50.9, zoom: 10 }), `first visit with a rough place: opens there, town zoom ${JSON.stringify(await view(q))}`);
  await c2.close();
}
// the rough place does not come in time (or the host has none: 204 / 404 – this test server has no /near): as before
{
  const c3 = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await c3.route('**/near', async (r) => { await new Promise((res) => setTimeout(res, 3000)); await r.fulfill({ status: 200, contentType: 'application/json', body: '{"lon":7,"lat":50.9}' }).catch(() => {}); });
  const q = await c3.newPage();
  const t0 = Date.now();
  await q.goto(url + 'index.html'); await ready(q);
  check(near(await view(q), MERAN), `first visit, the rough place too late: opens as before (Meran) ${JSON.stringify(await view(q))}`);
  await c3.close();
  const c4 = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  nearAnswer = 204;
  const q4 = await c4.newPage();
  await q4.goto(url + 'index.html'); await ready(q4);
  nearAnswer = null;
  check(near(await view(q4), MERAN), `first visit, no place known (204): opens as before (Meran) ${JSON.stringify(await view(q4))}`);
  await c4.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); server.close(); process.exit(fails.length ? 1 : 0);
