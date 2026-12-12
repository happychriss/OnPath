// Clicks two points on the planner page in headless Chromium and checks that a route + profile appear.
// Usage: node test/ui-smoke.mjs [segmentsDir] [mapStoreDir (cells/f2/…, like the R2 bucket)] [screenshot.png]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitForDrawing } from './drawing.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const dataDir = process.argv[3] ? path.resolve(process.argv[3]) : null;
const shot = process.argv[4] ?? path.join(here, '../../engine/build/planner.png');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// Meran town centre → Schenna, one click each (map centred on 11.16 / 46.67 at z12)
// A click on a drawn POI opens its menu (the app's hold), so each click goes to the nearest spot with no POI symbol or
// name within reach – once the map has settled (the POIs loaded and their symbols placed for this view; a POI dot at
// Schenna, then one in Meran took the click once the page waited for the placement, 2026-11-16)
const clickAt = async (lon, lat) => {
  const p = await page.evaluate(async ([lo, la]) => {
    const m = window.__map;
    const layers = m.getStyle().layers.filter((l) => l.id.startsWith('poi-')).map((l) => l.id);
    // the cells' POIs arrive a moment after the engine is ready: wait until the number of POI symbols drawn
    // holds between two looks (none at all: a few looks – no map store, no POIs)
    let last = -1;
    for (let i = 0; i < 40 && layers.length; i++) {
      await new Promise((r) => { const t = setTimeout(r, 2000); m.once('idle', () => { clearTimeout(t); r(); }); m.triggerRepaint(); });
      await new Promise((r) => setTimeout(r, 500));
      const n = m.isMoving() ? -1 : m.queryRenderedFeatures({ layers }).length;
      if (n === last && (n > 0 || i >= 6)) break;
      last = n;
    }
    // (the page point clicked is the projected one as it always was – the map starts under the top bar, so the spot
    // looked at is that point on the canvas)
    const q = m.project([lo, la]), cr = m.getCanvas().getBoundingClientRect();
    for (let d = 0; d <= 60; d += 4) for (const [dx, dy] of [[0, 0], [d, 0], [-d, 0], [0, d], [0, -d], [d, d], [-d, -d], [d, -d], [-d, d]]) {
      const x = q.x + dx, y = q.y + dy, cx = x - cr.x, cy = y - cr.y;
      if (!m.queryRenderedFeatures([[cx - 14, cy - 14], [cx + 14, cy + 14]], { layers }).length) return [x, y];
    }
    return [q.x, q.y];
  }, [lon, lat]);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]);
};
await clickAt(11.1600, 46.6700);
// the first click on an empty plan asks like the app's first hold: Start here · Go here
await page.waitForSelector('.pointmenu');
await page.click('.pointmenu button:first-of-type');
await page.waitForTimeout(300);
await clickAt(11.1900, 46.6900);
await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
await page.waitForTimeout(1500);
const summary = await page.textContent('#summary');
const status = await page.textContent('#status');
await page.screenshot({ path: shot });
// ---- terrain view (owner 2026-11-05, terrainview.ts): A – the profile's cursor and the big profile linked to the map ----
const terrainFails = [];
const tcheck = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) terrainFails.push(what); };
const cursorNow = () => page.evaluate(() => window.__profileCursor);
// wide screens (plan sheet A, owner 2026-11-07): the profile lies along the map's bottom edge (a ✕ hides it, sheet-smoke);
// the route stays plan blue (the steepness is read in the profile)
tcheck(await page.locator('#bigProfile').isVisible() && await page.locator('#bigProfile .bpclose').isVisible() && !(await page.locator('#profile .profplot').isVisible()),
  'the profile lies along the bottom of the map (✕ to hide it), not in the panel');
const small = await page.locator('#bigProfile .profplot > svg').boundingBox();
await page.mouse.move(small.x + small.width * 0.5, small.y + small.height * 0.5);
await page.waitForTimeout(200);
const c1 = await cursorNow();
const label1 = await page.locator('#bigProfile .proflabel').textContent();
tcheck(c1 && c1.at && c1.m > 0, `bottom profile: pointer → cursor on the route (${JSON.stringify(c1)})`);
tcheck(/^[\d.,]+\s?k?m · .+ · ↑ \d+\s?m · -?\d+ %$/.test(label1 ?? '') && await page.locator('#bigProfile .proflabel').isVisible(), `bottom profile label "${label1}"`);
// the dot is a DOM marker on the map (no map redraw per move – 3D + big profile were slow, owner 2026-11-06)
const dot = () => page.evaluate(() => { const d = document.querySelector('.profdot'); return !!d && !d.hidden && d.getBoundingClientRect().width > 0; });
tcheck(await dot(), 'the dot on the map follows the profile');
await page.mouse.move(5, 400);
await page.waitForTimeout(200);
tcheck(await cursorNow() == null && !(await dot()), 'pointer off the profile: cursor and dot gone');
const axis = await page.locator('#bigProfile .axis span').allTextContents();
tcheck(axis.length === 2 && /km$/.test(axis[1]), `profile axis "0 … total km" (${JSON.stringify(axis)})`);
const steep = await page.evaluate(() => window.__map.getLayoutProperty('profile-steep', 'visibility') ?? 'none');
tcheck(steep !== 'visible', `the route stays plan blue beside the bottom profile (${steep})`);
// the app's profile look (variant A, owner 2026-11-12): the area in the route blue fading out (gradients only, no
// coloured strips), steepness colours only on the thin line – one green in steps since 2026-11-26 – and in the legend
const colours = await page.evaluate(async () => ({
  legend: [...document.querySelectorAll('#bigProfile .bplegend i')].map((i) => getComputedStyle(i).backgroundColor),
  line: [...new Set((await window.__map.getSource('profile-steep').getData()).features.map((f) => f.properties.colour))],
  fills: [...new Set([...document.querySelectorAll('#bigProfile .profplot > svg path:not(.pfline)')].map((p) => p.getAttribute('fill')))],
  strokes: [...new Set([...document.querySelectorAll('#bigProfile .profplot > svg path.pfline')].map((p) => p.getAttribute('stroke')))],
  stops: [...new Set([...document.querySelectorAll('#bigProfile .profplot > svg stop')].map((p) => p.getAttribute('stop-color')))] }));
const APP = ['#8DBF9E', '#5A9C74', '#2F7A52', '#17492F']; // one green in steps (app 2026-11-26)
tcheck(JSON.stringify(colours.legend) === JSON.stringify(['rgb(141, 191, 158)', 'rgb(90, 156, 116)', 'rgb(47, 122, 82)', 'rgb(23, 73, 47)'])
  && colours.line.every((c) => APP.includes(c)) && colours.fills.length > 0 && colours.fills.every((c) => /^url\(#/.test(c))
  && colours.strokes.length > 0 && colours.strokes.every((c) => APP.includes(c)) && JSON.stringify(colours.stops) === '["#8DBF9E"]',
  `profile = the app's look: the flat green fill, steepness only on the line (${JSON.stringify(colours)})`);
// a marked range (owner 2026-11-06): press and drag in the big profile → length · time · climb, the stretch on the map;
// a click clears it
const bigSvg = await page.locator('#bigProfile .profplot > svg').boundingBox();
await page.mouse.move(bigSvg.x + bigSvg.width * 0.2, bigSvg.y + bigSvg.height * 0.5);
await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.down();
await page.mouse.move(bigSvg.x + bigSvg.width * 0.45, bigSvg.y + bigSvg.height * 0.5, { steps: 5 });
await page.mouse.move(bigSvg.x + bigSvg.width * 0.7, bigSvg.y + bigSvg.height * 0.5, { steps: 5 });
await page.mouse.up();
await page.waitForFunction(() => !document.querySelector('#bigProfile .bprange')?.hidden, null, { timeout: 10_000 }).catch(() => {});
// the range lands every 40 ms while dragging (markSoon): wait for the drag's last one, not an earlier
await page.waitForFunction(() => { const r = window.__profileRange, t = window.__state.plan?.distanceM ?? 0; return !!r && Math.max(r[0], r[1]) > t * 0.65; }, null, { timeout: 10_000 }).catch(() => {});
const marked = await page.evaluate(async () => ({ text: document.querySelector('#bigProfile .bprange')?.textContent ?? '',
  shade: !document.querySelector('#bigProfile .profrange')?.hidden, total: window.__state.plan.distanceM, r: window.__profileRange,
  line: (await window.__map.getSource('profile-range').getData())?.geometry?.coordinates?.length ?? 0 }));
const m = /^([\d.,]+) (k?m) · (.+) · ↑ (\d+) m ↓ (\d+) m$/.exec(marked.text);
tcheck(!!m && parseFloat(m[1].replace(',', '.')) > 0 && /\d/.test(m[3]) && marked.shade && marked.line >= 2 && marked.r
  && Math.abs(Math.abs(marked.r[1] - marked.r[0]) - marked.total * 0.5) < marked.total * 0.05,
  `marked range: "${marked.text}", shaded, on the map (${JSON.stringify({ ...marked, text: undefined })})`);
await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(bigSvg.x + bigSvg.width * 0.5, bigSvg.y + bigSvg.height * 0.5);
await page.waitForTimeout(200);
const cleared = await page.evaluate(async () => ({ label: document.querySelector('#bigProfile .bprange')?.hidden,
  shade: document.querySelector('#bigProfile .profrange')?.hidden, line: (await window.__map.getSource('profile-range').getData())?.features?.length ?? -1 }));
tcheck(cleared.label && cleared.shade && cleared.line === 0, `a click clears the mark (${JSON.stringify(cleared)})`);
await page.screenshot({ path: process.env.RANGE_SHOT || shot.replace(/\.png$/, '-range.png') }).catch(() => {});
// the pointer on the route (a vertex in the middle) → the big profile shows the cursor there
const onRoute = await page.evaluate(() => {
  const legs = window.__state.plan.legs.flatMap((l) => l.points);
  const v = legs[Math.floor(legs.length / 2)];
  const p = window.__map.project([v[1], v[0]]); const r = window.__map.getContainer().getBoundingClientRect();
  return { x: p.x + r.left, y: p.y + r.top };
});
await page.mouse.move(onRoute.x, onRoute.y);
await page.waitForTimeout(300);
const c2 = await cursorNow();
tcheck(c2 && c2.m > 0 && await page.locator('#bigProfile .proflabel').isVisible(), `pointer on the route → cursor in the big profile (${JSON.stringify(c2)})`);
await page.mouse.move(5, 400);
// ---- C – 3D: terrain on demand, tilted, view only; off = flat again ----
tcheck(!(await page.locator('#terrain3d').isDisabled()), '3D button enabled (the cells\' terrain source is there)');
await page.click('#terrain3d');
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 30_000 });
const on3d = await page.evaluate(() => ({ terrain: window.__map.getTerrain()?.source ?? null, pitch: window.__map.getPitch(),
  pressed: document.getElementById('terrain3d').getAttribute('aria-pressed'), note: !document.getElementById('threeDNote').hidden }));
tcheck(on3d.terrain === 'terrain' && on3d.pitch > 55 && on3d.pressed === 'true' && on3d.note, `3D on: ${JSON.stringify(on3d)}`);
tcheck(/rechte Maustaste|right mouse button/.test(await page.locator('#threeDNote .turnhint').innerText()), '3D note says how to turn and tilt (mouse)');
const nBefore = await page.evaluate(() => window.__state.points.length);
const mapBox = await page.locator('#map').boundingBox();
await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(mapBox.x + mapBox.width * 0.75, mapBox.y + mapBox.height * 0.5);
await page.waitForTimeout(500);
tcheck(await page.evaluate(() => window.__state.points.length) === nBefore && await page.locator('.pointmenu').count() === 0, '3D is view only: a click adds no point');
// the flyover (owner 2026-11-06, D): ▶ Abfliegen → the camera moves along the route with a calm direction and the
// profile cursor; Pause holds the camera; Stopp frames the route in 3D again
tcheck(await page.locator('#flyStart').isVisible() && !(await page.locator('#flyStart').isDisabled()), 'flyover: ▶ Fly along shown in 3D');
await page.click('#flyStart');
const flyFrom = await page.evaluate(() => ({ d: window.__fly.status.d, c: window.__map.getCenter().toArray() }));
// slow software GL in CI: wait for the flight to get somewhere, not a fixed time
await page.waitForFunction((d0) => window.__fly.status.d > d0 + 300 && window.__fly.trace.length >= 4, flyFrom.d, { timeout: 60_000 }).catch(() => {});
const f1 = await page.evaluate(() => ({ ...window.__fly.status, c: window.__map.getCenter().toArray(), p: window.__map.getPitch(),
  cur: window.__profileCursor?.m ?? null, trace: window.__fly.trace.slice() }));
if (process.env.FLY_SHOT) await page.screenshot({ path: process.env.FLY_SHOT }).catch(() => {});
// calm (owner 2026-11-07: "ruhiger"): the direction never turns faster than 20° a second (MAX_TURN; 25 leaves room for rounding)
const maxTurn = Math.max(0, ...f1.trace.slice(1).map((s, i) => Math.abs(((s.b - f1.trace[i].b + 540) % 360) - 180) / Math.max(0.05, (s.t - f1.trace[i].t) / 1000)));
tcheck(f1.state === 'flying' && f1.d > flyFrom.d + 300 && (f1.c[0] !== flyFrom.c[0] || f1.c[1] !== flyFrom.c[1]) && f1.p > 50 && maxTurn < 25
  && f1.cur != null && Math.abs(f1.cur - f1.d) < 1, `flyover: the camera moves along, calm turns, cursor along (${JSON.stringify({ d0: flyFrom.d, d1: f1.d, maxTurn, p: f1.p, cur: f1.cur, frames: f1.trace.length })})`);
// the controls appear where the fly button was – right beside the toolbar's 3D (owner 2026-11-07)
const near = await page.evaluate(() => { const a = document.getElementById('terrain3d').getBoundingClientRect(), b = document.getElementById('flyPause').getBoundingClientRect();
  return { dx: Math.round(b.left - a.right), dy: Math.round(Math.abs((b.top + b.bottom) / 2 - (a.top + a.bottom) / 2)), inBar: !!document.getElementById('flyBar').closest('#toolbar') }; });
tcheck(near.inBar && near.dx >= 0 && near.dx < 24 && near.dy < 6, `flyover: Pause / Stop / 1× sit right beside 3D in the toolbar ${JSON.stringify(near)}`);
await page.click('#flyPause');
await page.waitForTimeout(250);
const p0 = await page.evaluate(() => ({ ...window.__fly.status, c: window.__map.getCenter().toArray() }));
await page.waitForTimeout(700);
const p1 = await page.evaluate(() => ({ ...window.__fly.status, c: window.__map.getCenter().toArray() }));
tcheck(p0.state === 'paused' && p1.d === p0.d && p1.c[0] === p0.c[0] && p1.c[1] === p0.c[1] && await page.locator('#flyResume').isVisible(),
  `flyover: Pause holds the camera (${JSON.stringify({ p0: p0.d, p1: p1.d })})`);
await page.click('#flyStop');
await page.waitForTimeout(300);
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 30_000 });
const stopped = await page.evaluate(() => ({ state: window.__fly.status.state, pitch: window.__map.getPitch(), cur: window.__profileCursor }));
tcheck(stopped.state === 'idle' && stopped.pitch > 55 && stopped.cur == null && await page.locator('#flyStart').isVisible(),
  `flyover: Stop frames the route in 3D again (${JSON.stringify(stopped)})`);
// north up in 3D turns the view only – it stays tilted (owner 2026-11-06: "ich wollte in der 3D-Ansicht bleiben")
await page.evaluate(() => window.__map.jumpTo({ bearing: 70 }));
await page.click('#compass');
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 30_000 });
const north3d = await page.evaluate(() => ({ bearing: window.__map.getBearing(), pitch: window.__map.getPitch(), terrain: window.__map.getTerrain()?.source ?? null }));
tcheck(Math.abs(north3d.bearing) < 1 && north3d.pitch > 55 && north3d.terrain === 'terrain', `3D: north up keeps the tilt ${JSON.stringify(north3d)}`);
await page.click('#flyStart'); // flying when 3D is switched off below → it stops
await page.waitForTimeout(400);
await page.click('#terrain3d');
await page.waitForTimeout(300);
const off3d = await page.evaluate(() => ({ terrain: window.__map.getTerrain(), pitch: window.__map.getPitch(), max: window.__map.getMaxPitch(),
  note: !document.getElementById('threeDNote').hidden }));
tcheck(!off3d.terrain && off3d.pitch === 0 && off3d.max === 0 && !off3d.note, `3D off: flat again ${JSON.stringify(off3d)}`);
// the map has drawn the flat view before the next step (CI 2026-12-05 0e39e6013, ui-smoke:213: #fitRoute never „stable“ in 30 s):
// leaving 3D under software GL leaves the GPU busy for seconds – no animation frame comes (measured on HP: 0–3 frames per 500 ms
// for 6 s, no long task on the page; in 3D itself 0 frames in 2 s). Playwright's click needs frames to see a button stable. MapLibre's
// 'idle' = every tile loaded and drawn, no transition: the map is ready then (polled, not by animation frames).
const idleAfter3d = await page.evaluate(() => new Promise((res) => { const m = window.__map; const t0 = performance.now();
  m.once('idle', () => res(Math.round(performance.now() - t0))); m.triggerRepaint(); setTimeout(() => res(-1), 90_000); }));
console.log(`3D off: the map idle again after ${idleAfter3d} ms`);
tcheck(idleAfter3d >= 0, `3D off: the map drew the flat view (idle) – it never did in 90 s`);
tcheck(await page.evaluate(() => window.__fly.status.state) === 'idle' && await page.locator('#flyBar').isHidden(), 'flyover: leaving 3D stops it and hides its buttons');
if (terrainFails.length) errors.push('terrain view: ' + terrainFails.join('; '));
// the side panel (owner 2026-11-28, proposal v2): search on top of the panel; the tab „‹“ slides it out, the map shows
// the whole route in the freed room, the tab „›“ at the left edge brings it back; remembered over a reload; a phone has none
const panelFails = [];
// the page may be between a reload and its first render: wait for the sheet before reading it (CI 2026-11-28 read null)
const pstate = async () => { await page.waitForFunction(() => !!document.getElementById('sheet'), null, { timeout: 30_000 }).catch(() => {}); return pstateNow(); };
/**
 * The panel's state once [ok] holds (polled every 250 ms up to 60 s), else the last one for the check line: a layout
 * change follows the page's next frames, and software GL under load draws one in seconds (CI train 2026-12-10: the phone
 * width was read 800 ms after the resize, still the desktop layout).
 */
const pstateUntil = async (ok) => {
  let s = await pstate();
  for (const until = Date.now() + 60_000; !ok(s) && Date.now() < until;) { await page.waitForTimeout(250); s = await pstateNow(); }
  return s;
};
const pstateNow = () => page.evaluate(() => {
  const s = document.getElementById('sheet'), tab = document.getElementById('sheetTab');
  if (!s) return { sheet: false, searchIn: '', tab: false, tabLeft: -1, expanded: null, inView: false, n: 0, out: 0, z: 0, sheetRight: -1, missing: true };
  const m = window.__map, b = m?.getBounds();
  const pts = m?.getSource('planned-route')?.serialize().data.features.flatMap((f) => f.geometry.coordinates) ?? [];
  return { sheet: getComputedStyle(s).display !== 'none', searchIn: document.getElementById('searchbox')?.parentElement?.id ?? '',
    tab: !!tab && !tab.hidden && getComputedStyle(tab).display !== 'none', tabLeft: Math.round(tab?.getBoundingClientRect().left ?? -1),
    expanded: tab?.getAttribute('aria-expanded'), inView: pts.length > 0 && pts.every(([lo, la]) => b.contains([lo, la])), n: pts.length, out: pts.filter(([lo, la]) => !b.contains([lo, la])).length, z: m ? Math.round(m.getZoom() * 10) / 10 : -1, bp: !document.getElementById("bigProfile").hidden,
    sheetRight: Math.round(s.getBoundingClientRect().right) };
});
const pp0 = await pstate();
// after 3D off, software GL under load gives one frame in about 7 s for a while: the tab is clicked once the page draws again
const drawing = () => waitForDrawing(page);
if (!(await drawing())) panelFails.push('the page drew no two frames within half a second for 120 s');
if (!(pp0.sheet && pp0.searchIn === 'searchPill' && pp0.tab && pp0.expanded === 'true' && Math.abs(pp0.tabLeft - pp0.sheetRight) <= 14)) panelFails.push(`open: ${JSON.stringify(pp0)}`);
await page.click('#sheetTab'); await page.waitForTimeout(1500); // the camera's own move after the panel closes
const pp1 = await pstateUntil((s) => !s.sheet && s.searchIn === 'searchPill' && s.tabLeft <= 2);
// the map took the whole-route view of the room it has now: the same camera „Show whole route“ gives (fitRoute)
if (!(await drawing())) panelFails.push('before Show whole route: the page drew no two frames within half a second for 120 s');
await page.click('#fitRoute'); await page.waitForTimeout(1500);
const ppf = await pstate();
if (!(!pp1.sheet && pp1.searchIn === 'searchPill' && pp1.tab && pp1.tabLeft <= 2 && pp1.expanded === 'false' && pp1.n > 0 && Math.abs(pp1.z - ppf.z) < 0.1 && pp1.z < pp0.z)) panelFails.push(`collapsed: ${JSON.stringify(pp1)} (whole route: z ${ppf.z})`);
await page.reload({ waitUntil: "domcontentloaded", timeout: 60_000 }).catch(() => {}); await page.waitForFunction(() => !!window.__map && !!document.getElementById("sheetTab"), null, { timeout: 60_000 }).catch(() => {}); await page.waitForTimeout(2000);
const pp2 = await pstate();
if (!(!pp2.sheet && pp2.tab && pp2.tabLeft <= 2)) panelFails.push(`after reload still collapsed: ${JSON.stringify(pp2)}`);
if (!(await drawing())) panelFails.push('after reload: the page drew no two frames within half a second for 120 s');
await page.click('#sheetTab');
const pp3 = await pstateUntil((s) => s.sheet && s.searchIn === 'searchPill');
if (!(pp3.sheet && pp3.searchIn === 'searchPill')) panelFails.push(`reopened: ${JSON.stringify(pp3)}`);
await page.setViewportSize({ width: 390, height: 844 });
const pp4 = await pstateUntil((s) => !s.tab && s.searchIn === 'topbar');
if (!(!pp4.tab && pp4.searchIn === 'topbar')) panelFails.push(`phone: no side tab, search in the bar: ${JSON.stringify(pp4)}`);
await page.setViewportSize({ width: 1280, height: 800 }); await page.waitForTimeout(500);
console.log('side panel:', panelFails.length ? 'FAIL' : 'ok', JSON.stringify({ pp0, pp1 }));
if (panelFails.length) errors.push('side panel: ' + panelFails.join('; '));
// colours (owner 2026-10-29, colour rule 2026-11-06): see below; text keeps WCAG AA (4.5:1; icons 3:1) on its background in light and dark
const greens = () => page.evaluate(() => {
  const rgb = (c) => (c.match(/[\d.]+/g) ?? []).map(Number);
  const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4; }; return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b); };
  const bgOf = (el) => { for (let e = el; e; e = e.parentElement) { const c = rgb(getComputedStyle(e).backgroundColor); if (c.length >= 3 && (c[3] ?? 1) > 0.9) return c; } return [255, 255, 255]; };
  const out = [];
  for (const [sel, min] of [['.product', 4.5], ['.textbtn', 4.5], ['button.primary', 4.5], ['.badge', 4.5], ['.chip .ic', 3], ['#menuPlans .ic', 3]]) {
    const el = [...document.querySelectorAll(sel)].find((e) => e.getClientRects().length);
    if (!el) continue;
    const fg = rgb(getComputedStyle(el).color), bg = bgOf(el);
    const [a, b] = [lum(fg), lum(bg)];
    out.push({ sel, min, color: getComputedStyle(el).color, fill: getComputedStyle(el).backgroundColor, ratio: (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05) });
  }
  return out;
});
const contrastFails = [];
const light = await greens();
// the app's colour rule 1 (owner 2026-11-27 „ein Grün für alles“, was walnut since 2026-11-06): the brand's word, plain
// buttons and icons all in the one green (the theme's primary)
const appGreen = 'rgb(36, 95, 70)';
for (const [sel, want] of [['.product', appGreen], ['#menuPlans .ic', appGreen], ['.chip .ic', appGreen]]) {
  const g = light.find((x) => x.sel === sel);
  if (g && g.color !== want) contrastFails.push(`${sel} is ${g.color}, not ${want}`);
}
const prim = light.find((x) => x.sel === 'button.primary');
if (prim && prim.fill !== appGreen) contrastFails.push(`button.primary fill ${prim.fill}, not the one green`);
for (const x of light) if (x.ratio < x.min) contrastFails.push(`${x.sel} ${x.color} contrast ${x.ratio.toFixed(2)} < ${x.min}`);
// always light like the app (owner 2026-10-30): a dark system setting changes nothing
await page.emulateMedia({ colorScheme: 'dark' });
const dark = await greens();
const bg = await page.evaluate(() => getComputedStyle(document.body).backgroundColor);
if (bg !== 'rgb(250, 250, 246)') contrastFails.push(`dark system setting: page background ${bg}, not the light paper`); // palette D (app 0.17.9)
for (const x of dark) { const l = light.find((y) => y.sel === x.sel); if (l && l.color !== x.color) contrastFails.push(`dark system setting changed ${x.sel}: ${x.color}`); }
console.log('greens:', light.map((x) => `${x.sel} ${x.ratio.toFixed(1)}`).join(' · '));
if (contrastFails.length) errors.push('one green / contrast: ' + contrastFails.join('; '));
await browser.close(); server.close();
console.log('summary:', summary.replace(/\s+/g, ' ').trim());
console.log('status:', status);
if (errors.length) console.log('errors:', errors);
// Fail on page errors and console errors, except missing map files (404, no map data in CI) and the app's own
// Problems log at INFO / WARN (the known reflection warning, docs/design/web-planner.md §7 finding 2).
const real = errors.filter((e) => !/status of 404/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
if (real.length) console.log('FAILED on:', real);
process.exit(real.length ? 1 : 0);
