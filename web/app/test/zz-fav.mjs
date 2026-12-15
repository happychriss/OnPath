// DEBUG ONLY: edit-smoke's favourite-row step, N times, with what the page shows when the row does not come
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { segmentsDir, start } from './harness.mjs';
const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const { server, url, browser } = await start({ segments, viewport: { width: 1280, height: 800 } });
let bad = 0;
for (let i = 1; i <= 12; i++) {
  const ctx3 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'en-US' });
  const p3 = await ctx3.newPage();
  const logs = [];
  p3.on('console', (m) => { if (/search|kept|Problems/i.test(m.text())) logs.push(`${(performance.now() / 1000).toFixed(1)} ${m.type()} ${m.text().slice(0, 160)}`); });
  await p3.goto(url + 'index.html');
  await p3.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const code = await p3.evaluate(() => window.__engine.call('routePointCode', 'Vellau', 46.6912, 11.1268));
  await p3.evaluate((c) => localStorage.setItem('onpath.keptPlaces', JSON.stringify({ v: 1, home: null, favourites: [c] })), code);
  await p3.reload();
  const cdp3 = await ctx3.newCDPSession(p3);
  await cdp3.send('Emulation.setCPUThrottlingRate', { rate: 4 });
  await p3.waitForSelector('#q', { timeout: 30_000 });
  const ready = await p3.evaluate(() => document.body.dataset.engine === 'ready');
  await p3.focus('#q'); await p3.keyboard.type('x'); await p3.keyboard.press('Backspace');
  await p3.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  const came = await p3.waitForSelector('#results:not([hidden]) .favrow', { timeout: 60_000 }).then(() => true, () => false);
  const st = await p3.evaluate(() => ({ active: document.activeElement?.id || document.activeElement?.tagName, q: document.getElementById('q').value,
    hidden: document.getElementById('results')?.hidden, html: (document.getElementById('results')?.innerHTML ?? '').slice(0, 300),
    kept: localStorage.getItem('onpath.keptPlaces')?.slice(0, 80) }));
  console.log(`FAV ${i} came=${came} readyAtOpen=${ready} ${JSON.stringify(st)}`);
  if (!came) { bad++; console.log(logs.slice(-30).join('\n')); }
  await ctx3.close();
}
console.log(`FAV bad ${bad} of 12`);
await browser.close(); server.close();
