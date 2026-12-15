// The newcomer's first minutes in the planner, as one walk each (onboarding scenarios B1 / B3; the first point alone: first-point-area-smoke; captain 2026-12-09):
// a fresh browser, only real clicks and taps; the page's insides only to WAIT and to CHECK. A fake doorman behind the
// host's real proxy (web/host/src/maps.js) and fake cells (fake-package.mjs) – never the test map server, no quota.
// B1. First visit in a land without maps (Munich, nothing built): the question „… near Munich. Load maps?“ → tap → the
//     area at the rough place asked (reason near) → the build window, the bar moves → ready: the detailed map is read
//     without a reload → zoom 5 (world overview) → 8 (region package) → 13 (detail) each draws → two clicks on the map →
//     a real route (not straight) → saved → reload: the plan is back, no second question.
// B3. First visit through a shared plan link (#p=) in an unbuilt area (captain 2026-12-09, owner 2026-12-06: nothing is
//     built before a tap – link previews and crawlers): the plan over the overview, the view on the plan (not on the
//     rough place), the same question „Load maps?“; no tap → nothing asked (a link preview); tap → the plan's areas
//     asked. A cut link: the app's words, an empty planner, no page error.
// Usage: node test/onboarding-smoke.mjs [segmentsDir]   (needs E10_N45.rd5)
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { writeFakeCell, writeFakePackage } from './fake-package.mjs';
import { waitForDrawing } from './drawing.mjs';
import { handleMaps } from '../../host/src/maps.js';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const dist = path.resolve(process.env.DIST ?? path.resolve(here, '../dist'));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const PREVIEW_MS = Number(process.env.PREVIEW_MS ?? 20_000);
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const cellXY = (lat, lon) => [Math.floor(((lon + 180) / 360) * 1024), Math.floor(((1 - Math.log(Math.tan((lat * Math.PI) / 180) + 1 / Math.cos((lat * Math.PI) / 180)) / Math.PI) / 2) * 1024)];
const cellOf = (lat, lon) => `10-${cellXY(lat, lon).join('-')}`;
const MUNICH = { lat: 48.14, lon: 11.58, city: 'Munich' }; // as /near rounds it; region package z7 68/44 lies under it
const SALIDA = { lat: 38.5, lon: -106, city: 'Salida' };
const LINK = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // share-smoke's code: Hike T3, Meran → Vellau

/** A fresh browser on an empty store (nothing built but [pkg]); /near says [near]; the doorman builds on the 2nd poll. */
async function visit({ near, hash = '', pkg = false, answerMs = 0 }) {
  const store = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-onb-'));
  if (pkg) writeFakePackage(store, 68, 44);
  const requests = [], polls = { n: 0 };
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    if (u.pathname === '/v1/cells/request') {
      const b = await req.json(); requests.push(b);
      if (answerMs) await new Promise((ok) => setTimeout(ok, answerMs)); // a slow map server: its first answer after [answerMs]
      return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 120 })), poll_s: 2 });
    }
    const ids = u.searchParams.get('ids').split(',');
    if (++polls.n >= 3) { // built: the bucket gets the cells (the page reads the files in place)
      for (const id of ids.filter((i) => i.startsWith('10-'))) { const [, x, y] = id.split('-').map(Number); writeFakeCell(store, x, y, 'onb-1'); }
      return Response.json({ cells: ids.map((id) => ({ id, state: 'ready', version: 'onb-1' })), poll_s: 60 });
    }
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: 0.4, eta_s: 60 })), poll_s: 2 });
  } };
  const { server, url } = await serve({ dist, segments, dataDir: store, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => near ? r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(near) }) : r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  // the wait window's titles as they come and go (B1b): one line per change, '' = no window
  // B1b's times are the page's own: the tap's click event and the first moment a window stands (a slow runner's click
  // and polling add seconds of their own that the user never waits)
  // a canvas read back on the page (getImageData) – the route arrow's 32 px chevron stalled the page 0.4–2.3 s at the map's
  // load, right after „Load maps“ (B1b, 2026-12-13): built from pixels now, never read back
  await page.addInitScript(() => {
    window.__readback = [];
    const get = CanvasRenderingContext2D.prototype.getImageData;
    CanvasRenderingContext2D.prototype.getImageData = function (...a) { window.__readback.push(`${a[2]}x${a[3]}`); return get.apply(this, a); };
  });
  await page.addInitScript(() => { window.__titles = []; let last = null; window.__tapAt = null; window.__winAt = null;
    document.addEventListener('click', () => { window.__tapAt ??= performance.now(); }, true);
    new MutationObserver(() => { const k = document.querySelector('#waitwin .wwtitle')?.textContent ?? '';
      if (window.__tapAt != null && window.__winAt == null && document.querySelector('#waitwin')) window.__winAt = performance.now();
      if (k !== last) { last = k; window.__titles.push(k); } }).observe(document, { childList: true, subtree: true, characterData: true }); });
  const errors = [], files = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('request', (r) => { if (/\/cells\/f2\/10\/.*\.pmtiles/.test(r.url())) files.push(r.url()); });
  await page.goto(url + 'index.html' + hash);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
  const close = async () => { await ctx.close(); server.close(); fs.rmSync(store, { recursive: true, force: true }); };
  return { page, requests, polls, files, errors, close, url };
}
const question = (page) => page.evaluate(() => { const c = document.querySelector('#msgcards .msgcard'); return c ? { text: c.innerText.replace(/\s+/g, ' ').trim(), buttons: [...c.querySelectorAll('button')].map((b) => b.textContent.trim()) } : null; });
const tap = (page, label) => page.locator('#msgcards .msgcard button', { hasText: label }).click();
const areaAsks = (requests) => requests.filter((r) => r.reason !== 'refresh');
const idle = (page) => page.evaluate(() => new Promise((r) => { const m = window.__map; if (m.loaded() && !m.isMoving()) setTimeout(r, 300); m.once('idle', () => setTimeout(r, 300)); setTimeout(r, 20_000); }));
/** The user's way to a zoom level: the view is set (a person would scroll), then the page must draw. */
const zoomTo = async (page, lon, lat, z) => { await page.evaluate(([lo, la, zz]) => window.__map.jumpTo({ center: [lo, la], zoom: zz }), [lon, lat, z]); await idle(page); };
const features = (page, pick) => page.evaluate((src) => window.__map.queryRenderedFeatures().filter((f) => src === 'overview' ? f.source === 'overview' : f.source !== 'overview' && f.sourceLayer === 'water').length, pick);
/** A real click at [lon], [lat]; the point menu's first choice when it comes (as a person sets a point). */
async function clickPoint(page, lon, lat, count) {
  await waitForDrawing(page);
  const xy = await page.evaluate(([lo, la]) => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([lo, la]); return [r.left + q.x, r.top + q.y]; }, [lon, lat]);
  await page.mouse.click(xy[0], xy[1]);
  const set = () => page.waitForFunction((n) => window.__state.points.length === n, count, { timeout: 5_000 }).then(() => true, () => false);
  if (!(await set())) { await page.waitForSelector('.pointmenu', { timeout: 5_000 }).then(() => page.click('.pointmenu button:first-of-type')).catch(() => {}); await set(); }
  return page.evaluate(() => window.__state.points.length);
}

// ===== B1: first visit, no map here =====
{
  const v = await visit({ near: MUNICH, pkg: true });
  const { page, requests, files, errors } = v;
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  const q = await question(page);
  check(!!q && /near Munich/.test(q.text) && /Load maps\?/.test(q.text), `B1 the question with the town („${q?.text?.slice(0, 90)}“)`);
  await tap(page, 'Load maps');
  await page.waitForFunction(() => document.querySelector('#waitwin'), null, { timeout: 10_000 }).catch(() => {});
  const own = cellOf(MUNICH.lat, MUNICH.lon);
  check(areaAsks(requests).some((r) => r.reason === 'near' && r.cells.includes(own)), `B1 „Load maps“: the area at the rough place asked, reason near (${JSON.stringify(areaAsks(requests))})`);
  // the window's title follows the server's answer: until the doorman has answered (on a busy runner past the 1 s
  // before the window shows – 2026-12-11, run 48856508971) it is the plain „Map for your area“, then the build window's
  await page.waitForFunction(() => /Detailed maps for this area/.test(document.querySelector('#waitwin .wwtitle')?.textContent ?? ''), null, { timeout: 15_000 }).catch(() => {});
  const title = await page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent ?? '');
  check(/Detailed maps for this area/.test(title), `B1 the build window („${title}“)`);
  // ready on the doorman's 3rd poll: the window goes, the detailed map's files are read without a reload
  await page.waitForFunction(() => !document.querySelector('#waitwin'), null, { timeout: 60_000 }).catch(() => {});
  check(!(await page.evaluate(() => document.querySelector('#waitwin'))), 'B1 built: the window is gone');
  // world → region → detail: each level draws something, never blank
  await zoomTo(page, 10.5, 48.5, 5);
  check((await features(page, 'overview')) > 20, 'B1 zoom 5: the world overview draws');
  await zoomTo(page, MUNICH.lon, MUNICH.lat, 8);
  check((await features(page, 'overview')) > 0, 'B1 zoom 8: the overview draws below the region package');
  await zoomTo(page, MUNICH.lon, MUNICH.lat, 13);
  await page.waitForFunction(() => window.__map.queryRenderedFeatures().some((f) => f.source !== 'overview' && f.sourceLayer === 'water'), null, { timeout: 30_000 }).catch(() => {});
  check((await features(page, 'cell')) > 0 && files.some((f) => f.includes(`/10/${own.split('-')[1]}/${own.split('-')[2]}/`)),
    `B1 zoom 13: the built area's detailed map draws (${files.length} files read)`);
  // the first plan: two clicks, a real route
  const before = areaAsks(requests).length;
  await page.waitForFunction(() => !document.getElementById('waitwin') && !document.querySelector('.waitveil'), null, { timeout: 30_000 }).catch(() => {});
  const n1 = await clickPoint(page, MUNICH.lon - 0.01, MUNICH.lat, 1);
  const n2 = await clickPoint(page, MUNICH.lon + 0.015, MUNICH.lat + 0.008, 2);
  check(n1 === 1 && n2 === 2, `B1 two clicks on the map: two points (${n1}, ${n2})`);
  await page.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
  const legPts = await page.evaluate(() => window.__state.plan?.legs.flatMap((l) => l.points).length ?? 0);
  check(legPts > 2, `B1 the first route is routed, not a straight line (${legPts} points)`);
  check(areaAsks(requests).slice(before).every((r) => !r.cells.includes(own)), 'B1 a point in the built area asks nothing for it again');
  // saved, then the page again: the plan and the view are back, no second question
  await page.click('#menuSavePlan').catch(async () => { await page.click('#menu').catch(() => {}); await page.click('#menuSavePlan'); });
  await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 }).catch(() => {});
  await page.fill('#saveTitle', 'Erste Runde').catch(() => {}); await page.click('#saveOk').catch(() => {});
  await page.waitForFunction(() => window.__state.savedId, null, { timeout: 30_000 }).catch(() => {});
  check(!!(await page.evaluate(() => window.__state.savedId)), 'B1 saved');
  await page.goto(v.url + 'index.html');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
  // wait for the state (testing.md: never read at a fixed moment): the plan restored, then a moment for a question to come
  await page.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 30_000 }).catch(() => {});
  await page.waitForTimeout(2000); // stays off: no second question
  const back = await page.evaluate(() => window.__state.points.length), q2 = await question(page);
  check(back === 2, `B1 the page again: the plan is back (${back} points)`);
  check(!q2, `B1 the page again: no second question („${q2?.text?.slice(0, 80)}“)`);
  check(errors.length === 0, `B1 no page error (${errors.slice(0, 3)})`);
  await v.close();
}

// ===== B1b: the map server answers slowly (Chriss/captain 2026-12-11, VISION: nothing flickers): one window with one
// title from its first moment – the build window – and it stays until the map is built; never first the plain map
// window that turns into the build window, never a window that closes and opens again. The window waits for the answer
// at most 3 s (captain 2026-12-12, response-time limits: a sign within about a second, never 8 s of nothing): a server
// later than that gets the window with its first title on time – one change of title then, never a gap =====
// [tiles]: map tiles still load when the server says „ready“ (a slow line or machine): the window stands on for them and its
// last pictures, the full bar too, keep the build title – it turned into „Map for your area“ there (slow mode, 2026-12-12)
/** The window's hold for the server's answer (loadoverlay.ts ANSWER_WAIT_MS). */
const ANSWER_WAIT_MS = 3_000;
for (const [answerMs, tiles] of [[1500, false], [2500, false], [5000, false], [1500, true]]) {
  const late = answerMs > 3000;
  const v = await visit({ near: MUNICH, pkg: true, answerMs });
  const { page, polls } = v;
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  await page.evaluate(() => {
    window.__titles = [document.querySelector('#waitwin .wwtitle')?.textContent ?? '']; window.__tapAt = null; window.__winAt = null; // from the tap on
    // when the server's answer reached the window, on its own hold clock (loadoverlay.ts holdFrom, from the tap): [answerMs]
    // is the fake server's delay – on a loaded runner the page sees it later (CI 2026-12-13: 2.5 s arrived 3.4 s after the
    // tap), and an answer after the 3 s hold is a late one by the window's rule, whatever the server's delay was
    window.__answer = null;
    const o = window.__wait.overlay(), areas = o.areas.bind(o);
    o.areas = (list, here) => {
      if (!window.__answer && list.some((a) => a.state !== 'requested')) window.__answer = { at: performance.now(), hold: o.holdFrom || window.__tapAt };
      return areas(list, here);
    };
  });
  await tap(page, 'Load maps');
  await page.waitForFunction(() => document.querySelector('#waitwin'), null, { timeout: 30_000 }).catch(() => {});
  const { tapAt, shownAt } = await page.evaluate(() => ({ tapAt: window.__tapAt, shownAt: window.__winAt }));
  await page.waitForFunction(() => /Detailed maps for this area/.test(document.querySelector('#waitwin .wwtitle')?.textContent ?? ''), null, { timeout: 30_000 }).catch(() => {});
  if (tiles) {
    await page.evaluate(() => window.__wait.overlay().job('b1b', 10, 100, 'map'));
    for (let i = 0; i < 300 && polls.n < 3; i++) await page.waitForTimeout(100); // the poll answered „ready“
    await page.waitForTimeout(1_500); // the window measures every half second: it has seen „ready“
    check(await page.evaluate(() => !!document.querySelector('#waitwin')), 'B1b the area is built, tiles still load: the window stands');
    await page.evaluate(() => window.__wait.overlay().finish('b1b'));
  }
  await page.waitForFunction(() => !document.querySelector('#waitwin'), null, { timeout: 60_000 }).catch(() => {});
  const seen = await page.evaluate(() => window.__titles);
  const during = seen.slice(seen.findIndex((t) => t !== ''), seen.lastIndexOf('') > 0 ? seen.lastIndexOf('') : seen.length);
  const waited = shownAt == null || tapAt == null ? null : Math.round(shownAt - tapAt);
  const engine = await page.evaluate(() => `wait engine ready ${window.__wait.ready()}, loaded in ${Math.round(window.__wait.loadMs() ?? -1)} ms`);
  const answered = await page.evaluate(() => window.__answer && window.__answer.hold ? Math.round(window.__answer.at - window.__answer.hold) : null);
  const reads = await page.evaluate(() => ({ back: window.__readback, arrow: window.__map.hasImage('route-arrow') }));
  check(reads.arrow && !reads.back.includes('32x32'), `B1b the route arrow is there, built without reading a canvas back (${JSON.stringify(reads)})`);
  check(answered != null, `B1b ${answerMs / 1000} s server: its answer reached the window (${answered} ms into the hold)`);
  if (!late && answered != null && answered <= ANSWER_WAIT_MS) {
    check(during.length === 1 && /Detailed maps for this area/.test(during[0]),
      `B1b the map server answers after ${answerMs / 1000} s${tiles ? ', tiles load on after the build' : ''}: one window, the build window's title from the start, open until built (${JSON.stringify(seen)})`);
  } else {
    // a late answer: by the server's delay, or on a loaded machine by when it reached the window (after the 3 s hold)
    check(waited != null && waited <= 4500 && !during.includes('') && during.length <= 2 && /Detailed maps for this area/.test(during.at(-1) ?? ''),
      `B1b the map server answers after ${answerMs / 1000} s (at the window ${answered} ms into the hold): the window on time (${waited} ms after the tap, at most the 3 s hold + a moment), no gap, one change of title at most, the build window at the end (${JSON.stringify(seen)}; ${engine})`);
  }
  await idle(page); // the built area's files are read now: the server stays until they are
  await v.close();
}

// ===== B1c: a window up while an area is looked up (train 1241, sheet-smoke: its veil stayed for ever) – the look-up
// ends while the window's own job still runs; the window closes when that job is done =====
{
  const v = await visit({ near: null }); // no question: nothing else holds the window
  const { page } = v;
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 60_000 }).catch(() => {});
  await page.evaluate(() => window.__wait.overlay().job('b1c', 10, 100, 'map', true));
  const up = await page.waitForSelector('#waitwin', { timeout: 10_000 }).then(() => true, () => false);
  await page.evaluate(() => { const o = window.__wait.overlay(); o.asking(true); o.asking(false); o.remove('b1c'); });
  const gone = await page.waitForFunction(() => !document.getElementById('waitwin') && !document.querySelector('.waitveil'), null, { timeout: 10_000 }).then(() => true, () => false);
  const left = gone ? '' : await page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent ?? 'veil only');
  check(up && gone, `B1c a window up while an area was looked up closes when its job is done (up ${up}, still there: ${left || '–'})`);
  await v.close();
}

// ===== B3: first visit through a shared plan link, nothing built there =====
{
  const v = await visit({ near: SALIDA, hash: '#p=' + LINK });
  const { page, requests, errors } = v;
  await page.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 60_000 }).catch(() => {});
  check((await page.evaluate(() => window.__state.points.length)) === 2, 'B3 the link opens the plan (two points)');
  const c = await page.evaluate(() => window.__map.getCenter());
  check(Math.abs(c.lng - 11.17) < 0.5 && Math.abs(c.lat - 46.68) < 0.5, `B3 the view is on the plan, not on the rough place (${c.lng.toFixed(2)}, ${c.lat.toFixed(2)})`);
  await page.waitForSelector('#msgcards .msgcard', { timeout: 10_000 }).catch(() => {});
  const q = await question(page);
  check(!!q && /Load maps\?/.test(q.text) && q.buttons.includes('Load maps'), `B3 the same question „Load maps?“ over the plan („${q?.text?.slice(0, 90)}“)`);
  // a link preview / crawler: the page loaded, the plan routed, nobody taps → nothing built
  await page.waitForTimeout(PREVIEW_MS); // stays off: no area asked without a tap
  check(areaAsks(requests).length === 0, `B3 no tap for ${PREVIEW_MS / 1000} s: no area asked (${JSON.stringify(areaAsks(requests))})`);
  await tap(page, 'Load maps').catch(() => {});
  for (let i = 0; i < 50 && !areaAsks(requests).length; i++) await page.waitForTimeout(100);
  const meran = cellOf(46.67, 11.16);
  check(areaAsks(requests).some((r) => r.cells.includes(meran)), `B3 the tap: the plan's areas asked (${JSON.stringify(areaAsks(requests))})`);
  check(errors.length === 0, `B3 no page error (${errors.slice(0, 3)})`);
  await v.close();
}
// B3b: a cut link → the app's words, an empty planner, no page error
{
  const v = await visit({ near: null, hash: '#p=' + LINK.slice(0, 12) });
  const { page, errors } = v;
  // the link is read by the engine worker: its words waited for (up to 30 s), not read after a fixed 2 s
  await page.waitForFunction(() => /This plan link can.t be read/.test((window.__statusLog ?? []).join(' | ') + ' ' + document.body.innerText), null, { timeout: 30_000 }).catch(() => {});
  const said = await page.evaluate(() => (window.__statusLog ?? []).join(' | ') + ' ' + document.body.innerText);
  check(/This plan link can.t be read/.test(said), 'B3b a cut link: „This plan link can\'t be read …“');
  check((await page.evaluate(() => window.__state.points.length)) === 0 && errors.length === 0, `B3b an empty planner, no page error (${errors.slice(0, 3)})`);
  await v.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); process.exit(fails.length ? 1 : 0);
