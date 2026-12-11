// Design draft „Pillen in die Mitte“ (Chriss 2026-12-11 08:41): before / after pictures of the planner with a planned
// route near Eindhoven, the sheet open – 1920×1080 and 1366×768, the second also with the search list open; plus the
// window-middle variant. The draft is design/center-pills.css, put on the page here (the page does not load it).
// Also checks the layout: no two of map pill, search pill, sheet, header overlap; nothing cut off.
// Usage: node test/design-center-pills-shots.mjs <outDir> [planner url]   (default: the TEST planner)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';

const here = path.dirname(fileURLToPath(import.meta.url));
const out = path.resolve(process.argv[2] ?? '.');
const base = process.argv[3] ?? 'https://plan.onpath.earth/';
const css = fs.readFileSync(path.join(here, '../design/center-pills.css'), 'utf8');
fs.mkdirSync(out, { recursive: true });
// a bike round trip east of Eindhoven, about 30 km
const PTS = [[51.4416, 5.4697], [51.4200, 5.5750], [51.4800, 5.5900], [51.4416, 5.4697]];
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const rect = (page, sel) => page.evaluate((s) => { const e = document.querySelector(s); if (!e || !e.getClientRects().length) return null;
  const r = e.getBoundingClientRect(); return { x: Math.round(r.x), y: Math.round(r.y), r: Math.round(r.right), b: Math.round(r.bottom) }; }, sel);
const over = (a, b) => a && b && a.x < b.r && b.x < a.r && a.y < b.b && b.y < a.b;

async function open(w, h) {
  const page = await (await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 2, locale: 'de-DE' })).newPage();
  await page.goto(base);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 });
  const code = await page.evaluate((p) => window.__engine.encode({ points: p, activity: 'BIKE_TOURING', sac: 2, pinned: [], names: {}, title: 'Rund um Eindhoven' }), PTS);
  await page.goto(base + '#p=' + code);
  await page.waitForFunction(() => window.__state?.points.length === 4 && document.body.dataset.planning !== '1' && window.__state.plan, null, { timeout: 180_000 });
  // the map's build window: wait until it is gone
  for (let k = 0; k < 60 && await page.evaluate(() => !!document.getElementById('waitwin')); k++) await page.waitForTimeout(1000);
  await page.waitForTimeout(1500);
  return page;
}
async function fit(page) {
  await page.click('#fit').catch(() => {});
  await page.waitForTimeout(2500);
}
async function layoutCheck(page, tag) {
  const [top, sb, sheet, header] = await Promise.all(['#topbar', '#searchbox', '#sheet', '#header'].map((s) => rect(page, s)));
  const vw = page.viewportSize().width;
  const pairs = [['map pill', top, 'sheet', sheet], ['search pill', sb, 'sheet', sheet], ['map pill', top, 'search pill', sb],
    ['map pill', top, 'header', header], ['search pill', sb, 'header', header]];
  for (const [an, a, bn, b] of pairs) if (over(a, b)) fails.push(`${tag}: ${an} over ${bn} ${JSON.stringify([a, b])}`);
  for (const [n, r] of [['map pill', top], ['search pill', sb], ['sheet', sheet]]) if (r && (r.x < 0 || r.r > vw)) fails.push(`${tag}: ${n} cut off ${JSON.stringify(r)}`);
  console.log(tag, JSON.stringify({ top, sb, sheet }));
}

for (const [w, h, tag] of [[1920, 1080, 'A-1920'], [1366, 768, 'B-1366']]) {
  const page = await open(w, h);
  await fit(page);
  await page.screenshot({ path: path.join(out, `mitte-pillen-${tag}-vorher.png`) });
  await page.addStyleTag({ content: css });
  await page.waitForTimeout(500);
  await fit(page);
  await layoutCheck(page, tag);
  await page.screenshot({ path: path.join(out, `mitte-pillen-${tag}.png`) });
  if (tag === 'B-1366') {
    await page.fill('#q', 'Eindhoven');
    for (let k = 0; k < 15; k++) { await page.waitForTimeout(1000); if ((await page.$$('#results .hit')).length > 3 && k > 4) break; }
    const res = await rect(page, '#results'), sheet = await rect(page, '#sheet');
    if (over(res, sheet)) fails.push(`${tag}: the search list covers the sheet`);
    if (res && res.b > h) fails.push(`${tag}: the search list is cut off at the bottom ${JSON.stringify(res)}`);
    console.log(tag, 'results', JSON.stringify(res));
    await page.screenshot({ path: path.join(out, `mitte-pillen-${tag}-suche.png`) });
    await page.fill('#q', '');
    await page.keyboard.press('Escape');
    await page.waitForTimeout(800);
  }
  // the window-middle variant
  await page.evaluate(() => document.body.classList.add('cp-window'));
  await page.waitForTimeout(500);
  await layoutCheck(page, tag + '-fenstermitte');
  await page.screenshot({ path: path.join(out, `mitte-pillen-${tag}-fenstermitte.png`) });
  await page.context().close();
}
await browser.close();
if (fails.length) { console.log('\n' + fails.join('\n')); console.log(`\n${fails.length} layout problems`); } else console.log('\nlayout: all ok');
