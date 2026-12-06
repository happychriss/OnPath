// pictures only: a plan link opened while the engine is slow – the map's own window first, then the route's window
import path from 'node:path'; import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU';
const here = path.dirname(fileURLToPath(import.meta.url));
const [segArg, out] = process.argv.slice(2);
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments: path.resolve(segArg) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
for (const lang of ['de', 'en']) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 2, locale: lang });
  const page = await ctx.newPage();
  await page.route(/\/segments\//, () => {}); // held: the windows stay
  await page.route(/onpath-web-engine\.wasm/, async (r) => { await new Promise((ok) => setTimeout(ok, 15000)); await r.continue().catch(() => {}); });
  await page.goto(url + `index.html?waitMs=0&lang=${lang}#p=` + CODE);
  const cancel = lang === 'de' ? 'Abbrechen' : 'Cancel';
  await page.waitForFunction((c) => { const b = document.querySelector('#waitwin .wwcancel'); return b && b.textContent !== c; }, cancel, { timeout: 60_000, polling: 20 });
  await page.waitForTimeout(300);
  const t1 = await page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent + ' / ' + document.querySelector('#waitwin .wwcancel')?.textContent);
  await page.screenshot({ path: `${out}/zwei-fenster-1-${lang}.png` });
  await page.click('#waitwin .wwcancel');
  await page.waitForFunction((c) => document.querySelector('#waitwin .wwcancel')?.textContent === c, cancel, { timeout: 60_000 });
  await page.waitForTimeout(1500);
  const t2 = await page.evaluate(() => document.querySelector('#waitwin .wwtitle')?.textContent + ' / ' + document.querySelector('#waitwin .wwcancel')?.textContent);
  await page.screenshot({ path: `${out}/zwei-fenster-2-${lang}.png` });
  console.log(lang, '1:', t1, '| 2:', t2);
  await ctx.close();
}
await browser.close(); server.close(); process.exit(0);
