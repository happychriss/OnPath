// design/route-switch-2 eye pictures (prototype, not a test): ?rsv=c1 (tap = on/off, with GPX a small menu) and c2 (hold
// as today + a one-time hint at the eye, the GPX track its own eye in its row) – phone first, then 1440.
// Usage: node test/eye-shots.mjs <segments> <mapStore> <outDir> [lang]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { replacing } from './replaceask.mjs';
const here = path.dirname(fileURLToPath(import.meta.url));
const [segments, dataDir, out] = process.argv.slice(2, 5).map((x) => path.resolve(x));
const lang = process.argv[5] ?? 'de';
fs.mkdirSync(out, { recursive: true });
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
for (const v of ['c1', 'c2']) for (const [name, viewport] of [['handy', { width: 412, height: 839 }], ['1440', { width: 1440, height: 900 }]]) {
  const phone = name === 'handy';
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-GB', hasTouch: phone, isMobile: phone });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log('pageerror ' + e));
  await page.goto(url + `index.html?lang=${lang}&rsv=${v}`);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const shot = async (n) => { await page.waitForTimeout(2000); await page.screenshot({ path: path.join(out, `auge-${v}-${n}-${name}-${lang}.png`) }); console.log(v, n, name); };
  let importBtn = '#importGpx';
  if (await page.isVisible('#menuBtn')) { await page.click('#menuBtn'); importBtn = '#menuImportGpx'; }
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click(importBtn)]);
  await replacing(page, () => chooser.setFiles(gpx));
  await page.waitForFunction(() => !!window.__under && document.body.dataset.planning !== '1', null, { timeout: 180_000 }).catch(() => {});
  await page.waitForFunction(() => !document.querySelector('.waitveil') && !document.getElementById('waitwin') && window.__map?.areTilesLoaded() !== false, null, { timeout: 120_000 }).catch(() => console.log('still waiting'));
  await page.evaluate(() => document.getElementById('eyeHint')?.remove());
  await page.evaluate(() => window.__rsv.routeUi());
  if (v === 'c1') { await page.evaluate(() => window.__rsv.eyeMenu()); await shot('3-gpx-menue'); await page.evaluate(() => window.__rsv.eyeMenu()); }
  else await shot('3-gpx-eigenes-auge');
  await page.click('#closeTrack');
  await page.waitForTimeout(800);
  if (v === 'c2') await page.evaluate(() => { try { localStorage.removeItem('onpath.eyeHint'); } catch {} window.__rsv.routeUi(); });
  else await page.evaluate(() => window.__rsv.routeUi());
  await shot(v === 'c2' ? '1-nur-route-hinweis' : '1-nur-route');
  if (v === 'c1') { await page.evaluate(() => window.__rsv.setRouteOn(false)); await shot('2-route-aus'); }
  await ctx.close();
}
await browser.close(); server.close();
