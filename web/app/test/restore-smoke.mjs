// A plan replaced on the page asks nothing (owner 2026-11-29: „Ja, die Meldung kann weg.“ – the question „Deinen alten
// Plan wiederherstellen?“ is gone, in the app and here). What stays is the keeping (recent.ts binPlan / main.ts
// keepAsRecent): (1) a saved route as it is, replaced by another plan, stays as it is in My routes – no draft of it, not
// in the bin either; (2) a changed saved route, replaced, the saved route unchanged, and (3) a new plan never saved,
// replaced: „Plan speichern?“ is answered with Verwerfen (Chriss 2026-12-10, replaceask.mjs), so the plan lands in the
// recycle bin, Zuletzt stays as it was. In none of them the old question shows.
// Usage: node test/restore-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitTrue } from './waittrue.mjs';
import { replacing } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const A = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Meran → Vellau
const B = 'AQUCAvCBugSuzocBqhD8AgMCHQBWZWxsYXUgS29yYmxpZnQgKFRhbHN0YXRpb24pAgoBTGVpdGVyYWxt'; // Vellau Korblift → Leiteralm
const C = 'AQACAujkuQSU6YcBi2X0MAMCBwBBbGd1bmQCBQFMYW5h'; // Algund → Lana
const C_PTS = 'AujkuQSU6YcB', B_PTS = 'AvCBugSuzocB'; // where the plans' points sit in the page's address
const here = path.dirname(fileURLToPath(import.meta.url));
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

const segArg = path.resolve(process.argv[2] ?? SEGMENTS);
const segments = fs.existsSync(segArg) ? segArg : here;
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const errors = [];
const ctx = await browser.newContext({ viewport: { width: 1280, height: 860 }, locale: 'en-GB' });
const page = await ctx.newPage();
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
const ready = () => page.waitForFunction(() => document.body.dataset.engine === 'ready' && document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 120_000 });
const planned = () => page.waitForFunction(() => !!document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
const openLink = async (code, pts) => {
  await replacing(page, () => page.evaluate((c) => { location.hash = 'p=' + c; }, code));
  if (pts) await page.waitForFunction((p) => location.hash.includes(p), pts, { timeout: 60_000 });
  await planned();
};

// every message the page shows while the replacement settles – the old question was posted a moment after the keep
let asked = [];
await page.exposeFunction('__sawCard', (t) => { asked.push(t); });
await page.addInitScript(() => {
  new MutationObserver(() => {
    for (const c of document.querySelectorAll('.msgcard')) {
      const t = c.querySelector('.msgtitle')?.textContent ?? '';
      if (c.dataset.id === 'restore' || /Restore your old plan|alten Plan wiederherstellen/.test(t)) window.__sawCard(`${c.dataset.id}: ${t}`);
    }
  }).observe(document, { childList: true, subtree: true });
});
const noQuestion = async (what) => {
  await page.waitForTimeout(3_500); // longer than the old question's first draw and one of its 2.5 s polls
  const shown = await page.evaluate(() => [...document.querySelectorAll('.msgcard')].map((c) => `${c.dataset.id}: ${c.querySelector('.msgtitle')?.textContent ?? ''}`));
  const hit = [...new Set([...asked, ...shown.filter((s) => /^restore:|Restore your old plan/.test(s))])];
  check(hit.length === 0, `${what}: no question „Restore your old plan?“ (${JSON.stringify(hit)})`);
  asked = [];
};
/** The plans kept without saving: under Zuletzt ([bin] false) or in the recycle bin (true), the newest first. */
const kept = (bin) => page.evaluate(async (b) => {
  const l = JSON.parse(localStorage.getItem('onpath.recent') ?? '[]').filter((r) => (r.deletedAt != null) === b).sort((x, y) => y.at - x.at);
  return Promise.all(l.map(async (r) => ({ title: r.title, points: (await window.__engine.parse('p=' + r.code))?.points.map((p) => p.join(',')).join(';') })));
}, bin);
const drafts = () => kept(false), binned = () => kept(true);
const pointsOf = (code) => page.evaluate(async (c) => (await window.__engine.parse('p=' + c)).points.map((p) => p.join(',')).join(';'), code);
const savedOne = () => page.evaluate(async () => (await window.__sync.list()).filter((p) => p.title === 'Saved One').map((p) => ({ id: p.id, plan: p.plan })));
/** The names of the rows under Zuletzt (between the RECENT head and the next head) – the list opened and closed again. */
const recentNames = async () => {
  await page.click('#menuPlans');
  await page.waitForSelector('dialog.plans[open] #planList');
  await page.waitForTimeout(150);
  const names = await page.evaluate(() => {
    const out = []; let heads = 0, cur = null;
    for (const li of document.querySelectorAll('#planList > li')) {
      if (li.classList.contains('sectionhead')) { heads++; cur = heads === 1 && li.textContent === 'DRAFT' ? 'recent' : 'saved'; continue; }
      if (cur === 'recent' && li.classList.contains('tourrow')) out.push(li.querySelector('.name')?.textContent);
    }
    return out;
  });
  await page.click('#closePlans');
  return names;
};

await page.goto(url + 'index.html?lang=en');
await ready();

// a plan on the empty map, saved as "Saved One"
await openLink(A);
await page.click('#menuSavePlan');
await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
await page.fill('#saveTitle', 'Saved One');
await page.click('#saveOk');
await waitTrue(page, async () => (await window.__sync.list()).some((p) => p.title === 'Saved One'), null, 10_000);
await page.waitForFunction(() => !document.getElementById('savedLine').hidden, null, { timeout: 10_000 });
const saved = await savedOne();
check(saved.length === 1, `"Saved One" is saved (${JSON.stringify(saved)})`);
const aPts = await pointsOf(saved[0].plan), bPts = await pointsOf(B), cPts = await pointsOf(C);

// (1) the saved route as it is, replaced by a plan link: it stays as it is in My routes, no Zuletzt draft of it
await openLink(C, C_PTS);
await noQuestion('(1) a saved route as it is, replaced');
check(JSON.stringify(await savedOne()) === JSON.stringify(saved), '(1) "Saved One" stays as it is in My routes (same id, same plan)');
const d1 = await drafts();
check(d1.length === 0, `(1) no draft of it under Zuletzt (${JSON.stringify(d1)})`);
const b1 = await binned();
check(b1.length === 0, `(1) none in the recycle bin (${JSON.stringify(b1)})`);
const r1 = await recentNames();
check(!r1.includes('Saved One'), `(1) "Saved One" is not under Zuletzt (${JSON.stringify(r1)})`);

// (3) a new plan never saved (the link plan C), replaced by another plan link, Verwerfen: it lands in the recycle bin – under
// ITS name (the one Save proposes for C), never the name of the plan that replaced it (field bug 2026-11-29: C's points
// were kept under B's name – the place name was asked after B was on the map)
await page.click('#menuSavePlan');
await page.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
await page.waitForFunction(() => !/\d/.test(document.getElementById('saveTitle').value), null, { timeout: 10_000 }).catch(() => {}); // expected: the proposal may be the dated name
const cName = await page.inputValue('#saveTitle');
await page.click('#saveCancel');
await openLink(B, B_PTS);
await noQuestion('(3) a new plan, replaced');
// the place name follows the dated name as a rename (at most 5 s)
await page.waitForFunction(() => JSON.parse(localStorage.getItem('onpath.recent') ?? '[]').some((r) => r.deletedAt != null && !/\d/.test(r.title)), null, { timeout: 10_000 }).catch(() => {}); // expected: checked below
const d3 = await binned(), z3 = await drafts();
check(d3.length === 1 && d3[0].points === cPts, `(3) the new plan is the one plan in the recycle bin (${JSON.stringify(d3)})`);
check(z3.length === 0, `(3) Zuletzt stays as it was, empty (${JSON.stringify(z3)})`);
const bName = await page.evaluate(() => window.__state.title || document.querySelector('#summary .title, #planTitle')?.textContent || '');
check(d3[0]?.title === cName, `(3) it keeps its own name "${cName}", not the replacing plan's (${JSON.stringify(d3[0]?.title)}; on the map now: ${JSON.stringify(bName)})`);
check(JSON.stringify(await savedOne()) === JSON.stringify(saved), '(3) "Saved One" unchanged');

// (2) the saved route opened from My routes, changed (reversed), replaced by a plan link, Verwerfen: the changed plan
// lands in the recycle bin, the saved route stays unchanged
await page.click('#menuPlans');
await page.waitForSelector('dialog.plans[open] #planList');
await page.waitForTimeout(150);
await replacing(page, () => page.locator('#planList li.tourrow:has(.name:text-is("Saved One")) .open').last().click());
await page.waitForFunction((id) => window.__state.savedId === id, saved[0].id, { timeout: 60_000 });
await planned();
await noQuestion('(2) a saved route opened over a new plan');
const before = await page.evaluate(() => JSON.stringify(window.__state.points));
// the one engine worker busy (a long route before it): the page's look whether the plan still is the saved one waits 3 s
await page.evaluate(() => { const e = window.__engine, slow = (f) => async (...a) => { await new Promise((r) => setTimeout(r, 3000)); return f(...a); };
  window.__fast = { parse: e.parse, encode: e.encode }; e.parse = slow(e.parse.bind(e)); e.encode = slow(e.encode.bind(e)); });
await page.click('#reverse');
await page.waitForFunction((b) => JSON.stringify(window.__state.points) !== b, before, { timeout: 10_000 }); // the reverse is on the map before the next link
// the link at once, while the reversed route is still worked out (train run 49294251937: on a slow runner the link came
// before the page had marked the reverse as unsaved – the changed plan was taken for the saved route and kept nowhere)
await openLink(C, C_PTS);
await noQuestion('(2) a changed saved route, replaced');
await page.evaluate(() => { Object.assign(window.__engine, window.__fast); });
// the keep of the replaced plan written (main.ts keepAsRecent: body.dataset.keeping '0'): with the worker busy it asks the
// engine whether the plan is still the saved route, which takes a moment
await page.waitForFunction(() => document.body.dataset.keeping === '0', null, { timeout: 30_000 }).catch(() => {}); // expected: checked below
const d2 = await binned(), z2 = await drafts();
const reversed = aPts.split(';').reverse().join(';');
check(d2[0]?.points === reversed && d2[0].points !== aPts, `(2) the changed plan is the newest in the recycle bin (${JSON.stringify(d2)})`);
check(JSON.stringify(await savedOne()) === JSON.stringify(saved), '(2) "Saved One" stays unchanged in My routes (same id, same plan)');
check(z2.length === 0, `(2) Zuletzt stays as it was, empty (${JSON.stringify(z2)})`);
// nothing lost, nothing twice: the three plans discarded on the way, each once
check(d2.length === 3 && [reversed, bPts, cPts].every((p) => d2.filter((d) => d.points === p).length === 1), `(2) the bin holds each of the three discarded plans once (${d2.length})`);

await browser.close(); server.close();
const real = errors.filter((e) => !/status of 404/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
if (real.length) { console.log('errors:', real); fails.push('page errors'); }
console.log(fails.length ? `restore-smoke: ${fails.length} FAILED` : 'restore-smoke: all ok');
process.exit(fails.length ? 1 : 0);
