// Meine Touren fills in what the phone sent (Chriss 2026-12-13: „Warum sind die Bilder eigentlich immer leer?“ – a plan
// from the phone comes as its points only; its row had no picture and no numbers until it was opened once). Story: a
// hiker near Meran looks at the map, so the planner has the routing data there; two tours came from the phone – one near
// Meran, one in Hilden, far away. They open Meine Touren: the Meran tour gets its picture and its numbers by itself, one
// after the other, without being opened; the Hilden tour keeps its sign and nothing of Hilden is downloaded (no map is
// loaded unasked). Opening the Meran tour then routes nothing again and shows the very numbers the row showed.
// Two recorded tracks came from the phone as well: a track brings its line along, so both rows get the drawn line and
// their numbers at once – nothing is routed, nothing downloaded; a map picture (it loads the map there) only for the one
// near Meran, the one in Hilden keeps the drawn line, also after a reload. Opened, a track shows the row's very numbers.
// Usage: node test/quiet-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { segmentsDir, start, watchErrors } from './harness.mjs';

const segments = segmentsDir(process.argv[2]);
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log(`skip: no E10_N45.rd5 in ${segments}`); process.exit(0); }
const FAR_TILE = 'E5_N50.rd5'; // Hilden's routing data – it must never be asked for
const env = { SYNC: fakeD1() };
const { server, url, browser, check, fails, errors } = await start({ segments, sync: (r) => handleSync(r, env) });
const farAsked = [];

const ctx = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'de-DE' });
// automated browsers fill rows and make map pictures only when asked (plans.ts quietAllowed, routethumbs.ts)
await ctx.addInitScript(() => { window.__quietOn = true; window.__thumbsOn = true; });
const P = await ctx.newPage();
watchErrors(P, errors);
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
  // … and two recorded tracks (their whole line, with heights)
  const line = (la, lo, dLa, dLo) => [Array.from({ length: 60 }, (_, i) => [la + dLa * i, lo + dLo * i, 300 + (i < 30 ? i : 60 - i) * 5])];
  const trackNear = await s.saveTrack(line(46.6713, 11.1594, 0.0002, 0.001), [], 'HIKE', 2, 'Track Meran');
  const trackFar = await s.saveTrack(line(51.1695, 6.9393, 0.0003, 0.0004), [], 'HIKE', 2, 'Track Hilden');
  const k = window.__planStats.trackKey;
  return { trackNear: k(trackNear), trackFar: k(trackFar), near, far, keyNear: window.__planStats.planKey(near), keyFar: window.__planStats.planKey(far) };
});
const kept = (key) => P.evaluate((k) => JSON.parse(localStorage.getItem('onpath.planStats') ?? '{}')[k] ?? null, key);
check(!(await kept(codes.keyNear)) && !(await kept(codes.keyFar)), 'precondition: neither tour has numbers in this browser');
check(!(await kept(codes.trackNear)) && !(await kept(codes.trackFar)), 'precondition: neither track has numbers in this browser');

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

// 2b. the tracks: line and numbers from the track itself; the map picture only where the page has the data already
const tNear = await rowOf('Track Meran'), tFar = await rowOf('Track Hilden');
check(tNear && tNear.line && tNear.stats && !tNear.kind, `the Meran track: its line and numbers (${JSON.stringify(tNear)})`);
check(tFar && tFar.line && tFar.stats && !tFar.kind, `the far track: its line and numbers too (${JSON.stringify(tFar)})`);
const tKept = await kept(codes.trackFar);
check(!!tKept && tKept.m > 2000 && tKept.up > 100, `the far track: km and climb kept (${JSON.stringify(tKept)})`);
const thumbIs = (name, want, ms) => P.waitForFunction(([n, w]) => [...document.querySelectorAll('#planList li[data-id]')]
  .find((l) => l.querySelector('.name')?.textContent === n)?.dataset.thumb === w, [name, want], { timeout: ms }).then(() => true, () => false);
check(await thumbIs('Track Meran', 'map', 120_000), 'the Meran track: its map picture follows');
await P.waitForTimeout(1000); // stays off: no map picture of the far one comes late
check((await rowOf('Track Hilden'))?.thumb !== 'map', 'the far track keeps the drawn line: no map loaded unasked');
check(farAsked.length === 0, `the far track: no routing data asked for (${farAsked.length} requests)`);

// 2c. numbers kept before 2026-12-28 say the router's metres (a little more than the line, on which the opened plan counts):
// worked out again quietly where the data is here – the length only, the rest of the row stays
{
  const now = await kept(codes.keyNear);
  // „Geplant ändert sich nur beim Speichern“ (captain 2026-12-28): the whole ledger – what is saved here and goes to the phone, with
  // its times – and the tour's own code and time stay as they were
  const saved = () => P.evaluate(async () => { const s = window.__sync, p = (await s.list()).find((x) => x.title === 'Ifinger Steig');
    return { ledger: await s.store.get(`fach:${s.dir.open}:ledger`), code: p.plan, at: p.updatedAt ?? null, tour: JSON.stringify(p) }; });
  const savedBefore = await saved();
  await P.keyboard.press('Escape');
  await P.waitForSelector('dialog.plans[open]', { state: 'detached', timeout: 10_000 }).catch(() => {});
  await P.evaluate((k) => { const all = JSON.parse(localStorage.getItem('onpath.planStats')); all[k].m *= 1.05; delete all[k].ln; localStorage.setItem('onpath.planStats', JSON.stringify(all)); }, codes.keyNear);
  await P.click('#menuPlans');
  await P.waitForSelector('dialog.plans[open] #planList li[data-id]', { timeout: 60_000 });
  await P.waitForFunction(([k, m]) => Math.abs(JSON.parse(localStorage.getItem('onpath.planStats'))[k].m - m) < 0.5, [codes.keyNear, now.m], { timeout: 60_000 }).catch(() => {});
  await P.waitForTimeout(500);
  const after = await kept(codes.keyNear), row = await rowOf('Ifinger Steig');
  check(Math.abs(after.m - now.m) < 0.5 && after.up === now.up && after.s === now.s && row.stats === near.stats, `an old length is put right in the list (${JSON.stringify(after)}, "${row.stats}" / "${near.stats}")`);
  await P.waitForFunction(() => document.getElementById('planList')?.dataset.quiet === 'done', null, { timeout: 60_000 }).catch(() => {});
  const savedAfter = await saved();
  check(!!savedBefore.ledger && savedBefore.at != null && JSON.stringify(savedBefore) === JSON.stringify(savedAfter),
    `the saved plan and its time stay as they were, nothing new for the phone (${savedBefore.at} / ${savedAfter.at}, ledger ${savedBefore.ledger?.length} / ${savedAfter.ledger?.length} characters)`);
}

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

// 4. the far track after a reload: still the drawn line and the numbers; opened it shows the same numbers, and now –
// asked for – its map picture may come
await P.reload();
await P.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
await P.click('#menuPlans');
await P.waitForSelector('dialog.plans[open] #planList li[data-id]', { timeout: 60_000 });
await P.waitForFunction(() => document.getElementById('planList')?.dataset.quiet === 'done', null, { timeout: 60_000 }).catch(() => {});
const again = await rowOf('Track Hilden');
check(again && again.line && again.stats && again.thumb !== 'map', `after a reload: the drawn line, no map loaded (${JSON.stringify(again)})`);
await P.click('#planList li[data-id]:has(.name:text-is("Track Hilden")) .open');
await P.waitForSelector('#trackPanel', { timeout: 60_000 });
await P.waitForTimeout(300);
const tOpened = await kept(codes.trackFar);
check(same(tKept, tOpened), `the far track's numbers = the opened track's (${JSON.stringify(tKept)} / ${JSON.stringify(tOpened)})`);

// no map cell store here: its 404s are expected (as routes-smoke); the page's own errors are not
const real = errors.filter((e) => !/status of (404|409|410|429|507)/.test(e) && !/ERR_INTERNET_DISCONNECTED|Failed to fetch/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
check(!real.length, 'no page errors' + (real.length ? ': ' + real.slice(0, 3).join(' | ') : ''));
await browser.close();
server.close();
console.log(fails.length ? `${fails.length} FAILED` : 'all ok');
process.exit(fails.length ? 1 : 0);
