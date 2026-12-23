// The search's one waiting sign (owner 2026-12-06 09:49: „nix mit online suche, einfach nur den kreisel, für beide suchen“):
// while the map's search or the online search runs, a spinner stands where the magnifier is – no „Searching online…“ line;
// „nothing found“ only once both are done; the online search gives up after 6 s like the app (OnlineSearch.kt timeoutMs)
// and the spinner stops with an end state. Photon is held here (it never answers) or answers at once.
// 3. (Chriss 2026-12-23, „Meran“) Photon refuses, the stand-in answers (its recorded answer) only on a click on „Search online
// again“ or on Enter; the towns come from the town list, which is fetched with the first search, not with the page.
// SHOTS=<dir> keeps pictures of step 3. No request leaves the machine.
// Usage: node test/search-spinner-smoke.mjs [segmentsDir] [cellStoreDir]
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import fs from 'node:fs';
import { waitUntil } from './waittrue.mjs';
import { segmentsDir, cellStoreDir, start } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const dataDir = cellStoreDir(process.argv[3]);
const { server, url, browser, check, fails } = await start({ segments, dataDir, dist: path.resolve(process.env.DIST ?? path.resolve(here, '../dist')) });
// the end words as the page has them (shared strings, web/app/src/gen/texts.ts – English first): a wording change stays one place
const texts = fs.readFileSync(path.resolve(here, '../src/gen/texts.ts'), 'utf8');
const word = (k) => JSON.parse(new RegExp(`"${k}": ("(?:[^"\\\\]|\\\\.)*")`).exec(texts)[1]);
const DOWN = word('search_online_down'), AGAIN = word('search_online_again');
const ON_MAP = word('search_nothing_on_map'), ANYWHERE = word('search_nothing_anywhere');

const MERAN = fs.readFileSync(path.resolve(here, '../../../app/src/test/resources/nominatim/meran-hilden.json'), 'utf8');
async function page(photon, lang = 'en-US') {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: lang, deviceScaleFactor: process.env.SHOTS ? 2 : 1 });
  const asked = { nominatim: 0, towns: 0 };
  ctx.on('request', (r) => { if (r.url().includes('/search/towns.bin')) asked.towns++; });
  await ctx.route('https://nominatim.openstreetmap.org/**', (r) => { asked.nominatim++; return r.fulfill({ status: 200, contentType: 'application/json', headers: { 'access-control-allow-origin': '*' }, body: MERAN }); });
  await ctx.route('https://photon.komoot.io/**', (r) => (photon === 'hang' ? undefined : photon === 'down' ? r.abort('connectionrefused') : r.fulfill({ status: 200, contentType: 'application/json', body: '{"type":"FeatureCollection","features":[]}' })));
  const p = await ctx.newPage();
  await p.goto(url + 'index.html');
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  await p.waitForTimeout(1500);
  return { p, ctx, asked };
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
  // the map's own „nothing found“, then the line that the online search is not answering (captain 2026-12-09) and its row
  check(after.text.endsWith(`${ON_MAP} ${DOWN} ${AGAIN}`), `6 s without an answer, nothing on the map: „nothing found“ of the map, the line, the row („${after.text.slice(-190)}“)`);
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
// 3. Photon refuses: the town from the list at once; the stand-in only on a click / Enter, its town takes the list's row
for (const [way, lang, query] of [['click', 'de-DE', 'Meran'], ['Enter', 'en-US', 'Merano']]) {
  const { p, ctx, asked } = await page('down', lang);
  const rows = () => p.evaluate(() => [...document.querySelectorAll('#results .hit')].map((h) => h.innerText.replace(/\s+/g, ' ')));
  const shot = async (n) => { if (process.env.SHOTS) await p.screenshot({ path: path.join(process.env.SHOTS, `planner-search-${way}-${n}.png`), clip: { x: 0, y: 0, width: 640, height: 520 } }); };
  check(asked.towns === 0, `${way}: the page starts without the town list`);
  await p.click('#q'); await p.fill('#q', query); await p.dispatchEvent('#q', 'input');
  await p.waitForSelector('.searchagain', { timeout: 15_000 });
  const before = await rows();
  check(before[0]?.includes(query) && /Italien|Italy/.test(before[0]) && !/online/.test(before[0]), `${way}: with Photon down ${query} comes from the town list, first („${before[0]}“)`);
  check(asked.towns === 1 && asked.nominatim === 0, `${way}: the list fetched once, the stand-in not asked by typing (${JSON.stringify(asked)})`);
  await shot('1-down');
  if (way === 'click') await p.click('.searchagain'); else await p.press('#q', 'Enter');
  await p.waitForFunction(() => /online/.test(document.querySelector('#results .hit')?.textContent ?? ''), null, { timeout: 15_000 }).catch(() => {});
  const after = await rows();
  check(/online/.test(after[0] ?? '') && after.length === before.length, `${way}: the stand-in's town takes the list's row (${JSON.stringify(after)})`);
  check(asked.nominatim === 1 && !(await p.$('.searchagain')), `${way}: one request, the row is gone`);
  await shot('2-answered');
  await ctx.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); server.close(); process.exit(fails.length ? 1 : 0);
