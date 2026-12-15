// A plan point the route does not reach is ALWAYS said (Chriss 2026-12-07, captain): every point farther than SAID_M from
// the routed line must stand in the red line (the plan's gaps). Cases: a pinned / named stop 30–149 m beside the way (it
// keeps its place, the router snaps under 150 m), a point far from any way, the profile changed afterwards, start and goal
// unreachable, a shared link, a multi-day tour's night. Usage: node test/unreached-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
/** Farther than this from the routed line = not reached (the router's normal snapping stays well below). */
const SAID_M = 30;
const page = await (await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-GB' })).newPage();
await page.route('**/near', (r) => r.fulfill({ status: 204 }));
await page.goto(url + 'index.html?lang=en');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });

/** The plan [p] opened as a link (the shared link's path); each point's distance to the line, the red line, the gaps. */
async function judge(p) {
  const code = await page.evaluate((p) => window.__engine.encode({ pinned: [], names: {}, title: null, sac: 2, ...p }), p);
  await gotoLink(page, url + 'index.html?lang=en#p=' + code);
  return look();
}
async function look() {
  await page.waitForFunction(() => document.body.dataset.engine === 'ready' && document.body.dataset.planning !== '1' && window.__state?.plan, null, { timeout: 240_000 });
  await page.waitForTimeout(1500);
  return page.evaluate(() => {
    const s = window.__state, line = s.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo]));
    const m = (a, b) => { const k = Math.PI / 180, x = (b[1] - a[1]) * k * Math.cos(((a[0] + b[0]) / 2) * k), y = (b[0] - a[0]) * k; return Math.hypot(x, y) * 6371000; };
    const toLine = (q) => { let best = Infinity; for (let i = 1; i < line.length; i++) { const a = line[i - 1], b = line[i];
      for (let t = 0; t <= 1; t += 0.05) best = Math.min(best, m(q, [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t])); } return Math.round(best); };
    const pts = s.points.map((q) => [q.lat ?? q[0], q.lng ?? q.lon ?? q[1]]);
    return { off: pts.map(toLine), red: document.getElementById('notice')?.textContent?.trim() ?? '', gaps: s.plan.gaps.gaps.map((g) => g.index),
      straight: s.plan.legs.map((l) => l.straight) };
  });
}
/** Every point farther than SAID_M from the line is in the gaps (and a red line stands). */
function said(name, r) {
  const unsaid = r.off.map((d, i) => [i, d]).filter(([i, d]) => d > SAID_M && !r.gaps.includes(i));
  check(!unsaid.length, `${name}: every point the route does not reach is said (off ${JSON.stringify(r.off)} m, gaps ${JSON.stringify(r.gaps)}, red "${r.red}")`);
}

const A = [46.680, 11.130], Z = [46.672, 11.150];
// (a) a stop 100 m beside the way (Meran east, the hillside road) – pinned, named, plain
const HUT = [46.660069, 11.188805];
said('(a) a pinned stop 100 m beside the way', await judge({ points: [A, HUT, Z], activity: 'BIKE_TOURING', pinned: [1] }));
said('(a) a named stop 100 m beside the way', await judge({ points: [A, HUT, Z], activity: 'BIKE_TOURING', names: { 1: 'Hütte' } }));
said('(a) a plain stop 100 m beside the way', await judge({ points: [A, HUT, Z], activity: 'BIKE_TOURING' }));
// (b) a point far from any way for the activity (the Ortler summit by bike)
said('(b) a point far from any way', await judge({ points: [[46.5091, 10.5446], [46.62, 10.70], [46.67, 11.16]], activity: 'BIKE_TOURING' }));
// (g) start and goal beside the way, not only stops
said('(g) the start 100 m beside the way, pinned', await judge({ points: [HUT, A, Z], activity: 'BIKE_TOURING', pinned: [0] }));
said('(g) the goal 100 m beside the way, pinned', await judge({ points: [A, Z, HUT], activity: 'BIKE_TOURING', pinned: [2] }));
// (c) the profile changed afterwards: on foot (T5) to the Ortler summit, then the bike – only on foot reachable: said
{
  const P = [[46.5091, 10.5446], [46.62, 10.70], [46.67, 11.16]];
  const foot = await judge({ points: P, activity: 'HIKE', sac: 5 });
  said('(c) on foot T5 first', foot);
  await page.evaluate(() => { window.__footPlan = window.__state.plan; });
  await page.click('#activityChip'); await page.click('#activityMenu [data-group=bike]'); await page.click('#activityMenu [data-act=BIKE_TOURING]').catch(() => {});
  // the bike's run starts after the click's handling (software GL under load: seconds a frame): waited for another plan than
  // the foot one (up to 240 s, as look()'s own wait), not a fixed 1 s – else look() could read the foot plan
  await page.waitForFunction(() => window.__state.plan && window.__state.plan !== window.__footPlan, null, { timeout: 240_000 }).catch(() => {});
  const bike = await look();
  said('(c) then by bike', bike);
  check(bike.red !== '' || bike.gaps.length > 0, `(c) by bike the summit is not reachable and a red line says so ("${bike.red}")`);
}
// a multi-day tour: the night as a point beside the way (pinned)
said('a multi-day tour, its night 100 m beside the way', await judge({ points: [A, HUT, Z], activity: 'BIKE_TOURING', pinned: [1],
  tour: { days: 2, limits: { timeMin: null, ascentM: null }, nights: { 1: { hotel: null } } } }));

await browser.close(); server.close();
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
