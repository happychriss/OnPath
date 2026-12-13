// Meine Touren fills in what the phone sent (Chriss 2026-12-13: „Warum sind die Bilder eigentlich immer leer?“ – a plan
// from the phone comes as its points only; its row had no picture and no numbers until it was opened once). Story: a
// hiker near Meran looks at the map, so the planner has the routing data there; two tours came from the phone – one near
// Meran, one in Hilden, far away. They open Meine Touren: the Meran tour gets its picture and its numbers by itself, one
// after the other, without being opened; the Hilden tour keeps its sign and nothing of Hilden is downloaded (no map is
// loaded unasked). Opening the Meran tour then routes nothing again and shows the very numbers the row showed.
// Usage: node test/quiet-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log(`skip: no E10_N45.rd5 in ${segments}`); process.exit(0); }
const FAR_TILE = 'E5_N50.rd5'; // Hilden's routing data – it must never be asked for
const env = { SYNC: fakeD1() };
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, sync: (r) => handleSync(r, env) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const errors = [];
const farAsked = [];

const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE' });
// automated browsers fill rows and make map pictures only when asked (plans.ts quietAllowed, routethumbs.ts)
await ctx.addInitScript(() => { window.__quietOn = true; window.__thumbsOn = true; });
const P = await ctx.newPage();
P.on('pageerror', (e) => errors.push(String(e)));
P.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
P.on('request', (r) => { if (r.url().includes(FAR_TILE)) farAsked.push(r.url()); });
await P.goto(url + 'index.html?at=11.16,46.67,12');
await P.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
await P.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });

// the routing data around the map view, as the page fetches it while the user looks at the map (main.ts prefetchView)
await P.evaluate(() => window.__engine.prefetch(46.677, 11.19));

// two tours as the phone sends them: the plan code only – no line, no numbers in this browser
const codes = await P.evaluate(async () => {
  const e = window.__engine, s = window.__sync;
  const enc = (points, sac) => e.encode({ points, activity: 'HIKE', sac, pinned: [], names: {}, title: null });
  const near = await enc([[46.6713, 11.1594], [46.6826, 11.2186]], 4);
  const far = await enc([[51.1695, 6.9393], [51.1602, 6.9601]], 2);
  await s.save(far, 'Hilden'); await new Promise((r) => setTimeout(r, 20));
  await s.save(near, 'Ifinger Steig');
  return { near, far, keyNear: window.__planStats.planKey(near), keyFar: window.__planStats.planKey(far) };
});
const kept = (key) => P.evaluate((k) => JSON.parse(localStorage.getItem('onpath.planStats') ?? '{}')[k] ?? null, key);
check(!(await kept(codes.keyNear)) && !(await kept(codes.keyFar)), 'precondition: neither tour has numbers in this browser');

const rowOf = (name) => P.evaluate((n) => {
  const li = [...document.querySelectorAll('#planList li[data-id]')].find((l) => l.querySelector('.name')?.textContent === n);
  if (!li) return null;
  return { stats: li.querySelector('.stats')?.textContent.replace(/ /g, ' ') ?? null, thumb: li.dataset.thumb ?? null,
    kind: !!li.querySelector('.tileface .kindic'), line: !!li.querySelector('.tileface svg.routeshape, .tileface img.thumb') };
}, name);

// 1. Meine Touren: the Meran tour gets its line and numbers by itself, without being opened
await P.click('#menuPlans');
await P.waitForSelector('dialog.plans[open] #planList li[data-id]', { timeout: 60_000 });
const filled = await P.waitForFunction(() => {
  const li = [...document.querySelectorAll('#planList li[data-id]')].find((l) => l.querySelector('.name')?.textContent === 'Ifinger Steig');
  return !!li?.querySelector('.stats') && !!li.querySelector('.tileface svg.routeshape, .tileface img.thumb');
}, null, { timeout: 180_000 }).then(() => true, () => false);
let near = await rowOf('Ifinger Steig');
check(filled && near.stats && !near.kind, `the Meran tour: its line and numbers without being opened (${JSON.stringify(near)})`);
const pic = await P.waitForFunction(() => [...document.querySelectorAll('#planList li[data-id]')]
  .find((l) => l.querySelector('.name')?.textContent === 'Ifinger Steig')?.dataset.thumb === 'map', null, { timeout: 120_000 }).then(() => true, () => false);
check(pic, 'the Meran tour: its map picture follows');

// 2. the Hilden tour: its routing data is not in the page – it keeps its sign, nothing is downloaded for it
await P.waitForFunction(() => document.getElementById('planList')?.dataset.quiet === 'done', null, { timeout: 60_000 }).catch(() => {});
const far = await rowOf('Hilden');
check(far && far.kind && !far.stats && !far.line, `the far tour keeps the sign, no numbers (${JSON.stringify(far)})`);
check(!(await kept(codes.keyFar)), 'the far tour: no numbers kept');
check(farAsked.length === 0, `nothing of the far tour's routing data was asked for (${farAsked.length} requests)`);

// 3. opened: nothing is routed again, and the numbers are the very ones the row showed
const quiet = await kept(codes.keyNear);
await P.click('#planList li[data-id]:has(.name:text-is("Ifinger Steig")) .open');
await P.waitForFunction(() => window.__engine?.lastPlanStats?.legs && document.querySelector('#summary .big'), null, { timeout: 180_000 });
const legs = await P.evaluate(() => window.__engine.lastPlanStats.legs);
check(legs.routed === 0, `opened: no leg routed again (${JSON.stringify(legs)})`);
const opened = await P.waitForFunction((k) => {
  const v = JSON.parse(localStorage.getItem('onpath.planStats') ?? '{}')[k];
  return v ?? null;
}, codes.keyNear, { timeout: 30_000 }).then((h) => h.jsonValue(), () => null);
const same = (a, b) => !!a && !!b && a.m === b.m && a.up === b.up && a.down === b.down && a.s === b.s && a.lv === b.lv;
check(same(quiet, opened), `the row's numbers = the opened plan's (${JSON.stringify(quiet)} / ${JSON.stringify(opened)})`);

// no map cell store here: its 404s are expected (as routes-smoke); the page's own errors are not
const real = errors.filter((e) => !/status of (404|409|410|429|507)/.test(e) && !/ERR_INTERNET_DISCONNECTED|Failed to fetch/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
check(!real.length, 'no page errors' + (real.length ? ': ' + real.slice(0, 3).join(' | ') : ''));
await browser.close();
server.close();
console.log(fails.length ? `${fails.length} FAILED` : 'all ok');
process.exit(fails.length ? 1 : 0);
