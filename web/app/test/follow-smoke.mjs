// Following my position (locate button) ends on any camera move the page makes for something else – the app's rule
// (CLAUDE.md "Map camera"). Owner 2026-10-30: after picking a search result the next GPS fix pulled the map back.
// Usage: node test/follow-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
// a fake GPS the test drives: window.__fix(lat, lon)
await ctx.addInitScript(() => {
  let cb = null;
  navigator.geolocation.watchPosition = (ok) => { cb = ok; return 1; };
  navigator.geolocation.clearWatch = () => {};
  window.__fix = (lat, lon) => cb?.({ coords: { latitude: lat, longitude: lon, accuracy: 5 }, timestamp: Date.now() });
});
const page = await ctx.newPage();
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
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
// my position off the map: the locate button names the distance and a tap frames plan and me together, no following
await page.waitForFunction(() => !!document.getElementById('locate').dataset.far, null, { timeout: 10_000 }).catch(() => {});
const far = await page.evaluate(() => document.getElementById('locate').dataset.far || '');
await page.click(locate); await settle();
const inView = await page.evaluate(() => window.__map.getBounds().contains([11.1660, 46.6760]));
check(!!far && inView && !(await page.evaluate(() => document.getElementById('locate').classList.contains('on'))),
  `position off the map: "${far}" under locate, a tap shows me, no following`);
// compass north keeps following
await page.evaluate(() => window.__map.rotateTo(30, { duration: 0 })); await settle(); // turned map (by hand, before)
// the position back in view first: after the search-like fly it lies off the map, and there the locate tap frames the
// plan and me together instead of following (the app's LocateDistance, 1c96f5b5) – whether its far label was already
// drawn when the test clicked decided this step (red on GitHub f3beb21d / a603febc, red locally once the label won)
await page.evaluate(() => window.__map.jumpTo({ center: [11.1670, 46.6770] })); await settle();
await page.waitForFunction(() => !document.getElementById('locate').dataset.far, null, { timeout: 10_000 }).catch(() => {});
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

await browser.close(); server.close();
process.exit(fails.length ? 1 : 0);
