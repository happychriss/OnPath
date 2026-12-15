// Day numbers (plan code tag 11) and the overview line (sync item field 13, one piece per day) from the planner's Save, read
// back with the shared readers the phone runs (captain 2026-12-04 „route not ready“, 2026-12-05 „the day is the unit“: both
// bound to each day's key): a routed 3-day trip carries each day's numbers – the same as the day table – and the routed line
// thinned, cut only at the day borders; a trip with a leg without a way carries no numbers for that day and a gap in the
// line (rule 2). Needs only the rd5 (E10_N45).
// Usage: node test/daynumbers-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
/** Metres between [lat, lon] pairs (equirectangular – fine at these distances). */
const metres = (a, b) => { const k = Math.PI / 180, x = (b[1] - a[1]) * k * Math.cos((a[0] + b[0]) / 2 * k), y = (b[0] - a[0]) * k; return 6_371_000 * Math.hypot(x, y); };

/** Opens [pts] as a [days]-day bike trip, saves it with the page's Save and returns what the phone would read. */
async function saveAndRead(pts, days, title) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'en-GB' });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const p = await ctx.newPage();
  await p.goto(url + 'index.html?lang=en');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await p.evaluate(([pts, days, title]) => window.__engine.encode({ points: pts, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title,
    tour: { days, limits: { timeMin: null, ascentM: null }, nights: {} } }), [pts, days, title]);
  await gotoLink(p, url + 'index.html?lang=en#p=' + code);
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state.plan && window.__days?.lastView, null, { timeout: 240_000 });
  await p.waitForTimeout(1500);
  const legs = await p.evaluate(() => window.__state.plan.legs.map((l) => l.straight));
  const table = await p.evaluate(() => [...document.querySelectorAll('#sheet .todays .today')].filter((r) => r.offsetParent !== null)
    .map((r) => r.textContent.replace(/\s+/g, ' ').trim()));
  await p.click('#toSave');
  // a name box may ask first: take the title as it is
  await p.waitForSelector('dialog[open] button.primary', { timeout: 3_000 }).then(() => p.click('dialog[open] button.primary')).catch(() => {});
  await p.waitForFunction(() => /Saved|Gespeichert/.test(document.getElementById('toState')?.textContent ?? ''), null, { timeout: 20_000 }).catch(() => {});
  await p.waitForTimeout(1500);
  const savedState = await p.evaluate(() => document.getElementById('menuSavePlan')?.dataset.state);
  const got = await p.evaluate(async () => {
    const s = window.__sync, folder = s.dir.open;
    const ledger = await s.ledgerOf(folder);
    const items = JSON.parse(await s.call('syncList', ledger, await s.device()));
    const it = items[0];
    return it ? { n: items.length, derived: JSON.parse(await s.call('syncItemDerived', ledger, it.id)) } : { n: 0 };
  });
  await ctx.close();
  return { legs, table, savedState, ...got };
}

try {
  // 1. Meran area, routed: three days with numbers, one stretch in the line
  const a = await saveAndRead([[46.6717, 11.1500], [46.6309, 11.1513], [46.5000, 11.3540], [46.4983, 11.3548]], 3, 'Three days');
  check(a.n === 1 && a.legs.every((s) => !s), `set-up: one saved trip, every leg routed (${JSON.stringify({ n: a.n, legs: a.legs })})`);
  check(a.savedState === 'done', `after Save the trip shows as saved – the numbers never make it look changed (${a.savedState})`);
  const f = a.derived?.facts;
  check(Array.isArray(f) && f.length === 3 && f.every((d) => d && d.m > 0 && d.s > 0), `the phone reads three days with numbers (${JSON.stringify(f)})`);
  const km = a.table.map((t) => Number((t.match(/Day \d+ ([\d.]+) km/) ?? [])[1]));
  check(f && km.length === 3 && km.every((k, i) => Math.abs(k - f[i].m / 1000) < 0.06), `the numbers are the day table's (${JSON.stringify(km)} km)`);
  check(JSON.stringify(a.derived?.nights) === '[]' && a.derived?.ends === 2, `the code carries the two grey ends, no night (${JSON.stringify({ nights: a.derived?.nights, ends: a.derived?.ends })})`);
  const o = a.derived?.overview;
  check(o && o.tol === 30 && o.days?.length === 3 && o.days.every((d) => d && d.length === 1 && d[0] >= 2) && o.segments.length === 3,
    `the phone reads the overview line at 30 m: a piece for every day, one stretch each (${JSON.stringify(o && { days: o.days, tol: o.tol })})`);
  check(o && o.tips.length === 3 && o.tips.every((t, i) => i === 0 || metres(o.tips[i - 1].slice(2), t.slice(0, 2)) < 1),
    `the pieces are the one routed line cut only at the day borders (${JSON.stringify(o?.tips)})`);
  check(o && new Set(o.hash).size === 3, `three different pieces (${JSON.stringify(o?.hash)})`);

  // 2. a leg without a way (bike start on the Ortler summit): day 1 has no numbers, the line has no straight piece
  const b = await saveAndRead([[46.5091, 10.5446], [46.62, 10.70], [46.67, 11.16]], 2, 'No way');
  check(JSON.stringify(b.legs) === '[true,false]', `set-up: leg 1 has no way (${JSON.stringify(b.legs)})`);
  check(Array.isArray(b.derived?.facts) && b.derived.facts[0] === null, `the day over the leg without a way has no numbers (${JSON.stringify(b.derived?.facts)})`);
  const bo = b.derived?.overview;
  check(bo && bo.days?.length === 2 && bo.days[1] && bo.days.every((d) => d === null || d.length === 1)
    && bo.segments.length === bo.days.filter(Boolean).length,
    `the overview line holds only the routed stretch – at most one per day, none for the straight leg (${JSON.stringify(bo && { days: bo.days, segments: bo.segments })})`);
  check(bo && metres(bo.tips[0].slice(0, 2), [46.62, 10.70]) < 500 && bo.tips.every((t) => metres(t.slice(0, 2), [46.5091, 10.5446]) > 1_000 && metres(t.slice(2), [46.5091, 10.5446]) > 1_000),
    `the line starts where the routed leg starts, nothing of the straight leg (${JSON.stringify(bo?.tips)})`);
} finally {
  await browser.close(); server.close();
}
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\ndaynumbers-smoke: all ok');
