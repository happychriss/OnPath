// One active planner tab per browser (onetab.ts, Chriss 2026-12-09 „wie WhatsApp, nur ein aktiver Tab“). Two pages in the
// same browser context (= two tabs): (1) a plan changed in the first tab, a second tab opened without an address – it takes
// over and shows exactly that plan (unsaved change included); the first tab is dimmed with „The planner is open in another
// tab.“ and writes nothing any more. (2) „Continue here“ in the first tab brings the plan back there, the second tab shows
// the line. (3) A tab opened with a plan link takes over: the link's plan is shown, the other tab's unsaved plan goes under
// Zuletzt (never lost). A reload of the only tab stays active. No routing data needed: the plans' points are read from the sheet.
// Usage: node test/tabs-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { replacing, gotoLink } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

const A = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Meran → Vellau („Waalweg“)
const C = 'AQACAujkuQSU6YcBi2X0MAMCBwBBbGd1bmQCBQFMYW5h'; // Algund → Lana
const B = 'AQUCAvCBugSuzocBqhD8AgMCHQBWZWxsYXUgS29yYmxpZnQgKFRhbHN0YXRpb24pAgoBTGVpdGVyYWxt'; // Vellau Korblift → Leiteralm
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = segmentsDir(process.argv[2]);
const segments = fs.existsSync(segArg) ? segArg : here;
const { server, url, browser, check, fails } = await start({ segments });
const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: process.env.TABS_LANG === 'de' ? 'de-DE' : 'en-US' });
await ctx.route(/^https?:\/\/(?!127\.0\.0\.1|localhost)/, (r) => r.abort());
const shots = process.env.TABS_SHOTS; // a folder: pictures of both tabs (for Chriss before the merge)

const started = async (p) => {
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForSelector('#syncBadge[data-ready]', { state: 'attached', timeout: 60_000 });
};
// the plan's points by name (a leg's distance comes only once the route is there – not part of the plan)
const names = (p) => p.evaluate(() => [...document.querySelectorAll('#points li .txt > span:first-child')].map((n) => n.textContent.trim()).join(' | '));
const covered = (p) => p.evaluate(() => document.body.dataset.tab === 'inactive' && !!document.getElementById('tabCover')
  && /another tab|anderen Tab/.test(document.getElementById('tabCover').textContent));
const settle = (p, ms = 1500) => p.waitForTimeout(ms);

try {
  // (1) the first tab: plan A, then another plan (C) by its link – unsaved; the second tab opens without an address
  const one = await ctx.newPage();
  await gotoLink(one, url + 'index.html#p=' + A);
  await started(one);
  await one.waitForFunction(() => document.querySelectorAll('#points li').length >= 2, null, { timeout: 60_000 });
  await replacing(one, () => one.evaluate((c) => { location.hash = 'p=' + c; }, C));
  await one.waitForFunction(() => /Algund/.test(document.getElementById('points')?.textContent ?? ''), null, { timeout: 60_000 });
  await settle(one);
  const inOne = await names(one);
  // a reload of the only tab is never „open in another tab“ (its own lock goes with the old page)
  await one.reload();
  await started(one);
  await one.waitForFunction(() => /Algund/.test(document.getElementById('points')?.textContent ?? ''), null, { timeout: 60_000 }).catch(() => {});
  await settle(one);
  check(!(await covered(one)) && await names(one) === inOne, `reload of the only tab: active, the same plan (${await names(one)})`);
  const two = await ctx.newPage();
  await two.goto(url + 'index.html');
  await started(two);
  await two.waitForFunction(() => document.querySelectorAll('#points li').length >= 2, null, { timeout: 30_000 }).catch(() => {});
  await settle(two);
  check(await names(two) === inOne, `second tab: exactly the first tab's plan (${await names(two)} = ${inOne})`);
  check(await covered(one), 'first tab: dimmed, „The planner is open in another tab.“');
  check(!(await covered(two)), 'second tab: active, no line');
  // the first tab writes nothing: the draft stays the second tab's after the first one is asked to save
  const draftBefore = await two.evaluate(async () => JSON.stringify(await window.__sync.draft()));
  await one.evaluate(() => { try { document.getElementById('menuSavePlan')?.click(); } catch { /* expected: covered */ } });
  await settle(one, 800);
  check(await one.evaluate(() => !document.querySelector('dialog[open]')), 'first tab: Save opens nothing');
  check(await two.evaluate(async () => JSON.stringify(await window.__sync.draft())) === draftBefore, 'first tab: the kept plan is not overwritten');
  if (shots) {
    fs.mkdirSync(shots, { recursive: true });
    await one.screenshot({ path: path.join(shots, 'tab-1-inaktiv.png') });
    await two.screenshot({ path: path.join(shots, 'tab-2-aktiv.png') });
  }

  // (2) „Continue here“ in the first tab: it takes the plan back, the second tab shows the line
  if (!(await one.$('#tabContinue'))) throw new Error('no „Continue here“ in the first tab – the rest cannot run');
  await Promise.all([one.waitForEvent('load'), one.click('#tabContinue')]);
  await started(one);
  await one.waitForFunction(() => document.querySelectorAll('#points li').length >= 2, null, { timeout: 30_000 }).catch(() => {});
  await settle(one);
  check(await names(one) === inOne, `„Continue here“: the first tab shows the plan again (${await names(one)})`);
  check(await covered(two) && !(await covered(one)), '„Continue here“: the second tab is dimmed now, the first is active');

  // (3) a tab opened with a plan link takes over: the link's plan; the other tab's unsaved plan goes under Zuletzt
  const three = await ctx.newPage();
  await gotoLink(three, url + 'index.html#p=' + B);
  await started(three);
  await three.waitForFunction(() => /Leiteralm/.test(document.getElementById('points')?.textContent ?? ''), null, { timeout: 60_000 }).catch(() => {});
  await settle(three, 2500);
  check(/Leiteralm/.test(await names(three)), `link tab: the link's plan (${await names(three)})`);
  check(await covered(one), 'link tab: the tab before is dimmed');
  const recent = await three.evaluate(() => localStorage.getItem('onpath.recent') ?? '');
  check(recent.includes(C), 'link tab: the other tab\'s unsaved plan is kept under Zuletzt');

  // (4) a link opened while the page brings back the plan from before: the link's plan is shown, nothing asks, the plan
  // from before is under Zuletzt (it was laid over the link's plan, or asked „Save plan?“ – 2026-12-26). The moment is the
  // engine's reading of the kept plan, not a delay
  const own = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  await own.route(/^https?:\/\/(?!127\.0\.0\.1|localhost)/, (r) => r.abort());
  const before = await own.newPage();
  await before.goto(url + 'index.html#p=' + C);
  await started(before);
  // asked from here: waitForFunction takes an async function's promise for a yes
  let keptBefore = false;
  for (const end = Date.now() + 60_000; !keptBefore && Date.now() < end; await settle(before, 100)) keptBefore = await before.evaluate(async () => !!(await window.__sync.draft())?.code);
  check(keptBefore, 'link during the start: the plan from before is kept in the draft');
  await before.close();
  const four = await own.newPage();
  await four.addInitScript((to) => {
    let kept;
    Object.defineProperty(window, '__engine', { configurable: true, get: () => kept, set: (v) => {
      kept = v;
      const real = v.parse.bind(v);
      v.parse = (...args) => {
        const out = real(...args);
        if (!window.__came && !String(args[0]).startsWith('http')) { window.__came = true; location.hash = 'p=' + to; }
        return out;
      };
    } });
  }, B);
  await four.goto(url + 'index.html');
  await started(four);
  await four.waitForFunction(() => window.__came && document.body.dataset.draft === 'done' && document.querySelectorAll('#points li').length >= 2, null, { timeout: 60_000 }).catch(() => {});
  await settle(four);
  check(await four.evaluate(() => window.__came === true), 'link during the start: it came while the plan from before was read');
  check(await four.locator('dialog.replaceask').count() === 0, 'link during the start: nothing asks');
  check(/Leiteralm/.test(await names(four)), `link during the start: the link's plan is shown (${await names(four)})`);
  check((await four.evaluate(() => localStorage.getItem('onpath.recent') ?? '')).includes(C), 'link during the start: the plan from before is kept under Zuletzt');
  await own.close();
} catch (e) {
  check(false, String(e).split('\n')[0]);
} finally {
  await browser.close(); server.close();
}
if (fails.length) { console.log(`\n${fails.length} failed`); process.exit(1); }
console.log('\nall ok');
