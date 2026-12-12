// Too little memory never kills the tab (owner / captain 2026-11-29): Chromium with its JS heap held at 350 MB (the engine
// worker gets the same limit) – Hilden → München needs ~500 MB of a jsHeapSizeLimit (heapfit.ts, measured: the tab died at 468 MB = this flag). The plan is
// refused before its download with the app's „Route too long to calculate“ / only OK – the tab lives, a short plan still
// routes. Before the check this crashed the whole tab within 13 s. Needs E5_N50.rd5. Usage: node test/lowmem-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
if (!fs.existsSync(path.join(segments, 'E5_N50.rd5'))) { console.log('skip: needs E5_N50.rd5 in ' + segments); process.exit(0); }
const { server, url } = await serve({ dist: process.env.DIST ?? path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--js-flags=--max-old-space-size=350'] });
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
let crashed = false; page.on('crash', () => { crashed = true; });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const code = (p) => page.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }), p);

try {
  await page.goto(url + 'index.html?lang=en');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 90_000 });
  const limit = await page.evaluate(() => Math.round(performance.memory.jsHeapSizeLimit / 1048576));
  check(limit > 0 && limit < 500, `Chromium tells its heap limit: ${limit} MB`);
  await gotoLink(page, url + 'index.html?lang=en&x=1#p=' + await code([[51.168, 6.935], [48.137, 11.575]]));
  await page.waitForSelector('dialog.longroute[open]', { timeout: 90_000 }).catch(() => {});
  await page.waitForTimeout(1000); // stays off: the tab does not crash
  const q = crashed ? 'CRASHED' : ((await page.textContent('dialog.longroute').catch(() => '')) ?? '').replace(/\s+/g, ' ').trim();
  check(!crashed, 'Hilden → München with a 350 MB heap: the tab lives');
  check(/Route too long to calculate/.test(q) && !(await page.$('#lrPlan').catch(() => null)), `refused with the app's words, only OK ("${q}")`);
  if (!crashed) {
    await page.click('#lrCancel').catch(() => {});
    await gotoLink(page, url + 'index.html?lang=en&x=2#p=' + await code([[51.168, 6.935], [51.25, 7.10]]));
    const routed = await page.waitForFunction(() => !!document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 90_000 })
      .then(() => true, () => false);
    check(routed && !crashed, 'a short plan (19 km) still routes with the same heap');
  }
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`${fails.length} FAILED`); process.exit(1); }
console.log('all ok');
