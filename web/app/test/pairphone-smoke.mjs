// A #pair= link opened in a PHONE browser (Android) must not start the browser join: it shows "Open in OnPath" (an
// intent:// link to the app) and the in-app way. A desktop browser keeps the join dialog. Also the pairing dialog says
// plainly: scan with OnPath, not with the camera app (owner field 2026-11-07, Samsung camera opens the browser).
// Usage: node test/pairphone-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? SEGMENTS);
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1() };
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, sync: (r) => handleSync(r, env) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const errors = [];
const ANDROID = 'Mozilla/5.0 (Linux; Android 12; SM-G973F) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';
const PAIR = 'AAAA';

async function open(opts, lang) {
  const ctx = await browser.newContext(opts);
  const P = await ctx.newPage();
  P.on('pageerror', (e) => errors.push(e.message));
  await P.goto(`${url}index.html?lang=${lang}&x=${Math.random()}#pair=${PAIR}`);
  return { ctx, P };
}

// the page's own words from their sources (web/strings/values*/strings_web.xml and the shared strings/…/values*/*.xml, per
// language – the CI smoke job has the checkout and the built page, not the generated src/gen/texts.ts): a wording change
// stays in one place
const xmlDirs = (lang) => [path.resolve(here, `../../strings/values${lang === 'de' ? '-de' : ''}`),
  path.resolve(here, `../../../strings/src/commonMain/composeResources/values${lang === 'de' ? '-de' : ''}`)];
const word = (k, lang) => {
  for (const dir of xmlDirs(lang)) for (const f of fs.readdirSync(dir).filter((x) => x.endsWith('.xml'))) {
    const m = new RegExp(`<string name="${k}">([^<]*)</string>`).exec(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (m) return m[1].replace(/\\'/g, "'").replace(/\\"/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&');
  }
  throw new Error(`no string ${k} (${lang})`);
};
for (const lang of ['de', 'en']) {
  // the in-app way in the app's own menu names (Chriss 2026-12-12: My tours > Planned > Connect browser)
  const want = { title: word('web_openapp_title', lang), path: ['routes_title', 'routes_tab_planned', 'routes_browser_connect'].map((k) => word(k, lang)).join(' > ') };
  // phone: the card, no join
  {
    const { ctx, P } = await open({ userAgent: ANDROID, viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true }, lang);
    await P.waitForSelector('dialog.pairapp[open]', { timeout: 60000 }).catch(() => {});
    check(await P.locator('dialog.pairapp[open]').count() === 1, `${lang}: phone shows the Open-in-OnPath card`);
    check(await P.locator('dialog.join').count() === 0, `${lang}: phone does not start the browser join`);
    const text = await P.locator('dialog.pairapp').innerText().catch(() => '');
    check(text.includes(want.title), `${lang}: card says "${want.title}"`);
    check(text.includes(want.path), `${lang}: card names the in-app way "${want.path}"`);
    const href = await P.locator('dialog.pairapp a.openapp').getAttribute('href').catch(() => null);
    check(!!href && href.startsWith(`intent://plan.onpath.earth/#pair=${PAIR}#Intent;scheme=https;package=com.onpath.app;S.browser_fallback_url=`) && href.endsWith(';end'), `${lang}: intent link ${href}`);
    const fb = (h) => decodeURIComponent((h ?? '').split('S.browser_fallback_url=')[1]?.split(';end')[0] ?? '');
    check(!!href && fb(href).includes(`#pair=${PAIR}`) && /[?&]openapp=p\b/.test(fb(href)),
      `${lang}: step 1 – the app filter of 0.18.12 („/“) first, its fallback tries the new filter next (${fb(href)})`);
    await ctx.close();
  }
  // a /p/#pair= link (the new link path): the host sends /p/ to the page, the hash stays – the same step 1
  {
    const ctx = await browser.newContext({ userAgent: ANDROID, viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true });
    const P = await ctx.newPage();
    P.on('pageerror', (e) => errors.push(e.message));
    await P.goto(`${url}p/?lang=${lang}&x=${Math.random()}#pair=${PAIR}`);
    await P.waitForSelector('dialog.pairapp[open]', { timeout: 60000 }).catch(() => {});
    const href = await P.locator('dialog.pairapp a.openapp').getAttribute('href').catch(() => null);
    check(!!href && href.startsWith(`intent://plan.onpath.earth/#pair=${PAIR}#Intent;`) && /openapp%3Dp\b/.test(href),
      `${lang}: a /p/#pair= link – the same chain, step 1 on „/“ (${href})`);
    await ctx.close();
  }
  // step 2 (the „/“ intent found no app – a new app takes only /p): the same card, its intent on /p/ (owner 2026-11-28)
  {
    const ctx = await browser.newContext({ userAgent: ANDROID, viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true });
    const P = await ctx.newPage();
    P.on('pageerror', (e) => errors.push(e.message));
    await P.goto(`${url}index.html?lang=${lang}&openapp=p&x=${Math.random()}#pair=${PAIR}`);
    await P.waitForSelector('dialog.pairapp[open]', { timeout: 60000 }).catch(() => {});
    const href = await P.locator('dialog.pairapp a.openapp').getAttribute('href').catch(() => null);
    const fb = decodeURIComponent((href ?? '').split('S.browser_fallback_url=')[1]?.split(';end')[0] ?? '');
    check(!!href && href.startsWith(`intent://plan.onpath.earth/p/#pair=${PAIR}#Intent;scheme=https;package=com.onpath.app;`) && /[?&]openapp=none\b/.test(fb) && fb.includes(`#pair=${PAIR}`),
      `${lang}: step 2 – the intent on /p/, its fallback ends the tries (${href})`);
    await ctx.close();
  }
  // step 3 (neither filter took it – no app): no button that does nothing, the calm in-app way stays
  {
    const ctx = await browser.newContext({ userAgent: ANDROID, viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true });
    const P = await ctx.newPage();
    P.on('pageerror', (e) => errors.push(e.message));
    await P.goto(`${url}index.html?lang=${lang}&openapp=none&x=${Math.random()}#pair=${PAIR}`);
    await P.waitForSelector('dialog.pairapp[open]', { timeout: 60000 }).catch(() => {});
    const text = await P.locator('dialog.pairapp').innerText().catch(() => '');
    check(await P.locator('dialog.pairapp a.openapp').count() === 0 && text.includes(want.path),
      `${lang}: step 3 – no app: no open button, the in-app way "${want.path}" stays`);
    check(await P.locator('dialog.join').count() === 0, `${lang}: step 3 – still no browser join on the phone`);
    await ctx.close();
  }
  // a PLAN link (#p=, old / or new /p/) on a phone: the same card and chain ① „/“ → ② „/p/“ → ③ (owner/captain 2026-11-28);
  // at ③ (no app) no card – the plan simply stays open in the browser
  {
    const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU';
    const phoneCtx = () => browser.newContext({ userAgent: ANDROID, viewport: { width: 412, height: 839 }, isMobile: true, hasTouch: true });
    const fbOf = (h) => decodeURIComponent((h ?? '').split('S.browser_fallback_url=')[1]?.split(';end')[0] ?? '');
    for (const [where, q, path, next] of [['index.html', '', '/', 'p'], ['p/', '', '/', 'p'], ['index.html', 'openapp=p&', '/p/', 'none']]) {
      const ctx = await phoneCtx(); const P = await ctx.newPage();
      P.on('pageerror', (e) => errors.push(e.message));
      await gotoLink(P, `${url}${where}?${q}lang=${lang}&x=${Math.random()}#p=${CODE}`);
      await P.waitForSelector('dialog.planapp[open]', { timeout: 60000 }).catch(() => {});
      const href = await P.locator('dialog.planapp a.openapp').getAttribute('href').catch(() => null);
      const text = await P.locator('dialog.planapp').innerText().catch(() => '');
      check(!!href && href.startsWith(`intent://plan.onpath.earth${path}#p=${CODE}#Intent;scheme=https;package=com.onpath.app;`) && new RegExp(`[?&]openapp=${next}\\b`).test(fbOf(href)) && fbOf(href).includes(`#p=${CODE}`)
        && text.includes(want.title),
        `${lang}: plan link ${where} ${q || '(first)'} – the card, intent on „${path}“, fallback openapp=${next} (${href})`);
      await P.waitForFunction(() => (window.__state?.points?.length ?? 0) >= 2, null, { timeout: 60000 }).catch(() => {});
      check(await P.evaluate(() => window.__state.points.length) >= 2, `${lang}: plan link ${where} – the plan is open behind the card`);
      await ctx.close();
    }
    const ctx = await phoneCtx(); const P = await ctx.newPage();
    await gotoLink(P, `${url}index.html?openapp=none&lang=${lang}&x=${Math.random()}#p=${CODE}`);
    await P.waitForFunction(() => (window.__state?.points?.length ?? 0) >= 2, null, { timeout: 60000 }).catch(() => {});
    await P.waitForTimeout(800); // stays off: no app card
    check(await P.locator('dialog.planapp[open]').count() === 0 && await P.evaluate(() => window.__state.points.length) >= 2,
      `${lang}: plan link ③ (no app) – no card, the plan stays open in the browser`);
    await ctx.close();
    const D = await (await browser.newContext({ viewport: { width: 1280, height: 800 } })).newPage();
    await gotoLink(D, `${url}index.html?lang=${lang}&x=${Math.random()}#p=${CODE}`);
    await D.waitForFunction(() => (window.__state?.points?.length ?? 0) >= 2, null, { timeout: 60000 }).catch(() => {});
    await D.waitForTimeout(800); // stays off: no app card
    check(await D.locator('dialog.planapp').count() === 0, `${lang}: plan link on a desktop – no card`);
    await D.context().close();
  }
  // desktop: unchanged
  {
    const { ctx, P } = await open({ viewport: { width: 1280, height: 800 } }, lang);
    await P.waitForSelector('dialog.join[open]', { timeout: 60000 }).catch(() => {});
    check(await P.locator('dialog.join[open]').count() === 1, `${lang}: desktop keeps the join dialog`);
    check(await P.locator('dialog.pairapp').count() === 0, `${lang}: desktop shows no card`);
    await ctx.close();
  }
  // the pairing dialog: scan with OnPath, not with the camera app
  {
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const P = await ctx.newPage();
    P.on('pageerror', (e) => errors.push(e.message));
    await P.goto(`${url}index.html?lang=${lang}&x=${Math.random()}`);
    await P.click('#syncBadge');
    await P.waitForSelector('#pairLink', { timeout: 60000 }).catch(() => {});
    const how = await P.locator('#pairBody').innerText().catch(() => '');
    // Chriss 2026-12-12: scan with OnPath along the app's menu; above the code the way to the app for those without it
    check(how.includes(word('web_pair_how', lang).replace('%1$s', want.path)), `${lang}: pairing dialog says scan the code with OnPath: ${want.path}`);
    check(how.indexOf(word('web_pair_no_app', lang)) >= 0 && await P.locator('#pairTryApp').getAttribute('href') === word('web_url_try', lang),
      `${lang}: above the code „${word('web_pair_no_app', lang)} ${word('web_pair_try_app', lang)}“ leads to the website's try page`);
    check(!(lang === 'de' ? /koppel|kopplung/i : /pair/i).test(how), `${lang}: pairing dialog has no koppeln / pair`);
    await ctx.close();
  }
}
await browser.close();
server.close();
check(errors.length === 0, `no page errors (${errors.slice(0, 3).join(' | ')})`);
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
