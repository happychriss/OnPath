// Plan edits with the app's code (PlanEdits, PlanPoints) and the activity switch: two points → Bike → the plan is
// routed again with the Bike profile; Round trip → loop shown once with ↺; point menu "Start & finish here";
// Reverse. Usage: node test/edit-smoke.mjs [segmentsDir] [mapStoreDir] [screenshot.png]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitTrue, waitUntil } from './waittrue.mjs';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start, finish } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const dataDir = process.argv[3] ? path.resolve(process.argv[3]) : null;
const shot = process.argv[4] ?? path.join(here, '../../engine/build/edits.png');
const { server, url, browser, page, check, fails, errors } = await start({ segments, dataDir, viewport: { width: 1280, height: 800 } });
const summary = async () => (await page.textContent('#summary')).replace(/\s+/g, ' ').trim();
const planned = async (before) => {
  await page.waitForFunction((b) => { const s = document.querySelector('#summary'); return s?.querySelector('.big') && s.textContent.replace(/\s+/g, ' ').trim() !== b && !document.getElementById('status').textContent.includes('Planning'); }, before, { timeout: 120_000 });
  await page.waitForTimeout(300);
};

await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// the page's own pixel of a place: the map's canvas starts below the top bar
const px = (lon, lat) => page.evaluate(([lo, la]) => { const r = window.__map.getCanvas().getBoundingClientRect();
  const q = window.__map.project([lo, la]); return [r.left + q.x, r.top + q.y]; }, [lon, lat]);
const clickAt = async (lon, lat) => { const p = await px(lon, lat); await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]); };
const popups = () => page.evaluate(() => [...document.querySelectorAll('.maplibregl-popup')].map((x) => x.textContent.replace(/\s+/g, ' ').trim()));
await clickAt(11.1600, 46.6766);
await page.waitForSelector('.pointmenu'); // first click: New route – Start here · Go here
await page.click('.pointmenu button:first-of-type'); await page.waitForTimeout(300);
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 1);
check(await page.$eval('#q', (q) => q.placeholder) === 'Find a destination', `only the start set: the search asks for the goal like the app's ThumbGoalRow (${await page.$eval('#q', (q) => q.placeholder)})`);
// empty map (no POI symbol within reach) and a POI beside it
const c2 = [11.1265, 46.6880], c3 = [11.1425, 46.7000]; // c3: near equal both on straight lines and on the paths (the hold asks)
// the POI part needs the map cells' POIs (a cell store as 2nd argument / the server's data); CI's short run has only
// the routing data – then it is skipped, the back-to-back check below runs either way
const hasPois = await page.waitForFunction(() => window.__map.queryRenderedFeatures({ layers: window.__map.getStyle().layers.map((l) => l.id)
  .filter((id) => id.startsWith('poi-') && !id.endsWith('-name')) }).some((f) => f.properties.name === 'Ruster - Restaurant'), null, { timeout: 30_000 }).then(() => true, () => false);
const ruster = hasPois ? await page.evaluate(() => window.__map.queryRenderedFeatures({ layers: window.__map.getStyle().layers.map((l) => l.id)
  .filter((id) => id.startsWith('poi-') && !id.endsWith('-name')) }).find((f) => f.properties.name === 'Ruster - Restaurant').geometry.coordinates) : null;
if (!ruster) console.log('skip: no map-cell POIs here – the POI-then-map click check needs a cell store');
// clicks fired back to back are decided one after the other, each on what the one before left (2026-11-17): a click on
// the POI, then at once one on the empty map – as two slow clicks: the POI's menu opens, the next click closes it,
// nothing is added (it was: the 2nd click added a point while the POI's menu was still being built, which opened after)
if (ruster) {
  const a = await px(...ruster), b = await px(...c2);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(a[0], a[1]); await page.mouse.click(b[0], b[1]);
  await page.waitForTimeout(2500); // stays off: the POI menu stays closed, nothing added
  const pins = await page.evaluate(() => document.querySelectorAll('.pin').length), open = await popups();
  check(pins === 1 && open.length === 0, `a POI clicked, then the map at once: the POI's menu closed again, nothing added (${pins} points, menus ${JSON.stringify(open)})`);
}
// the 2nd and 3rd point back to back: the 3rd is decided on the plan with the 2nd in it – both detours near equal there
// (straight +1.9 / 1.8 km; on the paths +4.7 / 4.1 km, whichever the engine can measure yet), so
// the hold menu asks (the app's hold rule, F-PLAN-15) – and it stays open: the 3rd press came after the first route's fit
// was asked, so the map is not moved away under it (the app's lastMapTouch)
{
  const a = await px(...c2), b = await px(...c3);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(a[0], a[1]); await page.mouse.click(b[0], b[1]);
  await page.waitForSelector('.holdaddpopup button', { timeout: 15_000 });
  await page.waitForFunction(() => document.getElementById('summary')?.querySelector('.big') && !document.getElementById('status').textContent.includes('Planning'), null, { timeout: 120_000 });
  await page.waitForTimeout(2000); // stays off: the fit 500 ms after the route closes no menu – the first route's fit would come 500 ms after the route
  const open = await popups();
  check(await page.evaluate(() => document.querySelectorAll('.pin').length) === 2 && open.length === 1 && /Set as destination/.test(open[0]),
    `2nd and 3rd click back to back: the hold menu asks with the 2nd point in the plan and stays open (${JSON.stringify(open)})`);
}
// its first row, „New destination“
const two = await summary();
await page.click('.holdaddpopup button:first-of-type');
await planned(two);
check(await page.evaluate(() => document.querySelectorAll('.pin').length) === 3, '„New destination“: 3 points');
const hike = await summary();
console.log('hike:', hike);
// the route shows whole (the first route's own fit was left out above: the user pressed the map after it was asked;
// the fit itself: parity-smoke)
// the fit eases after the route: waited for until the whole line is in view (polled up to 30 s; software GL under load
// draws a frame in seconds), not read at a fixed 1.5 s
await waitTrue(page, () => { const m = window.__map, b = m.getBounds();
  const pts = m.getSource('planned-route').serialize().data.features.flatMap((f) => f.geometry.coordinates);
  return pts.length > 2 && pts.every(([lo, la]) => b.contains([lo, la])); }, null, 30_000).catch(() => {});
const inView = await page.evaluate(() => { const m = window.__map, b = m.getBounds();
  const pts = m.getSource('planned-route').serialize().data.features.flatMap((f) => f.geometry.coordinates);
  return { n: pts.length, out: pts.filter(([lo, la]) => !b.contains([lo, la])).length }; });
check(inView.n > 2 && inView.out === 0, `the route shows whole (${inView.n} line points, ${inView.out} outside the view)`);

// „Markierten Wegen folgen“ (the app's Settings → Planen, owner 2026-11-27): a row of three in the activity drop-down,
// Standard by default; Mehr reaches the engine (another routing fingerprint) and is kept; the list stays open
// the routing fingerprint alone (routingInfo also lists the routing data a worker has loaded – a fresh worker none yet)
const fingerprint = () => page.evaluate(() => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0]));
const fpBefore = await fingerprint();
await page.click('#activityChip');
await page.waitForSelector('#trailsRow [data-trails]', { timeout: 5_000 }).catch(() => {});
const trailsRow = await page.$$eval('#trailsRow [data-trails]', (b) => b.map((x) => `${x.textContent}${x.getAttribute('aria-checked') === 'true' ? '*' : ''}`));
const trailsHead = await page.$eval('#trailsRow .pacehead', (h) => h.textContent.trim()).catch(() => '');
check(trailsRow.length === 3 && /\*$/.test(trailsRow[1]), `the drop-down has the routes row, Standard checked (${trailsRow.join(' · ')})`);
check(/hiking trails|cycling routes|Wanderrouten|Radrouten/.test(trailsHead), `the row is named by the activity – „Wanderrouten folgen“ / „Radrouten folgen“ (owner 2026-11-27): „${trailsHead}“`);
// a new plan's code carries this browser's level (PlanCode tag 8) – nothing stored = Standard, never „Weniger“ (2026-11-30)
const codeLevel = () => page.evaluate(() => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails ?? null));
check(await codeLevel() === 1, `nothing stored: the new plan's code says Standard (${await codeLevel()})`);
await page.click('#trailsRow [data-trails="2"]');
await waitTrue(page, (fp) => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0] !== fp), fpBefore, 10_000).catch(() => {});
const fpMore = await fingerprint();
check(fpMore !== fpBefore && !(await page.isHidden('#activityMenu')) && await page.evaluate(() => localStorage.getItem('onpath.markedTrails')) === '2',
  `Mehr reaches the engine (fingerprint ${fpBefore.slice(0, 16)} → ${fpMore.slice(0, 16)}), is kept, the list stays open`);
await page.click('#trailsRow [data-trails="1"]'); // back to the app's default for the rest of this smoke
await waitTrue(page, (fp) => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0] === fp), fpBefore, 10_000).catch(() => {});
// „Fähren meiden“ (Chriss 2026-12-08): a switch right under the routes row, off by default; on = PlanCode tag 8 + 4,
// another routing fingerprint, the routes level kept; off again = back to the level alone
const ferries = () => page.getAttribute('#trailsRow [data-ferries]', 'aria-checked').catch(() => null);
/** Waits until the plan's code says [code] and the switch shows [on]; the state then, for the check line. */
const settled = async (code, on) => {
  // polled here: a waitForFunction whose function returns a promise counts the promise as true at once (CI 2026-12-08)
  const until = Date.now() + 30_000;
  let now;
  do {
    now = { code: await codeLevel(), on: await ferries() };
    if (now.code === code && now.on === String(on)) return now;
    await page.waitForTimeout(200);
  } while (Date.now() < until);
  return now;
};
check(await ferries() === 'false' && /Fähren meiden|Avoid ferries/.test(await page.textContent('#trailsRow [data-ferries]').catch(() => '')),
  `the routes row has „Fähren meiden“, off (${await ferries()})`);
await page.click('#trailsRow [data-ferries]');
let f = await settled(5, true);
await waitTrue(page, (fp) => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0] !== fp), fpBefore, 10_000).catch(() => {});
const fpFerries = await fingerprint();
check(f.code === 5 && f.on === 'true' && fpFerries !== fpBefore && !(await page.isHidden('#activityMenu')),
  `„Fähren meiden“ on: code ${f.code} (Standard + 4), switch ${f.on}, another fingerprint (${fpFerries.slice(0, 16)}), the list stays open`);
await page.click('#trailsRow [data-trails="2"]');
f = await settled(6, true);
check(f.code === 6 && f.on === 'true', `Mehr keeps „Fähren meiden“ (code ${f.code}, switch ${f.on})`);
await page.click('#trailsRow [data-trails="1"]');
await settled(5, true);
await page.click('#trailsRow [data-ferries]');
f = await settled(1, false);
// a slow machine (CI) stops the dropped plan's worker and starts a fresh one – it is told the level again; its routing
// data list fills only with the next plan, the fingerprint is the same (train 2026-12-09: red here, worker restarted)
await page.evaluate(() => window.__engine.restart([]));
await waitTrue(page, (fp) => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0] === fp), fpBefore, 10_000).catch(() => {});
check(f.code === 1 && f.on === 'false' && await fingerprint() === fpBefore, `off again: Standard alone (code ${f.code}), the first fingerprint`);
// „Wegwahl“ (owner 2026-12-30): asphalt and nature of the open plan, by activity; PlanCode tag 12, here as bits of the value
/** Polled like [settled]: the plan's code, the asphalt pick and the nature switch. */
const waysSettled = async (code) => {
  const until = Date.now() + 30_000;
  let now;
  do {
    now = { code: await codeLevel(), asphalt: await page.getAttribute('#trailsRow [data-asphalt][aria-checked="true"]', 'data-asphalt').catch(() => null),
      nature: await page.getAttribute('#trailsRow [data-nature]', 'aria-checked').catch(() => null) };
    if (now.code === code) return now;
    await page.waitForTimeout(200);
  } while (Date.now() < until);
  return now;
};
await page.waitForSelector('#trailsRow [data-nature]', { timeout: 10_000 }).catch(() => {});
let w = await waysSettled(1);
const foot = await page.getAttribute('#activityMenu [data-group][aria-checked="true"], #activityMenu [data-group].on', 'data-group').catch(() => null);
const offers = await page.$$eval('#trailsRow [data-asphalt]', (b) => b.map((x) => x.dataset.asphalt).join());
check(w.asphalt === '0' && w.nature === 'false' && offers === (foot === 'bike' ? '16,0' : '16,0,32'), `Wegwahl: ${foot}: asphalt ${offers}, Standard, nature off (${JSON.stringify(w)})`);
await page.click('#trailsRow [data-asphalt="16"]');
await waysSettled(1 + 16);
await page.click('#trailsRow [data-nature]');
w = await waysSettled(1 + 16 + 8);
check(w.code === 25 && w.asphalt === '16' && w.nature === 'true' && !(await page.isHidden('#activityMenu')), `less asphalt and more nature in the plan's code, the list stays open (${JSON.stringify(w)})`);
await page.click('#trailsRow [data-trails="2"]');
w = await waysSettled(2 + 16 + 8);
check(w.code === 26 && w.nature === 'true', `another routes level keeps the Wegwahl (${JSON.stringify(w)})`);
await page.click('#trailsRow [data-trails="1"]');
await waysSettled(25);
await page.click('#trailsRow [data-nature]');
await waysSettled(17);
await page.click('#trailsRow [data-asphalt="0"]');
w = await waysSettled(1);
await page.evaluate(() => window.__engine.restart([]));
await waitTrue(page, (fp) => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0] === fp), fpBefore, 10_000).catch(() => {});
check(w.code === 1 && await fingerprint() === fpBefore, `all off again: Standard alone, the first fingerprint (${JSON.stringify(w)})`);
await page.click('#activityChip'); // closes the drop-down
await planned(null).catch(() => {}); // a re-plan with Standard again (the same route as before)

// activity switch re-plans
await page.click('#activityChip');
await page.click('#activityMenu [data-group=bike]'); // variant C: the switch shows the bikes
await page.click('[data-act=BIKE_TOURING]');
check(await page.isHidden('#activityMenu'), 'picking an activity closes the drop-down (no Done)');
await planned(hike);
const bike = await summary();
console.log('bike:', bike);
check(bike !== hike, 'switching Hike → Bike plans again (summary changed)');
check((await page.textContent('#activityChip')).includes('Bike'), 'chip shows Bike');
// the app's "New route for … – check it" only after a change the user did not make (RouteWarnings.saysChanged, owner
// 2026-11-07): the user's own activity change in Plan says nothing – the planner never shows it
const changed = await page.evaluate(() => { const c = document.getElementById('changedLine'); return c.hidden ? null : c.textContent; });
check(changed === null, `after the user's own Hike → Bike: no "New route for …" line (${changed})`);

// round trip: loop shown once with ↺
await page.click('#roundTrip');
await planned(bike);
check((await page.textContent('#points')).includes('↺'), 'round trip: start shown with ↺ (PlanPoints rows)');
check(await page.$eval('#points li:first-child .num', (n) => !!n.querySelector('svg') && !/\d/.test(n.textContent)), 'round trip: its start shows the goal flag, not „1“ (owner 2026-11-27)');
check(await page.evaluate(() => document.querySelectorAll('.pin').length) === 3, 'round trip: 3 markers (closing point not drawn twice)');
check(!(await page.isDisabled('#roundTrip')) && await page.evaluate(() => document.getElementById('roundTrip').classList.contains('on'))
  && await page.getAttribute('#roundTrip', 'aria-pressed') === 'true',
  'Round trip is a switch: on (filled, ✓) once it is one, still clickable (onpath.private#40)');

// point menu on point 2 → „Set as start“ (same round trip, starts here) rotates the loop
const loopBefore = await page.textContent('#points');
await page.locator('.pin').nth(1).click();
await page.waitForSelector('.pointmenu');
const items = await page.$$eval('.pointmenu button .txt > span:first-child', (b) => b.map((x) => x.textContent));
check(items.join('|') === 'Set as start of the round trip|Delete', `point menu of a loop point: one row „Set as start of the round trip“ · Delete (owner 2026-11-27) (${items.join('|')})`);
check(await page.$$eval('.pointmenu button', (b) => !b[0].querySelector('.sub, .muted, small')), 'the loop start row has no line under it');
await page.click('.pointmenu button:first-of-type');
await page.waitForFunction((b) => document.getElementById('points').textContent !== b, loopBefore, { timeout: 10_000 }).catch(() => {});
check((await page.textContent('#points')) !== loopBefore, 'Start & finish here rotated the loop');
// a stop on the way before the round trip (PlanEdits.loopStart = 1): the loop's ① reads "Start here" (drops the stop),
// its later points "Start & finish here" – the app's MapGestures.pointMenu(loopStart)
{
  const way = '46.670000,11.160000;46.680000,11.150000;46.690000,11.150000;46.690000,11.170000;46.680000,11.150000';
  const menu = (i) => page.evaluate(([i, w]) => window.__engine.call('pointMenu', i, 5, false, true, w, false), [i, way]).then(JSON.parse);
  const [m1, m2] = [await menu(1), await menu(2)];
  check(m1.join() === 'MAKE_START,DELETE' && m2.join() === 'LOOP_START,DELETE', `stop on the way: ① of the loop "Start here", ② "Start & finish here" (${m1} / ${m2})`);
}
await page.screenshot({ path: shot });

// way types & surfaces (the app's RouteBreakdown, rules from routing/BreakdownRules): one line, a click → two bars
// (wide: the panel shows everything, no steps – plan sheet A, owner 2026-11-07; phone: the open step)
for (let i = 0; i < 2 && await page.isVisible('#sheetStep') && await page.evaluate(() => document.getElementById('sheet').dataset.step) !== 'points'; i++) await page.click('#sheetStep');
const bd = await page.evaluate(() => { const b = document.getElementById('breakdown'); return { shown: !b.hidden, title: b.querySelector('.bdhead .muted')?.textContent, line: b.querySelector('.bdline')?.textContent ?? '' }; });
check(bd.shown && bd.title === 'Way types & surfaces' && /^[A-Z][\w ]+ \d+ % · [A-Z][\w ]+ \d+ %$/.test(bd.line), `"Way types & surfaces": "${bd.line}" (the app's summary line)`);
await page.click('#breakdown .bdhead');
const bars = await page.evaluate(() => [...document.querySelectorAll('#breakdown .bdbar')].map((b) => b.children.length));
check(bars.length === 2 && bars.every((n) => n >= 1) && await page.isVisible('#breakdown .bdlegend'), `a click shows the two bars with their legend (${bars})`);
await page.click('#breakdown .bdhead');

// the app's seven search chips (owner 2026-11-27: Orte · Sehenswert · Essen · Wasser · Bahn · Parken · Schlafen) (SearchKinds.Category): under the search field when it is focused; a click picks, again unpicks
await page.click('#q');
await page.waitForSelector('#results .searchchips .chip', { timeout: 10_000 }).catch(() => {});
const chips = await page.$$eval('#results .searchchips .chip', (b) => b.map((x) => x.textContent));
check(chips.join('|') === 'Places|Sights|Food|Water|Transit|Parking|Sleep', `search chips as in the app: ${chips.join(' · ')}`);
const discs = await page.$$eval('#results .searchchips .chip .disc', (d) => d.map((x) => getComputedStyle(x).backgroundColor));
check(discs.length === 7 && new Set(discs).size >= 5, `the app's round coloured signs, one per category (${discs.join(' ')})`);
// all seven side by side, none cut (owner 2026-11-29 „in eine Zeile … ohne abschneiden“, the app's CategoryRow)
const row = await page.evaluate(() => { const r = document.querySelector('#results .searchchips'); const b = r.getBoundingClientRect();
  return { scroll: r.scrollWidth, client: r.clientWidth, inside: [...r.querySelectorAll('.chip')].every((c) => { const x = c.getBoundingClientRect(); return x.left >= b.left - 0.5 && x.right <= b.right + 0.5; }),
    words: [...r.querySelectorAll('.word')].every((w) => w.scrollWidth <= w.clientWidth + 0.5) }; });
check(row.scroll <= row.client && row.inside && row.words, `the seven signs in one row, none cut (${JSON.stringify(row)})`);
await page.click('#results .chip[data-cat="PARKING"]');
await page.waitForFunction(() => document.querySelector('#results .chip[data-cat="PARKING"]')?.getAttribute('aria-pressed') === 'true', null, { timeout: 10_000 }).catch(() => {});
const on = await page.getAttribute('#results .chip[data-cat="PARKING"]', 'aria-pressed');
await page.click('#results .chip[data-cat="PARKING"]');
await page.waitForFunction(() => document.querySelector('#results .chip[data-cat="PARKING"]')?.getAttribute('aria-pressed') === 'false', null, { timeout: 10_000 }).catch(() => {});
check(on === 'true' && await page.getAttribute('#results .chip[data-cat="PARKING"]', 'aria-pressed') === 'false', 'a chip click picks "Parking", a second click unpicks it');
await page.keyboard.press('Escape');
await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(640, 500);

// Points list ✕ on the loop's start (the app's PlanPoints.deleteAt): the start goes, the loop closes at the next point –
// still a round trip with ↺, one marker less (the web used to drop start and end: the loop opened)
for (let i = 0; i < 2 && await page.isVisible('#sheetStep') && await page.evaluate(() => document.getElementById('sheet').dataset.step) !== 'points'; i++) await page.click('#sheetStep');
const pinsBefore = await page.evaluate(() => document.querySelectorAll('.pin').length);
const hashBefore = await page.evaluate(() => location.hash);
await page.click('#points li:first-child .del');
await page.waitForFunction((h) => location.hash !== h, hashBefore, { timeout: 10_000 }).catch(() => {});
await waitUntil(async () => await page.evaluate(() => document.querySelectorAll('.pin').length) === pinsBefore - 1 && (await page.textContent('#points')).includes('↺'));
const pinsAfter = await page.evaluate(() => document.querySelectorAll('.pin').length);
check(pinsAfter === pinsBefore - 1 && (await page.textContent('#points')).includes('↺') && await page.getAttribute('#roundTrip', 'aria-pressed') === 'true',
  `✕ on a round trip's start: the loop stays closed (${pinsBefore} → ${pinsAfter} markers, ↺ still there)`);
await page.click('#undo');
await page.waitForFunction((h) => location.hash === h, hashBefore, { timeout: 10_000 }).catch(() => {});
check(await page.evaluate(() => location.hash) === hashBefore, 'undo brings the deleted start back');

// the round trip switched off again (#40): the way back goes (A → B → C → A → A → B → C), the button is plain again
const loopN = await page.evaluate(() => document.querySelectorAll('.pin').length);
const hashLoop = await page.evaluate(() => location.hash);
await page.click('#roundTrip');
await page.waitForFunction((h) => location.hash !== h, hashLoop, { timeout: 10_000 }).catch(() => {});
await page.waitForFunction(() => document.getElementById('roundTrip').getAttribute('aria-pressed') === 'false', null, { timeout: 10_000 }).catch(() => {});
check(await page.getAttribute('#roundTrip', 'aria-pressed') === 'false' && !(await page.textContent('#points')).includes('↺')
  && await page.evaluate(() => document.querySelectorAll('.pin').length) === loopN && !(await page.isDisabled('#roundTrip')),
  'Round trip off: no ↺ any more, the same markers (the closing point went), the switch is off and can go on again');
// reverse greyed out when backwards is the same plan (the engine's flags, the app's PlanEdits.reverseChanges)
const flags = await page.evaluate(async () => {
  const e = window.__engine, a = [46.67, 11.16], b = [46.68, 11.17];
  const [same, diff] = [await e.rows([a, b, a], ''), await e.rows([a, b], '')];
  return { same: same.canReverse, diff: diff.canReverse, loop: same.canRoundTrip };
});
check(flags.same === false && flags.diff === true && flags.loop === true,
  `Reverse greyed out for A → B → A only, Round trip switchable (${JSON.stringify(flags)})`);

// reverse
const beforeRev = await page.evaluate(() => location.hash);
await page.click('#reverse');
await page.waitForFunction((b) => location.hash !== b, beforeRev, { timeout: 10_000 }).catch(() => {});
check(await page.evaluate(() => location.hash) !== beforeRev, 'Reverse changed the plan');

// the long-leg rule (RouteCost, owner 2026-11-27 – the app's): a short plan is routed at once, never asked; no „Keep
// waiting?“ any more – the time limit allows twice the leg's estimate, so a plan run never ends in that question
await page.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 120_000 });
await page.evaluate(() => { const e = window.__engine, plan = e.plan.bind(e); window.__slowSeen = false;
  e.plan = async (...a) => { const r = await plan(...a); if (r?.plan?.slow) window.__slowSeen = true; return r; }; });
await page.click('#reverse');
await page.waitForFunction(() => document.body.dataset.planning !== '1' && !!document.querySelector('#summary .big'), null, { timeout: 120_000 }).catch(() => {});
check(!(await page.$('dialog.longroute')) && !(await page.evaluate(() => window.__slowSeen)) && !/Keep waiting/.test(await page.evaluate(() => document.body.innerText)),
  'a short plan: routed at once – no long-leg question, no „Keep waiting?“');

// Save waits for the settling (owner 2026-11-28 „saved = shown“, item saved-equals-followed §3): a point put in on the routed
// line makes a stitched plan whose legs are then routed on their own (settleLine); a Save clicked at once stores the plan
// only after that – the line it was made from is the line shown at the end. A fresh browser (no old plan to restore).
{
  const ctx2 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const p2 = await ctx2.newPage();
  p2.on('pageerror', (e) => errors.push(String(e)));
  await p2.goto(url + 'index.html');
  await p2.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const code = await p2.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }),
    [[46.6714, 11.1597], [46.4983, 11.3548]]); // Meran → Bozen
  await gotoLink(p2, url + 'index.html#p=' + code);
  await p2.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 240_000 });
  await p2.waitForTimeout(2500); // the map's fit after the first route
  await p2.keyboard.press('Escape');
  // a point of the line where the map is free (right of the panel, above the profile)
  const xy = await p2.evaluate(() => {
    const m = window.__map, r = m.getCanvas().getBoundingClientRect(), pts = window.__state.plan.legs[0].points;
    for (let k = Math.floor(pts.length / 4); k < pts.length; k++) {
      const q = m.project([pts[k][1], pts[k][0]]);
      if (q.x > 440 && q.x < r.width - 80 && q.y > 160 && q.y < r.height - 330) return [r.left + q.x, r.top + q.y];
    }
    return null;
  });
  if (xy) await p2.mouse.click(xy[0], xy[1]);
  await p2.waitForFunction(() => window.__state.points.length === 3, null, { timeout: 30_000 }).catch(() => {});
  await p2.evaluate(() => { delete window.__savedFrom; });
  await p2.click('#menuSavePlan'); // at once – the run and its settling may still be on
  await p2.waitForSelector('dialog.savename[open] #saveOk', { timeout: 240_000 }).catch(() => {});
  if (await p2.$('dialog.savename[open] #saveOk')) await p2.click('dialog.savename #saveOk');
  await p2.waitForFunction(() => document.getElementById('menuSavePlan').dataset.state === 'done', null, { timeout: 240_000 }).catch(() => {});
  await p2.waitForFunction(() => !/:running$/.test(document.body.dataset.settle ?? ''), null, { timeout: 240_000 }).catch(() => {});
  const shown = await p2.evaluate(() => window.__state.plan.distanceM + '/' + window.__state.plan.legs.map((l) => l.points.length).join(','));
  const from = await p2.evaluate(() => window.__savedFrom ?? null);
  const stitched = await p2.evaluate(() => window.__engine.anchors !== '');
  check(!!xy && from && !/:running$/.test(from.settle) && from.line === shown,
    `Save at once after a point on the line stores the line shown, never mid-run or mid-settling (saved from ${JSON.stringify(from)}, shown ${shown}, stitched ${stitched})`);
  await ctx2.close();
}

// The star on a favourite row of the empty search (owner 2026-11-28 15:10; 04370a75c, c1f9d8813 – the shared
// SearchState.favouriteTapped): a click lets the place go, the row stays with an empty star, a second click keeps it
// again, the star never picks the row; a search opened again no longer lists the let-go place. Here in edit-smoke
// because CI has no map cells (kept-smoke needs them). What this does NOT cover: places from real cells – POI and
// offline-index search hits, „★ Gemerkt“ on a POI pin, a favourite picked from cell data (kept-smoke, local only).
{
  const ctx3 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const p3 = await ctx3.newPage();
  p3.on('pageerror', (e) => errors.push(String(e)));
  await p3.goto(url + 'index.html');
  await p3.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  // one favourite in the page's own store (the shape keptplaces.ts writes), then the page as a returning visitor sees it
  const code = await p3.evaluate(() => window.__engine.call('routePointCode', 'Vellau', 46.6912, 11.1268));
  await p3.evaluate((c) => localStorage.setItem('onpath.keptPlaces', JSON.stringify({ v: 1, home: null, favourites: [c] })), code);
  await p3.reload();
  // the search opened ONCE, at once – before the routing engine is ready (the empty search's lists come from the engine's
  // keptStart): the favourite must come in by itself once the engine is ready (owner's glitch 2026-11-28: it came only
  // when the search was opened again)
  // a slow machine (CPU ×4), a letter typed and deleted at once as a person does – while the page still starts. (The CI
  // failure of 2026-11-28 17:3x was the test's own fill('x') + fill(''): under load Playwright's second fill sent no input
  // event, so the „x“ run stayed the last one and drew its empty-text hint – no person can do that, a deleted letter
  // always fires input. Checked on hp: real keys bring the favourite every time.)
  const cdp3 = await ctx3.newCDPSession(p3);
  await cdp3.send('Emulation.setCPUThrottlingRate', { rate: 4 });
  await p3.waitForSelector('#q', { timeout: 30_000 });
  const engineReadyAtOpen = await p3.evaluate(() => document.body.dataset.engine === 'ready');
  await p3.focus('#q'); await p3.keyboard.type('x'); await p3.keyboard.press('Backspace');
  // the letter is gone before the row is looked for: on a CI runner at 4× CPU the Backspace was lost once in 12 (the field
  // still said „x“, focus in it – debug run 49605114418; the page never writes the field), and a search for „x“ rightly
  // shows no favourite. A person sees the x and deletes it: so does the test, at the end of the text
  const letterGone = () => p3.waitForFunction(() => document.getElementById('q').value === '', null, { timeout: 5_000 }).then(() => true, () => false);
  if (!await letterGone()) { console.log('   (the Backspace did not land – deleted again)'); await p3.focus('#q'); await p3.keyboard.press('End'); await p3.keyboard.press('Backspace'); await letterGone(); }
  const keptN = () => p3.evaluate(() => JSON.parse(localStorage.getItem('onpath.keptPlaces') ?? '{"favourites":[]}').favourites.length);
  const rowsN = () => p3.locator('#results .favrow').count();
  await p3.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  // waited as long as the other engine-backed steps (60 s): at 4× CPU on a loaded CI runner the row took longer than 20 s
  // to come (train run 49521066036, engine ready at open, 0 rows after 20 s; 10 of 10 green locally, also under load)
  const cameIn = await p3.waitForSelector('#results:not([hidden]) .favrow', { timeout: 60_000 }).then(() => true, () => false);
  check(cameIn, `the search opened at once (engine ready then: ${engineReadyAtOpen}), a letter typed and deleted: the favourite row comes in by itself (${await rowsN()} row)`);
  await cdp3.send('Emulation.setCPUThrottlingRate', { rate: 1 });
  const star = p3.locator('#results .favrow .favstar').first();
  check(await rowsN() === 1 && await star.getAttribute('aria-pressed') === 'true', `search: the favourite row has a pressed star (${await rowsN()} row)`);
  if (await rowsN() === 0) console.log('search lists:', await p3.evaluate(() => document.getElementById('results').innerText.slice(0, 300)));
  // the star's change is the worker's answer (two calls): wait for it, then 400 ms more in which nothing else may happen –
  // a fixed 400 ms was too short when the answer came ~400 ms late (run 46386276970, reproduced 2026-11-30)
  const starTo = async (n) => {
    await star.click();
    await p3.waitForFunction((n) => JSON.parse(localStorage.getItem('onpath.keptPlaces') ?? '{"favourites":[]}').favourites.length === n
      && document.querySelector('#results .favrow .favstar')?.getAttribute('aria-pressed') === String(n === 1), n, { timeout: 10_000 }).catch(() => {});
    await p3.waitForTimeout(400);
  };
  await starTo(0);
  check(await keptN() === 0 && await star.getAttribute('aria-pressed') === 'false' && await rowsN() === 1 && !(await p3.$('.pointmenu')),
    'star clicked: no favourite any more, the row stays with an empty star, nothing picked');
  await starTo(1);
  check(await keptN() === 1 && await star.getAttribute('aria-pressed') === 'true', 'a second click keeps it again');
  await starTo(0);
  // the search closed (a click on the map) and opened again – the app's driver clears SearchUi.unstarred then
  await p3.keyboard.press('Escape');
  await p3.evaluate(() => document.activeElement?.blur());
  await p3.mouse.click(900, 500);
  await p3.waitForFunction(() => document.getElementById('results').hidden, null, { timeout: 10_000 }).catch(() => {});
  await p3.keyboard.press('Escape');
  await p3.focus('#q');
  await p3.waitForSelector('#results:not([hidden]) .searchchips', { timeout: 15_000 }).catch(() => {});
  await p3.waitForSelector('#results:not([aria-busy]) .startlists, #results:not([aria-busy]) .pad', { timeout: 20_000 }).catch(() => {});
  check(await rowsN() === 0, `let go, then the search opened again: the row is gone (${await rowsN()} rows)`);
  await ctx3.close();
}

// the marked-trails level is saved with the plan (PlanCode tag 8): another level on a saved plan is „to save“ – also the
// one an old plan (no level) gets here, also after the new line snapped its points and after a reload (Chriss' trip
// 2026-11-30: „Mehr“ chosen, Save still said „Saved“)
{
  const ctx4 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const p4 = await ctx4.newPage();
  p4.on('pageerror', (e) => errors.push(String(e)));
  const ready4 = () => p4.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const idle4 = () => p4.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 240_000 });
  const level4 = () => p4.evaluate(() => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails ?? null));
  const stored4 = () => p4.evaluate(async () => (await window.__engine.parse('p=' + (await window.__sync.list()).find((p) => p.kind === 'plan').plan)).trails ?? null);
  const saveIs = (want) => p4.waitForFunction((w) => document.getElementById('menuSavePlan').dataset.state === w, want, { timeout: 15_000 }).then(() => true, () => false);
  const save4 = async () => {
    await p4.click('#menuSavePlan');
    await p4.waitForSelector('dialog.savename[open] #saveOk', { timeout: 20_000 });
    await p4.waitForTimeout(500);
    await p4.click('dialog.savename #saveOk');
    return saveIs('done');
  };
  const pick4 = async (l) => {
    await p4.click('#activityChip');
    await p4.click(`#trailsRow [data-trails="${l}"]`);
    await waitTrue(p4, (l) => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails === l), l, 15_000).catch(() => {});
    await p4.click('#activityChip');
    await idle4();
    await p4.waitForTimeout(800);
  };
  await p4.goto(url + 'index.html');
  await ready4();
  const oldCode = await p4.evaluate(() => window.__engine.encode({ points: [[46.6714, 11.1597], [46.6879, 11.1111]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: 'Old', trails: null }));
  await gotoLink(p4, url + 'index.html#p=' + oldCode);
  await p4.reload();
  await ready4(); await idle4();
  check(await save4() && await stored4() === null, 'an old plan saved as it is: no level');
  await pick4(1);
  check(await level4() === 1 && await saveIs('dark'), 'its level set here (the browser\'s own): to save');
  check(await save4() && await stored4() === 1, 'saved: the stored plan has the level');
  await pick4(2);
  check(await level4() === 2 && await saveIs('dark'), 'another level, the plan routed and snapped again: to save');
  await p4.reload();
  await ready4(); await idle4(); await p4.waitForTimeout(1500); // stays off: the level stays and Save stays dark after a reload
  check(await level4() === 2 && await saveIs('dark'), 'a reload: still to save');
  await pick4(1);
  check(await saveIs('done'), 'the saved level again: saved');
  await pick4(2);
  check(await save4() && await stored4() === 2, 'saved with the new level');
  // another activity or T level is another route too (Chriss 2026-12-02 21:55, the app's PlanRouteSlice.profile): to save,
  // the saved one again = saved; opening the saved route with the same points brings its own level back
  const pickSac = async (n) => { await p4.click('#activityChip'); await p4.click(`[data-sac="${n}"]`); await p4.waitForTimeout(300);
    if (await p4.isVisible('#trailsRow')) await p4.click('#activityChip'); await idle4(); await p4.waitForTimeout(800); };
  const sac0 = await p4.evaluate(() => window.__state.sac);
  await pickSac(sac0 === 2 ? 3 : 2);
  check(await saveIs('dark'), 'another T level on the saved plan: to save');
  await pickSac(sac0);
  check(await saveIs('done'), 'the saved T level again: saved');
  await pick4(1);
  check(await level4() === 1 && await saveIs('dark'), 'level 1 on the plan saved with 2: to save');
  await p4.click('#menuPlans'); await p4.waitForSelector('dialog.plans[open] #planList', { timeout: 10_000 });
  // the saved route has the plan's points: it is opened over them, nothing of the plan is replaced – no question
  await p4.click('#planList li[data-id]:not([data-zuletzt]) .open');
  await idle4(); await p4.waitForTimeout(1000);
  check(await level4() === 2 && await saveIs('done'), `opening the saved route (same points) takes its own level: ${await level4()}`);
  await ctx4.close();
}

// „Fähren meiden“ in the right direction (Chriss 2026-12-10 22:33): a bike plan across Lake Garda (Torri del Benaco →
// Maderno, the car ferry; E10_N45, in this group's routing data) – off (the default) = the plan takes the ferry, on = no
// ferry and a far longer way round the lake, off again = the ferry back
{
  const ctx5 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const p5 = await ctx5.newPage();
  p5.on('pageerror', (e) => errors.push(String(e)));
  await p5.goto(url + 'index.html');
  await p5.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const garda = await p5.evaluate(() => window.__engine.encode({ points: [[45.6105, 10.6860], [45.6360, 10.6040]], activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await gotoLink(p5, url + 'index.html#p=' + garda);
  await p5.reload();
  await p5.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const state5 = () => p5.evaluate(() => {
    const m = window.__map, n = (id) => m.getSource(id)?.serialize().data.features ?? [];
    const line = n('planned-route').flatMap((f) => f.geometry.type === 'MultiLineString' ? f.geometry.coordinates.flat() : f.geometry.coordinates);
    let km = 0;
    for (let i = 1; i < line.length; i++) { const [a, b] = [line[i - 1], line[i]];
      const dx = (b[0] - a[0]) * Math.cos((a[1] + b[1]) * Math.PI / 360), dy = b[1] - a[1]; km += Math.hypot(dx, dy) * 111.2; }
    return { ferries: n('planned-ferry').length, points: line.length, km: Math.round(km * 10) / 10,
      busy: !!document.querySelector('.waitveil') || /Planning|Plane/.test(document.getElementById('status')?.textContent ?? '') };
  });
  /** Waits until the plan has a route and no longer changes (3 equal looks a second apart). With [from], the route first
   *  has to differ from that one: under load the new route came later than 3 s after the switch, and the old one, still
   *  shown and not yet marked busy, was read as the result (local, 8 busy loops + a Gradle build: 3 of 5 red). */
  const line5 = (s) => JSON.stringify([s.ferries, s.points, s.km]);
  const steady5 = async (from) => {
    const until = Date.now() + 120_000; let last = '', same = 0, now, moved = !from;
    do { await p5.waitForTimeout(1000); now = await state5(); const k = JSON.stringify(now);
      moved ||= line5(now) !== line5(from);
      same = (moved && k === last && now.points > 2 && !now.busy) ? same + 1 : 0; last = k; } while (same < 3 && Date.now() < until);
    return now;
  };
  const off = await steady5();
  check(off.ferries > 0, `Garda, „Fähren meiden“ off (default): the plan takes the ferry (${off.ferries} ferry legs, ${off.km} km)`);
  await p5.click('#activityChip');
  await p5.waitForSelector('#trailsRow [data-ferries]', { timeout: 10_000 });
  await p5.click('#trailsRow [data-ferries]');
  await p5.click('#activityChip');
  const on = await steady5(off);
  check(on.ferries === 0 && on.km > off.km * 3, `„Fähren meiden“ on: no ferry, the way round the lake (${on.ferries} ferry legs, ${on.km} km)`);
  await p5.click('#activityChip');
  await p5.waitForSelector('#trailsRow [data-ferries]', { timeout: 10_000 });
  await p5.click('#trailsRow [data-ferries]');
  await p5.click('#activityChip');
  const again = await steady5(on);
  check(again.ferries > 0 && Math.abs(again.km - off.km) < 0.5, `off again: the ferry back (${again.ferries} ferry legs, ${again.km} km)`);
  await ctx5.close();
}

await finish({ browser, server, fails, errors });
