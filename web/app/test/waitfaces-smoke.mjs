// The three faces of waiting (Chriss 2026-11-29, F-PLAN-32 – the app's WaitForm through the engine, waitfaces.ts): a wait
// under 0.4 s shows nothing, one between 0.4 and 5 s only the white pill (in the words of the box that would follow), a
// longer one only the box – never two signs at once; the run bar, the ring at a held spot and the sign beside the map are
// gone. The page runs without ?waitMs (the faces decide); a map wait is started by hand (the overlay's job, as areas-smoke).
// Usage: node test/waitfaces-smoke.mjs [segmentsDir] [shotsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const shots = process.argv[3] ? path.resolve(process.argv[3]) : null;
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log('skip: needs E10_N45.rd5 in ' + segments); process.exit(0); }
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

/** Samples the signs every 50 ms: ms since the wait began, the pill's words, the box (#waitwin) shown, the old signs. */
const sampler = () => {
  window.__faces = [];
  const t0 = performance.now();
  window.__facesTimer = setInterval(() => {
    const w = document.getElementById('waitwin');
    const box = !!w && w.getClientRects().length > 0 && getComputedStyle(w).display !== 'none';
    const old = ['#runbar', '.measurering', '#besidesign', '#summary .subline.waitline', '#infoline .spin', '#mapnotes .spinner', '#suggestPanel .sgwait']
      .filter((s) => { const e = document.querySelector(s); return e && e.getClientRects().length > 0 && !e.hidden; });
    window.__faces.push({ ms: Math.round(performance.now() - t0), pill: (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })(), box, title: w?.querySelector('.wwtitle')?.textContent ?? '', old });
  }, 50);
};

async function page(lang, vp) {
  const ctx = await browser.newContext({ viewport: vp, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-US' });
  const p = await ctx.newPage();
  await p.goto(url + `index.html?lang=${lang}&at=11.16,46.67,13`);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__wait?.ready(), null, { timeout: 90_000 });
  // the page's own first waits (its first map) are over: nothing shows
  await p.waitForFunction(() => !document.getElementById('waitwin') && (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() === '' && !window.__wait.overlay().active, null, { timeout: 60_000 }).catch(() => {});
  await p.waitForTimeout(500);
  return { ctx, p };
}

try {
  for (const [lang, vp] of [['en', { width: 1280, height: 800 }], ['de', { width: 412, height: 860 }]]) {
    const { ctx, p } = await page(lang, vp);
    const mapWords = lang === 'de' ? 'Karte für deine Gegend' : 'Map for your area';

    // 1. under 0.4 s: nothing
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().job('quick', 30, 100, 'map', true));
    await p.waitForTimeout(250);
    await p.evaluate(() => window.__wait.overlay().finish('quick'));
    await p.waitForTimeout(800);
    let s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    check(s.every((x) => !x.pill && !x.box), `${lang}: a wait of 0.25 s shows nothing (${s.length} looks: ${[...new Set(s.map((x) => `${x.pill}|${x.box}`))].join(', ')})`);

    // 2. + 3. a long wait: the pill from 0.4 s, the box from 5 s, never both
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().job('held', 30, 100, 'map', true));
    await p.waitForFunction(() => (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() !== '', null, { timeout: 3_000 }).catch(() => {});
    const placed = await p.evaluate(() => { const e = document.getElementById('waitpill'); if (!e) return null; const r = e.getBoundingClientRect(), m = document.getElementById('map').getBoundingClientRect();
      return { inMap: r.left >= m.left - 1 && r.right <= m.right + 1 && r.top >= m.top && r.bottom <= m.bottom, noPress: getComputedStyle(e).pointerEvents === 'none' }; });
    check(!!placed && placed.inMap && placed.noPress, `${lang}: the pill stands on the visible map and takes no press (${JSON.stringify(placed)})`);
    if (shots) {
      fs.mkdirSync(shots, { recursive: true });
      await p.waitForTimeout(600); // a moment of the spinner
      await p.screenshot({ path: path.join(shots, `pill-${lang}.png`) });
    }
    await p.waitForFunction(() => !!document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
    await p.waitForTimeout(800);
    if (shots) await p.screenshot({ path: path.join(shots, `box-${lang}.png`) });
    s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    await p.evaluate(() => window.__wait.overlay().finish('held'));
    const early = s.filter((x) => x.ms < 350), mid = s.filter((x) => x.ms > 500 && x.ms < 4_900), late = s.filter((x) => x.ms > 5_300);
    check(early.length > 0 && early.every((x) => !x.pill && !x.box), `${lang}: under 0.4 s nothing (${early.length} looks)`);
    check(mid.length > 50 && mid.every((x) => x.pill === mapWords && !x.box), `${lang}: 0.4–5 s only the pill „${mapWords}“ (${[...new Set(mid.map((x) => `${x.pill}|${x.box}`))].join(', ')})`);
    check(late.length > 5 && late.every((x) => x.box && !x.pill), `${lang}: from 5 s only the box (${[...new Set(late.map((x) => `${x.pill}|${x.box}`))].join(', ')})`);
    check(s.every((x) => !(x.box && x.pill)), `${lang}: never the pill and the box at once`);
    check(late.every((x) => x.title === mapWords), `${lang}: the pill said the box's words („${late[0]?.title}“)`);
    const firstPill = s.find((x) => x.pill)?.ms ?? -1, firstBox = s.find((x) => x.box)?.ms ?? -1;
    check(firstPill >= 350 && firstPill <= 650 && firstBox >= 4_950 && firstBox <= 5_500, `${lang}: the limits are the app's (pill at ${firstPill} ms, box at ${firstBox} ms)`);
    check(s.every((x) => x.old.length === 0), `${lang}: none of the old signs (run bar, ring, sign beside, wait line, spinners) – ${[...new Set(s.flatMap((x) => x.old))].join(', ') || 'none'}`);
    await p.waitForFunction(() => !document.getElementById('waitwin') && (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() === '', null, { timeout: 10_000 }).catch(() => {});
    check(await p.evaluate(() => !document.getElementById('waitwin') && (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() === ''), `${lang}: the wait over – no sign left`);

    // 4. a paused wait (a map area the server cannot be reached for – offline): the box after WaitForm.PAUSE_MS (1 s), the
    // pill before it (WaitForm.of(…, paused = true) through the engine, captain 2026-11-30)
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().areas([{ id: 'paused-area', state: 'offline', progress: 0, message: 'offline' }]));
    await p.waitForFunction(() => !!document.getElementById('waitwin'), null, { timeout: 8_000 }).catch(() => {});
    await p.waitForTimeout(500);
    s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    await p.evaluate(() => window.__wait.overlay().areas([]));
    const pBox = s.find((x) => x.box)?.ms ?? -1, pPill = s.find((x) => x.pill)?.ms ?? -1;
    check(s.filter((x) => x.ms < 350).every((x) => !x.pill && !x.box), `${lang}: paused – under 0.4 s nothing`);
    check(pPill >= 350 && pPill < 1_000, `${lang}: paused – the pill first (at ${pPill} ms)`);
    check(pBox >= 950 && pBox <= 1_500, `${lang}: paused – the box after WaitForm.PAUSE_MS (at ${pBox} ms)`);
    check(s.every((x) => !(x.box && x.pill)), `${lang}: paused – never the pill and the box at once`);
    await p.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
    await ctx.close();
  }
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\nwaitfaces-smoke: all ok');
