// The app's long-route question and GPX import in the browser (docs/design/web-planner.md):
// 1. a leg ~600 km long just starts (owner 2026-11-29 12:32 – no „Long route: about …“ question in the planner); a leg
//    beyond the fixed upper limit (1500 km straight) is refused with only OK – no routing data fetched while it is open;
//    the far question (web, variant C 2026-11-27 – was "Far from your route"): an empty plan + a far search result as start is never asked; a single point left in
//    Algund + Hilden "As start" → the question names the point, "Start a new route here" (undo brings it back) /
//    "Add to the route" (= Plan anyway); "1 point · Algund" in the small step; "Your route is outside the map · Show";
//    Delete (Clear route) in the Points head + undo;
// 2. Neu ▾ → Import GPX with a Komoot hike: Activity set to Hike T2 from the file, the track dark grey, the plan made at
//    once (TrackToPlan) with the track under it and how much it follows; Save keeps only the plan; Cancel → the panel;
// 3. a .gpx dropped on the map (route + waypoints, <type>MTB</type>), the track removed;
// 4. Export GPX ⇄ Import GPX keeps the sport and the line;
// 5. a point the route does not reach: the app's PlanGaps red line + Show;
// 6. the routing data of a track loads slowly: the import's bar moves with it from the start; a download that fails: the
//    app's „still loading – try again“ and no plan; tried again with all data: the plan along the track.
// Needs only the rd5 (no map data, CI). Usage: node test/import-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitUntil } from './waittrue.mjs';
import { answerReplace, replacing, gotoLink } from './replaceask.mjs';
import { segmentsDir, start, watchErrors } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const fixture = (n) => path.join(here, 'fixtures', n);
const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (pinned, named), "Waalweg"
// the routing data's requests: held back or refused while a step asks for it (6.), else served as ever
const data = { mode: 'serve', held: [], refused: 0, served: 0 };
const intercept = (req, res) => {
  if (!req.url.startsWith('/segments/')) return false;
  if (data.mode === 'serve') { if (data.refused) data.served++; return false; }
  if (data.mode === 'refuse') { data.refused++; res.writeHead(503).end(); } else data.held.push(res);
  return true;
};
const { server, url, browser, check, fails, errors } = await start({ segments, intercept });
// The online search answers with the one town asked for – no network in the test
const TOWNS = { Hilden: [6.9353, 51.1693], 'Buenos Aires': [-58.3816, -34.6037], 'München': [11.5755, 48.1374] };
/** A page of its own browser storage (its tours, its drafts). */
const newPage = async () => {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, acceptDownloads: true });
  await ctx.addInitScript(() => { if (!sessionStorage.getItem('seeded')) { localStorage.setItem('onpath.activity', 'BIKE_TOURING'); sessionStorage.setItem('seeded', '1'); } });
  await ctx.route('**/search/v1/**', (r) => {
    const asked = new URL(r.request().url()).searchParams.get('q') ?? '';
    const name = Object.keys(TOWNS).find((n) => asked.startsWith(n)) ?? 'Hilden';
    return r.fulfill({ contentType: 'application/json', body: JSON.stringify({ type: 'FeatureCollection', features: [
      { type: 'Feature', geometry: { type: 'Point', coordinates: TOWNS[name] }, properties: { name, osm_key: 'place', osm_value: 'town', type: 'city' } }] }) });
  });
  const p = await ctx.newPage();
  watchErrors(p, errors);
  return p;
};
let page = await newPage();
let rd5Requests = 0;
page.on('request', (r) => { if (/\/segments\//.test(r.url()) && !/E10_N45/.test(r.url())) rd5Requests++; }); // the start view's own prefetch (E10_N45) does not count
const pins = () => page.evaluate(() => document.querySelectorAll('.pin').length);
const planned = () => page.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1' && !document.getElementById('status').textContent.includes('Planning'), null, { timeout: 120_000 });
// project() gives canvas pixels, the mouse clicks page pixels – the canvas starts below the header (the plan bar
// changed its height; robust-smoke had the same 56 px miss)
const clickAt = async (lon, lat) => {
  const p = await page.evaluate(([lo, la]) => { const r = window.__map.getCanvas().getBoundingClientRect();
    const q = window.__map.project([lo, la]); return [q.x + r.left, q.y + r.top]; }, [lon, lat]);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]);
};

await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });

// 1a. a link with two points ~600 km apart (owner 2026-11-29 12:32, „dann soll er anfangen zu planen“): no question – it
// starts at once (the wait window's estimate and Abbrechen; no routing data up north here: its plain error)
const far = await page.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [52.0500, 11.1600]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await gotoLink(page, url + 'index.html#p=' + far);
await page.waitForFunction(() => document.querySelector('dialog.longroute') || document.querySelector('#waitwin') || document.body.dataset.planning === '1'
  || /failed|could not/.test(document.getElementById('status').textContent) || !!document.querySelector('#summary .big'), null, { timeout: 60_000 });
await page.waitForTimeout(1000); // stays off: no long-route question
check(!(await page.$('dialog.longroute')), 'a 598 km link: no long-route question – it starts');
check(await pins() === 2, 'both points there');
// 1b. the far-away limit stays: a leg beyond the fixed 1500 km straight is refused with only OK
const tooFar = await page.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [60.6000, 11.1600]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await gotoLink(page, url + 'index.html#p=' + tooFar);
await page.waitForSelector('dialog.longroute', { timeout: 30_000 });
rd5Requests = 0; // only requests started while the refusal is open count (not the start view's prefetch)
const q = await page.textContent('dialog.longroute');
check(/Route too long to calculate/.test(q) && /Pick a closer destination\. Then keep planning from there\./.test(q) && /OK/.test(q) && !(await page.$('#lrPlan'))
  && !/Add a stop|stop on the way|Wait|Keep waiting|Plan anyway/.test(q), `1549 km straight: refused, only OK: "${q.replace(/\s+/g, ' ').trim()}"`);
await page.waitForTimeout(1500); // stays off: no routing data fetched while the refusal is open
check(rd5Requests === 0, `no routing data fetched while the refusal is open (${rd5Requests} requests)`);
await page.click('#lrCancel');
await page.waitForFunction(() => !document.querySelector('dialog.longroute'), null, { timeout: 10_000 }).catch(() => {});
// the long plan again, to clear it while it may still run
await gotoLink(page, url + 'index.html#p=' + far);
await page.waitForFunction(() => document.querySelector('#waitwin') || document.body.dataset.planning === '1'
  || /failed|could not/.test(document.getElementById('status').textContent) || !!document.querySelector('#summary .big'), null, { timeout: 60_000 }).catch(() => {});
// 1b'. Clear route while that long plan may still run in the engine's one worker: the page answers at once (as the app
// cancels its plan) and the plan's late end brings no route back
const clearAt = Date.now();
await replacing(page, () => page.click('#newPlan'));
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 0 && document.body.dataset.planning !== '1', null, { timeout: 5_000 }).catch(() => {});
const clearMs = Date.now() - clearAt;
check(await pins() === 0 && clearMs < 5_000, `Clear route during a long plan: the points go at once (${clearMs} ms)`);
await page.evaluate(() => window.__engine.call('historyState')); // the worker is free again: the long plan has ended
await page.waitForTimeout(300); // stays off: the late result does not come back
check(await pins() === 0 && !(await page.$('#summary .big')), 'the long plan\'s late result is dropped: no route comes back');

// 1c. a clicked point that makes a short plan very long: Cancel takes it back (PlanStatus.onCancel → UNDO)
await gotoLink(page, url + 'index.html#p=' + CODE);
await planned();
check(await pins() === 2, 'short plan from a link: 2 points, routed, no question');
// the user takes the map first (a short drag), as a person does: it cancels the route's pending whole-route fit
// (WholeRoute, 500 ms after its plan) that could otherwise move the map between the projection and the click
{ const r = await page.locator('#map').boundingBox(), x = r.x + r.width * 0.6, y = r.y + r.height * 0.4;
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.move(x, y); await page.mouse.down(); await page.mouse.move(x + 40, y + 20, { steps: 5 }); await page.mouse.up(); }
await page.evaluate(() => window.__map.jumpTo({ center: [11.16, 51.2], zoom: 5.5, bearing: 0, pitch: 0, padding: { top: 0, bottom: 0, left: 0, right: 0 } }));
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
await clickAt(11.16, 52.05);
// far past the goal, nearly straight on: the hold menu may ask (the app's hold rule, F-PLAN-15) – „New destination“
await page.waitForSelector('dialog.longroute, .holdaddpopup button', { timeout: 30_000 });
if (await page.locator('.holdaddpopup').count()) await page.click('.holdaddpopup button:first-of-type');
// one new point far from a short plan: the far question (owner 2026-11-27 variant C) instead of the long-leg question –
// „… is about N km away“ · [Cancel] [Start from here] [Calculate route] (Chriss); „Start from here“ + ↶ brings the short route back
await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 });
{ const t = (await page.textContent('dialog.longroute')).replace(/\s+/g, ' ').trim();
  const ids = await page.$$eval('dialog.longroute button', (b) => b.map((x) => x.id));
  check(/is about \d+ km away/.test(t) && !/Add a stop|Wait/.test(t) && ids[0] === 'lrCancel' && ids[1] === 'lrFresh',
    `a far clicked point: one question, no second one ("${t}", ${ids.join(' · ')})`); }
await page.click('#lrFresh');
await page.waitForFunction(() => !document.querySelector('dialog.longroute') && document.querySelectorAll('.pin').length === 1, null, { timeout: 30_000 }).catch(() => {});
check(await pins() === 1 && !(await page.$('dialog.longroute')), 'Start from here: a new plan with only the clicked point, no question');
await page.click('#undo');
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 2, null, { timeout: 30_000 }).catch(() => {});
await waitUntil(async () => await pins() === 2 && !!(await page.$('#summary .big')) && !(await page.$('dialog.longroute'))); await planned().catch(() => {});
check(await pins() === 2 && !!(await page.$('#summary .big')) && !(await page.$('dialog.longroute')), '↶ after Start from here: the short route is back, no question');

// 1d. "Far from your route" (owner 2026-10-30: "war in Meran, suche nach Hilden, gebe als Start" – a point left in
// Algund made Hilden's "As start" a 35 h plan). A fake online answer for "Hilden"; the map jumps there first.
const toHilden = async () => {
  await page.evaluate(() => window.__map.jumpTo({ center: [6.93, 51.17], zoom: 12 }));
  await page.waitForTimeout(800);
};
// a pick opens the pin's hold menu by itself (app 6714ad6f): [row] = the row's text (or several, clicked one after the other)
let hildenRows = [];
const hildenAs = (row) => placeAs('Hilden', row);
const placeAs = async (town, row) => {
  await page.fill('#q', town);
  await page.waitForSelector(`#results .hit:has-text("${town}")`, { timeout: 30_000 });
  await page.click(`#results .hit:has-text("${town}")`);
  const menu = '.holdpopup.pinmenu .pointmenu, #placecard.pinmenucard .pointmenu';
  await page.waitForSelector(menu, { timeout: 30_000 });
  // the rows as shown, the tinted (likelier) one marked „*“
  hildenRows = await page.$$eval(`:is(${menu}) button`, (b) => b.map((x) => (x.classList.contains('strong') ? '*' : '') + (x.querySelector('.txt > span')?.textContent?.trim() ?? '')));
  for (const r of [row].flat()) { await page.waitForSelector(menu, { timeout: 10_000 }); await page.locator(`:is(${menu}) button`).filter({ hasText: r }).first().click(); }
};
const summaryText = () => page.textContent('#summary .subline');
// the planner brings the last open route back when opened without #p= (review 2026-11-01, web H3): forget it for an empty plan
const emptyPlan = async () => { await page.evaluate(() => window.__sync.setDraft(null)); await page.goto(url + 'index.html'); };
// (a) an empty plan + a far search result as start: never the question
await emptyPlan();
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
await toHilden();
await hildenAs('Set as start'); // empty plan: the menu's "Start here" (the app's hold menu)
// the facts follow the pick's handling (software GL under load: seconds a frame): waited for (up to 30 s), not a fixed 1.5 s
await page.waitForFunction(() => document.querySelector('#summary .subline')?.textContent.includes('1 point · Hilden'), null, { timeout: 30_000 }).catch(() => {});
check(!(await page.$('dialog.longroute')) && await pins() === 1 && (await summaryText()).includes('1 point · Hilden'),
  `empty plan + Hilden as start: no question, "1 point · Hilden" (${await summaryText()})`);
// (b) the owner's case: a single point "Algund" left from earlier, Hilden added (one point: "Set as destination")
const algund = await page.evaluate(() => window.__engine.encode({ points: [[46.6773, 11.1302]], activity: 'BIKE_TOURING', sac: 2, pinned: [0], names: { 0: 'Algund' }, title: null }));
await gotoLink(page, url + 'index.html#p=' + algund);
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 1, null, { timeout: 60_000 });
// wide: no steps any more (plan sheet A) – the facts name the one point
// (the old step click here waited by accident; wait for the facts and the camera instead)
await page.waitForFunction(() => /1 point · Algund/.test(document.querySelector('#summary .subline')?.textContent ?? ''), null, { timeout: 30_000 }).catch(() => {});
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 15_000 }).catch(() => {});
await waitUntil(async () => (await summaryText()).includes('1 point · Algund') && await page.isVisible('#summary .onepoint'));
check((await summaryText()).includes('1 point · Algund') && await page.isVisible('#summary .onepoint'), 'one point: "1 point · Algund" in the facts');
check(!(await page.isVisible('#offmap')), 'the point in view: no off-map line');
await toHilden();
await page.waitForSelector('#offmap:not([hidden])', { timeout: 5000 }).catch(() => {});
check((await page.textContent('#offmap')).includes('Your route is outside the map') && await page.isVisible('#showPlan'), 'map far away: "Your route is outside the map · Show"');
await page.click('#showPlan');
await page.waitForFunction(() => window.__map.getBounds().contains([11.1302, 46.6773]) && !window.__map.isMoving(), null, { timeout: 15_000 }).catch(() => {});
check(await page.evaluate(() => window.__map.getBounds().contains([11.1302, 46.6773])) && !(await page.isVisible('#offmap')), 'Show: the plan in view, the line gone');
// Cancel and Escape take the new point back, the plan and the map as before (Chriss)
for (const how of ['Escape', 'Cancel']) {
  await toHilden();
  await hildenAs('Set as destination');
  await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 });
  if (how === 'Escape') await page.keyboard.press('Escape'); else await page.click('#lrCancel', { timeout: 5_000 }).catch(() => {});
  const back = async () => !(await page.$('dialog.longroute')) && await pins() === 1 && (await summaryText()).includes('1 point · Algund')
    && await page.evaluate(() => window.__map.getBounds().contains([11.1302, 46.6773]));
  await waitUntil(back);
  check(await back(), `${how} in the far question: the new point is gone, the map back at the plan (${await pins()} points)`);
}
await toHilden();
await hildenAs('Set as destination');
await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 });
const farText = (await page.textContent('dialog.longroute')).replace(/\s+/g, ' ').trim();
const order = await page.$$eval('dialog.longroute button', (b) => b.map((x) => x.id));
// one question (owner 2026-11-27 variant C): „Hilden is about 700 km away“ · „Calculating takes about …“ (or too far for
// the browser's memory: only „Set as start“) – [Cancel] [Set as start] [Calculate route], never a second question after it
check(/is about \d+ km away/.test(farText) && (/Calculating takes about /.test(farText) || /Pick a closer destination\. Then keep planning from there\./.test(farText)) &&
  (order.join() === 'lrCancel,lrFresh,lrPlan' || order.join() === 'lrCancel,lrFresh') && !/very long|Wait|Add a stop/.test(farText), `a single far point: "${farText}" (${order.join(' · ')})`);
await page.locator('dialog.longroute').screenshot({ path: path.join(here, '../../engine/build/far-from-route.png') }).catch(() => {});
await page.click('#lrFresh');
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 1, null, { timeout: 10_000 }).catch(() => {});
check(!(await page.$('dialog.longroute[open]')) && await pins() === 1 && (await summaryText()).includes('1 point · Hilden'), 'Start a new route here: only Hilden');
await page.click('#undo');
await page.waitForFunction(() => document.getElementById('summary').textContent.includes('Algund'), null, { timeout: 10_000 }).catch(() => {});
check(await pins() === 1 && (await summaryText()).includes('1 point · Algund') && !(await page.$('dialog.longroute[open]')), 'undo: the point in Algund is back, no question');
// (c) a route in Meran (2 points, Hike) + Hilden as a stop: the question names it; "Add to the route" = the old Plan anyway
await gotoLink(page, url + 'index.html#p=' + CODE);
await planned();
await toHilden();
// far past the goal: appending is clearly shorter – only „Neues Ziel“, untinted (nothing to choose between; owner
// 2026-11-17 „wenn ich da nicht einfügen muss, dann braucht das auch im Menü nicht angezeigt zu werden“)
await hildenAs('Set as destination');
check(hildenRows[0] === 'Set as destination' && !hildenRows.includes('Set as stop') && !hildenRows.includes('More'),
  `far past the goal: only "Set as destination", not tinted, no "Set as stop", no More (${hildenRows.join(' · ')})`);
await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 });
const farRoute = (await page.textContent('dialog.longroute')).replace(/\s+/g, ' ').trim();
check(/is about \d+ km away/.test(farRoute), `a far route: "${farRoute}"`);
if (await page.$('dialog.longroute #lrPlan')) {
  await page.click('#lrPlan');
  await page.waitForFunction(() => !document.querySelector('dialog.longroute') && (/failed|Planning|Calculating/.test(document.getElementById('status').textContent) || !!document.querySelector('#summary .big')), null, { timeout: 120_000 }).catch(() => {});
  check(!(await page.$('dialog.longroute')) && await pins() === 3, 'Calculate route: three points, planned without asking again');
} else {
  // too far for the browser's memory: only „Set as start“
  await page.click('#lrFresh');
  await page.waitForFunction(() => !document.querySelector('dialog.longroute') && document.querySelectorAll('.pin').length === 1, null, { timeout: 30_000 }).catch(() => {});
  check(!(await page.$('dialog.longroute')) && await pins() === 1, 'too far: Set as start – only the new point');
}
// (c2) Chriss: a saved tour, „Buenos Aires“ searched – too far to route, so its menu says „Als Start“ (never „Als Ziel“)
{
  const word = (k) => page.evaluate((key) => window.__t(key), k);
  const [asStart, asGoal] = [await word('plan_start_here'), await word('plan_make_destination')];
  const onlyPoint = async (name) => await pins() === 1 && (await summaryText()).includes(name) && !(await page.$('dialog.longroute'));
  const onePoint = (at, name) => page.evaluate(([q, n]) => window.__engine.encode({ points: [q], activity: 'BIKE_TOURING', sac: 2, pinned: [0], names: { 0: n }, title: null }), [at, name]);
  const shots = path.join(here, '../../engine/build');
  // tapped, a new plan begins there: Save makes a tour of its own, the saved one stays as it was; ↶ is the saved tour
  // with its name again
  // (a page of its own: the tours saved here stay out of the lists checked below)
  const main = page; page = await newPage();
  await page.goto(url + 'index.html#p=' + CODE);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  await waitUntil(async () => await pins() === 2); await planned().catch(() => {});
  const tours = () => page.evaluate(async () => (await window.__sync.list()).filter((p) => p.kind === 'plan' && !p.deleted).map((p) => ({ id: p.id, title: p.title, plan: p.plan })));
  const link = () => page.evaluate(() => ({ id: window.__state.savedId, title: window.__state.savedTitle, points: window.__state.points.length }));
  const saveAs = async (name) => {
    await page.click('#menuSavePlan');
    await page.waitForSelector('dialog.savename[open] #saveOk', { timeout: 30_000 });
    await page.fill('#saveTitle', name); await page.click('#saveOk');
    await waitUntil(async () => (await link()).title === name);
  };
  await saveAs('Waalweg');
  const first = await link(), kept = await tours();
  await placeAs('Buenos Aires', []);
  await page.waitForTimeout(700); await page.screenshot({ path: path.join(shots, 'far-place-menu.png') }).catch(() => {}); // stays off: a picture
  check(hildenRows.includes(asStart) && !hildenRows.includes(asGoal), `a saved tour → Buenos Aires: the menu starts there, no destination (${hildenRows.join(' · ')})`);
  await page.locator(':is(.holdpopup.pinmenu .pointmenu, #placecard.pinmenucard .pointmenu) button').first().click();
  await waitUntil(() => onlyPoint('Buenos Aires'));
  check(await onlyPoint('Buenos Aires') && (await link()).id == null, `a new plan at Buenos Aires, apart from the saved tour (${JSON.stringify(await link())})`);
  await page.click('#undo');
  await waitUntil(async () => (await link()).id === first.id);
  check(JSON.stringify(await link()) === JSON.stringify(first), `↶: the saved tour with its name (${JSON.stringify(await link())})`);
  await page.click('#redo');
  await waitUntil(() => onlyPoint('Buenos Aires'));
  await page.evaluate(() => window.__map.jumpTo({ center: [-58.4, -34.62], zoom: 12 }));
  await clickAt(-58.4, -34.63);
  await waitUntil(async () => await pins() === 2 || !!(await page.$('.holdaddpopup button')));
  await waitUntil(async () => await page.getAttribute('#menuSavePlan', 'data-state') === 'dark');
  await saveAs('Tango');
  const now = await tours();
  check(now.length === kept.length + 1 && kept.every((k) => now.some((n) => JSON.stringify(n) === JSON.stringify(k))),
    `Save: a tour of its own, the saved one unchanged (${now.map((n) => n.title).join(' · ')})`);
  await page.context().close(); page = main;
  // near enough to route (Hilden → München, 475 km): the destination, as before
  await gotoLink(page, url + 'index.html#p=' + await onePoint([51.1693, 6.9353], 'Hilden'));
  await waitUntil(() => onlyPoint('Hilden'));
  await placeAs('München', []);
  check(hildenRows.includes(asGoal) && !hildenRows.includes(asStart), `Hilden → München: the destination (${hildenRows.join(' · ')})`);
  await page.keyboard.press('Escape');
  // a click on the map too far to route: Cancel – and Escape – take the point away again, the plan is as it was
  for (const how of ['Escape', 'Cancel']) {
    await page.evaluate(() => window.__map.jumpTo({ center: [-58.4, -34.6], zoom: 8 }));
    await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
    await clickAt(-58.4, -34.6);
    await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 });
    if (how === 'Escape') {
      const buttons = await page.$$eval('dialog.longroute button', (b) => b.map((x) => x.textContent.trim()));
      check(buttons.join() === [await word('common_cancel'), await word('plan_far_start')].join(), `too far: Cancel, then the start there (${buttons.join(' · ')})`);
      await page.screenshot({ path: path.join(shots, 'far-place-window.png') }).catch(() => {});
      await page.keyboard.press('Escape');
    } else await page.click('#lrCancel', { timeout: 5_000 }).catch(() => {});
    await waitUntil(() => onlyPoint('Hilden'));
    check(await onlyPoint('Hilden'), `${how}: the far point is gone, the plan as before (${await pins()} points, ${await summaryText()})`);
    if (await page.$('#lrFresh')) { await page.click('#lrFresh'); await waitUntil(async () => !(await page.$('dialog.longroute'))); await page.click('#undo'); await waitUntil(() => onlyPoint('Hilden')); }
  }
}
// (d) + New in the plan bar (owner 2026-11-06: the one way – the plan row has no ✕ any more): the unsaved plan asks
// „Save plan?“ (Chriss 2026-12-10, the planner only) – Discard: the plan goes into the recycle bin; undo brings it back.
// On a freshly loaded page (a new engine worker): (c)'s Meran → Hilden plan may still be running in the engine's one
// worker – it cannot be stopped mid-way, and with routing data up north (a laptop with NRW) it runs for minutes – and
// a mere hash change keeps that worker, so + New's engine call waited behind it past the 10 s below (local, 2026-11-07:
// red in 8 of 10 runs, the same without 3f6f23c0; GitHub has no data up north, the plan fails at once there)
await gotoLink(page, url + 'index.html?fresh=d#p=' + CODE); // another address (a query): a real load, not a hash change
await planned();
check(await page.locator('#planActions #clear').count() === 0 && await page.isEnabled('#newPlan'), 'plan row without ✕ New plan; the plan bar\'s + New is active');
/** This browser's drafts under Recent and plans in the recycle bin (recent.ts). */
const kept = () => page.evaluate(() => { const l = JSON.parse(localStorage.getItem('onpath.recent') ?? '[]');
  return { drafts: l.filter((r) => r.deletedAt == null).length, bin: l.filter((r) => r.deletedAt != null).length,
    entries: l.map((r) => `${r.title}${r.deletedAt != null ? ' (bin)' : ''}`) }; });
// the link's opening puts the plan from before ((c)'s Meran → Hilden, unsaved) under Recent (keepHandedOver – never
// lost); emptied only after that keep is written, or it lands after the emptying and stays as a draft (CI 2026-12-11)
await page.waitForFunction(() => document.body.dataset.handed === 'done' && document.body.dataset.keeping === '0', null, { timeout: 30_000 }).catch(() => {});
await page.evaluate(() => localStorage.removeItem('onpath.recent')); // the same link plan was kept in 1. already (same points = one entry)
await page.click('#newPlan');
const asked = await page.waitForSelector('dialog.replaceask[open]', { timeout: 15_000 }).then(() => page.textContent('dialog.replaceask h2'), () => null);
check(asked === 'Save plan?', `+ New on the unsaved plan: „Save plan?“ (${asked})`);
if (asked) await answerReplace(page, 'raDiscard');
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 0, null, { timeout: 10_000 }).catch(() => {});
const k1 = await kept();
check(await pins() === 0 && !(await page.$('dialog[open]')) && k1.drafts === 0 && k1.bin === 1, `Discard: the route is gone, in the recycle bin (${JSON.stringify(k1)})`);
await page.click('#undo');
await planned().catch(() => {});
check(await pins() === 2 && !!(await page.$('#summary .big')), 'undo: the route is back');
// Meine Touren like the app (owner 2026-11-07): the plan on the map first under RECENT, tagged "In progress", its line
// on the preview tile, no ⋮ and no ⤢ (a tap goes back to it); the same plan under Recent is not shown twice
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] li[data-live]');
const liveRow = await page.evaluate(() => { const li = document.querySelector('dialog.plans li[data-live]');
  return { name: li.querySelector('.name').textContent, tag: li.querySelector('.tag')?.textContent, line: !!li.querySelector('.tile svg path'),
    more: !!li.querySelector('.more'), enlarge: !!li.querySelector('.enlarge'), drafts: document.querySelectorAll('dialog.plans li.draft').length }; });
check(liveRow.tag === 'In progress' && liveRow.line && !liveRow.more && !liveRow.enlarge && liveRow.drafts === 0,
  `My tours: the plan on the map first, "In progress", its line on the tile, no ⋮ / ⤢, not twice (${JSON.stringify(liveRow)})`);
await page.click('dialog.plans li[data-live] .open');
check(!(await page.$('dialog.plans[open]')) && await pins() === 2, 'a tap on the plan on the map closes My tours, the plan stays');
await replacing(page, () => page.click('#newPlan'));
const k2 = await kept();
check(k2.drafts === 0 && k2.bin === 1, `the same points discarded again: no second entry in the recycle bin (${JSON.stringify(k2)})`);
// back out of the bin (Restore): the plan is the one draft under Recent
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] #plansBin:not([hidden])');
await page.click('#plansBin'); await page.waitForSelector('#planList .binrow .r-restore');
await page.click('#planList .binrow .r-restore');
await page.click('#binBack');
await page.click('#closePlans');
// Meine Touren: RECENT on top – the draft's line pale on its tile (no ⤢), Plan · Save · Delete on the card, ⋮ Rename ·
// Export GPX (the app's RouteRowActions); the tile opens the plan at once like the row – the planner has no large
// overview (owner 2026-11-13)
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] li.draft');
const rec = await page.evaluate(() => ({ head: document.querySelector('dialog.plans[open] li.sectionhead')?.textContent,
  pale: !!document.querySelector('dialog.plans[open] li.draft .tile svg path[opacity]'), enlarge: !!document.querySelector('dialog.plans[open] li.draft .enlarge'),
  tab: document.querySelector('dialog.plans[open] li.draft .tile')?.getAttribute('tabindex'),
  btns: [...document.querySelectorAll('dialog.plans[open] li.draft .rowacts button')].map((b) => b.textContent.trim()),
  menu: [...document.querySelectorAll('dialog.plans[open] li.draft .rowmenu button')].map((b) => b.textContent.trim()) }));
check(rec.head === 'DRAFT' && rec.pale && !rec.enlarge && rec.tab === '-1' && JSON.stringify(rec.btns) === '["Plan","Save","Delete"]' && JSON.stringify(rec.menu) === '["Rename","Export GPX"]',
  `My tours: RECENT, the draft's pale line (no ⤢, tile no tab stop), Plan · Save · Delete, ⋮ Rename · Export GPX (${JSON.stringify(rec)})`);
await page.click('dialog.plans li.draft .tile');
await planned().catch(() => {});
check(!(await page.$('dialog.plans[open]')) && !(await page.$('dialog.overview')) && await pins() === 2,
  "a draft's tile opens the plan at once – no overview in between: the plan is on the map");
// a new route draws itself in 0.5 s (the app's RouteReveal): Reverse → the line grows from start to goal, then whole
{
  // the page records each step it draws (routereveal.ts __revealSteps) – sampling the map's source by frames missed
  // the partial line on a loaded runner (CI flake 2026-11)
  await page.evaluate(() => { window.__reveal = true; window.__revealSteps = null; window.__revealDone = false; });
  await page.click('#reverse');
  // the reveal says when its whole line is drawn (__revealDone) – no fixed 0.8 s for its last frame
  await page.waitForFunction(() => window.__revealDone === true && !document.body.dataset.planning, null, { timeout: 30_000 }).catch(() => {});
  const c = await page.evaluate(() => window.__revealSteps ?? []);
  await page.evaluate(() => { window.__reveal = false; });
  const last = c[c.length - 1], partial = c.some((x) => x > 1 && x < last);
  check(last > 2 && partial, `Reverse: the new route draws itself (${c.length} frames, a partial line seen, ${last} points at the end)`);
  await planned().catch(() => {});
}
await replacing(page, () => page.click('#newPlan')); // the reversed draft: Discard – its entry under Recent keeps the plan as it was
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 0, null, { timeout: 10_000 }).catch(() => {});
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] li.draft');
const savedBefore = await page.evaluate(async () => (await window.__sync.list()).filter((p) => p.kind === 'plan').length);
await page.click('dialog.plans li.draft .r-save');
await page.waitForSelector('dialog.plans[open] .justsavedline', { timeout: 10_000 });
const savedAfter = await page.evaluate(async () => (await window.__sync.list()).filter((p) => p.kind === 'plan').length);
check(savedAfter === savedBefore + 1 && (await kept()).drafts === 0 && (await page.textContent('dialog.plans .justsavedline')) === '✓ Just saved',
  `Recent → Save: a saved plan (${savedBefore} → ${savedAfter}), out of Recent, "✓ Just saved"`);
// the saved row: the clean list – its line with ⤢, ›, every action in ⋮ with Plan first (the app's RouteRowActions)
const sv = await page.evaluate(() => { const li = document.querySelector('dialog.plans li.tourrow.saved');
  return { line: !!li.querySelector('.tile svg path, .tile img.thumb'), chev: !!li.querySelector('.chev'), acts: li.querySelectorAll('.rowacts button').length,
    menu: [...li.querySelectorAll('.rowmenu button')].map((b) => b.textContent.trim()) }; });
check(sv.line && !sv.chev && sv.acts === 0 && JSON.stringify(sv.menu) === '["Plan","Rename","Save as copy","Export GPX","Share plan","Delete"]',
  `a saved row: line, no › (the app's L1), no buttons on the row, ⋮ Plan · Rename · Save as copy · Export GPX · Share plan · Delete (${JSON.stringify(sv)})`);
await page.click('#closePlans');

// 2. Neu ▾ → GPX importieren (Komoot hike) while the activity is Bike: one way into a plan (Chriss 2026-12-06) – the
// track dark grey, the map areas along it asked for, the plan made at once, the track stays under it; nothing kept as a tour
await page.evaluate(() => { localStorage.setItem('onpath.activity', 'BIKE_TOURING'); });
await emptyPlan();
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
const toursBefore = await page.evaluate(async () => (await window.__sync.list()).length);
// wide: its own button „Import GPX“ after New (Chriss 2026-12-09), usable on an empty plan; phone width: Plan ▾ → Import GPX
let importBtn = '#importGpx';
if (await page.isVisible('#menuBtn')) { await page.click('#menuBtn'); importBtn = '#menuImportGpx'; }
check(await page.isVisible(importBtn) && await page.isEnabled(importBtn) && (await page.textContent(importBtn)).includes(importBtn === '#importGpx' ? 'GPX' : 'Import GPX') && (importBtn !== '#importGpx' || await page.getAttribute(importBtn, 'aria-label') === 'Import GPX'),
  'Import GPX: its own button „GPX“ with ↑ (wide, Chriss 2026-12-10; aria-label Import GPX) / in Plan ▾ (phone), also on an empty plan');
// every state of the busy box: its bar (the wait windows', as the app's) and its words
await page.evaluate(() => { window.__busy = [];
  new MutationObserver(() => { const d = document.querySelector('dialog.trackbusy[open]'); if (!d) return;
    const bar = d.querySelector('.wwbar i'); window.__busy.push({ w: bar ? parseFloat(bar.style.width || '0') : null, words: d.innerText });
  }).observe(document.body, { childList: true, subtree: true, attributes: true, characterData: true }); });
const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click(importBtn)]);
await replacing(page, () => chooser.setFiles(fixture('komoot-hike.gpx')));
// the busy box comes by itself (no "Plan a route from it" to press)
const autoBox = await page.waitForSelector('dialog.trackbusy[open]', { timeout: 30_000 }).then(() => true).catch(() => false);
check(autoBox, 'the plan is made at once: the busy box without a press');
const grey = await page.evaluate(() => window.__gpx.under && (window.__map.getSource('gpx-track')?.serialize().data.features ?? []).some((f) => f.properties.c === 'under'));
check(grey, 'the track is drawn dark grey while the plan is made');
await page.waitForFunction(() => !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 });
{
  const busy = await page.evaluate(() => window.__busy), w = busy.map((x) => x.w);
  check(w.length > 2 && w.every((x) => x != null) && w.every((x, i) => i === 0 || x >= w[i - 1]) && w[w.length - 1] > 50,
    `the busy box shows how far it is as a bar, never back (${[...new Set(w)].join(' ')})`);
  // the clock is the one number (Chriss 2026-11-18 „die Uhr zeigt, dass er lebt“); no percentage
  check(busy.every((x) => !x.words.includes('%') && (x.words.match(/\d[\d:]*/g) ?? []).every((n) => /^\d+:\d\d$/.test(n)))
    && busy.some((x) => /\d:\d\d/.test(x.words)), `… no percentage, only the clock under it (${JSON.stringify(busy.at(-1)?.words)})`);
}
await planned();
await page.waitForFunction(() => !!window.__under, null, { timeout: 30_000 }).catch(() => {});
check(!(await page.$('#trackPanel')) && !!(await page.$('#trackUnder')), 'no track panel: the bar above the plan');
const tu = await page.textContent('#trackUnder');
console.log('track bar:', tu.replace(/\s+/g, ' ').trim());
check(tu.includes('Meran 2000 & Ifinger Hütte') && tu.includes('Activity set to Hike T2 from the file'), 'the bar: the track\'s name and the activity from the file');
check((await page.textContent('#activityChip')).includes('T2') && (await page.getAttribute('#activityChip', 'aria-label')).includes('Hike'), 'the activity chip shows Hike · T2');
const n = await pins();
const sum = await page.textContent('#summary');
check(n >= 2 && n <= 8 && /2[.,][345] km/.test(sum), `the plan from the track: ${n} points, ${sum.match(/[\d.,]+ km/)?.[0]} along the track`);
const under = await page.evaluate(() => window.__under);
const follow = await page.textContent('#underFollow');
check(/^The planned route follows the track for \d+%\.$/.test(follow.trim()) && under.pct >= 80, `the line: "${follow.trim()}"`);
// the line is set apart only while the plan leaves the track (Chriss 2026-12-07: „farblich hervorheben, der ist ja wichtig“)
const plainAt100 = await page.evaluate(() => { const f = document.getElementById('underFollow'); return { pct: window.__under.pct, unknown: window.__under.unknown, dev: f.classList.contains('dev') }; });
check(plainAt100.dev === (plainAt100.pct < 100 || plainAt100.unknown > 0), `the line plain when the plan follows all of it, set apart otherwise (${JSON.stringify(plainAt100)})`);
check(await page.evaluate(() => window.__gpx.under && window.__map.getSource('gpx-track').serialize().data.features.length > 0), 'the track stays under the plan');
// "dunkelgrau hinterlegt": the grey track is a band wider than the plan's line with its white edge, so a seam shows beside it
{
  const w = await page.evaluate(() => {
    const at = (layer, c) => { const e = window.__map.getPaintProperty(layer, 'line-width');
      if (typeof e === 'number') return e; const i = e.indexOf(c); return i > 0 ? e[i + 1] : e[e.length - 1]; };
    const below = (a, b) => window.__map.getStyle().layers.findIndex((l) => l.id === a) < window.__map.getStyle().layers.findIndex((l) => l.id === b);
    return { under: at('gpx-track', 'under'), route: window.__map.getPaintProperty('planned-route-casing', 'line-width'), below: below('gpx-track', 'planned-route-casing') };
  });
  check(w.below && w.under >= w.route + 4, `the grey track lies under the plan, wider than its line with the white edge (${JSON.stringify(w)})`);
}
check(await page.evaluate(() => (window.__areasAsked ?? []).some((w) => w === 'track')), 'the map areas along the track are asked for');
check(await page.evaluate(async () => (await window.__sync.list()).length) === toursBefore, 'nothing kept as a tour by the import (no track in My routes)');
// the eye with a track under the plan (Chriss 2026-12-12, V1 – the field on the map is gone): a click opens the small
// menu „Planned route / GPX track“ with ticks; the track's line hides / shows the track only, the plan stays as it is
{
  const txt = (k) => page.evaluate((key) => window.__t?.(key) ?? null, k);
  const plan = () => page.evaluate(() => JSON.stringify([window.__map.getSource('planned-route').serialize().data, window.__map.getLayoutProperty('planned-route', 'visibility') ?? 'visible']));
  const before = await plan();
  check(!(await page.$('#gpxField')), 'no field on the map for the track any more');
  // it opened by itself after the import (Chriss 2026-12-27): closed first, then the eye's own click
  await page.waitForSelector('#eyeMenu', { timeout: 10_000 }).catch(() => {});
  await page.keyboard.press('Escape');
  await page.click('#eye');
  await page.waitForSelector('#eyeMenu', { timeout: 5_000 }).catch(() => {});
  const items = await page.evaluate(() => [...document.querySelectorAll('#eyeMenu [role=menuitemcheckbox]')].map((b) => [b.textContent.trim(), b.getAttribute('aria-checked')]));
  check(JSON.stringify(items) === JSON.stringify([[await txt('web_gpx_field_plan'), 'true'], [await txt('web_gpx_field_title'), 'true']]),
    `a click on the eye: the menu with the planned route and the track, both ticked (${JSON.stringify(items)})`);
  await page.click('#eyeTrack');
  check(await page.evaluate(() => window.__map.getLayoutProperty('gpx-track', 'visibility')) === 'none' && await page.getAttribute('#eyeTrack', 'aria-checked') === 'false', 'track off in the menu: the track goes');
  check(await plan() === before, 'track off: the plan stays as it was');
  await page.click('#eyeTrack');
  check(await page.evaluate(() => window.__map.getLayoutProperty('gpx-track', 'visibility')) === 'visible' && await page.getAttribute('#eyeTrack', 'aria-checked') === 'true', 'track on: the track is back');
  check(await plan() === before, 'track on: the plan is unchanged');
  check(await page.evaluate(() => window.__map.getPaintProperty('gpx-track', 'line-dasharray')) === undefined, 'the track is drawn solid, never dashed');
  // the planned route off in the menu: its line goes for good, „Route hidden“ beside the eye; the held Space still hides
  // it only while held and never shows a route switched off
  const routeVis = () => page.evaluate(() => window.__map.getLayoutProperty('planned-route', 'visibility') ?? 'visible');
  await page.click('#eyeRoute');
  check(await routeVis() === 'none' && await page.getAttribute('#eyeRoute', 'aria-checked') === 'false', 'planned route off in the menu: the plan\'s line goes');
  check((await page.textContent('#routeOffNote').catch(() => '')) === await txt('web_route_hidden'), `… „${await txt('web_route_hidden')}“ stands beside the eye`);
  check(await page.evaluate(() => window.__map.getLayoutProperty('gpx-track', 'visibility') ?? 'visible') === 'visible', '… the track stays');
  await page.mouse.click(700, 500).catch(() => {}); await page.keyboard.press('Escape'); // the menu closes, focus back on the page
  check(!(await page.$('#eyeMenu')), 'a press beside the menu closes it');
  await page.keyboard.down(' '); await page.waitForTimeout(150); await page.keyboard.up(' '); await page.waitForTimeout(150); // stays off: the plan stays hidden
  check(await routeVis() === 'none', 'Space held and let go while the route is off: the plan stays hidden');
  await page.click('#eye'); await page.waitForSelector('#eyeMenu', { timeout: 5_000 }).catch(() => {});
  await page.click('#eyeRoute');
  check(await routeVis() === 'visible' && !(await page.$('#routeOffNote')), 'planned route on again: the plan is back, the note gone');
  await page.keyboard.press('Escape');
  check(await plan() === before, 'the plan unchanged by the menu');
}
// a plan away from the track (here: one straight leg start → goal, not routed): the track there in the GPX colour, the
// share goes down and the line names the place the map does not know; the shown plan again puts it back
{
  const before = under.pct;
  const u2 = await page.evaluate(() => { const l = window.__state.plan.legs.flatMap((x) => x.points);
    window.__gpx.planShown({ legs: [{ straight: true, points: [l[0], l[l.length - 1]] }] });
    return { ...window.__under, line: document.getElementById('underFollow').textContent,
      devs: window.__map.getSource('gpx-track').serialize().data.features.filter((f) => f.properties.c === 'dev').length,
      colour: getComputedStyle(document.getElementById('underFollow')).color, mapColour: ((e) => e[e.indexOf('dev') + 1])(window.__map.getPaintProperty('gpx-track', 'line-color')) }; });
  // the source's data is set synchronously; serialize() returns it
  // red, solid (Chriss 2026-12-09: purple is the map's hiking routes) – the line in the same red
  check(u2.colour === 'rgb(198, 40, 40)' && u2.mapColour.toUpperCase() === '#C62828', `the line set apart in the map's red of the parts away (${u2.colour}, map ${u2.mapColour})`);
  check(u2.pct < before && u2.devs > 0 && u2.unknown === 1 && /In 1 place the map does not know the way\.$/.test(u2.line),
    `a plan away from the track: ${before} % → ${u2.pct} %, ${u2.devs} parts in red, "${u2.line}"`);
  await page.evaluate(() => window.__gpx.planShown(window.__state.plan));
  check((await page.evaluate(() => window.__under.pct)) === before, 'the shown plan again: the share as before');
}
// a track with a stretch across country (its middle third pushed ~250 m sideways, no way there): after the real fit the
// plan takes the ways and that stretch is drawn in the GPX colour, the share below 100 % (then the hike again)
{
  const text = fs.readFileSync(fixture('komoot-hike.gpx'), 'utf8');
  const n = (text.match(/<trkpt /g) ?? []).length, a = Math.floor(n / 3), b = Math.floor((2 * n) / 3);
  let i = 0;
  const bulged = text.replace(/<trkpt lat="([\d.-]+)" lon="([\d.-]+)"/g, (m, la, lo) => { const k = i++; if (k <= a || k >= b) return m;
    const f = Math.sin((Math.PI * (k - a)) / (b - a)); return `<trkpt lat="${(+la + 0.0022 * f).toFixed(6)}" lon="${(+lo - 0.0015 * f).toFixed(6)}"`; });
  await replacing(page, () => page.evaluate(async (t) => { window.__under = null; await window.__gpx.importFile(new File([t], 'querfeldein.gpx', { type: 'application/gpx+xml' })); }, bulged));
  await page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 }).catch(() => {});
  await planned();
  const q = await page.evaluate(() => ({ ...window.__under, devs: window.__map.getSource('gpx-track').serialize().data.features.filter((f) => f.properties.c === 'dev').length,
    shown: window.__map.getLayoutProperty('gpx-track', 'visibility') !== 'none' }));
  check(q.devs > 0 && q.pct < 95 && q.shown, `a stretch across country: drawn in the GPX colour after the real fit (${JSON.stringify(q)})`);
  // the list of deviations (Chriss 2026-12-10 22:03, field B): in the sheet under the difficulty, no heading – the line,
  // then one row per stretch, longest first, „km X · L off the track · up to M away“; a click shows that stretch
  const rows = await page.$$eval('#gpxDevs .devrow', (r) => r.map((x) => x.firstChild.textContent.replace(/\s+/g, ' ').trim()));
  const head = await page.textContent('#gpxDevs').catch(() => '');
  check(await page.isVisible('#gpxDevs') && /follows the track for \d+%\./.test(head) && /\d+\sdeviations?:/.test(head),
    `the sheet lists the deviations under the line (${head.replace(/\s+/g, ' ').trim().slice(0, 90)})`);
  check(rows.length >= 1 && rows.every((r) => /^km [\d.,]+ · [\d.,]+ (k?m) (off the track|detour) · up to [\d.,]+ (k?m) away$/.test(r)),
    `each row: km · length · how far (${JSON.stringify(rows.slice(0, 3))})`);
  const lenOf = (r) => { const m = r.match(/· ([\d.,]+) (k?m) /); return parseFloat(m[1].replace(',', '.')) * (m[2] === 'km' ? 1000 : 1); };
  check(rows.every((r, i) => i === 0 || lenOf(rows[i - 1]) >= lenOf(r)), 'longest first');
  // … and under it the reason from the routing data (Chriss 2026-12-27): there is no way across the country
  const why = await page.waitForSelector('#gpxDevs .why', { timeout: 30_000 }).then(() => page.$$eval('#gpxDevs .why', (w) => w.map((x) => x.textContent)), () => []);
  const noWay = await page.evaluate(() => window.__engine.call('trackReasons', '46.6700,11.1300;46.6700,11.1300|', 'HIKE', 2).then((r) => JSON.parse(r)));
  // the page's word from its source (the CI smoke job has the checkout and the built page, not src/gen/texts.ts)
  const noWayText = /<string name="web_gpx_why_no_way">([^<]*)</.exec(fs.readFileSync(path.join(here, '../../strings/values/strings_web.xml'), 'utf8'))[1];
  check(why.includes(noWayText) && noWay.length === 2 && !noWay[1], `the longest stretch says why (${JSON.stringify(why)}, an empty one nothing: ${JSON.stringify(noWay)})`);
  const cam0 = await page.evaluate(() => JSON.stringify([window.__map.getCenter(), window.__map.getZoom()]));
  await page.click('#gpxDevs .devrow');
  await page.waitForTimeout(1500);
  const shownDev = await page.evaluate(() => { const b = window.__map.getBounds();
    const d = window.__map.getSource('gpx-track').serialize().data.features.filter((f) => f.properties.c === 'dev').flatMap((f) => f.geometry.coordinates);
    return d.some(([lo, la]) => b.contains([lo, la])) ? JSON.stringify([window.__map.getCenter(), window.__map.getZoom()]) : null; });
  check(shownDev !== null && shownDev !== cam0, 'a click on a row brings that stretch onto the map');
  await replacing(page, () => page.evaluate(async (t) => { window.__under = null; await window.__gpx.importFile(new File([t], 'komoot-hike.gpx', { type: 'application/gpx+xml' })); }, text));
  await page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 }).catch(() => {});
  await planned();
}
// Save keeps the plan (one tour, a plan) – the track goes with it in this browser only
await page.click('#menuSavePlan');
const proposed = await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 }).then(async () => { await page.waitForTimeout(1500); const v = await page.inputValue('#saveTitle'); await page.click('dialog.savename #saveOk'); return v; }).catch(() => null);
check(proposed === 'Meran 2000 & Ifinger Hütte', `Save proposes the file's name ("${proposed}")`);
for (let i = 0; i < 60 && (await page.evaluate(async () => (await window.__sync.list()).length)) <= toursBefore; i++) await page.waitForTimeout(250);
const tours = await page.evaluate(async () => (await window.__sync.list()).map((p) => [p.kind, p.title]));
const savedPlan = tours.find(([, title]) => title === 'Meran 2000 & Ifinger Hütte');
check(tours.length === toursBefore + 1 && savedPlan?.[0] === 'plan', `Save: one tour more, the plan, no track (${JSON.stringify(tours)})`);
check(!!(await page.$('#trackUnder')), 'after Save the track still lies under the plan');
// a reload right after Save (class 1, saved = shown): the page knows again it is the saved plan – Save not dark, nothing
// reads as unsaved, nothing new in the list
{
  await page.reload();
  await page.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 }).catch(() => {});
  await planned().catch(() => {});
  // the page knows again which saved route it shows once the folder's draft is read (main.ts restoreDraft → draftsRestored):
  // until then the header's Save stands grey („empty“, never a duplicate) – on a slow runner that took longer than the
  // fixed 1.5 s after the route (CI train 2026-12-14, run 49273030428: Save still „empty“, savedId not yet in). Waited for
  // here; a Save that stays grey is red below
  await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state !== 'empty', null, { timeout: 60_000 }).catch(() => {});
  await page.waitForTimeout(1500); // the settling and the draft after the route
  const r = await page.evaluate(async () => ({ save: document.getElementById('menuSavePlan').dataset.state, title: window.__state.title,
    saved: !!window.__state.savedId, tours: (await window.__sync.list()).length }));
  check(r.save !== 'dark' && r.saved && r.title === 'Meran 2000 & Ifinger Hütte' && r.tours === toursBefore + 1,
    `a reload right after Save: still the saved plan, Save not dark (${JSON.stringify(r)})`);
}
// opened again from My routes: the track comes back grey under it
await replacing(page, () => page.click('#newPlan'));
await page.waitForFunction(() => !document.getElementById('trackUnder') && document.querySelectorAll('.pin').length === 0, null, { timeout: 10_000 }).catch(() => {});
check(!(await page.$('#trackUnder')) && !(await page.evaluate(() => window.__gpx.shown)), 'Neu: the track goes with the plan');
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] li.tourrow.saved');
await page.evaluate((title) => { const li = [...document.querySelectorAll('dialog.plans li.tourrow.saved')].find((l) => l.textContent.includes(title)); li?.querySelector('.tile')?.click(); }, 'Meran 2000 & Ifinger Hütte');
await planned().catch(() => {});
await page.waitForSelector('#trackUnder', { timeout: 15_000 }).catch(() => {});
check(!!(await page.$('#trackUnder')) && await page.evaluate(() => window.__gpx.under), 'the saved plan opened again: its track grey under it (kept in this browser)');
await page.click('#closeTrack');
check(!(await page.$('#trackUnder')) && await page.evaluate(() => window.__map.getSource('gpx-track').serialize().data.features.length) === 0 && await pins() === n,
  '✕ removes the track; the plan stays');
check(!(await page.$('#eyeMenu')), '✕: no menu left at the eye');
// Cancel in the busy box: the track panel with "Plan a route from it" (the way as before)
await page.evaluate(() => window.__sync.setDraft(null));
// The box is open only while the engine works on the track: a run done before the smoke looks (a loaded machine, slow mode
// 2026-12-24) leaves nothing to press. So the engine's run starts as ever, but its answer is held until Cancel was pressed.
await page.evaluate(() => {
  const e = window.__engine, run = e.planFromTrack;
  const held = window.__heldTrack = { asked: false, answered: false, release: null };
  const pressed = new Promise((res) => { held.release = () => { e.planFromTrack = run; res(); }; });
  e.planFromTrack = async (...a) => {
    held.asked = true;
    try { return await run.apply(e, a); } finally { held.answered = true; await pressed; }
  };
});
await replacing(page, () => page.evaluate((text) => { window.__cancelImport = window.__gpx.importFile(new File([text], 'komoot-hike.gpx', { type: 'application/gpx+xml' })); },
  fs.readFileSync(fixture('komoot-hike.gpx'), 'utf8')));
// the page checks that the box's Cancel is visible and nothing covers it (the element at its centre), then presses it
const cancelAt = await page.waitForFunction(() => {
  const b = document.querySelector('dialog.trackbusy[open] #cancelTrackPlan');
  if (!b || !window.__heldTrack.asked) return null;
  const q = b.getBoundingClientRect(), st = getComputedStyle(b);
  const visible = q.width > 0 && q.height > 0 && st.visibility !== 'hidden' && st.display !== 'none' && !b.disabled;
  const top = document.elementFromPoint(q.x + q.width / 2, q.y + q.height / 2);
  const free = top === b || b.contains(top);
  if (visible && free) b.click();
  return { visible, free };
}, null, { timeout: 60_000, polling: 20 }).then((h) => h.jsonValue()).catch(() => null);
const boxSeen = !!cancelAt;
// what the page was at, for a red line
const importState = await page.evaluate(() => ({ asked: window.__heldTrack.asked, answered: window.__heldTrack.answered,
  dialogs: [...document.querySelectorAll('dialog[open]')].map((d) => d.className), track: !!document.getElementById('trackUnder'),
  panel: !!document.getElementById('trackPanel'), planning: document.body.dataset.planning ?? '', status: document.getElementById('status').textContent }));
await page.evaluate(() => window.__heldTrack.release());
check(!!cancelAt?.visible && !!cancelAt?.free, `the busy box shows, its Cancel visible and not covered (${JSON.stringify(cancelAt)}${boxSeen ? '' : ', the page: ' + JSON.stringify(importState)})`);
await page.evaluate(() => window.__cancelImport);
await page.waitForSelector('#trackPanel', { timeout: 30_000 }).catch(() => {});
const cx = await page.evaluate(() => ({ panel: !!document.querySelector('#trackPanel #planFromTrack'), box: !!document.querySelector('dialog.trackbusy[open]'), bar: !!document.getElementById('trackUnder') }));
check(boxSeen && cx.panel && !cx.box, `Cancel: the track panel with "Plan a route from it", the box is gone (${JSON.stringify({ boxSeen, ...cx })})`);
await replacing(page, () => page.click('#planFromTrack'));
await page.waitForFunction(() => !document.getElementById('trackPanel'), null, { timeout: 120_000 });
await planned();
check(!!(await page.$('#trackUnder')) && await pins() === n, 'then "Plan a route from it": the same plan, the track under it');
await page.click('#closeTrack');

// 4. Export GPX ⇄ Import GPX: the sport and the line come back
await page.click('#share');
const [dl] = await Promise.all([page.waitForEvent('download'), page.click('dialog.share #exportGpx')]);
await page.click('#closeShare');
const exported = await dl.path();
const gpx = fs.readFileSync(exported, 'utf8');
check(gpx.includes('<type>hike</type>'), 'Export GPX writes <type>hike</type>');
// the app's plan export (gpx/PlanGpx): the route points as <wpt>, the file "<name> - plan.gpx"
const wpts = (gpx.match(/<wpt /g) ?? []).length;
check(wpts === n && / - plan\.gpx$/.test(dl.suggestedFilename()), `Export GPX = the app's plan GPX: ${wpts} <wpt> for ${n} points, "${dl.suggestedFilename()}"`);
const planHash = await page.evaluate(() => location.hash);
const planDist = sum.match(/[\d.,]+ km/)?.[0];
await replacing(page, () => page.evaluate(async (text) => {
  const f = new File([text], 'exported.gpx', { type: 'application/gpx+xml' });
  await window.__gpx.importFile(f);
}, gpx));
await planned();
check(!(await page.$('#trackPanel')) && !(await page.$('#trackUnder')) && !(await page.evaluate(() => window.__gpx.shown)), 're-import of the export (an OnPath plan GPX): straight to the plan, no track under it');
// an OnPath plan GPX: its <wpt> come back as the plan, exactly (PlanGpx.stopsOf) – no fitting
check(await pins() === n && await page.evaluate(() => location.hash) === planHash && (await page.textContent('#summary')).includes(planDist), `re-import → plan: the same ${n} points, ${planDist} (the plan GPX's <wpt>, no fitting)`);
// pinned points (a POI / place, passed exactly) go out as <wpt><type>pinned</type> and come back pinned (PlanGpx, 23f64bc3)
const pinCode = await page.evaluate(() => window.__engine.encode({ points: [[46.677, 11.161], [46.6879, 11.1111]], activity: 'HIKE', sac: 2,
  pinned: [1], names: { 1: 'Leiteralm' }, title: 'Pin test' }));
await gotoLink(page, url + 'index.html#p=' + pinCode); // a hash change only: the page opens the link without a reload
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// wait for the link's plan itself – the old plan's summary is still there while the new one is planned
await page.waitForFunction(() => window.__state?.meta?.[1]?.pinned === true && document.body.dataset.planning !== '1', null, { timeout: 120_000 })
  .catch(async (e) => { // what the page shows when the link's plan does not arrive (CI only, 2026-11-06)
    console.log('state at timeout:', JSON.stringify(await page.evaluate(() => ({ hash: location.hash, meta: window.__state?.meta, points: window.__state?.points,
      planning: document.body.dataset.planning, status: document.getElementById('status')?.textContent, wait: document.querySelector('.wait-card, #waitCard')?.textContent }))));
    console.log('page errors so far:', JSON.stringify(errors));
    throw e;
  });
await planned();
await page.click('#share');
const [dl2] = await Promise.all([page.waitForEvent('download'), page.click('dialog.share #exportGpx')]);
await page.click('#closeShare');
const gpx2 = fs.readFileSync(await dl2.path(), 'utf8');
check((gpx2.match(/<type>pinned<\/type>/g) ?? []).length === 1, 'Export GPX: the pinned point as <wpt><type>pinned</type>');
await replacing(page, () => page.evaluate(async (text) => { await window.__gpx.importFile(new File([text], 'pins.gpx', { type: 'application/gpx+xml' })); }, gpx2));
await page.waitForFunction(() => window.__state.points.length === 2 && window.__state.meta?.[1]?.pinned === true, null, { timeout: 60_000 }).catch(() => {});
await planned();
const pinsBack = await page.evaluate(() => window.__state.meta.map((m) => !!m.pinned));
check(JSON.stringify(pinsBack) === '[false,true]', `re-import → plan: the pinned point is pinned again (${JSON.stringify(pinsBack)})`);

// 3. a .gpx dropped on the map: route + waypoints, <type>MTB</type>
const dropText = fs.readFileSync(fixture('mtb-route.gpx'), 'utf8');
await replacing(page, () => page.evaluate((text) => {
  const dt = new DataTransfer();
  dt.items.add(new File([text], 'mtb-route.gpx', { type: 'application/gpx+xml' }));
  const box = document.getElementById('map');
  box.dispatchEvent(new DragEvent('dragover', { dataTransfer: dt, bubbles: true, cancelable: true }));
  box.dispatchEvent(new DragEvent('drop', { dataTransfer: dt, bubbles: true, cancelable: true }));
}, dropText));
// its two waypoints sit at the route's ends: an OnPath-style plan GPX (PlanGpx.stopsOf) – straight to its plan, the notes said
await page.waitForFunction(() => window.__state.title === 'Lana – Völlan <MTB>' && !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 }).catch(() => {});
await planned();
await page.waitForFunction(() => document.getElementById('status').textContent.includes('MTB'), null, { timeout: 30_000 }).catch(() => {});
const st3 = await page.textContent('#status');
check(st3.includes('Activity set to MTB from the file') && st3.includes('Some parts of the file were skipped.') && !(await page.$('#trackUnder')) && !(await page.$('#trackPanel')),
  `dropped GPX with stops at its ends: straight to the plan, MTB from the file and the skipped point said ("${st3}")`);
check(await page.evaluate(() => window.__state.title) === 'Lana – Völlan <MTB>', 'its name is the plan\'s');

// a broken file: the readable part, never an error box
await replacing(page, () => page.evaluate(async (text) => { await window.__gpx.importFile(new File([text], 'broken.gpx')); }, fs.readFileSync(fixture('broken.gpx'), 'utf8')));
await page.waitForSelector('#trackPanel, #trackUnder', { timeout: 120_000 });
await page.waitForFunction(() => !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 });
check((await page.textContent('#trackPanel, #trackUnder')).includes('Some parts of the file were skipped.'), 'broken GPX: the readable part with the grey line');
await page.click('#closeTrack');
await page.evaluate(async () => { await window.__gpx.importFile(new File(['<gpx></gpx>'], 'empty.gpx')); });
await page.waitForFunction(() => document.getElementById('status').classList.contains('error'), null, { timeout: 10_000 }).catch(() => {});
check((await page.textContent('#status')).includes('Could not import this file: No track, route or waypoint found in this file.'), 'empty GPX: the app\'s plain error');

// 5. a point the route does not reach (the app's PlanGaps): Ifinger summit as Hike T2 – one red line + Show, grey dashed piece
const summit = await page.evaluate(() => window.__engine.encode({ points: [[46.6870, 11.2350], [46.7006, 11.2585]], activity: 'HIKE', sac: 2, pinned: [], names: { 1: 'Ifinger' }, title: null }));
await gotoLink(page, url + 'index.html#p=' + summit);
await planned();
await page.waitForFunction(() => !document.getElementById('notice').hidden, null, { timeout: 30_000 }).catch(() => {});
const red = await page.textContent('#notice');
console.log('red line:', red);
// since 2026-11-07 (the app's PlanReach, owner "Meran → Mutkopf"): the line says what reaches it – "② only reachable from
// T3" / "② not reachable" – else the missing metres as before
// – since 2026-11-24 with the detour the level costs when the check finds one ("… detour needed, ② only reachable with Hike T3")
const reachLine = /② (only reachable (at|with) (Hike )?T[3-5] or above|not reachable)/.test(red);
check((reachLine || /Last \d+ m to “Ifinger”: no way for Hike/.test(red)) && await page.isVisible('#showGap'), `unreachable summit at T2: the app's red line + Show (${reachLine ? 'what reaches it' : 'missing metres'})`);
check(await page.evaluate(() => window.__map.getSource('plan-gaps').serialize().data.features.length) === 1, 'the missing piece is drawn grey dashed');
// Show: like a steep section – the way that reaches the point drawn amber (PlanReach.way), the map fitted on it
await page.click('#showGap');
// the reaching way comes from the engine (PlanReach.way): with a reach line waited for (up to 30 s), else the 800 ms as before
if (reachLine) await page.waitForFunction(() => window.__map.getSource('plan-reach')?.serialize().data.features.length === 1, null, { timeout: 30_000 }).catch(() => {});
else await page.waitForTimeout(800); // stays off: no reaching way without a reach line
const reachDrawn = await page.evaluate(() => window.__map.getSource('plan-reach')?.serialize().data.features.length ?? -1);
check(reachLine ? reachDrawn === 1 : reachDrawn === 0, `Show draws the reaching way amber only with a reach line (${reachDrawn})`);

// 6. a point the T level sends on a long detour (the app's PlanDetour, owner 2026-11-21 / 2026-11-24 his words): Hike T1, 7.3 km
//    via ② where T2 takes 4.5 km and the neighbours are 1.4 km apart at both – after the route, "② adds a 2.8 km detour" + Show;
//    the route stays as it is, Show draws the route around the point amber. The same points at T2: no line.
{
  const plan = (sac) => page.evaluate((s) => window.__engine.encode({ points: [[46.68895, 11.18446], [46.70009, 11.17894], [46.69748, 11.18970]],
    activity: 'HIKE', sac: s, pinned: [], names: {}, title: null }), sac);
  { const c1 = await plan(1); await gotoLink(page, url + 'index.html#p=' + c1); }
  await planned();
  await page.waitForFunction(() => /detour/.test(document.getElementById('notice').textContent), null, { timeout: 60_000 }).catch(() => {});
  const line = await page.textContent('#notice');
  console.log('detour line:', line);
  // the sheet with the detour line + the warnings on a laptop (1280 × 800): every point row shown, the goal too
  // (2026-11-25: the list was squeezed to two rows, „Ziel“ hidden inside it)
  const rows = await page.evaluate(() => { const list = document.getElementById('points'), box = list.getBoundingClientRect(), sh = document.getElementById('sheet').getBoundingClientRect();
    return [...list.querySelectorAll(':scope > li')].map((li) => { const r = li.getBoundingClientRect(); return r.height > 0 && r.top >= box.top - 1 && r.bottom <= box.bottom + 1 && r.top >= sh.top - 1; }); });
  check(rows.length === 3 && rows.every(Boolean), `with the detour line every point row is shown, none clipped inside the list (${rows.join(' ')})`);
  const km = await page.evaluate(() => window.__state.plan.distanceM);
  check(/② adds a 2[.,][6-9] km detour/.test(line) && await page.isVisible('#showGap'), `T1: "② adds a … km detour" + Show (${line.trim()})`);
  await page.click('#showGap');
  // the way around the point is drawn after the click's handling: waited for (up to 30 s), not read after a fixed 800 ms
  await page.waitForFunction(() => (window.__map.getSource('plan-reach')?.serialize().data.features[0]?.geometry.coordinates.length ?? 0) > 10, null, { timeout: 30_000 }).catch(() => {});
  check(km > 7000 && await page.evaluate(() => window.__state.plan.distanceM) === km, `the route stays as it is (${Math.round(km)} m at T1)`);
  check(await page.evaluate(() => window.__map.getSource('plan-reach')?.serialize().data.features[0]?.geometry.coordinates.length ?? 0) > 10,
    'Show draws the route around the point amber');
  { const c2 = await plan(2); await gotoLink(page, url + 'index.html#p=' + c2); }
  await planned();
  // the check of this plan is over (main.ts checkDetours: body[data-detour] = "<plan>:done")
  const over = await page.waitForFunction(() => window.__state.sac === 2 && document.body.dataset.planning !== '1' && !!window.__state.plan
    && document.body.dataset.detour === `${window.__state.latest}:done`,
    null, { timeout: 60_000 }).then(() => true, () => false);
  check(over && await page.isHidden('#notice'), `T2: no detour line once its check is over (${over})`);

  // an edit while the check runs long (?slowDetour: each step held 30 s) stops it at once – the app's detourCheck.stop():
  // the new route comes within a few seconds, not after the check
  await gotoLink(page, url + 'index.html?slowDetour=30000#p=' + await plan(1));
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await planned();
  await page.waitForFunction(() => document.body.dataset.detour === `${window.__state.latest}:running`, null, { timeout: 30_000 }).catch(() => {});
  await page.waitForTimeout(300); // the first step is in the worker now
  const t0 = Date.now();
  await page.click('#points li:last-child .del');
  const back = await page.waitForFunction(() => window.__state.points.length === 2 && !!window.__state.plan && document.body.dataset.planning !== '1'
    && window.__state.plan.points.length === 2, null, { timeout: 60_000 }).then(() => true, () => false);
  const ms = Date.now() - t0;
  // each check step is held 30 s: anything clearly under that proves the edit did not wait for the check. The edit gets a
  // fresh worker (the old one is still in the step), whose start is most of the time: on HP under load 1.7–11.2 s, on a
  // CI runner up to 7.6 s (run 49572111851, with the step held 8 s then – too close to tell apart). Waiting for the step
  // takes ≥ 29 s; the bound 20 s keeps 9 s between both (the stop taken out locally: red, 41 s with 20 s steps)
  check(back && ms < 20000, `an edit during a long detour check: the new route in ${ms} ms (not after the check)`);
}

// Chriss 2026-12-06 20:22 (captain, 8c): a track shown, then another route opened – the track gives way as in the app (its
// panel and line go; it stays in My tours), the opened route alone on the map
{
  await replacing(page, () => page.evaluate(async (text) => { await window.__gpx.importFile(new File([text], 'yield.gpx', { type: 'application/gpx+xml' })); }, fs.readFileSync(fixture('komoot-hike.gpx'), 'utf8')));
  await page.waitForSelector('#trackUnder', { timeout: 30_000 }).catch(() => {});
  await page.waitForFunction(() => !document.querySelector('dialog.trackbusy[open]'), null, { timeout: 120_000 }).catch(() => {});
  const shownBefore = await page.evaluate(() => !!window.__gpx.shown && !!document.getElementById('trackUnder'));
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, CODE));
  await page.waitForFunction(() => window.__state.points.length >= 2, null, { timeout: 60_000 }).catch(() => {});
  // the track gives way after the route's handling: waited for (up to 30 s), not read after a fixed 1.5 s
  await page.waitForFunction(() => !document.getElementById('trackUnder') && !window.__gpx.shown, null, { timeout: 30_000 }).catch(() => {});
  const after = await page.evaluate(() => ({ panel: !!document.getElementById('trackUnder'), shown: !!window.__gpx.shown, pts: window.__state.points.length }));
  check(shownBefore && !after.panel && !after.shown && after.pts >= 2, `another route opened over a shown track: the track gives way, the route alone (${JSON.stringify({ shownBefore, ...after })})`);
}

// 6. München: a part of the routing data the start view did not load
{
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const p = await ctx.newPage();
  watchErrors(p, { push: (e) => { if (!/status of 503/.test(e)) errors.push(e); } }); // the refused data below
  await p.goto(url + 'index.html');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  await p.evaluate(() => { window.__bar = [];
    new MutationObserver(() => { const i = document.querySelector('dialog.trackbusy[open] .wwbar i'); if (i) window.__bar.push(parseFloat(i.style.width || '0')); })
      .observe(document.body, { childList: true, subtree: true, attributes: true }); });
  data.mode = 'hold';
  await p.evaluate((text) => { window.__import = window.__gpx.importFile(new File([text], 'munich-bike.gpx', { type: 'application/gpx+xml' })); },
    fs.readFileSync(fixture('munich-bike.gpx'), 'utf8'));
  await p.waitForSelector('dialog.trackbusy[open]', { timeout: 30_000 });
  await waitUntil(() => data.held.length > 0, 30_000);
  await p.waitForTimeout(2000);
  const bar = await p.evaluate(() => window.__bar);
  check(data.held.length > 0 && bar.at(-1) > 0 && bar.every((w, i) => i === 0 || w >= bar[i - 1]) && bar.at(-1) < 50,
    `the routing data still loads: after 2 s the import's bar has moved, not far (${bar.at(-1)} %)`);
  data.mode = 'refuse';
  for (const res of data.held.splice(0)) res.writeHead(503).end();
  await p.evaluate(() => window.__import);
  const wait = /name="plan_from_track_wait">([^<]+)</.exec(fs.readFileSync(path.join(here, '../../../strings/src/commonMain/composeResources/values/strings_plan.xml'), 'utf8'))[1];
  const no = await p.evaluate(() => ({ points: window.__state.points.length, said: document.getElementById('trackError')?.innerText ?? '', again: !!document.querySelector('#planFromTrack') })); // innerText: '' while hidden
  check(no.points === 0 && no.said.includes(wait) && no.again, `a part of the routing data not loaded: no plan, the panel says so to be read, the track can be tried again (${JSON.stringify(no)})`);
  // „still loading“ is true: the page asks for the missing data again by itself, without a press
  const asked = data.refused;
  data.mode = 'serve';
  check(await waitUntil(() => data.served > 0, 30_000), `the missing routing data is asked for again by itself (${data.served} answered, ${asked} refused before)`);
  await p.click('#planFromTrack', { timeout: 5_000 }).catch(() => {});
  const km = await p.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1' && window.__state.plan.distanceM, null, { timeout: 120_000 })
    .then((h) => h.jsonValue()).catch(() => 0);
  const straight = await p.evaluate(() => (window.__state.plan?.legs ?? []).filter((l) => l.straight).length);
  check(km > 5500 && km < 6300 && straight === 0, `tried again with all routing data: the plan along the track (${Math.round(km)} of 6000 m, ${straight} straight legs)`);
  await ctx.close();
}

await browser.close(); server.close();
const real = errors.filter((e) => !/status of 404/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE|ERROR) /.test(e));
if (real.length) { console.log('errors:', real); fails.push('page errors'); }
console.log(fails.length ? `FAILED (${fails.length})` : 'all ok');
process.exit(fails.length ? 1 : 0);
