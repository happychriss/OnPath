// design/route-switch-2 pictures (prototype, not a test): ?rsv=a (Karteninhalt), b (sheet), c (eye), at 1440, 1024 and phone,
// Route + GPX-Track, then only the route. Usage: node test/route-switch-shots.mjs <segments> <mapStore> <outDir> [lang]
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
const planned = (page) => page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1', null, { timeout: 180_000 })
  .then(() => page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 })).catch(() => {});
const sizes = [['1440', { width: 1440, height: 900 }], ['1024', { width: 1024, height: 768 }], ['handy', { width: 412, height: 839 }]];
for (const v of (process.env.RSV ?? 'abc').split('')) for (const [name, viewport] of sizes) {
  const phone = name === 'handy';
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-GB', hasTouch: phone, isMobile: phone });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log('pageerror ' + e));
  await page.goto(url + `index.html?lang=${lang}&rsv=${v}`);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const shot = async (n) => {
    if (v === 'a') { await page.click('#mapContent'); await page.waitForSelector('dialog.mapcontent[open] #mcRoute', { timeout: 10_000 }).catch(() => console.log('no #mcRoute')); }
    await page.waitForTimeout(2500);
    await page.screenshot({ path: path.join(out, `schalter2-${v}-${n}-${name}-${lang}.png`) }); console.log(v, n, name);
    if (v === 'a') { await page.keyboard.press('Escape'); await page.waitForTimeout(500); }
  };
  let importBtn = '#importGpx';
  if (await page.isVisible('#menuBtn')) { await page.click('#menuBtn'); importBtn = '#menuImportGpx'; }
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click(importBtn)]);
  await replacing(page, () => chooser.setFiles(gpx));
  await planned(page);
  await page.evaluate(() => window.__rsv.routeUi());
  await shot('2-route-und-gpx');
  await page.click('#closeTrack');
  await page.waitForTimeout(800);
  await page.evaluate(() => window.__rsv.routeUi());
  await shot('1-nur-route');
  if (v === 'c') { await page.evaluate(() => window.__rsv.setRouteOn(false)); await shot('3-route-aus'); }
  await ctx.close();
}
await browser.close(); server.close();
