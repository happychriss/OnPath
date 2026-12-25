// Release-day robustness (review 2026-11-01, list A 10–13): (1) a failed routing-data download is not kept – the plan
// shows the app's grey "Map loads when online" line (no "Planning failed: TypeError…") and the next plan downloads
// again; (2) an unsaved route comes back when the planner is opened again without #p= (bookmark / typed address);
// (3) no developer line ("Route planner ready (N ms)") without ?debug; (4) a browser without WasmGC gets the
// "too old" page instead of a planner that cannot plan; (9) a long plan's wait window never looks frozen.
// Usage: node test/robust-smoke.mjs [segmentsDir]
import { waitUntil } from './waittrue.mjs';
import { replacing, gotoLink } from './replaceask.mjs';
import { segmentsDir, start, watchErrors } from './harness.mjs';

const segments = segmentsDir(process.argv[2]);
const { server, url, browser, check, fails, errors } = await start({ segments });

// ---- 1 + 3: download failure, then back ----
const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const page = await ctx.newPage();
page.on('pageerror', (e) => errors.push(String(e)));
let blockData = true, blocked = 0;
await page.route('**/segments/**', (r) => { if (blockData) { blocked++; return r.abort('internetdisconnected'); } return r.continue(); });
await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
const statusText = () => page.textContent('#status');
check(!/ready|bereit|\d+ ms/.test(await statusText()), `no developer line without ?debug ("${(await statusText()).trim()}")`);
const clickAt = async (lon, lat) => {
  const p = await page.evaluate(([lo, la]) => { const q = window.__map.project([lo, la]); return [q.x, q.y]; }, [lon, lat]);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]);
};
await clickAt(11.1600, 46.6700);
await page.waitForSelector('.pointmenu');
await page.click('.pointmenu button:first-of-type'); await page.waitForTimeout(300);
await clickAt(11.1500, 46.6950);
// offline every leg is straight: a plan without numbers (route-not-ready rule 2, 2026-12-04) – so here the plan itself is waited for
await page.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
check(!(await page.evaluate(() => /\d\s*km/.test(document.querySelector('#summary .headline')?.textContent ?? ''))),
  'offline, straight legs only: the summary shows no length (no straight line counted)');
const offline = await page.evaluate(() => ({ info: document.getElementById('infoline').hidden ? '' : document.getElementById('infoline').textContent,
  status: document.getElementById('status').textContent, error: document.getElementById('status').classList.contains('error'),
  red: document.getElementById('notice')?.hidden === false ? document.getElementById('notice').textContent : '' }));
console.log('offline plan:', JSON.stringify(offline), `(${blocked} requests blocked)`);
check(blocked > 0, 'the routing data was asked for (and blocked)');
check(/online/i.test(offline.info), 'download failed → the grey "Map loads when online" line');
check(!offline.error && !/TypeError|Failed to fetch|java\.|Unexpected/.test(offline.status + offline.red), 'no "Planning failed" / raw error text');
// back online: the next plan downloads again (the failure was not kept) – the "online" event plans again by itself
blockData = false;
await page.evaluate(() => dispatchEvent(new Event('online')));
await page.waitForFunction(() => document.getElementById('infoline').hidden && document.querySelector('#summary .big') &&
  document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
const back = await page.evaluate(() => ({ info: document.getElementById('infoline').hidden ? '' : document.getElementById('infoline').textContent,
  straight: window.__state.plan?.legs.every((l) => l.straight) }));
console.log('back online:', JSON.stringify(back));
check(!back.info && back.straight === false, 'back online → routed on the ways (no reload needed)');

// ---- 2: unsaved route back without #p= ----
const pts = await page.evaluate(() => window.__state.points.length);
await page.waitForTimeout(1500); // the draft is written after the address update
await page.close();
const again = await ctx.newPage();
again.on('pageerror', (e) => errors.push(String(e)));
// no #p= (a bookmark, the address typed); waitMs: the wait box (middle of the map) stays away – on a slow machine it
// came before the two quick clicks of step 5 and caught them (CI 2026-11-04); the box has its own test below
await again.goto(url + 'index.html?waitMs=600000');
await again.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
await again.waitForFunction(() => window.__state?.points.length > 0, null, { timeout: 30_000 }).catch(() => {});
await again.waitForFunction(() => location.hash.startsWith('#p='), null, { timeout: 10_000 }).catch(() => {});
const restored = await again.evaluate(() => ({ n: window.__state.points.length, hash: location.hash.slice(0, 3) }));
check(restored.n === pts && pts === 2, `the unsaved route is back after reopening (${restored.n} of ${pts} points)`);
check(restored.hash === '#p=', 'and in the address again');
// ---- 5: two quick clicks while the engine is busy go in the order clicked (review web H4) ----
await again.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
// two spots on the leg, p1 nearer the start, p2 nearer the goal: since the hold rule (F-PLAN-15, b1f8728a) a click past
// the goal asks „Einfügen“ / „Neues Ziel“ unless it is exactly straight on, so the clicks go onto the leg, where the rule
// adds at once. Decided on the plan the first click left, p2 goes between p1 and the goal; decided on the old plan (the
// bug) it would go between the start and p1. Chosen below, once the camera stands, from the drawn line.
let p1, p2;
// the engine busy first (another activity → the plan again), then both clicks: both wait behind that plan
await again.click('#activityChip'); await again.click('#activityMenu [data-group=bike]'); await again.click('[data-act=BIKE_TOURING]');
// the menu closed – then the camera stands; both clicks queue behind the new plan
await again.waitForFunction(() => ![...document.querySelectorAll('[data-act]')].some((e) => e.offsetParent !== null), null, { timeout: 10_000 }).catch(() => {});
// the user takes the map first (a short drag), as a person does before clicking: it cancels the reopened route's
// pending whole-route fit (WholeRoute.SETTLE_MS after its plan – lastMapTouch). Without it that fit could start between
// the projection below and the clicks (CI 5be2031d: both clicks landed beside p1 / p2; 8f8db60d, 045e8ebf: p2's pixel
// lay outside the window – elementFromPoint gave nothing – and its click was lost).
{ const r = await again.locator('#map').boundingBox(), x = r.x + r.width * 0.6, y = r.y + r.height * 0.4;
  await again.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await again.mouse.move(x, y); await again.mouse.down(); await again.mouse.move(x + 40, y + 20, { steps: 5 }); await again.mouse.up(); }
// a fixed view of the leg's middle part; no padding left by an earlier camera move (it shifts where the centre is drawn)
await again.evaluate(() => window.__map.jumpTo({ center: [11.1554, 46.6894], zoom: 13.5, bearing: 0, pitch: 0, padding: { top: 0, bottom: 0, left: 0, right: 0 } }));
await again.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
// p1 / p2: the drawn route's points nearest 35 % / 65 % of the way from start to goal (straight), in the free map
[p1, p2] = await again.evaluate(() => {
  const m = window.__map, [a, b] = window.__state.points, c = m.getCanvas();
  const line = m.queryRenderedFeatures({ layers: ['planned-route'] }).flatMap((f) => f.geometry.type === 'LineString' ? f.geometry.coordinates : f.geometry.coordinates.flat());
  const free = ([lo, la]) => { const q = m.project([lo, la]), r = c.getBoundingClientRect(), e = document.elementFromPoint(q.x + r.left, q.y + r.top); return e === c; };
  return [0.35, 0.65].map((f) => {
    const t = [a[1] + f * (b[1] - a[1]), a[0] + f * (b[0] - a[0])];
    return line.filter(free).reduce((best, p) => (Math.hypot(p[0] - t[0], p[1] - t[1]) < Math.hypot(best[0] - t[0], best[1] - t[1]) ? p : best), [0, 0]);
  });
});
// projected only now: the camera may still move while the activity menu closes (CI: both clicks landed beside p1 / p2)
// project() gives canvas pixels; the mouse clicks page pixels – the canvas starts below the top bar (was off by 56 px)
const px = await again.evaluate((ps) => { const r = window.__map.getCanvas().getBoundingClientRect();
  return ps.map(([lo, la]) => { const q = window.__map.project([lo, la]); return [q.x + r.left, q.y + r.top]; }); }, [p1, p2]);
// what is under each click (the map's canvas, or a box over it) – said when a click is lost (CI 2026-11-03 / 11-05)
const under = await again.evaluate((ps) => ps.map(([x, y]) => { const e = document.elementFromPoint(x, y); return e ? `${e.tagName.toLowerCase()}.${[...e.classList].join('.')}` : '-'; }), px);
const camBefore = await again.evaluate(() => JSON.stringify([window.__map.getCenter(), window.__map.getZoom()]));
await again.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await again.mouse.click(px[0][0], px[0][1]); await again.mouse.click(px[1][0], px[1][1]);
const camAfter = await again.evaluate(() => JSON.stringify([window.__map.getCenter(), window.__map.getZoom()]));
await again.waitForFunction(() => window.__state.points.length === 4, null, { timeout: 60_000 }).catch(() => {});
const order = await again.evaluate(() => window.__state.points.map(([la, lo]) => [Number(lo.toFixed(3)), Number(la.toFixed(3))]));
console.log('after two quick clicks:', JSON.stringify(order));
if (order.length !== 4 || camBefore !== camAfter) console.log('  clicks at', JSON.stringify(px), 'camera', camBefore, '→', camAfter, 'under the clicks:', JSON.stringify(under), 'boxes now:', JSON.stringify(await again.evaluate(() => [...document.querySelectorAll('.msgcard')].map((c) => c.textContent.trim()))));
// the points may be snapped onto a path – compare which click each one is closer to
const d = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1]);
check(order.length === 4 && d(order[1], p1) < d(order[1], p2) && d(order[2], p2) < d(order[2], p1), `two quick clicks on the leg: the second goes in after the first (decided on the plan the first left; p1 ${JSON.stringify(p1)}, p2 ${JSON.stringify(p2)})`);
// ---- 5b: Space held = the eye held (owner 2026-11-01) ----
await again.waitForFunction(() => !document.getElementById('eye').disabled, null, { timeout: 60_000 }).catch(() => {});
await again.locator('#map canvas').focus().catch(() => {});
const vis = () => again.evaluate(() => window.__map.getLayoutProperty('planned-route', 'visibility') ?? 'visible');
await again.keyboard.down(' ');
const whileHeld = await vis();
await again.keyboard.up(' ');
const after = await vis();
check(whileHeld === 'none' && after === 'visible', `Space held hides the route, let go shows it (${whileHeld} → ${after})`);
check((await again.getAttribute('#eye', 'title')).includes('Space'), 'the eye\'s tooltip names the Space bar');
// ---- 5b2: / = search, F = whole route, ? = the list (owner 2026-11-01) ----
// the four points' plan done first: a route arriving during the fit is a camera rule of its own, not the key's
await again.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
await again.locator('#map canvas').focus().catch(() => {});
await again.evaluate(() => window.__map.jumpTo({ center: [11.0, 46.5], zoom: 9 })); // away from the route
await again.keyboard.press('f');
// until the fit's animation has ended – a fixed 1.5 s read the camera half way on a slow CI machine (CI 2026-11-06)
await again.waitForTimeout(100);
await again.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 20_000 }).catch(() => {});
const fitted = await again.evaluate(() => { const b = window.__map.getBounds(); return b.contains([11.15, 46.70]) && window.__map.getZoom() > 11; });
check(fitted, 'F shows the whole route');
await again.locator('#map canvas').focus().catch(() => {});
await again.keyboard.press('/');
check(await again.evaluate(() => document.activeElement?.id === 'q'), '/ puts the cursor into the search');
await again.keyboard.press('Escape');
await again.evaluate(() => document.activeElement?.blur());
await again.keyboard.press('?');
const keys = await again.waitForSelector('dialog.keys[open]', { timeout: 5_000 }).then(() => again.textContent('dialog.keys'), () => '');
check(/Space/.test(keys) && /Search/.test(keys) && /Show whole route/.test(keys), `? opens the shortcut list ("${keys.replace(/\s+/g, ' ').slice(0, 60)}…")`);
await again.click('#closeKeys');

// ---- 5c: the Points rows' texts come from the app's PlanPoints (web M15) ----
const legs = await again.evaluate(() => [...document.querySelectorAll('#points .leg')].map((l) => l.textContent.trim()).filter(Boolean));
check(legs.length >= 2 && legs.every((l) => /^[+~↺]/.test(l) && /\d/.test(l)), `Points rows: leg texts from PlanPoints.legText (${JSON.stringify(legs)})`);

// ---- 5d: Save over a route the phone changed meanwhile → a copy, the other version stays (sync/SaveRule, H3) ----
const saveNamed = async (name) => {
  await again.click('#menuSavePlan');
  await again.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 20_000 });
  if (name) await again.fill('#saveTitle', name);
  await again.click('#saveOk');
};
await saveNamed('Waalweg H3');
// (waitForFunction does not await an async predicate – poll here)
const until = async (f, arg, ms = 20_000) => { for (const end = Date.now() + ms; Date.now() < end; await again.waitForTimeout(250)) if (await again.evaluate(f, arg)) return true; return false; };
await until(async () => (await window.__sync.list()).some((p) => p.title === 'Waalweg H3'));
// "the phone" changes the stored route (another plan code under the same id)
await again.evaluate(async () => {
  const p = (await window.__sync.list()).find((x) => x.title === 'Waalweg H3');
  const other = await window.__engine.encode({ points: [[46.67, 11.16], [46.69, 11.15]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null });
  await window.__sync.save(other, p.title, p.id, window.__sync.open);
});
await saveNamed(null); // the name dialog proposes the copy's name

await until(async () => (await window.__sync.list()).filter((p) => p.title.startsWith('Waalweg H3')).length === 2);
await until(() => /Changed on the phone/.test(document.getElementById('status').textContent)); // said once the copy is stored (saveRoute): a moment after the list has it
const h3 = await again.evaluate(async () => ({ titles: (await window.__sync.list()).map((p) => p.title).filter((x) => x.startsWith('Waalweg H3')),
  line: document.getElementById('status').textContent }));
check(h3.titles.length === 2 && h3.titles.includes('Waalweg H3 (2)') && /Changed on the phone/.test(h3.line),
  `changed on the phone meanwhile → saved as a copy (${JSON.stringify(h3)})`);

// ---- 6: a failed write is said, never silent (review web M11) ----
await again.evaluate(() => { window.__sync.save = () => Promise.reject(new DOMException('quota', 'QuotaExceededError')); });
await again.click('#menuSavePlan');
await again.waitForSelector('dialog.savename[open] #saveOk', { timeout: 20_000 });
await again.click('#saveOk');
await again.waitForFunction(() => document.getElementById('status').classList.contains('error'), null, { timeout: 10_000 }).catch(() => {});
const saveLine = await again.textContent('#status');
check(/Not saved/.test(saveLine) && !/quota|DOMException/i.test(saveLine), `Save fails → a plain red line ("${saveLine.trim()}")`);
await ctx.close();
check(errors.length === 0, `no page error (${errors.join(' | ')})`);

// ---- 7: the route's wait (owner 2026-11-02; 2026-11-19 one design, form A): after ~1 s – at once with the map of a
//      new place – ONE window in the middle of the free map: title, one bar with its percent, at most 3 step rows, Cancel ----
{
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  // a slow routing-data server, so the plan takes a few seconds
  await c.route('**/segments/**', async (r) => { await new Promise((res) => setTimeout(res, 2500)); return r.continue(); });
  const p = await c.newPage();
  const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau
  await gotoLink(p, url + 'index.html#p=' + CODE);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const t0 = Date.now();
  // while only the link's map loads the button says „Load in the background“ (a map the user waits for, F-PLAN-33); the
  // route's run makes it „Cancel“ (it stops the route) – CI 2026-12-01: the map's window came first, by chance
  // since 2026-12-06 („Nur ein Fenster“) a link's window says „Cancel“ from the start, before its plan is in the page: the
  // checks below are about the route's run, so they wait for it (planning) – the link's own points and camera fit come first
  const box = await p.waitForFunction(() => document.querySelector('#waitwin .wwcancel')?.textContent === 'Cancel' && document.body.dataset.planning === '1',
    null, { timeout: 30_000 }).then(() => true, () => false);
  const at = Date.now() - t0;
  const card = box ? await p.evaluate(() => { const c = document.getElementById('waitwin'); if (!c) return null; const r = c.getBoundingClientRect(),
    sheet = document.getElementById('sheet').getBoundingClientRect();
    return { text: c.textContent, bar: !!c.querySelector('.wwbar > i, .wwbar .pc'), pct: /\d+ %/.test(c.textContent) ? 'a percent' : 'no number', rows: c.querySelectorAll('.wwsteps li').length,
      cx: r.left + r.width / 2, sheetRight: sheet.right, w: innerWidth, clock: document.getElementById('status').classList.contains('busy') }; }) : null;
  check(box && !!card && card.bar && card.pct === 'no number' && card.rows <= 3 && /Cancel/.test(card.text) && /Calculating the route|Map for your area|Map for this place/.test(card.text),
    `the wait window: title, bar, "${card?.pct}", ${card?.rows} rows, Cancel ("${card?.text}")`);
  check(box && !!card && card.cx > card.sheetRight && !card.clock, 'in the free map beside the sheet; no small spinner in the sheet');
  // modal like the app's window (owner 2026-11-24): a tap on the map, a drag, a key and Escape change nothing – Cancel is the way out
  if (box) {
    const before = await p.evaluate(() => ({ pts: window.__state.points.length, c: window.__map.getCenter().toArray().join() }));
    const m = await p.evaluate(() => { const r = document.getElementById('map').getBoundingClientRect(), w = document.getElementById('waitwin').getBoundingClientRect();
      return { x: r.right - 60, y: r.bottom - 60, inWin: false, veil: !!document.querySelector('.waitveil'), top: document.elementFromPoint(r.right - 60, r.bottom - 60)?.className }; });
    await p.mouse.click(m.x, m.y);
    await p.mouse.move(m.x, m.y); await p.mouse.down(); await p.mouse.move(m.x - 150, m.y - 100, { steps: 5 }); await p.mouse.up();
    await p.keyboard.press('Escape'); await p.keyboard.press('Minus');
    const now = await p.evaluate(() => ({ pts: window.__state.points.length, c: window.__map.getCenter().toArray().join(), win: !!document.getElementById('waitwin') }));
    check(m.veil && m.top === 'waitveil' && now.win && now.pts === before.pts && now.c === before.c,
      `modal: the veil takes the map's taps, drags and keys; Escape keeps it (${JSON.stringify({ ...m, before, now })})`);
  }
  await p.click('#waitwin .wwcancel');
  await p.waitForFunction(() => !document.getElementById('waitwin') && document.body.dataset.planning !== '1', null, { timeout: 5_000 }).catch(() => {});
  const after = await p.evaluate(() => ({ pts: window.__state.points.length, plan: !!window.__state.plan, line: document.getElementById('summary').textContent,
    btn: document.getElementById('planAnyway')?.textContent }));
  check(await p.evaluate(() => !document.querySelector('.waitveil')), 'Cancel: the veil is gone, the map answers again');
  check(after.pts === 2 && !after.plan && /calculation stopped/.test(after.line) && after.btn === 'Calculate',
    `Cancel: the points stay, "Route not calculated – calculation stopped." + Calculate (${JSON.stringify(after)})`);
  await p.click('#planAnyway');
  await p.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
  await p.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 15_000 }).catch(() => {});
  check(await p.evaluate(() => !!window.__state.plan && !document.getElementById('waitwin')), 'Calculate: the route comes, the window is gone');
  console.log(`(the window came after ${at} ms)`);
  await c.close();
}

// ---- 8: the points change while a plan is being prepared (sync-smoke 2026-11-17: „Plan request failed
//      (IllegalArgumentException: Failed requirement.)“) – a plan run that waited (its points drawn, the history, the
//      long-route rule) while a newer edit left fewer than two points (a folder switch, Clear) must not plan them: the
//      engine's Planner needs two points. Made certain here: the history answer comes 1.5 s late, the route is planned
//      again (another activity) and cleared (New plan) meanwhile ----
{
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const p = await c.newPage();
  const errs = [];
  watchErrors(p, errs);
  const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau
  await gotoLink(p, url + 'index.html#p=' + CODE);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready' && document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
  await p.evaluate(() => {
    const e = window.__engine, call = e.call.bind(e), plan = e.plan.bind(e);
    window.__planSizes = [];
    e.plan = (pts, ...a) => { window.__planSizes.push(pts.length); return plan(pts, ...a); };
    e.call = (fn, ...a) => fn === 'historyState' ? new Promise((ok, no) => setTimeout(() => call(fn, ...a).then(ok, no), 1500)) : call(fn, ...a);
  });
  await p.click('#activityChip'); await p.click('#activityMenu [data-group=bike]'); await p.click('[data-act=BIKE_TOURING]');
  await replacing(p, () => p.evaluate(() => document.getElementById('newPlan').click())); // the link's plan: „Save plan?“ – Discard
  await p.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 10_000 }).catch(() => {});
  await p.waitForTimeout(4000); // both runs past their late history answer
  const r = await p.evaluate(() => ({ sizes: window.__planSizes, pts: window.__state.points.length, planning: document.body.dataset.planning === '1',
    error: document.getElementById('status').classList.contains('error') }));
  check(r.pts === 0 && r.sizes.every((n) => n >= 2) && !r.planning && !r.error,
    `points cleared while a plan waited: no plan of fewer than two points, no error (${JSON.stringify(r)})`);
  check(!errs.some((e) => /Plan request failed|Failed requirement/.test(e)), `no failed plan request (${errs.join(' | ')})`);
  await c.close();
}

// ---- 9: a long plan's wait (owner 2026-11-18, Neuss → München: „98 % sehr lange – hängt das?“; 2026-11-19: one design,
//      form A „A, aber nie mehr als 3 Häkchen“) – the map of a new place (its routing data) and the route are steps of ONE
//      window: one bar 0–100 with its number all the way (the calculation too), never back, never standing (no number
//      longer than 10 s – the app's PercentStallTest – unless it says „taking a bit longer…“), at most 3 rows (the legs
//      move along: „Section 1 · Section 2 · Section 3 · check“), one wait only, Cancel stops it. Then the same wait without
//      downloads: the window again, the route's title, its legs as steps. A slow router: ?slowRoute (worker.ts hold –
//      the worker blocked like BRouter on a long plan, before it routes and at each section) ----
{
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  // slow routing data, so the window comes up with the map's step first – and the parts one after the other: the map
  // part says its time left only from the measured download rate (WebWait.measureRate: two readings with bytes still
  // to come). All parts held the same 1.5 s arrived in one burst – no rate, no number, the check below failed by chance
  // on a fast runner (CI 2026-11-28 12:04, 15:04); each further part now 0.8 s later
  let segN = 0;
  await c.route('**/segments/**', async (r) => { const n = segN++; await new Promise((res) => setTimeout(res, 1500 + 800 * n)); return r.continue(); });
  // no map area being prepared (the route's areas, T4): its sign beside the map is no wait, but keep the run plain
  await c.route('**/maps/v1/**', (r) => r.fulfill({ status: 503, body: '' }));
  await c.addInitScript(() => {
    window.__card = [];
    setInterval(() => {
      const el = document.getElementById('waitwin');
      const box = document.querySelector('#msgcards .msgcard[data-id="routing"]');
      const strip = [...document.querySelectorAll('#mapnotes .mapnote.busy')].some((n) => n.getClientRects().length && getComputedStyle(n).display !== 'none');
      const last = window.__card.at(-1);
      const now = el ? { pct: Number(el.dataset.pct), num: el.querySelector('.wwpct')?.textContent ?? '', title: el.querySelector('.wwtitle')?.textContent ?? '',
        rows: [...el.querySelectorAll('.wwsteps li')].map((l) => l.className + ':' + l.querySelector('.lab').textContent),
        line: el.querySelector('.wwline')?.textContent ?? '', left: el.querySelector('.wwleft')?.textContent ?? '', size: el.querySelector('.wwsize')?.textContent ?? '', other: !!box || strip } : null;
      const key = JSON.stringify(now);
      if (!last || last.key !== key) window.__card.push({ key, t: performance.now(), ...(now ?? { gone: true }) });
    }, 50);
  });
  const p = await c.newPage();
  const errs = [];
  p.on('pageerror', (e) => errs.push(String(e)));
  await p.goto(url + 'index.html');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await p.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6773, 11.1302], [46.6400, 11.1500], [46.6879, 11.1111]],
    activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await gotoLink(p, url + 'index.html?slowRoute=3500#p=' + code);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  // the router held 3.5 s before it routes and at each of its three sections: wait for the third (Cancel before the
  // plan's time limit asks „Weiter warten?“)
  const third = await p.waitForFunction(() => window.__card.some((x) => x.rows?.some((r) => /^now:Section 3/.test(r))), null, { timeout: 60_000 }).then(() => true, () => false);
  await p.waitForTimeout(1000);
  const { log, now } = await p.evaluate(() => ({ log: window.__card, now: performance.now() }));
  const open = log.filter((x) => !x.gone);
  console.log('(the window: ' + open.map((x) => `${Math.round(x.t)} ${x.num} ${x.title} [${x.rows.join(', ')}] ${x.line}`).join(' ; ') + ')');
  check(open.length > 0 && open.every((x) => x.num === ''), 'long plan: the window all the way, never a percent number (VISION 2026-11-27)');
  check(open.some((x) => /Map for (your area|this place)/.test(x.title)) && open.some((x) => /Calculating the route/.test(x.title)),
    `long plan: the map's step, then the route's – one window (${[...new Set(open.map((x) => x.title))].join(' → ')})`);
  // the routing data says how much it is while it loads (owner 2026-12-25), one sum that never changes, nothing once it is there
  const sizes = [...new Set(open.map((x) => x.size))].filter(Boolean);
  check(sizes.length > 0 && new Set(sizes.map((x) => x.match(/(\d+) MB$/)?.[1])).size === 1 && open.at(-1).size === '',
    `long plan: the routing data's megabytes while it loads (${sizes.join(' → ')})`);
  check(open.every((x) => x.rows.length <= 3), `long plan: never more than 3 rows (${Math.max(...open.map((x) => x.rows.length))})`);
  const sections = [...new Set(open.flatMap((x) => x.rows).map((r) => r.match(/^now:Section (\d)$/)?.[1]).filter(Boolean))];
  check(sections.length >= 2 && third && open.some((x) => x.rows.includes('later:check')), `long plan: the legs move along as steps, the check after them (${sections.join(' → ')})`);
  check(open.every((x, i) => i === 0 || x.pct >= open[i - 1].pct), `long plan: the percent never goes back (${open.map((x) => x.pct).join(' ')})`);
  // never standing: no number longer than 10 s, unless the window says it takes longer
  const held = open.filter((x, i) => {
    if (i > 0 && open[i - 1].pct === x.pct) return false;
    let j = i + 1;
    while (j < log.length && !log[j].gone && log[j].pct === x.pct) j++;
    const until = log[j]?.t ?? now;
    return until - x.t > 10_000 && !log.slice(i, j).some((y) => /longer/.test(y.line ?? ''));
  });
  check(held.length === 0, `long plan: the number never stands (${held.map((x) => x.num + ' ' + x.title).join(' | ')})`);
  // what the planner promises here (web/engine/.../WebWait.kt): the route's step says how long it runs (the app's RouteWaitUi:
  // „running for m:ss“, „· about …“ only with the run's estimate); the map's step gives a time left only while no route is
  // attached yet (`inMap && hadRoute -> null` once it is) and only counting down (Countdown: a later estimate never raises it) –
  // whether it shows one at all, or „taking a bit longer…“ when the bar overruns its step, depends on how the held segment
  // downloads fall, so neither is a condition. „The time left once it can be estimated“ stays checked in areas-smoke (the map's
  // own wait: „no area built: the old window with „minutes left““).
  // since 2026-12-06 (Fassung C): no running number in the route's line any more – its time left, when the run has an estimate,
  // stands at the bar's right end and only counts down; past it the number goes and the line says „taking a bit longer…“
  const routeRows = open.filter((x) => /Calculating the route/.test(x.title));
  check(routeRows.length > 0 && routeRows.every((x) => !/\d/.test(x.line ?? '')), `long plan: the route's line carries no number (${[...new Set(routeRows.map((x) => x.line))].join(' · ')})`);
  const routeLeft = routeRows.map((x) => (x.left ?? '').match(/^(\d+) min$/)).filter(Boolean).map((m) => Number(m[1]));
  check(routeLeft.every((v, i) => i === 0 || v <= routeLeft[i - 1]), `long plan: a time left at the route's bar only counts down (${routeLeft.join(' → ')})`);
  // the time left stands at the bar's right end since 2026-12-06 („7 min“, Fassung C)
  const secsOf = (l) => { const m = (l ?? '').match(/^(\d+) min$/); return m ? Number(m[1]) * 60 : null; };
  const mapLeft = open.filter((x) => /Map for/.test(x.title)).map((x) => secsOf(x.left)).filter((v) => v != null);
  check(mapLeft.every((v, i) => i === 0 || v <= mapLeft[i - 1]), `long plan: a time left in the map's step only counts down (${mapLeft.join(' → ')})`);
  check(open.every((x) => !x.other), 'long plan: one wait – no wait box, no busy strip beside the window');
  // Cancel still stops the calculation (the worker is stopped – client.ts dropPlans)
  await p.click('#waitwin .wwcancel').catch(() => {});
  await p.waitForFunction(() => !document.getElementById('waitwin') && /calculation stopped/.test(document.getElementById('summary').textContent), null, { timeout: 10_000 }).catch(() => {});
  const after = await p.evaluate(() => ({ plan: !!window.__state.plan, line: document.getElementById('summary').textContent, card: !!document.getElementById('waitwin') }));
  check(!after.plan && !after.card && /calculation stopped/.test(after.line), `long plan: Cancel in the window stops the calculation (${JSON.stringify(after).slice(0, 160)})`);

  // the same wait once the routing data is here: Calculate fetches it again (Cancel stopped the worker), then Reverse
  // plans the same points on the data that is now here – the window comes for the route alone (after its second)
  await p.click('#planAnyway', { timeout: 10_000 }).catch(() => {});
  await p.waitForFunction(() => window.__state.plan && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
  await p.waitForFunction(() => !window.__map.isMoving() && !document.getElementById('waitwin'), null, { timeout: 60_000 }).catch(() => {});
  await p.waitForTimeout(1000);
  const from = await p.evaluate(() => window.__card.length);
  await p.click('#reverse', { timeout: 10_000 }).catch(() => {});
  const came = await p.waitForFunction(() => /Calculating the route/.test(document.querySelector('#waitwin .wwtitle')?.textContent ?? ''), null, { timeout: 30_000 }).then(() => true, () => false);
  const cameAt = Date.now();
  await p.waitForTimeout(4000);
  // the bar may stand 2 s before it creeps, by time, so on a slow machine its next whole percent can come after these 4 s:
  // it must move within the limit of „the number never stands“ above (10 s), not sooner
  await p.waitForFunction((n) => new Set(window.__card.slice(n).filter((x) => !x.gone).map((x) => x.pct)).size > 1, from, { timeout: 6_000 }).catch(() => {});
  console.log(`(without downloads: the percent's first move within ${((Date.now() - cameAt) / 1000).toFixed(1)} s)`);
  const second = (await p.evaluate((n) => window.__card.slice(n), from)).filter((x) => !x.gone);
  check(came && second.every((x) => x.num === '' && x.rows.length <= 3) && second.some((x) => x.rows.some((r) => /Section/.test(r))),
    `without downloads: the route's window – its percent, its legs as steps (${second.slice(-3).map((x) => `${x.num} [${x.rows.join(', ')}]`).join(' ; ')})`);
  check(second.every((x, i) => i === 0 || x.pct >= second[i - 1].pct) && new Set(second.map((x) => x.pct)).size > 1,
    `without downloads: the percent moves, never back (${second.map((x) => x.pct).join(' ')})`);
  await p.click('#waitwin .wwcancel').catch(() => {});
  await p.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 10_000 }).catch(() => {});
  check(errs.length === 0, `long plan: no page error (${errs.join(' | ')})`);
  await c.close();
}

// ---- 9b: ONE long leg (owner 2026-11-19, München → Hilden: „bereit in 5 s“ – then it hung for minutes): the routing
//      data comes quickly (most of the bar), then the router works on the one leg without a word (?slowRoute holds the
//      worker 15 s before it routes). The time left never claims less than that hold still needs – no number, or
//      „taking a bit longer…“, until the leg is measured ----
{
  const HOLD = 15_000;
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await c.route('**/maps/v1/**', (r) => r.fulfill({ status: 503, body: '' }));
  await c.addInitScript(() => {
    window.__card = [];
    setInterval(() => {
      const el = document.getElementById('waitwin');
      const now = el ? { pct: Number(el.dataset.pct), rows: [...el.querySelectorAll('.wwsteps li')].map((l) => l.className + ':' + l.querySelector('.lab').textContent),
        line: el.querySelector('.wwline')?.textContent ?? '' } : null;
      const key = JSON.stringify(now);
      const last = window.__card.at(-1);
      if (!last || last.key !== key) window.__card.push({ key, t: performance.now(), ...(now ?? { gone: true }) });
    }, 50);
  });
  const p = await c.newPage();
  const errs = [];
  p.on('pageerror', (e) => errs.push(String(e)));
  await p.goto(url + 'index.html');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await p.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6879, 11.1111]],
    activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: null }));
  await gotoLink(p, url + `index.html?slowRoute=${HOLD}#p=` + code);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  // the leg ran, the check began (the worker's second hold) – the leg's part is over
  const legOver = await p.waitForFunction(() => window.__card.some((x) => x.rows?.some((r) => /^now:checking/.test(r))), null, { timeout: 90_000 }).then(() => true, () => false);
  const log = (await p.evaluate(() => window.__card)).filter((x) => !x.gone);
  const inLeg = log.filter((x) => x.rows.some((r) => /^now:Section 1/.test(r)));
  const end = log.find((x) => x.rows.some((r) => /^now:checking/.test(r)))?.t ?? 0;
  console.log('(one long leg: ' + inLeg.map((x) => `${Math.round((end - x.t) / 1000)} s before its end: ${x.pct} % "${x.line}"`).join(' ; ') + ')');
  // the most seconds a line can mean ("about 5 seconds left" → 5, minutes rounded → +29 s)
  const claimed = (l) => { const s = /about (\d+) seconds? left/.exec(l); if (s) return Number(s[1]); if (/about 1 minute left/.test(l)) return 89;
    const m = /about (\d+) minutes left/.exec(l); return m ? Number(m[1]) * 60 + 29 : null; };
  const lies = inLeg.filter((x) => claimed(x.line) != null && claimed(x.line) + 5 < (end - x.t) / 1000);
  check(legOver && inLeg.length > 0, `one long leg: the window shows the leg as its step (${inLeg.length} pictures)`);
  check(lies.length === 0, `one long leg: the time left never claims less than the leg still needs (${lies.map((x) => `"${x.line}" ${Math.round((end - x.t) / 1000)} s before its end`).join(' | ')})`);
  check(errs.length === 0, `one long leg: no page error (${errs.join(' | ')})`);
  await p.click('#waitwin .wwcancel').catch(() => {});
  await c.close();
}

// ---- 10: the wait window's end (review 2026-11-19): (a) a plan that fails never shows 100 % and teaches no shares;
//      (b) a shared link's job ends when the engine is not there (the window does not stay for good); (c) after Cancel a late
//      progress callback of the stopped run does not start the wait again, and a new route gets its window although another
//      job (here a held map job) is still open ----
const LINK = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau
const winTracker = () => {
  window.__pcts = [];
  setInterval(() => { const el = document.getElementById('waitwin'); if (el) window.__pcts.push(Number(el.dataset.pct)); }, 30);
};
// what a wait taught: the stored shares that differ from the untouched defaults (a wait of map tiles alone that ends
// meanwhile writes the defaults back by itself – that is nothing learned from the route run), and from what the link's
// first wait had taught the page before ([planFromLink] notes it: the page keeps those values and writes them back)
const UNTAUGHT = { mapSteps: 'v1:0.3000,0.5000,0.2000', routePart: 'p1:0.3000', routeCheck: 'r1:0.1000' };
const learned = async (p) => (await p.evaluate(() => Object.keys(localStorage).filter((k) => k.startsWith('onpath.progress.')).map((k) => [k, localStorage.getItem(k)])))
  .filter(([k, v]) => UNTAUGHT[k.replace('onpath.progress.', '')] !== v && taughtByLink.get(p)?.[k] !== v).map(([k, v]) => k + '=' + v);
const taughtByLink = new WeakMap();
const planFromLink = async (c) => {
  const p = await c.newPage();
  await gotoLink(p, url + 'index.html#p=' + LINK);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready' && document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
  // the first map's wait is over too – its tiles teach the map's shares when they end (rightly); on a slow runner they can
  // take over a minute, and a wait still open here would write them during the step below (CI 2026-11-21: mapSteps
  // learned in „a failed plan“). So the shares are cleared only once no wait is open.
  const over = await p.waitForFunction(() => !document.getElementById('waitwin') && !window.__wait.overlay().active, null, { timeout: 240_000 }).then(() => true, () => false);
  check(over, 'the link\'s first wait is over before the wait checks start');
  taughtByLink.set(p, await p.evaluate(() => { const was = {};
    for (const k of Object.keys(localStorage)) if (k.startsWith('onpath.progress.')) { was[k] = localStorage.getItem(k); localStorage.removeItem(k); }
    return was; }));
  return p;
};
// every end of a wait from here on: finished or not, the route run part of it ([plan]), and what it wrote
const recordEnds = (p) => p.evaluate(() => { const o = window.__wait.overlay(); window.__ends = []; window.__planIn = false;
  const plan = o.plan.bind(o); o.plan = (run, ...a) => { if (run) window.__planIn = true; return plan(run, ...a); };
  const begin = o.begin.bind(o); o.begin = () => { if (o.planIn) window.__planIn = true; return begin(); };
  const end = o.end.bind(o);
  o.end = (f) => { const inPlan = window.__planIn; window.__planIn = false; const r = end(f);
    window.__ends.push({ f, plan: inPlan, ls: Object.keys(localStorage).filter((k) => k.startsWith('onpath.progress.')).map((k) => k + '=' + localStorage.getItem(k)) }); return r; }; });
// nothing of the route is learned at all; the map's shares only by a map wait of its own that finished
const onlyMapLearned = (ls, ends) => ls.every((x) => x.startsWith('onpath.progress.mapSteps=')) && (ls.length === 0 || ends.some((e) => !e.plan && e.f));
{ // (a)
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await c.addInitScript(winTracker);
  const p = await planFromLink(c);
  // the plan is asked, the window comes (the three faces: from 5 s – the run lasts 6.5 s, was 3 s with the window at 400 ms), the plan then fails
  await p.evaluate(() => { window.__pcts = [];
    window.__engine.plan = (pts, a, s, pin, onProgress) => new Promise((res) => { onProgress({ phase: 'download', done: 10, bytes: 1000 }); setTimeout(() => res({ ok: false, error: 'boom' }), 6500); }); });
  // every end of a wait from here on: finished or not, and what it wrote (a map wait of its own that starts later – tiles
  // on a slow runner – rightly teaches the map's shares; CI 2026-11-21 twice: mapSteps learned beside the failed plan)
  // [plan]: the route run was part of that wait (overlay.plan with a run while it was open) – CI 2026-11-21: a map wait
  // of its own can end (finished, teaching the map's shares) after the click, before the failed plan's wait ends
  await recordEnds(p);
  await p.click('#reverse');
  const came = await p.waitForSelector('#waitwin', { timeout: 10_000 }).then(() => true, () => false);
  await p.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 10_000 }).catch(() => {});
  await p.waitForTimeout(1000);
  const r = await p.evaluate(() => ({ max: Math.max(0, ...window.__pcts), left: !!document.getElementById('waitwin'), err: document.getElementById('status').classList.contains('error') }));
  const ends = await p.evaluate(() => window.__ends);
  const ls = await learned(p);
  check(came && r.max < 100 && !r.left, `a failed plan: the window never shows 100 % (${JSON.stringify(r)}, came ${came})`);
  // the failed plan's wait (the wait the route run was part of) ends unfinished; a map wait of its own may end around it
  const planEnds = ends.filter((e) => e.plan);
  check(planEnds.length > 0 && planEnds.every((e) => e.f === false), `a failed plan: its wait ends unfinished (${JSON.stringify(ends)})`);
  check(onlyMapLearned(ls, ends), `a failed plan: no learned shares written (${ls.join(' ')}; ends ${JSON.stringify(ends.map((e) => e.f))})`);
  await c.close();
}
{ // (b)
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await c.route('**/engine/*.wasm*', (r) => r.abort('connectionrefused')); // no engine at all: the link cannot be opened
  const p = await c.newPage();
  await gotoLink(p, url + 'index.html#p=' + LINK);
  const err = await p.waitForFunction(() => /route planner could not be loaded/.test(document.getElementById('status').textContent), null, { timeout: 60_000 }).then(() => true, () => false);
  await waitUntil(async () => !(await p.evaluate(() => !!document.getElementById('waitwin'))));
  const r = await p.evaluate(() => ({ win: !!document.getElementById('waitwin'), line: document.getElementById('status').textContent }));
  check(err && !r.win, `engine not there: the error line shows and the link's wait window is gone (${JSON.stringify(r)})`);
  // never a raw key on the page (donald 2026-12-05: „HIKE“ / „BIKE_TOURING“ in Meine Touren after the engine fetch broke):
  // the plan sheet, Meine Touren with its activity filter open, the map's lines
  const RAW = /\b(HIKE|BIKE_TOURING|MTB|ROAD_BIKE|GRAVEL|BIKE|[a-z]+_[a-z0-9]+(_[a-z0-9]+)*)\b/;
  const shown = async () => p.evaluate(() => document.body.innerText);
  const raw = [];
  const look = async (where) => { const m = RAW.exec(await shown()); if (m) raw.push(`${where}: ${m[0]}`); };
  await look('the page');
  await p.click('#menuPlans').catch(() => {}); await p.waitForTimeout(800); await look('Meine Touren');
  await p.click('#planList .actchip, #routeChips .actchip, .actchip').catch(() => {}); await p.waitForTimeout(500); await look('the activity filter');
  check(!raw.length, `engine not there: no raw key anywhere (${raw.join(' · ') || 'none'})`);
  await c.close();
}
for (const hold of [false, true, 'own map wait', 'own map wait, slow link']) { // (c) [hold]: another job (the map's tiles, say) is still open when Cancel is pressed
  // 'own map wait': the link's first wait taught the map's shares (a slow runner's), and a short map wait of its own ends
  // after Cancel: it writes those shares back (progressmemory.ts keeps them for the page) – the stopped run taught nothing
  // (CI 2026-11-29 and -30: red by exactly this, at random)
  // 'slow link': on a slow runner the link's first wait (map and route) rightly taught the route's part too, the page keeps
  // it and the map wait writes it back (train 2107) – here it is there from the start, as such a wait leaves it
  const slow = hold === 'own map wait, slow link', own = slow || hold === 'own map wait', held = hold === true;
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  if (slow) await c.addInitScript(() => localStorage.setItem('onpath.progress.routePart', 'p1:0.2136'));
  const p = await planFromLink(c);
  if (own) {
    await p.evaluate(async () => { const o = window.__wait.overlay(), ms = (n) => new Promise((r) => setTimeout(r, n));
      o.job('own', 0, 100, 'map', false); o.areas([{ id: 'own', state: 'building', progress: 0.1, eta: 3 }]); await ms(2400);
      o.areas([{ id: 'own', state: 'ready', progress: 1 }]); await ms(700); o.finish('own'); o.areas([]); await ms(700); });
    const taught = await learned(p);
    check(taught.length === 1 && taught[0].startsWith('onpath.progress.mapSteps='), `Cancel with a map wait of its own: the first wait taught the map's shares (${taught.join(' ')})`);
  }
  await recordEnds(p);
  if (held) await p.evaluate(() => window.__wait.overlay().job('hold', 0, 100, 'map', false));
  await p.evaluate(() => { // Cancel's answer from the worker is late, and the stopped run reports once more meanwhile
    const e = window.__engine, call = e.call.bind(e);
    window.__late = 0; window.__realPlan = e.plan.bind(e);
    e.plan = (pts, a, s, pin, cb) => { window.__cb = cb; cb({ phase: 'download', done: 10, bytes: 1000 }); return new Promise(() => {}); }; // routes for good
    e.call = (fn, ...a) => fn === 'planCancel' ? new Promise((ok, no) => {
      setTimeout(() => { window.__cb({ phase: 'download', done: 50, bytes: 1000 }); window.__late++; }, 500);
      setTimeout(() => call(fn, ...a).then(ok, no), 1500);
    }) : call(fn, ...a);
  });
  // another plan opened from a link (an opened plan is no edit, Cancel does not undo it – it keeps the points and says so)
  const code2 = await p.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6879, 11.1111]], activity: 'HIKE', sac: 3, pinned: [], names: {}, title: null }));
  await replacing(p, () => p.evaluate((c2) => { location.hash = '#p=' + c2; }, code2));
  await p.waitForSelector('#waitwin .wwcancel', { timeout: 30_000 });
  await p.evaluate(() => { for (const k of Object.keys(localStorage)) if (k.startsWith('onpath.progress.')) localStorage.removeItem(k); window.__ends = []; });
  await p.click('#waitwin .wwcancel');
  await p.waitForFunction(() => window.__late > 0, null, { timeout: 5000 }).catch(() => {});
  await p.waitForTimeout(150); // Cancel's answer is still on its way (planning goes on): the stopped run's late report is in
  const ghost = await p.evaluate(() => ({ active: window.__wait.overlay().active, late: window.__late, planning: window.__state.planning }));
  await p.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 10_000 }).catch(() => {});
  if (own) await p.evaluate(async () => { const o = window.__wait.overlay(); o.job('own', 0, 100, 'map', false); await new Promise((r) => setTimeout(r, 150)); o.finish('own'); });
  await p.waitForTimeout(500); // stays off: nothing learned from the stopped run
  const ls = await learned(p), ends = await p.evaluate(() => window.__ends);
  if (!held) check(ghost.late > 0 && !ghost.active, `Cancel: a late report of the stopped run does not start the wait again (${JSON.stringify(ghost)})`);
  const what = held ? ' with another job open' : slow ? ' with a map wait of its own after a slow link' : own ? ' with a map wait of its own' : '';
  // the stopped run's wait ends unfinished; a map wait of its own may finish around it
  const planEnds = ends.filter((e) => e.plan);
  check(planEnds.length > 0 && planEnds.every((e) => !e.f), `Cancel${what}: the stopped run's wait ends unfinished (${JSON.stringify(ends.map((e) => ({ f: e.f, plan: e.plan })))})`);
  if (own) check(ls.length === 1 && ends.some((e) => !e.plan && e.f), `Cancel${what}: the map wait did end and wrote the map's shares back (${ls.join(' ')})`);
  check(onlyMapLearned(ls, ends), `Cancel${what}: nothing learned from the stopped run (${ls.join(' ')})`);
  await p.evaluate(() => { window.__engine.plan = (pts, a, s, pin, cb) => { cb({ phase: 'download', done: 10, bytes: 1000 }); return new Promise(() => {}); }; });
  await p.click('#planAnyway', { timeout: 10_000 });
  const again = await p.waitForSelector('#waitwin', { timeout: 20_000 }).then(() => true, () => false);
  check(again, `Cancel, then Calculate${held ? ' with another job still open' : own ? ' after a map wait of its own' : ''}: the new route gets its window`);
  await c.close();
}

{ // (d) a click queued while the route runs, then Cancel (review 2026-11-20): the take-back runs in edit order – the
  // click's point is never lost (before, planCancel undid the run's edit at once and the click's commit then cleared Redo)
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const p = await planFromLink(c);
  await p.evaluate(() => {
    const e = window.__engine, call = e.call.bind(e);
    window.__realPlan = e.plan.bind(e);
    e.plan = (pts, a, s, pin, cb) => { cb({ phase: 'download', done: 10, bytes: 1000 }); return new Promise(() => {}); }; // routes for good
    e.call = (fn, ...a) => fn === 'holdOnMap' ? new Promise((ok, no) => setTimeout(() => call(fn, ...a).then(ok, no), 1500)) : call(fn, ...a);
  });
  await p.click('#reverse'); // an edit: its run is what Cancel would take back
  await p.waitForSelector('#waitwin .wwcancel', { timeout: 30_000 });
  const n0 = await p.evaluate(() => window.__state.points.length);
  await p.evaluate(() => {
    window.__engine.plan = window.__realPlan; // the click's own run routes for real
    const m = window.__map, c0 = m.getCenter(), at = { lng: c0.lng + 0.01, lat: c0.lat + 0.01 };
    m.fire('click', { lngLat: at, point: m.project(at), originalEvent: new MouseEvent('click') });
  });
  await p.click('#waitwin .wwcancel');
  await p.waitForFunction((n) => window.__state.points.length === n + 1, n0, { timeout: 15_000 }).catch(() => {});
  await p.waitForTimeout(2500); // stays off: the queued point stays
  const n1 = await p.evaluate(() => window.__state.points.length);
  check(n1 === n0 + 1, `a click queued before Cancel: its point stays (${n0} → ${n1})`);
  await p.click('#undo');
  // undo / redo go through the engine's history: each waited for (up to 30 s), not read after a fixed 800 ms
  await p.waitForFunction((n) => window.__state.points.length === n, n0, { timeout: 30_000 }).catch(() => {});
  const n2 = await p.evaluate(() => window.__state.points.length);
  await p.click('#redo').catch(() => {});
  await p.waitForFunction((n) => window.__state.points.length === n + 1, n0, { timeout: 30_000 }).catch(() => {});
  const n3 = await p.evaluate(() => window.__state.points.length);
  check(n2 === n0 && n3 === n0 + 1, `… and Undo / Redo take exactly that click (${n2}, ${n3})`);
  await c.close();
}

// ---- 4: no WasmGC ----
for (const [locale, want] of [['de-DE', 'zu alt'], ['en-US', 'too old']]) {
  const c = await browser.newContext({ locale });
  await c.addInitScript(() => { // a browser without WebAssembly GC (Safari < 18.2)
    const orig = WebAssembly.validate;
    WebAssembly.validate = (b) => (b.byteLength === 15 ? false : orig(b));
  });
  const p = await c.newPage();
  await p.goto(url + 'index.html');
  const shown = await p.waitForSelector('.nowebgl[role=alert]', { timeout: 30_000 }).then(() => true, () => false);
  const text = shown ? await p.textContent('.nowebgl') : '';
  check(shown && text.includes(want) && text.includes('18.2'), `${locale}: no WasmGC → "browser too old" page ("${text.trim().slice(0, 50)}…")`);
  check(!(await p.$('#map')), `${locale}: no planner is started`);
  await c.close();
}
// another plan opened while the shown one has its numbers (donald 2026-12-06, a synced plan opened while the map loaded):
// until the new route is there, the sheet never shows the old route's length, climb or time – no one else's numbers
{
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const p = await c.newPage();
  await p.goto(url + 'index.html?slowRoute=2500');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const enc = (pts) => p.evaluate((pts) => window.__engine.encode({ points: pts, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }), pts);
  const A = await enc([[46.6700, 11.1600], [46.6773, 11.1302]]), B = await enc([[46.6400, 11.1500], [46.6879, 11.1111]]);
  await replacing(p, () => p.evaluate((a) => { location.hash = 'p=' + a; }, A));
  await p.waitForFunction(() => document.body.dataset.planning !== '1' && !!document.querySelector('#summary .dist'), null, { timeout: 120_000 });
  const shownA = await p.evaluate(() => document.querySelector('#summary').innerText);
  await replacing(p, () => p.evaluate((b) => { location.hash = 'p=' + b; }, B));
  // from the moment the opened plan's points are on the map (what is shown is the new plan)
  await p.waitForFunction(() => Math.abs((window.__state.points[0]?.lat ?? window.__state.points[0]?.[0] ?? 0) - 46.64) < 0.001, null, { timeout: 30_000 }).catch(() => {});
  const seen = [];
  for (let k = 0; k < 40; k++) {
    const now = await p.evaluate(() => ({ t: document.querySelector('#summary').innerText, done: document.body.dataset.planning !== '1' && window.__state.plan != null }));
    seen.push(now.t);
    if (now.done && now.t !== shownA && k > 5) break;
    await p.waitForTimeout(100);
  }
  const stale = seen.filter((t) => t === shownA).length;
  check(stale === 0, `another plan opened: never the old route's numbers meanwhile (${stale} of ${seen.length} looks showed "${shownA.replace(/\s+/g, ' ').slice(0, 40)}")`);
  await c.close();
}
// more points than a plan holds (PlanCode.MAX_POINTS, Chriss 2026-12-08): Save stores nothing and the line says why –
// never the first points alone (a 2706 km ride came back with its first 500)
{
  const c = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const p = await c.newPage();
  await p.goto(url + 'index.html?lang=en');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const before = await p.evaluate(async () => (await window.__sync.list(window.__sync.open)).length);
  await p.evaluate(() => { window.__state.points = Array.from({ length: 1001 }, (_, i) => [46.6 + i * 0.0005, 11.1 + (i % 2) * 0.0005]);
    window.__state.meta = window.__state.points.map(() => ({ pinned: false })); window.__render(); });
  await p.click('#menuSavePlan').catch(() => {});
  const said = await p.waitForFunction(() => /at most 1000 route points\. Delete at least 1 point to save/.test(document.getElementById('status')?.textContent ?? ''), null, { timeout: 15_000 })
    .then(() => true, () => false);
  await p.waitForTimeout(1000); // stays off: nothing stored, no name dialog
  const after = await p.evaluate(async () => ({ n: (await window.__sync.list(window.__sync.open)).length, dialog: !!document.querySelector('dialog.savename[open]') }));
  check(said && after.n === before && !after.dialog, `a plan of 1001 points: Save stores nothing and says why (said ${said}, routes ${before} → ${after.n}, dialog ${after.dialog})`);
  await c.close();
}
await browser.close(); server.close();
process.exit(fails.length ? 1 : 0);
