// A leg without a way (Chriss 2026-12-04, MV-MT: „⚠ Punkt 1 → 2: kein Weg gefunden“ and days 1–3 with ↑ 0 m): the router
// finds no way for a leg (Planner: RoutingException, not a time limit) and the plan keeps a straight line in its place.
// That line is no way: the days must never be worked out on it as if it were one, and the chosen day must not draw it
// as a solid route. Reproduced with a bike start on the Ortler summit (no way for bikes within reach) → Sulden → Meran.
// Usage: node test/noway-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { waitUntil } from './waittrue.mjs';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

const segments = segmentsDir(process.argv[2]);
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log('skip: needs E10_N45.rd5 in ' + segments); process.exit(0); }
const { server, url, browser, check, fails } = await start({ segments });
const PTS = [[46.5091, 10.5446], [46.62, 10.70], [46.67, 11.16]]; // Ortler summit, near Prad, Meran

try {
  const p = await (await browser.newContext({ viewport: { width: 1440, height: 900 }, locale: 'en-GB' })).newPage();
  await p.goto(url + 'index.html?lang=en');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await p.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'No way',
    tour: { days: 2, limits: { timeMin: null, ascentM: null }, nights: {} } }), PTS);
  await gotoLink(p, url + 'index.html?lang=en#p=' + code);
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state.plan && window.__days?.lastView, null, { timeout: 240_000 });
  await waitUntil(async () => /Point 1 → 2: no path found/.test(await p.evaluate(() => document.getElementById('notice')?.textContent ?? '')));
  const s = await p.evaluate(() => ({ legs: window.__state.plan.legs.map((l) => l.straight), notice: document.getElementById('notice')?.textContent ?? '' }));
  check(JSON.stringify(s.legs) === '[true,false]' && /Point 1 → 2: no path found/.test(s.notice), `set-up: leg 1 has no way, said in the sheet (${JSON.stringify(s)})`);

  // the whole trip's numbers never count the straight line as a way
  const whole = await p.evaluate(() => document.querySelector('#sheet .thwhole')?.textContent ?? '');
  check(!whole, `no whole-trip numbers while a leg has no way (${JSON.stringify(whole)})`);

  // the days: never worked out on the straight line as if it were a way – no normal day row over it
  const rows = await p.evaluate(() => [...document.querySelectorAll('#sheet .todays .today')].filter((r) => r.offsetParent !== null)
    .map((r) => ({ text: r.textContent.replace(/\s+/g, ' ').trim(), noway: r.classList.contains('noway') })));
  const table = rows.length > 0;
  check(!table || rows.length === 0 || rows[0].noway, `the day over the leg without a way is no normal day row (table shown: ${table}, ${JSON.stringify(rows.slice(0, 2))})`);

  // option 1 (2026-12-04): the hint in place of the day table – which day, which leg, what helps; one sign (no second line)
  const hint = await p.evaluate(() => ({ text: document.querySelector('#sheet .togap')?.textContent.replace(/\s+/g, ' ').trim() ?? '',
    notice: !document.getElementById('notice')?.hidden }));
  check(/Day 1 can.t be calculated/.test(hint.text) && /no path for “Bike” from point 1 to point 2/.test(hint.text) && /Move point 1 onto a path or road/.test(hint.text),
    `the hint names the day, the leg and what helps (${JSON.stringify(hint.text)})`);
  check(!hint.notice, 'no second line for the same leg under the sheet');
  // the one silent try (NotRoutedRetry „again“): no red hint, no red line meanwhile – the plan counts as being worked out
  const quiet = await p.evaluate(() => { const pl = window.__state.plan, was = pl.retry; pl.retry = 'again'; window.__render(); window.__days.render();
    const g = document.querySelector('#sheet .togap'); const r = { hint: !!g && g.offsetParent !== null, notice: !document.getElementById('notice').hidden };
    pl.retry = was; window.__render(); window.__days.render(); return r; });
  check(!quiet.hint && !quiet.notice, `during the silent try no red hint and no red line (${JSON.stringify(quiet)})`);
  check(await p.evaluate(() => document.querySelector('#sheet .togap')?.classList.contains('error')), 'the hint in the error colour (Chriss 2026-12-05 „rot“)');

  // the chosen day: its highlight never draws the straight piece as a solid route
  // (no table now: the day is chosen on the map, at the middle of the leg without a way)
  // the „silent try“ above cleared the days and they are worked out again: a click before they are there chooses nothing
  await waitUntil(() => p.evaluate(() => !!window.__days.lastView));
  await p.evaluate(([a, b]) => window.__days.openDayAt((a[0] + b[0]) / 2, (a[1] + b[1]) / 2), [PTS[0], PTS[1]]);
  const readRange = () => p.evaluate((start) => { const src = window.__map.getSource('profile-range'); const d = src?.serialize?.().data ?? src?._data;
    const g = (typeof d === 'object' && d?.geometry) || {};
    const c = g.type === 'MultiLineString' ? g.coordinates.flat() : (g.coordinates || []);
    return { n: c.length, start: c.some(([lo, la]) => Math.abs(la - start[0]) < 0.02 && Math.abs(lo - start[1]) < 0.02),
      days: window.__days.lastView?.rows.length ?? 0, profile: !!document.querySelector('.profplot') }; }, PTS[0]);
  await waitUntil(async () => (await readRange()).n > 0);
  const range = await readRange();
  check(range.n > 0, `the chosen day is marked on the map (${range.n} points; days worked out: ${range.days}, elevation profile there: ${range.profile})`);
  check(!range.start, `the chosen day does not draw the leg without a way as a solid line (${JSON.stringify(range)})`);
  // the same points as a plain plan (no tour): the summary counts no straight line either – no length, climb or time
  const plain = await p.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'No way plain' }), PTS);
  await gotoLink(p, url + 'index.html?lang=en#p=' + plain);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state.plan, null, { timeout: 240_000 });
  await p.waitForTimeout(1500);
  const sum = await p.evaluate(() => ({ legs: window.__state.plan.legs.map((l) => l.straight),
    text: document.querySelector('#summary')?.textContent.replace(/\s+/g, ' ').trim() ?? '' }));
  check(JSON.stringify(sum.legs) === '[true,false]', `plain plan set-up: leg 1 has no way (${JSON.stringify(sum.legs)})`);
  check(!/\d\s*km|↑\s*\d/.test(sum.text), `the plain plan's summary has no numbers while a leg has no way (${JSON.stringify(sum.text)})`);
  check(await p.evaluate(() => { const n = document.getElementById('notice'); return !n.hidden && n.classList.contains('error'); }),
    'the plain plan\'s line „Point 1 → 2: no path found“ in the error colour (as the app)');
  // „waits“ and „no way“ apart (captain 2026-12-11, Chriss' Papua New Guinea plan): the leg without a way red dashed, never
  // the blue of a leg still being worked out
  const drawn = () => p.evaluate(() => { const src = window.__map.getSource('planned-route'); const d = src?.serialize?.().data ?? src?._data;
    return { noWay: (d?.features ?? []).map((f) => [f.properties.straight, f.properties.noWay]),
      paint: JSON.stringify(window.__map.getPaintProperty('planned-straight', 'line-color')) }; });
  const dr = await drawn();
  check(JSON.stringify(dr.noWay) === '[[true,true],[false,false]]' && /noWay.*#C62828.*#1E3FAE/.test(dr.paint),
    `the leg without a way is drawn red dashed, a routed leg is not (${JSON.stringify(dr)})`);
  // no length and no way types over the leg without a way (rule 2: „+17,1 km“ to point 2 along the straight line, 05.12.)
  const pts = await p.evaluate(() => ({ legs: [...document.querySelectorAll('#points li .leg')].map((e) => e.textContent.trim()),
    breakdown: !document.getElementById('breakdown')?.hidden }));
  check(pts.legs[1] === '' && /km/.test(pts.legs[2] ?? ''), `the points list: no km for the leg without a way, the routed leg keeps its own (${JSON.stringify(pts.legs)})`);
  check(!pts.breakdown, 'no way types / surfaces while a leg has no way');
  // the goal without a way (captain 2026-12-11, B – Chriss: „auch hier ist das Ziel nicht erreichbar, oder?“): the red line
  // names the goal, the leg red dashed
  const toSummit = await p.evaluate((pts) => window.__engine.encode({ points: [...pts].reverse(), activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'No way goal' }), PTS);
  await gotoLink(p, url + 'index.html?lang=en#p=' + toSummit);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state.plan, null, { timeout: 240_000 });
  await p.waitForTimeout(1500);
  const goal = await p.evaluate(() => { const e = document.getElementById('notice');
    return { legs: window.__state.plan.legs.map((l) => [l.straight, l.noWay]), shown: !e.hidden, text: e.textContent.trim(), error: e.classList.contains('error'),
      show: !!document.getElementById('showGap') }; });
  check(JSON.stringify(goal.legs) === '[[false,false],[true,true]]', `goal set-up: the last leg has no way (${JSON.stringify(goal.legs)})`);
  check(goal.shown && goal.error && /Destination not reachable/.test(goal.text) && goal.show,
    `the red line names the goal („… Destination not reachable“, with Show) (${JSON.stringify(goal)})`);
  const gd = await drawn();
  check(JSON.stringify(gd.noWay) === '[[false,false],[true,true]]', `the goal's leg red dashed (${JSON.stringify(gd.noWay)})`);
  // a round trip from the summit: the closing leg back onto it has no way either – the start row carries the way back
  // („↺ x km“ of the closing leg) and shows none (captain 2026-12-05; the app's PlanEditState.planPointRows the same)
  const loop = await p.evaluate((pts) => window.__engine.encode({ points: [...pts, pts[0]], activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'No way loop' }), PTS);
  await gotoLink(p, url + 'index.html?lang=en#p=' + loop);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state.plan, null, { timeout: 240_000 });
  await p.waitForTimeout(1500);
  const lp = await p.evaluate(() => ({ legs: window.__state.plan.legs.map((l) => l.straight),
    rows: [...document.querySelectorAll('#points li .leg')].map((e) => e.textContent.trim()) }));
  check(JSON.stringify(lp.legs) === '[true,false,true]', `round trip set-up: first and closing leg have no way (${JSON.stringify(lp.legs)})`);
  check(lp.rows.length === 3 && lp.rows[0] === '' && !/↺|km/.test(lp.rows[0]) && /km/.test(lp.rows[2] ?? ''),
    `the round trip's start row: no way back („↺ …“) over the straight closing leg, the routed leg keeps its km (${JSON.stringify(lp.rows)})`);
  // a point on the foreland beside the dike (Chriss 2026-12-06, Nij Altoenae, Bike): „… not reachable“ with its dashed piece –
  // the line in the error colour, as the app's red line (captain 2026-12-06: „rot in App+Planer“); E5_N50 only
  if (fs.existsSync(path.join(segments, 'E5_N50.rd5'))) {
    const c3 = await p.evaluate(() => window.__engine.encode({ points: [[53.315, 5.64], [53.32, 5.673]], activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
    await gotoLink(p, url + 'index.html?lang=en&x=reach#p=' + c3);
    await p.waitForFunction(() => document.body.dataset.planning !== '1' && window.__state?.plan, null, { timeout: 240_000 });
    await waitUntil(async () => /not reachable/.test(await p.evaluate(() => document.getElementById('notice')?.textContent ?? '')));
    const n = await p.evaluate(() => { const e = document.getElementById('notice'); return { shown: !e.hidden, text: e.textContent.trim(), error: e.classList.contains('error'), gaps: window.__state.plan.gaps.gaps.length }; });
    check(n.shown && /not reachable/.test(n.text) && n.gaps > 0, `a point on the foreland: „… not reachable“ with its gap (${JSON.stringify(n)})`);
    check(n.error, `„… not reachable“ in the error colour, as the app's red line (${JSON.stringify(n)})`);
  }
  // the other way round the way ENDS without heights: the axis says the whole way, the line stops at the last height (app crash 2026-12-27)
  const back = await p.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'No way at the end' }), [...PTS].reverse());
  await gotoLink(p, url + 'index.html?lang=en#p=' + back);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await waitUntil(() => p.evaluate(() => document.body.dataset.planning !== '1' && window.__state.plan?.legs.at(-1)?.straight === true && !!document.querySelector('.profplot path.pfline')));
  const end = await p.evaluate(() => { const pr = window.__state.plan.profile, svg = document.querySelector('.profplot > svg');
    return { last: pr.dist.at(-1), total: pr.total, w: svg.viewBox.baseVal.width, x: Number(svg.querySelector('path.pfline').getAttribute('d').split('L').at(-1).split(',')[0]),
      axis: document.querySelector('.profplot').parentElement.querySelector('.axis span:last-child').textContent }; });
  check(end.total > end.last + 1000 && Math.abs(end.x / end.w - end.last / end.total) < 0.01 && Math.abs(parseFloat(end.axis) - end.total / 1000) < 0.06,
    `a way that ends without heights: whole length on the axis, the line stops before (${JSON.stringify(end)})`);
} finally {
  await browser.close(); server.close();
}
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\nnoway-smoke: all ok');
