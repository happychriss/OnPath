// The rubber band while a plan point is dragged (the app's PointDragLayer, Chriss 2026-12-13): a plan of three points,
// the middle one held with the mouse and moved – the band joins it to the point before and the point after (two
// segments) and is drawn on the map; on the drop it is gone and the plan is routed again. A round trip: its start held –
// the band goes to the second and the second to last point. Usage: node test/rubberband-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitTrue } from './waittrue.mjs';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const { server, url, browser, page, check, fails, errors } = await start({ segments, dataDir: null, viewport: { width: 1280, height: 800 } });

const band = () => page.evaluate(() => window.__dragBand?.() ?? null);
const bandDrawn = () => page.evaluate(() => window.__map.queryRenderedFeatures({ layers: ['drag-band-casing'] }).length);
/**
 * Routed for the points as they are now: nothing planned, and every leg of the shown plan ends on its point (half a metre). For a moment after a
 * drop the page does not plan yet and still shows the route before – a point read then is the dropped place, which the route
 * moves onto the way right after (run 52256054450, 2026-12-28).
 */
const routed = async () => {
  await waitTrue(page, () => !!document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, 240_000, 300).catch(() => {});
  await waitTrue(page, () => { const { plan, points } = window.__state;
    return document.body.dataset.planning !== '1' && plan?.legs?.length === points.length - 1
      && plan.legs.every((l, i) => { const e = l.points.at(-1), q = points[i + 1]; return Math.abs(e[0] - q[0]) < 5e-6 && Math.abs(e[1] - q[1]) < 5e-6; });
  }, null, 60_000, 100).catch(() => {}); // expected: a point beside its way – the checks below say it
};
const same = (a, b) => Math.abs(a[0] - b[0]) < 1e-9 && Math.abs(a[1] - b[1]) < 1e-9;

await page.goto(url + 'index.html');
await waitTrue(page, () => document.body.dataset.engine === 'ready', null, 60_000);
// Meran: three points a few km apart (the CI routing data E10_N45)
const code = await page.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6850, 11.1900], [46.6700, 11.2150]],
  activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await gotoLink(page, url + 'index.html#p=' + code);
await routed();
await waitTrue(page, () => document.querySelectorAll('.pin').length === 3 && !window.__map.isMoving(), null, 30_000).catch(() => {});
await page.keyboard.press('Escape');

/**
 * The map is steady: nothing planned, the route's fit done (it comes WholeRoute.SETTLE_MS after the route) and the pins
 * not drawn again – none of it for a whole second. A pin grabbed while the map still flies or the pins are redrawn after
 * the route is missed (CI 2026-12-13: the mouse went down on the map, not on the pin).
 */
const steady = () => waitTrue(page, async () => {
  const m = window.__map, calm = () => !m.isMoving() && document.body.dataset.planning !== '1' && !document.querySelector('.waitveil');
  const pins = [...document.querySelectorAll('.pin')];
  if (!calm() || !pins.length) return false;
  pins.forEach((p) => { p.dataset.steady = '1'; });
  await new Promise((r) => setTimeout(r, 1000));
  const now = [...document.querySelectorAll('.pin')];
  return calm() && now.length === pins.length && now.every((p) => p.dataset.steady === '1');
}, null, 60_000, 200).catch(() => {}); // expected: never steady – the check lines below fail on their own

/** Holds the [nth] pin and moves it by [dx, dy] (away from the side panel); the mouse is still down. */
async function hold(nth, dx, dy) {
  await steady();
  const pin = await page.locator('.pin').nth(nth).boundingBox();
  const x = pin.x + pin.width / 2, y = pin.y + pin.height / 2;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + dx, y + dy, { steps: 10 });
}

// 1 · the middle point held: two segments, to points 1 and 3, drawn on the map
const pts = await page.evaluate(() => window.__state.points.map((p) => [...p]));
await hold(1, 70, 40);
const during = await waitTrue(page, () => { const b = window.__dragBand?.(); return b && b.length === 2 ? b : null; }, null, 20_000).catch(() => null);
check(!!during && same(during[0], pts[0]) && same(during[1], pts[2]),
  `held: the band goes to the point before and the point after (${JSON.stringify(during)})`);
const drawn = await waitTrue(page, () => window.__map.queryRenderedFeatures({ layers: ['drag-band-casing'] }).length >= 2, null, 20_000).then(() => true, () => false);
check(drawn, `held: the band is drawn on the map (${await bandDrawn()} pieces)`);
await page.screenshot({ path: path.join(here, '../../engine/build/rubberband-drag.png') }).catch(() => {}); // the band with the route
await page.mouse.up();
const gone = await waitTrue(page, () => window.__dragBand?.().length === 0, null, 20_000).then(() => true, () => false);
check(gone, `dropped: no band (${JSON.stringify(await band())})`);
const moved = await waitTrue(page, (was) => { const p = window.__state.points[1]; return p && (p[0] !== was[0] || p[1] !== was[1]); }, pts[1], 30_000).then(() => true, () => false);
check(moved, 'dropped: the point is at its new place');
await routed();
check(await page.evaluate(() => window.__state.plan?.legs?.length === 2), 'dropped: the plan is routed again (two legs)');
await waitTrue(page, () => window.__map.queryRenderedFeatures({ layers: ['drag-band-casing'] }).length === 0, null, 20_000).catch(() => {});
check(await bandDrawn() === 0, 'dropped: nothing of the band left on the map');

// 1b · let go over the side panel (old finding, captain 2026-12-13): the drag ends there – the point stays where it last
// was on the map, the band goes, and the mouse moved on afterwards (button up) takes the point no further
{
  const before = await page.evaluate(() => window.__state.points.map((p) => [...p]));
  await hold(1, 60, 30);
  await waitTrue(page, () => window.__dragBand?.().length === 2, null, 20_000).catch(() => {});
  const sheet = await page.locator('#sheet').boundingBox();
  const pin = await page.locator('.pin').nth(1).boundingBox();
  const sx = sheet.x + sheet.width / 2, sy = Math.min(sheet.y + sheet.height / 2, pin.y + pin.height / 2);
  await page.mouse.move(sx, sy, { steps: 15 });
  await page.mouse.up();
  const bandOff = await waitTrue(page, () => window.__dragBand?.().length === 0, null, 10_000).then(() => true, () => false);
  check(bandOff, `let go over the side panel: no band (${JSON.stringify(await band())})`);
  const moved1b = await waitTrue(page, (was) => { const p = window.__state.points[1]; return p && (p[0] !== was[0] || p[1] !== was[1]); },
    before[1], 15_000).then(() => true, () => false);
  check(moved1b, 'let go over the side panel: the drag ended, the point has a new place');
  await routed();
  const at = await page.evaluate(() => [...window.__state.points[1]]);
  const px = await page.evaluate(([lat, lon]) => window.__map.project([lon, lat]).x, at);
  const edge = sheet.x + sheet.width;
  check(px > edge && px < edge + 80, `let go over the side panel: the point stays where it last was on the map, at the panel's edge (x ${Math.round(px)}, edge ${Math.round(edge)})`);
  // the button is up: moving the mouse over the map again must not take the point along
  const box = await page.locator('#map').boundingBox();
  await page.mouse.move(box.x + box.width * 0.75, box.y + box.height * 0.3, { steps: 10 });
  await page.mouse.move(box.x + box.width * 0.8, box.y + box.height * 0.6, { steps: 10 });
  await page.waitForTimeout(500);
  const still = await page.evaluate(() => [...window.__state.points[1]]);
  const pinNow = await page.evaluate(() => { const r = document.querySelectorAll('.pin')[1]?.getBoundingClientRect(); return r ? [r.x, r.y] : null; });
  await page.waitForTimeout(300);
  await page.mouse.move(box.x + box.width * 0.6, box.y + box.height * 0.7, { steps: 10 });
  await page.waitForTimeout(300);
  const pinLater = await page.evaluate(() => { const r = document.querySelectorAll('.pin')[1]?.getBoundingClientRect(); return r ? [r.x, r.y] : null; });
  check(same(still, at) && !!pinNow && !!pinLater && Math.abs(pinNow[0] - pinLater[0]) < 1 && Math.abs(pinNow[1] - pinLater[1]) < 1,
    `after the let-go the point no longer follows the mouse (pin ${JSON.stringify(pinNow)} → ${JSON.stringify(pinLater)}, point ${JSON.stringify(at)} → ${JSON.stringify(still)})`);
  check(await page.evaluate(() => window.__dragBand?.().length === 0), 'after the let-go: still no band');
  await routed();
}

// 2 · a round trip: its start held – the band goes to the second and the second to last point (the end moves with it)
await page.click('#roundTrip');
await waitTrue(page, () => document.querySelector('#roundTrip')?.classList.contains('on') && window.__state.points.length === 4, null, 30_000).catch(() => {});
await routed();
const loop = await page.evaluate(() => window.__state.points.map((p) => [...p]));
check(loop.length === 4 && same(loop[0], loop[3]), `round trip: the end on the start (${loop.length} points)`);
await hold(0, 70, 50);
const onLoop = await waitTrue(page, () => { const b = window.__dragBand?.(); return b && b.length === 2 ? b : null; }, null, 20_000).catch(() => null);
check(!!onLoop && same(onLoop[0], loop[1]) && same(onLoop[1], loop[2]),
  `round trip, start held: the band goes to the second and the second to last point (${JSON.stringify(onLoop)})`);
await page.mouse.up();
check(await waitTrue(page, () => window.__dragBand?.().length === 0, null, 20_000).then(() => true, () => false), 'round trip dropped: no band');
await routed();
const after = await page.evaluate(() => window.__state.points.map((p) => [...p]));
check(after.length === 4 && same(after[0], after[3]) && !same(after[0], loop[0]), `round trip dropped: start and end moved together (${JSON.stringify(after)} from ${JSON.stringify(loop)})`);

// 3 · a round trip behind a stop on the way (PlanEdits.loopStart = 1, the app's PlanPoints.movesWith – captain 2026-12-14):
// the loop's start held moves its end too, and the band goes to the stop before it and to the loop's second and last stop
{
  const near = (p, q) => Math.abs(p[0] - q[0]) < 1e-5 && Math.abs(p[1] - q[1]) < 1e-5; // one spot (snapped to 6 decimals; PlanEdits.loopStart: 15 m)
  const code3 = await page.evaluate(() => window.__engine.encode({ points: [[46.6550, 11.1450], [46.6700, 11.1600], [46.6850, 11.1900], [46.6700, 11.2150], [46.6700, 11.1600]],
    activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
  await gotoLink(page, url + 'index.html#p=' + code3);
  await routed();
  await waitTrue(page, () => window.__state.points.length === 5 && document.querySelectorAll('.pin').length === 4, null, 30_000).catch(() => {});
  await steady(); // the snap is in: the points read below are the plan's own (slow mode read them before it)
  const way = await page.evaluate(() => window.__state.points.map((p) => [...p]));
  check(way.length === 5 && near(way[1], way[4]) && !same(way[0], way[4]), `a stop, then a round trip: its end on the loop's start (${JSON.stringify(way)})`);
  await hold(1, 60, 50);
  const b3 = await waitTrue(page, () => { const b = window.__dragBand?.(); return b && b.length === 3 ? b : null; }, null, 20_000).catch(() => null);
  check(!!b3 && same(b3[0], way[0]) && same(b3[1], way[2]) && same(b3[2], way[3]),
    `the loop's start held: the band goes to the stop before it and to the loop's second and last stop (${JSON.stringify(b3 ?? (await band()))})`);
  await page.mouse.up();
  await waitTrue(page, () => window.__dragBand?.().length === 0, null, 20_000).catch(() => {});
  await waitTrue(page, (was) => { const p = window.__state.points[1]; return p && (p[0] !== was[0] || p[1] !== was[1]); }, way[1], 30_000).catch(() => {});
  await routed();
  const moved3 = await page.evaluate(() => window.__state.points.map((p) => [...p]));
  check(moved3.length === 5 && near(moved3[1], moved3[4]) && !same(moved3[1], way[1]) && same(moved3[0], way[0]),
    `dropped: the loop's start and end moved together, the stop before stayed (${JSON.stringify([moved3[1], moved3[4]])})`);
}

await page.screenshot({ path: path.join(here, '../../engine/build/rubberband.png') }).catch(() => {});
// missing map files (404, no map data in CI) and the app's own info lines are no errors (as ui-smoke / edit-smoke)
const real = errors.filter((e) => !/status of 404/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
check(real.length === 0, `no page errors (${real.slice(0, 3).join(' | ')})`);
await browser.close();
server.close();
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\nrubberband-smoke: all ok');
