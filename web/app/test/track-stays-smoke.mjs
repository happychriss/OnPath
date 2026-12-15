// The GPX track stays grey under its plan until the user hides it or opens another plan (Chriss 2026-12-09: „nach
// Speichern sehe ich die GPX-Tour nicht mehr“; captain): a fresh file and a synced track (My routes, from the phone)
// both keep it after „Plan from track“ and after Save. Space held hides the route, the switch the track (2026-12-10). Usage: node test/track-stays-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { replacing } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

/** The grey track on the map: its features in the source, the layer shown, the bar with „Hide track“. */
const track = (page) => page.evaluate(() => {
  const m = window.__map;
  return { lines: m.getSource('gpx-track') ? m.querySourceFeatures('gpx-track').filter((f) => f.geometry.type === 'LineString').length : 0,
    shown: m.getLayer('gpx-track') ? (m.getLayoutProperty('gpx-track', 'visibility') ?? 'visible') === 'visible' : false,
    bar: !!document.getElementById('trackUnder') };
});
/** The blue planned route drawn (the eye hides it). */
// the track's switch is in the eye's menu (Chriss 2026-12-12, V1): a click on the eye, the track's line, Escape
const toggleTrack = async (page) => { await page.click('#eye'); await page.click('#eyeTrack', { timeout: 5_000 }); await page.keyboard.press('Escape'); };
const routeShown = (page) => page.evaluate(() => {
  const m = window.__map;
  return !!m.getLayer('planned-route') && (m.getLayoutProperty('planned-route', 'visibility') ?? 'visible') === 'visible';
});
const visible = (s) => s.lines > 0 && s.shown && s.bar;
/** Waits (polled) until the plan from the track is there: two points or more in the address, no wait box. */
async function planned(page) {
  for (const until = Date.now() + 120_000; Date.now() < until;) {
    await page.waitForTimeout(500);
    const n = await page.evaluate(async () => { try { return (await window.__engine.parse(location.hash.slice(1)))?.points?.length ?? 0; } catch { return 0; } });
    if (n >= 2 && !(await page.locator('#cancelTrackPlan').isVisible().catch(() => false))) { await page.waitForTimeout(1500); return; }
  }
}
async function save(page, name) {
  await page.click('#menuSavePlan');
  await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
  await page.fill('#saveTitle', name);
  await page.click('#saveOk');
  for (const until = Date.now() + 10_000; Date.now() < until;) {
    if ((await page.evaluate(() => window.__sync.list())).some((p) => p.title === name)) break;
    await page.waitForTimeout(250);
  }
  await page.waitForTimeout(1500);
}

for (const way of ['file', 'synced']) {
  const page = await browser.newPage({ viewport: { width: 1400, height: 900 } });
  await page.goto(url + 'index.html');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  if (way === 'file') {
    await page.waitForSelector('#importGpx'); // its own button since Chriss 2026-12-09
    const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click('#importGpx')]);
    await replacing(page, () => fc.setFiles(gpx));
  } else {
    // a track from the phone, opened from My routes (main.ts: gpxImport.showGpx), then „Plan from track“
    await page.evaluate((t) => window.__gpx.showGpx(t, 'From the phone'), fs.readFileSync(gpx, 'utf8'));
    await page.waitForSelector('#planFromTrack', { timeout: 30_000 });
    await replacing(page, () => page.click('#planFromTrack'));
  }
  await planned(page);
  let s = await track(page);
  check(visible(s), `${way}: after the plan from the track the track stays grey under it (${JSON.stringify(s)})`);
  await save(page, 'Track ' + way);
  s = await track(page);
  check(visible(s), `${way}: after Save the track is still there (${JSON.stringify(s)})`);
  await toggleTrack(page).catch(() => {});
  s = await track(page);
  check(s.bar && !s.shown, `${way}: „Hide track“ hides it (${JSON.stringify(s)})`);
  // Space held = the eye, also right after a click on the switch (Chriss 2026-12-10: Space pressed the switch again and
  // the track came back): the blue route goes, the track stays as the switch left it; let go, the route is back
  for (const label of ['after a click on the switch (track hidden)', 'switch on again']) {
    if (label === 'switch on again') { await toggleTrack(page); await page.waitForTimeout(500); }
    const before = await track(page);
    await page.keyboard.down('Space'); await page.waitForTimeout(300);
    const held = { ...(await track(page)), route: await routeShown(page) };
    await page.keyboard.up('Space'); await page.waitForTimeout(300); // stays off: the track stays
    const after = { ...(await track(page)), route: await routeShown(page) };
    check(!held.route && held.shown === before.shown && after.shown === before.shown,
      `${way}, ${label}: Space held hides the route, never the track (${JSON.stringify({ before: before.shown, held, after })})`);
    check(after.route, `${way}, ${label}: let go, the route is back`);
  }
  await page.close();
}

await browser.close();
server.close();
if (fails.length) { console.log(`FAILED: ${fails.length}`); process.exit(1); }
console.log('all ok');
