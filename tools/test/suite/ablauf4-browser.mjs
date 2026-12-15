// Full suite, Ablauf 4 „Zu Fuß von München nach Venedig“ (Chriss 2026-12-11) – the browser's steps 1, 2 and 4
// (tests-onboarding-szenarien.md): 1 the browser paired with the phone, München → Venedig planned through the whole way
// (a stretch without a way would be red and named); 2 „Mehrtagestour“: the days, one night at a hotel, saved – every day
// with distance, time and ascent; 4 in the evening the plan in the browser is unchanged and no recording came.
// Step 3 is the phone's (Tag 1 walked); the sides meet in <out>/handoff/ablauf4-*.json.
// Usage: node tools/test/suite/ablauf4-browser.mjs [--steps 1-2 | --steps 4] [--only Ablauf4:Schritt2] [--out dir]
import fs from 'node:fs';
import path from 'node:path';
import { args, config, strings, steps, waitState, expect, handoff } from './lib/steps.mjs';
import { browser, openPlanner, code, calm, planned, redLine, answerReplace, pairPhone, min } from './lib/planner.mjs';

const a = args();
const C = config.ablauf4, t = strings(config.lang);
const profile = path.join(a.out, 'ablauf4-profile');
const state = path.join(a.out, 'ablauf4-state.json');
const kept = fs.existsSync(state) ? JSON.parse(fs.readFileSync(state, 'utf8')) : {};
const keep = (o) => { Object.assign(kept, o); fs.mkdirSync(a.out, { recursive: true }); fs.writeFileSync(state, JSON.stringify(kept, null, 1)); };
const firstStep = a.steps?.[0] ?? (a.only.length ? Math.min(...a.only.map((s) => Number(s.split('Schritt')[1]))) : 1);
if (firstStep === 1) fs.rmSync(profile, { recursive: true, force: true });
let ctx = null, page = null;
const open = async (hash = '') => {
  if (!ctx) ({ ctx, page } = await browser(profile, (c) => c.route('**/near', (r) => r.fulfill({ status: 204 }))));
  await openPlanner(page, hash);
};
/** The days as the overview shows them: one row a day with its numbers. */
const dayRows = () => page.$$eval('#tourOverview .today', (ls) => ls.map((l) => ({ day: l.querySelector('.dn')?.textContent?.trim() ?? '',
  vals: [...l.querySelectorAll('.ck, .cu, .ct')].map((c) => c.textContent.trim()) })));
const menuItem = async (label) => { await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
  await page.locator('.holdpopup .pointmenu button', { hasText: label }).first().click(); };

const list = [
  { n: 1, name: 'Mit dem Handy verbunden: München → Venedig, die Route rechnet ganz durch', run: async ({ say }) => {
    await open();
    await pairPhone(page, a, 'ablauf4', min(C.minutes.pair));
    const c = await code(page, { points: C.points, activity: C.activity, sac: C.sac, title: C.tourName });
    await page.goto(config.planner + '#p=' + c);
    await answerReplace(page);
    // a long plan: „Die Route ist lang … Weiter warten?“ is answered with Weiter warten (the user wants the whole way)
    const until = Date.now() + min(C.minutes.plan);
    while (Date.now() < until) {
      const s = await page.evaluate(() => ({ done: document.body.dataset.planning !== '1' && !!window.__state?.plan && window.__state.points.length >= 2,
        slow: !!document.querySelector('#msgcards .msgcard') && [...document.querySelectorAll('#msgcards .msgcard button')].map((b) => b.textContent.trim()) }));
      if (s.done) break;
      if (s.slow && s.slow.includes(t('plan_slow_wait'))) { say('  „Weiter warten“'); await page.locator('#msgcards .msgcard button', { hasText: t('plan_slow_wait') }).click(); }
      await page.waitForTimeout(1000); // a poll: the long plan's state asked again
    }
    await planned(page, C.points.length, 60_000);
    const p = await page.evaluate(() => ({ km: window.__state.plan.distanceM / 1000, straight: window.__state.plan.legs.filter((l) => l.straight).length,
      noWay: window.__state.plan.legs.filter((l) => l.noWay).length }));
    const red = await redLine(page);
    say(`  ${p.km.toFixed(0)} km, ${p.straight} gerade Stücke${red ? `, rot: ${red}` : ''}`);
    // the whole way routed – or a stretch without a way, then red and named (never silent)
    expect(!p.straight || (!!red && p.noWay > 0), 'die Route ganz durch (oder ein Stück ohne Weg rot und genannt)', `${p.straight} gerade Stücke ohne rote Zeile`);
    expect(p.km > 450 && p.km < 800, 'eine Route von etwa 500–700 km', `${p.km.toFixed(0)} km`);
  } },

  { n: 2, name: '„Mehrtagestour“: Tage, eine Übernachtung im Hotel, gespeichert – jeder Tag mit Strecke, Zeit und Höhenmetern', run: async ({ say }) => {
    // the pairing window of step 1 is still open over the page (it stays after „Verbunden“): closed as a person does
    if (page) {
      const x = page.locator('dialog.pair[open] button.close, dialog.pair[open] .iconbtn[aria-label], dialog.pair[open] button', { hasText: /Schließen|Fertig|OK|Close|Done/ }).first();
      if (await x.count()) await x.click().catch(() => {});
      if (await page.locator('dialog.pair[open]').count()) await page.keyboard.press('Escape');
      await waitState(page, () => !document.querySelector('dialog.pair[open]'), null, 15_000, () => Promise.resolve('das Verbinden-Fenster bleibt offen'));
      // closed after a pairing, the open plan goes to the phone: a new plan's Save asks for its name (main.ts afterPairing,
      // the app's way) – answered as a person does, with the trip's name (donald's run 20:3x: „Plan speichern“ stayed open)
      if (await page.waitForSelector('dialog.savename[open] #saveOk', { timeout: 5_000 }).then(() => true, () => false)) {
        say('  „Plan speichern“ nach dem Verbinden: Name der Reise');
        await page.fill('#saveTitle', C.tourName); await page.click('dialog.savename #saveOk');
        await waitState(page, () => !document.querySelector('dialog.savename[open]'), null, 30_000, () => Promise.resolve('„Plan speichern“ bleibt offen'));
      }
    }
    if (!page) { // this step alone (--only): the way of step 1 opened as its link
      await open();
      await page.goto(config.planner + '#p=' + await code(page, { points: C.points, activity: C.activity, sac: C.sac, title: C.tourName }));
      await answerReplace(page);
      await waitState(page, () => document.body.dataset.planning !== '1' && !!window.__state?.plan && window.__state.points.length > 2, null, min(C.minutes.plan),
        async () => { await page.locator('#msgcards .msgcard button', { hasText: t('plan_slow_wait') }).click({ timeout: 500 }).catch(() => {}); return 'plant noch'; });
    }
    await calm(page);
    // the days box needs the route of these points (main.ts routedPlan): a long way may still settle a moment – asked again
    let box = false;
    for (let k = 0; k < 6 && !box; k++) {
      await page.click('#menuMultiDay');
      box = await page.waitForSelector('dialog.daysbox[open], #tourGuide:not([hidden])', { timeout: 10_000 }).then(() => true, () => false);
    }
    if (!(await page.isVisible('dialog.daysbox[open]'))) {
      await page.waitForSelector('#tourGuide:not([hidden])');
      await waitState(page, () => !document.getElementById('tgNext')?.disabled, null, min(2), () => Promise.resolve('„Weiter“ bleibt grau'));
      await page.click('#tgNext');
      await page.waitForSelector('dialog.daysbox[open]');
    }
    // the days from a limit per day, as a hiker sets it
    await page.fill('#dbHours', String(C.maxHoursPerDay));
    await waitState(page, () => /\d/.test(document.getElementById('dbSuggest')?.textContent ?? ''), null, 60_000, () => page.evaluate(() => document.getElementById('dbSuggest')?.textContent ?? ''));
    await page.click('#dbDone');
    await waitState(page, () => (window.__days?.lastView?.days ?? 0) > 1, null, min(3), () => page.evaluate(() => `days ${window.__days?.lastView?.days}`));
    const days = await page.evaluate(() => window.__days.lastView.days);
    say(`  ${days} Tage`);
    // one night at a hotel: the grey moon nearest the place → „Hotel hinterlegen“, a Google Maps link of the hotel
    // as a person does: the place in the middle of the map first, then the moon that is really there to click – one under
    // the top bar was clicked through onto „Speichern“ (19:36 run: „Plan speichern“ open, no menu)
    await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la] }), C.hotel.nightNear);
    await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
    await page.waitForTimeout(500); // the moons follow the map's next frame
    const moon = await page.evaluate(([la, lo]) => {
      const ms = [...document.querySelectorAll('.dayend.proposal')].map((e) => { const r = e.getBoundingClientRect(); return { e, x: r.x + r.width / 2, y: r.y + r.height / 2 }; })
        .filter((m) => m.e.contains(document.elementFromPoint(m.x, m.y))).map(({ x, y }) => ({ x, y }));
      const q = window.__map.project([lo, la]); const r0 = window.__map.getCanvas().getBoundingClientRect();
      return ms.sort((a, b) => Math.hypot(a.x - r0.left - q.x, a.y - r0.top - q.y) - Math.hypot(b.x - r0.left - q.x, b.y - r0.top - q.y))[0] ?? null;
    }, C.hotel.nightNear);
    expect(!!moon, 'graue Monde (vorgeschlagene Übernachtungen) auf der Karte', 'keiner');
    await page.mouse.click(moon.x, moon.y);
    await menuItem(t('days_set_hotel'));
    await page.waitForSelector('dialog.hoteldlg[open]');
    const night = await page.evaluate(() => Object.values(window.__days.h.tour().nights ?? {})[0]?.at ?? null);
    const at = C.hotel.nightNear;
    await page.fill('#hotelQ', `${C.hotel.name}\nhttps://www.google.com/maps/place/${encodeURIComponent(C.hotel.name)}/@${at[0].toFixed(5)},${at[1].toFixed(5)},17z`);
    await page.waitForSelector('#hotelRes button', { timeout: 10_000 });
    await page.click('#hotelRes button');
    await waitState(page, (n) => Object.values(window.__days.h.tour().nights ?? {}).some((x) => x?.hotel?.name === n), C.hotel.name, 30_000,
      () => page.evaluate(() => JSON.stringify(window.__days.h.tour().nights)));
    // a short first day for the phone's run (donald 2026-12-11): a night about 1–2 km from the start (C.shortNight, the
    // Deutsches Museum) – „Als Übernachtung“ at that place on the route, as the night menu's rule does it
    if (C.shortNight) {
      await page.evaluate(async ([la, lo]) => { const d = window.__days; d.take(await d.rule('addNight', 0, la, lo)); }, C.shortNight);
      await waitState(page, (m) => { const r = window.__days?.lastView?.rows?.[0]; return !!r && r.toM - r.fromM <= m; }, C.shortNightMaxM ?? 3000, min(2),
        () => page.evaluate(() => JSON.stringify(window.__days?.lastView?.rows?.[0] ? { from: window.__days.lastView.rows[0].fromM, to: window.__days.lastView.rows[0].toM } : null)));
    }
    const day1M = await page.evaluate(() => { const r = window.__days.lastView.rows[0]; return Math.round(r.toM - r.fromM); });
    const daysNow = await page.evaluate(() => window.__days.lastView.days);
    say(`  Tag 1: ${day1M} m, ${daysNow} Tage`);
    // every day with its distance, time and ascent
    await waitState(page, () => document.querySelectorAll('#tourOverview .today').length > 1, null, min(3), () => Promise.resolve('keine Tageszeilen'));
    const rows = await dayRows();
    expect(rows.length === daysNow && rows.every((r) => r.vals.length >= 3 && r.vals.every((v) => /\d/.test(v))),
      'jeder Tag zeigt Strecke, Zeit und Höhenmeter', rows.filter((r) => !(r.vals.length >= 3 && r.vals.every((v) => /\d/.test(v)))).map((r) => `${r.day}: ${r.vals.join(' ')}`).join('; ') || rows.length);
    await page.click('#menuSavePlan');
    if (await page.waitForSelector('dialog.savename[open] #saveOk', { timeout: 3_000 }).then(() => true, () => false)) {
      await page.fill('#saveTitle', C.tourName); await page.click('dialog.savename #saveOk');
    }
    await waitState(page, () => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, 60_000,
      () => page.evaluate(() => `Speichern ${document.getElementById('menuSavePlan')?.dataset.state}`));
    const code1 = await page.evaluate(() => window.__state.savedCode);
    keep({ savedCode: code1, days: daysNow, night, day1M });
    handoff.put(a, 'ablauf4-tour', { title: C.tourName, days: daysNow, day1M });
  } },

  { n: 4, name: 'Abends im Browser: der Plan ist unverändert, die Aufnahmen bleiben auf dem Handy', run: async () => {
    const done = await handoff.wait(a, 'ablauf4-days-done', min(C.minutes.phoneDays)); // { recordings: [titles] } after the phone's days
    await open();
    // one sync round, waited for by its end (its time stamp), not a fixed pause
    const t0 = await page.evaluate(() => Date.now());
    await page.evaluate(() => window.__sync.syncNow());
    await waitState(page, (t) => (window.__sync.status.lastSync ?? 0) >= t, t0, C.waits?.syncRound ?? 15_000, () => page.evaluate(() => `letzter Abgleich ${window.__sync.status.lastSync}`));
    const items = await page.evaluate(async () => (await window.__sync.list()).map((p) => ({ kind: p.kind, title: p.title, plan: p.plan, mine: p.mine })));
    const tour = items.find((p) => p.kind === 'plan' && p.title === C.tourName);
    expect(!!tour, `„${C.tourName}“ im Browser`, items.map((p) => p.title));
    expect(!kept.savedCode || tour.plan === kept.savedCode, 'der Plan ist unverändert (derselbe Plan-Code wie beim Speichern)', 'ein anderer Plan-Code');
    const recs = done.recordings ?? [];
    expect(!items.some((p) => recs.includes(p.title) || (p.kind === 'track' && !p.mine)), 'keine Aufnahme im Browser', items.filter((p) => recs.includes(p.title) || (p.kind === 'track' && !p.mine)).map((p) => p.title));
  } },
];

const ok = await steps('Ablauf4', list, { a, page: () => page });
await ctx?.close();
process.exitCode = ok ? 0 : 1;
