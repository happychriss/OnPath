// Never a blank map, every wait said, map areas on demand (docs/design/web-planner.md).
// A. No key on the host (owner step open): the owner's report reproduced – Locate jumps to a spot without cells. The
//    overview (outside any region package: Natural Earth water at the Bodensee) and a region package's relief (fake
//    package, solid magenta, Munich) stay visible at zoom 11–15; the strip says that the detailed map is not available
//    on the web yet. Nothing hangs. (C: a page opened on a spot without cells says "Overview only – set a point here …" and orders nothing.)
// B. Key + a fake doorman behind the host's real proxy (web/host/src/maps.js): Locate → "Finding your location…" →
//    the own area is requested once (reason point) → the wait window (form A, owner 2026-11-19) says it with the app's
//    words: since 2026-12-11 the build window with its own title from its first moment (the server answered first);
//    window "New map for this area" with "This takes about 5 minutes once; …" (no rows, no time line); the doorman's
//    40 % moves the bar → ready: current.json appears in the store, the page reloads the cell sources (requests go to
//    the new version folder) and the window closes by itself.
// C. Location denied → a red line that says how to allow it.
// D. Planning: the sheet says "Loading the route planner…"; the wait window "Map for your area · 45 %" (routing data)
//    and "Calculating the route · 80 %" – one bar, a percent all the way.
// B3. A limit of the map server holds the area (doorman `wait` hour / day / off): the build window, or the paused window
//    with the app's words (MapLoadUi.serverHold) – German, Berlin time.
// E. The map areas along a loaded route load beside the map: the sign (form B) – one percent, tap → details, Cancel all.
// Usage: node test/areas-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { serve } from './serve.mjs';
import { waitForDrawing } from './drawing.mjs';
import { writeFakePackage, writeFakeCell } from './fake-package.mjs';
import { handleMaps } from '../../host/src/maps.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { replacing } from './replaceask.mjs';
import { segmentsDir, checks, launch } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
// the app's own words (strings/…/values/*.xml, English – the wait window's titles come from there): a wording change
// stays in one place
const appXml = path.resolve(here, '../../../strings/src/commonMain/composeResources/values');
const word = (k) => { for (const f of fs.readdirSync(appXml)) { const m = new RegExp(`<string name="${k}">([^<]*)</string>`).exec(fs.readFileSync(path.join(appXml, f), 'utf8')); if (m) return m[1].replace(/\\'/g, "'"); } throw new Error(`no string ${k}`); };
const dist = path.resolve(here, '../dist');
const segments = segmentsDir(process.argv[2]);
const overview = fs.existsSync(path.join(dist, 'overview/base.pmtiles'));
const store = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-areas-'));
writeFakePackage(store, 68, 44); // Munich, Augsburg: magenta relief z7–9
const MUNICH = { latitude: 48.137, longitude: 11.575 };
const cellX = Math.floor(((MUNICH.longitude + 180) / 360) * 1024);
const cellY = Math.floor(((1 - Math.log(Math.tan((MUNICH.latitude * Math.PI) / 180) + 1 / Math.cos((MUNICH.latitude * Math.PI) / 180)) / Math.PI) / 2) * 1024);
const CELL = `10-${cellX}-${cellY}`;

const { check, fails, errors } = checks();
const browser = await launch();
async function open(ctxOpts, at, serverOpts, before = null) {
  const log = [];
  const { server, url } = await serve({ dist, segments, dataDir: store, log, ...serverOpts });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, ...ctxOpts });
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); if (process.env.DEBUG_AREAS && !/404/.test(m.text())) console.log('console', m.text().slice(0, 200)); });
  await page.addInitScript(() => {
    window.__statusLog = []; window.__winLog = []; window.__beside = [];
    addEventListener('DOMContentLoaded', () => new MutationObserver(() => {
      const s = document.getElementById('status');
      if (s?.textContent) window.__statusLog.push((s.classList.contains('busy') ? '[busy] ' : '') + s.textContent);
      // the wait window (form A, owner 2026-11-19): its title and its percent – the map of a new place and the route
      const o = document.getElementById('waitwin');
      // one message at a time: no map note beside the wait window (owner 2026-11-19 – „Nur Übersicht …“ while that map loads)
      const note = [...document.querySelectorAll('#mapnotes .mapnote')].find((n) => n.getClientRects().length && getComputedStyle(n).display !== 'none');
      if (o && note && window.__beside.length < 5) window.__beside.push(note.textContent);
      if (o && /\d+ %/.test(o.textContent)) window.__shownPct = (window.__shownPct ?? 0) + 1; // a number on screen (never – VISION 2026-11-27)
      const ot = o && `[busy] ${o.querySelector('.wwtitle')?.textContent} · ${o.dataset.pct} %`;
      if (ot && window.__statusLog.at(-1) !== ot) window.__statusLog.push(ot);
      if (!o && window.__statusLog.length && window.__statusLog.at(-1) !== '[gone]' && window.__statusLog.at(-1).includes(' %')) window.__statusLog.push('[gone]');
      const rows = o && (window.__wait.overlay().now?.steps ?? []).map((l) => l.state + ':' + l.label).join(', ') + ' | ' + o.querySelector('.wwline')?.textContent;
      if (rows && window.__winLog.at(-1) !== rows) window.__winLog.push(rows);
    }).observe(document.body, { subtree: true, childList: true, characterData: true }));
  });
  await before?.(page);
  await page.goto(url + 'index.html?waitMs=0&at=' + at); // waitMs=0: the route's wait box at once (no 1 s delay)
  await page.waitForFunction(() => window.__map?.isStyleLoaded() && document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  return { page, ctx, server, log };
}
const strip = (page) => page.evaluate(() => document.getElementById('mapnotes').innerText);
const waitStrip = (page, text, ms = 20_000) => page.waitForFunction((t) => document.getElementById('mapnotes').innerText.includes(t), text, { timeout: ms }).then(() => true, () => false);
const idle = (page) => page.evaluate(() => new Promise((r) => { const m = window.__map; m.once('idle', () => setTimeout(r, 300)); m.triggerRepaint(); setTimeout(r, 15_000); }));
/** RGB at the map centre (+[dx], [dy]) as the user sees it. */
async function pixel(page, dx = 150, dy = 120) {
  const r = await page.locator('#map').boundingBox();
  const shot = await page.screenshot({ clip: { x: Math.round(r.x + r.width / 2 + dx), y: Math.round(r.y + r.height / 2 + dy), width: 1, height: 1 } });
  return page.evaluate(async (b64) => {
    const img = new Image(); img.src = 'data:image/png;base64,' + b64; await img.decode();
    const c = new OffscreenCanvas(1, 1); const g = c.getContext('2d'); g.drawImage(img, 0, 0);
    return [...g.getImageData(0, 0, 1, 1).data.slice(0, 3)];
  }, shot.toString('base64'));
}
const magenta = ([r, g, b]) => r - g > 50 && b - g > 40;

// ---- A: no key – the owner's report: Locate → a spot without cells ----
{
  const { page, ctx, server } = await open({ geolocation: { ...MUNICH, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: (req) => handleMaps(req, {}) });
  await page.click('#locate');
  await page.waitForFunction(() => window.__map.getZoom() >= 14.9 && Math.abs(window.__map.getCenter().lat - 48.137) < 0.01, null, { timeout: 20_000 });
  // 165 km from the start: a far flight (F-MAP-14) – the package's relief comes back at its end, under a picture that fades
  await page.waitForFunction(() => !document.querySelector('.flightpicture') && window.__map.getStyle().layers.every((l) => (l.minzoom ?? 0) < 24), null, { timeout: 20_000 });
  await idle(page);
  check(await waitStrip(page, 'not available on the web yet', 15_000), 'no key on the host: the strip says the detailed map is not available on the web yet (nothing hangs)');
  if (overview) {
    const px = await pixel(page);
    check(magenta(px), `zoom 15 in a region package without cells: its relief goes on, magnified – never blank (pixel ${px})`);
    await page.screenshot({ path: path.join(here, '../../engine/build/areas-nokey.png') });
    await page.evaluate(() => window.__map.jumpTo({ center: [9.4, 47.6], zoom: 11 }));
    await idle(page);
    const under = await page.evaluate(() => window.__map.queryRenderedFeatures().filter((f) => f.layer.id.endsWith('~under')).length);
    check(under > 0, `zoom 11 at the Bodensee (no cell, no package): the overview draws (${under} features)`);
    const cover = await page.evaluate(() => window.__map.getSource('detail-cover')?.serialize().data.features.length ?? 0);
    check(cover === 0, `no cover where no cell draws (${cover})`);
  } else console.log('skip  overview pixels: this build has no overview files (ONPATH_OVERVIEW_DIR)');
  await ctx.close(); server.close();
}

// ---- B: key + fake doorman behind the real proxy ----
{
  const asked = [], ids = [];
  let polls = 0;
  let page = null, answeredAt = null; // the server's first estimate leaves at [answeredAt] (the page's clock)
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    if (req.headers.get('x-onpath-key') !== 'k') return Response.json({ error: 'unknown app key' }, { status: 401 });
    if (u.pathname === '/v1/cells/request') {
      const b = await req.json(); asked.push(b);
      // the server's answer a moment late: the window is up before any estimate (the „3 minutes“ flash, 2026-11-19)
      await new Promise((r) => setTimeout(r, 1500));
      answeredAt = await page.evaluate(() => performance.now()); // on the page's clock, before the answer leaves
      return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 290 })), poll_s: 5 });
    }
    const ids = u.searchParams.get('ids').split(',');
    polls++;
    if (polls >= 2) { // built: the bucket gets the cell's current.json (the page reads the files in place)
      // with real (fake) files: an empty version would rightly be reported as "could not be loaded" (cells.ts)
      writeFakeCell(store, cellX, cellY, 'web-test-s7');
      return Response.json({ cells: ids.map((id) => ({ id, state: 'ready', version: 'web-test-s7' })), poll_s: 60 });
    }
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: 0.4, eta_s: 110 })), poll_s: 5 });
  } };
  const opened = await open({ geolocation: { ...MUNICH, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: (req) => { if (req.method === 'POST') ids.push(req.headers.get('x-onpath-browser')); return handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }); } });
  page = opened.page;
  const { ctx, server, log } = opened;
  // the page's first map done first: on a slow runner the area otherwise joins that map's window at 55–94 %, where the
  // doorman's 40 % cannot show (run 45062448790, the open question about a bar standing at 94 %) – this block is about its own bar
  await idle(page);
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 });
  // the window's line every 50 ms from its first appearance (the „3 minutes“ flash before the server's estimate)
  await page.evaluate(() => { window.__lines = []; window.__lTimer = setInterval(() => {
    const w = document.getElementById('waitwin');
    if (w || window.__lines.length) window.__lines.push({ t: performance.now(), line: w?.querySelector('.wwline')?.textContent ?? '',
      rows: w ? (window.__wait.overlay().now?.steps ?? []).map((l) => l.state + ':' + l.label).join(', ') + ' ' + w.dataset.pct + ' %' : '' });
  }, 50); });
  await page.click('#locate');
  // what the page did meanwhile, for a failure message (CI: the window late on two cores)
  await page.evaluate(() => { window.__bLog = []; const t0 = performance.now(); window.__bTimer = setInterval(() => {
    const w = document.getElementById('waitwin');
    const s = `win=${!!w} rows=${(window.__wait.overlay().now?.steps ?? []).length ?? 0} title=${w?.querySelector('.wwtitle')?.textContent ?? ''} engine=${window.__wait.ready()}/${window.__wait.loadMs()} strip=${document.getElementById('mapnotes').innerText.slice(0, 40)} moving=${window.__map.isMoving()}`;
    if (window.__bLog.at(-1)?.s !== s) window.__bLog.push({ t: Math.round(performance.now() - t0), s }); }, 100); });
  const win = () => page.evaluate(() => { const w = document.getElementById('waitwin'); return w ? { title: w.querySelector('.wwtitle').textContent, pct: +w.dataset.pct,
    rows: (window.__wait.overlay().now?.steps ?? []).map((l) => l.state + ':' + l.label), line: w.querySelector('.wwline').textContent } : null; });
  // this area's window, by its own first row: the page's first map may still have a window of its own that is closing
  // (CI 2026-11-21: a window was there, one call later none, then this one)
  // since 2026-12-11 (Chriss / captain: one window, one title) the window waits for the map server's answer and comes with
  // the build window's title from its first moment – never first „Map for your area“ with „being prepared“
  const came = await page.waitForFunction(() => !!document.getElementById('waitwin'), null, { timeout: 30_000 }).then(() => true, () => false);
  const w1 = await win();
  const buildTitle = word('maps_build_new_title'); // the page's own word (web/app/src/gen/texts.ts, English)
  check(came && w1?.title === buildTitle && w1.rows.length === 0, `the own area is requested: the build window „${buildTitle}“ from its first moment ${JSON.stringify(w1)}`);
  const bLog = await page.evaluate(() => { clearInterval(window.__bTimer); return window.__bLog; });
  if (!came) console.log('(page: ' + bLog.map((x) => `${x.t} ${x.s}`).join('\n       ') + ')');
  check(!(await strip(page)).includes('Preparing map'), 'one wait: no strip line beside the window');
  for (let i = 0; i < 100 && answeredAt == null; i++) await page.waitForTimeout(100); // the server's first answer
  // the server builds the area (queued / building): the build window (Chriss 2026-12-05, nachher2) – its own title, the
  // server's minutes in the one text, no rows, no line under the bar
  const built = await page.waitForFunction(() => { const w = document.getElementById('waitwin');
    return w?.querySelector('.wwtitle')?.textContent === 'New map for this area' && /^OnPath is free and open source\. That is why we only build maps when someone needs them\. /.test(w.querySelector('.wwnote')?.textContent ?? ''); }, null, { timeout: 10_000 }).then(() => true, () => false);
  // the server's estimate at the bar's right end: waited for (the window now opens with the server's answer – its time
  // follows on the next tick), never read at one fixed moment (testing.md)
  await page.waitForFunction(() => /^About \d+ min$/.test(document.querySelector('#waitwin .wwleft')?.textContent ?? ''), null, { timeout: 5_000 }).catch(() => {});
  const bw = await page.evaluate(() => { const w = document.getElementById('waitwin'); return w ? { note: w.querySelector('.wwnote')?.textContent ?? '', rows: (window.__wait.overlay().now?.steps ?? []).length, line: w.querySelector('.wwline')?.textContent ?? '', left: w.querySelector('.wwleft')?.textContent ?? '' } : null; });
  // since 2026-12-06 (Fassung C) the build text carries no number – the server's estimate stands at the bar's right end
check(built && bw?.rows === 0 && !/\d/.test(bw?.line ?? '') && /^About \d+ min$/.test(bw?.left ?? ''), `while built: the build text without a number, the server's estimate at the bar, no rows, no time line (${JSON.stringify(bw)})`);
  {
    const at = answeredAt;
    const lines = await page.evaluate(() => window.__lines); // the sampler runs on to the window's end (checked below)
    // no time text (a stalled bar may say „taking a bit longer…“ – that is no number; CI 2026-11-20 on two cores: the
    // page's first map still loading said „about 5 seconds left“ by its tiles' assumed size)
    const early = lines.filter((x) => at != null && x.t < at && /left/.test(x.line));
    // since 2026-12-11 the window waits for the server's answer: samples before it may be none – none may show a time
    check(at != null && early.length === 0,
      `no time before the server's first estimate (${lines.filter((x) => at != null && x.t < at).length} samples before it; ${[...new Set(early.map((x) => x.line + ' [' + x.rows + ']'))].join(' · ')})`);
  }
  // the own area once (point); since 2026-12-06 the neighbours within 5 km may follow as one more request (near, never the own)
  const ownAsks = asked.filter((b) => b.reason === 'point'), nearAsks = asked.filter((b) => b.reason === 'near');
  const pkAsks = asked.filter((b) => b.reason === 'refresh'); // the region packages under them (map-cells.md)
  check(ownAsks.length === 1 && ownAsks[0].cells.join() === CELL && asked.every((b) => b.formats.join() === '2') && asked.length === ownAsks.length + nearAsks.length + pkAsks.length
    && nearAsks.every((b) => !b.cells.includes(CELL)) && pkAsks.every((b) => b.cells.every((c) => c.startsWith('7-'))),
    `the own area through the proxy (point), its neighbours near, the region packages quietly (refresh): ${JSON.stringify(asked)}`);
  check(ids.length >= 1 && ids.every((x) => x === ids[0]) && /^[0-9a-f]{32}$/.test(ids[0] ?? ''), `every request carries the browser's random id (quotas): ${ids[0]}`);
  const p0 = (await win())?.pct ?? 0;
  // it moves on with the doorman's 40 % – unless a slow runner's time-based bar already stands that high (84 / 94 % on CI
  // before the answer came): then it may only stand (never back: checked below over the whole window)
  const moved = await page.waitForFunction((a) => +(document.getElementById('waitwin')?.dataset.pct ?? 0) > a, p0, { timeout: 15_000 }).then(() => true, () => false);
  check(moved || p0 >= 80, `polling: the doorman's 40 % moves the bar (from ${p0} %${moved ? '' : ', it stood – already that high'})`);
  const gone = await page.waitForFunction(() => !document.getElementById('waitwin') && document.getElementById('mapnotes').hidden, null, { timeout: 20_000 }).then(() => true, () => false);
  check(gone, 'ready: the window closes by itself (no "done" message)');
  {
    // once up, this area's window stays to its end: no gap in it – sampled every 50 ms over its whole life (test/areas-gap-
    // samples, captain 2026-12-12: the check once saw a single sample); the first map's window was idle before the click
    const lines = await page.evaluate(() => { clearInterval(window.__lTimer); return window.__lines; });
    const ownAt = lines.findIndex((x) => x.rows), lastAt = lines.findLastIndex((x) => x.rows);
    const life = ownAt < 0 ? [] : lines.slice(ownAt, lastAt + 1);
    const gaps = life.filter((x) => !x.rows).length;
    check(life.length >= 20 && gaps === 0, `the area's window stays up once it is there (${gaps} samples without it, of ${life.length} over ${life.length ? Math.round(life.at(-1).t - life[0].t) : 0} ms)`);
  }
  // the window of the own area (the last one – the page's first map may have had its own before)
  const all = await page.evaluate(() => window.__statusLog);
  const lastWin = all.slice(all.lastIndexOf('[gone]', all.length - 2) + 1);
  const pcts = lastWin.map((x) => /· (\d+) %$/.exec(x)?.[1]).filter(Boolean).map(Number);
  check(pcts.length > 1 && pcts.every((v, i) => !i || v >= pcts[i - 1]) && pcts.at(-1) === 100, `never back, 100 at the end (${pcts.join(' ')})`);
  await idle(page);
  check(log.some((u) => u.includes(`/data/cells/f2/10/${cellX}/${cellY}/web-test-s7/`)), 'ready: the page reloads the cell sources and reads the new version in place');
  await page.evaluate(() => window.__map.jumpTo({ center: [11.6, 48.15], zoom: 14 })); // moves and rests inside the same area again
  await page.waitForTimeout(5000); // stays off: the area is not asked for a second time
  check(asked.filter((b) => b.cells.includes(CELL)).length === 1, `the area is asked for once (dedupe; ${asked.filter((b) => b.cells.includes(CELL)).length} requests for it)`);
  // a failed area: the map's note says it with „Try again“ (the app's CellCards.Failed card, common_try_again – captain
  // 2026-12-04: the same situation, the same button); a tap asks for the area again
  const before = asked.length;
  const failCell = `10-${cellX + 3}-${cellY + 3}`;
  await page.evaluate((id) => { const a = window.__areas; a.job = { why: 'point', own: id, ids: [id] }; a.states.set(id, { s: 'failed', reason: 'Test failure', retry: true }); a.hidden = false; a.show(); }, failCell);
  const note = await page.evaluate(() => { const n = document.querySelector('#mapnotes .mapnote.error'); return n ? { title: n.querySelector('.title')?.textContent, btn: n.querySelector('button.act')?.textContent } : null; });
  check(note?.title === 'Test failure' && note?.btn === 'Try again', `a failed area: the note with „Try again“ (${JSON.stringify(note)})`);
  if (note?.btn) await page.click('#mapnotes .mapnote.error button.act');
  // the request follows the click's handling: waited for (polled up to 30 s), not counted after a fixed 2 s
  for (const end = Date.now() + 30_000; !(asked.length > before && asked.at(-1)?.cells?.includes(failCell)) && Date.now() < end;) await page.waitForTimeout(100);
  check(asked.length > before && asked.at(-1)?.cells?.includes(failCell), `„Try again“ asks for the area again (${asked.length - before} requests)`);
  // a failure asking again cannot mend (a refused request – the app's REFUSED / app too old): „Hide“ only, no promise
  const hardCell = `10-${cellX + 5}-${cellY + 5}`;
  await page.evaluate((id) => { const a = window.__areas; a.job = { why: 'point', own: id, ids: [id] }; a.states.set(id, { s: 'failed', reason: 'Hard failure', retry: false }); a.hidden = false; a.show(); }, hardCell);
  // (the retried area's own wait window may still cover the notes for a moment)
  await page.waitForFunction(() => !!document.querySelector('#mapnotes .mapnote.error'), null, { timeout: 15_000 }).catch(() => {});
  const hard = await page.evaluate(() => { const n = document.querySelector('#mapnotes .mapnote.error'); return n ? { title: n.querySelector('.title')?.textContent, btn: n.querySelector('button.act')?.textContent ?? null } : null; });
  check(hard?.title === 'Hard failure' && hard.btn === null, `a failure not worth asking again: no „Try again“ (${JSON.stringify(hard)})`);
  await ctx.close(); server.close();
}

// ---- B1: no area is built (owner 2026-12-05: the old window stays for it) – routing data by its real bytes at a measured
//      rate: the old title, its rows and „minutes left“ in the line as before, no build text ----
{
  const { page, ctx, server } = await open({}, '11.16,46.67,12', {});
  await idle(page);
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 }).catch(() => {});
  // 1 MB a second of 150 MB: about 2–3 minutes left once the rate is measured
  await page.evaluate(() => { let d = 0; window.__rdTimer = setInterval(() => { d += 250_000; window.__wait.overlay().job('rd-test', d, 150_000_000, 'routing'); }, 250); });
  // the time left stands beside the title, „About 3 min left“ (Chriss) – no sentence with a running number
  const said = await page.waitForFunction(() => /^About \d+ min left$/.test(document.querySelector('#waitwin .wwleft')?.textContent ?? ''), null, { timeout: 20_000 }).then(() => true, () => false);
  const ow = await page.evaluate(() => { const w = document.getElementById('waitwin'); if (!w) return null; const head = w.querySelector('.wwtitle').getBoundingClientRect(), left = w.querySelector('.wwleft')?.getBoundingClientRect() ?? { left: -1, top: 0, bottom: 0 };
    return { title: w.querySelector('.wwtitle')?.textContent, rows: (window.__wait.overlay().now?.steps ?? []).length, left: w.querySelector('.wwleft')?.textContent,
      line: w.querySelector('.wwline')?.textContent, note: w.querySelector('.wwnote')?.textContent || null,
      beside: left.left >= head.right - 1 && Math.abs((left.top + left.bottom) / 2 - (head.top + head.bottom) / 2) < 12 }; });
  check(said && ow?.title !== 'New map for this area' && ow.rows > 0 && !ow.note && ow.beside && !/\d/.test(ow.line ?? ''),
    `no area built: the old window, the time left beside the title, no number in the line (${JSON.stringify(ow)})`);
  await page.evaluate(() => { clearInterval(window.__rdTimer); window.__wait.overlay().finish('rd-test'); });
  await ctx.close(); server.close();
}

// ---- B2: an area joins a window that is really still running. The first map's wait is held open at 30 % through the page's
//      own wait (a job like its tiles', which not every test machine has data for) until the area has joined, so the order
//      is forced on any machine. One window all along, its number never back, 100 at the end. ----
{
  const GRAZ = { latitude: 47.0707, longitude: 15.4395 };
  const vx = Math.floor(((GRAZ.longitude + 180) / 360) * 1024);
  const vy = Math.floor(((1 - Math.log(Math.tan((GRAZ.latitude * Math.PI) / 180) + 1 / Math.cos((GRAZ.latitude * Math.PI) / 180)) / Math.PI) / 2) * 1024);
  let polls = 0;
  // what the doorman was asked and what the window showed, for the failure message (red once on CI 2026-12-06, web.yml
  // 47592798023, not reproduced locally – also not with the CPU 6× / 12× slower or the page hanging 7 s)
  const calls = [];
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    if (u.pathname === '/v1/cells/request') {
      const b = await req.json();
      calls.push(`request ${b.cells} at ${Date.now()}`);
      return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 290 })), poll_s: 5 });
    }
    const ids = u.searchParams.get('ids').split(',');
    calls.push(`status ${ids} #${polls + 1} at ${Date.now()}`);
    if (++polls >= 2) {
      writeFakeCell(store, vx, vy, 'web-test-b2');
      return Response.json({ cells: ids.map((id) => ({ id, state: 'ready', version: 'web-test-b2' })), poll_s: 60 });
    }
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: 0.4, eta_s: 110 })), poll_s: 5 });
  } };
  const { page, ctx, server } = await open({ geolocation: { ...GRAZ, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  await idle(page);
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 });
  await page.evaluate(() => window.__wait.overlay().job('held', 30, 100, 'map', true));
  const up = await page.waitForFunction(() => document.getElementById('waitwin') && window.__wait.overlay().isOpen('held'), null, { timeout: 15_000 }).then(() => true, () => false);
  check(up, 'B2: a map wait is running, its window is up');
  await page.evaluate(() => {
    window.__b2 = { el: document.getElementById('waitwin'), pcts: [], gaps: 0, other: 0 };
    window.__b2t = setInterval(() => {
      const w = document.getElementById('waitwin'), b = window.__b2;
      if (!w) { if (!b.closed) b.gaps++; return; }
      if (w !== b.el) b.other++;
      b.pcts.push(+w.dataset.pct);
      const rows = (window.__wait.overlay().now?.steps ?? []).map((li) => li.state + ':' + li.label).join('|');
      if (rows !== b.lastRows) { (b.rowlog ??= []).push(`${Date.now()} ${w.querySelector('.wwtitle')?.textContent ?? ''} [${rows || 'no rows'}]`); b.lastRows = rows; }
    }, 25);
    // the join's "being prepared" row can pass within a frame on a loaded runner: a DOM observer sees every state of it
    // … and the window's title in that same moment: the row lasts only until the doorman's first status, then the window is
    // the build window (MapWaitRules newBuild: „New map for this area“) – read later, the title is that one (the
    // flake of 48694601044 / 48747917399)
    // … and every number the window shows: a slow page's last number (100) can stand shorter than one 25 ms sample (6×
    // slow mode: „100 at the end (39)“ – the 100 came and went between two samples)
    const seen = () => { const r = window.__wait.overlay().now?.steps[0]; if (r?.state === 'now' && r.label === 'being prepared' && !window.__b2.prepared) {
      window.__b2.prepared = true; window.__b2.preparedTitle = document.querySelector('#waitwin .wwtitle')?.textContent; }
      const w = document.getElementById('waitwin'); if (w && w === window.__b2.el && w.dataset.pct != null && window.__b2.pcts.at(-1) !== +w.dataset.pct) window.__b2.pcts.push(+w.dataset.pct); };
    window.__b2o = new MutationObserver(seen); window.__b2o.observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true });
  });
  const before = await page.evaluate(() => +document.getElementById('waitwin').dataset.pct);
  // the wait window is modal since 56abfc513 (its veil takes clicks): the locate button's own action, as a fix would start it
  await page.evaluate(() => document.getElementById('locate').click());
  const joined = await page.waitForFunction(() => window.__b2.prepared === true, null, { timeout: 30_000 }).then(() => true, () => false);
  // a join that comes within the first 25 ms leaves no sample yet (CI flaked with „()“): the window's number now is one
  const during = await page.evaluate(() => { const w = document.getElementById('waitwin'); if (w) window.__b2.pcts.push(+w.dataset.pct);
    return { running: window.__wait.overlay().isOpen('held'), title: document.querySelector('#waitwin .wwtitle')?.textContent, ...window.__b2, el: undefined }; });
  check(joined && during.running, `B2: the area joined while that wait was still running (from ${before} %)` +
    (joined && during.running ? '' : ` – joined ${joined}, running ${during.running}; window: ${JSON.stringify(during.rowlog)}; doorman: ${JSON.stringify(calls)}`));
  check(during.preparedTitle === 'Map for your area', `B2: the joined window says the area's title ("${during.preparedTitle}"; now "${during.title}")`);
  check(during.gaps === 0 && during.other === 0, `B2: one window through the join (${during.gaps} samples without it, ${during.other} in another)`);
  check(during.pcts.length > 0 && during.pcts.every((v, i) => v >= before && (!i || v >= during.pcts[i - 1])), `B2: the number never goes back at the join (${[...new Set(during.pcts)].join(' ')})`);
  await page.evaluate(() => window.__wait.overlay().finish('held'));
  const gone = await page.waitForFunction(() => { if (document.getElementById('waitwin')) return false; window.__b2.closed = true; return document.getElementById('mapnotes').hidden; }, null, { timeout: 40_000 }).then(() => true, () => false);
  const end = await page.evaluate(() => { clearInterval(window.__b2t); window.__b2o.disconnect(); return { pcts: window.__b2.pcts, other: window.__b2.other }; });
  check(gone, 'B2: ready: the window closes by itself');
  check(end.other === 0 && end.pcts.every((v, i) => !i || v >= end.pcts[i - 1]), `B2: never back to the end (${[...new Set(end.pcts)].join(' ')})`);
  check(end.pcts.at(-1) === 100, `B2: 100 at the end (${end.pcts.at(-1)})`);
  await ctx.close(); server.close();
}

// ---- B3: a limit of the map server holds the area (the doorman's `wait`, Chriss 2026-12-05 17:27–17:32) – the window
//      as the app's (MapLoadUi.serverHold): hour → the build window with the server's minutes; day → paused (grey bar), „…
//      weiter ab 9:14 Uhr. …“ in the browser's own clock (Berlin); off → paused with its words. German page, Berlin time.
//      A picture of each window to web/engine/build/serverwait-<case>.png ----
for (const [name, place, cell, want] of [
  ['hour', { latitude: 48.306, longitude: 14.286 }, { state: 'queued', position: 1, eta_s: 290, wait: 'hour', retry_at: '2026-12-06T08:14:02.000Z' },
    { title: 'Neue Karte für diese Gegend', note: /^OnPath ist kostenlos und Open Source\. Deshalb erstellen wir Karten erst, wenn sie jemand braucht\. /, paused: false }], // the number at the bar since 2026-12-06; the text Chriss 2026-12-10
  ['day', { latitude: 47.809, longitude: 13.055 }, { state: 'queued', position: 1, wait: 'day', retry_at: '2026-12-06T08:14:02.000Z' },
    { line: 'Kartenserver hat sein Tageslimit erreicht – weiter ab 9:14 Uhr. Fertige Karten laden weiter.', paused: true }],
  ['off', { latitude: 47.269, longitude: 11.404 }, { state: 'queued', position: 1, wait: 'off' },
    { line: 'Neue Gebiete werden gerade nicht gebaut – fertige Karten laden weiter.', paused: true }],
]) {
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    const ids = u.pathname === '/v1/cells/request' ? (await req.json()).cells : u.searchParams.get('ids').split(',');
    return Response.json({ cells: ids.map((id) => ({ id, ...cell })), poll_s: 5 });
  } };
  const { page, ctx, server } = await open({ geolocation: { ...place, accuracy: 20 }, permissions: ['geolocation'], locale: 'de-DE', timezoneId: 'Europe/Berlin' },
    '11.16,46.67,12', { maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  await idle(page);
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 }).catch(() => {});
  await page.evaluate(() => document.getElementById('locate').click());
  const said = await page.waitForFunction((w) => { const e = document.getElementById('waitwin'); if (!e) return false;
    return w.title ? e.querySelector('.wwtitle')?.textContent === w.title && !!e.querySelector('.wwnote').textContent : e.querySelector('.wwline')?.textContent === w.line; },
  { title: want.title ?? null, line: want.line ?? null }, { timeout: 30_000 }).then(() => true, () => false);
  const w = await page.evaluate(() => { const e = document.getElementById('waitwin'); return e ? { title: e.querySelector('.wwtitle')?.textContent,
    note: e.querySelector('.wwnote')?.textContent || null, line: e.querySelector('.wwline')?.textContent,
    paused: e.classList.contains('paused'), sign: e.querySelector('.wwsign')?.hidden === false ? 'offline' : null, rows: (window.__wait.overlay().now?.steps ?? []).length } : null; });
  const ok = said && w && w.paused === want.paused && w.sign !== 'offline'
    && (want.note ? want.note.test(w.note ?? '') && w.rows === 0 && !w.line : w.line === want.line && !w.note && w.title !== 'Neue Karte für diese Gegend');
  check(ok, `B3 ${name}: the server's limit in the window as the app's (${JSON.stringify(w)})`);
  if (w) {
    const pct = await page.evaluate(() => +document.getElementById('waitwin').dataset.pct);
    if (want.paused) { await page.waitForTimeout(3000); const later = await page.evaluate(() => +(document.getElementById('waitwin')?.dataset.pct ?? -1)); // stays off: the bar does not move while the server holds the area
      check(later === pct, `B3 ${name}: the bar stands while the server holds the area (${pct} → ${later})`); }
    await page.locator('#waitwin').screenshot({ path: path.join(here, `../../engine/build/serverwait-${name}.png`) }).catch(() => {});
  }
  await ctx.close(); server.close();
}

// ---- C: a page opened on a spot without cells, then location denied ----
{
  let calls = 0;
  const { page, ctx, server } = await open({}, '11.16,46.67,12', { maps: (req) => { calls++; return handleMaps(req, {}); } });
  check(await waitStrip(page, 'Overview only – set a point here to load the detailed map', 15_000), `opened at zoom 12 without detailed map: "${(await strip(page)).split('\n')[0]}"`);
  await page.waitForTimeout(6000); // stays off: the resting map orders nothing
  check(calls === 0 && (await strip(page)).includes('Overview only'), `the map resting orders nothing (public page, A-011): ${calls} map-area calls`);
  await page.click('#locate');
  check(await waitStrip(page, 'Location is not allowed for this page', 10_000), `denied: "${(await strip(page)).replace(/\s+/g, ' ').slice(0, 90)}…"`);
  check(await page.evaluate(() => document.querySelector('.mapnote.error') != null), 'denied is a red line (ERROR) with a way out');
  await ctx.close(); server.close();
}

// ---- C2: the host's quota for new map areas reached (A-011): a plain grey line with the way on, nothing more asked ----
{
  let calls = 0;
  // Vienna: no cell there (B built Munich's)
  const { page, ctx, server } = await open({ geolocation: { latitude: 48.2082, longitude: 16.3738, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: () => { calls++; return Response.json({ error: 'quota reached', quota: 'browser' }, { status: 429 }); } });
  await page.click('#locate');
  // a host without numbers (older host): its own line; since 2026-12-05 (captain, like the app) said in the paused window
  // while the user waits there, else on the map – grey either way, never an error
  const said = await page.waitForFunction(() => {
    const w = document.getElementById('waitwin');
    const t = (w?.querySelector('.wwline')?.textContent ?? '') + ' ' + document.getElementById('mapnotes').innerText;
    return /enough new map areas for today/.test(t) ? t : null;
  }, null, { timeout: 15_000 }).then((h) => h.jsonValue(), () => null);
  check(!!said, `quota: "${(said ?? (await strip(page))).trim().split('\n')[0]}"`);
  const firstRound = calls; // the own area and its neighbours within 5 km go out together (the app's pointSet)
  check(await page.evaluate(() => !document.querySelector('.mapnote.error') && (document.querySelector('.mapnote.info') != null || !!document.querySelector('#waitwin.paused'))),
    'quota is grey (a paused window or an INFO line), not an error');
  await page.waitForTimeout(6000); // stays off: no second round is asked
  check(firstRound >= 1 && firstRound <= 2 && calls === firstRound, `one round (own area + its neighbours at once), then nothing more is asked (${firstRound} then ${calls} calls)`);
  await ctx.close(); server.close();
}

// ---- C2b: the quota reached while the user waits for a place's map (captain 2026-12-05: live the window stood at „wird
//      vorbereitet“ for good): it pauses at once – grey bar, the app's line maps_err_quota_day with the host's number and
//      time, the button stays – never „being prepared“ after one answer ----
const QUOTA_IP = () => Response.json({ error: 'quota reached', quota: 'ip', limit: 40, period: 'day',
  retry_at: new Date(Date.UTC(new Date().getUTCFullYear(), new Date().getUTCMonth(), new Date().getUTCDate() + 1)).toISOString() }, { status: 429 });
const QUOTA_LINE = /40 new areas requested today – more at \d{1,2}:\d{2}\./;
const QUOTA_LINE_RE = QUOTA_LINE;
{
  let calls = 0;
  const { page, ctx, server } = await open({ geolocation: { latitude: 48.2082, longitude: 16.3738, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: () => { calls++; return QUOTA_IP(); } });
  await page.click('#locate');
  const said = await page.waitForFunction((re) => {
    const w = document.getElementById('waitwin');
    const t = (w?.querySelector('.wwline')?.textContent ?? '') + ' ' + document.getElementById('mapnotes').innerText;
    return new RegExp(re).test(t) ? t : null;
  }, QUOTA_LINE.source, { timeout: 15_000 }).then((h) => h.jsonValue(), () => null);
  check(!!said, `quota ip, a place's map: the app's line with the host's number and time ("${(said ?? (await strip(page))).trim().slice(0, 120)}")`);
  const firstRound = calls;
  await page.waitForTimeout(4000);
  const win = await page.evaluate(() => { const w = document.getElementById('waitwin');
    return w ? { prep: /being prepared/.test(w.innerText), paused: w.classList.contains('paused'), button: !!w.querySelector('.wwcancel:not([hidden])') } : null; });
  // paused as the app's window (MapLoadUi Kind.SERVER: grey bar, the line, its rows stay where they were) – never the running
  // „being prepared“ with a moving bar
  const line = await page.evaluate(() => document.querySelector('#waitwin .wwline')?.textContent ?? '');
  check(!win || (win.paused && win.button && QUOTA_LINE_RE.test(line)), `the window never runs on at „being prepared“: paused, grey, the line, its button (${JSON.stringify(win)}, "${line}")`);
  check(firstRound >= 1 && firstRound <= 2 && calls === firstRound, `one round (own area + its neighbours at once), then nothing more is asked (${firstRound} then ${calls} calls)`);
  await ctx.close(); server.close();
}

// ---- C2c: the quota reached for the areas along a loaded route – no window open, the route stands without detailed map
//      (M4 2026-12-05: nothing said at all): the map's line says it ----
{
  // two points without detailed map (Innsbruck → Kufstein, as M4): their areas are asked first, then the route's – the
  // route's areas came after the quota and stood „asked“ for good, nothing said
  const { page, ctx, server } = await open({}, '11.6,47.4,9', { maps: () => QUOTA_IP() });
  const code = await page.evaluate(() => window.__engine.encode({ points: [[47.2654, 11.3928], [47.5830, 12.1700]],
    activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, code));
  await page.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
  const line = await page.waitForFunction((re) => {
    const w = document.getElementById('waitwin');
    const t = (w?.querySelector('.wwline')?.textContent ?? '') + ' ' + document.getElementById('mapnotes').innerText;
    return new RegExp(re).test(t) ? t : null;
  }, QUOTA_LINE.source, { timeout: 20_000 }).then((h) => h.jsonValue(), () => null);
  check(!!line, `quota ip, a route's areas: a line says it ("${(line ?? (await strip(page))).trim().slice(0, 120)}")`);
  await ctx.close(); server.close();
}

// ---- C3: a 429 without quota (a limit): said as a short pause with its minutes (owner 2026-12-02 1B) – never „No internet connection“ (owner 2026-11-27, the app's fix) ----
{
  const { page, ctx, server } = await open({ geolocation: { latitude: 48.2082, longitude: 16.3738, accuracy: 20 }, permissions: ['geolocation'] }, '11.16,46.67,12',
    { maps: () => Response.json({ error: 'busy' }, { status: 429, headers: { 'retry-after': '60' } }) });
  await page.click('#locate');
  const said = await page.waitForFunction(() => {
    const w = document.getElementById('waitwin');
    const t = (w?.querySelector('.wwline')?.textContent ?? '') + ' ' + document.getElementById('mapnotes').innerText;
    return /Short pause/.test(t) ? t : null;
  }, null, { timeout: 20_000 }).then((h) => h.jsonValue(), () => null);
  const all = await page.evaluate(() => (document.getElementById('waitwin')?.innerText ?? '') + ' ' + document.getElementById('mapnotes').innerText);
  check(!!said && /Short pause loading maps – continues in 1 minute/.test(said) && !/No internet|online/.test(all), `429: the true words, no "no internet" ("${(said ?? all).trim().slice(0, 120)}")`);
  await ctx.close(); server.close();
}

// ---- D: the sheet's waits while planning (zoom 8: no prefetch, so the plan downloads its routing data) ----
{
  const { page, ctx, server } = await open({}, '11.25,46.6,8', {});
  // the window comes 1 s into a map's wait and a faster route rightly shows none (no flash): the routing data takes
  // a moment here, as it does on the network – on a fast machine this server's answer alone can beat the 1 s
  await page.route(/\.rd5/, async (r) => { await new Promise((f) => setTimeout(f, 1_500)); await r.continue().catch(() => {}); });
  const clickAt = async (lon, lat) => {
    const p = await page.evaluate(([lo, la]) => { const q = window.__map.project([lo, la]); return [q.x, q.y]; }, [lon, lat]);
    await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]);
  };
  await clickAt(11.16, 46.67);
  await page.waitForSelector('.pointmenu');
  await page.click('.pointmenu button:first-of-type');
  await page.waitForTimeout(300);
  await clickAt(11.35, 46.5);
  // the plan is there (with this server the leg is drawn straight – „no path found“ – and a straight leg has no numbers
  // since route-not-ready rule 2, 2026-12-04: the plan itself is waited for, not the summary's length)
  await page.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
  const seen = await page.evaluate(() => window.__statusLog);
  check(seen.includes('[busy] Loading the route planner…'), 'engine start: "Loading the route planner…" with a spinner');
  const beside = await page.evaluate(() => window.__beside);
  check(beside.length === 0, `no map note while the wait window shows – it comes back after if still true (${JSON.stringify(beside)})`);
  // the routing data from this test server comes in a moment: the window may first show at its route step already
  check(seen.some((t) => /^\[busy\] (Map for your area|Map for this place|Calculating the route) · \d+ %$/.test(t)) && !(await page.evaluate(() => window.__shownPct ?? 0)), `the plan's wait: the window, its bar moving, never a number on screen (VISION 2026-11-27) ("${seen.find((t) => t.includes('%')) ?? 'not seen'}")`);
  console.log(`(the window's rows: ${(await page.evaluate(() => window.__winLog)).slice(0, 6).join(' ; ')})`);
  const lastWin = seen.slice(seen.lastIndexOf('[gone]', seen.length - 2) + 1);
  const pcts = lastWin.map((x) => /· (\d+) %$/.exec(x)?.[1]).filter(Boolean).map(Number);
  check(pcts.every((v, i) => !i || v >= pcts[i - 1]), `the window's percent never goes back (${pcts.join(' ')})`);
  check(seen.filter((t) => / %$/.test(t)).every((t) => /^\[busy\] (Map for your area|Map for this place|Calculating the route) · \d+ %$/.test(t)),
    `one window: the map's title, then the route's (${JSON.stringify([...new Set(seen.filter((t) => t.includes('%')).map((t) => t.replace(/ · \d+ %/, '')))])})`);
  await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
  check(!(await page.evaluate(() => document.getElementById('status').classList.contains('busy') || !!document.getElementById('waitwin'))), 'after the plan: no spinner, no window left');
  await ctx.close(); server.close();
}

// ---- E: the map areas along a loaded route (T4) load in the background while the view has its map: no sign, no
//      window, no pill (Chriss 2026-11-29, the three faces of waiting – nobody waits for them; was form B's sign) ----
{
  const doorman = { fetch: async (req) => {
    const u = new URL(req.url);
    const ids = u.pathname === '/v1/cells/request' ? (await req.json()).cells : u.searchParams.get('ids').split(',');
    calls++;
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: Math.min(0.9, 0.1 * calls), eta_s: 240 })), poll_s: 1 });
  } };
  let calls = 0;
  const { page, ctx, server } = await open({}, '11.14,46.67,9', { maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  // a loaded plan of four points (more than three new at once: only the route's areas are asked for, like the app)
  const code = await page.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6773, 11.1302], [46.6400, 11.1500], [46.6879, 11.1111]],
    activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, code));
  // the route's fit zooms in where no detailed map is yet: the user then waits for it (form A, the app's
  // MapLoadWait – a job while the view has no detailed map); zoomed out the view has its map – A turns into B by itself
  await page.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
  // the route's fit first (it may come late on a slow machine – CI's two cores), then out to zoom 9, and stay there
  await page.waitForFunction(() => window.__map.getZoom() >= 10 && !window.__map.isMoving(), null, { timeout: 30_000 }).catch(() => {});
  for (let k = 0; k < 5; k++) {
    await page.evaluate(() => window.__map.jumpTo({ zoom: 9 }));
    await page.waitForTimeout(1500);
    if (await page.evaluate(() => window.__map.getZoom() < 10 && !window.__map.isMoving())) break;
  }
  // the areas load in the background – the doorman is asked again and again – and nothing shows for them: no sign beside
  // the map, no window, no pill (Chriss 2026-11-29: nobody waits for them, the app's Plan map; was form B's ring + details)
  const signs = () => page.evaluate(() => { const e = document.getElementById('waitpill');
    return { sign: !!document.getElementById('besidesign'), win: !!document.getElementById('waitwin'), pill: !!e && !e.hidden }; });
  await page.waitForFunction(() => { const e = document.getElementById('waitpill'); return !document.getElementById('waitwin') && !(e && !e.hidden); }, null, { timeout: 30_000 }).catch(() => {});
  const c0 = calls;
  const looks = [];
  for (let k = 0; k < 12; k++) { looks.push(await signs()); await page.waitForTimeout(1000); } // the page polls every 5 s at the most
  check(calls > c0, `the route's areas load in the background (${calls - c0} doorman calls in 12 s)`);
  check(looks.every((l) => !l.sign && !l.win && !l.pill) && !(await strip(page)).includes('Preparing'),
    `no sign, no window, no pill and no strip line for them (${[...new Set(looks.map((l) => JSON.stringify(l)))].join(' ')})`);
  // a late answer about a spot the map has already left (CI 2026-11-21 on two cores): at zoom 11 the page asks whether
  // this spot has a detailed map; the view is back at zoom 9 before the answer comes. The old answer must not bring a
  // window (or a pill) over a view that has its map
  let held = 0;
  await page.route(/current\.json/, async (r) => { held++; await new Promise((f) => setTimeout(f, 1500)); await r.continue().catch(() => {}); });
  await page.evaluate(() => { const m = window.__map; m.jumpTo({ center: [11.9, 47.2], zoom: 11 }); m.jumpTo({ zoom: 9 }); });
  await page.waitForTimeout(3500);
  await page.unroute(/current\.json/);
  const late = await signs();
  check(held > 0 && !late.win && !late.pill && !late.sign, `a late answer about a spot already left: nothing shows (${JSON.stringify({ held, ...late })})`);
  if (process.env.SHOTS) await page.screenshot({ path: process.env.SHOTS + '-background.png' });
  await ctx.close(); server.close();
}

// ===== One sign, a bar that belongs to the loading (Chriss 2026-12-06 16:32 / 16:39) =====
// A plan into an open page whose areas the map server builds (the doorman: building, the progress rising slowly). The faces
// as for a person (no ?waitMs): (1) between the plan and the window no pill – an area built is known to take long, its window
// comes at once; (2) „OK“, later the sign tapped: the window again, its bar never below what it showed
{
  const t0 = Date.now();
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    const p = Math.min(0.9, (Date.now() - t0) / 240_000);
    const ids = u.pathname === '/v1/cells/request' ? (await req.json()).cells : u.searchParams.get('ids').split(',');
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: p, eta_s: 200 })), poll_s: 2 }); } };
  const emptyStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-onesign-'));
  const { server, url } = await serve({ dist, segments, dataDir: emptyStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=7.5,51.0,12');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
  await page.waitForTimeout(1500);
  const code = await page.evaluate(() => window.__engine.encode({ points: [[46.67, 11.16], [46.80, 11.40], [46.95, 11.62]], activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await page.evaluate(() => { const W = window.__seen = { pills: [], win: null, t0: performance.now() };
    const id = setInterval(() => { const p = window.__wait?.pill?.() ?? ''; if (p && !W.pills.includes(p)) W.pills.push(p);
      if (document.getElementById('waitwin') && W.win == null) { W.win = Math.round(performance.now() - W.t0); clearInterval(id); } }, 30); });
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, code));
  await page.waitForSelector('#waitwin', { timeout: 30_000 }).catch(() => {});
  const seen = await page.evaluate(() => window.__seen);
  check(seen.win != null && seen.pills.length === 0, `areas to build: the window at once, no pill before it (${JSON.stringify(seen)})`);
  // (2) the bar after „OK“ and the sign
  await page.waitForFunction(() => document.querySelector('#waitwin .wwcancel')?.textContent === window.__t('maps_to_background'), null, { timeout: 60_000 }).catch(() => {});
  await page.waitForTimeout(1500);
  const pct = () => page.evaluate(() => parseFloat(document.getElementById('waitwin')?.dataset.pct ?? 'NaN'));
  // the server only prepares: the one bar over building, loading and joining goes on by the build's time (Chriss 2026-12-27)
  const drawn = () => page.evaluate(() => { const b = document.querySelector('#waitwin .wwbar'); if (!b) return NaN;
    const w = [...b.querySelectorAll('i')].map((i) => parseFloat(i.style.width) || 0); return w.reduce((s, x) => s + x, 0) / w.length; });
  const before = await pct(), drawnBefore = await drawn();
  await page.click('#waitwin .wwcancel');
  await page.waitForTimeout(5000);
  await page.click('#bgsign', { timeout: 5_000 }).catch(() => {});
  const again = await page.waitForSelector('#waitwin', { timeout: 5_000 }).then(() => true, () => false);
  await page.waitForTimeout(600); // stays off: the bar never goes back
  const after = await pct();
  const drawnAfter = await drawn();
  check(again && after >= before && drawnAfter >= drawnBefore && drawnAfter > 0, `the sign tapped: the window again, never back (${before} % → ${after} %), its bar goes on (${drawnBefore} → ${drawnAfter})`);
  // (3) „Abbrechen“ beside „OK“ at a new map (Chriss 2026-12-27): window and sign go, the route stays, a change of it asks nothing again
  const stop = page.locator('#waitwin .wwstop');
  if (process.env.SHOTS) { await page.click('#waitwin .wwask', { timeout: 2_000 }).catch(() => {}); await page.screenshot({ path: process.env.SHOTS + '-newmap.png' }); }
  check(await stop.isVisible().catch(() => false) && await stop.textContent() === 'Cancel', 'a new map with a route has „Cancel“ beside „OK“');
  await stop.click({ timeout: 5_000 }).catch(() => {});
  await page.waitForTimeout(2500);
  const left = await page.evaluate(() => ({ win: !!document.getElementById('waitwin'), sign: (() => { const b = document.getElementById('bgsign'); return !!b && !b.hidden && b.offsetWidth > 0; })(), hash: location.hash.length }));
  check(!left.win && !left.sign, `„Cancel“: no window, no sign (${JSON.stringify(left)})`);
  await ctx.close(); server.close();
  fs.rmSync(emptyStore, { recursive: true, force: true });
}

// ===== A long tour: every area it crosses is asked for (no limit of 12), at most 12 per call, step by step; while some are
// missing a grey line says how many are there and that the rest follows; „Map loaded“ only once all of them are there =====
{
  const cutStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-cut-'));
  const calls = [], order = [];
  let polls = 0;
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    if (u.pathname === '/v1/cells/request') { const b = await req.json(); calls.push(b.cells.length); order.push(...b.cells.filter((c) => c.startsWith('10-'))); // the region packages (z7) aside
      return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 10 })), poll_s: 2 }); }
    // the first status answers: only the first 12 areas asked are built; then all
    const ids = u.searchParams.get('ids').split(',');
    const built = ++polls <= 3 ? ids.filter((id) => order.indexOf(id) < 12) : ids;
    for (const id of built) { const [, x, y] = id.split('-').map(Number); writeFakeCell(cutStore, x, y, 'web-test-cut'); }
    return Response.json({ cells: ids.map((id) => built.includes(id) ? { id, state: 'ready', version: 'web-test-cut' } : { id, state: 'queued', position: 1, eta_s: 10 }), poll_s: 2 }); } };
  const { server, url } = await serve({ dist, segments, dataDir: cutStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=7.5,51.0,9');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__areas, null, { timeout: 120_000 });
  // a long line east–west over the Alps: about 20 z10 areas
  const line = Array.from({ length: 200 }, (_, i) => [46.6, 10.2 + i * 0.03]);
  const crossed = new Set(line.map(([la, lo]) => `10-${Math.floor(((lo + 180) / 360) * 1024)}-${Math.floor(((1 - Math.log(Math.tan((la * Math.PI) / 180) + 1 / Math.cos((la * Math.PI) / 180)) / Math.PI) / 2) * 1024)}`)).size;
  await page.evaluate((l) => window.__areas.wantLine(l), line);
  for (let i = 0; i < 50 && new Set(order).size < crossed; i++) await page.waitForTimeout(200);
  check(crossed > 12 && new Set(order).size === crossed && calls.every((n) => n <= 12) && calls.length >= 2,
    `a long tour: all ${crossed} areas it crosses are asked for, at most 12 per call (${new Set(order).size} asked in calls of ${calls.join(', ')})`);
  const said = await page.waitForFunction((n) => { const t = document.getElementById('mapnotes')?.innerText ?? '';
    const m = /Detailed maps: (\d+) of (\d+) areas loaded\. The other (\d+) will follow\./.exec(t);
    return m && +m[2] === n && +m[1] === 12 && +m[3] === n - 12 ? m[0] : null; }, crossed, { timeout: 20_000 }).then((h) => h.jsonValue(), () => null);
  check(!!said, `while some are missing: how many are there, the rest follows ("${said ?? (await strip(page)).slice(0, 120)}")`);
  // sent to the background (the window's „Continue“): its sign says it, the line goes – one message at a time
  await page.evaluate(() => window.__areas.handOver());
  await page.waitForTimeout(500);
  const sign0 = await page.evaluate(() => document.getElementById('bgsign')?.textContent ?? null);
  const strip0 = await strip(page);
  check(sign0 !== 'Map loaded' && (sign0 ?? '') !== '' && !/Detailed maps:/.test(strip0), `in the background: its sign, not „Map loaded“, and no line beside it (${JSON.stringify(sign0)}, "${strip0.slice(0, 80)}")`);
  const done = await page.waitForFunction(() => window.__areas.job?.ids.every((id) => window.__areas.states.get(id)?.s === 'ready'), null, { timeout: 30_000 }).then(() => true, () => false);
  await page.waitForTimeout(800);
  const sign = await page.evaluate(() => document.getElementById('bgsign')?.textContent ?? null);
  const after = await strip(page);
  check(done && sign === 'Map loaded' && !/Detailed maps:/.test(after), `all there: „Map loaded“, the line gone (ready ${done}, sign ${JSON.stringify(sign)}, "${after.slice(0, 80)}")`);
  await ctx.close(); server.close();
  fs.rmSync(cutStore, { recursive: true, force: true });
}

// ===== A route's areas held (captain 2026-12-14, the app's fix/held-areas-say-why – VISION: nothing surprises): the server's
// day limit holds them, or there is no network – the line says what it waits for as the app's pill („Map is waiting for the
// server“ / „… for a connection“), never „… will follow“ as if they loaded, for a short route and a long one alike =====
for (const [name, long, offline] of [['server, short', false, false], ['server, long', true, false], ['no network', false, true]]) {
  const heldStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-held-'));
  // the server holds them by its day limit; for „no network“ the areas are queued as usual, then the connection goes
  const held = offline ? { id: '', state: 'queued', position: 1, eta_s: 300 } : { id: '', state: 'queued', position: 1, wait: 'day', retry_at: '2026-12-15T08:14:02.000Z' };
  let asked = 0;
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    const ids = u.pathname === '/v1/cells/request' ? (asked++, (await req.json()).cells) : u.searchParams.get('ids').split(',');
    return Response.json({ cells: ids.map((id) => ({ ...held, id })), poll_s: offline ? 2 : 30 }); } };
  const { server, url } = await serve({ dist, segments, dataDir: heldStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=7.5,51.0,9');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__areas, null, { timeout: 120_000 });
  const line = Array.from({ length: long ? 200 : 20 }, (_, i) => [46.6, 10.2 + i * 0.03]);
  await page.evaluate((l) => window.__areas.wantLine(l), line);
  if (offline) { for (let i = 0; i < 50 && !asked; i++) await page.waitForTimeout(100); await ctx.setOffline(true); } // asked, then the connection goes
  const want = offline ? 'Map is waiting for a connection' : 'Map is waiting for the server';
  const said = await page.waitForFunction((w) => (document.getElementById('mapnotes')?.innerText ?? '').includes(w), want, { timeout: 20_000 }).then(() => true, () => false);
  const text = (await strip(page)).replace(/\s+/g, ' ').slice(0, 140);
  check(said && !/will follow|loading/i.test(text), `a route's areas held (${name}): the line „${want}“, nothing that sounds like loading ("${text}")`);
  if (!offline) await page.screenshot({ path: path.join(here, `../../engine/build/held-route-${long ? 'long' : 'short'}.png`) }).catch(() => {});
  await ctx.close(); server.close();
  fs.rmSync(heldStore, { recursive: true, force: true });
}

// ===== A point near an area's edge (Chriss 2026-12-06 18:01 „Regionspaket und Nachbarn“, captain): as the app's
// CellTriggers.pointSet – its own area (reason point) and the neighbours within 5 km (reason near), not only the one =====
{
  const nbStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-nb-'));
  const asked = [];
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    if (u.pathname === '/v1/cells/request') { const b = await req.json(); asked.push(b); return Response.json({ cells: b.cells.map((id) => ({ id, state: 'queued', position: 1, eta_s: 200 })), poll_s: 30 }); }
    return Response.json({ cells: u.searchParams.get('ids').split(',').map((id) => ({ id, state: 'queued', position: 1, eta_s: 200 })), poll_s: 30 }); } };
  const quotaDb = fakeD1(); // the host's real counting (captain 2026-12-06: a package counts like an area)
  const { server, url } = await serve({ dist, segments, dataDir: nbStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman, SYNC: quotaDb }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  // the user's way (onboarding scenarios, captain 2026-12-09): a real click on the map sets the first point – never
  // window.__areas.wantPoint, which hid that the first point loaded no map (HP's fix of main.ts, 2026-12-09)
  await page.goto(url + 'index.html?lang=en&at=11.24,46.67,12');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__areas && window.__map, null, { timeout: 120_000 });
  // 11.24 E lies 0.8 km west of the edge of 10-543-* (11.25 E): the area east of it is a neighbour within 5 km
  // the first map loaded and its window gone – not only „no window“: that holds too in the moment before the window comes
  // (2026-12-11: the wait passed at 0.6 s, the window opened at 0.7 s and its veil took the click – no point set)
  await page.waitForFunction(() => window.__map?.isStyleLoaded() && window.__map.loaded() && window.__map.areTilesLoaded()
    && !document.getElementById('waitwin') && !document.querySelector('.waitveil'), null, { timeout: 30_000 }).catch(() => {});
  // no window waits for ever on the map (2026-12-10: raster-dem tiles left „reloading“ held „Map for your area“ open and
  // the map took no click): before the first click the view is loaded or its stuck tiles are given up (watchTiles)
  check(!(await page.evaluate(() => !!document.getElementById('waitwin'))), `the map's wait window closes by itself (${await page.evaluate(() => document.getElementById('waitwin')?.innerText.replace(/\s+/g, ' ').slice(0, 80) ?? 'closed')})`);
  await waitForDrawing(page);
  const xy = await page.evaluate(() => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([11.24, 46.67]); return [r.left + q.x, r.top + q.y]; });
  await page.mouse.click(xy[0], xy[1]);
  await page.waitForSelector('.pointmenu', { timeout: 10_000 }).then(() => page.click('.pointmenu button:first-of-type')).catch(() => {});
  await page.waitForFunction(() => window.__state.points.length === 1, null, { timeout: 10_000 }).catch(() => {});
  const seen = await page.evaluate(([x, y]) => { const e = document.elementFromPoint(x, y); return { points: window.__state.points.length, at: e ? `${e.tagName}#${e.id}.${e.className}` : null, menu: document.querySelector('.pointmenu')?.innerText?.replace(/\s+/g, ' ').slice(0, 80) ?? null, cards: document.querySelector('#msgcards')?.innerText?.replace(/\s+/g, ' ').slice(0, 80) ?? null, zoom: window.__map.getZoom() }; }, xy);
  check(seen.points === 1, `the click on the map set the first point (${JSON.stringify(seen)})`);
  for (let i = 0; i < 50 && asked.length < 2; i++) await page.waitForTimeout(100);
  const point = asked.find((b) => b.reason === 'point'), near = asked.find((b) => b.reason === 'near');
  check(point?.cells.join() === '10-543-361' && !!near && near.cells.includes('10-544-361') && !near.cells.includes('10-543-361'),
    `a point 0.8 km from an area's edge: its own area (point) and the neighbour within 5 km (near) (${JSON.stringify(asked)})`);
  // the region packages under them, quietly (reason refresh, as the app's MapCells.ensurePackages + CellMath.packagesFor):
  // 10-543-361 and 10-544-361 lie in z7 tiles 67-45 and 68-45
  for (let i = 0; i < 50 && !asked.some((b) => b.reason === 'refresh'); i++) await page.waitForTimeout(100);
  await page.waitForTimeout(500); // stays off: no third refresh request
  const pk = asked.filter((b) => b.reason === 'refresh').flatMap((b) => b.cells);
  check(pk.length === 2 && pk.includes('7-67-45') && pk.includes('7-68-45') && asked.filter((b) => b.reason !== 'refresh').every((b) => b.cells.every((c) => c.startsWith('10-'))),
    `the region packages under the areas asked for (refresh, each once): ${JSON.stringify(asked)}`);
  check(!(await page.evaluate(() => document.getElementById('waitwin')?.textContent ?? '')).includes('7-'), 'a package is never named in the wait window');
  // a first visit counts at most what it asks for: one per id, the browser's day = all ids asked (areas + packages)
  const distinct = new Set(asked.flatMap((b) => b.cells)).size;
  const counted = quotaDb.sqlite.prepare("SELECT n FROM map_quota WHERE k LIKE 'b:%' AND length(period) = 10").all().map((x) => x.n);
  check(counted.length === 1 && counted[0] === distinct && distinct <= 5 + 4, `the quota counts what was asked, no more (${counted} counted, ${distinct} asked)`);
  await ctx.close(); server.close();
  fs.rmSync(nbStore, { recursive: true, force: true });
}

// ===== Online, but the map server's call breaks (connection reset): „Map server not reachable“, never „No internet
// connection“ – the browser has its network (the app's Failure.UNREACHABLE vs OFFLINE) =====
{
  const urStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-ur-'));
  const { server, url } = await serve({ dist, segments, dataDir: urStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: { fetch: async () => Response.json({ cells: [] }) } }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  await ctx.route('**/maps/v1/cells/**', (r) => r.abort('connectionreset'));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=11.16,46.67,12');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__areas, null, { timeout: 120_000 });
  const online = await page.evaluate(() => navigator.onLine);
  await page.evaluate(() => window.__areas.wantPoint(46.67, 11.16, 'planned'));
  const said = await page.waitForFunction(() => { const t = (document.getElementById('waitwin')?.innerText ?? '') + ' ' + document.getElementById('mapnotes').innerText;
    return /not reachable|internet|No connection|when online/i.test(t) ? t : null; }, null, { timeout: 20_000 }).then((h) => h.jsonValue(),
    () => page.evaluate(() => 'nothing said: ' + (document.getElementById('waitwin')?.innerText ?? '') + ' | ' + document.getElementById('mapnotes').innerText + ' | ' + JSON.stringify([...window.__areas.states])));
  check(online && /Map server not reachable/.test(said) && !/No internet connection|No connection|when online/.test(said),
    `online, the map server's call breaks: „Map server not reachable“, not „No internet connection“ ("${said.replace(/\s+/g, ' ').trim().slice(0, 160)}")`);
  await ctx.close(); server.close();
  fs.rmSync(urStore, { recursive: true, force: true });
}

// ===== Two maps (Chriss 2026-12-27, the app's PlaceLoad.stopWaited): map A sent behind the sign with „OK“, then a map B asked
// elsewhere and its wait cancelled – A loads on and its sign stays; B is no longer asked for =====
{
  const twoStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-two-'));
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    const ids = u.pathname === '/v1/cells/request' ? (await req.json()).cells : u.searchParams.get('ids').split(',');
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', progress: 0.3, eta_s: 300 })), poll_s: 30 }); } };
  const { server, url } = await serve({ dist, segments, dataDir: twoStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=7.5,51.0,9');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__areas, null, { timeout: 120_000 });
  await page.evaluate(() => window.__areas.wantLine(Array.from({ length: 10 }, (_, i) => [46.6, 10.2 + i * 0.03])));
  await page.waitForFunction(() => window.__areas.job?.ids.length > 0 && window.__areas.job.ids.every((id) => window.__areas.states.get(id)?.s === 'building'), null, { timeout: 20_000 }).catch(() => {}); // expected: checked below
  await page.evaluate(() => window.__areas.handOver());
  const a = await page.evaluate(() => [...window.__areas.job.ids]);
  await page.evaluate(() => window.__areas.wantLine(Array.from({ length: 5 }, (_, i) => [52.5, 13.3 + i * 0.03])));
  const b = await page.waitForFunction((ids) => { const all = window.__areas.job?.ids ?? []; const x = all.filter((id) => !ids.includes(id)); return x.length ? x : null; }, a, { timeout: 20_000 })
    .then((h) => h.jsonValue(), () => []);
  await page.evaluate(() => window.__areas.stop()); // „Abbrechen“ in B's wait window (main.ts: the overlay's cancel)
  await page.waitForTimeout(800); // stays off: nothing should drop A in the next moment either
  const r = await page.evaluate(([ia, ib]) => ({ a: ia.map((id) => window.__areas.states.get(id)?.s ?? 'gone'), b: ib.map((id) => window.__areas.states.get(id)?.s ?? 'gone'),
    sign: document.getElementById('bgsign')?.textContent ?? null }), [a, b]);
  check(a.length > 0 && b.length > 0 && r.a.every((s) => s === 'building') && r.b.every((s) => s === 'gone') && !!r.sign,
    `two maps: B's wait cancelled – A loads on with its sign, B not asked any more (${JSON.stringify(r)})`);
  await ctx.close(); server.close();
  fs.rmSync(twoStore, { recursive: true, force: true });
}

// ===== Back at a map still being built (Chriss 2026-12-27): after „OK“ the window comes again when the map comes back to one of
// its areas – once each time; after „OK“ there not again while the map stays =====
{
  const doorman = { fetch: async (req) => { const u = new URL(req.url);
    const ids = u.pathname === '/v1/cells/request' ? (await req.json()).cells : u.searchParams.get('ids').split(',');
    return Response.json({ cells: ids.map((id) => ({ id, state: 'building', step: 'base', progress: 0.3, eta_s: 200 })), poll_s: 2 }); } };
  const backStore = fs.mkdtempSync(path.join(os.tmpdir(), 'onpath-back-'));
  const { server, url } = await serve({ dist, segments, dataDir: backStore, maps: (req) => handleMaps(req, { MAP_KEY: 'k', DOORMAN: doorman }) });
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' });
  await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html?lang=en&at=7.5,51.0,12');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__map, null, { timeout: 120_000 });
  await page.waitForTimeout(1500);
  const code = await page.evaluate(() => window.__engine.encode({ points: [[46.67, 11.16], [46.80, 11.40]], activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, code));
  const win = () => page.evaluate(() => !!document.getElementById('waitwin'));
  const ok = async () => { await page.waitForFunction(() => document.querySelector('#waitwin .wwcancel')?.textContent === window.__t('maps_to_background'), null, { timeout: 60_000 }).catch(() => {});
    await page.click('#waitwin .wwcancel', { timeout: 5_000 }).catch(() => {}); await page.waitForTimeout(1000); };
  const go = async (lon, lat) => { await page.evaluate(([lo, la]) => window.__map.jumpTo({ center: [lo, la], zoom: 12 }), [lon, lat]); await page.waitForTimeout(1500); };
  // the new map's own window, by its title: on a slow runner the page's first window („Map for your area“) was just closing
  // here and was taken for it (run 52241127150, 2026-12-28)
  const newMap = (ms) => page.waitForFunction((title) => document.querySelector('#waitwin .wwtitle')?.textContent === title, word('maps_build_new_title'), { timeout: ms }).then(() => true, () => false);
  await newMap(30_000);
  const first = await win();
  await ok();
  const afterOk = await win();
  await go(7.5, 51.0); // far away
  const away = await win();
  await go(11.16, 46.67); // back at the route's first area, still being built
  const back = await newMap(10_000);
  await ok();
  await go(11.17, 46.675); // a step inside the same area
  const stays = await win();
  check(first && !afterOk && !away && back && !stays,
    `back at a map still being built: its window again, once – not after „OK“ while there (${JSON.stringify({ first, afterOk, away, back, stays })})`);
  // the search open (Chriss 2026-12-28, field, as the app): no wait window over it, the areas load on; closed, the window is there
  const polled = () => page.evaluate(() => performance.getEntriesByType('resource').filter((e) => e.name.includes('/maps/v1/cells/')).length);
  await go(7.5, 51.0);
  await page.focus('#q');
  await page.waitForFunction(() => !document.getElementById('results').hidden, null, { timeout: 10_000 }).catch(() => {});
  const polledThen = await polled();
  await go(11.16, 46.67);
  const over = await newMap(6_000);
  const list = await page.evaluate(() => !document.getElementById('results').hidden), on = await polled() - polledThen;
  await page.evaluate(() => { document.getElementById('results').hidden = true; });
  const later = await newMap(10_000);
  check(list && !over && on > 0 && later, `the search open: no wait window over it, the map loads on, the window after it (${JSON.stringify({ list, over, on, later })})`);
  await ctx.close(); server.close();
  fs.rmSync(backStore, { recursive: true, force: true });
}

await browser.close();
fs.rmSync(store, { recursive: true, force: true });
const real = errors.filter((e) => !/status of 404/.test(e) && !/status of 503/.test(e) && !/status of 429/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
if (real.length) { console.log('errors:', real.slice(0, 5)); fails.push('page errors'); }
console.log(fails.length ? 'FAILED' : 'all ok');
process.exit(fails.length ? 1 : 0);
