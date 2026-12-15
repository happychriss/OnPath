// The FIRST point at a place without a detailed map (owner Chriss + captain 2026-12-09: Australia, NZ, China – only the
// overview shows): its map area is asked for at once, with the same wait window as today – not only once a second point
// is set. Like the app's CellTriggers.pointSet (T1), which runs on every point set, also the first one.
// Fake doorman behind the host's real proxy (web/host/src/maps.js), as areas-smoke.mjs.
// Usage: node test/first-point-area-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleMaps } from '../../host/src/maps.js';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const dist = path.resolve(process.env.DIST ?? path.resolve(here, '../dist'));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const store = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-firstpoint-'));
const SYDNEY = { lat: -33.87, lon: 151.21 }; // no area built there (the store is empty)
const cellOf = (lat, lon) => `10-${Math.floor(((lon + 180) / 360) * 1024)}-${Math.floor(((1 - Math.log(Math.tan((lat * Math.PI) / 180) + 1 / Math.cos((lat * Math.PI) / 180)) / Math.PI) / 2) * 1024)}`;
const CELL = cellOf(SYDNEY.lat, SYDNEY.lon);

const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const errors = [];
const asked = [];
const doorman = { fetch: async (req) => {
  const u = new URL(req.url);
  if (req.headers.get('x-onpath-key') !== 'k') return Response.json({ error: 'unknown app key' }, { status: 401 });
  if (u.pathname === '/v1/cells/request') {
    const b = await req.json(); asked.push(b);
    return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 290 })), poll_s: 5 });
  }
  // it stays building: the window stays up while the test looks
  return Response.json({ cells: u.searchParams.get('ids').split(',').map((id) => ({ id, state: 'building', step: 'base', progress: 0.4, eta_s: 110 })), poll_s: 5 });
} };
const { server, url } = await serve({ dist, segments, dataDir: store, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
try {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error' && !/status of 404/.test(m.text())) errors.push(m.text()); });
  await page.goto(url + `index.html?lang=en&waitMs=0&at=${SYDNEY.lon},${SYDNEY.lat},12`);
  await page.waitForFunction(() => window.__map?.isStyleLoaded() && document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await page.waitForFunction(() => !document.getElementById('waitwin') && !document.querySelector('.waitveil'), null, { timeout: 30_000 }).catch(() => {});
  await page.waitForTimeout(1000); // stays off: nothing asked before a point
  check(asked.filter((b) => b.reason === 'point').length === 0, `opened on a place without a map: nothing asked yet (${JSON.stringify(asked)})`);

  // ONE point: a click on the map → the menu's first row (Start here)
  const p = await page.evaluate(([lo, la]) => { const q = window.__map.project([lo, la]); return [q.x, q.y]; }, [SYDNEY.lon, SYDNEY.lat]);
  await page.mouse.click(p[0], p[1]);
  await page.waitForSelector('.pointmenu', { timeout: 10_000 });
  await page.click('.pointmenu button:first-of-type');
  await page.waitForFunction(() => window.__state.points.length === 1, null, { timeout: 10_000 });

  // the point's area is asked for at once (reason point), without a second point
  for (let i = 0; i < 100 && !asked.some((b) => b.reason === 'point'); i++) await page.waitForTimeout(100);
  const own = asked.filter((b) => b.reason === 'point');
  check(own.length === 1 && own[0].cells.join() === CELL, `one point: its own area ${CELL} is requested at once (${JSON.stringify(asked)})`);
  // and the user sees the wait window (the same one as with two points / Locate)
  const win = await page.waitForFunction(() => document.getElementById('waitwin')?.querySelector('.wwtitle')?.textContent, null, { timeout: 15_000 })
    .then((h) => h.jsonValue(), () => null);
  check(!!win, `the wait window shows for the first point's area („${win}“)`);
  check(await page.evaluate(() => window.__state.points.length) === 1, 'still one point: nothing else was set');
  check(errors.length === 0, `no console errors (${errors.slice(0, 3).join(' | ')})`);
  await ctx.close();
} finally {
  await browser.close(); server.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
