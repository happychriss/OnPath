// Day numbers (plan code tag 10) and the overview line (sync item field 12) from the planner's Save, read back with the
// shared readers the phone runs (captain 2026-12-04, night decision „route not ready“): a routed 3-day trip carries each
// day's numbers – the same as the day table – and the routed line thinned; a trip with a leg without a way carries no
// numbers for that day and a gap in the line (rule 2). Needs only the rd5 (E10_N45).
// Usage: node test/daynumbers-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';
import { serve } from './serve.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

/** Opens [pts] as a [days]-day bike trip, saves it with the page's Save and returns what the phone would read. */
async function saveAndRead(pts, days, title) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'en-GB' });
  await ctx.route('https://photon.komoot.io/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const p = await ctx.newPage();
  await p.goto(url + 'index.html?lang=en');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await p.evaluate(([pts, days, title]) => window.__engine.encode({ points: pts, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title,
    tour: { days, limits: { timeMin: null, ascentM: null }, nights: {} } }), [pts, days, title]);
  await p.goto(url + 'index.html?lang=en#p=' + code);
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
  const o = a.derived?.overview;
  check(o && o.segments.length === 1 && o.segments[0] >= 2 && o.tol === 30, `the phone reads the overview line, one stretch at 30 m (${JSON.stringify(o)})`);

  // 2. a leg without a way (bike start on the Ortler summit): day 1 has no numbers, the line has no straight piece
  const b = await saveAndRead([[46.5091, 10.5446], [46.62, 10.70], [46.67, 11.16]], 2, 'No way');
  check(JSON.stringify(b.legs) === '[true,false]', `set-up: leg 1 has no way (${JSON.stringify(b.legs)})`);
  check(Array.isArray(b.derived?.facts) && b.derived.facts[0] === null, `the day over the leg without a way has no numbers (${JSON.stringify(b.derived?.facts)})`);
  check(b.derived?.overview && b.derived.overview.segments.length === 1, `the overview line holds only the routed stretch (${JSON.stringify(b.derived?.overview)})`);
} finally {
  await browser.close(); server.close();
}
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\ndaynumbers-smoke: all ok');
