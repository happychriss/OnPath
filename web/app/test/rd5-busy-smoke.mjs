// The routing data while the map server is busy (Chriss 2026-12-09: his long GPX file on the TEST planner got HTTP 429
// on the rd5 range requests; the plan had 1 135 legs without a route). The server here answers the first range
// requests to /segments/ with 429 (Retry-After: 1) in a row – more than one quick retry covers – then serves them: the
// route must still come, every leg routed, and the page must have waited (no request again before Retry-After).
// Usage: node test/rd5-busy-smoke.mjs [segmentsDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const BUSY = 6; // 429 answers in a row before the server serves the data again
const asked = []; // [time, status, what] of each rd5 request (what = file + range)
let busy = 0;
const intercept = (req, res) => {
  if (!req.url.startsWith('/segments/') || !req.url.includes('.rd5')) return false;
  const what = req.url + ' ' + (req.headers.range ?? '');
  if (busy < BUSY) {
    busy++;
    asked.push([Date.now(), 429, what]);
    res.writeHead(429, { 'Retry-After': '1', 'Content-Type': 'text/plain' }).end('busy');
    return true;
  }
  asked.push([Date.now(), 200, what]);
  return false;
};
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, intercept });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const lines = [];
page.on('console', (m) => lines.push(m.text()));

await page.goto(url + 'index.html');
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
const code = await page.evaluate(() => window.__engine.encode({ points: [[46.6714, 11.1597], [46.6879, 11.1111]], activity: 'HIKE', sac: 2,
  pinned: [], names: {}, title: 'Busy', trails: 1 }));
await gotoLink(page, url + 'index.html#p=' + code);
await page.reload();
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
// the route is ready: the engine's trace line for this plan (polled – no promise inside waitForFunction)
const until = Date.now() + 120_000;
let ready = null;
while (!ready && Date.now() < until) {
  ready = lines.find((l) => /Route #\d+ for 2 points ready/.test(l)) ?? null;
  if (!ready) await page.waitForTimeout(250);
}
const straight = ready ? Number((/(\d+) straight legs/.exec(ready) ?? [])[1]) : NaN;
check(ready != null && straight === 0, `the route comes after ${BUSY} busy answers, every leg routed (${ready ?? 'no route'})`);
const got = asked.filter(([, s]) => s === 200).length;
check(busy === BUSY && got > 0, `the server said busy ${busy}× and then served ${got} range requests`);
// Retry-After: 1 – never asked again sooner than about a second after a busy answer
// the same request again after a busy answer: its wait
const gaps = [];
asked.forEach(([t, s, w], i) => { if (s !== 429) return; const again = asked.slice(i + 1).find((a) => a[2] === w); if (again) gaps.push(again[0] - t); });
check(gaps.length > 0 && gaps.every((g) => g >= 900), `after a busy answer the page waits for Retry-After before asking again (${gaps.map((g) => g + ' ms').join(', ')})`);

await browser.close();
server.close();
if (fails.length) { console.log(`FAILED: ${fails.length}`); process.exit(1); }
console.log('all ok');
