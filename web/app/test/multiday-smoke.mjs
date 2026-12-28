// Multi-day tours in the planner (docs/design/multi-day-tours.md, stages 2 + 3; session „mehrtage“ 2026-11-17):
// Mehrtagestour planen → GPX-Track laden → trim (the profile's start bar) → Route daraus planen → Noch etwas anhängen →
// GPX-Track laden → An die Route anhängen (+ undo) → Weiter: Tage festlegen (limits propose N, + / −) → Fertig →
// the overview with grey moons → a tap on the route → Übernachtung hier → Hotel hinterlegen (a pasted Google Maps link)
// → Hotel entfernen → N − / + (− not possible without a grey one) → a day row highlights → Speichern → the saved code
// carries the days and the night. Needs only the rd5 (E10_N45). Usage: node test/multiday-smoke.mjs [segmentsDir] [shotsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { waitTrue, waitUntil } from './waittrue.mjs';
import { replacing } from './replaceask.mjs';
import { segmentsDir, start, metres } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const shots = process.argv[3] ? path.resolve(process.argv[3]) : null;
const gpx = path.join(here, 'fixtures', 'komoot-hike.gpx');
const { server, url, browser, check, fails } = await start({ segments });
/** Metres between two [lat, lon]. */

async function run(lang, viewport, shotPrefix) {
  const ctx = await browser.newContext({ viewport, locale: lang === 'de' ? 'de-DE' : 'en-US' });
  await ctx.route('**/search/v1/**', (r) => r.fulfill({ contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' }));
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error' && !/Failed to load resource|\[Problems\] (INFO|TRACE)/.test(m.text())) errors.push(m.text()); });
  const shot = async (name) => { if (shots && shotPrefix) await page.screenshot({ path: path.join(shots, `${shotPrefix}-${name}.png`) }); };
  const settled = () => page.waitForFunction(() => document.body.dataset.planning !== '1' && !!document.querySelector('#summary .big'), null, { timeout: 120_000 });
  const pins = () => page.evaluate(() => document.querySelectorAll('.pin').length);
  const view = () => page.evaluate(() => { const v = window.__days.lastView; return v ? { days: v.days, ends: v.ends.map((e) => e.kind), canRemove: v.canRemove } : null; });
  const waitView = (f, what) => page.waitForFunction(f, null, { timeout: 60_000 }).catch(() => check(false, 'waited for ' + what));
  /** One day more / fewer through the „N Tage ✎“ chip's days box ([btn] = #dbPlus / #dbMinus), then Fertig. */
  const daysStep = async (btn) => {
    await page.click('#toDays');
    await page.waitForSelector('dialog.daysbox[open]');
    const before = await page.textContent('#dbN');
    await page.click(btn);
    await page.waitForFunction((b) => document.getElementById('dbN')?.textContent !== b, before, { timeout: 10_000 }).catch(() => {});
    await page.click('#dbDone');
    await page.waitForFunction(() => !document.querySelector('dialog.daysbox'), null, { timeout: 10_000 }).catch(() => {});
  };
  const clickLngLat = async (lon, lat) => {
    const p = await page.evaluate(([lo, la]) => { const r = window.__map.getCanvas().getBoundingClientRect();
      const q = window.__map.project([lo, la]); return [q.x + r.left, q.y + r.top]; }, [lon, lat]);
    await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(p[0], p[1]);
  };
  const menuItem = async (label) => { await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
    await page.locator('.holdpopup .pointmenu button', { hasText: label }).first().click(); };

  await page.goto(url + `index.html?lang=${lang}&waitMs=0`);
  // the three faces of waiting (Chriss 2026-11-29): a plan run shows no run bar, the route is never faded and the sheet
  // has no wait line – the pill / the box is the one sign. Recorded through every run of this smoke.
  await page.evaluate(() => {
    const w = window; w.__planBar = { runs: 0, bar: 0, faded: 0, line: 0 };
    setInterval(() => {
      if (document.body.dataset.planning !== '1') return;
      w.__planBar.runs++;
      if (document.getElementById('runbar')) w.__planBar.bar++;
      const o = w.__map?.getLayer('planned-route') ? w.__map.getPaintProperty('planned-route', 'line-opacity') : null;
      if (o === 0.45) w.__planBar.faded++; // the old busy fade (a marked day's 0.35 is another thing)
      const line = document.querySelector('#summary .subline.waitline'); if (line && line.getClientRects().length) w.__planBar.line++;
    }, 30);
  });
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const T = await page.evaluate(() => window.__texts ?? null);

  // 1 · the way in
  await page.click(viewport.width <= 700 ? '#menuBtn' : '#menuMultiDay');
  if (viewport.width <= 700) await page.click('#menuMultiDay');
  await page.waitForSelector('#tourGuide:not([hidden])');
  check(await page.$eval('#tgNext', (b) => b.disabled), 'the guide: step 2 grey until there is a route');
  await shot('1-way-in');

  // 2 · GPX-Track laden → trim → Route daraus planen
  const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click('#tgGpx')]);
  await replacing(page, () => fc.setFiles(gpx));
  await page.waitForSelector('#trackPanel .trimbar.from');
  check(await page.locator('.trimhandle').count() === 2, 'two trim handles on the track line');
  const bar = await page.locator('#trackPanel .trimbar.from').boundingBox();
  const plot = await page.locator('#trackPanel .profplot').boundingBox();
  await page.mouse.move(bar.x + bar.width / 2, bar.y + bar.height / 2);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.down();
  await page.mouse.move(plot.x + plot.width * 0.2, bar.y + bar.height / 2, { steps: 5 });
  await page.mouse.up();
  const trim = await page.evaluate(() => window.__trim);
  check(trim && trim.from > 0.1 * trim.total && trim.to === trim.total, `the profile's start bar trims the track (${trim && Math.round(trim.from)} of ${trim && Math.round(trim.total)} m)`);
  await replacing(page, () => page.click('#planFromTrack'));
  await settled();
  await page.waitForFunction(() => !document.getElementById('tgNext')?.disabled, null, { timeout: 60_000 });
  check(await page.$eval('#tourGuide', (g) => !g.hidden && !!g.querySelector('.tgnum.done')), 'step 1 shows the route with ✓, step 2 active');
  const firstPts = await pins();

  // 3 · Noch etwas anhängen → GPX-Track laden → An die Route anhängen; undo takes it back
  const [fc2] = await Promise.all([page.waitForEvent('filechooser'), page.click('#tgGpxMore')]);
  await fc2.setFiles(gpx); // in the guide a track is appended, nothing replaced: no „Plan speichern?“
  await page.waitForSelector('#appendTrack');
  await page.click('#appendTrack');
  await page.waitForFunction((n) => document.querySelectorAll('.pin').length > n, firstPts, { timeout: 120_000 });
  await settled();
  check(await pins() > firstPts, `appended: ${firstPts} → ${await pins()} points`);
  await page.click('#undo');
  await page.waitForFunction((n) => document.querySelectorAll('.pin').length === n, firstPts, { timeout: 30_000 });
  await settled();
  check(await pins() === firstPts, 'undo takes the append back');

  // 4 · Weiter: Tage festlegen → the days box
  await page.waitForFunction(() => !document.getElementById('tgNext')?.disabled, null, { timeout: 60_000 });
  await page.click('#tgNext');
  await page.waitForSelector('dialog.daysbox[open]');
  await page.fill('#dbHours', '0.5');
  await page.waitForFunction(() => /\d/.test(document.getElementById('dbSuggest')?.textContent ?? ''), null, { timeout: 20_000 }).catch(() => {});
  const sug = await page.textContent('#dbSuggest');
  check(/\d/.test(sug), `the limits propose the days: "${sug}"`);
  await page.fill('#dbHours', '');
  await page.waitForFunction(() => document.getElementById('dbPer')?.textContent?.includes('≈'), null, { timeout: 20_000 });
  // three days by hand
  for (let k = 0; k < 4 && !/^3\b/.test(await page.textContent('#dbN')); k++) await page.click(/^[12]\b/.test(await page.textContent('#dbN')) ? '#dbPlus' : '#dbMinus');
  check(/^3\b/.test(await page.textContent('#dbN')), 'N set to 3 with − / +');
  await page.waitForFunction(() => document.getElementById('dbPer')?.textContent?.includes('≈'), null, { timeout: 20_000 });
  await shot('2-days-box');
  await page.click('#dbDone');
  await waitView(() => window.__days.lastView?.days === 3, 'the overview with 3 days');
  check(await page.locator('#tourOverview .today').count() === 3, 'the overview: one row per day');
  check(await page.locator('.dayend.proposal').count() === 2, 'two grey moons on the map');
  check(await page.$eval('#roundTrip', (b) => b.hidden) && await page.$eval('#reverse', (b) => !b.hidden), 'a multi-day tour has no „Rundtour“ switch, „Umkehren“ stays (owner 2026-11-27)');
  // the night markers say their day (owner 2026-11-26, „Variante 1 · Tag N“): a white pill „☾ Tag 1“, „☾ Tag 2“
  const pillTexts = await page.$$eval('.dayend.proposal .daypill.open', (ps) => ps.map((p) => p.textContent.trim()).join('|'));
  check(pillTexts === (lang === 'de' ? 'Tag 1|Tag 2' : 'Day 1|Day 2'), `the undecided nights are white „Tag N“ pills (${pillTexts})`);
  // the day rows (owner 2026-11-21, variant A): bold „Tag 1“, the day's km · ↑ m · time on its right, a grey „von – nach“
  // under it only when both places are known – never a km position, never „Start“ / „Ziel“, no third line
  // the table of days (owner 2026-11-27): km · Σ km · ↑ m · time as cells with their units, right edges in one line, a total row
  const dayRows = () => page.$$eval('#tourOverview .today', (ls) => ls.map((l) => ({ day: l.querySelector('.dn')?.textContent ?? '',
    vals: [...l.querySelectorAll('.ck, .cs, .cu, .ct')].map((c) => c.textContent).join(' | '), places: l.querySelector('.dpl')?.textContent ?? null, lines: l.querySelectorAll('.txt > span').length })));
  const rowsNow = await dayRows();
  console.log('day rows:', JSON.stringify(rowsNow));
  check(rowsNow.map((r) => r.day).join('|') === (lang === 'de' ? 'Tag 1|Tag 2|Tag 3' : 'Day 1|Day 2|Day 3'), `the rows say „${lang === 'de' ? 'Tag' : 'Day'} n“ (${rowsNow.map((r) => r.day).join('|')})`);
  check(rowsNow.every((r) => /^[\d.,]+ km \| Σ [\d.,]+ km \| ↑ [\d.,]+ m \| (\d+ h \d\d|\d+ min)$/.test(r.vals)), `each row: km | Σ km | ↑ m | time (${rowsNow.map((r) => r.vals).join(' / ')})`);
  const edges = await page.$$eval('#tourOverview .today .ct, #tourOverview .todtotal .ct', (cs) => cs.map((c) => Math.round(c.getBoundingClientRect().right)));
  const cut = await page.$$eval('#tourOverview .today, #tourOverview .todtotal', (rs) => rs.filter((r) => r.scrollWidth > r.clientWidth + 1).length);
  check(edges.length === 4 && new Set(edges).size === 1 && cut === 0, `the time column lines up, the total row too, nothing cut (${edges.join(',')}; ${cut} rows too wide)`);
  const total = await page.$eval('#tourOverview .todtotal', (r) => [...r.children].map((c) => c.textContent.trim()).filter(Boolean).join(' ')).catch(() => '');
  check(new RegExp(`^${lang === 'de' ? 'Gesamt' : 'Total'} [\\d.,]+ km ↑ [\\d.,]+ m`).test(total), `a total row (${total})`);
  check(await page.$eval('#pointsSection', (s) => getComputedStyle(s).display === 'none'), 'the table shows no points (the Points list steps back)');
  // the panel with a tour (owner's sketch 2026-11-27): head with title + Speichern + save state, „Gesamte Reise“, Umkehren in
  // the activity row, „Planung“ before the chips, „Höhenprofil · gesamte Reise“ with the day borders
  const panel = await page.evaluate(() => {
    const vis = (el) => !!el && getComputedStyle(el).display !== 'none' && !el.hidden;
    return { head: vis(document.getElementById('tourHead')), save: document.getElementById('toSave')?.textContent.trim() ?? '',
      state: document.getElementById('toState')?.textContent.trim() ?? '', whole: document.querySelector('#tourHead .thwhole')?.textContent.trim() ?? '',
      summary: vis(document.getElementById('summary')), revInHead: !!document.querySelector('.sheethead #reverse'),
      loop: vis(document.getElementById('roundTrip')), label: document.querySelector('.tochips .tolabel')?.textContent ?? '',
      prof: document.getElementById('profTitle')?.textContent ?? '', profShown: vis(document.getElementById('profTitle')),
      profVisible: vis(document.getElementById('profile')),
      borders: document.querySelectorAll('#profile .dayborder').length,
      order: [...document.getElementById('sheet').children].filter(vis).map((e) => e.id || e.className).join(' > ') };
  });
  console.log('panel:', JSON.stringify(panel));
  const de = lang === 'de';
  check(panel.head && panel.save === (de ? 'Speichern' : 'Save') && /^(Nicht gespeichert|Gespeichert|Geändert · nicht gespeichert|Not saved|Saved|Changed · not saved)$/.test(panel.state)
    && new RegExp(`^${de ? 'Gesamte Reise' : 'Whole tour'}[\\d.,]+ k?m · .+ · ↑ [\\d.,]+ m · ↓ [\\d.,]+ m$`).test(panel.whole) && !panel.summary,
    `the panel's head: title + Speichern, the save state, „Gesamte Reise“ (${panel.state} / ${panel.whole})`);
  check(panel.revInHead && !panel.loop && panel.label === (de ? 'Planung' : 'Planning'), 'Umkehren in the activity row, no Rundtour, „Planung“ before the chips');
  // the sheet's profile title goes with the sheet's profile (desktop: the big one along the map replaces it)
  check(panel.prof === (de ? 'Höhenprofil · gesamte Reise' : 'Elevation profile · whole tour') && panel.borders >= 1 && panel.profShown === panel.profVisible,
    `„Höhenprofil · gesamte Reise“ with the day borders (${panel.prof}, ${panel.borders})`);
  const overRows = await page.$$eval('#tourOverview .today.over', (rs) => rs.map((r) => r.querySelectorAll('.cu.over, .ct.over').length));
  check(overRows.every((n) => n >= 1), `a day over its limits: only the exceeded values marked (${JSON.stringify(overRows)})`);
  check(rowsNow.every((r) => r.lines <= 2 && (r.places == null || (/ – /.test(r.places) && !/\bkm \d|^(Start|Ziel|Destination) –|– (Start|Ziel|Destination)$/.test(r.places)))),
    'at most the grey places line under it, never a km position or Start / Ziel');
  // each day end says which day of how many ends there (owner 2026-11-20): „Ende Tag 1 von 3“, „Ende Tag 2 von 3“
  const endDays = (sel) => page.$$eval(sel, (els) => els.map((e) => {
    const m = /(\d+)\D+(\d+)/.exec(e.title ?? ''); return m && (e.getAttribute('aria-label') ?? '').includes(m[0]) ? [Number(m[1]), Number(m[2])] : null; }));
  const greyDays = await endDays('.dayend.proposal');
  check(JSON.stringify(greyDays) === '[[1,3],[2,3]]', `the grey moons' title / aria-label: end of day 1 and 2 of 3 (${JSON.stringify(greyDays)})`);
  const word = lang === 'de' ? 'Ende Tag 1 von 3' : 'End of day 1 of 3';
  check(await page.$eval('.dayend.proposal', (e, w) => e.title.startsWith(w), word), `the words: „${word}“`);
  check(await page.$eval('#tourGuide', (g) => g.hidden), 'the guide closes with Fertig');
  await shot('3-overview');
  // one number for one thing (captain 2026-12-05, live 33,5 / 33,4 km): the head „Gesamte Reise“ and the total row „Gesamt“
  // say the same km, ↑ m and time – both the days' sum; the total row's km never runs over its word
  {
    const t = await page.evaluate(() => {
      const head = document.querySelector('.thwhole span')?.textContent ?? '';
      const tot = document.querySelector('.todtotal'), dn = tot?.querySelector('.dn')?.getBoundingClientRect(), ck = tot?.querySelector('.ck')?.getBoundingClientRect();
      return { head, km: tot?.querySelector('.ck')?.textContent ?? '', up: tot?.querySelector('.cu')?.textContent ?? '', apart: !!dn && !!ck && dn.right <= ck.left + 1 };
    });
    check(t.head.startsWith(t.km + ' · ') && t.head.includes(t.up.replace('↑ ', '↑ ')), `head and „Gesamt“ the same: "${t.head}" / "${t.km}" "${t.up}"`);
    check(t.apart, 'the total row: its km beside the word, never over it');
  }

  // 5 · a tap on the route → Übernachtung hier (R1: N stays, a grey one goes)
  if (viewport.width <= 700) { // a phone: the sheet small, the whole route above it
    for (let k = 0; k < 3 && await page.$eval('#sheet', (s) => s.dataset.step) !== 'small'; k++) await page.click('#sheetStep');
  }
  await page.click('#fitRoute');
  await page.waitForTimeout(1200);
  const spot = await page.evaluate(() => { const pts = window.__days.h.routedPlan().legs.flatMap((l) => l.points); return pts[Math.floor(pts.length * 0.48)]; });
  // the night lies ON the route (owner 2026-11-19): nothing routed – the line, distance, climb and time stay the same,
  // only a day border more, where the click was
  const lineOf = () => page.evaluate(() => { const p = window.__engine.lastPlan;
    const line = p.legs.flatMap((l) => l.points).filter((q, k, a) => !k || q[0] !== a[k - 1][0] || q[1] !== a[k - 1][1]);
    return { d: p.distanceM, up: p.ascentM, down: p.descentM, t: p.timeS, line: JSON.stringify(line), totalM: window.__days.lastView?.totalM }; });
  const onLine = await lineOf();
  const pointsBefore = await page.evaluate(() => window.__state.points.length);
  await clickLngLat(spot[1], spot[0]);
  await menuItem(lang === 'de' ? 'Als Übernachtung' : 'Set as overnight stop');
  await waitView(() => window.__days.lastView?.ends.some((e) => e.kind === 'OVERNIGHT'), 'a blue moon');
  await settled();
  let v = await view();
  // map → day (owner 2026-11-29: showing, not opening): the click on the route marks the day of that stretch, the list stays
  check(await page.locator('#tourOverview .dayview').count() === 0 && await page.evaluate(() => window.__days.selected != null),
    'a click on the route shows the day of that stretch (the list stays)');
  await page.evaluate(() => window.__days.unshow()); // the whole trip again (Escape / a second tap)
  check(v.days === 3 && v.ends.filter((k) => k === 'PROPOSAL').length === 1, `Übernachtung hier: N stays 3, one grey left (${v.ends})`);
  check(await page.locator('.pin.night .daypill.blue').count() === 1, 'the night point is drawn as a blue pill');
  await page.waitForFunction(() => /\d/.test(document.querySelector('.pin.night')?.getAttribute('aria-label') ?? ''), null, { timeout: 10_000 }).catch(() => {});
  const blueAt = v.ends.indexOf('OVERNIGHT') + 1;
  const dayEnds = [...await endDays('.dayend.proposal'), ...await endDays('.pin.night')].map((x) => x && x[0]).sort();
  check(JSON.stringify((await endDays('.pin.night'))) === JSON.stringify([[blueAt, 3]]) && JSON.stringify(dayEnds) === '[1,2]',
    `the blue moon says its day too: end of day ${blueAt} of 3 (${JSON.stringify(dayEnds)})`);
  if (viewport.width > 700) { // the grey one's click: the same words in the menu's head (a phone: the tap)
    await page.click('.dayend.proposal');
    await page.waitForSelector('.holdpopup .menuhead', { timeout: 10_000 });
    const head = await page.textContent('.holdpopup .menuhead');
    check(head.includes(lang === 'de' ? 'von 3' : 'of 3'), `the grey moon's menu head says the day: "${head}"`);
    // a grey moon's menu (owner 2026-11-26): „Als Übernachtung“ · „Hotel hinterlegen“, no „Ein Tag weniger“ (gone 2026-11-20)
    const greyRows = await page.$$eval('.holdpopup .pointmenu button', (bs) => bs.map((b) => b.textContent.trim()));
    check(greyRows.join('|') === (lang === 'de' ? 'Als Übernachtung|Hotel hinterlegen' : 'Set as overnight stop|Add hotel'),
      `the grey moon's menu: overnight stop · hotel, no day fewer (${greyRows.join(' | ')})`);
    await shot('3b-grey-menu');
    await page.keyboard.press('Escape');
  }
  const split = await lineOf();
  const legs5 = await page.evaluate(() => window.__engine.lastPlanStats?.legs);
  check(await page.evaluate(() => window.__state.points.length) === pointsBefore + 1 && legs5?.routed === 0,
    `a night on the route: a point more, no leg routed (${JSON.stringify(legs5)})`);
  check(split.d === onLine.d && split.up === onLine.up && split.down === onLine.down && split.t === onLine.t && split.line === onLine.line
    && split.totalM === onLine.totalM, `the same route: ${Math.round(onLine.d)} m ↑${Math.round(onLine.up)} → ${Math.round(split.d)} m ↑${Math.round(split.up)}, the same line`);
  const along = await page.evaluate(([la, lo]) => { const line = window.__engine.lastPlan.legs.flatMap((l) => l.points);
    const m = (a, b) => { const r = Math.PI / 180, x = (b[1] - a[1]) * r * Math.cos(((a[0] + b[0]) / 2) * r), y = (b[0] - a[0]) * r; return Math.sqrt(x * x + y * y) * 6371000; };
    let s = 0; for (let k = 1; k < line.length; k++) { if (line[k - 1][0] === la && line[k - 1][1] === lo) return s; s += m(line[k - 1], line[k]); } return -1; }, [spot[0], spot[1]]);
  const nightAt = await page.evaluate(() => window.__days.lastView.ends.find((e) => e.kind === 'OVERNIGHT').alongM);
  check(along >= 0 && Math.abs(nightAt - along) < 30, `the day border is where the click was (${Math.round(nightAt)} m, the spot ${Math.round(along)} m)`);

  // 5b · the blue night dragged with the mouse along its route (captain 2026-12-05, stage 1): it snaps onto the line, its
  // two legs are cut again there – nothing routed, the line the same, only the two days' border moves; Undo brings it back
  // (nothing routed either). Past its neighbour it is dragged as any point (routed) – WebLegSplitTest.
  {
    await settled();
    const ni = await page.evaluate(() => window.__days.lastView.ends.find((e) => e.kind === 'OVERNIGHT').plan);
    const before = await lineOf();
    const was = await page.evaluate((i) => window.__state.points[i], ni);
    const rowsBefore = await dayRows();
    await shot('5b-move-night-before');
    // a line point a third of the way back to the night's left neighbour (its leg ni − 1 → ni)
    const target = await page.evaluate((i) => { const l = window.__engine.lastPlan.legs[i - 1].points; return l[Math.floor(l.length * 2 / 3)]; }, ni);
    const xy = async (lat, lon) => page.evaluate(([la, lo]) => { const r = window.__map.getCanvas().getBoundingClientRect();
      const q = window.__map.project([lo, la]); return [q.x + r.left, q.y + r.top]; }, [lat, lon]);
    const from = await xy(was[0], was[1]), to = await xy(target[0], target[1]);
    const pin = await page.locator(`.pin.night[data-plan="${ni}"]`).boundingBox();
    await page.mouse.move(pin.x + pin.width / 2, pin.y + pin.height / 2);
    await page.mouse.down();
    await page.mouse.move(to[0] + (pin.x + pin.width / 2 - from[0]), to[1] + (pin.y + pin.height / 2 - from[1]), { steps: 12 });
    await page.mouse.up();
    await page.waitForFunction(([i, w]) => JSON.stringify(window.__state.points[i]) !== JSON.stringify(w), [ni, was], { timeout: 30_000 }).catch(() => {});
    await settled();
    await page.waitForTimeout(500);
    const now = await page.evaluate((i) => window.__state.points[i], ni);
    const moved = await lineOf();
    const legsMoved = await page.evaluate(() => window.__engine.lastPlanStats?.legs);
    const onTheLine = JSON.parse(moved.line).some((q) => q[0] === now[0] && q[1] === now[1]);
    check(JSON.stringify(now) !== JSON.stringify(was) && onTheLine && metres(now, target) < 60,
      `the blue night dragged along its route sits on the line (${JSON.stringify(was)} → ${JSON.stringify(now)}, ${Math.round(metres(now, target))} m from the drop)`);
    check(legsMoved?.routed === 0, `moved along the route: no leg routed (${JSON.stringify(legsMoved)})`);
    check(moved.line === before.line && moved.d === before.d && moved.up === before.up && moved.t === before.t,
      `the same route: ${Math.round(before.d)} m ↑${Math.round(before.up)} → ${Math.round(moved.d)} m ↑${Math.round(moved.up)}, the same line`);
    check(await page.locator('.pin.night .daypill.blue').count() === 1, 'still one blue night');
    await waitUntil(async () => JSON.stringify(await dayRows()) !== JSON.stringify(rowsBefore) && !!(await view())); // the days come after the route
    const rowsAfter = await dayRows();
    console.log('day rows, night moved:', JSON.stringify(rowsAfter));
    check(JSON.stringify(rowsAfter) !== JSON.stringify(rowsBefore), 'the day rows follow the moved night');
    await shot('5b-move-night-after');
    await page.click('#undo');
    await page.waitForFunction(([i, w]) => JSON.stringify(window.__state.points[i]) === JSON.stringify(w), [ni, was], { timeout: 30_000 }).catch(() => {});
    await settled();
    const back = await page.evaluate((i) => window.__state.points[i], ni);
    const legsBack = await page.evaluate(() => window.__engine.lastPlanStats?.legs);
    check(JSON.stringify(back) === JSON.stringify(was) && legsBack?.routed === 0 && (await lineOf()).line === before.line,
      `Undo: the night back at its place, no leg routed (${JSON.stringify(legsBack)})`);
    // the days are worked out after the route (the engine, the place names): „planning off“ comes first, the view and its rows later
    const daysBack = async () => JSON.stringify(await dayRows()) === JSON.stringify(rowsBefore) && !!(await view())?.ends.includes('OVERNIGHT');
    if (!(await waitUntil(daysBack))) console.log('day rows after Undo:', JSON.stringify(await dayRows()), 'view:', JSON.stringify(await view()));
    check(JSON.stringify(await dayRows()) === JSON.stringify(rowsBefore), 'Undo: the day rows as before');
  }

  // 6 · Hotel hinterlegen with a pasted Google Maps link (R3 → green bed, the route leads there)
  const night = await page.evaluate(() => { const e = window.__days.lastView.ends.find((x) => x.kind === 'OVERNIGHT'); return [e.lat, e.lon]; });
  await page.click('.pin.night');
  await menuItem(lang === 'de' ? 'Hotel hinterlegen' : 'Add hotel');
  await page.waitForSelector('dialog.hoteldlg[open]');
  await page.fill('#hotelQ', `Gasthof Test\nhttps://www.google.com/maps/place/Gasthof+Test/@${(night[0] + 0.0015).toFixed(5)},${(night[1] + 0.001).toFixed(5)},17z`);
  await page.waitForSelector('#hotelRes button', { timeout: 10_000 });
  await page.click('#hotelRes button');
  await waitView(() => window.__days.lastView?.ends.some((e) => e.kind === 'HOTEL'), 'a green bed');
  await settled();
  check(await page.locator('.pin.night .daypill.green').count() === 1, 'Hotel: the night is a green pill (bed)');
  check(await page.evaluate(() => Object.values(window.__days.h.tour().nights)[0]?.hotel?.name === 'Gasthof Test'), 'the hotel keeps its name');
  const hotelRows = await dayRows();
  console.log('day rows with the hotel:', JSON.stringify(hotelRows));
  // „von – nach“, or a hotel at the day's only known end: „ab Gasthof Test“ / „bis Gasthof Test“ (owner 2026-11-21)
  const hotelLine = (s) => s.split(' – ').length === 2 || /^(ab|bis|from|to) Gasthof Test$/.test(s);
  check(hotelRows.every((r) => r.places == null || hotelLine(r.places)), `the hotel day: its places line is „von – nach“, „ab / bis Hotel“ or none (${hotelRows.map((r) => r.places).join(' | ')})`);
  check(hotelRows.some((r) => r.places != null && r.places.includes('Gasthof Test')), 'the hotel day: the hotel\'s name is on a places line');

  // 7 · Hotel entfernen (R4: the night stays, blue)
  await page.click('.pin.night');
  await menuItem(lang === 'de' ? 'Hotel entfernen' : 'Remove hotel');
  await waitView(() => window.__days.lastView?.ends.some((e) => e.kind === 'OVERNIGHT') && !window.__days.lastView?.ends.some((e) => e.kind === 'HOTEL'), 'blue again');
  check(await page.locator('.pin.night .daypill.blue').count() === 1, 'Hotel entfernen: the night stays as a blue pill');

  // 8 · N − / + (R5): − takes the last grey one, then − is not possible
  await settled();
  if (viewport.width <= 700) { // the overview is in the full sheet
    for (let k = 0; k < 3 && await page.$eval('#sheet', (s) => s.dataset.step) !== 'points'; k++) await page.click('#sheetStep');
  }
  // the settings are chips under the name now (owner 2026-11-27 variant 2): „N Tage ✎“ opens the days box
  check(await page.locator('#toMinus, #toPlus').count() === 0 && await page.locator('#toDays').count() === 1,
    'no − / + in the overview: a „N Tage ✎“ chip instead');
  check(await page.locator('#toLimit').count() === 1 && await page.locator('#toHours, #toAscent').count() === 0, 'no day limit set: a dashed „+ Tageslimit“ chip');
  await shot('3c-chips-no-limit');
  await daysStep('#dbMinus');
  await waitView(() => window.__days.lastView?.days === 2, '2 days');
  v = await view();
  check(v.days === 2 && !v.canRemove, 'N − in the days box: 2 days (no grey moon left)');
  await page.click('#toDays');
  await page.waitForSelector('dialog.daysbox[open]');
  check(await page.$eval('#dbMinus', (b) => b.disabled) && await page.$eval('#dbFewer', (e) => !e.hidden),
    'the days box: − greyed and says why („Erst eine Übernachtung entfernen“)');
  await page.click('#dbBack');
  await daysStep('#dbPlus');
  await waitView(() => window.__days.lastView?.days === 3, '3 days again');
  check((await view()).days === 3, 'N + : 3 days again');

  // while the planner computes: no run bar, no faded route, no wait line in the sheet (Chriss 2026-11-29: the three faces –
  // was the bar after 300 ms and the route at 45 %, owner 2026-11-27 variant A)
  await settled();
  const pbar = await page.evaluate(() => ({ ...window.__planBar, now: window.__map.getPaintProperty('planned-route', 'line-opacity') }));
  check(pbar.runs > 0 && pbar.bar === 0 && pbar.faded === 0 && pbar.line === 0 && (pbar.now ?? 1) === 1,
    `while the planner computes: no run bar, the route not faded, no wait line (${JSON.stringify(pbar)})`);
  // 9 · a tap on a day row only SHOWS that day, the pencil in front OPENS it (owner 2026-11-29 „option a“): the list stays,
  // the row is marked, the plan does not change; a second tap or Escape shows the whole trip again
  const ptsBefore = await page.evaluate(() => JSON.stringify(window.__state.points));
  const pens = await page.$$eval('#tourOverview .todays > li', (ls) => ls.map((li) => { const pen = li.querySelector('button.dayedit'), row = li.querySelector('button.today');
    const a = pen?.getBoundingClientRect(), d = row?.querySelector('.dn')?.getBoundingClientRect();
    return { w: Math.round(a?.width ?? 0), h: Math.round(a?.height ?? 0), front: !!(a && d && a.right <= d.left), outside: !!pen && !row?.contains(pen),
      label: pen?.getAttribute('aria-label') ?? '' }; }));
  check(pens.length === 3 && pens.every((x) => x.w >= 40 && x.h >= 40 && x.front && x.outside && /2|1|3/.test(x.label)),
    `a pencil in front of every day, 40 px, its own button (${JSON.stringify(pens)})`);
  const shownRow = async () => page.evaluate(() => ({ rows: document.querySelectorAll('#tourOverview .today').length, open: !!document.getElementById('toAll'),
    pressed: [...document.querySelectorAll('#tourOverview .today')].map((r) => r.getAttribute('aria-pressed')).join(','),
    pts: JSON.stringify(window.__state.points), range: window.__days.selected ?? null }));
  await page.click('#tourOverview .today[data-day="2"]');
  let sh = await shownRow();
  check(sh.rows === 3 && !sh.open && sh.pressed === 'false,true,false' && sh.pts === ptsBefore && sh.range === 2,
    `a tap on Tag 2 shows it: the list stays, the row is marked, the plan unchanged (${JSON.stringify({ ...sh, pts: sh.pts === ptsBefore })})`);
  await page.click('#tourOverview .today[data-day="2"]');
  sh = await shownRow();
  check(sh.rows === 3 && sh.pressed === 'false,false,false' && sh.range === null, `a second tap: the whole tour again (${JSON.stringify({ ...sh, pts: undefined })})`);
  await page.click('#tourOverview .today[data-day="3"]');
  await page.keyboard.press('Escape');
  sh = await shownRow();
  check(sh.pressed === 'false,false,false' && sh.range === null && !sh.open, `Escape: the whole tour again (${JSON.stringify({ ...sh, pts: undefined })})`);
  // keyboard: the pencil and the row are two stops
  await page.focus('#tourOverview .todays > li:nth-child(2) button.dayedit');
  await page.keyboard.press('Tab');
  check(await page.evaluate(() => document.activeElement?.matches('#tourOverview .today[data-day="2"]')), 'Tab: from the pencil to its row (two stops)');
  // the pencil opens the day (the day view): marked on the map and in the profile
  await page.click('#tourOverview .todays > li:nth-child(2) button.dayedit');
  const range = await page.evaluate(() => window.__profileRange ?? null);
  check(await page.locator('#tourOverview .dayview[data-day="2"]').count() === 1, 'a day row opens that day (its part marked on the map and in the profile)');
  void range;
  const dv = await page.evaluate(() => { const a = document.getElementById('toAll')?.getBoundingClientRect(); const box = document.getElementById('tourOverview')?.getBoundingClientRect();
    const title = document.querySelector('#tourOverview .dvtitle')?.getBoundingClientRect();
    return { all: a?.height ?? 0, full: !!(a && box && a.width >= box.width - 2), above: !!(a && title && a.bottom <= title.top + 1),
    pos: (document.querySelector('#tourOverview .dvtitle')?.textContent ?? '').replace(/\D+/g, '/').replace(/^\/|\/$/g, ''), add: document.getElementById('q')?.placeholder ?? '', button: !!document.getElementById('toAdd'),
    pts: document.querySelectorAll('#points > li').length, shown: [...document.querySelectorAll('#points > li')].filter((li) => getComputedStyle(li).display !== 'none').length,
    list: getComputedStyle(document.getElementById('pointsSection')).display !== 'none' }; });
  // owner 2026-11-28: „‹ Alle Tage“ full width, 44 px, on top where the eye goes; under it „Tag 2 von 3“ with ‹ ›
  check(dv.all >= 44 && dv.full && dv.above && dv.pos === '2/3' && new RegExp(lang === 'de' ? 'Ort zu Tag 2 hinzufügen' : 'day 2').test(dv.add) && !dv.button,
    `the day view: a full-width 44 px „‹ ${lang === 'de' ? 'Alle Tage' : 'All days'}“ on top, „${lang === 'de' ? 'Tag 2 von 3' : 'Day 2 of 3'}“; one search field (owner 2026-11-29): the top field reads „add a place to day 2“, no second one in the day (${JSON.stringify(dv)})`);
  check(dv.list && dv.shown >= 1 && dv.shown <= dv.pts, `the day's own points in the list (${dv.shown} of ${dv.pts})`);
  const dprof = await page.evaluate(() => ({ title: document.getElementById('profTitle')?.textContent ?? '', day: !!document.querySelector('#profile[data-day]'),
    axis: document.querySelector('#profile .axis span:last-child')?.textContent ?? '', borders: document.querySelectorAll('#profile .dayborder').length,
    km: document.querySelector('#tourOverview .dvstats b')?.textContent ?? '' }));
  const kmOf = (x) => { const m = x.match(/([\d.,]+)\s*(k?m)/); return m ? parseFloat(m[1].replace(',', '.')) / (m[2] === 'm' ? 1000 : 1) : NaN; };
  const dayKm = kmOf(dprof.km), axisKm = kmOf(dprof.axis);
  check(dprof.title === (lang === 'de' ? 'Höhenprofil · Tag 2' : 'Elevation profile · Day 2') && dprof.day && dprof.borders === 0 && Math.abs(dayKm - axisKm) <= 0.15,
    `„Höhenprofil · Tag 2“: only that day's profile, 0 … its km (${JSON.stringify(dprof)})`);
  // the finger on it says the climb of that day up to there (it said „↑ 0 m“ everywhere: the cut-out had no climb, 2026-12-28);
  // on a wide screen the small one shows once the big one is closed
  if (viewport.width > 700) {
    await page.click('#bigProfile .bpclose');
    await page.locator('#profile .profplot').scrollIntoViewIfNeeded();
    const b = await page.locator('#profile .profplot').boundingBox();
    const upTo = async (f) => { await page.mouse.move(b.x + b.width * f, b.y + b.height / 2); await page.waitForTimeout(200);
      return Number(((await page.locator('#profile .proflabel').textContent()).match(/↑ ([\d.,]+)/)?.[1] ?? 'NaN').replace(/[.,]/g, '')); };
    const [start, end] = [await upTo(0.002), await upTo(0.998)];
    const day = Number((await page.evaluate(() => document.querySelector('#tourOverview .dayview')?.innerText ?? '')).match(/↑ ([\d.,]+)/)?.[1].replace(/[.,]/g, '') ?? NaN);
    await page.mouse.move(5, 5);
    await page.click('#profileBig'); // the big one again
    check(start <= 10 && end > 0 && Math.abs(end - day) <= 12, `the day's small profile counts the day's climb: ↑ ${start} m at its start, ↑ ${end} m at its end, the day ↑ ${day} m`);
  }
  await shot('3e-day-view');
  await page.click('#toNext'); await waitUntil(async () => await page.locator('#tourOverview .dayview[data-day="3"]').count() === 1);
  check(await page.locator('#tourOverview .dayview[data-day="3"]').count() === 1, '› goes to day 3');
  await page.click('#toPrev'); await waitUntil(async () => await page.locator('#tourOverview .dayview[data-day="2"]').count() === 1);
  check(await page.locator('#tourOverview .dayview[data-day="2"]').count() === 1, '‹ back to day 2');
  const look = await page.evaluate(() => ({ range: window.__map.getPaintProperty('profile-range', 'line-color'),
    rest: window.__map.getPaintProperty('planned-route', 'line-opacity') }));
  check(look.range === '#1E3FAE' && look.rest === 0.35, `the day in route blue, the other days faded – no yellow (owner 2026-11-27 variant 3) (${JSON.stringify(look)})`);
  // the space bar after the click keeps the day (owner 2026-11-27): the row keeps no focus to be clicked again
  await page.keyboard.press('Space');
  await page.waitForTimeout(300);
  const kept = await page.evaluate(() => ({ sel: document.querySelectorAll('#tourOverview .dayview').length,
    // the day in the profile: the sheet's profile is the day's own (owner's sketch 2026-11-27) or the big one shades it
    shade: !!document.querySelector('#profile[data-day]') || [...document.querySelectorAll('.profrange')].some((d) => !d.hidden && d.style.width && d.style.width !== '0.00%'),
    rest: window.__map.getPaintProperty('planned-route', 'line-opacity') }));
  check(kept.sel === 1 && kept.shade && kept.rest === 0.35, `after the space bar the day stays marked on the map and in the profile (${JSON.stringify(kept)})`);
  // Space held = the eye: the path under the route shows, the day's mark leaves the map but stays in the profile
  await page.keyboard.down(' ');
  await page.waitForTimeout(200);
  const peek = await page.evaluate(() => ({ range: window.__map.getLayoutProperty('profile-range', 'visibility'),
    route: window.__map.getLayoutProperty('planned-route', 'visibility'),
    shade: !!document.querySelector('#profile[data-day]') || [...document.querySelectorAll('.profrange')].some((d) => !d.hidden) }));
  await page.keyboard.up(' ');
  await waitUntil(async () => await page.evaluate(() => window.__map.getLayoutProperty('profile-range', 'visibility')) === 'visible');
  const peekBack = await page.evaluate(() => window.__map.getLayoutProperty("profile-range", "visibility"));
  check(peek.range === 'none' && peek.route === 'none' && peek.shade && peekBack === "visible",
    `space held: route and the day's mark hidden on the map, the profile keeps the day (${JSON.stringify(peek)}, after: ${peekBack})`);
  await page.click('#toAll'); // „‹ Alle Tage“: the table again
  check(await page.evaluate(() => window.__map.getPaintProperty('planned-route', 'line-opacity')) === 1 &&
    await page.locator('#tourOverview .today').count() === 3, '„Alle Tage“: the table again, the whole route full');
  const qAll = await page.evaluate(() => document.getElementById('q')?.placeholder ?? '');
  check(!/Tag \d|day \d/i.test(qAll), `„Alle Tage“: the search field its own words again (${qAll})`);
  // map → day (owner 2026-11-27): a click on day 3's stretch of the route opens day 3
  const d3 = await page.evaluate(() => { const v = window.__days.lastView, r = v.rows[2], ends = v.ends;
    return { from: r.fromM, to: r.toM, last: ends[ends.length - 1] }; });
  void d3;
  await page.evaluate(() => { const p = window.__map.getSource('planned-route').serialize().data.features.flatMap((f) => f.geometry.coordinates);
    const [lo, la] = p[Math.floor(p.length * 0.92)]; window.__days.openDayAt(la, lo); });
  sh = await shownRow();
  check(sh.rows === 3 && !sh.open && sh.pressed === 'false,false,true', `a click on the last day's stretch shows that day (owner 2026-11-29: showing, not opening) (${JSON.stringify({ ...sh, pts: undefined })})`);
  await page.click('#tourOverview .today[data-day="3"]');

  // 10 · Speichern as every plan: the saved code carries the days and the night
  await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 30_000 }).catch(() => {});
  if (viewport.width <= 700) await page.click('#menuBtn'); // a phone: Save is in Plan ▾
  await page.click('#menuSavePlan');
  // the first Save of a new route asks for its name (the proposal is there)
  await page.waitForSelector('dialog.savename[open] #saveOk', { timeout: 10_000 }).then(async () => { await page.waitForTimeout(1000); await page.click('dialog.savename #saveOk'); }).catch(() => {});
  await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
  check(await page.$eval('#menuSavePlan', (b) => b.dataset.state) === 'done', 'Speichern: saved');
  const back = await page.evaluate(() => window.__engine.parse(location.href));
  check(back?.tour?.days === 3 && Object.keys(back.tour.nights).length === 1, `the plan in the address carries the tour (${JSON.stringify(back?.tour)?.slice(0, 80)})`);
  // a night change after Save asks for Save again
  await daysStep('#dbPlus');
  await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 30_000 }).catch(() => {});
  check(await page.$eval('#menuSavePlan', (b) => b.dataset.state) === 'dark', 'a day more after Save: Speichern again');
  await page.evaluate(() => document.getElementById('undo').click()); // (a phone: the full sheet may cover the undo pill)
  await waitView(() => window.__days.lastView?.days === 3, 'undo of N +');
  check((await view()).days === 3, 'undo takes N + back');
  // the „Wander-/Radrouten folgen“ level belongs to the whole trip (Chriss 2026-12-02 22:15): another level routes the
  // whole trip again with it, the days and the night stay, the trip is to save; the level back = saved again
  if (viewport.width > 700) {
    const levelOf = () => page.evaluate(() => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails ?? null));
    // the fingerprint alone: routingInfo also lists the routing data a worker holds (a fresh worker none yet)
    const fpBefore = await page.evaluate(() => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0]));
    const pick = async (l) => {
      await page.click('#activityChip');
      await page.click(`#trailsRow [data-trails="${l}"]`);
      await page.click('#activityChip');
      await waitTrue(page, (l) => window.__engine.parse(location.hash.slice(1)).then((p) => p?.trails === l), l, 15_000).catch(() => {});
      await page.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
      await page.waitForTimeout(800);
    };
    const before = await page.evaluate(() => window.__engine.parse(location.hash.slice(1)));
    await pick(2);
    const after = await page.evaluate(() => window.__engine.parse(location.hash.slice(1)));
    const fpMore = await page.evaluate(() => window.__engine.call('routingInfo').then((x) => x.split(' · ')[0]));
    check(await levelOf() === 2 && fpMore !== fpBefore, `another level: the whole tour routes with it (level ${await levelOf()}, profile changed: ${fpMore !== fpBefore})`);
    check(after?.tour?.days === before?.tour?.days && JSON.stringify(Object.keys(after?.tour?.nights ?? {})) === JSON.stringify(Object.keys(before?.tour?.nights ?? {})),
      `another level: the days and the night stay (${before?.tour?.days} → ${after?.tour?.days})`);
    check(await page.$eval('#menuSavePlan', (b) => b.dataset.state) === 'dark', 'another level on the saved trip: Speichern again');
    await pick(1);
    await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
    check(await page.$eval('#menuSavePlan', (b) => b.dataset.state) === 'done', 'the saved level again: saved');
  }

  // 11 · a normal point's menu (owner 2026-11-18): „Übernachtung hier“ first – not on the start; the point turns blue
  await page.keyboard.press('Escape');
  if (viewport.width <= 700) {
    for (let k = 0; k < 3 && await page.$eval('#sheet', (s) => s.dataset.step) !== 'small'; k++) await page.click('#sheetStep');
  }
  const overnight = lang === 'de' ? 'Als Übernachtung' : 'Set as overnight stop';
  const menuRows = () => page.$$eval('.holdpopup .pointmenu button', (bs) => bs.map((b) => b.textContent.trim()));
  const pressPin = (k) => page.evaluate((k) => document.querySelectorAll('.pin')[k].dispatchEvent(new MouseEvent('click', { bubbles: true })), k);
  await pressPin(0);
  await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
  check(!(await menuRows()).some((r) => r.includes(overnight)), 'the start point\'s menu has no „Übernachtung hier“');
  await page.keyboard.press('Escape');
  await page.waitForFunction(() => !document.querySelector('.holdpopup .pointmenu'), null, { timeout: 5_000 }).catch(() => {});
  // a plan point in the middle that is no night yet: one put in on the route (a click on it → Einfügen)
  if (await page.evaluate(() => document.querySelectorAll('.pin:not(.night)').length) < 3) {
    const n0 = await pins();
    await page.click('#fitRoute');
    await page.waitForTimeout(1200);
    const at = await page.evaluate(() => { const pts = window.__days.h.routedPlan().legs.flatMap((l) => l.points); return pts[Math.floor(pts.length * 0.8)]; });
    await clickLngLat(at[1], at[0]);
    await menuItem(lang === 'de' ? 'Als Stopp' : 'Set as stop');
    await page.waitForFunction((n) => document.querySelectorAll('.pin').length > n, n0, { timeout: 30_000 }).catch(() => {});
    await settled();
    await waitView(() => window.__days.lastView?.ends.length === 2, 'the overview after Einfügen');
  }
  const mid = await page.evaluate(() => { const ps = [...document.querySelectorAll('.pin')];
    const cands = ps.map((p, k) => [p, k]).filter(([p, k]) => k > 0 && k < ps.length - 1 && !p.classList.contains('night'));
    return cands[Math.floor(cands.length / 2)][1]; });
  await pressPin(mid);
  await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
  const rows = await menuRows();
  check(rows[0]?.includes(overnight), `a normal point's menu starts with „Übernachtung hier“ (${rows.join(' | ')})`);
  if (viewport.width > 700) await shot('4-point-menu');
  await menuItem(overnight);
  await waitView(() => window.__days.lastView?.ends.filter((e) => e.kind === 'OVERNIGHT').length === 2, 'a second blue moon');
  v = await view();
  check(v.days === 3 && v.ends.filter((k) => k === 'OVERNIGHT').length === 2 && !v.ends.includes('PROPOSAL'),
    `the point is an Übernachtung: N stays 3, the grey one goes (${v.ends})`);
  check(await page.locator('.pin.night .daypill.blue').count() === 2, 'the point is drawn as a blue pill');
  // the grey one goes from the map too (owner 2026-11-20: a grey moon left between two blue ones) – no stale marker
  check(await page.locator('.dayend.proposal').count() === 0, 'no grey moon left on the map');
  await page.evaluate(() => document.getElementById('undo').click());
  await waitView(() => window.__days.lastView?.ends.filter((e) => e.kind === 'OVERNIGHT').length === 1, 'undo of the point\'s night');
  await settled();

  // 12 · a far point in a multi-day tour (owner 2026-11-18): no „This route is very long“ question; the wait window
  // (form A, owner 2026-11-19) shows ONE bar 0–100 over the legs, never back, at most 3 rows, and Cancel; undo takes the point back
  const before = await pins();
  const last = await page.evaluate(() => window.__state.points.at(-1));
  let far = null;
  for (const d of [1, 2, 3]) {
    const pts = [...(await page.evaluate(() => window.__state.points)), [last[0] + d, last[1]]];
    const enc = pts.map(([a, b]) => `${a.toFixed(6)},${b.toFixed(6)}`).join(';');
    const ask = await page.evaluate(([e]) => window.__engine.call('longRoute', e, window.__state.activity, false), [enc]);
    if (JSON.parse(ask).ask) { far = [last[0] + d, last[1]]; break; }
  }
  check(!!far, 'a far point a normal plan would be asked about');
  await page.evaluate(() => { window.__progSeen = []; new MutationObserver(() => { const w = document.getElementById('waitwin');
    // each window its own session (the last wait's full bar may still show for a moment when the next begins)
    if (w && !w.dataset.sess) w.dataset.sess = String((window.__wwSess = (window.__wwSess ?? 0) + 1));
    const s = w && `${w.dataset.pct}|${(window.__wait.overlay().now?.steps ?? []).length}|${w.dataset.sess}`;
    if (s && window.__progSeen.at(-1) !== s) window.__progSeen.push(s); }).observe(document.body, { subtree: true, childList: true, characterData: true, attributes: true }); });
  await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, (la + window.__state.points[0][0]) / 2], zoom: 6.5 }), far);
  await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
  await clickLngLat(far[1], far[0]);
  await page.waitForSelector('dialog.longroute, .holdaddpopup button, #waitwin', { timeout: 30_000 }).catch(() => {});
  if (await page.locator('.holdaddpopup').count()) await page.click('.holdaddpopup button:first-of-type');
  await page.waitForSelector('dialog.longroute, #waitwin', { timeout: 60_000 }).catch(() => {});
  check(!(await page.$('dialog.longroute')), 'a far point in a multi-day tour: no long-route question');
  const t0 = Date.now();
  if (viewport.width > 700) await shot('5-wait-box');
  check(await page.locator('#waitwin .wwbar').count() === 1 && !/\d+ %/.test(await page.locator('#waitwin').textContent()), 'the wait window: one bar, no percent');
  check(await page.locator('#waitwin .wwcancel', { hasText: lang === 'de' ? 'Abbrechen' : 'Cancel' }).count() === 1, 'the wait window keeps Cancel');
  await settled();
  const waited = Date.now() - t0;
  // what the window said while it waited: its percent never back, never more than 3 rows, moving while it waits
  const seen = (await page.evaluate(() => window.__progSeen)).map((s) => s.split('|').map(Number));
  console.log('wait window seen (percent|rows|window):', seen.slice(0, 12).map((x) => x.join('|')).join(' '), `(${waited} ms)`);
  check(seen.length > 0, 'the wait window showed');
  check(seen.every(([p, , w], k) => !k || w !== seen[k - 1][2] || p >= seen[k - 1][0]), 'its percent never goes back (within one window)');
  check(seen.every(([, r]) => r <= 3), 'never more than 3 step rows');
  check(waited < 3000 || new Set(seen.map(([p]) => p)).size > 1, `the percent moves while it waits (${seen.map(([p]) => p).join(',')})`);
  // back as before: undo the far point
  await page.evaluate(() => document.getElementById('undo').click());
  await page.waitForFunction((n) => document.querySelectorAll('.pin').length === n, before, { timeout: 30_000 }).catch(() => {});
  check(await pins() === before, 'undo takes the far point back');

  // 13 · Meine Touren (app 73e83067, its TourCard): a multi-day row's facts start with „3 Tage · “ – the saved route,
  // then (a day more, unsaved, + Neu) the Zuletzt draft with „4 Tage · “
  const daysRe = (n) => new RegExp('^' + n + (lang === 'de' ? ' Tage' : ' days') + '( · |$)');
  const openPlans = async () => {
    if (viewport.width <= 700) await page.click('#menuBtn');
    await page.click('#menuPlans');
    await page.waitForSelector('dialog.plans[open] #planList li', { timeout: 60_000 });
    await page.waitForTimeout(300);
  };
  const statsOf = (sel) => page.$$eval(sel, (ls) => ls.map((l) => l.querySelector('.stats')?.textContent ?? ''));
  await openPlans();
  // (the imported GPX tracks are saved routes too – one day, no „N Tage“)
  const savedStats = await statsOf('#planList li.saved:not([data-zuletzt])');
  check(savedStats.filter((s) => daysRe(3).test(s)).length === 1 && savedStats.filter((s) => !daysRe(3).test(s)).every((s) => !/ (Tage|days)/.test(s)), `the saved multi-day route's row: „3 ${lang === 'de' ? 'Tage' : 'days'} · …“ (${savedStats.join(' | ')})`);
  // one climb for one trip (2026-12-28): the row says the sum of the shown days, as „Gesamt“ under them
  const upOf = (x) => (x ?? '').match(/↑\s*([\d.,]+)/)?.[1];
  const sumUp = await page.evaluate(() => window.__days.tripNumbers()?.upM ?? null);
  const rowUp = upOf(savedStats.find((s) => daysRe(3).test(s)));
  check(sumUp != null && Number(rowUp?.replace(/[.,]/g, '')) === sumUp, `the trip's row counts the climb of its days (↑ ${rowUp} m / ${sumUp} m)`);
  const badges = await page.$$eval('#planList li.saved:not([data-zuletzt]) .daysbadge', (b) => b.map((x) => x.textContent));
  check(badges.length === 1 && daysRe(3).test(badges[0]), `the app's badge „3 ${lang === 'de' ? 'Tage' : 'days'}“ on the multi-day route's picture, none on the others (${badges.join(' | ')})`);
  // only the words, no calendar sign (the app's DaysBadge since dbeaf787a, Meine Touren V1 2026-11-30)
  const badgeSigns = await page.$$eval('#planList li.saved:not([data-zuletzt]) .daysbadge svg, #planList li.saved:not([data-zuletzt]) .daysbadge .ic', (s) => s.length);
  check(badgeSigns === 0, `the badge has no calendar sign, like the app (${badgeSigns})`);
  if (viewport.width > 700) await shot('6-my-routes');
  await page.click('#closePlans');
  if (viewport.width <= 700) { // the overview is in the full sheet (step 11 left it small)
    for (let k = 0; k < 3 && await page.$eval('#sheet', (s) => s.dataset.step) !== 'points'; k++) await page.click('#sheetStep');
  }
  // a day limit through „+ Tageslimit“: chips „6 h / Tag“ and „1000 m ↑ / Tag“, each opens the box at its field
  await page.click('#toLimit');
  await page.waitForSelector('dialog.daysbox[open]');
  check(await page.evaluate(() => document.activeElement?.id) === 'dbHours', '„+ Tageslimit“ opens the days box at the hours');
  await page.fill('#dbHours', '6'); await page.fill('#dbAscent', '1000');
  await page.waitForTimeout(500);
  await page.click('#dbDone');
  await page.waitForSelector('#toHours', { timeout: 20_000 }).catch(() => {});
  const chips = await page.$$eval('.tochips .tochip', (cs) => cs.map((c) => c.textContent.trim()));
  check(chips.length === 3 && /^6 h \/ (Tag|day)$/.test(chips[1]) && /^1[.,]?000 m ↑ \/ (Tag|day)$/.test(chips[2]), `the limit chips (${chips.join(' | ')})`);
  // owner 2026-11-28: „Planung“ and the chips in one row at the sheet's 384 px – even with long values („12 Tage … 1.500 m“)
  const row = await page.evaluate(() => {
    const tops = () => [...document.querySelectorAll('.tochips > *')].map((e) => { const r = e.getBoundingClientRect(); return Math.round((r.top + r.bottom) / 4) * 2; });
    const now = tops();
    const d = document.getElementById('toDays'), a = document.getElementById('toAscent');
    const keep = [d?.firstChild?.textContent, a?.textContent];
    if (d?.firstChild) d.firstChild.textContent = d.firstChild.textContent.replace(/^\d+/, '12');
    if (a) a.textContent = a.textContent.replace(/^[\d.,]+/, '1.500');
    const long = tops();
    if (d?.firstChild) d.firstChild.textContent = keep[0]; if (a) a.textContent = keep[1];
    return { now, long, w: Math.round(document.getElementById('sheet').getBoundingClientRect().width) };
  });
  if (viewport.width > 700) check(new Set(row.now).size === 1 && new Set(row.long).size === 1,
    `„Planung“ + chips in one row at ${row.w} px, also with long values (${JSON.stringify(row)})`);
  await shot('3d-chips-limits');
  // the activity chip „Wandern · T2“ in one line next to Teilen · Umkehren (owner's glitch 2026-11-28: it wrapped)
  const chipLines = await page.evaluate(() => { const sp = document.querySelector('#activityChip span'); if (!sp) return -1;
    const r = sp.getBoundingClientRect(), lh = parseFloat(getComputedStyle(sp).lineHeight) || 20; return Math.round(r.height / lh); });
  check(chipLines === 1, `the activity chip in one line (${chipLines} lines)`);
  await page.click('#toAscent');
  await page.waitForSelector('dialog.daysbox[open]');
  check(await page.evaluate(() => document.activeElement?.id) === 'dbAscent', 'the ascent chip opens the days box at the ascent');
  await page.click('#dbBack');
  // a short day limit, then another activity: the days follow the limits (owner 2026-11-27: Hilden → München on foot
  // 40 days, on the bike still 40 – PlanDays.followLimits); back on foot they come back
  await page.click('#toHours');
  await page.waitForSelector('dialog.daysbox[open]');
  await page.fill('#dbHours', '0.25'); await page.waitForTimeout(800);
  await page.click('#dbDone');
  await page.waitForTimeout(1500);
  await waitView(() => (window.__days.lastView?.days ?? 0) > 2, 'days for 15 min a day');
  const footDays = await page.evaluate(() => window.__days.lastView?.days ?? 0);
  await page.click('#activityChip'); await page.click('#activityMenu [data-group=bike]'); await shot('3f-activity-c'); await page.click('#activityMenu [data-act=BIKE_TOURING]');
  // the days as the view shows them once they are worked out for the bike route (read in the same wait: the follow-up
  // run of followLimits clears the view for a moment – a later read could see none)
  const bikeDays = await page.waitForFunction((n) => { const d = window.__days.lastView?.days ?? n; return d > 0 && d < n ? d : false; }, footDays, { timeout: 60_000 })
    .then((h) => h.jsonValue(), () => { check(false, 'waited for fewer days on the bike'); return 0; });
  check(bikeDays < footDays, `another activity: the days follow the limits (on foot ${footDays}, by bike ${bikeDays})`);
  await page.click('#activityChip'); await page.click('#activityMenu [data-group=hike]'); await page.click('#activityMenu [data-sac="2"]');
  const backDays = await page.waitForFunction((n) => ((window.__days.lastView?.days ?? 0) === n ? n : false), footDays, { timeout: 60_000 })
    .then((h) => h.jsonValue(), () => { check(false, 'waited for the foot days again'); return 0; });
  check(backDays === footDays, `back on foot: ${footDays} days again (${backDays})`);
  await page.click('#toHours');
  await page.waitForSelector('dialog.daysbox[open]');
  await page.fill('#dbHours', '6'); await page.waitForTimeout(800);
  await page.click('#dbDone');
  await page.waitForTimeout(1500);
  await page.click('#toDays');
  await page.waitForSelector('dialog.daysbox[open]');
  for (let k = 0; k < 6 && !/^4\b/.test(await page.textContent('#dbN')); k++) { await page.click(/^[123]\b/.test(await page.textContent('#dbN')) ? '#dbPlus' : '#dbMinus'); await page.waitForTimeout(200); }
  await page.click('#dbDone');
  await waitView(() => window.__days.lastView?.days === 4, '4 days before + New');
  if (viewport.width <= 700) await page.click('#menuBtn'); // a phone: Neu is in Plan ▾
  await replacing(page, () => page.click('#newPlan'));
  await page.waitForFunction(() => document.querySelectorAll('.pin').length === 0, null, { timeout: 10_000 }).catch(() => {});
  await page.waitForTimeout(300);
  await openPlans();
  // Verwerfen put the tour into the recycle bin (Chriss 2026-12-10); Restore makes it the Zuletzt draft
  await page.click('#plansBin'); await page.waitForSelector('#planList .binkeep');
  const binRows = await page.$$eval('#planList .binrow', (r) => r.length);
  check(binRows === 1, `+ New, Discard: the multi-day tour in the recycle bin (${binRows} row)`);
  await page.click('#planList .binrow .r-restore');
  if (await page.isVisible('#binBack')) await page.click('#binBack');
  await page.waitForSelector('#planList li.draft', { timeout: 10_000 }).catch(() => {});
  const draftStats = await statsOf('#planList li.draft');
  check(draftStats.length === 1 && daysRe(4).test(draftStats[0]), `the Zuletzt draft of a multi-day tour: „4 ${lang === 'de' ? 'Tage' : 'days'} · …“ (${draftStats.join(' | ')})`);
  await page.click('#closePlans');

  // the saved trip made a day tour again (Chriss 2026-12-06 20:20): Save never writes it over the trip – a new route
  // proposed as „<name> (2)“, the trip stays as it was; then back to the trip (its link is the saved trip again)
  if (viewport.width > 700) {
    // the saved trip opened from Meine Touren
    await openPlans();
    await replacing(page, () => page.click('#planList li.saved:not([data-zuletzt]) button.open, #planList li.saved:not([data-zuletzt]) > button').catch(() => {}));
    await page.waitForFunction(() => window.__state.tour && window.__state.savedId && document.body.dataset.planning !== '1' && (window.__days.lastView?.days ?? 0) >= 2, null, { timeout: 120_000 }).catch(() => {});
    const before = await page.evaluate(async () => { const s = window.__state;
      return { title: s.savedTitle, id: s.savedId, n: (await window.__sync.list(window.__sync.open)).filter((p) => p.kind === 'plan').length }; });
    await page.evaluate(async () => { const s = window.__state;
      await window.__days.h.apply({ points: s.points, pinned: s.meta.flatMap((m, i) => (m.pinned ? [i] : [])), names: {}, tour: null }); });
    await page.waitForFunction(() => !window.__state.tour && document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 60_000 }).catch(() => {});
    await page.click('#menuSavePlan');
    const proposed = await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 }).then(async () => { await page.waitForTimeout(800);
      return page.$eval('#saveTitle', (i) => i.value); }, () => null);
    await page.click('dialog.savename #saveOk').catch(() => {});
    await page.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
    const after = await page.evaluate(async (id) => { const all = (await window.__sync.list(window.__sync.open)).filter((p) => p.kind === 'plan');
      const old = all.find((p) => p.id === id);
      const back = old ? await window.__engine.parse('https://x/#p=' + old.plan) : null;
      return { n: all.length, id: window.__state.savedId, oldDays: back?.tour?.days ?? null }; }, before.id);
    const oldDays = after.oldDays;
    check(proposed === `${before.title} (2)` && after.n === before.n + 1 && after.id !== before.id && oldDays >= 2,
      `a saved trip made a day tour: Save proposes „${before.title} (2)“ and makes a new route, the trip stays (proposed ${JSON.stringify(proposed)}, routes ${before.n} → ${after.n}, the trip's days ${oldDays})`);
  }
  check(errors.length === 0, `no page errors (${errors.slice(0, 6).join(' | ')})`);
  void T;
  await ctx.close();
}

try {
  await run('en', { width: 1280, height: 800 }, null);
  if (shots) {
    fs.mkdirSync(shots, { recursive: true });
    await run('de', { width: 1440, height: 900 }, 'desktop-de');
    await run('de', { width: 390, height: 844 }, 'narrow-de');
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
