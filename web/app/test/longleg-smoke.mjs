// The planner just starts what it can route (owner 2026-11-29 12:32, „dann soll er anfangen zu planen, wenn das technisch
// möglich ist … Zeit abschätzen, Abbrechenbalken, Punkt“). In Firefox – no navigator.deviceMemory, which the page counted
// as 4 GB = 340 km a leg and refused Hilden → München – a normal two-point tour Hilden → München (474 km straight) opens
// with no question and no refusal: the wait window with [Abbrechen] comes, Abbrechen stops it and the points stay.
// A leg beyond the fixed upper limit (WebApi.BROWSER_CAP_KM, 1500 km straight) is still refused with only OK.
// Needs E5_N50.rd5 (Hilden) in the segments folder, else skipped. Usage: node test/longleg-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { firefox } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
if (!fs.existsSync(path.join(segments, 'E5_N50.rd5'))) {
  console.log('skip: needs E5_N50.rd5 in ' + segments);
  process.exit(0);
}
const { server, url } = await serve({ dist: process.env.DIST ?? path.resolve(here, '../dist'), segments });
const browser = await firefox.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

try {
  await page.goto(url + 'index.html?lang=en');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 90_000 });
  check(await page.evaluate(() => navigator.deviceMemory === undefined), 'Firefox: no navigator.deviceMemory');
  const code = (points) => page.evaluate((p) => window.__engine.encode({ points: p, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }), points);

  // 1. Hilden → München: no question, no refusal – the run starts (the wait window with Abbrechen)
  await gotoLink(page, url + 'index.html?lang=en&x=1#p=' + await code([[51.168, 6.935], [48.137, 11.575]]));
  const first = await page.waitForSelector('dialog.longroute, #waitwin .wwcancel', { state: 'attached', timeout: 90_000 })
    .then((e) => e.evaluate((n) => (n.closest('dialog') ? 'dialog: ' + n.textContent.replace(/\s+/g, ' ').trim() : 'wait')), () => 'nothing');
  check(first === 'wait', `Hilden → München starts at once – no question, no refusal (${first})`);
  if (first === 'wait') {
    await page.waitForTimeout(1500); // stays off: no question while it runs
    check(!(await page.$('dialog.longroute')), 'still no question while it runs');
    await page.click('#waitwin .wwcancel', { timeout: 5_000 });
    await page.waitForFunction(() => document.body.dataset.planning !== '1' && !document.querySelector('#waitwin'), null, { timeout: 15_000 }).catch(() => {});
    check(await page.evaluate(() => document.body.dataset.planning !== '1'), 'Abbrechen stops the run');
    check(await page.locator('.pin').count() === 2, 'Abbrechen: both points stay');
  }

  // 2. beyond the measured limit (1549 km straight): refused as before – only OK, which takes the point back
  await gotoLink(page, url + 'index.html?lang=en&x=2#p=' + await code([[46.67, 11.16], [60.60, 11.16]]));
  await page.waitForSelector('dialog.longroute[open]', { timeout: 30_000 }).catch(() => {});
  const q = ((await page.textContent('dialog.longroute').catch(() => '')) ?? '').replace(/\s+/g, ' ').trim();
  check(/Route too long to calculate/.test(q) && !(await page.$('#lrPlan')), `beyond 1500 km straight: refused, only OK ("${q}")`);
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`${fails.length} FAILED`); process.exit(1); }
console.log('all ok');
