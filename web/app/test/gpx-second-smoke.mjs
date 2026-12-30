// One plan and at most one GPX track on the map (Chriss 2026-12-09: „den alten GPX-Track noch offen … neu GPX … plötzlich
// 2 GPX-Routen“; captain): „GPX importieren“ (button or drop) with a plan open acts like „Neu“ – the old plan goes to
// Meine Touren → Zuletzt (unsaved) and leaves the map with its track; the new file becomes the plan. Also: a saved tour
// opened from Meine Touren with a plan from a GPX open – the old track goes too. Usage: node test/gpx-second-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { answerReplace, replacing } from './replaceask.mjs';
import { segmentsDir, start, metres } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const first = path.join(here, 'fixtures', 'komoot-hike.gpx'); // starts near 46.687, 11.235
// the second file: the same walk's second half as its own track (starts near 46.6964, 11.2408) – a track, not a plan GPX
const second = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'gpx2-')), 'second-half.gpx');
{
  const text = fs.readFileSync(first, 'utf8');
  const pts = [...text.matchAll(/<trkpt[\s\S]*?<\/trkpt>/g)].map((m) => m[0]);
  fs.writeFileSync(second, `<?xml version="1.0"?><gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Second half</name><type>hike</type><trkseg>${pts.slice(Math.floor(pts.length / 2)).join('')}</trkseg></trk></gpx>`);
}
const secondStart = [46.696402, 11.240836];
const { server, url, browser, check, fails } = await start({ segments });
const page = await browser.newPage({ viewport: { width: 1400, height: 900 } });

const plan = () => page.evaluate(async () => { try { return (await window.__engine.parse(location.hash.slice(1)))?.points ?? []; } catch { return []; } });
/** The GPX track lines on the map (the source's line features, deduplicated by their first point). */
const trackLines = () => page.evaluate(() => {
  const m = window.__map; if (!m.getSource('gpx-track')) return 0;
  return new Set(m.querySourceFeatures('gpx-track').filter((f) => f.geometry.type === 'LineString').map((f) => JSON.stringify(f.properties) + (f.properties?.name ?? ''))).size;
});
const trackBars = () => page.locator('#trackUnder').count();
async function importGpx(file) {
  await page.waitForSelector('#importGpx'); // its own button since Chriss 2026-12-09
  const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click('#importGpx')]);
  await replacing(page, () => fc.setFiles(file));
}
/** Polled: the plan in the address starts near [start] and no import wait box is open. */
async function planFrom(start) {
  let pts = [];
  for (const until = Date.now() + 120_000; Date.now() < until;) {
    await page.waitForTimeout(500);
    pts = await plan();
    if (pts.length >= 2 && metres(pts[0], start) < 400 && !(await page.locator('#cancelTrackPlan').isVisible().catch(() => false))) { await page.waitForTimeout(1500); break; }
  }
  return await plan();
}
const recent = () => page.evaluate(() => (window.__recent?.list?.() ?? null));

await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
await importGpx(first);
let pts = await planFrom([46.687, 11.235]);
check(pts.length >= 2 && await trackBars() === 1, `the first file is the plan with its track (${pts.length} points, ${await trackBars()} track bar)`);
// the open plan's „Wegwahl“ is its own (owner 2026-12-30): the next import starts without, its plan is the one a fresh page makes
const trails = () => page.evaluate(() => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails ?? null));
await page.click('#activityChip');
await page.click('#trailsRow [data-nature]', { timeout: 10_000 });
for (const until = Date.now() + 30_000; Date.now() < until && await trails() !== 9;) await page.waitForTimeout(200);
check(await trails() === 9, `„Mehr Natur“ in the open plan (${await trails()})`);
await page.keyboard.press('Escape');
await importGpx(second);
pts = await planFrom(secondStart);
check(await trails() === 1, `a GPX import starts without the open plan's Wegwahl (${await trails()})`);
const nearFirst = pts.filter((p) => metres(p, [46.687, 11.235]) < 300).length;
check(pts.length >= 2 && metres(pts[0], secondStart) < 400 && nearFirst === 0,
  `the second file replaces the plan – nothing of the first plan in it (${pts.length} points, ${nearFirst} at the first file's start)`);
check(await trackBars() === 1, `one track bar only (${await trackBars()})`);

// 2 · Chriss' case: the first plan saved with its track, opened again from Meine Touren (its track comes back), then the
// second file imported – again one plan and one track
await page.click('#menuSavePlan');
await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
await page.fill('#saveTitle', 'Second half'); await page.click('#saveOk');
await page.waitForTimeout(1500);
await page.click('#newPlan'); await page.waitForTimeout(1000);
await importGpx(first);
await planFrom([46.687, 11.235]);
await page.click('#menuSavePlan');
await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
await page.fill('#saveTitle', 'First walk'); await page.click('#saveOk');
await page.waitForTimeout(1500);
await page.click('#newPlan'); await page.waitForTimeout(1000);
await page.click('#menuPlans'); await page.waitForSelector('dialog.plans[open] #planList', { timeout: 10_000 });
await page.evaluate(() => [...document.querySelectorAll('#planList li[data-id]:not([data-zuletzt])')].find((l) => l.querySelector('.name')?.textContent === 'First walk')?.querySelector('.open')?.click());
pts = await planFrom([46.687, 11.235]);
check(await trackBars() === 1, `the saved walk opened from Meine Touren comes with its track (${await trackBars()} track bar, ${pts.length} points)`);
await importGpx(second);
pts = await planFrom(secondStart);
const left = pts.filter((p) => metres(p, [46.687, 11.235]) < 300).length;
const tracks = await page.evaluate(() => window.__gpx.shown?.name ?? null);
check(pts.length >= 2 && left === 0 && await trackBars() === 1 && tracks === 'Second half',
  `a file imported over an opened saved plan replaces it and its track (${pts.length} points, ${left} of the old plan, track „${tracks}“, ${await trackBars()} bar)`);
// 3 · a saved tour opened from Meine Touren while a plan from a GPX is open: the old track goes
await page.click('#menuPlans'); await page.waitForSelector('dialog.plans[open] #planList', { timeout: 10_000 });
await page.evaluate(() => [...document.querySelectorAll('#planList li[data-id]:not([data-zuletzt])')].find((l) => l.querySelector('.name')?.textContent === 'First walk')?.querySelector('.open')?.click());
await answerReplace(page); // the file's plan, never saved: Verwerfen
pts = await planFrom([46.687, 11.235]);
const now = await page.evaluate(() => window.__gpx.shown?.name ?? null);
check(await trackBars() <= 1 && now !== 'Second half', `opening a saved tour: the open plan's track leaves the map (track now „${now}“)`);
// 4 · a track from the phone shown (My routes, not made a plan yet), then a file imported: one track, the file's
await page.click('#newPlan'); await page.waitForTimeout(800);
await page.evaluate((t) => window.__gpx.showGpx(t, 'From the phone'), fs.readFileSync(first, 'utf8'));
await page.waitForSelector('#planFromTrack', { timeout: 30_000 });
await importGpx(second);
pts = await planFrom(secondStart);
const shownNow = await page.evaluate(() => window.__gpx.shown?.name ?? null);
const panels = await page.locator('#trackPanel').count();
check(pts.length >= 2 && await trackBars() === 1 && panels === 0 && shownNow === 'Second half',
  `a phone track shown, then a file imported: only the file's track and plan (track „${shownNow}“, ${await trackBars()} bar, ${panels} panel)`);

await browser.close();
server.close();
if (fails.length) { console.log(`FAILED: ${fails.length}`); process.exit(1); }
console.log('all ok');
