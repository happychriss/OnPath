// Full suite, Ablauf 2 „Am Laptop vorbereitet, mit dem Handy unterwegs“ – the browser's steps (tests-onboarding-szenarien.md):
// a day tour (Chriss 2026-12-11: the usual case; the multi-day tour is Ablauf 4): 1 first visit + map build, 2 a friend's
// link (and the same link again keeps no draft), 3 my GPX tour + T levels, saved, 4 Handy verbinden (QR), 7 back in the
// browser after the phone's tour: the planned tour is there, the recording not; Trennen, then nothing comes.
// Steps 5–6 are the phone's (donald's runner); the two sides meet in <out>/handoff/*.json (lib/steps.mjs handoff).
// Real: the TEST planner, the TEST map server, real clicks. Set: only the rough place the page would get from the internet
// address (/near) – the laptop is not in the new country.
// Usage: node tools/test/suite/ablauf2-browser.mjs [--steps 1-4 | --steps 7] [--only Ablauf2:Schritt3] [--out dir]
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { args, config, repo, strings, steps, waitState, waitProgress, expect, Red, handoff } from './lib/steps.mjs';
import { pairPhone } from './lib/planner.mjs';

const require = createRequire(path.join(repo, 'web/app/package.json'));
const { chromium } = require('@playwright/test');

const a = args();
const C = config.ablauf2, url = config.planner, t = strings(config.lang), min = (m) => m * 60_000;
const profile = path.join(a.out, 'ablauf2-profile');
const state = path.join(a.out, 'ablauf2-state.json'); // what the steps hand on (the area, the tour's id) – a single step again reads it
const kept = fs.existsSync(state) ? JSON.parse(fs.readFileSync(state, 'utf8')) : {};
const keep = (o) => { Object.assign(kept, o); fs.mkdirSync(a.out, { recursive: true }); fs.writeFileSync(state, JSON.stringify(kept, null, 1)); };
const firstStep = a.steps?.[0] ?? (a.only.length ? Math.min(...a.only.map((s) => Number(s.split('Schritt')[1]))) : 1);
if (firstStep === 1) fs.rmSync(profile, { recursive: true, force: true }); // a fresh browser: nobody was at OnPath here

let ctx = null, page = null;
let near = kept.area ? C.areas.find((x) => x.name === kept.area) : C.areas[0];
async function open(hash = '') {
  if (!ctx) {
    ctx = await chromium.launchPersistentContext(profile, { viewport: { width: config.viewport[0], height: config.viewport[1] }, locale: config.lang,
      args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
    // the rough place of the internet address (the page's /near): the new country's town
    await ctx.route('**/near', (r) => r.fulfill({ status: 200, contentType: 'application/json', headers: { 'cache-control': 'no-store' },
      body: JSON.stringify({ lat: near.near[0], lon: near.near[1], city: near.name }) }));
    page = ctx.pages()[0] ?? await ctx.newPage();
  }
  await page.goto(url + hash);
  await waitState(page, () => document.body.dataset.engine === 'ready', null, min(2), () => page.evaluate(() => document.body.dataset.engine ?? 'no engine sign'));
  return page;
}
/** No wait window over the page (its veil takes clicks): a map or a plan still loading is waited for first. */
const calm = () => waitState(page, () => !document.querySelector('.waitveil'), null, min(C.minutes.build),
  () => page.evaluate(() => `${document.querySelector('#waitwin .wwtitle')?.textContent ?? ''} ${document.getElementById('waitwin')?.dataset.pct ?? ''} %`));
const code = (p) => page.evaluate((x) => window.__engine.encode({ pinned: [], names: {}, title: null, ...x }), p);
const plannedFor = (n) => waitState(page, (k) => document.body.dataset.planning !== '1' && window.__state?.plan && window.__state.points.length >= k,
  n, min(C.minutes.plan), () => page.evaluate(() => `planning ${document.body.dataset.planning}, ${window.__state?.points.length} points, plan ${!!window.__state?.plan}`));
const red = () => page.evaluate(() => { const n = document.getElementById('notice'); return n && !n.hidden && n.classList.contains('error') ? n.textContent.trim() : ''; });
const answerReplace = async (which) => { if (await page.waitForSelector('dialog.replaceask[open]', { timeout: 3_000 }).then(() => true, () => false)) await page.click(`dialog.replaceask[open] #${which}`); };
const replaceAnswer = async (which) => { await page.waitForSelector('dialog.replaceask[open]', { timeout: 15_000 }); await page.click(`dialog.replaceask[open] #${which}`); };
const line = (pts) => pts.map(([la, lo]) => `<trkpt lat="${la.toFixed(6)}" lon="${lo.toFixed(6)}"></trkpt>`).join('');

const list = [
  { n: 1, name: 'Erstbesuch: Weltkarte, „Karten laden?“, das Bau-Fenster, die Detailkarte ohne Neuladen', run: async ({ say }) => {
    // the next area nobody built yet: the question comes only there (a built area asks nothing) – each area once per run
    // the map server says which areas are still unbuilt (captain 2026-12-12: no place is used up by guessing): the first
    // one with state „none“ is taken; the page must then ask there
    const cell = ([la, lo]) => `10-${Math.floor((lo + 180) / 360 * 1024)}-${Math.floor((1 - Math.asinh(Math.tan(la * Math.PI / 180)) / Math.PI) / 2 * 1024)}`;
    const st = await fetch(new URL('maps/v1/cells/status?ids=' + C.areas.map((ar) => cell(ar.near)).join(','), url))
      .then((r) => r.json()).catch((e) => ({ error: String(e) }));
    const states = Object.fromEntries((st.cells ?? []).map((x) => [x.id, x.state]));
    say(`  Kartenserver: ${C.areas.map((ar) => `${ar.name} ${states[cell(ar.near)] ?? '?'}`).join(', ')}`);
    const free = C.areas.filter((ar) => states[cell(ar.near)] === 'none');
    expect(free.length > 0, 'ein ungebautes Gebiet in suite-config (ablauf2.areas)', st.cells ? 'Liste leer – neue Orte eintragen' : `der Kartenserver antwortet nicht (${st.error ?? JSON.stringify(st)})`);
    say(`  genommen: ${free[0].name} (${free[0].country})`);
    let asked = null;
    for (const ar of free.slice(0, 1)) {
      near = ar;
      if (ctx) { await ctx.close(); ctx = null; fs.rmSync(profile, { recursive: true, force: true }); }
      await open();
      await page.evaluate(() => { window.__suiteSameLoad = true; });
      const card = await page.waitForSelector('#msgcards .msgcard', { timeout: 20_000 }).then(() => page.evaluate(() => document.querySelector('#msgcards .msgcard').innerText), () => null);
      if (card?.includes(t('web_near_question', ar.name))) { asked = ar; break; }
      say(`  ${ar.name}: keine Frage, obwohl der Kartenserver es ungebaut nennt`);
    }
    expect(!!asked, `„${t('web_near_welcome')}“ mit „${t('web_near_question', '…')}“ für ein ungebautes Gebiet aus suite-config`, 'in keinem Gebiet gefragt');
    keep({ area: asked.name });
    await page.locator('#msgcards .msgcard button', { hasText: t('web_near_load') }).click();
    await waitState(page, () => !!document.getElementById('waitwin'), null, 30_000, () => Promise.resolve('kein Bau-Fenster'));
    const title = await page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent);
    expect([t('maps_build_new_title'), t('wait_title_map'), t('wait_title_map_place')].includes(title), `das Bau-Fenster „${t('maps_build_new_title')}“`, title);
    // the build: red when its bar and its line stand still for a minute (C.minutes.buildStall), the hard limit only past that
    await waitProgress(page, () => !document.getElementById('waitwin'),
      () => { const w = document.getElementById('waitwin'); return `${w?.querySelector('.wwbar')?.getAttribute('aria-valuenow') ?? ''}|${w?.querySelector('.wwleft')?.textContent ?? ''}|${w?.querySelector('.wwline')?.textContent ?? ''}`; },
      min(C.minutes.build), min(C.minutes.buildStall ?? 1),
      () => page.evaluate(() => `${document.querySelector('#waitwin .wwtitle')?.textContent} ${document.querySelector('#waitwin .wwbar')?.getAttribute('aria-valuenow') ?? ''} %`));
    // the detail map is drawn at the place – in the same page load
    await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la], zoom: 14 }), asked.near);
    await waitState(page, () => window.__map.areTilesLoaded() && window.__map.queryRenderedFeatures().filter((f) => !/overview/i.test(f.source)).length > 50,
      null, min(2), () => page.evaluate(() => `${window.__map.queryRenderedFeatures().length} features, sources ${[...new Set(window.__map.queryRenderedFeatures().map((f) => f.source))].join(',')}`));
    expect(await page.evaluate(() => window.__suiteSameLoad === true), 'die Detailkarte ohne Neuladen', 'die Seite wurde neu geladen');
  } },

  { n: 2, name: 'Ein Link vom Freund: kaputt sagt es klar, der richtige fragt „Plan speichern?“, derselbe Link noch einmal legt keinen Entwurf an', run: async () => {
    await open();
    await page.goto(url + '#p=AQ');
    await waitState(page, (s) => (document.getElementById('status')?.textContent ?? '').includes(s), t('msg_plan_link_unreadable'), 60_000,
      () => page.evaluate(() => document.getElementById('status')?.textContent ?? ''));
    // my own plan, not saved: the friend's link must ask first
    const mine = await code({ points: [near.start, near.offWay], activity: 'HIKE', sac: 2 });
    await page.goto(url + '#p=' + mine);
    await plannedFor(2);
    const friend = await code({ points: [near.start, near.goal], activity: 'HIKE', sac: 2, title: 'Vom Freund' });
    keep({ friend });
    await page.goto(url + '#p=' + friend);
    const q = await page.waitForSelector('dialog.replaceask[open]', { timeout: 15_000 }).then(() => page.evaluate(() => document.querySelector('dialog.replaceask[open] h2')?.textContent), () => null);
    expect(q === t('web_replace_ask_title'), `„${t('web_replace_ask_title')}“ vor dem Link`, q ?? 'keine Frage');
    await page.click('dialog.replaceask[open] #raDiscard');
    const near6 = (x, y) => Math.abs(x[0] - y[0]) < 0.002 && Math.abs(x[1] - y[1]) < 0.002;
    await waitState(page, (g) => { const p = window.__state.points.at(-1); return !!p && Math.abs((p.lat ?? p[0]) - g[0]) < 0.002 && Math.abs((p.lng ?? p.lon ?? p[1]) - g[1]) < 0.002; },
      near.goal, 60_000, () => page.evaluate(() => JSON.stringify(window.__state.points))).catch(() => {});
    await plannedFor(2);
    const shown = await page.evaluate(() => window.__state.points.map((p) => [p.lat ?? p[0], p.lng ?? p.lon ?? p[1]]));
    expect(near6(shown[0], near.start) && near6(shown.at(-1), near.goal), 'der Plan des Freundes (Start → Ziel)', shown);
    // the same link a second time (a fresh load at another address, as from the chat again): no draft of it under Zuletzt
    const drafts = () => page.evaluate(() => JSON.parse(localStorage.getItem('onpath.recent') ?? '[]').filter((r) => r.deletedAt == null).length);
    await waitState(page, () => document.body.dataset.keeping !== '1', null, 30_000, () => Promise.resolve('Behalten läuft noch')).catch(() => {});
    const before = await drafts();
    await page.goto(config.planner + '?again=1#p=' + friend);
    await waitState(page, () => document.body.dataset.engine === 'ready' && window.__state.points.length === 2, null, min(2), () => Promise.resolve('Plan nicht offen'));
    await waitState(page, () => document.body.dataset.handed === 'done' && document.body.dataset.keeping === '0', null, 30_000, () => page.evaluate(() => document.body.dataset.handed == null ? 'die Seite gibt kein Zeichen data-handed (ein Planer vor fix/link-same-plan-no-draft)'
        : `handed ${document.body.dataset.handed}, keeping ${document.body.dataset.keeping}`));
    expect(await drafts() === before, 'derselbe Link ein zweites Mal: kein neuer Entwurf unter „Zuletzt“', `${await drafts()} Entwürfe statt ${before}`);
  } },

  { n: 3, name: 'Meine GPX-Tour: ein Plan daraus, ein Stück ohne Weg rot; T1 und ein T2-Weg: dieselbe Zeile wie am Handy; die Tour gespeichert', run: async ({ say }) => {
    await open('#p=' + (kept.friend ?? await code({ points: [near.start, near.goal], activity: 'HIKE', sac: 2 })));
    await plannedFor(2);
    // the GPX: the friend's route as walked, with a stretch out to a spot without a way and back
    const legs = await page.evaluate(() => window.__state.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo])));
    const mid = Math.floor(legs.length / 2);
    const trk = [...legs.slice(0, mid), near.offWay, ...legs.slice(mid)];
    const gpx = path.join(a.out, 'ablauf2-tour.gpx');
    fs.writeFileSync(gpx, `<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="OnPath suite" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Meine Tour</name><type>hiking</type><trkseg>${line(trk)}</trkseg></trk></gpx>`);
    // „GPX“ in the header (wide; „Plan ▾ → GPX importieren“ on a phone width)
    const btn = await page.isVisible('#importGpx') ? '#importGpx' : (await page.click('#menuBtn'), '#menuImportGpx');
    const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click(btn)]);
    const asks = await page.evaluate(() => window.__replaceAsks?.() ?? false);
    await fc.setFiles(gpx);
    if (asks) await replaceAnswer('raDiscard');
    // the plan is made at once (the busy box), then the bar above the plan with the track's parts away from the plan in red
    await page.waitForSelector('dialog.trackbusy[open]', { timeout: 30_000 }).catch(() => {});
    await waitState(page, () => !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1' && !!window.__state?.plan, null, min(C.minutes.plan * 3),
      () => page.evaluate(() => `${window.__state?.points.length} points, planning ${document.body.dataset.planning}, busy ${!!document.querySelector('dialog.trackbusy[open]')}`));
    // the track's bar comes with the plan's first drawing (gpximport.ts): waited for, not a fixed pause
    await waitState(page, () => !!document.querySelector('.followrow'), null, C.waits?.followRow ?? 15_000, () => Promise.resolve('keine Track-Zeile'));
    const r1 = await red();
    // the track's parts away from the plan: the red row „Der geplante Weg folgt dem Track auf N %“ with its deviations (gpximport.ts)
    const dev = await page.evaluate(() => [...document.querySelectorAll('.followrow.dev')].filter((e) => e.getClientRects().length).map((e) => e.textContent.trim()).join(' '));
    expect(!!r1 || dev.includes(t('web_gpx_follows', '').split('%')[0].trim().slice(0, 20)), 'das Stück ohne begehbaren Weg rot (die rote Zeile oder die rote Abweichung unter dem Track)', 'nichts Rotes');
    say(`  GPX: ${r1 || dev}`);
    // T1 and a T2 path: a stretch the route takes at T2 only, found from the routing data (T2's line far from T1's)
    const lineAt = async (sac, from = near.start, to = near.goal) => {
      const c = await code({ points: [from, to], activity: 'HIKE', sac });
      await page.goto(url + '#p=' + c);
      if (await page.waitForSelector('dialog.replaceask[open]', { timeout: 3_000 }).then(() => true, () => false)) await page.click('dialog.replaceask[open] #raDiscard');
      await waitState(page, ([f, k]) => { const p = window.__state.points; return p.length === 2 && window.__state.sac === k && Math.abs((p[0].lat ?? p[0][0]) - f[0]) < 0.002
        && Math.abs((p[0].lng ?? p[0].lon ?? p[0][1]) - f[1]) < 0.002; }, [from, sac], 60_000, () => page.evaluate(() => JSON.stringify([window.__state.points, window.__state.sac])));
      await plannedFor(2);
      return page.evaluate(() => window.__state.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo])));
    };
    const m = (p, q) => Math.hypot((q[1] - p[1]) * Math.cos(p[0] * Math.PI / 180), q[0] - p[0]) * 111_320;
    const l2 = await lineAt(2), l1 = await lineAt(1);
    const off = l2.map((p) => [p, Math.min(...l1.map((q) => m(p, q)))]).sort((x, y) => y[1] - x[1]);
    let t2Path = near.t2Path ?? (off[0]?.[1] > 150 ? off[0][0] : null);
    if (!t2Path) {
      // no stretch only T2 takes here: the known one (suite-config t2Fallback), the same the phone checks
      const f = C.t2Fallback;
      say(`  ${near.name}: T1 und T2 gehen denselben Weg – der T2-Weg von ${f.name}`);
      await lineAt(1, f.start, f.goal);
      t2Path = f.t2Path;
    }
    await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la], zoom: 15 }), t2Path);
    await waitState(page, () => !window.__map.isMoving() && window.__map.areTilesLoaded(), null, C.waits?.mapDrawn ?? 15_000, () => Promise.resolve('die Karte lädt noch'));
    const xy = await page.evaluate(([la, lo]) => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([lo, la]); return [r.left + q.x, r.top + q.y]; }, t2Path);
    await page.mouse.click(xy[0], xy[1]);
    if (await page.waitForSelector('.holdaddpopup button', { timeout: 4_000 }).then(() => true, () => false)) {
      const rows = await page.$$eval('.holdaddpopup button', (b) => b.map((x) => x.textContent.trim()));
      await page.locator('.holdaddpopup button').nth(Math.max(0, rows.findIndex((r) => /Zwischen|Stopp|einfügen|stop/i.test(r)))).click();
    }
    await plannedFor(3);
    await waitState(page, () => /^\d+:done$/.test(document.body.dataset.detour ?? ''), null, min(2), () => page.evaluate(() => document.body.dataset.detour ?? ''));
    const r2 = await red();
    expect(/②/.test(r2) && /T2/.test(r2), 'die rote Zeile nennt ② und T2', r2 || 'keine rote Zeile');
    handoff.put(a, 'ablauf2-t2line', { line: r2.replace(/^⚠\s*/, '').replace(new RegExp(`\\s*${t('common_show')}$`), ''), point: t2Path });
    // the day tour saved – the friend's route of the new country, the one that goes to the phone
    await page.goto(url + '#p=' + (kept.friend ?? await code({ points: [near.start, near.goal], activity: 'HIKE', sac: 2 })));
    await answerReplace('raDiscard');
    await plannedFor(2);
    await calm();
    await page.click('#menuSavePlan');
    await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
    await page.fill('#saveTitle', C.tourName); await page.click('#saveOk');
    await waitState(page, () => !!window.__state.savedId, null, 30_000, () => Promise.resolve('nicht gespeichert'));
    const saved = await page.evaluate(async (n) => (await window.__sync.list()).find((p) => p.title === n && p.kind === 'plan'), C.tourName);
    expect(!!saved, `„${C.tourName}“ in Meine Touren`, 'nicht in der Liste');
    keep({ tourId: saved.id });
  } },

  { n: 4, name: '„Handy verbinden“: der QR-Code ist genau der Verbindungslink, das Handy verbindet, die Ziffern sind gleich', run: async () => {
    await open();
    await pairPhone(page, a, 'ablauf2', min(C.minutes.pair));
  } },

  { n: 7, name: 'Zurück im Browser: die geplante Tour ist da, die Aufnahme nicht; Trennen, danach kommt nichts mehr an', run: async () => {
    const day = await handoff.wait(a, 'ablauf2-day-done', min(C.minutes.phoneDay)); // { recording: its title } after the phone's step 6
    await open();
    // one sync round, waited for by its end (its time stamp), not a fixed pause
    const t0 = await page.evaluate(() => Date.now());
    await page.evaluate(() => window.__sync.syncNow());
    await waitState(page, (t) => (window.__sync.status.lastSync ?? 0) >= t, t0, C.waits?.syncRound ?? 15_000, () => page.evaluate(() => `letzter Abgleich ${window.__sync.status.lastSync}`));
    const items = await page.evaluate(async () => (await window.__sync.list()).map((p) => ({ id: p.id, kind: p.kind, title: p.title, mine: p.mine, at: p.updatedAt })));
    expect(items.some((p) => p.title === C.tourName && p.kind === 'plan'), `„${C.tourName}“ im Browser`, items.map((p) => p.title));
    expect(!items.some((p) => p.title === day.recording || (p.kind === 'track' && !p.mine)), `die Aufnahme „${day.recording}“ nicht im Browser`, items.map((p) => `${p.kind}:${p.title}`));
    await calm();
    await page.click('#syncBadge');
    await page.waitForSelector('#unpair', { timeout: 10_000 });
    await page.click('#unpair');
    await page.waitForSelector('#unpairGo', { timeout: 10_000 });
    await page.click('#unpairGo');
    await waitState(page, () => !window.__sync.status.paired, null, 60_000, () => Promise.resolve('noch verbunden'));
    handoff.put(a, 'ablauf2-unpaired', { at: Date.now() });
    await handoff.wait(a, 'ablauf2-phone-after-unpair', min(C.minutes.pair)); // the phone saved something new after Trennen
    const until = Date.now() + min(C.minutes.afterUnpair);
    while (Date.now() < until) { await page.evaluate(() => window.__sync.syncNow()).catch(() => {}); await page.waitForTimeout(15_000); }
    const after = await page.evaluate(async () => (await window.__sync.list()).map((p) => ({ id: p.id, at: p.updatedAt })));
    const before = new Map(items.map((p) => [p.id, p.at]));
    const came = after.filter((p) => before.get(p.id) !== p.at);
    expect(!came.length, 'nach dem Trennen kommt nichts mehr an', `${came.length} neue oder geänderte Einträge`);
  } },
];

const ok = await steps('Ablauf2', list, { a, page: () => page });
await ctx?.close();
process.exitCode = ok ? 0 : 1; // the report says which step
