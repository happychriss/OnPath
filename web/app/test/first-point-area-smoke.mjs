// The FIRST point at a place without a detailed map (owner Chriss + captain 2026-12-09: Australia, NZ, China – only the
// overview shows): its map area is asked for at once, with the same wait window as today – not only once a second point
// is set. Like the app's CellTriggers.pointSet (T1), which runs on every point set, also the first one. The point lies
// near a corner of its area: the two sides and the area across the corner are asked for in one fixed list (what the
// server can read from it is a box of 5 × 5 km, the app's CellId.near) – and the window does not wait for the one across.
// Fake doorman behind the host's real proxy (web/host/src/maps.js), as areas-smoke.mjs.
// Usage: node test/first-point-area-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { handleMaps } from '../../host/src/maps.js';
import { segmentsDir, start } from './harness.mjs';
import { writeFakeCell } from './fake-package.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const dist = path.resolve(process.env.DIST ?? path.resolve(here, '../dist'));
const segments = segmentsDir(process.argv[2]);
const store = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-firstpoint-'));
const cellOf = (lat, lon) => `10-${Math.floor(((lon + 180) / 360) * 1024)}-${Math.floor(((1 - Math.log(Math.tan((lat * Math.PI) / 180) + 1 / Math.cos((lat * Math.PI) / 180)) / Math.PI) / 2) * 1024)}`;
// near Sydney (no area built there, the store is empty), 4 km inside the south-east corner of its area
const [X, Y] = cellOf(-33.87, 151.21).split('-').slice(1).map(Number);
const CELL = `10-${X}-${Y}`, SIDES = [`10-${X + 1}-${Y}`, `10-${X}-${Y + 1}`], ACROSS = `10-${X + 1}-${Y + 1}`;
const SYDNEY = { lat: (Math.atan(Math.sinh(Math.PI * (1 - (2 * (Y + 1)) / 1024))) * 180) / Math.PI + 0.036, lon: ((X + 1) / 1024) * 360 - 180 - 0.0432 };

const asked = [];
let built = false; // the own area and its sides are there; the one across the corner is still being built
const doorman = { fetch: async (req) => {
  const u = new URL(req.url);
  if (req.headers.get('x-onpath-key') !== 'k') return Response.json({ error: 'unknown app key' }, { status: 401 });
  if (u.pathname === '/v1/cells/request') {
    const b = await req.json(); asked.push(b);
    return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 290 })), poll_s: 5 });
  }
  // it stays building: the window stays up while the test looks
  return Response.json({ cells: u.searchParams.get('ids').split(',').map((id) => built && (id === CELL || SIDES.includes(id))
    ? { id, state: 'ready', version: 'web-test-s7' } : { id, state: 'building', step: 'base', progress: 0.4, eta_s: 110 }), poll_s: 5 });
} };
const { server, url, browser, check, fails, errors } = await start({ segments, dist, dataDir: store, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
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
  const near = asked.filter((b) => b.reason === 'near');
  check(near.length === 1 && near[0].cells.join() === [...SIDES, ACROSS].join(), `the sides and the area across the corner: one request, fixed order (${JSON.stringify(near)})`);
  for (const id of [CELL, ...SIDES]) writeFakeCell(store, ...id.split('-').slice(1).map(Number), 'web-test-s7');
  built = true;
  const gone = await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 }).then(() => true, () => false);
  check(gone, 'the window goes when the point\'s area and its sides are there – it does not wait for the one across the corner');
  check(errors.length === 0, `no console errors (${errors.slice(0, 3).join(' | ')})`);
  await ctx.close();
} finally {
  await browser.close(); server.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
