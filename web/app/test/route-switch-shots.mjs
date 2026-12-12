// design/route-switch pictures (prototype, not a test): variant A (?rsv=a) and B (?rsv=b), 1440 and phone, nur Route / Route + Track
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { replacing } from './replaceask.mjs';
const here = path.dirname(fileURLToPath(import.meta.url));
const [segments, dataDir, out, lang = 'de'] = process.argv.slice(2).map((x, i) => i < 3 ? path.resolve(x) : x);
fs.mkdirSync(out, { recursive: true });
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const planned = (page) => page.waitForFunction(() => !!window.__under && !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1', null, { timeout: 180_000 })
  .then(() => page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 })).catch(() => {});
for (const v of ['a', 'b']) for (const [name, viewport] of [['1440', { width: 1440, height: 900 }], ['handy', { width: 412, height: 839 }]]) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-GB', hasTouch: name === 'handy', isMobile: name === 'handy' });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => console.log('pageerror ' + e));
  await page.goto(url + `index.html?lang=${lang}&rsv=${v}`);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const shot = async (n) => { await page.waitForTimeout(2500); await page.screenshot({ path: path.join(out, `schalter-${v}-${n}-${name}-${lang}.png`) }); console.log(v, n, name); };
  let importBtn = '#importGpx';
  if (await page.isVisible('#menuBtn')) { await page.click('#menuBtn'); importBtn = '#menuImportGpx'; }
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click(importBtn)]);
  await replacing(page, () => chooser.setFiles(gpx));
  await planned(page);
  await shot('2-route-und-track');
  await page.click('#closeTrack');
  await page.waitForFunction(() => document.getElementById('gpxField')?.classList.contains('notrack'), null, { timeout: 10_000 }).catch(() => console.log('no notrack field'));
  await shot('1-nur-route');
  await page.click('#toggleRoute');
  await shot('3-route-aus');
  await ctx.close();
}
await browser.close(); server.close();
