// The map tools explain themselves only while the mouse is over them (Chriss 2026-12-13: the eye's note stayed until the
// next press – „total irritierend“): no note pops up at the eye when a plan gets two points, and every tool of the bar
// carries a title (the browser's own tooltip – shown on hover, gone when the mouse leaves). Needs no map data.
// Usage: node test/toolbar-hover-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const A = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? SEGMENTS);
const segments = fs.existsSync(segArg) ? segArg : here;
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const errors = [];
try {
  const P = await (await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE' })).newPage();
  P.on('pageerror', (e) => errors.push(String(e)));
  await gotoLink(P, url + 'index.html#p=' + A);
  await P.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
  await P.waitForFunction(() => window.__state.points.length === 2 && !document.querySelector('#eye').disabled, null, { timeout: 60_000 });
  await P.waitForTimeout(1500); // stays off: no note at the eye after the plan's second point
  const notes = await P.evaluate(() => [...document.querySelectorAll('#stage [role="note"]')].filter((n) => n.offsetParent).map((n) => n.textContent));
  check(notes.length === 0, `no note stays at the map tools (${JSON.stringify(notes)})`);
  const untitled = await P.evaluate(() => [...document.querySelectorAll('#toolbar button, #undoPill button')]
    .filter((b) => !(b.getAttribute('title') ?? '').trim()).map((b) => b.id));
  check(untitled.length === 0, `every map tool explains itself on hover (no title: ${JSON.stringify(untitled)})`);
  check(errors.length === 0, `no page errors ${errors.slice(0, 2).join(' | ')}`);
} finally { await browser.close(); server.close(); }
if (fails.length) { console.log(`\n${fails.length} FAIL`); process.exit(1); }
console.log('\nall ok');
