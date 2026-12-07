// Pictures of the one-way-in GPX import (gpximport.ts) for the owner to look at – no checks. German, 1440×900 and phone
// width, deviceScaleFactor 2: (1) Neu ▾ open, (2) the plan over the dark grey track with the line how much it follows,
// (3) a plan away from the track (the track there in the GPX colour, "An 1 Stelle …"), (4) the track hidden.
// Usage: node test/gpx-entry-shots.mjs [segmentsDir] [mapStoreDir] [outDir]  → outDir/gpx-einstieg-*.png
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const dataDir = path.resolve(process.argv[3] ?? '/home/user/build/cell/store');
const out = path.resolve(process.argv[4] ?? 'shots');
fs.mkdirSync(out, { recursive: true });
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });

for (const [name, viewport] of [['desktop', { width: 1440, height: 900 }], ['phone', { width: 412, height: 839 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2, locale: 'de-DE' });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log('pageerror ' + e));
  await page.goto(url + 'index.html?lang=de');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const shot = async (n) => { await page.waitForTimeout(1500); await page.screenshot({ path: path.join(out, `gpx-einstieg-${n}-${name}.png`) }); console.log(n, name); };
  let importBtn = '#newImportGpx';
  if (await page.isVisible('#menuBtn')) { await page.click('#menuBtn'); importBtn = '#menuImportGpx'; } else await page.click('#newMore');
  await shot('1-neu-menue');
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click(importBtn)]);
  await chooser.setFiles(gpx);
  await page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1', null, { timeout: 180_000 }).catch(() => {});
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {});
  await shot('2-plan-ueber-track');
  await page.evaluate(() => { const l = window.__state.plan.legs.flatMap((x) => x.points); const m = l[Math.floor(l.length / 2)];
    window.__gpx.planShown({ legs: [{ straight: false, points: l.slice(0, Math.floor(l.length / 3)) }, { straight: true, points: [l[Math.floor(l.length / 3)], [m[0] + 0.003, m[1] + 0.004]] }, { straight: false, points: l.slice(Math.floor((2 * l.length) / 3)) }] }); });
  await shot('3-abweichung');
  await page.evaluate(() => window.__gpx.planShown(window.__state.plan));
  await page.click('#toggleTrack');
  await shot('4-track-ausgeblendet');
  await ctx.close();
}
await browser.close(); server.close();
