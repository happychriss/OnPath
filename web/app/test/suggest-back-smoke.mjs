// Esc is one step back in the round-trip suggestions (owner Chriss 2026-12-13, tester feedback 9 + 10: „Zurück geht immer
// genau einen Schritt zurück“; the app's Back, SuggestSlice.back / backToCards):
//  - the cards → Esc = „Wunsch ändern“: the wish again with the values searched for; Esc there closes it all;
//  - „Übernehmen“, then Esc in the plan (unchanged) → the same cards again, the taken one chosen, no new search;
//  - the plan changed after the take (Undo + Redo – the same points, still a change) → Esc brings no cards; the plan stays.
// The search itself is a stub (five fixed loops around Hilden, its calls counted): this smoke is about the steps, not the
// method (suggest-smoke.mjs runs that). „Übernehmen“ is real (planFromTrack): needs E5_N50.rd5. Words by their keys.
// Usage: node test/suggest-back-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitTrue } from './waittrue.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
if (!fs.existsSync(path.join(segments, 'E5_N50.rd5'))) { console.log(`skip: needs E5_N50.rd5 in ${segments}`); process.exit(0); }
const de = fs.readFileSync(path.resolve(here, '../../../strings/src/commonMain/composeResources/values-de/strings_suggest.xml'), 'utf8');
const word = (k) => {
  const m = new RegExp(`<string name="${k}">([^<]*)</string>`).exec(de);
  if (!m) throw new Error(`strings_suggest.xml (de) has no ${k}`);
  return m[1].replace(/\\'/g, "'").replace(/\\"/g, '"').replace(/&amp;/g, '&');
};
const HILDEN = [51.168, 6.9395];

// five small loops from Hilden (dense lines, as the method gives them)
function loop(dLat, dLon) {
  const corners = [HILDEN, [HILDEN[0] + dLat, HILDEN[1] + dLon / 2], [HILDEN[0], HILDEN[1] + dLon], [HILDEN[0] - dLat, HILDEN[1] + dLon / 2], HILDEN];
  const out = [];
  for (let i = 0; i < corners.length - 1; i++) {
    const [a, b] = [corners[i], corners[i + 1]];
    for (let k = 0; k < 15; k++) out.push([a[0] + ((b[0] - a[0]) * k) / 15, a[1] + ((b[1] - a[1]) * k) / 15]);
  }
  out.push(HILDEN);
  return out.map(([la, lo]) => [Number(la.toFixed(6)), Number(lo.toFixed(6))]);
}
const CARDS = [1, 2, 3, 4, 5].map((n) => ({ id: n, name: `Runde ${n}`, badge: null, loopKm: null, km: 3 + n, hours: 1 + n / 4, ascent: 20 * n,
  line: 'über Feld und Wald', pills: [], coords: loop(0.004 + n * 0.0015, 0.008 + n * 0.002) }));

const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
// scrollbars as a user has them (headless Chromium hides them by default): the cards' bar is checked below
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'], ignoreDefaultArgs: ['--hide-scrollbars'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

async function open() {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 860 } });
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  await page.goto(`${url}index.html?lang=de`);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la], zoom: 14 }), HILDEN);
  // the search: a stub with five fixed cards, its calls counted
  await page.evaluate((cards) => {
    window.__searches = 0;
    window.__engine.suggest = async () => { window.__searches++; return JSON.stringify({ cards, notes: [] }); };
  }, CARDS);
  await page.waitForTimeout(500);
  return { ctx, page, errors };
}
/** The first tap's menu at Hilden → „Rundtouren vorschlagen“ → the wish. */
async function wish(page) {
  const p = await page.evaluate(([la, lo]) => { const q = window.__map.project([lo, la]), r = window.__map.getCanvas().getBoundingClientRect(); return [q.x + r.x, q.y + r.y]; }, HILDEN);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {});
  await page.mouse.click(p[0], p[1]);
  await page.locator('.pointmenu button', { hasText: word('suggest_ui_from_here') }).click();
  await page.waitForSelector('#suggestPanel #sgOk');
}
const look = (page) => page.evaluate(() => ({
  wish: !!document.querySelector('#suggestPanel #sgOk'),
  cards: document.querySelectorAll('#suggestStrip .sgcard').length,
  chosen: [...document.querySelectorAll('#suggestStrip .sgcard')].findIndex((c) => c.classList.contains('on')),
  time: document.getElementById('sgTimeVal')?.textContent ?? null,
  points: window.__state.points.length, searches: window.__searches,
}));
/** The plan at rest: no route run, and its points the same for a whole second (the router's snap is in). */
async function settled(page) {
  await waitTrue(page, async () => {
    if (document.body.dataset.planning === '1') return false;
    const a = JSON.stringify(window.__state.points);
    await new Promise((r) => setTimeout(r, 1000));
    return document.body.dataset.planning !== '1' && JSON.stringify(window.__state.points) === a;
  }, null, 60_000, 100).catch(() => {}); // expected: never at rest – the check after it says so
}
async function esc(page) { await page.keyboard.press('Escape'); await page.waitForTimeout(300); }
/** „Übernehmen“ on card [i]: the plan made of it, the cards gone. */
async function take(page, i) {
  await page.click(`#suggestStrip .sgcard:nth-child(${i + 1})`);
  await page.click(`#suggestStrip .sgcard:nth-child(${i + 1}) .sgtake`);
  return page.waitForFunction(() => !document.getElementById('suggestStrip') && document.body.dataset.planning !== '1'
    && window.__state.points.length >= 3, null, { timeout: 120_000 }).then(() => true, () => false);
}

try {
  // ---- the cards → Esc = the wish with its values; Esc there = all closed ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    const preset = (await look(page)).time;
    for (let i = 0; i < 4; i++) await page.click('#sgTime .sgpm[data-d="1"]'); // „egal“ → etwa 2 h and three steps up: a value of its own
    const asked = (await look(page)).time;
    check(asked != null && asked !== preset, `the wish: + moves the time (${preset} → ${asked})`);
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await page.evaluate(() => document.activeElement?.blur?.());
    let s = await look(page);
    check(s.cards === 5 && s.searches === 1, `five cards from one search (${s.cards}, ${s.searches})`);
    await esc(page);
    s = await look(page);
    check(s.wish && s.cards === 0 && s.time === asked, `cards → Esc: the wish again with the values searched for (wish ${s.wish}, time ${s.time})`);
    await esc(page);
    s = await look(page);
    check(!s.wish && s.cards === 0 && !(await page.$('#suggestPanel')), 'the wish → Esc: everything closed, no way back to the cards');
    check(s.searches === 1, `no new search meanwhile (${s.searches})`);
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- „Übernehmen“ → Esc in the unchanged plan = the same cards, no new search ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]'); // a time (all „egal“ at first – OK asks for a length or a time)
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    const planned = await take(page, 1);
    const n = (await look(page)).points;
    check(planned, `„Übernehmen“ → a plan (${n} points)`);
    // Esc at once, while the route may still be worked out (CI 2026-12-13: Esc in that time did nothing) – a later snap is no change
    await esc(page);
    let s = await look(page);
    check(s.cards === 5 && s.chosen === 1 && s.searches === 1, `plan → Esc: the five cards again, the taken one chosen, no new search (${s.cards} cards, chosen ${s.chosen}, ${s.searches} search)`);
    check(s.points === n, `the plan stays under them (${s.points} points)`);
    await esc(page);
    s = await look(page);
    check(s.wish && s.cards === 0, 'and Esc on them opens the wish again');
    await esc(page);
    s = await look(page);
    check(!s.wish && s.cards === 0 && s.points === n, `Esc in the wish closes it; the plan stays (${s.points} points)`);
    await esc(page);
    check((await look(page)).cards === 0, 'Esc once more: no cards any more (they were closed)');
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- the plan changed after the take → Esc brings no cards ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]'); // a time (all „egal“ at first – OK asks for a length or a time)
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await take(page, 0);
    await page.waitForFunction(() => !document.getElementById('undo').disabled, null, { timeout: 30_000 });
    const n = (await look(page)).points;
    await page.click('#undo');
    await page.waitForFunction(() => !document.getElementById('redo').disabled, null, { timeout: 30_000 });
    await page.click('#redo');
    await page.waitForFunction((k) => window.__state.points.length === k && document.body.dataset.planning !== '1', n, { timeout: 60_000 });
    await page.evaluate(() => document.activeElement?.blur?.());
    await esc(page);
    const s = await look(page);
    check(s.cards === 0 && !s.wish && s.points === n, `plan changed (Undo + Redo) → Esc: no old cards, the plan stays (${s.cards} cards, ${s.points} points)`);
    check(s.searches === 1, `no new search (${s.searches})`);
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- the cards back over the taken plan → another card: it replaces the untouched suggestion without the question ----
  // (donald on plan-test 2026-12-13: „Plan speichern?“ came, and its Abbrechen lost the cards)
  {
    const { ctx, page, errors } = await open();
    await page.evaluate(() => { window.__asked = 0; new MutationObserver(() => { if (document.querySelector('dialog.replaceask')) window.__asked++; })
      .observe(document.body, { childList: true, subtree: true }); });
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]');
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await take(page, 1);
    const first = await page.evaluate(() => JSON.stringify(window.__state.points));
    await esc(page);
    check((await look(page)).cards === 5, 'taken → Esc: the cards again');
    await take(page, 3);
    await page.waitForTimeout(500);
    const asked = await page.evaluate(() => window.__asked);
    if (asked) await page.click('dialog.replaceask #raCancel').catch(() => {}); // expected: only on the old code
    const now = await page.evaluate(() => JSON.stringify(window.__state.points));
    check(asked === 0 && now !== first, `another card over the untouched suggestion: no „Plan speichern?“, the plan is the new loop (asked ${asked}, replaced ${now !== first})`);
    await esc(page);
    const s = await look(page);
    check(s.cards === 5 && s.chosen === 3 && s.searches === 1, `… and Esc brings the cards back, the new one chosen, no new search (${s.cards} cards, chosen ${s.chosen}, ${s.searches} search)`);
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- another card over the taken loop: its numbers go at once – never the old route's while the new one routes
  //      (never someone else's numbers, items/2026-12-06-planner-shows-the-previous-route-numbers-while-loading.md) ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]');
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await take(page, 1);
    await settled(page);
    const old = await page.evaluate(() => document.querySelector('#summary .big.dist')?.textContent ?? null);
    await esc(page);
    // every number the sheet shows from here, with the points it stood beside
    await page.evaluate(() => { window.__dist = []; const look = () => { const d = document.querySelector('#summary .big.dist')?.textContent ?? null;
      const k = JSON.stringify(window.__state.points); const l = window.__dist.at(-1); if (!l || l.d !== d || l.k !== k) window.__dist.push({ d, k }); };
      window.__distObs = new MutationObserver(look); window.__distObs.observe(document.getElementById('summary'), { childList: true, subtree: true, characterData: true });
      window.__distTimer = setInterval(look, 20); });
    const oldPts = await page.evaluate(() => JSON.stringify(window.__state.points));
    await take(page, 3);
    await settled(page);
    const seen = await page.evaluate(() => { clearInterval(window.__distTimer); window.__distObs.disconnect(); return window.__dist; });
    const stale = seen.filter((x) => x.k !== oldPts && x.d === old);
    check(!!old && stale.length === 0 && seen.at(-1)?.d && seen.at(-1).d !== old,
      `another card over the loop: never the old route's numbers beside the new points (old ${old}, seen ${JSON.stringify(seen.map((x) => x.d))})`);
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- the question comes after all (the plan is no longer the untouched suggestion) → Abbrechen keeps the cards and the wish ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]');
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await take(page, 0);
    await settled(page); // the route and its snap are in: the points compared below are the plan's own (CI 2026-12-13: 1.5 s was not enough)
    await esc(page);
    // set-up: the plan under the cards no longer the one taken, the cards still up – its T level changed behind them (no
    // user path shows the cards over a changed plan; the question's Abbrechen must keep them all the same)
    const mine = await page.evaluate(() => { window.__state.sac = window.__state.sac === 3 ? 2 : 3; return JSON.stringify(window.__state.points); });
    await page.click('#suggestStrip .sgcard:nth-child(2)');
    await page.click('#suggestStrip .sgcard:nth-child(2) .sgtake');
    const asks = await page.waitForSelector('dialog.replaceask[open]', { timeout: 30_000 }).then(() => true, () => false);
    check(asks, 'the plan not the untouched suggestion: a card asks „Plan speichern?“');
    if (asks) await page.click('dialog.replaceask #raCancel');
    await page.waitForTimeout(500);
    const s = await look(page);
    check(s.cards === 5 && s.chosen === 1 && await page.evaluate(() => JSON.stringify(window.__state.points)) === mine,
      `Abbrechen: the cards stay, the chosen one too, the plan is untouched (${s.cards} cards, chosen ${s.chosen})`);
    const take2 = await page.evaluate(() => { const b = document.querySelector('#suggestStrip .sgcard:nth-child(2) .sgtake'); return b ? { disabled: b.disabled, busy: b.classList.contains('busy') } : null; });
    check(!!take2 && !take2.disabled && !take2.busy, `… its button can be pressed again (${JSON.stringify(take2)})`);
    await esc(page);
    check((await look(page)).wish, '… and Esc on them opens the wish (it stayed too)');
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- the cards over the taken plan: the big profile steps aside; the row scrolls with the mouse (Chriss 2026-12-13) ----
  {
    const { ctx, page, errors } = await open();
    await wish(page);
    await page.click('#sgTime .sgpm[data-d="1"]');
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    await take(page, 1);
    await page.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 60_000 });
    const shown = () => page.evaluate(() => { const b = document.getElementById('bigProfile'); return !!b && !b.hidden && b.getClientRects().length > 0; });
    // wide screens: the big profile lies along the map's bottom edge for good once the route is in (main.ts pinProfile)
    const profileBefore = await waitTrue(page, () => { const b = document.getElementById('bigProfile'); return !!b && !b.hidden && b.getClientRects().length > 0; }, null, 30_000, 100).then(() => true, () => false);
    await esc(page);
    await page.waitForSelector('#suggestStrip .sgcard');
    const over = await page.evaluate(() => {
      const b = document.getElementById('bigProfile'), s = document.getElementById('suggestStrip').getBoundingClientRect();
      if (!b || b.hidden || !b.getClientRects().length) return false;
      const r = b.getBoundingClientRect(); return r.bottom > s.top && r.top < s.bottom && r.right > s.left && r.left < s.right;
    });
    check(profileBefore && !(await shown()) && !over, `the cards over the plan: the big profile steps aside (it stood before: ${profileBefore}, now: ${await shown()})`);
    if (process.argv[3]) await page.screenshot({ path: path.join(process.argv[3], 'strip-1280-de.png') });
    // the mouse wheel over the row: it goes sideways
    const row = () => page.evaluate(() => { const r = document.querySelector('#suggestStrip .sgcards'); return { x: Math.round(r.scrollLeft), max: r.scrollWidth - r.clientWidth }; });
    const box = await page.locator('#suggestStrip .sgcards').boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.wheel(0, 300);
    // the smooth scroll and the snap to a card at rest away from the start – waited for, not a fixed moment (a loaded
    // runner had not even begun it after 1.2 s: x 0)
    const atRest = () => waitTrue(page, async () => { const r = document.querySelector('#suggestStrip .sgcards'), x = r.scrollLeft;
      if (x <= 0) return false; await new Promise((f) => setTimeout(f, 400)); return r.scrollLeft === x; }, null, 10_000, 100).then(() => true, () => false);
    const wheeled = await atRest();
    check(wheeled, `the mouse wheel scrolls the cards sideways (${JSON.stringify(await row())})`);
    // a scrollbar under the cards to drag with the mouse (Chriss 2026-12-13 21:53)
    // the row back at its start and at rest before the drag: the wheel's smooth scroll may still run on a slow runner and
    // carry the row on after a plain scrollLeft = 0 (train run 49493921919: the drag then hit the track beside the thumb)
    await page.evaluate(() => document.querySelector('#suggestStrip .sgcards').scrollTo({ left: 0, behavior: 'instant' }));
    await waitTrue(page, async () => { const r = document.querySelector('#suggestStrip .sgcards'); if (r.scrollLeft !== 0) { r.scrollTo({ left: 0, behavior: 'instant' }); return false; }
      await new Promise((f) => setTimeout(f, 400)); return r.scrollLeft === 0; }, null, 10_000, 100).catch(() => {}); // expected: checked by the drag below
    const bar = await page.evaluate(() => { const r = document.querySelector('#suggestStrip .sgcards'); return r.offsetHeight - r.clientHeight; });
    const rb = await page.locator('#suggestStrip .sgcards').boundingBox();
    // the thumb grabbed in its middle, each step drawn before the next: a loaded runner took the press and the moves in
    // one go, before the page had seen the pointer on the bar (train run 49493921919, red here too under load: x 0)
    const frame = () => page.evaluate(() => new Promise((f) => requestAnimationFrame(() => requestAnimationFrame(f))));
    const thumb = await page.evaluate(() => { const r = document.querySelector('#suggestStrip .sgcards'); return r.clientWidth * r.clientWidth / r.scrollWidth; });
    const y = rb.y + rb.height - bar / 2, x0 = rb.x + thumb / 2;
    await page.mouse.move(x0, y);
    await frame();
    await page.mouse.down();
    await frame();
    for (let i = 1; i <= 8; i++) { await page.mouse.move(x0 + (i * rb.width) / 24, y); await frame(); }
    await page.mouse.up();
    await atRest(); // the drag's scroll at rest away from the start (checked below)
    const dragged = await row();
    check(bar >= 6 && dragged.x > 0, `a scrollbar under the cards (${bar} px), dragged with the mouse (${JSON.stringify(dragged)})`);
    // the round ‹ › at the row's ends, only where more cards lie that way
    await page.evaluate(() => document.querySelector('#suggestStrip .sgcards').scrollTo({ left: 0, behavior: 'instant' }));
    await waitTrue(page, async () => { const r = document.querySelector('#suggestStrip .sgcards'); if (r.scrollLeft !== 0) { r.scrollTo({ left: 0, behavior: 'instant' }); return false; }
      await new Promise((f) => setTimeout(f, 400)); return r.scrollLeft === 0; }, null, 10_000, 100).catch(() => {}); // expected: the ‹ › check below says it
    const nav = () => page.evaluate(() => [...document.querySelectorAll('#suggestStrip .sgnav')].map((b) => ({ d: b.dataset.d, on: b.getClientRects().length > 0 && getComputedStyle(b).visibility !== 'hidden' && !b.hidden })));
    const n0 = await nav();
    check(JSON.stringify(n0) === JSON.stringify([{ d: '-1', on: false }, { d: '1', on: true }]), `at the start: › only (${JSON.stringify(n0)})`);
    for (let i = 0; i < 6 && (await row()).x < (await row()).max - 2; i++) { await page.click('#suggestStrip .sgnav[data-d="1"]', { timeout: 3_000 }).catch(() => {}); await page.waitForTimeout(500); } // expected: no › on the old code
    const r1 = await row(), n1 = await nav();
    check(r1.x >= r1.max - 2 && JSON.stringify(n1) === JSON.stringify([{ d: '-1', on: true }, { d: '1', on: false }]), `› to the end: ‹ only (${JSON.stringify(r1)} ${JSON.stringify(n1)})`);
    await page.click('#sgClose');
    await page.waitForTimeout(400);
    check(await shown(), 'the cards closed: the big profile is back');
    check(errors.length === 0, `no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
  // ---- a phone: no ‹ › (the row is swiped, its dots say where) ----
  {
    const ctx = await browser.newContext({ viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true });
    const page = await ctx.newPage();
    await page.goto(`${url}index.html?lang=de`);
    await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
    await page.evaluate(([la, lo]) => window.__map.jumpTo({ center: [lo, la], zoom: 14 }), HILDEN);
    await page.evaluate((cards) => { window.__engine.suggest = async () => JSON.stringify({ cards, notes: [] }); }, CARDS);
    await page.waitForTimeout(500);
    const p = await page.evaluate(([la, lo]) => { const q = window.__map.project([lo, la]), r = window.__map.getCanvas().getBoundingClientRect(); return [q.x + r.x, q.y + r.y]; }, HILDEN);
    await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {});
    // a tap on the map; once more when the first came before the map took taps (slow mode)
    const row = page.locator('.pointmenu button', { hasText: word('suggest_ui_from_here') }).first();
    for (let i = 0; i < 4 && !(await row.isVisible()); i++) {
      await page.mouse.click(p[0], p[1]);
      await row.waitFor({ timeout: 15_000 }).catch(() => {}); // expected: tried again, the click below says it
    }
    await row.click();
    await page.waitForSelector('#suggestPanel #sgOk');
    await page.click('#sgTime .sgpm[data-d="1"]');
    await page.click('#sgOk');
    await page.waitForSelector('#suggestStrip .sgcard', { timeout: 60_000 });
    const navs = await page.evaluate(() => [...document.querySelectorAll('#suggestStrip .sgnav')].filter((b) => b.getClientRects().length > 0 && getComputedStyle(b).visibility !== 'hidden').length);
    check(navs === 0, `phone: no ‹ › on the cards (${navs})`);
    const pbar = await page.evaluate(() => { const r = document.querySelector('#suggestStrip .sgcards'); return r.offsetHeight - r.clientHeight; });
    check(pbar === 0, `phone: no scrollbar, it is swiped (${pbar} px)`);
    await ctx.close();
  }
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`\n${fails.length} failed`); process.exit(1); }
console.log('\nall ok');
