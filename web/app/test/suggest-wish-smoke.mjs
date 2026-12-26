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
import { waitTrue } from './waittrue.mjs';
import { segmentsDir, start } from './harness.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = segmentsDir(process.argv[2]);
const segments = fs.existsSync(segArg) ? segArg : here; // no routing is needed: the search is stubbed
const shots = process.argv[3] ? path.resolve(process.argv[3]) : null;
if (shots) fs.mkdirSync(shots, { recursive: true });
const { server, url, browser, check, fails } = await start({ segments });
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
  row: word(l, 'suggest_ui_from_here'), egal: word(l, 'suggest_ui_ascent_any'), missing: word(l, 'suggest_ui_size_missing'),
  h2: word(l, 'suggest_ui_about_hours', '2'), h25: word(l, 'suggest_ui_about_hours', dec(l, 2.5)), h15: word(l, 'suggest_ui_about_hours', dec(l, 1.5)),
  h8: word(l, 'suggest_ui_about_hours', '8'), h75: word(l, 'suggest_ui_about_hours', dec(l, 7.5)),
  km8: word(l, 'suggest_ui_about_km', '8'), km9: word(l, 'suggest_ui_about_km', '9'), km35: word(l, 'suggest_ui_about_km', '35'),
  km40: word(l, 'suggest_ui_about_km', '40'), up50: word(l, 'suggest_ui_about_ascent', '50'), km7: word(l, 'suggest_ui_about_km', '7'),
  flat: word(l, 'suggest_ui_ascent_flat'),
  less: [word(l, 'suggest_ui_time_less'), word(l, 'suggest_ui_length_less'), word(l, 'suggest_ui_up_less')],
  more: [word(l, 'suggest_ui_time_more'), word(l, 'suggest_ui_length_more'), word(l, 'suggest_ui_up_more')],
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
    const { ctx, page, errors } = await open(lang, { width: 1280, height: 900 });
    await openWish(page, W.row);
    // the search is stubbed: what OK sends, and how often
    await page.evaluate(() => {
      window.__searches = 0;
      window.__engine.suggest = async (body) => { window.__searches++; window.__sentWish = JSON.parse(JSON.stringify(body)); return JSON.stringify({ error: 'stub' }); };
    });
    const look = await page.evaluate(() => ({
      ranges: document.querySelectorAll('#suggestPanel input[type=range]').length,
      steps: [...document.querySelectorAll('#suggestPanel .sgstep')].map((s) => s.id),
      sizes: [...document.querySelectorAll('#suggestPanel .sgpm')].map((b) => { const r = b.getBoundingClientRect(); return [Math.round(r.width), Math.round(r.height)]; }),
      labels: [...document.querySelectorAll('#suggestPanel .sgpm')].map((b) => b.getAttribute('aria-label')),
    }));
    check(look.ranges === 0 && JSON.stringify(look.steps) === '["sgTime","sgKm","sgUp"]', `${lang}: time, length and ascent with − / +, no range sliders (${look.steps.join(', ')})`);
    check(look.sizes.length === 6 && look.sizes.every(([w, h]) => w === 48 && h === 48), `${lang}: six 48 px buttons (${look.sizes.map((s) => s.join('×')).join(', ')})`);
    check(JSON.stringify(look.labels) === JSON.stringify([W.less[0], W.more[0], W.less[1], W.more[1], W.less[2], W.more[2]]), `${lang}: the buttons say what they do (${look.labels.join(' · ')})`);
    const all = async () => [await val(page, 'sgTime'), await val(page, 'sgKm'), await val(page, 'sgUp')];
    // all three start „egal“; − works there on time and length (owner 2026-12-20: „müsste 1,5 Stunden anzeigen“), on the ascent it rests
    check(JSON.stringify(await all()) === JSON.stringify([W.egal, W.egal, W.egal]) && !(await btn(page, 'sgTime', -1).isDisabled())
      && !(await btn(page, 'sgKm', -1).isDisabled()) && await btn(page, 'sgUp', -1).isDisabled(), `${lang}: all three start „${W.egal}“, − works on time and length, rests on the ascent (${(await all()).join(' / ')})`);

    // OK with neither a time nor a length: both rows red, the hint under them, no search
    await page.click('#sgOk');
    const red = await page.evaluate(() => ({ hint: document.getElementById('sgMissing')?.hidden === false ? document.getElementById('sgMissing').textContent : null,
      rows: ['sgTime', 'sgKm', 'sgUp'].filter((id) => document.getElementById(id).classList.contains('missing')),
      edge: getComputedStyle(document.getElementById('sgTime')).borderTopColor }));
    check(red.hint?.includes(W.missing) && JSON.stringify(red.rows) === '["sgTime","sgKm"]' && /rgb\(198, 40, 40\)/.test(red.edge),
      `${lang}: OK without both – the time and the length red, „${W.missing}“ under them (${JSON.stringify(red)})`);
    check(await page.evaluate(() => window.__searches) === 0 && !!(await page.$('#suggestPanel #sgOk')), `${lang}: … and no search, the wish stays`);
    if (shots) await page.locator('#suggestPanel').screenshot({ path: path.join(shots, `wish-${lang}-missing.png`) });

    // the first − on „egal“: one step below what is usual – 1,5 h, on foot 7 km (the time „egal“ again)
    await btn(page, 'sgTime', -1).click();
    check(await reads(page, 'sgTime', W.h15), `${lang}: the first − on the time = ${W.h15} (${await val(page, 'sgTime')})`);
    await btn(page, 'sgKm', -1).click();
    check(await reads(page, 'sgKm', W.km7) && await val(page, 'sgTime') === W.egal, `${lang}: the first − on the length = ${W.km7}, the time „${W.egal}“`);

    // the first + on the time: „etwa 2 h“ (the length „egal“), the red stays gone; a tap is one step
    await btn(page, 'sgTime', 1).click();
    check(await reads(page, 'sgTime', W.h2), `${lang}: the first + on the time = ${W.h2}`);
    check(await page.evaluate(() => document.getElementById('sgMissing').hidden && !document.querySelector('#suggestPanel .sgstep.missing')), `${lang}: a time set – the red and the hint go`);
    await btn(page, 'sgTime', 1).click();
    check(await reads(page, 'sgTime', W.h25), `${lang}: + on the time = ${W.h25}`);
    await btn(page, 'sgTime', -1).click();
    await btn(page, 'sgTime', -1).click();
    check(await reads(page, 'sgTime', W.h15), `${lang}: − twice = ${W.h15}`);

    // the length: the first + = 8 km on foot, the time goes to „egal“ quietly; and back
    await btn(page, 'sgKm', 1).click();
    check(await reads(page, 'sgKm', W.km8) && await val(page, 'sgTime') === W.egal, `${lang}: the first + on the length = ${W.km8}, the time „${W.egal}“ (${await val(page, 'sgTime')})`);
    await btn(page, 'sgKm', 1).click();
    check(await reads(page, 'sgKm', W.km9), `${lang}: on foot 1 km a tap (${await val(page, 'sgKm')})`);
    if (shots) await page.locator('#suggestPanel').screenshot({ path: path.join(shots, `wish-${lang}-length.png`) });
    // on wheels: the length of that scale (35 km), 5 km a tap
    await page.selectOption('#sgActivity', 'BIKE_TOURING');
    check(await reads(page, 'sgKm', W.km35), `${lang}: on a bike the length becomes ${W.km35} (${await val(page, 'sgKm')})`);
    await btn(page, 'sgKm', 1).click();
    check(await reads(page, 'sgKm', W.km40), `${lang}: on wheels 5 km a tap (${await val(page, 'sgKm')})`);
    await page.selectOption('#sgActivity', 'HIKE');
    check(await reads(page, 'sgKm', W.km8), `${lang}: on foot again ${W.km8} (${await val(page, 'sgKm')})`);
    await btn(page, 'sgTime', 1).click();
    check(await reads(page, 'sgTime', W.h2) && await val(page, 'sgKm') === W.egal, `${lang}: a time again – the length „${W.egal}“ (${await val(page, 'sgKm')})`);

    // a hold counts on (the ascent from „egal“); its release adds no step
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

    // held to the end of the scale: + rests at 8 h, and the next tap on − is one step (not swallowed – backlog 2026-12-13)
    const tb = await btn(page, 'sgTime', 1).boundingBox();
    await page.mouse.move(tb.x + tb.width / 2, tb.y + tb.height / 2);
    await page.mouse.down();
    const top = await reads(page, 'sgTime', W.h8, 15_000);
    await page.mouse.up();
    check(top && await btn(page, 'sgTime', 1).isDisabled(), `${lang}: held to the top ${W.h8}, + rests there`);
    await btn(page, 'sgTime', -1).click();
    check(await reads(page, 'sgTime', W.h75), `${lang}: then one tap on − = ${W.h75}, nothing swallowed (${await val(page, 'sgTime')})`);
    await btn(page, 'sgTime', 1).click();
    check(await reads(page, 'sgTime', W.h8), `${lang}: and + again = ${W.h8}`);
    for (let i = 0; i < 20 && await val(page, 'sgTime') !== W.h15; i++) await btn(page, 'sgTime', -1).click();

    // the ascent down: 50 m, „möglichst eben“, „egal“ – the bottom, − rests there; + goes the same way up (owner 2026-12-26)
    for (let i = 0; i < 40 && await val(page, 'sgUp') !== W.flat; i++) await btn(page, 'sgUp', -1).click();
    check(await val(page, 'sgUp') === W.flat, `${lang}: − on the ascent comes down to „${W.flat}“`);
    await btn(page, 'sgUp', -1).click();
    check(await reads(page, 'sgUp', W.egal) && await btn(page, 'sgUp', -1).isDisabled() && !(await btn(page, 'sgUp', 1).isDisabled()),
      `${lang}: below „${W.flat}“ „${W.egal}“, the bottom – − rests there`);
    await btn(page, 'sgUp', 1).click();
    check(await reads(page, 'sgUp', W.flat), `${lang}: the ascent's first + = „${W.flat}“`);
    if (shots && lang === 'de') await page.locator('#suggestPanel').screenshot({ path: path.join(shots, 'wish-de-flat.png') });
    await btn(page, 'sgUp', 1).click();
    check(await reads(page, 'sgUp', W.up50), `${lang}: + from „${W.flat}“ = ${W.up50}`);
    if (shots && lang === 'de') await page.locator('#suggestPanel').screenshot({ path: path.join(shots, 'wish-de-1280.png') });

    // OK sends the one values (the engine makes the span)
    await page.click('#sgOk');
    await waitTrue(page, () => !!window.__sentWish, null, 10_000, 50).catch(() => {}); // expected: checked on the next line
    const sent = await page.evaluate(() => window.__sentWish ?? null);
    check(sent?.hours === 1.5 && sent?.km === 0 && sent?.ascent === 50, `${lang}: OK sends one value each (hours ${sent?.hours}, km ${sent?.km}, ascent ${sent?.ascent})`);
    // „Wunsch ändern“ keeps the values
    await page.click('#sgChange');
    await page.waitForSelector('#suggestPanel #sgOk');
    check(JSON.stringify(await all()) === JSON.stringify([W.h15, W.egal, W.up50]), `${lang}: „change wish“ keeps ${(await all()).join(' / ')}`);
    // „möglichst eben“ goes to the engine as the ascent -1 (SuggestAbout.FLAT: relative to the way, no steep stretch)
    await btn(page, 'sgUp', -1).click();
    check(await reads(page, 'sgUp', W.flat), `${lang}: 50 m → − → „${W.flat}“`);
    await page.evaluate(() => { window.__sentWish = null; });
    await page.click('#sgOk');
    await waitTrue(page, () => !!window.__sentWish, null, 10_000, 50).catch(() => {}); // expected: checked on the next line
    check((await page.evaluate(() => window.__sentWish))?.ascent === -1, `${lang}: OK sends „${W.flat}“ as ascent -1`);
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
