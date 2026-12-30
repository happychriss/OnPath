// The plan sheet's three steps on both widths (owner 2026-10-30, option A; docs/design/web-planner.md – the app's
// PlanSize): small = summary row (chip, time, distance, ↑/↓, badge, chevron, a compact Share) + ⇅ Reverse · ↻ Round trip, profile = + profile,
// points = + Points. Grab handle (the app's handle tap), chevron (Show more / Show less), a click on the summary, Arrow
// keys; remembered after a reload; the camera fit leaves the sheet free (also the toolbar's "Show whole route" after a
// pan / zoom away, in the small and Points step, with a GPX track); the found place's menu (app 6714ad6f), the GPX track panel and the
// header without Send to phone / Pair phone. Needs only the rd5 (CI); the online search is a fake answer.
// Usage: node test/sheet-smoke.mjs [segmentsDir] [screenshotDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { waitUntil } from './waittrue.mjs';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start, finish } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const shots = path.resolve(process.argv[3] ?? path.join(here, '../../engine/build/sheet'));
fs.mkdirSync(shots, { recursive: true });
const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau, "Waalweg"
const { server, url, browser, check, fails, errors } = await start({ segments });
const online = { type: 'FeatureCollection', features: [{ type: 'Feature', geometry: { type: 'Point', coordinates: [11.2585, 46.7006] },
  properties: { name: 'Ifinger', osm_key: 'natural', osm_value: 'peak', state: 'Trentino-Südtirol', country: 'Italien' } }] };
// a far result (owner 2026-10-30: a Hilden address picked online was not centred, its card far from it)
const far = { type: 'FeatureCollection', features: [{ type: 'Feature', geometry: { type: 'Point', coordinates: [6.9348, 51.1675] },
  properties: { name: 'Warrington-Platz', osm_key: 'place', osm_value: 'square', city: 'Hilden', country: 'Deutschland' } }] };

const settle = (page) => page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 30_000 }).then(() => page.waitForTimeout(300));
/** Every route point, the planned line and a shown GPX track (map coordinates) inside the free map room: in the map,
 *  outside the plan sheet and the top bar. */
const freeRoom = (page) => page.evaluate(() => {
  const m = window.__map, st = window.__state, track = window.__gpx.shown;
  const map = m.getContainer().getBoundingClientRect();
  const sheet = document.getElementById('sheet').getBoundingClientRect(), bar = document.getElementById('topbar').getBoundingClientRect();
  // the search's own pill beside the tool pill (wide, Chriss 2026-12-11); hidden it has no box
  const sp = document.getElementById('searchPill'), pill = sp && !sp.hidden ? sp.getBoundingClientRect() : { left: 0, right: -1, top: 0, bottom: -1 };
  const ll = (a) => a.map(([la, lo]) => [lo, la]);
  const pts = [...ll(st.points), ...(st.plan?.legs ?? []).flatMap((l) => ll(l.points)), ...(track ? ll(track.segments.flat()) : [])];
  const inside = (p, r) => p.x >= r.left && p.x <= r.right && p.y >= r.top && p.y <= r.bottom;
  const bad = pts.map((c) => { const p = m.project(c); return { x: p.x + map.left, y: p.y + map.top }; })
    .filter((p) => !(p.x >= map.left + 4 && p.x <= map.right - 4 && p.y >= map.top + 4 && p.y <= map.bottom - 4) || inside(p, sheet) || inside(p, bar) || inside(p, pill));
  return { n: pts.length, bad: bad.length, first: bad[0] && { x: Math.round(bad[0].x), y: Math.round(bad[0].y) }, zoom: +m.getZoom().toFixed(1) };
});
/** Waits until the sheet's height has not changed for 300 ms (its step animation is over). */
async function sheetStill(page) {
  let last = -1;
  for (let i = 0; i < 40; i++) {
    const h = await page.evaluate(() => Math.round(document.getElementById('sheet').getBoundingClientRect().height));
    if (h === last) return;
    last = h; await page.waitForTimeout(300);
  }
}
/** "Show whole route" after the map was moved away: pan + zoom far off, click (or Enter), every point in the free room. */
async function checkFit(page, P, how = 'click') {
  await sheetStill(page); // a step change still growing the sheet would give the fit an old height (seen under load)
  await page.evaluate(() => window.__map.jumpTo({ center: [11.45, 46.42], zoom: 16 }));
  await settle(page);
  check((await freeRoom(page)).bad > 0, `${P} moved away: the route is out of view`);
  if (how === 'enter') { await page.focus('#fitRoute'); await page.keyboard.press('Enter'); } else await page.click('#fitRoute');
  // under load the camera may not have started yet – wait for the move to begin (≤ 1 s), then for it to end
  await page.waitForFunction(() => window.__map.isMoving(), null, { timeout: 1_000 }).catch(() => {});
  await settle(page);
  const r = await freeRoom(page);
  check(r.n >= 2 && r.bad === 0, `${P} "Show whole route" (${how}): all ${r.n} points in the free map room, clear of sheet and top bar (zoom ${r.zoom}${r.bad ? `, ${r.bad} outside, e.g. ${JSON.stringify(r.first)}` : ''})`);
}

async function open(vp, phone) {
  const ctx = await browser.newContext({ viewport: vp, isMobile: phone, hasTouch: phone });
  await ctx.route('**/search/v1/**', (r) => r.fulfill({ body: JSON.stringify(/hilden/i.test(r.request().url()) ? far : online), contentType: 'application/json' }));
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); if (process.env.DEBUG && /\[(search|map)\]/.test(m.text())) console.log('  page:', m.text()); });
  await gotoLink(page, url + 'index.html#p=' + CODE);
  await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
  await page.click('#appHintLine .x').catch(() => {}); // the one line about the app (a shared link) – the step sizes without it
  return { ctx, page };
}
const step = (page) => page.getAttribute('#sheet', 'data-step');
const shown = async (page) => Object.fromEntries(await Promise.all(['#summary .big', '#summary .time', '#profile svg', '#points', '#share', '#handle', '#sheetStep']
  .map(async (s) => [s, await page.isVisible(s)])));

for (const [name, vp, phone] of [['desktop', { width: 1440, height: 900 }, false], ['phone', { width: 390, height: 844 }, true]]) {
  const { ctx, page } = await open(vp, phone);
  const P = `${name}:`;
  // plan sheet A (owner 2026-11-07): open on start at every width (points and profile – „beim Start Punkte und Profil
  // zeigen, man kann ihn zuklappen“); the chevron collapses it, remembered; wide = the profile along the map's bottom edge
  // a shared link on a phone peeks (owner 2026-11-13: the route on the map is the main thing; test/phonelink-smoke.mjs)
  check(await step(page) === (phone ? 'small' : 'points'), `${P} first step without storage = ${phone ? 'small (a link on a phone)' : 'open (points and profile)'}`);
  check(phone ? await page.isVisible('#handle') && await page.isVisible('#sheetStep') : !(await page.isVisible('#handle')) && await page.isVisible('#sheetStep'),
    `${P} ${phone ? 'grab handle and chevron visible' : 'the chevron collapses the side panel (no handle)'}`);
  // the facts first of all (owner 2026-11-07: „Routenlänge und Höhen ↑/↓ als oberstes“): length · ↑ ↓ above the chip
  const facts = await page.evaluate(() => ({ head: document.querySelector('#summary .headline')?.textContent ?? '',
    above: document.querySelector('#summary .headline').getBoundingClientRect().bottom <= document.getElementById('activityChip').getBoundingClientRect().top + 1 }));
  check(/^\s*(\d+:\d\d h|\d+ min)\s+[\d.,]+ km\s*↑ [\d.,]+ m\s+↓ [\d.,]+ m/.test(facts.head) && facts.above, `${P} first line = time · length · ↑ over ↓, above the activity (${facts.head.trim()})`);
  const header = await page.textContent('#header');
  check(!/Send to phone/.test(header) && /Import GPX/.test(await page.textContent('#mainMenu')) && /Connect phone/.test(header),
    `${P} header without Send to phone, with "Connect phone" (Chriss 2026-12-10)`);
  // the sheet in groups (Chriss 2026-12-10): Share beside the tour's name / numbers (top right), the difficulty under the
  // numbers, the activity · Umkehren · Rundtour as one row of quiet tonal pills, no „Als Mehrtagestour planen“ in the sheet
  const grp = await page.evaluate(() => { const r = (id) => document.getElementById(id)?.getBoundingClientRect();
    const sum = document.querySelector('#planName:not([hidden]), #summary .headline').getBoundingClientRect(), sh = r('share'), chip = r('activityChip'), rev = r('reverse'), loop = r('roundTrip'), badge = document.querySelector('#props .badge')?.getBoundingClientRect();
    const bg = (id) => getComputedStyle(document.getElementById(id)).backgroundColor;
    return { shareTop: sh && sum && sh.left >= sum.right - 1 && sh.top < sum.top + 40, badge: !!badge && badge.top >= document.querySelector('#summary .headline').getBoundingClientRect().bottom,
      row: !!(chip && rev && loop) && Math.abs(chip.top - rev.top) < 30 && Math.abs(rev.top - loop.top) < 30 && chip.top > sum.bottom - 1,
      pills: ['activityChip', 'reverse', 'roundTrip', 'share'].every((id) => bg(id) === bg('activityChip')) && bg('activityChip') !== 'rgba(0, 0, 0, 0)',
      noTourBtn: !document.getElementById('planAsTour') };
  });
  if (!phone) check(grp.shareTop && grp.badge && grp.row && grp.pills && grp.noTourBtn,
    `${P} sheet groups: Share top right beside the numbers, the difficulty under them, Wandern · Umkehren · Rundtour one row of pills in one fill, no „Plan as multi-day tour“ in the sheet (${JSON.stringify(grp)})`);
  // „Fähren meiden“ shows while it is on (Chriss 2026-12-10, a setting that changes the route quietly must show): off – no
  // line; on (the activity menu) – „Ferries avoided ✕“ under the numbers; its ✕ turns it off again
  check(await page.isHidden('#ferryLine'), `${P} ferries allowed: no ferry line`);
  await page.click('#activityChip'); await page.click('#activityMenu [data-ferries]'); await page.keyboard.press('Escape');
  await page.waitForSelector('#ferryLine:not([hidden])', { timeout: 5_000 }).catch(() => {});
  check(await page.isVisible('#ferryLine') && (await page.textContent('#ferryLine')).includes('Ferries avoided') && await page.getAttribute('#ferryOff', 'aria-label') === 'Allow ferries again',
    `${P} ferries avoided: the line „Ferries avoided ✕“`);
  await page.click('#ferryOff');
  await page.waitForSelector('#ferryLine[hidden]', { state: 'attached', timeout: 5_000 }).catch(() => {});
  await page.click('#activityChip');
  const ferriesSwitch = await page.getAttribute('#activityMenu [data-ferries]', 'aria-checked');
  await page.keyboard.press('Escape');
  check(await page.isHidden('#ferryLine') && ferriesSwitch === 'false', `${P} its ✕: ferries allowed again (the menu's switch off), the line gone (${ferriesSwitch})`);
  await page.waitForFunction(() => document.body.dataset.planning !== '1' && !!document.querySelector('#summary .big'), null, { timeout: 120_000 }).catch(() => {});
  if (!phone) check(await page.getAttribute('#menuMultiDay', 'title') === 'Plan as multi-day tour', `${P} with a plan open the header's Multi-day tour makes it the trip (its tooltip, Chriss 2026-12-10)`);
  let s;
  if (!phone) {
    s = await shown(page);
    const order = await page.evaluate(() => { const top = (id) => document.getElementById(id).getBoundingClientRect().top;
      return [top('searchbox'), document.querySelector('#summary .headline').getBoundingClientRect().top, top('planActions'), top('points')]; });
    check(s['#points'] && !(await page.isVisible('#addDest')) && order.every((v, i) => i === 0 || v > order[i - 1]),
      `${P} the order: the search on top (Chriss 2026-12-13, D2), facts, plan row, then the points; no #addDest (${order.map(Math.round)})`);
    check(!s['#profile svg'] && await page.isVisible('#bigProfile .bpplot svg') && await page.isVisible('#bigProfile .bpclose'),
      `${P} the profile lies along the map's bottom edge (with ✕ to hide it), not in the panel`);
    const route = await page.evaluate(() => window.__map.getLayoutProperty('profile-steep', 'visibility') ?? 'none');
    check(route !== 'visible', `${P} the route stays plan blue while the bottom profile is there (${route})`);
    await page.screenshot({ path: path.join(shots, `${name}-sheet-a.png`) });
    // ✕ hides the bottom profile (remembered); the panel then shows the small one with a clear „⤢ Large profile“
    await page.click('#bigProfile .bpclose');
    const big = await page.locator('#profileBig').boundingBox().catch(() => null);
    check(!(await page.isVisible('#bigProfile')) && await page.isVisible('#profile svg') && big && big.height >= 44,
      `${P} ✕ hides the bottom profile; the panel's profile with „⤢ Large profile“ (${big ? Math.round(big.height) : '-'} px)`);
    await page.reload();
    await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
    check(!(await page.isVisible('#bigProfile')) && await page.isVisible('#profileBig'), `${P} the hidden profile stays hidden after a reload`);
    await page.click('#profileBig');
    check(await page.isVisible('#bigProfile .bpplot svg') && !(await page.isVisible('#profile svg')), `${P} „⤢ Large profile“ brings the bottom profile back`);
    // the chevron collapses the side panel to the facts, remembered; again → open
    await page.click('#sheetStep');
    s = await shown(page);
    check(await step(page) === 'small' && s['#summary .big'] && !s['#points'] && await page.evaluate(() => localStorage.getItem('onpath.sheetStep')) === 'small',
      `${P} chevron → collapsed to the facts (remembered)`);
    await page.reload();
    await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
    check(await step(page) === 'small', `${P} collapsed stays collapsed after a reload`);
    await page.click('#sheetStep');
    check(await step(page) === 'points', `${P} chevron again → open`);
  } else {
    s = await shown(page);
    check(await step(page) === 'small' && s['#summary .big'] && s['#summary .time'] && !s['#profile svg'] && !s['#points'],
      `${P} small: time, distance, ↑/↓ + badge; no profile, no Points`);
    check(s['#share'] && !(await page.isDisabled('#share')) && await page.getAttribute('#share', 'aria-label') === 'Share' && !(await page.$('#sheet button.primary')),
      `${P} small: Share active with two points, no big green button`);
    const sh = await page.locator('#sheet').boundingBox();
    check(sh.height < 230, `${P} small step is compact (${Math.round(sh.height)} px)`);
    check(/2 points/.test(await page.textContent('#sheetStep')) && await page.getAttribute('#sheetStep', 'aria-label') === '2 points',
      `${P} the chevron says „2 points“ (label + text)`);
    await page.screenshot({ path: path.join(shots, `${name}-small.png`) });
    await page.click('#handle');
    s = await shown(page);
    const pb = await page.locator('#profileBig').boundingBox().catch(() => null);
    check(await step(page) === 'points' && s['#points'] && s['#profile svg'] && await page.isVisible('#addDest') && pb && pb.height >= 44,
      `${P} handle → everything: points, + Add destination, profile with a clear „Large elevation profile“ row`);
    check(await page.getAttribute('#sheetStep', 'aria-label') === 'Show less', `${P} chevron says "Show less" when open`);
    await page.screenshot({ path: path.join(shots, `${name}-points.png`) });
    await page.click('#handle');
    check(await step(page) === 'small', `${P} handle again → small (two steps)`);
    await page.click('#summary .big');
    check(await step(page) === 'points', `${P} a click on the facts → open`);
    await page.click('#activityChip');
    check(await step(page) === 'points' && await page.isVisible('#activityMenu'), `${P} the chip opens its list, the step stays`);
    await page.keyboard.press('Escape');
    if (await page.isVisible('#activityMenu')) await page.click('body', { position: { x: 5, y: vp.height / 3 } }).catch(() => {});
    await page.focus('#handle');
    await page.keyboard.press('ArrowDown');
    check(await step(page) === 'small', `${P} Arrow down on the handle → small`);
    await page.keyboard.press('ArrowUp');
    check(await step(page) === 'points', `${P} Arrow up → open`);
    await page.focus('#sheetStep');
    await page.keyboard.press('Enter');
    check(await step(page) === 'small', `${P} Enter on the chevron → the other step`);
  }

  // remembered after a reload (phone); the camera fit keeps the route clear of the sheet
  await page.reload();
  await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
  await page.waitForTimeout(900); await page.waitForFunction(() => window.__map.isMoving(), null, { timeout: 1_000 }).catch(() => {}); await settle(page);
  if (phone) check(await step(page) === 'small' && await page.evaluate(() => localStorage.getItem('onpath.sheetStep')) === 'small', `${P} small step remembered after a reload`);
  const clear = await page.evaluate(() => { const r = document.getElementById('sheet').getBoundingClientRect();
    return [...document.querySelectorAll('.pin')].every((p) => { const b = p.getBoundingClientRect(); return b.right < r.left || b.left > r.right || b.bottom < r.top || b.top > r.bottom; }); });
  check(clear, `${P} after the fit both points are clear of the sheet`);

  check(!(await page.isDisabled('#fitRoute')) && await page.getAttribute('#fitRoute', 'aria-label') === 'Show whole route' && await page.getAttribute('#fitRoute', 'title') === 'Show whole route'
    && await page.evaluate(() => document.getElementById('fitRoute').previousElementSibling?.id === 'locate'), `${P} "Show whole route" active next to locate (label + tooltip)`);
  await checkFit(page, `${P} ${phone ? 'small step' : 'panel + bottom profile'}:`);
  if (!phone) {
    await checkFit(page, `${P} panel:`, 'enter');
    await page.evaluate(() => window.__map.easeTo({ padding: { top: 300, bottom: 50, left: 446, right: 90 }, duration: 0 }));
    await checkFit(page, `${P} after a left-over padding:`);
  } else {
    // the open sheet holds points, facts and profile – the map's fit is checked in the small step (above)
    await page.screenshot({ path: path.join(shots, `${name}-fit-route.png`) });
  }

  // a new error line shows in the small step (the app keeps route lines above its MINI step end)
  await page.evaluate(() => { const n = document.getElementById('notice'); n.hidden = false; n.textContent = '⚠ test'; });
  check(await page.isVisible('#notice'), `${P} the red route line is visible in the small step`);
  await page.evaluate(() => { document.getElementById('notice').hidden = true; });

  // the found place's menu still works in the small step (app 6714ad6f, owner 2026-11-13 "A mit Ausweich B"): a pick
  // opens the pin's hold menu by itself – above the pin (it moves with the map), else under it, else the same rows as a
  // card at the bottom (on a phone in place of the sheet) with the pin visible above it
  const MENU = '.holdpopup.pinmenu .pointmenu, #placecard.pinmenucard .pointmenu';
  const pick = async (q) => {
    await page.fill('#q', q);
    await page.waitForSelector('#results .hit', { timeout: 30_000 });
    await page.click('#results .hit');
    await page.waitForSelector(MENU, { timeout: 30_000 });
    await settle(page);
  };
  const menuGeom = () => page.evaluate(() => {
    const box = (e) => { if (!e || e.hidden || !e.offsetParent) return null; const r = e.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height }; };
    const pin = box(document.querySelector('.candidate'));
    return { pin, tip: pin && { x: pin.x + pin.w / 2, y: pin.y + pin.h - 4.2 }, popup: box(document.querySelector('.holdpopup.pinmenu')),
      card: box(document.querySelector('#placecard.pinmenucard')), sheet: box(document.getElementById('sheet')), bar: box(document.getElementById('topbar')) };
  });
  const rowsNow = () => page.$$eval(`:is(${MENU}) button`, (b) => b.map((x) => x.querySelector('.txt > span')?.textContent?.trim() ?? ''));
  const checkMenu = (g, what) => {
    if (g.popup) check(g.popup.y + g.popup.h <= g.pin.y + 2 || g.popup.y >= g.tip.y,
      `${what} the menu at the pin – above its head or under its tip (menu ${Math.round(g.popup.y)}..${Math.round(g.popup.y + g.popup.h)}, pin ${Math.round(g.pin.y)}..${Math.round(g.tip.y)})`);
    else check(!!g.card && g.card.y + g.card.h >= vp.height - 20 && g.tip.y <= g.card.y + 2 && g.pin.y >= (g.bar ? g.bar.y + g.bar.h - 2 : 0),
      `${what} the menu as a card at the bottom, the pin visible above it (${JSON.stringify({ card: g.card, pin: g.pin })})`);
  };
  // the map still loads something the whole time (a source held back): the line to the route comes all the same – it was
  // dropped for good when the place's answer came during the flight (web run 52752198795, slow mode)
  let release;
  const held = new Promise((ok) => { release = ok; });
  await page.route('**/held.geojson', async (r) => { await held; await r.fulfill({ body: '{"type":"FeatureCollection","features":[]}', contentType: 'application/json' }); });
  await page.evaluate(() => window.__map.addSource('held', { type: 'geojson', data: new URL('held.geojson', location.href).href }));
  await pick('Ifinger');
  const early = await page.evaluate(() => ({ loading: !window.__map.isStyleLoaded(), line: window.__map.getSource('candidate-join')?.serialize().data.features.length ?? 0 }));
  check(early.loading && early.line === 1, `${P} found place while the map loads: the dashed line to the route is there (${JSON.stringify(early)})`);
  release();
  await page.waitForFunction(() => window.__map.isSourceLoaded('held'), null, { timeout: 10_000 });
  await page.evaluate(() => window.__map.removeSource('held'));
  let g = await menuGeom();
  checkMenu(g, `${P} small step:`);
  if (phone) {
    if (g.card) check(await page.isHidden('#sheet'), `${P} the menu card stands in for the sheet`);
  } else {
    check(!!g.popup, `${P} wide map: the menu above the pin, not a card`);
    await page.evaluate(() => window.__map.panBy([-140, 70], { duration: 0 })); await settle(page);
    const g2 = await menuGeom();
    check(!!g2.popup && Math.abs(g2.popup.x - g.popup.x - 140) < 3 && Math.abs(g2.popup.y - g.popup.y + 70) < 3, `${P} the menu followed the point during the pan`);
    // a map click beside the menu closes it and adds nothing; the pin and its chip stay; Escape is Cancel: the pin goes too
    const pins = await page.locator('.pin').count();
    await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(vp.width - 120, Math.round(vp.height * 0.35)); // the map, not the profile along the bottom
    await page.waitForTimeout(400); // stays off: the menu stays closed, nothing added
    check(await page.locator(MENU).count() === 0 && await page.locator('.pin').count() === pins && await page.isVisible('.pinchip'),
      `${P} a map click beside the menu closes it (nothing added, pin and chip stay)`);
    await pick('Ifinger');
    await page.keyboard.press('Escape');
    check(await page.locator(MENU).count() === 0 && await page.locator('.candidate').count() === 0, `${P} Escape closes the menu, the pin goes`);
    // a far result after a move that left a padding behind (spot / gap "show"): in the free room, its menu at it
    await page.evaluate(() => window.__map.easeTo({ padding: { top: 90, bottom: 50, left: 446, right: 90 }, duration: 0 }));
    await pick('hilden warrington-platz');
    g = await menuGeom();
    checkMenu(g, `${P} far result (Hilden):`);
    check(g.tip.x > g.sheet.x + g.sheet.w && g.tip.y > g.bar.y + g.bar.h && g.tip.y < vp.height - 40, `${P} far result: the point is in the free map room (${JSON.stringify(g.tip)})`);
    await page.screenshot({ path: path.join(shots, `${name}-card-far.png`) });
    // the far place added: one question „… is about N km away“ (owner 2026-11-27 variant C) – or none when it routes in
    // time; Cancel takes the place back (its pin again), „Start from here“ starts a new plan there and ↶ brings the plan from before back – never forgotten
    {
      const before = await page.locator('.pin').count();
      await page.locator(`:is(${MENU}) button`).first().click();
      const asked = await page.waitForSelector('dialog.longroute.far', { timeout: 30_000 }).then(() => true).catch(() => false);
      if (asked) {
        const q = (await page.textContent('dialog.longroute')).replace(/\s+/g, ' ');
        check(/is about \d+ km away/.test(q) && !!(await page.$('#lrCancel')), `${P} far place added: one question with Cancel ("${q.trim()}")`);
        await page.click('#lrFresh');
        await page.waitForFunction(() => !document.querySelector('dialog.longroute') && document.querySelectorAll('.pin').length === 1, null, { timeout: 30_000 }).catch(() => {});
        check(await page.locator('.pin').count() === 1, `${P} Start from here: a new plan at the far place`);
        await page.click('#undo');
        await page.waitForFunction((n) => document.querySelectorAll('.pin').length === n, before, { timeout: 30_000 }).catch(() => {});
      }
      check(await page.locator('.pin').count() === before, `${P} far place: the plan from before is back (asked ${asked})`);
    }
    await page.keyboard.press('Escape');
  }
  // the found place's pin (the app's CandidateMarker, 2026-11-02): a route-blue pin, its name as a chip "Ifinger ›" under
  // it (hidden while the menu is open – the menu has the name on top), a thin dashed line to where adding it would join
  await pick('Ifinger');
  check(await page.locator('.pinchip').isHidden(), `${P} the name chip hides while the menu is open`);
  await page.screenshot({ path: path.join(shots, `${name}-card.png`) });
  // a click on the free map – no marker, control or POI there – closes the menu only
  const free = await page.evaluate(() => {
    const m = window.__map, c = m.getCanvas(), r = c.getBoundingClientRect(), layers = m.getStyle().layers.filter((l) => l.id.startsWith('poi-')).map((l) => l.id);
    for (let y = 40; y < r.height; y += 20) for (let x = 40; x < r.width - 40; x += 20) {
      const clear = [[0, 0], [-30, 0], [30, 0], [0, -30], [0, 30]].every(([dx, dy]) => document.elementFromPoint(r.x + x + dx, r.y + y + dy) === c);
      if (clear && !m.queryRenderedFeatures([[x - 30, y - 30], [x + 30, y + 30]], { layers }).length) return { x: r.x + x, y: r.y + y };
    }
    return null;
  });
  check(!!free, `${P} a free spot on the map beside the menu`);
  if (free) await page.mouse.click(free.x, free.y);
  // the chip shows again where it can be clicked: not under the footer (credits), the sheet or anything else – the
  // element at its centre is the chip itself (CI 2026-11-16: on a phone the taller menu with Merken / Zuhause pushed
  // the pin down to the credits)
  await page.waitForSelector('.pinchip', { state: 'visible', timeout: 10_000 }).catch(() => {});
  await settle(page);
  const onTop = await page.evaluate(() => {
    const c = document.querySelector('.pinchip'), r = c?.getBoundingClientRect();
    if (!r || r.height === 0) return { shown: false };
    const at = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
    return { shown: true, own: !!at && c.contains(at), at: at ? `${at.tagName}#${at.id}.${at.className}` : null, y: Math.round(r.top) };
  });
  check(onTop.own, `${P} after a click beside the menu the name chip is on top at its centre, not under the credits / sheet (${JSON.stringify(onTop)})`);
  const joinCount = () => page.evaluate(() => window.__map.getSource('candidate-join')?.serialize().data.features.length ?? 0);
  const cand = await page.evaluate(() => ({ pin: !!document.querySelector('.candidate svg path[fill="#1E3FAE"]'), chip: document.querySelector('.pinchip b')?.textContent,
    chipBelow: document.querySelector('.pinchip').getBoundingClientRect().y >= document.querySelector('.candidate').getBoundingClientRect().bottom - 6,
    chipH: document.querySelector('.pinchip').getBoundingClientRect().height, orange: !!document.querySelector('.searchring') }));
  check(cand.pin && cand.chip === 'Ifinger' && cand.chipBelow && cand.chipH >= 48 && !cand.orange && await joinCount() === 1,
    `${P} found place: blue pin, the name chip "Ifinger ›" below (≥ 48 px), a dashed line to the route (${JSON.stringify(cand)})`);
  // its chip opens the same menu again; „Abbrechen“ takes menu, pin and chip away
  await page.click('.pinchip');
  await page.waitForSelector(MENU, { timeout: 20_000 }).catch(() => {});
  const rows = await rowsNow(), cancel = await page.evaluate(() => window.__t('common_cancel'));
  check(rows.includes('Google Maps') && rows.includes(cancel), `${P} the chip opens the pin's menu again (${rows.join(' · ')})`);
  await page.locator(`:is(${MENU}) button`).filter({ hasText: cancel }).click();
  check(await page.locator(MENU).count() === 0 && await page.locator('.candidate').count() === 0 && await page.locator('.pinchip').count() === 0, `${P} Cancel: menu, pin and chip gone`);
  // the menu's first row adds the place where it fits (the app's PlaceAddMenu), menu, pin and preview line go; the step
  // is kept and the new route is fitted once it is there (the app's WholeRoute.fitAfterPlace, add-on 2)
  await pick('Ifinger');
  const before = await page.locator('.pin').count();
  const first = (await rowsNow())[0];
  await page.locator(`:is(${MENU}) button`).first().click();
  check(await page.locator(MENU).count() === 0 && await page.isVisible('#sheet') && await joinCount() === 0 && await page.locator('.candidate').count() === 0,
    `${P} "${first}": the menu closes, the sheet is back, pin and preview line gone`);
  await page.waitForFunction(() => document.querySelectorAll('.pin').length >= 2 && !window.__state.planning, null, { timeout: 20_000 }).catch(() => {});
  check(await step(page) === (phone ? 'small' : 'points'), `${P} the step is kept`);
  // wait for the NEW plan – the old plan is still in state.plan while the new one is routed; then the fit
  // (WholeRoute.SETTLE_MS = 500 ms after the route) and the camera's ease
  await page.waitForFunction((n) => !window.__state.planning && window.__state.plan?.points.length === window.__state.points.length &&
    window.__state.points.some(([la, lo]) => Math.abs(la - 46.7006) < 1e-3 && Math.abs(lo - 11.2585) < 1e-3), before, { timeout: 60_000 }).catch(() => {});
  await page.waitForTimeout(900); await settle(page);
  let fitted = await freeRoom(page);
  // the fit comes 500 ms after the route, then eases: under load later than the wait above
  for (let i = 0; i < 10 && fitted.bad; i++) { await page.waitForTimeout(500); await settle(page); fitted = await freeRoom(page); }
  check(fitted.bad === 0, `${P} after "${first}" the whole new route shows (${JSON.stringify(fitted)})`);

  // the GPX track panel (a synced track opened from My routes) shows fully in any step; closing it brings the remembered step back
  await page.evaluate(() => window.__gpx.showGpx(`<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Test track</name><trkseg>
    <trkpt lat="46.6705" lon="11.1605"><ele>320</ele></trkpt><trkpt lat="46.6750" lon="11.1550"><ele>360</ele></trkpt><trkpt lat="46.6800" lon="11.1500"><ele>420</ele></trkpt>
    </trkseg></trk></gpx>`, 'Test track'));
  await page.waitForSelector('#trackPanel', { timeout: 20_000 }).catch(() => {});
  check(await page.isVisible('#trackPanel .trackname') && await page.isVisible('#trackPanel #planFromTrack'), `${P} GPX track panel complete in the small step`);
  await checkFit(page, `${P} with the GPX track:`); // the track is in the room too (the panel stands in for the sheet)
  await page.click('#closeTrack').catch(() => {});
  check(!(await page.$('#trackPanel')) && await step(page) === (phone ? 'small' : 'points') && await page.isVisible('#summary'), `${P} Close track: the sheet is back`);

  if (name === 'desktop') {
    // Share opens the dialog: "Scan with the OnPath app" above the QR code
    await page.click('#share');
    await page.waitForSelector('dialog.share[open] .qr svg');
    check((await page.textContent('dialog.share h2')).trim() === 'Share' && (await page.textContent('dialog.share .scanline')).includes('Scan with the OnPath app'),
      `${P} Share dialog: "Scan with the OnPath app" above the QR code`);
    await page.click('#closeShare');
  }
  await ctx.close();
}

// empty plan (owner screenshot 2026-10-30): no Share, "Plan a route" on one line; developer timing only with ?debug
{
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(url + 'index.html');
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  check(await page.isVisible('#share') && await page.isDisabled('#share') && !(await page.$('#sheet button.primary')),
    'empty plan: Share icon shown but greyed (owner 2026-10-30), no big button');
  check(await page.getAttribute('#share', 'title') === 'Set a start and destination first' && await page.getAttribute('#share', 'aria-label') === 'Set a start and destination first',
    'empty plan: Share says "Set a start and destination first"');
  check(await page.isVisible('#fitRoute') && await page.isDisabled('#fitRoute') && await page.getAttribute('#fitRoute', 'title') === 'Set a start and destination first'
    && await page.getAttribute('#fitRoute', 'aria-label') === 'Show whole route', 'empty plan: "Show whole route" greyed, its tooltip says why');
  // header (owner 2026-11-06, A): "OnPath Planner" as one name; on the left ONE plan bar + New · My tours · Save ▾ · To phone ▾
  // + „Plan a multi-day tour“ after My tours (multi-day tours 2026-11-18, docs/design/multi-day-tours.md – the planner's way in)
  // (every icon with its text on a wide screen), on the right Help, the app and the language; phone width: "Plan ▾"
  const brand = await page.evaluate(() => { const w = document.querySelector('.wordmark'), p = document.querySelector('.product');
    return { text: w.textContent.replace(/\s+/g, ' ').trim(), same: getComputedStyle(w).fontSize === getComputedStyle(p).fontSize, upper: getComputedStyle(p).textTransform }; });
  check(brand.text === 'OnPath Planner' && brand.same && brand.upper === 'none', `header: "OnPath Planner" in one size (${JSON.stringify(brand)})`);
  const bar = () => page.$$eval('#mainMenu .pb', (bs) => bs.filter((b) => b.getClientRects().length > 0).map((b) => { const l = b.querySelector('.lbl'), r = b.getBoundingClientRect();
    return { id: b.id, label: l && l.getClientRects().length > 0 ? l.textContent : '', icon: [...b.querySelectorAll('.ic')].some((i) => i.getClientRects().length > 0), title: b.title, h: Math.round(r.height), x: Math.round(r.x), w: Math.round(r.width) }; }));
  const over = () => page.evaluate(() => document.getElementById('header').scrollWidth - document.getElementById('header').clientWidth);
  let l = await bar();
  // Import GPX its own button, no ▾ with one entry (Chriss 2026-12-09); two groups (Chriss 2026-12-10): start a tour –
  // New · GPX · Multi-day tour (the word, no moon) –, a gap, then keep and pass on – My tours · Save ▾ · To phone;
  // the bar ends before the right fifth (Help and the language)
  const byX = [...l].sort((p, q) => p.x - q.x), at = (id) => byX.find((x) => x.id === id);
  check(byX.map((x) => x.id).join() === 'newPlan,importGpx,menuMultiDay,menuPlans,menuSavePlan,saveMore,syncBadge'
    && byX.filter((x) => !x.id.endsWith('More')).map((x) => x.label).join() === 'New,GPX,Multi-day tour,My tours,Save,Connect phone'
    && byX.every((x) => x.icon === (x.id !== 'menuMultiDay') && x.h === 36) && byX.at(-1).x + byX.at(-1).w < 1440 * 4 / 5
    && at('menuPlans').x - (at('menuMultiDay').x + at('menuMultiDay').w) >= 2 * (at('menuMultiDay').x - (at('importGpx').x + at('importGpx').w)),
    `header at 1440 px: New · GPX · Multi-day tour | My tours · Save ▾ · To phone, 36 px, a wider gap between the groups (${JSON.stringify(byX.map((x) => [x.id, x.label, x.x, x.w]))})`);
  const help = await page.locator('#menuAbout').boundingBox();
  check(help && help.x > 1000 && await page.isVisible('#langSwitch') && await page.isHidden('#headRight a.navlink') && await page.getAttribute('#menuAbout', 'title') === 'Help',
    'header at 1440 px: Help and the language on the right, no app link (the logo leads to the website, Chriss 2026-12-10)');
  check(await page.isDisabled('#menuSavePlan') && await page.getAttribute('#menuSavePlan', 'data-state') === 'empty' && await page.isDisabled('#newPlan'), 'header: Save and New greyed on an empty route');
  check(await page.isHidden('#syncBadge .syncdot') && await page.isHidden('#syncBadge .sub'), 'header: not paired, "To phone" has no dot and no second line');
  await page.waitForSelector('#syncBadge[data-ready]', { state: 'attached', timeout: 60_000 }); // sync ready, the button follows it
  // the paired status, for the look only: the page's own first sync (sync.init → syncSoon → refresh) may still set
  // "not paired" from its store, so stop its timer and set the status until the button shows it
  await page.evaluate(() => clearInterval(window.__sync.timer));
  await page.waitForTimeout(1500); // a sync already started ends
  await page.waitForFunction(() => { const s = window.__sync; if (!s.status.paired) { s.status = { ...s.status, paired: true, phone: 'Pixel 8', lastSync: Date.now() }; s.changed(); }
    return document.querySelector('#syncBadge.paired .lbl')?.textContent === 'Pixel 8'; }, null, { timeout: 10_000, polling: 200 }).catch(() => {});
  check(await page.isVisible('#syncBadge .lbl') && (await page.textContent('#syncBadge .lbl')) === 'Pixel 8' && await page.isVisible('#syncBadge .syncdot')
    && (await page.textContent('#syncBadge .sub')) === 'All tours on the phone' && await page.isVisible('#syncBadge .sub')
    && (await page.getAttribute('#syncBadge', 'title')).startsWith('Pixel 8 · All tours on the phone') && await page.locator('#syncNowMini').count() === 0,
    'header: paired, To phone is the phone\'s status "📱 Pixel 8 🟢 / ✓ All tours on the phone" (a state, no time – Chriss 2026-12-06), no ⟳ beside it (Chriss 2026-12-11), no ▾');
  check(await page.locator('#menuSavePlan .savephone').count() === 1, 'header: paired, Save carries a small phone (it sends too)');
  check((await page.textContent('#menuSavePlan')).trim() === 'Save', 'header: paired, Save still says "Save" (it sends too)');
  await page.setViewportSize({ width: 1000, height: 800 });
  l = await bar();
  const lb = Object.fromEntries(l.map((x) => [x.id, x]));
  check(!lb.newPlan.label && lb.newPlan.title && !lb.menuPlans.label && lb.menuPlans.title && lb.menuSavePlan.label === 'Save' && lb.syncBadge.label === 'Pixel 8' && lb.syncBadge.title && await over() <= 0,
    `header at 1000 px: New and My tours icons only (each with its title), Save keeps its text, the paired 📱 status keeps the phone's name (the second line goes), nothing overflows (${JSON.stringify(l.map((x) => [x.id, x.label]))})`);
  for (const w of [720, 860, 1180]) { await page.setViewportSize({ width: w, height: 800 }); check(await over() <= 0, `header at ${w} px: nothing overflows`); }
  await page.setViewportSize({ width: 390, height: 844 });
  check(await page.isVisible('#menuBtn') && await page.isHidden('#menuPlans') && await page.isHidden('#syncBadge') && await over() <= 0,
    'phone width: the plan bar is one "Plan ▾" button, nothing overflows');
  check(await page.isVisible('#phoneMini') && await page.isVisible('#phoneMini .syncdot') && (await page.getAttribute('#phoneMini', 'title')).startsWith('Pixel 8 · All tours on the phone'),
    'phone width, paired: the phone status stays in the header – 📱 with its dot, the title "Pixel 8 · All tours on the phone" (owner 2026-11-07; the state since 2026-12-06)');
  await page.click('#menuBtn');
  check(await page.isVisible('#syncBadge .syncdot') && (await page.textContent('#syncBadge .lbl')).trim() === 'Pixel 8' && await page.isVisible('#menuSavePlan') && await page.isHidden('#menuPhone'),
    'phone width, paired: Plan ▾ holds Save and the phone (its name and dot – it opens the Phone window), no second Phone entry');
  await page.keyboard.press('Escape');
  check(await page.isHidden('#syncBadge'), 'phone width: Escape closes Plan ▾');
  await page.setViewportSize({ width: 320, height: 700 });
  check(await over() <= 0, 'header at 320 px: nothing overflows');
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.waitForFunction(() => document.querySelector('#summary .title')?.getBoundingClientRect().height > 0, null, { timeout: 30_000 }).catch(() => {});
  const title = await page.evaluate(() => { const e = document.querySelector('#summary .title');
    return e ? { h: e.getBoundingClientRect().height, text: e.textContent } : { h: 0, text: document.querySelector('.sheethead').outerHTML.slice(0, 300) }; });
  check(title.h > 0 && title.h < 40, `empty plan: "Plan a route" on one line (${Math.round(title.h)} px, ${JSON.stringify(title.text)})`);
  for (const [q, want] of [['', false], ['?debug', true]]) {
    await gotoLink(page, url + 'index.html' + q + '#p=' + CODE);
    await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
    await waitUntil(async () => !want || /Planned in/.test(await page.textContent('#status')), want ? 30_000 : 300); // hidden: stays off
    const st = await page.textContent('#status');
    check(/Planned in/.test(st) === want, `${q || 'no ?debug'}: developer timing ${want ? 'shown' : 'hidden'} (${JSON.stringify(st)})`);
  }
  await ctx.close();
}

// ---- the tool pill in the middle, the search on the panel (Chriss 2026-12-13, D2): the tool pill alone in the middle of the
// free map room beside the panel, 24 px under the header; the search on top of the panel; slid out, the search its own pill
// at the top left and the tool pill in the middle of the room right of it – at 1920, 1440 and 1366, with the map's build
// window and the GPX field open; nothing overlaps; the whole route fitted lies clear of the pills and the panel ----
{
  const TRACK = `<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Pill track</name><trkseg>
    <trkpt lat="46.6705" lon="11.1605"><ele>320</ele></trkpt><trkpt lat="46.6750" lon="11.1550"><ele>360</ele></trkpt><trkpt lat="46.6800" lon="11.1500"><ele>420</ele></trkpt>
    </trkseg></trk></gpx>`;
  const boxes = (page) => page.evaluate(() => Object.fromEntries(['header', 'topbar', 'searchPill', 'sheet', 'sheetTab', 'eyeMenu', 'waitwin', 'results', 'undoPill']
    .map((id) => { const e = document.getElementById(id); if (!e || e.hidden || !e.getClientRects().length) return [id, null];
      const r = e.getBoundingClientRect(); return [id, { x: Math.round(r.left), y: Math.round(r.top), r: Math.round(r.right), b: Math.round(r.bottom) }]; })));
  const over = (a, b) => !!a && !!b && a.x < b.r && b.x < a.r && a.y < b.b && b.y < a.b;
  const overlaps = (b) => { const ids = Object.keys(b).filter((k) => b[k]), out = [];
    for (let i = 0; i < ids.length; i++) for (let j = i + 1; j < ids.length; j++) {
      const [x, y] = [ids[i], ids[j]];
      // the undo pill belongs to the tool pill (inside its box's flow); the search list hangs from the search pill
      if ([x, y].includes('undoPill') && [x, y].includes('topbar')) continue;
      if ([x, y].includes('results') && [x, y].some((k) => k === 'searchPill' || k === 'sheet')) continue;
      if (over(b[x], b[y])) out.push(`${x}×${y}`);
    }
    return out; };
  for (const [w, h] of [[1920, 1080], [1440, 900], [1366, 768]]) {
    const P = `pills ${w}:`;
    const ctx = await browser.newContext({ viewport: { width: w, height: h } });
    await ctx.route('**/search/v1/**', (r) => r.fulfill({ body: JSON.stringify(online), contentType: 'application/json' }));
    const page = await ctx.newPage();
    page.on('pageerror', (e) => errors.push(String(e)));
    await page.goto(url + 'index.html?waitMs=0');
    await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
    await page.evaluate(async (t) => { await window.__gpx.importFile(new File([t], 'pill-track.gpx', { type: 'application/gpx+xml' })); }, TRACK);
    await page.waitForFunction(() => document.querySelector('#summary .big') && document.getElementById('trackUnder'), null, { timeout: 120_000 }).catch(() => {});
    await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 60_000 }).catch(() => {});
    let b = await boxes(page);
    const mid = (Math.max(b.sheetTab?.r ?? 0, b.sheet?.r ?? 0) + w) / 2;
    check(b.topbar && !b.searchPill && b.topbar.y - b.header.b === 24 && Math.abs((b.topbar.x + b.topbar.r) / 2 - mid) <= 2 && b.topbar.x > b.sheetTab.r,
      `${P} the tool pill alone, 24 px under the header, in the middle of the room beside the panel (${JSON.stringify({ ...b, mid })})`);
    check(await page.evaluate(() => { const sb = document.getElementById('searchbox'), sh = document.getElementById('sheet').getBoundingClientRect(), r = sb.getBoundingClientRect();
      return sb.parentElement.id === 'sheet' && r.top - sh.top <= 10 && r.left - sh.left <= 10 && sh.right - r.right <= 10
        && parseFloat(getComputedStyle(sb).borderBottomWidth) >= 2 && getComputedStyle(sb.querySelector('.searchrow')).boxShadow !== 'none'; }),
      `${P} the search on top of the panel, close to its edge, a line under it; the search row a white pill`);
    // the undo pill (Chriss 2026-12-11, variant A): left of the tool pill on its height, clear of the panel and its tab; the
    // row does not move when it comes (it is placed from the tool pill's box)
    {
      const rowX = b.topbar.x;
      await page.click('#reverse');
      await page.waitForFunction(() => !document.getElementById('undoPill').hidden, null, { timeout: 30_000 }).catch(() => {});
      await page.waitForTimeout(400);
      b = await boxes(page);
      const u = b.undoPill;
      check(!!u && u.r + 16 === b.topbar.x && u.y === b.topbar.y && u.b === b.topbar.b && b.topbar.x === rowX && overlaps(b).length === 0,
        `${P} the undo pill left of the tool pill, 16 px apart, on its height; the row stays; nothing overlaps (${overlaps(b).join(', ') || JSON.stringify({ u, tool: b.topbar, rowX })})`);
      await page.click('#undo');
      await page.waitForFunction(() => document.getElementById('undoPill').hidden || document.getElementById('undo').disabled, null, { timeout: 30_000 }).catch(() => {});
    }
    // the map's build window up, as a new place's map loads
    await page.evaluate(() => window.__wait.overlay().job('pills', 10, 100, 'map', true));
    await page.waitForSelector('#waitwin', { timeout: 10_000 }).catch(() => {});
    b = await boxes(page);
    check(b.waitwin && overlaps(b).length === 0, `${P} the build window open with a GPX track: nothing overlaps (${overlaps(b).join(', ') || JSON.stringify(b)})`);
    await page.evaluate(() => window.__wait.overlay().remove('pills'));
    await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 30_000 }).catch(() => {});
    // the search list hangs under the search pill, nothing over it
    await page.fill('#q', 'Ifinger');
    await page.waitForSelector('#results:not([hidden])', { timeout: 20_000 }).catch(() => {});
    b = await boxes(page);
    const row = await page.evaluate(() => document.querySelector('#searchbox .searchrow').getBoundingClientRect().bottom);
    check(b.results && b.results.y >= row && b.results.b <= h && overlaps(b).length === 0, `${P} the search list under the search, in the panel, clear of the rest (${overlaps(b).join(', ') || JSON.stringify(b.results)})`);
    await page.fill('#q', ''); await page.keyboard.press('Escape');
    for (const out of [false, true]) {
      if (out) { await page.click('#sheetTab'); await page.waitForTimeout(800); }
      await page.evaluate(() => window.__map.jumpTo({ center: [11.45, 46.42], zoom: 16 }));
      await settle(page);
      await page.click('#fitRoute');
      await page.waitForFunction(() => window.__map.isMoving(), null, { timeout: 1_000 }).catch(() => {});
      await settle(page);
      const r = await freeRoom(page);
      b = await boxes(page);
      check(r.n >= 2 && r.bad === 0 && overlaps(b).length === 0, `${P} panel ${out ? 'slid out' : 'open'}: the whole route fitted clear of both pills and the panel (${JSON.stringify(r)}${overlaps(b).length ? ', overlaps ' + overlaps(b).join(', ') : ''})`);
      if (out) {
        // the search pill at the top left beside the tab, the tool pill in the middle of the room right of it (to 12 px before the edge)
        const m2 = b.searchPill ? (b.searchPill.r + 24 + w - 12) / 2 : -1;
        check(b.topbar && b.searchPill && b.searchPill.x === 36 && b.searchPill.y === b.topbar.y && Math.abs((b.topbar.x + b.topbar.r) / 2 - m2) <= 2
          && b.searchPill.r - b.searchPill.x === (w > 1500 ? 360 : 300) && await page.evaluate(() => document.getElementById('searchbox').parentElement.id === 'searchPill'),
          `${P} panel slid out: the search pill top left beside the tab, the tool pill in the middle of the room right of it (${JSON.stringify([b.searchPill, b.topbar, m2])})`);
        await page.click('#sheetTab');
      }
    }
    await ctx.close();
  }
}

await finish({ browser, server, fails, errors });
