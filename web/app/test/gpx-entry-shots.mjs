// Pictures of the one-way-in GPX import (gpximport.ts) for the owner to look at – no checks. German, 1440×900 and phone
// width, deviceScaleFactor 2: (1) Neu ▾ open, (2) the plan over the dark grey track with the line how much it follows,
// (3) a track with a stretch across country (no way there): the plan takes the ways, the track's stretch in the GPX colour,
// zoomed to it, (4) the track hidden.
// Usage: node test/gpx-entry-shots.mjs [segmentsDir] [mapStoreDir] [outDir]  → outDir/gpx-einstieg-*.png
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { replacing } from './replaceask.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const dataDir = path.resolve(process.argv[3] ?? '/home/user/build/cell/store');
const out = path.resolve(process.argv[4] ?? 'shots');
fs.mkdirSync(out, { recursive: true });
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });

/** The fixture's track with its middle third pushed sideways by up to ~250 m (a smooth bulge): across country, no way. */
function bulged() {
  const text = fs.readFileSync(gpx, 'utf8');
  const pts = [...text.matchAll(/<trkpt lat="([\d.-]+)" lon="([\d.-]+)"/g)];
  const n = pts.length, a = Math.floor(n / 3), b = Math.floor((2 * n) / 3);
  let i = 0;
  return text.replace(/<trkpt lat="([\d.-]+)" lon="([\d.-]+)"/g, (m, la, lo) => {
    const k = i++; if (k <= a || k >= b) return m;
    const f = Math.sin((Math.PI * (k - a)) / (b - a)); // 0 → 1 → 0
    return `<trkpt lat="${(+la + 0.0022 * f).toFixed(6)}" lon="${(+lo - 0.0015 * f).toFixed(6)}"`;
  }).replace(/<name>[^<]*<\/name>/, '<name>Querfeldein</name>');
}
const planned = (page) => page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1', null, { timeout: 180_000 })
  .then(() => page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 })).catch(() => {});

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
  await replacing(page, () => chooser.setFiles(gpx));
  await planned(page);
  await shot('2-plan-ueber-track');
  // the same hike with its middle third pushed ~250 m sideways (across country): a real deviation
  await page.click('#closeTrack');
  await replacing(page, () => page.evaluate(async (text) => { window.__under = null; await window.__gpx.importFile(new File([text], 'querfeldein.gpx', { type: 'application/gpx+xml' })); }, bulged()));
  await planned(page);
  await page.evaluate(() => { const f = window.__map.getSource('gpx-track').serialize().data.features.filter((x) => x.properties.c === 'dev');
    const c = f.flatMap((x) => x.geometry.coordinates); if (!c.length) return;
    const lo = c.map((p) => p[0]), la = c.map((p) => p[1]);
    window.__map.fitBounds([[Math.min(...lo), Math.min(...la)], [Math.max(...lo), Math.max(...la)]], { padding: Math.min(160, innerWidth / 5), maxZoom: 16, duration: 0 }); });
  await shot('3-abweichung');
  await page.click('#toggleTrack');
  await shot('4-track-ausgeblendet');
  await ctx.close();
}
await browser.close(); server.close();
