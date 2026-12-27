// Three planner pictures flows-shots.mjs does not take (docs/design/website-screens.md): B16 (the activity menu), N01 (the
// round-trip wish), O04 (the live viewer page, a made-up tour of „Anna“ – crop to 1080 × 2400).
// Usage: node test/flows-shots-more.mjs <segmentsDir> <cellStore> <outDir> [B16,N01,O04]
import path from 'node:path';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleLive } from '../../host/src/live.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { phone, openViewer, lineOf, T0 } from './live-smoke.mjs';
const [segments, dataDir, out, only] = process.argv.slice(2);
const want = (x) => !only || only.split(',').includes(x);
const PLAN = 'AQUCAvCBugSuzocBqhD8AgMCHQBWZWxsYXUgS29yYmxpZnQgKFRhbHN0YXRpb24pAgoBTGVpdGVyYWxt';
const env = { SYNC: fakeD1(), MAP_KEY: 'k' }, clock = { t: T0 }, live = (r) => handleLive(r, env, clock.t);
const { server, url } = await serve({ dist: path.resolve('dist'), segments, dataDir, live });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=gl', '--ignore-gpu-blocklist'] });
const settle = async (p) => { await p.waitForTimeout(1500); await p.waitForFunction(() => !window.__map.isMoving() && window.__map.areTilesLoaded(), null, { timeout: 60000 }).catch(() => console.log('not settled')); await p.waitForTimeout(800); };
let line = null;
for (const lang of ['de', 'en']) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-GB' });
  await ctx.route('**/search/v1/**', (r) => r.abort()); await ctx.route('**/near', (r) => r.fulfill({ status: 204 }));
  const p = await ctx.newPage();
  await p.goto(url + `index.html?lang=${lang}#p=` + PLAN);
  await p.waitForFunction(() => window.__state?.plan && document.body.dataset.planning !== '1' && document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 180000 });
  await p.click('#appHintLine .x', { timeout: 3000 }).catch(() => {});
  await settle(p);
  line ??= await p.evaluate(() => window.__state.plan.legs.flatMap((l) => l.points.map((q) => [q[0], q[1], q[2] ?? null])));
  if (want('B16')) {
    await p.click('#activityChip'); await p.waitForTimeout(500);
    await p.evaluate(() => { for (const e of document.querySelectorAll('body *')) if (e.scrollHeight > e.clientHeight + 8 && e.clientHeight > 300 && /auto|scroll/.test(getComputedStyle(e).overflowY)) e.scrollTop = 1e5; }); await settle(p);
    await p.screenshot({ path: `${out}/B16-web-aktivitaet-wanderrouten-folgen-${lang}.png`, timeout: 180000 });
    console.log('B16', lang);
  }
  await ctx.close();
  if (want('N01')) {
    const c2 = await browser.newContext({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-GB' });
    await c2.route('**/search/v1/**', (r) => r.abort()); await c2.route('**/near', (r) => r.fulfill({ status: 204 }));
    const n = await c2.newPage();
    await n.goto(url + `index.html?lang=${lang}`);
    await n.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120000 });
    await n.evaluate(() => window.__map.jumpTo({ center: [11.135, 46.682], zoom: 13.4 })); await settle(n);
    const m = n.locator('.pointmenu button', { hasText: lang === 'de' ? 'Rundtouren' : 'ound trips' }).first();
    for (let i = 0; i < 4 && !(await m.isVisible()); i++) { await n.mouse.click(900, 480); await m.waitFor({ timeout: 10000 }).catch(() => {}); }
    await m.click(); await n.waitForSelector('#suggestPanel #sgOk');
    
    for (let i = 0; i < 3; i++) await n.locator('#suggestPanel .sgstep').nth(0).locator('.sgpm').nth(1).click();
    await n.locator('#suggestPanel button', { hasText: lang === 'de' ? 'Einkehr' : /Food|Eat|Inn|Restaurant|stop/i }).first().click({ timeout: 3000 }).catch(() => console.log('no chip'));
    await n.mouse.move(5, 895); await settle(n);
    await n.screenshot({ path: `${out}/N01-web-rundtour-wunsch-${lang}.png`, timeout: 180000 }); console.log("N01", lang);
    await c2.close();
  }
  if (want('O04')) {
    clock.t = T0;
    const idle = await openViewer(browser, url, '', { lang });
    const ph = await phone(idle, live, url, clock); await ph.claim();
    const rad = Math.PI / 180, dist = (a, b) => Math.hypot((b[1] - a[1]) * Math.cos(a[0] * rad), b[0] - a[0]) * 111195;
    let all = 0; for (let i = 1; i < line.length; i++) all += dist(line[i - 1], line[i]);
    let d = 0, k = 1, up = 0; while (d < all * 0.42) { d += dist(line[k - 1], line[k]); up += Math.max(0, (line[k][2] ?? 0) - (line[k - 1][2] ?? 0)); k++; }
    const MIN = 60000, walked = line.slice(0, k).map((q, i) => [q[0], q[1], q[2] == null ? '' : Math.round(q[2]), T0 - 62 * MIN + Math.round(62 * MIN * i / (k - 1))]);
    await ph.push({ route: line.map((q) => [q[0], q[1]]), points: walked, head: { activity: 'HIKE', name: 'Anna', nextS: 120, state: 'recording', distanceM: Math.round(d), ascentM: Math.round(up), movingS: 58 * 60, toGoM: Math.round(all - d), arrivalMs: T0 + 74 * MIN, batteryPct: 82 } });
    clock.t += MIN;
    const V = await openViewer(browser, url, '#' + ph.link.split('#')[1], { lang, width: 412, height: 915, scale: 2.625 });
    await V.waitForFunction(() => window.__live.drawn?.way.length > 0, null, { timeout: 60000 }); await settle(V);
    await V.evaluate(() => window.__live.render());
    await V.screenshot({ path: `${out}/O04-web-geteilter-standort-${lang}.png`, timeout: 180000 });
    console.log('O04', lang, JSON.stringify(await lineOf(V)));
    await V.context().close(); await idle.context().close();
  }
}
await browser.close(); server.close();
