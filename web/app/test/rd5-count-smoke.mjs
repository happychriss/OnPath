// Few requests for the routing data (captain 2026-12-09, after Chriss' long GPX import got HTTP 429 – the host lets
// 30 /segments/ requests a minute per IP through): parts that lie side by side in an rd5 file come in ONE range request,
// and the page never asks for more than 25 a minute. A plan across the Meran tile (E10_N45) needs many of its 1° parts.
// Usage: node test/rd5-count-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const asked = []; // [ms, file, from, to] of each rd5 range request
const intercept = (req) => {
  if (!req.url.startsWith('/segments/') || !req.url.includes('.rd5')) return false;
  const m = /bytes=(\d+)-(\d+)/.exec(req.headers.range ?? '');
  asked.push([Date.now(), req.url.split('/').pop().split('?')[0], m ? Number(m[1]) : -1, m ? Number(m[2]) : -1]);
  return false;
};
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, intercept });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// Verona → Trento → Bozen → Brenner → Innsbruck → Kufstein → Rosenheim → München: the tile's parts along lon 10–12
const pts = [[45.438, 10.993], [46.067, 11.121], [46.498, 11.354], [47.003, 11.507], [47.268, 11.393], [47.583, 12.170], [47.857, 12.122], [48.137, 11.575]];
const code = await page.evaluate((p) => window.__engine.encode({ points: p, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'Count', trails: 1 }), pts);
const before = asked.length;
await gotoLink(page, url + 'index.html#p=' + code);
await page.reload();
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// the downloads of this plan (polled; the route itself may take longer – not needed here)
let quiet = 0, n = -1;
for (const until = Date.now() + 90_000; Date.now() < until && quiet < 8;) {
  await page.waitForTimeout(500);
  if (asked.length === n) quiet++; else { quiet = 0; n = asked.length; }
}
const got = asked.slice(before).filter((a) => a[2] >= 0);
const parts = got.filter((a) => a[2] >= 200); // not the 200-byte head
// side by side: one part request ends where another of the same file starts (the head comes first, alone: it says where the parts are)
const adjacent = parts.filter((a) => parts.some((b) => b !== a && b[1] === a[1] && b[2] === a[3] + 1)).length;
check(got.length > 0, `the plan downloaded routing data (${got.length} range requests, ${parts.length} beyond the head)`);
check(adjacent === 0, `parts side by side come in one request (${adjacent} requests end where another starts: ${got.map((a) => a[1] + ' ' + a[2] + '-' + a[3]).join(', ')})`);
const perMinute = Math.max(0, ...got.map((a) => got.filter((b) => b[0] >= a[0] && b[0] < a[0] + 60_000).length));
check(perMinute <= 25, `at most 25 rd5 requests in any minute (${perMinute})`);

await browser.close();
server.close();
if (fails.length) { console.log(`FAILED: ${fails.length}`); process.exit(1); }
console.log('all ok');
