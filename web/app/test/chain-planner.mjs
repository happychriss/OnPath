// „Die Kette“ (tools/ci/chain.sh, Chriss 2026-12-05 18:03): the planner's part in a headless Chromium against the real planner
// (CHAIN_TARGET test: plan.onpath.earth). One browser profile per chain run (--profile), so the pairing made in `link` is the
// browser's own in `edit`. Only what a user does on the page: the phone window → „Mit Handy verbinden“; „Meine Touren“ → the
// phone's trip opened; a click on its route → „Als Übernachtung“; Save.
//   node test/chain-planner.mjs link --url URL --profile DIR              prints pair-link=<the /p/#pair=… link>
//   node test/chain-planner.mjs edit --url URL --profile DIR --title T [--shots DIR]
//                                                                           prints edited title=<T> days=<n> km=<km>, or fail …
// Exit 1 on a failure (the line says which step); the chain stops there. A wait that times out leaves a picture and a text
// file (planner-timeout-<wait>.png/.txt in --shots, else in --profile): __state.planning, a wait window/box shown, the days
// and how many have numbers, __days.lastView, the console errors + warnings since the page opened (captain 2026-12-06).
import fs from 'node:fs';
import path from 'node:path';
import { chromium } from '@playwright/test';

const [mode, ...rest] = process.argv.slice(2);
const arg = (k, d) => { const i = rest.indexOf('--' + k); return i >= 0 ? rest[i + 1] : d; };
const url = arg('url', 'https://plan.onpath.earth/');
const profile = arg('profile');
const title = arg('title');
const shots = arg('shots');
if (!['link', 'edit'].includes(mode) || !profile || (mode === 'edit' && !title)) {
  console.error('usage: chain-planner.mjs link|edit --url URL --profile DIR [--title T] [--shots DIR]'); process.exit(2);
}
const fail = (why) => { console.log(`fail step=planner-${mode} why=${why}`); process.exitCode = 1; };

const ctx = await chromium.launchPersistentContext(profile, {
  viewport: { width: 1440, height: 900 }, locale: 'de-DE', args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'],
});
const page = ctx.pages()[0] ?? await ctx.newPage();
const consoleLines = [];
page.on('console', (m) => { if (m.type() === 'error' || m.type() === 'warning') consoleLines.push(`${new Date().toISOString()} ${m.type()}: ${m.text()}`); });
// every answer ≥ 400 (URL, status, method) into planner-net-<step>.txt beside the other files (captain 2026-12-06: 14× 404 in run 2)
const netFile = path.join(shots ?? profile, `planner-net-${mode}.txt`);
fs.writeFileSync(netFile, '');
page.on('response', (r) => { if (r.status() >= 400) fs.appendFileSync(netFile, `${new Date().toISOString()} ${r.status()} ${r.request().method()} ${r.url()}\n`); });
page.on('pageerror', (e) => consoleLines.push(`${new Date().toISOString()} pageerror: ${String(e).split('\n')[0]}`));
/** What the page shows when a wait ran out: a picture + a text file; returns both names for the fail line. */
const timedOut = async (wait) => {
  const dir = shots ?? profile;
  const png = path.join(dir, `planner-timeout-${wait}.png`);
  const txt = path.join(dir, `planner-timeout-${wait}.txt`);
  await page.screenshot({ path: png }).catch((e) => consoleLines.push(`(screenshot failed: ${e})`));
  const st = await page.evaluate(() => {
    const shown = (e) => !!e && e.getClientRects().length > 0 && getComputedStyle(e).visibility !== 'hidden';
    const boxes = [...document.querySelectorAll('.waitveil, [class*="wait"], dialog[open], .holdpopup')].filter(shown)
      .map((e) => `${e.tagName.toLowerCase()}.${e.className}: ${(e.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 300)}`);
    const v = window.__days?.lastView ?? null;
    return {
      planning: window.__state?.planning, hasPlan: !!window.__state?.plan, waitShown: boxes.length > 0, boxes,
      days: v?.days ?? null, daysWithNumbers: v ? v.rows.filter((r) => /\d/.test(r.km ?? '')).length : null,
      lastView: v,
    };
  }).catch((e) => ({ error: String(e) }));
  const out = [`wait: ${wait} · ${new Date().toISOString()} · url ${page.url()}`,
    `__state.planning: ${st.planning} (a plan: ${st.hasPlan})`,
    `wait window / box shown: ${st.waitShown ? 'yes' : 'no'}`, ...(st.boxes ?? []).map((b) => `  ${b}`),
    `days: ${st.days} · with numbers: ${st.daysWithNumbers}`,
    `__days.lastView: ${JSON.stringify(st.lastView ?? st.error ?? null, null, 1)}`,
    `console errors + warnings since the page opened (${consoleLines.length}):`, ...consoleLines].join('\n');
  fs.writeFileSync(txt, out + '\n');
  return `picture ${png} · state ${txt}`;
};
/** A wait; when it runs out: picture + state; [soft] goes on (as before), else the step fails naming both files. */
const wait = async (name, run, soft = false) => {
  try { return await run(); } catch (e) {
    const files = await timedOut(name);
    if (soft) { console.log(`note wait ${name} ran out (going on) – ${files}`); return null; }
    throw new Error(`${name}: ${String(e).split('\n')[0]} – ${files}`);
  }
};
try {
  await page.goto(url + '?lang=de');
  await wait('engine', () => page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 180_000 }));
  if (mode === 'link') {
    // the phone window: „Aufs Handy ▾“ (not paired yet), then „Mit Handy verbinden“ – the page shows the link the phone opens
    await page.click(await page.isVisible('#phoneMore') ? '#phoneMore' : '#syncBadge');
    await page.click('dialog.phone #pairPhone');
    await wait('pair-link', () => page.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 }));
    const link = await page.$eval('#pairLink', (e) => e.value);
    if (!/#pair=[A-Za-z0-9_-]{44}$/.test(link)) fail(`no pairing link (${link})`);
    else console.log('pair-link=' + link);
  } else {
    // the phone joined with the link and sends its trip: paired, the trip in the list (a sync round every few seconds)
    const until = Date.now() + 180_000;
    let found = false;
    while (Date.now() < until && !found) {
      await page.evaluate(() => window.__sync.syncNow()).catch(() => {});
      found = await page.evaluate(async (t) => window.__sync.status.paired && (await window.__sync.list()).some((p) => p.title === t), title);
      if (!found) await page.waitForTimeout(3000);
    }
    if (!found) { fail(`the phone's trip „${title}“ did not arrive (paired: ${await page.evaluate(() => window.__sync.status.paired)}) – ${await timedOut('trip-arrives')}`); }
    else {
      // „Meine Touren“ → the trip's row → open
      await page.click('#menuPlans');
      await wait('plan-list', () => page.waitForSelector('dialog.plans[open] #planList li[data-id]', { timeout: 30_000 }));
      await page.locator('#planList li[data-id]', { hasText: title }).first().locator('.open').click();
      // opened = routed (`__days.lastView` stays null for a plan that is no multi-day trip yet – the phone's one-day plan:
      // run 2026-12-06 01:55, the route was there after 10 s and the wait ran 300 s for the days); a plain plan counts 1 day
      await wait('trip-opened', () => page.waitForFunction(() => window.__state?.plan && !window.__state.planning, null, { timeout: 300_000 }));
      const before = await page.evaluate(() => ({ days: window.__days?.lastView?.days ?? 1, km: Math.round(window.__state.plan.distanceM / 100) / 10 }));
      if (shots) await page.screenshot({ path: path.join(shots, 'planner-1-opened.png') });
      // a click on the route at a third of its length → „Als Übernachtung“ (a night on the route: nothing routed, a day more)
      await page.click('#fitRoute').catch(() => {});
      await wait('route-fitted', () => page.waitForFunction(() => !document.querySelector('.waitveil') && !window.__map.isMoving(), null, { timeout: 60_000 }), true);
      await page.waitForTimeout(1500);
      const spot = await page.evaluate(() => { const pts = window.__days.h.routedPlan().legs.flatMap((l) => l.points); return pts[Math.floor(pts.length / 3)]; });
      const xy = await page.evaluate(([la, lo]) => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([lo, la]); return [q.x + r.left, q.y + r.top]; }, spot);
      await page.mouse.click(xy[0], xy[1]);
      await wait('point-menu', () => page.waitForSelector('.holdpopup .pointmenu', { timeout: 15_000 }));
      await page.locator('.holdpopup .pointmenu button', { hasText: 'Als Übernachtung' }).first().click();
      await wait('day-added', () => page.waitForFunction((n) => (window.__days?.lastView?.days ?? 1) > n, before.days, { timeout: 60_000 }), true);
      const after = await page.evaluate(() => ({ days: window.__days?.lastView?.days ?? 1, km: Math.round(window.__state.plan.distanceM / 100) / 10 }));
      if (after.days <= before.days) fail(`„Als Übernachtung“ added no day (${before.days} → ${after.days})`);
      else {
        // Save: the page sends it to the phone (the header's Save, paired = saved and sent)
        const mark = await page.evaluate(() => window.__sync.status.lastSync ?? 0);
        await page.click('#menuSavePlan');
        await wait('change-sent', () => page.waitForFunction((m) => (window.__sync.status.lastSync ?? 0) > m && window.__sync.status.pending === 0, mark, { timeout: 60_000 }), true);
        const st = await page.evaluate(() => ({ pending: window.__sync.status.pending, paired: window.__sync.status.paired }));
        if (shots) await page.screenshot({ path: path.join(shots, 'planner-2-saved.png') });
        if (st.pending !== 0) fail(`the change was not sent (${JSON.stringify(st)})`);
        else console.log(`edited title=${title} days=${after.days} km=${after.km}`);
      }
    }
  }
} catch (e) {
  fail(String(e).split('\n')[0]);
} finally {
  await ctx.close();
}
