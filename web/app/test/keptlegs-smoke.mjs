// What is done stays (owner 2026-11-29 12:52): a 3-point plan whose second leg never finishes – the worker crashes (as
// out of memory in Firefox, client.ts crashForTest) or the user presses Abbrechen – keeps its first leg routed, only the
// second is dashed, with the not-routed line and „Berechnen“; the three points stay and the planner goes on (a fresh
// worker answers). ?slowRoute holds the router at every leg (worker.ts hold), so the second leg is still running.
// Firefox (no heap limit known – its crash is caught, not avoided). Needs E5_N50.rd5. Usage: node test/keptlegs-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { firefox } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
if (!fs.existsSync(path.join(segments, 'E5_N50.rd5'))) { console.log('skip: needs E5_N50.rd5 in ' + segments); process.exit(0); }
const { server, url } = await serve({ dist: process.env.DIST ?? path.resolve(here, '../dist'), segments });
const browser = await firefox.launch();
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
// Hilden → Düsseldorf → Wuppertal: two legs of ~12 and ~20 km
const PTS = [[51.168, 6.935], [51.225, 6.776], [51.256, 7.150]];

async function run(how) {
  const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
  let crashed = false; page.on('crash', () => { crashed = true; });
  if (process.env.DEBUG) page.on('console', (m) => { if (!/404/.test(m.text())) console.log('   ' + m.type() + ' ' + m.text().slice(0, 300)); });
  try {
    await page.goto(url + 'index.html?lang=en&slowRoute=8000');
    await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 90_000 });
    const code = await page.evaluate((p) => window.__engine.encode({ points: p, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }), PTS);
    await gotoLink(page, url + 'index.html?lang=en&slowRoute=8000&x=' + how + '#p=' + code);
    // the first leg is done (its report carried it): the second is held by the slow router now
    await page.waitForFunction(() => (window.__engine.keptLegs?.length ?? 0) > 0, null, { timeout: 90_000 }).catch(() => {});
    const keptBefore = await page.evaluate(() => window.__engine.keptLegs?.length ?? 0);
    check(keptBefore > 0, `${how}: the first leg's report brought it to the page (${keptBefore} leg(s) kept)`);
    if (how === 'crash') await page.evaluate(() => window.__engine.crashForTest());
    else await page.click('#waitwin .wwcancel', { timeout: 10_000 });
    // the not-routed line at once, then the plan from the kept legs (a fresh worker reads them)
    await page.waitForFunction(() => document.body.dataset.planning !== '1' && !!document.querySelector('#planAnyway') && !!window.__state.plan,
      null, { timeout: 60_000 }).catch(() => {});
    const s = await page.evaluate(() => ({ legs: window.__state.plan?.legs?.map((l) => l.straight) ?? null, pins: document.querySelectorAll('.pin').length,
      line: document.getElementById('notice')?.textContent ?? '', again: !!document.querySelector('#planAnyway') }));
    check(!crashed, `${how}: the tab lives`);
    check(s.pins === 3, `${how}: the three points stay (${s.pins})`);
    check(JSON.stringify(s.legs) === '[false,true]', `${how}: leg 1 routed, leg 2 dashed (${JSON.stringify(s.legs)})`);
    check(/Route not calculated/.test(s.line) && s.again, `${how}: the not-routed line with Calculate ("${s.line.trim()}")`);
    const alive = await page.evaluate(() => Promise.race([window.__engine.call('historyState').then(() => true, () => false), new Promise((r) => setTimeout(() => r(false), 30_000))]));
    check(alive === true, `${how}: a fresh worker answers`);
  } finally { await page.close(); }
}

try {
  await run('crash');
  await run('cancel');
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`${fails.length} FAILED`); process.exit(1); }
console.log('all ok');
