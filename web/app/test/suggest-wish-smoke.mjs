// The round-trip wish with − / + (owner 2026-12-13, tester feedback point 3, variant A; suggest.ts, the app's
// SuggestSheet.kt the same): time and ascent are one value each – „etwa 2 h“ in ½-h steps, „etwa 400 m“ in 50-m steps,
// „egal“ at the bottom – with 48 px buttons; a tap steps once, holding counts on and its release adds nothing; at the
// scale's end the button rests. OK sends the one values; the span around them is the engine's (WebSuggest →
// SuggestAbout, unit-tested there). German and English, a desktop and a phone width. Needs no routing data: the search
// itself is stubbed (suggest-smoke runs it on real suggest files).
// Usage: node test/suggest-wish-smoke.mjs [segmentsDir] [shotsDir]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitTrue } from './waittrue.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const segments = fs.existsSync(segArg) ? segArg : here; // no routing is needed: the search is stubbed
const shots = process.argv[3] ? path.resolve(process.argv[3]) : null;
if (shots) fs.mkdirSync(shots, { recursive: true });
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const MERAN = [46.67, 11.16]; // lat, lon

/** The shared words (strings_suggest.xml) by key, as the page shows them – never written out here (ui_text_in_tests.py). */
const xml = (lang) => fs.readFileSync(path.resolve(here, `../../../strings/src/commonMain/composeResources/values${lang === 'de' ? '-de' : ''}/strings_suggest.xml`), 'utf8');
const word = (lang, k, ...a) => {
  const m = new RegExp(`<string name="${k}">([^<]*)</string>`).exec(xml(lang));
  if (!m) throw new Error(`strings_suggest.xml (${lang}) has no ${k}`);
  return a.reduce((t, v, i) => t.replace(`%${i + 1}$s`, v), m[1]);
};
const dec = (lang, v) => (lang === 'de' ? String(v).replace('.', ',') : String(v));
const WORDS = Object.fromEntries(['de', 'en'].map((l) => [l, {
  row: word(l, 'suggest_ui_from_here'), egal: word(l, 'suggest_ui_ascent_any'), up: word(l, 'suggest_ui_about_ascent', '400'),
  h2: word(l, 'suggest_ui_about_hours', '2'), h25: word(l, 'suggest_ui_about_hours', dec(l, 2.5)), h15: word(l, 'suggest_ui_about_hours', dec(l, 1.5)),
  h8: word(l, 'suggest_ui_about_hours', '8'),
  less: [word(l, 'suggest_ui_time_less'), word(l, 'suggest_ui_up_less')], more: [word(l, 'suggest_ui_time_more'), word(l, 'suggest_ui_up_more')],
}]));

async function open(lang, viewport) {
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: shots ? 2 : 1 });
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) errors.push(m.text()); }); // no map data here: 404s expected
  await page.goto(`${url}index.html?lang=${lang}&at=${MERAN[1]},${MERAN[0]},14`);
  await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 90_000 });
  return { ctx, page, errors };
}

/** The first tap's menu at Meran → „Rundtouren vorschlagen“ → the wish. */
async function openWish(page, row) {
  await page.waitForFunction(() => !document.querySelector('.waitveil'), null, { timeout: 60_000 }).catch(() => {}); // expected: no veil at all
  // a click in the middle of the map; once more when the first one came before the map took clicks
  const menu = page.locator('.pointmenu button', { hasText: row }).first();
  for (let i = 0; i < 4 && !(await menu.isVisible()); i++) {
    const r = await page.evaluate(() => { const c = window.__map.getCanvas().getBoundingClientRect(); return [c.x + c.width / 2, c.y + c.height / 2]; });
    await page.mouse.click(r[0], r[1]);
    await menu.waitFor({ timeout: 15_000 }).catch(() => {}); // expected: tried again, the click below says it
  }
  if (!(await menu.isVisible()) && shots) await page.screenshot({ path: path.join(shots, 'no-menu.png') });
  await menu.click();
  await page.waitForSelector('#suggestPanel #sgOk');
}

const val = (page, id) => page.textContent(`#${id}Val`);
const btn = (page, id, d) => page.locator(`#${id} .sgpm[data-d="${d}"]`);
/** Waits until the value reads [want]; false after [ms]. */
const reads = (page, id, want, ms = 5_000) => waitTrue(page, ([i, w]) => document.getElementById(i + 'Val')?.textContent === w, [id, want], ms, 50).then(() => true, () => false);

try {
  for (const lang of ['de', 'en']) {
    const W = WORDS[lang];
    const { ctx, page, errors } = await open(lang, { width: 1280, height: 860 });
    await openWish(page, W.row);
    const look = await page.evaluate(() => ({
      ranges: document.querySelectorAll('#suggestPanel input[type=range]').length,
      steps: [...document.querySelectorAll('#suggestPanel .sgstep')].map((s) => s.id),
      sizes: [...document.querySelectorAll('#suggestPanel .sgpm')].map((b) => { const r = b.getBoundingClientRect(); return [Math.round(r.width), Math.round(r.height)]; }),
      labels: [...document.querySelectorAll('#suggestPanel .sgpm')].map((b) => b.getAttribute('aria-label')),
    }));
    check(look.ranges === 0 && JSON.stringify(look.steps) === '["sgTime","sgUp"]', `${lang}: time and ascent with − / +, no range sliders (${look.steps.join(', ')})`);
    check(look.sizes.length === 4 && look.sizes.every(([w, h]) => w === 48 && h === 48), `${lang}: four 48 px buttons (${look.sizes.map((s) => s.join('×')).join(', ')})`);
    check(JSON.stringify(look.labels) === JSON.stringify([W.less[0], W.more[0], W.less[1], W.more[1]]), `${lang}: the buttons say what they do (${look.labels.join(' · ')})`);
    check(await val(page, 'sgTime') === W.h2 && await val(page, 'sgUp') === W.up, `${lang}: pre-set „${W.h2}“, „${W.up}“`);
    if (shots && lang === 'de') await page.locator('#suggestPanel').screenshot({ path: path.join(shots, 'wish-de-1280.png') });

    // a tap: one step
    await btn(page, 'sgTime', 1).click();
    check(await reads(page, 'sgTime', W.h25), `${lang}: + on the time = ${W.h25}`);
    await btn(page, 'sgTime', -1).click();
    await btn(page, 'sgTime', -1).click();
    check(await reads(page, 'sgTime', W.h15), `${lang}: − twice = ${W.h15}`);

    // a hold counts on; its release adds no step
    const box = await btn(page, 'sgUp', 1).boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    const held = await waitTrue(page, () => /\d+/.test(document.getElementById('sgUpVal').textContent)
      && Number(document.getElementById('sgUpVal').textContent.match(/\d+/)[0]) >= 550, null, 10_000, 50).then(() => true, () => false);
    await page.mouse.up();
    const atUp = await val(page, 'sgUp');
    await page.waitForTimeout(400); // stays off: no step after the release
    const after = await val(page, 'sgUp');
    check(held && atUp === after, `${lang}: holding + counts on (${atUp}), the release adds nothing (${after})`);

    // down to „egal“: − rests there
    for (let i = 0; i < 40 && await val(page, 'sgUp') !== W.egal; i++) await btn(page, 'sgUp', -1).click();
    check(await val(page, 'sgUp') === W.egal && await btn(page, 'sgUp', -1).isDisabled() && !(await btn(page, 'sgUp', 1).isDisabled()),
      `${lang}: the ascent's bottom is „${W.egal}“, − rests there`);
    if (shots && lang === 'de') await page.locator('#suggestPanel').screenshot({ path: path.join(shots, 'wish-de-1280-egal.png') });

    // OK sends the one values (the engine makes the span); the search itself is stubbed here
    await page.evaluate(() => {
      const e = window.__engine;
      e.suggest = async (body) => { window.__sentWish = JSON.parse(JSON.stringify(body)); return JSON.stringify({ error: 'stub' }); };
    });
    await page.click('#sgOk');
    await waitTrue(page, () => !!window.__sentWish, null, 10_000, 50).catch(() => {}); // expected: checked on the next line
    const sent = await page.evaluate(() => window.__sentWish ?? null);
    check(sent?.hours === 1.5 && sent?.ascent === 0, `${lang}: OK sends one value each (hours ${sent?.hours}, ascent ${sent?.ascent})`);
    // „Wunsch ändern“ keeps the values
    await page.click('#sgChange');
    await page.waitForSelector('#suggestPanel #sgOk');
    check(await val(page, 'sgTime') === W.h15 && await val(page, 'sgUp') === W.egal, `${lang}: „change wish“ keeps ${W.h15} / ${W.egal}`);

    // the time's top: + rests at 8 h
    for (let i = 0; i < 20 && await val(page, 'sgTime') !== W.h8; i++) await btn(page, 'sgTime', 1).click();
    check(await val(page, 'sgTime') === W.h8 && await btn(page, 'sgTime', 1).isDisabled(), `${lang}: the time's top ${W.h8}, + rests there`);
    check(errors.length === 0, `${lang}: no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }

  // a phone: the steppers keep the width, nothing sticks out
  {
    const { ctx, page, errors } = await open('de', { width: 412, height: 839 });
    await openWish(page, WORDS.de.row);
    const fit = await page.evaluate(() => {
      const panel = document.getElementById('suggestPanel').getBoundingClientRect();
      return [...document.querySelectorAll('#suggestPanel .sgstep, #suggestPanel .sgpm')].every((e) => {
        const r = e.getBoundingClientRect(); return r.left >= panel.left - 1 && r.right <= panel.right + 1;
      }) && document.documentElement.scrollWidth <= window.innerWidth;
    });
    check(fit, 'phone: the − / + rows fit the sheet');
    if (shots) await page.screenshot({ path: path.join(shots, 'wish-de-phone.png') });
    check(errors.length === 0, `phone: no page errors (${errors.slice(0, 2).join(' | ')})`);
    await ctx.close();
  }
} finally {
  await browser.close();
  server.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
