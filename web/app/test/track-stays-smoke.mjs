// The GPX track stays grey under its plan until the user hides it or opens another plan (Chriss 2026-12-09: „nach
// Speichern sehe ich die GPX-Tour nicht mehr“; captain): a fresh file and a synced track (My routes, from the phone)
// both keep it after „Plan from track“ and after Save. Space held hides the route, the switch the track (2026-12-10). Usage: node test/track-stays-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { replacing } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url, browser, check, fails } = await start({ segments });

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
  // after an import the eye's menu opens once by itself (Chriss 2026-12-27), under the eye; not for a track from My routes
  const opened = await page.waitForSelector('#eyeMenu #eyeTrack', { timeout: way === 'file' ? 10_000 : 2_000 }).then(() => true, () => false);
  check(opened === (way === 'file'), `${way}: ${way === 'file' ? 'the menu opens by itself after the import' : 'no menu by itself'}`);
  if (opened) {
    const d = await page.evaluate(() => { const m = document.getElementById('eyeMenu').getBoundingClientRect(), e = document.getElementById('eye').getBoundingClientRect();
      return { x: Math.abs((m.left + m.right) / 2 - (e.left + e.right) / 2), y: m.top - e.bottom }; });
    check(d.x < 4 && d.y >= 0 && d.y < 20, `${way}: it stands under the eye (${JSON.stringify(d)})`);
    await page.keyboard.press('Escape');
    await page.waitForTimeout(1500); // stays off: only once
    check(!(await page.$('#eyeMenu')), `${way}: closed, it does not come again`);
  }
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
  // a reload keeps the plan – and the track under it with the eye's menu to compare them (Chriss 2026-12-27: after the
  // import of a long GPX the choice „Geplanter Weg / GPX-Track“ was gone), saved or not; ✕ stays ✕
  const reload = async () => {
    await page.reload();
    await page.waitForFunction(() => document.body.dataset.draft === 'done', null, { timeout: 60_000 }).catch(() => {});
    await planned(page);
    check(!(await page.$('#eyeMenu')), `${way}: a reload opens no menu`);
  };
  const menuThere = async () => {
    await page.click('#eye');
    const there = await page.waitForSelector('#eyeMenu #eyeTrack', { timeout: 3_000 }).then(() => true, () => false);
    if (there) await page.keyboard.press('Escape'); else await page.click('#eye'); // no menu: the click switched the route off
    return there;
  };
  const red = () => page.evaluate(() => (window.__gpx.under ? !document.getElementById('gpxDevs').hidden : false));
  await reload();
  s = await track(page);
  check(visible(s) && await menuThere(), `${way}, saved: after a reload the track lies under its plan, the eye has its menu (${JSON.stringify(s)})`);
  check(await red(), `${way}, saved: after a reload the comparison (how far the plan follows the track) is there`);
  await page.click('#closeTrack');
  await page.waitForTimeout(1000); // stays off: the draft notes it
  await reload();
  s = await track(page);
  check(!s.bar && s.lines === 0, `${way}: a track taken away with ✕ stays away after a reload (${JSON.stringify(s)})`);
  if (way === 'file') {
    await replacing(page, () => page.setInputFiles('#gpxFile', gpx));
    await planned(page);
    await reload();
    s = await track(page);
    check(visible(s) && await menuThere(), `never saved: after a reload the track lies under its plan, the eye has its menu (${JSON.stringify(s)})`);
  }
  await page.close();
}

await browser.close();
server.close();
if (fails.length) { console.log(`FAILED: ${fails.length}`); process.exit(1); }
console.log('all ok');
