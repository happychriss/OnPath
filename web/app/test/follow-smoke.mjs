// Following my position (locate button) ends on any camera move the page makes for something else – the app's rule
// (CLAUDE.md "Map camera"). Owner 2026-10-30: after picking a search result the next GPS fix pulled the map back.
// Usage: node test/follow-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { segmentsDir, start } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const { server, url, browser, check, fails } = await start({ segments });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
// a fake GPS the test drives: window.__fix(lat, lon)
await ctx.addInitScript(() => {
  let cb = null;
  navigator.geolocation.watchPosition = (ok) => { cb = ok; return 1; };
  navigator.geolocation.clearWatch = () => {};
  window.__fix = (lat, lon) => cb?.({ coords: { latitude: lat, longitude: lon, accuracy: 5 }, timestamp: Date.now() });
});
const page = await ctx.newPage();
const centre = () => page.evaluate(() => { const c = window.__map.getCenter(); return [c.lat, c.lng]; });
const near = (a, b) => Math.abs(a[0] - b[0]) < 1e-3 && Math.abs(a[1] - b[1]) < 1e-3;
const settle = () => page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).then(() => page.waitForTimeout(200));

await page.goto(url + 'index.html');
await page.waitForFunction(() => window.__map && document.querySelector('#locate'), null, { timeout: 60_000 }).catch(() => {});
const locate = (await page.$('#locate')) ? '#locate' : 'button[aria-label*="osition"], button[aria-label*="tandort"]';
await page.click(locate);
await page.evaluate(() => window.__fix(46.6700, 11.1600)); await settle();
check(near(await centre(), [46.67, 11.16]), 'locate: the map goes to the position');
await page.evaluate(() => window.__fix(46.6750, 11.1650)); await settle();
check(near(await centre(), [46.675, 11.165]), 'following: a new fix moves the map');
// a move the page makes for something else (here: what a search pick does)
await page.evaluate(() => window.__map.flyTo({ center: [11.20, 46.70], zoom: 14, duration: 0 })); await settle();
await page.evaluate(() => window.__fix(46.6760, 11.1660)); await settle();
check(near(await centre(), [46.70, 11.20]), 'after a search-like fly, the next fix does not pull the map back');
// my position off the map: the locate button names the distance and a tap goes to me and follows
await page.waitForFunction(() => !!document.getElementById('locate').dataset.far, null, { timeout: 10_000 }).catch(() => {});
const far = await page.evaluate(() => document.getElementById('locate').dataset.far || '');
await page.click(locate); await settle();
check(!!far && near(await centre(), [46.676, 11.166]) && await page.evaluate(() => document.getElementById('locate').classList.contains('on')),
  `position off the map: "${far}" under locate, a tap shows me and follows`);
// compass north keeps following
await page.evaluate(() => window.__map.rotateTo(30, { duration: 0 })); await settle(); // turned map (by hand, before)
await page.click(locate); await page.evaluate(() => window.__fix(46.6770, 11.1670)); await settle();
check(await page.evaluate(() => document.getElementById('locate').classList.contains('on')), 'locate with the position in view: following');
await page.click('#compass').catch(() => {}); await settle();
await page.evaluate(() => window.__fix(46.6780, 11.1680)); await settle();
check(near(await centre(), [46.678, 11.168]), 'compass "north up" keeps following');

// the real thing: a search pick (its camera move places the point and its menu beside the sheet) ends following
await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: JSON.stringify({ type: 'FeatureCollection',
  features: [{ type: 'Feature', geometry: { type: 'Point', coordinates: [11.2585, 46.7006] }, properties: { name: 'Ifinger', osm_key: 'natural', osm_value: 'peak' } }] }) }));
await page.fill('#q', 'Ifinger');
await page.waitForSelector('#results .hit', { timeout: 30_000 });
await page.click('#results .hit');
await page.waitForSelector('.holdpopup.pinmenu, #placecard.pinmenucard', { timeout: 30_000 }); await settle(); // the pin's menu opens by itself (app 6714ad6f)
const ring = () => page.evaluate(() => { const r = document.querySelector('.candidate').getBoundingClientRect(); return [r.x, r.y]; });
const before = await ring();
await page.evaluate(() => window.__fix(46.6790, 11.1690)); await settle();
const after = await ring();
check(Math.abs(before[0] - after[0]) < 2 && Math.abs(before[1] - after[1]) < 2 && await page.locator('.holdpopup.pinmenu, #placecard.pinmenucard').count() === 1, 'after a real search pick, the next fix does not pull the map back');

// Chriss 2026-12-25: a plan in Hilden, me in Santo Domingo – locate goes to me and stays there,
// "Show whole route" goes back to the plan without me, also for a plan of one point
const far2 = await browser.newContext({ viewport: { width: 412, height: 840 } });
await far2.addInitScript(() => {
  let cb = null;
  navigator.geolocation.watchPosition = (ok) => { cb = ok; return 1; };
  navigator.geolocation.clearWatch = () => {};
  window.__fix = (lat, lon) => cb?.({ coords: { latitude: lat, longitude: lon, accuracy: 5 }, timestamp: Date.now() });
});
const Q = await far2.newPage();
const qCentre = () => Q.evaluate(() => { const c = window.__map.getCenter(); return [c.lat, c.lng]; });
const qSettle = () => Q.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).then(() => Q.waitForTimeout(200));
const qLocate = () => Q.evaluate(() => document.getElementById('locate').click()); // a wait window for the areas may lie over it
await Q.goto(url + 'index.html?at=6.93,51.17,12');
await Q.waitForFunction(() => window.__map && window.__engine, null, { timeout: 60_000 });
const hilden = await Q.evaluate(() => window.__engine.encode({ points: [[51.17, 6.93], [51.18, 6.95]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await Q.goto(url + 'index.html?at=6.93,51.17,12&x=1#p=' + hilden);
await Q.waitForFunction(() => window.__map && document.querySelectorAll('.maplibregl-marker').length >= 2 && !window.__map.isMoving(), null, { timeout: 60_000 });
await qLocate(); // starts the position; the fix comes when the test sends it
await Q.evaluate(() => window.__map.jumpTo({ center: [6.93, 51.17], zoom: 12 })); // moved away before the fix: not following
await Q.evaluate(() => window.__fix(18.4861, -69.9312));
await Q.evaluate(() => window.__map.panBy([1, 0], { duration: 0 })); // the distance is worked out when a move ends
await Q.waitForFunction(() => !!document.getElementById('locate').dataset.far, null, { timeout: 10_000 }).catch(() => {});
const farDom = await Q.evaluate(() => document.getElementById('locate').dataset.far || '');
for (const tap of ['first', 'second']) {
  await qLocate(); await qSettle();
  check(!!farDom && near(await qCentre(), [18.4861, -69.9312]) && await Q.evaluate(() => document.getElementById('locate').classList.contains('on')),
    `plan in Hilden, me in Santo Domingo ("${farDom}"): the ${tap} tap shows me and follows (${(await qCentre()).map((v) => v.toFixed(2))})`);
}
// The way there is an arc: out, across, in, some three seconds (the app's MapFlight); a finger on the way ends it and following.
await Q.evaluate(() => { const m = window.__map; m.jumpTo({ center: [6.93, 51.17], zoom: 14 }); window.__low = 99; window.__t0 = performance.now(); window.__ms = 0;
  if (!m.getSource('overview')) m.addSource('overview', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } }); // a build without the overview files
  const own = () => m.getStyle().layers.filter((l) => l.source === 'base' || l.source === 'overlays').map((l) => (l.minzoom ?? 0) + '-' + (l.maxzoom ?? 24)).join();
  window.__own = own; window.__before = own(); window.__pic = false; window.__onWay = null;
  new MutationObserver(() => { if (document.querySelector('.flightpicture')) window.__pic = true; }).observe(m.getCanvasContainer(), { childList: true });
  // read from drawn frames: under load one step goes from zoom 10 to 5, and at its 'move' the page may not have had its turn yet
  m.on('render', () => { if (m.getZoom() < 6) window.__onWay = window.__onWay !== false && own().split(',').every((z) => z === '24-24'); });
  m.on('move', () => { window.__low = Math.min(window.__low, m.getZoom()); }); m.once('moveend', () => { window.__ms = performance.now() - window.__t0; }); });
await qLocate(); await Q.waitForFunction(() => window.__ms > 0, null, { timeout: 10_000 });
const flight = await Q.evaluate(() => ({ low: window.__low, ms: Math.round(window.__ms) }));
check(flight.low < 6 && flight.ms > 2_500 && near(await qCentre(), [18.4861, -69.9312]), `locate from far flies in an arc (lowest zoom ${flight.low.toFixed(1)}, ${flight.ms} ms)`);
// on the way only the overview; at the end the detailed map comes in softly, every layer as it was (the app's FlightLook)
await Q.waitForFunction(() => window.__pic && !document.querySelector('.flightpicture'), null, { timeout: 10_000 }).catch(() => {});
const soft = await Q.evaluate(() => ({ onlyOverview: window.__onWay, picture: window.__pic, back: window.__own() === window.__before }));
check(soft.onlyOverview === true && soft.picture && soft.back, `the far flight shows only the overview, then the detailed map comes in (${JSON.stringify(soft)})`);
await Q.evaluate(() => window.__map.jumpTo({ center: [6.93, 51.17], zoom: 14 }));
await qLocate(); await Q.waitForTimeout(400);
const free = await Q.evaluate(() => { for (let y = 100; y < 800; y += 20) for (let x = 60; x < 350; x += 20) if (document.elementFromPoint(x, y)?.classList.contains('maplibregl-canvas')) return [x, y]; return null; });
await Q.mouse.move(...free); await Q.mouse.down(); await Q.mouse.move(free[0] + 30, free[1] + 30, { steps: 4 }); await Q.mouse.up(); await qSettle();
check(!near(await qCentre(), [18.4861, -69.9312]) && !(await Q.evaluate(() => document.getElementById('locate').classList.contains('on'))), 'a finger on the way ends the flight and following');
check(await Q.evaluate(() => window.__own() === window.__before), '… and the detailed map is there');
const inView = (la, lo) => Q.evaluate(([a, o]) => window.__map.getBounds().contains([o, a]), [la, lo]);
await Q.evaluate(() => document.getElementById('fitRoute').click()); await qSettle();
check(await inView(51.17, 6.93) && await inView(51.18, 6.95) && !(await inView(18.4861, -69.9312)), '"Show whole route" shows the plan, not me');
const one = await Q.evaluate(() => window.__engine.encode({ points: [[51.17, 6.93]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await Q.goto(url + 'index.html?at=11.16,46.67,12&x=2#p=' + one);
await Q.waitForFunction(() => window.__map && document.querySelectorAll('.maplibregl-marker').length >= 1 && !window.__map.isMoving(), null, { timeout: 60_000 });
await Q.evaluate(() => window.__map.jumpTo({ center: [-69.9312, 18.4861], zoom: 12 }));
const oneOn = await Q.evaluate(() => !document.getElementById('fitRoute').disabled);
await Q.evaluate(() => document.getElementById('fitRoute').click()); await qSettle();
check(oneOn && await inView(51.17, 6.93), 'a plan of one point: "Show whole route" goes back to it');
await far2.close();

await browser.close(); server.close();
process.exit(fails.length ? 1 : 0);
