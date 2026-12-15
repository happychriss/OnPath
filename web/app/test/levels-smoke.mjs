// Hiking at T1 and a point on a T2 path (Chriss 2026-12-11 08:54, H6 in the onboarding scenarios): a tour opened at T1
// keeps to T1 ways; a click on a T2 path as a stop: the route goes round the T2 piece and the red line says so – „② erst
// ab T2 erreichbar“ when T1 cannot reach the point, „② macht X km Umweg – mit Wandern T2 kürzer“ when T1 reaches it only
// the long way (this path); saved and opened again it is the same; the level set to T2 takes the path, the
// red line goes and the plan counts as changed (unsaved). Real clicks, Meran (the rd5 in CI's cache): Vellau, a path the
// route takes at T2 only (found from the data: T2's line runs up to ~270 m beside T1's there, 2026-12-11).
// Usage: node test/levels-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitTrue } from './waittrue.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log('skip: needs E10_N45.rd5 in ' + segments); process.exit(0); }
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
/** Closer than this to the routed line = reached (the router's snapping stays well below). */
const ON_M = 30;
const A = [46.6870, 11.1760], Z = [46.6980, 11.1870]; // Vellau → up the slope
const T2_PATH = [46.689963, 11.177083]; // on the path T2's route takes, ~270 m from T1's line

const page = await (await browser.newContext({ viewport: { width: 1400, height: 900 }, locale: 'de-DE' })).newPage();
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
await page.route('**/near', (r) => r.fulfill({ status: 204 }));
await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });

/** The plan as it stands once worked out: points, each one's metres to the line, the gaps, the red line, saved or not. */
const look = async (points) => {
  await page.waitForFunction((n) => document.body.dataset.engine === 'ready' && document.body.dataset.planning !== '1'
    && window.__state?.plan && window.__state.points.length === n, points, { timeout: 240_000 });
  await page.waitForTimeout(1500);
  return page.evaluate(async () => {
    const s = window.__state, line = s.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo]));
    const m = (a, b) => { const k = Math.PI / 180; return Math.hypot((b[1] - a[1]) * k * Math.cos(((a[0] + b[0]) / 2) * k), (b[0] - a[0]) * k) * 6371000; };
    const toLine = (q) => { let best = Infinity; for (let i = 1; i < line.length; i++) { const a = line[i - 1], b = line[i];
      for (let t = 0; t <= 1; t += 0.05) best = Math.min(best, m(q, [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t])); } return Math.round(best); };
    const pts = s.points.map((q) => [q.lat ?? q[0], q.lng ?? q.lon ?? q[1]]);
    const n = document.getElementById('notice');
    return { sac: s.sac, points: pts, off: pts.map(toLine), gaps: s.plan.gaps.gaps.map((g) => g.index), straight: s.plan.legs.some((l) => l.straight),
      red: n && !n.hidden ? n.textContent.trim() : '', unsaved: await window.__replaceAsks(), savedId: s.savedId ?? null };
  });
};
/** The red line names point ② and that T2 reaches it (the reach probe may come a moment after the route). */
const saysT2 = () => waitTrue(page, () => { const n = document.getElementById('notice'); return !!n && !n.hidden && /②/.test(n.textContent) && /T2/.test(n.textContent); },
  null, 60_000).then(() => true, () => false);

// a tour at T1, opened as a link
const code = await page.evaluate(([a, z]) => window.__engine.encode({ points: [a, z], activity: 'HIKE', sac: 1, pinned: [], names: {}, title: null }), [A, Z]);
await page.goto(url + 'index.html#p=' + code);
const t1 = await look(2);
check(t1.sac === 1 && !t1.straight && !t1.red, `set-up: Wandern T1, the tour routed, no red line (${JSON.stringify(t1)})`);
const away = await page.evaluate(([la, lo]) => {
  const line = window.__state.plan.legs.flatMap((l) => l.points); const k = Math.PI / 180;
  return Math.round(Math.min(...line.map(([a, o]) => Math.hypot((o - lo) * k * Math.cos(la * k), (a - la) * k) * 6371000)));
}, T2_PATH);
check(away > 150, `set-up: the T2 path lies off T1's route (${away} m)`);

// a real click on the T2 path: a stop between start and goal
await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la], zoom: 15 }), T2_PATH);
await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {});
const xy = await page.evaluate(([la, lo]) => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([lo, la]); return [r.left + q.x, r.top + q.y]; }, T2_PATH);
await page.mouse.click(xy[0], xy[1]);
// a click near the route may ask where the point goes (the app's hold menu): as a stop on the way
const asked = await page.waitForSelector('.holdaddpopup button', { timeout: 4_000 }).then(() => true, () => false);
if (asked) {
  const rows = await page.$$eval('.holdaddpopup button', (b) => b.map((x) => x.textContent.trim()));
  const i = rows.findIndex((r) => /Zwischen|Stopp|einfügen/i.test(r));
  await page.locator('.holdaddpopup button').nth(Math.max(i, 0)).click();
}
const v1 = await look(3);
const said = await saysT2();
const red1 = (await look(3)).red;
const km1 = await page.evaluate(() => window.__state.plan.distanceM);
check(v1.points.length === 3, `T1: the click is a stop between start and goal (${JSON.stringify(v1.points)})`);
check(said, `T1: the red line says ② and T2 – the route goes round the T2 piece („${red1}“, ${Math.round(km1)} m)`);

// saved, opened again: the same
await page.click('#menuSavePlan');
await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
await page.fill('#saveTitle', 'T1 mit T2-Weg'); await page.click('#saveOk');
await waitTrue(page, async () => !!window.__state.savedId && !(await window.__replaceAsks()), null, 15_000).catch(() => {}); // __replaceAsks asks afresh (a promise)
const s1 = await look(3);
check(!!s1.savedId && !s1.unsaved, `saved (${JSON.stringify({ id: s1.savedId, unsaved: s1.unsaved })})`);
await page.reload();
const r1 = await look(3);
await saysT2();
const r1b = await look(3);
// the plan code keeps 5 decimals (~1 m): the points as stored
const r6 = (p) => JSON.stringify(p.map((q) => q.map((v) => Math.round(v * 1e5))));
check(r6(r1.points) === r6(v1.points) && r1b.savedId === s1.savedId && !r1b.unsaved,
  `opened again: the same points, saved as it is (${r6(r1.points)} / before ${r6(v1.points)}, ${JSON.stringify({ id: r1b.savedId, unsaved: r1b.unsaved })})`);
check(r1b.red === red1, `opened again: the same red line („${r1b.red}“ / before „${red1}“)`);

// the level to T2: the path is taken, the red line goes, the plan counts as changed
await page.click('#activityChip');
await page.click('#activityMenu [data-group=hike]');
await page.click('#activityMenu [data-sac="2"]');
await waitTrue(page, () => window.__state.sac === 2, null, 10_000).catch(() => {});
await waitTrue(page, () => document.body.dataset.planning !== '1' && !window.__state.plan?.gaps?.gaps?.length, null, 120_000).catch(() => {});
await waitTrue(page, () => { const n = document.getElementById('notice'); return !n || n.hidden || !/②/.test(n.textContent); }, null, 60_000).catch(() => {});
const t2 = await look(3);
const km2 = await page.evaluate(() => window.__state.plan.distanceM);
check(t2.sac === 2 && t2.off[1] <= ON_M && !t2.gaps.length && !/②/.test(t2.red) && km2 < km1 - 500,
  `T2: the path is taken (${Math.round(km2)} m, was ${Math.round(km1)} m), the red line is gone (gaps ${JSON.stringify(t2.gaps)}, red „${t2.red}“)`);
check(t2.unsaved, 'T2: the plan counts as changed (Speichern asks again)');

// A point only T2 reaches (Vellau → Mutkopf → Leiteralm at T1, DetourHintJvmTest): the red line comes once, in its detour
// wording („Umweg … notwendig, ② erst ab Wandern T2 erreichbar“) – never „② erst ab T2 erreichbar“ first and then the
// other (the app since a92dc187b: the reach line waits for the detour check). Every text of the line is watched.
{
  const P = await (await browser.newContext({ viewport: { width: 1400, height: 900 }, locale: 'de-DE' })).newPage();
  await P.route('**/near', (r) => r.fulfill({ status: 204 }));
  await P.addInitScript(() => {
    window.__redSeen = [];
    const look = () => { const n = document.getElementById('notice'); const t = n && !n.hidden ? n.textContent.trim() : '';
      if (t && t !== window.__redSeen.at(-1)) window.__redSeen.push(t); };
    new MutationObserver(look).observe(document, { subtree: true, childList: true, characterData: true, attributes: true });
  });
  await P.goto(url + 'index.html');
  await P.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const summit = await P.evaluate(() => window.__engine.encode({ points: [[46.69560, 11.10935], [46.71077, 11.13787], [46.70605, 11.11125]],
    activity: 'HIKE', sac: 1, pinned: [], names: {}, title: null }));
  await P.goto(url + 'index.html#p=' + summit);
  await P.waitForFunction(() => document.body.dataset.engine === 'ready' && document.body.dataset.planning !== '1' && window.__state?.plan, null, { timeout: 240_000 });
  await waitTrue(P, () => /^\d+:done$/.test(document.body.dataset.detour ?? ''), null, 120_000).catch(() => {});
  await P.waitForTimeout(1500);
  const seen = (await P.evaluate(() => window.__redSeen)).filter((t) => /②/.test(t));
  check(seen.length === 1 && /Umweg .+ notwendig, ② erst ab Wandern T2 erreichbar/.test(seen[0]),
    `a point only T2 reaches: the red line once, in its detour wording (${JSON.stringify(seen)})`);
  await P.context().close();
}
check(!errors.length, `no page errors (${errors.join(' | ')})`);

await browser.close();
server.close();
if (fails.length) { console.log(`\nFAILED: ${fails.length}`); process.exit(1); }
console.log('\nlevels-smoke: all ok');
