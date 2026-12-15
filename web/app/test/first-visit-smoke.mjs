// The first visit at a spot without a detailed map (owner 2026-12-06 11:08: „du bist vermutlich in der gegend von (xxss),
// karten laden?“): a question over the overview – „Load maps“ → exactly one request for the area at the rough place
// (reason „near“) and the window „Detailed maps for this area“; „Close“ → nothing, the question does not come back; no tap →
// nothing asked, also after a minute (a fetcher that only loads the page builds nothing); a built area → no question;
// the host's day limit → its own words; no rough place → as before, no question.
// Fake doorman behind the host's real proxy (web/host/src/maps.js). Usage: node test/first-visit-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { writeFakeCell } from './fake-package.mjs';
import { handleMaps } from '../../host/src/maps.js';
import { waitForDrawing } from './drawing.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const dist = path.resolve(process.env.DIST ?? path.resolve(here, '../dist'));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const WAIT_NO_INPUT_MS = Number(process.env.WAIT_NO_INPUT_MS ?? 60_000);
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const cellOf = (lat, lon) => `10-${Math.floor(((lon + 180) / 360) * 1024)}-${Math.floor(((1 - Math.log(Math.tan((lat * Math.PI) / 180) + 1 / Math.cos((lat * Math.PI) / 180)) / Math.PI) / 2) * 1024)}`;
const SALIDA = { lat: 38.5, lon: -106, city: 'Salida' }; // as /near rounds it

/** A first visit (fresh profile, no ?at): /near says [near] (null = no place); the doorman [answer]s requests. */
async function firstVisit({ near = SALIDA, built = false, answer = 'queued', late = 0, query = '' } = {}) {
  const store = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-first-'));
  if (built && near) { const [, x, y] = cellOf(near.lat, near.lon).split('-').map(Number); writeFakeCell(store, x, y, 'built-before'); }
  const requests = [];
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    if (u.pathname === '/v1/cells/request') {
      const b = await req.json(); requests.push(b);
      if (late) await new Promise((r) => setTimeout(r, late));
      if (answer === 'day') return Response.json({ error: 'quota reached', code: 'ip-day', limit: 40, retry_at: new Date(Date.now() + 3 * 3600e3).toISOString() }, { status: 429, headers: { 'retry-after': '10800' } });
      return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 290 })), poll_s: 5 });
    }
    return Response.json({ cells: u.searchParams.get('ids').split(',').map((id) => ({ id, state: 'building', step: 'base', progress: 0.4, eta_s: 110 })), poll_s: 5 });
  } };
  const { server, url } = await serve({ dist, segments, dataDir: store, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  const asked = [];
  await ctx.route('**/near', (r) => { asked.push(JSON.stringify({ page: r.request().headers()['x-onpath-page'] ?? null, browser: r.request().headers()['x-onpath-browser'] ?? null })); return near ? r.fulfill({ status: 200, contentType: 'application/json', headers: { 'cache-control': 'no-store' }, body: JSON.stringify({ lon: near.lon, lat: near.lat, ...(near.city ? { city: near.city } : {}) }) }) : r.fulfill({ status: 204 }); });
  const page = await ctx.newPage();
  await page.goto(url + 'index.html' + query);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
  const close = async () => { await ctx.close(); server.close(); };
  return { page, requests, close, asked };
}
const note = (page) => page.evaluate(() => [...document.querySelectorAll('#mapnotes .mapnote')].filter((n) => n.getClientRects().length).map((n) => n.textContent.trim()).join(' | '));
const win = (page) => page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent ?? null);

const question = (page) => page.evaluate(() => { const c = document.querySelector('#msgcards .msgcard'); return c ? { title: c.innerText.replace(/\s+/g, ' ').trim(), buttons: [...c.querySelectorAll('button')].map((b) => b.textContent.trim()) } : null; });
const tap = (page, label) => page.locator('#msgcards .msgcard button', { hasText: label }).click();

// 1. the question at once; no tap → no request, also after WAIT_NO_INPUT_MS; the line „Overview only“ early too
{
  const { page, requests, close, asked } = await firstVisit();
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  const q = await question(page);
  check(q && /Welcome to OnPath/.test(q.title) && /You are probably near Salida – a rough guess from your internet address\. Load maps\?/.test(q.title) && q.buttons.join('|') === 'Close|Load maps',
    `first visit, no area there: the welcome question with the town („${JSON.stringify(q)}“)`);
  check(asked.length === 1 && asked[0] === JSON.stringify({ page: '1', browser: null }), `the page asks /near with the fixed page sign, no browser id (${asked})`);
  const beside = await note(page);
  check(!/Overview only/.test(beside), `one message at a time: no „Overview only“ line beside the question („${beside.slice(0, 80)}“)`);
  await page.mouse.click(1100, 700); await page.mouse.wheel(0, -100); // touching the map is no answer
  await page.waitForTimeout(WAIT_NO_INPUT_MS); // stays off: no build asked without a tap
  check(requests.length === 0, `no tap on „Load maps“ for ${WAIT_NO_INPUT_MS / 1000} s: no build asked (${requests.length})`);
  // 2. „Load maps“: exactly one request for the area at the rough place, reason near, the window
  await tap(page, 'Load maps');
  await page.waitForFunction(() => document.querySelector('#waitwin'), null, { timeout: 10_000 }).catch(() => {});
  // the area's request follows the tap's handling (software GL under load: seconds a frame): waited for (polled up to 30 s),
  // then the 1.5 s as before for a second request to show
  for (const end = Date.now() + 30_000; !requests.some((r) => r.reason !== 'refresh') && Date.now() < end;) await page.waitForTimeout(100);
  await page.waitForTimeout(1500);
  // beside it only the region packages under it, quietly (reason refresh, z7 – map-cells.md, captain 2026-12-06)
  const areaAsks = requests.filter((r) => r.reason !== 'refresh');
  check(areaAsks.length === 1 && areaAsks[0].reason === 'near' && JSON.stringify(areaAsks[0].cells) === JSON.stringify([cellOf(SALIDA.lat, SALIDA.lon)])
    && requests.filter((r) => r.reason === 'refresh').every((r) => r.cells.every((c) => c.startsWith('7-'))),
    `„Load maps“: one request for the area at the rough place, reason near (${JSON.stringify(requests)})`);
  check(/Detailed maps for this area/.test((await win(page)) ?? ''), `„Load maps“: the window „Detailed maps for this area“ (${await win(page)})`);
  check(!(await question(page)), 'the question is gone');
  await close();
}
// 3. „Close“: nothing asked, the question does not come back on this visit. [tiles]: the overview's tiles still load at the
//    tap (a slow runner: ui-live red three times, 2026-12-13) – no window „Map for your area“ comes over the line
for (const tiles of [false, true]) {
  const what = tiles ? '„Close“, the overview still loading' : '„Close“';
  const { page, requests, close, asked } = await firstVisit();
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  await page.evaluate((hold) => {
    window.__wins = [];
    new MutationObserver(() => { const w = document.querySelector('#waitwin .wwtitle')?.textContent; if (w && window.__wins.at(-1) !== w) window.__wins.push(w); }).observe(document.body, { childList: true, subtree: true, characterData: true });
    if (hold) window.__wait.overlay().job('slowtiles', 0, 100, 'map');
  }, tiles);
  await tap(page, 'Close');
  if (tiles) await page.waitForTimeout(3_000); // longer than a map's window waits (1 s): it would stand here
  // the line comes when the map rests on the spot (areas.ts rested): waited for that state first – a loaded runner
  // drew no frame for seconds (lang group, run 48966406022) – then the same 5 s for the line; at the end the state seen
  const calm = await waitForDrawing(page, 60_000)
    && await page.waitForFunction(() => window.__map && !window.__map.isMoving() && window.__map.isStyleLoaded(), null, { timeout: 60_000 }).then(() => true, () => false);
  await page.waitForFunction(() => /Overview only/.test(document.getElementById('mapnotes')?.innerText ?? ''), null, { timeout: 5_000 }).catch(() => {});
  const seen = await page.evaluate(() => `map resting ${!window.__map?.isMoving()}, zoom ${window.__map?.getZoom().toFixed(1)}, notes hidden ${document.getElementById('mapnotes')?.hidden}, rest ${window.__areas?.restAbsent ?? '–'}, quiet ${window.__areas?.restQuiet ?? '–'}`).catch(() => 'page gone');
  check(/Overview only/.test(await note(page)), `${what}: the line „Overview only – …“ stays as the way on („${(await note(page)).slice(0, 60)}“; calm ${calm}; ${seen})`);
  if (tiles) {
    await page.evaluate(() => window.__wait.overlay().finish('slowtiles'));
    await page.waitForTimeout(1_000); // stays off: the line does not go when the tiles are there
    check(/Overview only/.test(await note(page)), `${what}: the line still stands when they are there`);
  }
  const wins = await page.evaluate(() => window.__wins);
  check(!wins.length, `${what}: no map window over it (${JSON.stringify(wins)})`);
  await page.mouse.click(640, 420); await page.waitForTimeout(3000); // stays off: nothing asked, the question stays away
  check(requests.length === 0 && !(await question(page)), `${what}: nothing asked, the question stays away (${requests.length})`);
  // the next visit in this browser (the map not moved by hand): no question, /near not even asked – once per browser, ever
  const before = asked.length;
  const again = await page.context().newPage();
  await again.goto(page.url()); await again.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await again.waitForTimeout(3000); // stays off: no question, no /near on the second visit
  check(asked.length === before && !(await question(again)), `second visit after ${what}: no question, no /near asked (${asked.length - before})`);
  await close();
}
// 4. no town from Cloudflare: the question without a name
{
  const { page, close } = await firstVisit({ near: { lat: 38.5, lon: -106 } });
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  const q = await question(page);
  check(q && /Welcome to OnPath/.test(q.title) && /There is no map for this area yet\. Load maps\?/.test(q.title), `no town: the question without a name („${q?.title}“)`);
  await close();
}
// 5. the area at the rough place is built: no question, nothing asked
{
  const { page, requests, close } = await firstVisit({ built: true });
  await page.waitForTimeout(4000); // stays off: no question on a built area
  check(!(await question(page)) && requests.length === 0, `the area is built: no question, nothing asked (${requests.length})`);
  await close();
}
// 6. the host's day limit: its own words, and they stay. [tiles]: the first map's tiles still load when the answer comes (a
//    slow device: train 2107 – the window „Map for your area“ came a second later and covered the answer); [late]: the
//    host answers after the window is up (3 s): the window goes, the words come
for (const [what, { tiles, late }] of Object.entries({ 'day limit reached': {}, 'day limit, the first map still loading': { tiles: true }, 'day limit, a late answer, the first map still loading': { tiles: true, late: 4500 } })) {
  const { page, requests, close } = await firstVisit({ answer: 'day', late });
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  // what happened to the page meanwhile, for a failure (train 1957: the words never came and the wait ended after a few
  // seconds – a wait ends that early only when the page navigates, reloads or crashes)
  const events = [];
  const t0 = Date.now();
  page.on('framenavigated', (f) => { if (f === page.mainFrame()) events.push(`navigated ${Date.now() - t0} ms ${f.url().replace(/^https?:\/\/[^/]+/, '')}`); });
  page.on('crash', () => events.push(`crashed ${Date.now() - t0} ms`));
  page.on('pageerror', (e) => events.push(`page error ${Date.now() - t0} ms ${String(e).slice(0, 120)}`));
  // every change of what stands in sight (window + the map's lines), from the tap on
  await page.evaluate((hold) => {
    const from = performance.now(), seen = window.__said = [];
    const look = () => {
      const text = `${document.getElementById('waitwin')?.innerText ?? ''} ${[...document.querySelectorAll('#mapnotes .mapnote')].filter((n) => n.getClientRects().length).map((n) => n.textContent).join(' | ')}`.replace(/\s+/g, ' ').trim();
      if (seen.at(-1)?.text !== text) seen.push({ ms: Math.round(performance.now() - from), text });
    };
    new MutationObserver(look).observe(document.body, { childList: true, subtree: true, characterData: true, attributes: true }); look();
    if (hold) window.__wait.overlay().job('slowtiles', 0, 100, 'map');
  }, !!tiles);
  await tap(page, 'Load maps');
  // the host's answer and its words: waited for (up to 30 s), the text taken in the same look; then 3 s in which they stay
  const said = await page.waitForFunction(() => window.__said.find((x) => /40 new areas/.test(x.text))?.text, null, { timeout: 30_000 })
    .then((h) => h.jsonValue(), (e) => { events.push(`the wait ended after ${Date.now() - t0} ms: ${String(e.message ?? e).split('\n')[0].slice(0, 120)}`); return ''; });
  await page.waitForTimeout(3000);
  if (tiles) await page.evaluate(() => window.__wait.overlay().finish('slowtiles')); // the map is there: still the same words
  await page.waitForTimeout(1000);
  const seen = await page.evaluate(() => window.__said);
  const since = seen.slice(Math.max(0, seen.findIndex((x) => /40 new areas/.test(x.text))));
  check(requests.length === 1 && /40 new areas/.test(said), `${what}: the existing words („${said.slice(0, 160)}“; ${requests.length} request(s); ${events.join(' · ') || 'no navigation, crash or page error'})`);
  check(said && since.every((x) => /40 new areas/.test(x.text)), `${what}: the words stay (${since.map((x) => `${x.ms} ms „${x.text.slice(0, 70)}“`).join(' → ')})`);
  if (late) check(seen.some((x) => /for this area|for your area/.test(x.text)), `${what}: the window was up before (${seen.map((x) => `${x.ms} ms „${x.text.slice(0, 40)}“`).join(' → ')})`);
  await close();
}
// 7. no rough place (/near 204): as before – no question, nothing asked
{
  const { page, requests, close } = await firstVisit({ near: null });
  await page.waitForTimeout(4000); // stays off: no question without a rough place
  check(!(await question(page)) && requests.length === 0, `no rough place: no question, nothing asked (${requests.length})`);
  await close();
}
// 8. ?debug&near= stands in for the host's place (Chriss' test where his own place is built): the question for that town, /near not asked;
//    without ?debug the parameter does nothing
{
  const { page, close, asked } = await firstVisit({ near: null, query: '?debug&near=5.4492,51.5087,Eindhoven' });
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  const q = await question(page);
  const c = await page.evaluate(() => window.__map.getCenter());
  check(q && /You are probably near Eindhoven/.test(q.title) && asked.length === 0 && Math.abs(c.lng - 5.4492) < 0.01, `?debug&near=: the question for that town, /near not asked, the map there (${q?.title?.slice(0, 60)}, asked ${asked.length})`);
  await close();
}
{
  const { page, close } = await firstVisit({ near: null, query: '?near=5.4492,51.5087,Eindhoven' });
  await page.waitForTimeout(4000); // stays off: near= without ?debug does nothing
  check(!(await question(page)), 'near= without ?debug does nothing');
  await close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); process.exit(fails.length ? 1 : 0);
