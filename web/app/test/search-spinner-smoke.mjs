// The search's one waiting sign (owner 2026-12-06 09:49: „nix mit online suche, einfach nur den kreisel, für beide suchen“):
// while the map's search or the online search runs, a spinner stands where the magnifier is – no „Searching online…“ line;
// „nothing found“ only once both are done; the online search gives up after 6 s like the app (OnlineSearch.kt timeoutMs)
// and the spinner stops with an end state. Photon is held here (it never answers) or answers at once.
// Usage: node test/search-spinner-smoke.mjs [segmentsDir] [cellStoreDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import fs from 'node:fs';
import { serve } from './serve.mjs';
import { waitUntil } from './waittrue.mjs';
import { SEGMENTS, CELL_STORE } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = path.resolve(process.argv[2] ?? SEGMENTS);
const dataDir = path.resolve(process.argv[3] ?? CELL_STORE);
const { server, url } = await serve({ dist: path.resolve(process.env.DIST ?? path.resolve(here, '../dist')), segments, dataDir });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
// the end words as the page has them (shared strings, web/app/src/gen/texts.ts – English first): a wording change stays one place
const texts = fs.readFileSync(path.resolve(here, '../src/gen/texts.ts'), 'utf8');
const word = (k) => JSON.parse(new RegExp(`"${k}": ("(?:[^"\\\\]|\\\\.)*")`).exec(texts)[1]);
const ON_MAP = word('search_nothing_on_map'), ANYWHERE = word('search_nothing_anywhere');
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

async function page(photon) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await ctx.route('https://photon.komoot.io/**', (r) => (photon === 'hang' ? undefined : r.fulfill({ status: 200, contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' })));
  const p = await ctx.newPage();
  await p.goto(url + 'index.html');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForTimeout(1500);
  return { p, ctx };
}
const state = (p) => p.evaluate(() => ({
  spinning: !!document.querySelector('.searchrow .searchspin') && getComputedStyle(document.querySelector('.searchrow .searchspin')).display !== 'none',
  magnifier: !!document.querySelector('.searchrow > svg:not([hidden])') && getComputedStyle(document.querySelector('.searchrow > svg')).display !== 'none',
  text: document.getElementById('results')?.innerText.replace(/\s+/g, ' ').trim() ?? '',
}));

// 1. Photon never answers: the spinner while it runs, no „Searching online…“ line, no „nothing found“ yet; after 6 s an end
{
  const { p, ctx } = await page('hang');
  await p.click('#q'); await p.fill('#q', 'xqzwvy'); await p.dispatchEvent('#q', 'input');
  await waitUntil(async () => { const s = await state(p); return s.spinning && !s.magnifier; });
  const during = await state(p);
  check(during.spinning && !during.magnifier, `while it searches: the spinner where the magnifier is (${JSON.stringify({ spinning: during.spinning, magnifier: during.magnifier })})`);
  check(!/Searching online|Online search/.test(during.text) && !/Nothing found/.test(during.text), `while it searches: no line about it, no „nothing found“ yet („${during.text.slice(-80)}“)`);
  // 6 s from the online search's start (350 ms after the last key and the map's answer): waited for, at most 12 s from here
  const t0 = Date.now();
  await p.waitForFunction(() => getComputedStyle(document.querySelector('.searchrow .searchspin')).display === 'none', null, { timeout: 12_000 }).catch(() => {});
  console.log(`   (the spinner stopped ${Date.now() - t0} ms after the first look)`);
  const after = await state(p);
  check(!after.spinning && after.magnifier, `6 s without an answer: the spinner stops, the magnifier is back (${JSON.stringify({ spinning: after.spinning, magnifier: after.magnifier })})`);
  check(after.text.endsWith(ON_MAP) && !/Searching online|Online search/.test(after.text),
    `6 s without an answer, nothing on the map: the map's own „nothing found“, no words about online (online unknown) („${after.text.slice(-120)}“)`);
  await ctx.close();
}
// 2. Photon answers at once with nothing: the spinner goes, one sentence for both searches (owner 2026-12-06 10:20)
{
  const { p, ctx } = await page('empty');
  await p.click('#q'); await p.fill('#q', 'xqzwvy'); await p.dispatchEvent('#q', 'input');
  // both answers in (the spinner stops) – waited for, at most 12 s, as in step 1
  const t0 = Date.now();
  await p.waitForFunction(() => getComputedStyle(document.querySelector('.searchrow .searchspin')).display === 'none' && !document.getElementById('results').hidden, null, { timeout: 12_000 }).catch(() => {});
  console.log(`   (both answers in ${Date.now() - t0} ms after the typing)`);
  const s = await state(p);
  check(!s.spinning && s.text.endsWith(ANYWHERE), `both done, nothing anywhere: no spinner, one sentence for both („${s.text.slice(-100)}“)`);
  await ctx.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); server.close(); process.exit(fails.length ? 1 : 0);
