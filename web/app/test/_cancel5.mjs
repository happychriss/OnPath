// Case 5 of phonelink-smoke alone, fast: a plan link opened wide, the routing data held, Cancel in the window.
// node test/_cancel5.mjs <segments> <runs> <cpuRate> <early 0|1> [distDir]
import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU';
const here = path.dirname(fileURLToPath(import.meta.url));
const [segArg, runsArg, rateArg, earlyArg, distArg] = process.argv.slice(2);
const runs = Number(runsArg ?? 5), rate = Number(rateArg ?? 1), early = earlyArg === '1';
const { server, url } = await serve({ dist: path.resolve(distArg ?? path.resolve(here, '../dist')), segments: path.resolve(segArg) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
let red = 0;
for (let i = 1; i <= runs; i++) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const page = await ctx.newPage();
  if (rate > 1) { const c = await ctx.newCDPSession(page); await c.send('Emulation.setCPUThrottlingRate', { rate }); }
  let release; const held = new Promise((ok) => { release = ok; }); let n = 0;
  await page.route(/\/segments\//, async (r) => { await held; const k = n++; await new Promise((ok) => setTimeout(ok, 250 * k)); await r.continue().catch(() => {}); });
  if (process.env.SLOW_ENGINE) await page.route(/onpath-web-engine\.wasm/, async (r) => { await new Promise((ok) => setTimeout(ok, Number(process.env.SLOW_ENGINE))); await r.continue().catch(() => {}); });
  await page.addInitScript(() => { window.__clicks = []; addEventListener('click', (e) => { if (e.target.closest?.('.wwcancel')) window.__clicks.push(Math.round(performance.now())); }, true); });
  const state = () => page.evaluate(() => ({ t: Math.round(performance.now()), engine: document.body.dataset.engine, planning: document.body.dataset.planning,
    button: document.querySelector('#waitwin .wwcancel')?.textContent ?? null, title: document.querySelector('#waitwin .wwtitle')?.textContent ?? null,
    rows: [...document.querySelectorAll('#waitwin .wwsteps li')].map((l) => l.className + ':' + l.textContent).join('|'),
    summary: document.getElementById('summary')?.innerText.replace(/\s+/g, ' ').slice(0, 120) ?? null, points: window.__state?.points?.length ?? null, clicks: window.__clicks }));
  await page.goto(url + 'index.html?waitMs=0&lang=en#p=' + CODE);
  await page.waitForSelector('#waitwin .wwcancel', { timeout: 60_000 }).catch(() => {});
  if (process.env.WAIT_CANCEL) await page.waitForFunction(() => document.querySelector('#waitwin .wwcancel')?.textContent === 'Cancel', null, { timeout: 60_000 }).catch(() => {});
  const before = await state();
  const clicked = await page.click('#waitwin .wwcancel', { timeout: 10_000 }).then(() => 'ok', (e) => 'threw ' + String(e).slice(0, 200));
  const after = await state();
  const stopped = await page.waitForFunction(() => /calculation stopped/.test(document.getElementById('summary').textContent), null, { timeout: 10_000 }).then(() => true, () => false);
  const gone = stopped ? await page.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).then(() => true, () => false) : false;
  if (!stopped || !gone) {
    red++;
    console.log(`RUN ${i} RED stopped=${stopped} gone=${gone} click=${clicked}`);
    console.log('  before', JSON.stringify(before)); console.log('  after ', JSON.stringify(after)); console.log('  +10 s ', JSON.stringify(await state()));
    await page.screenshot({ path: `/tmp/claude-1001/-home-development-Projects-work-onpath-plan/12391075-ec30-5f17-ae33-51ee204b5948/scratchpad/phonelink/cancel5-red-${rate}-${i}.png` }).catch(() => {});
  } else console.log(`RUN ${i} green (clicked in „${before.title}“ / ${before.button}, rows ${before.rows})`);
  release(); await ctx.close();
}
console.log(`== rate ${rate} early ${early}: ${red} red of ${runs}`);
await browser.close(); server.close(); process.exit(0);
