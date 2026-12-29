// The three faces of waiting (Chriss 2026-11-29, F-PLAN-32 – the app's WaitForm through the engine, waitfaces.ts): a wait
// under 0.4 s shows nothing, one between 0.4 and 5 s only the white pill (in the words of the box that would follow), a
// longer one only the box; a map the user waits for nothing up to 1 s, then its box without the pill (WaitForm.MAP_MS, Chriss 2026-12-11) – never two signs at once; the run bar, the ring at a held spot and the sign beside the map are
// gone. The page runs without ?waitMs (the faces decide); a map wait is started by hand (the overlay's job, as areas-smoke).
// Usage: node test/waitfaces-smoke.mjs [segmentsDir] [shotsDir]
import fs from 'node:fs';
import path from 'node:path';
import { segmentsDir, start } from './harness.mjs';

const segments = segmentsDir(process.argv[2]);
const shots = process.argv[3] ? path.resolve(process.argv[3]) : null;
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log('skip: needs E10_N45.rd5 in ' + segments); process.exit(0); }
const { server, url, browser, check, fails } = await start({ segments });
const LINK = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau

/** The app's word for [key] (the engine says it, the page's own texts do not hold it). */
const mapsWord = (lang, key) => fs.readFileSync(new URL(`../../../strings/src/commonMain/composeResources/values${lang === 'de' ? '-de' : ''}/strings_maps.xml`, import.meta.url), 'utf8')
  .match(new RegExp(`name="${key}">([^<]*)<`))[1];

/** Samples the signs every 50 ms: ms since the wait began, the pill's words, the box (#waitwin) shown, the old signs. */
const sampler = () => {
  window.__faces = [];
  const t0 = performance.now();
  window.__facesTimer = setInterval(() => {
    const w = document.getElementById('waitwin');
    const box = !!w && w.getClientRects().length > 0 && getComputedStyle(w).display !== 'none';
    const old = ['#runbar', '.measurering', '#besidesign', '#summary .subline.waitline', '#infoline .spin', '#mapnotes .spinner', '#suggestPanel .sgwait']
      .filter((s) => { const e = document.querySelector(s); return e && e.getClientRects().length > 0 && !e.hidden; });
    window.__faces.push({ ms: Math.round(performance.now() - t0), pill: (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })(), box, title: w?.querySelector('.wwtitle')?.textContent ?? '', old });
  }, 50);
};

async function page(lang, vp) {
  const ctx = await browser.newContext({ viewport: vp, deviceScaleFactor: 2, locale: lang === 'de' ? 'de-DE' : 'en-US' });
  const p = await ctx.newPage();
  await p.goto(url + `index.html?lang=${lang}&at=11.16,46.67,13`);
  await p.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__wait?.ready(), null, { timeout: 90_000 });
  // the page's own first waits (its first map) are over: nothing shows
  await p.waitForFunction(() => !document.getElementById('waitwin') && (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() === '' && !window.__wait.overlay().active, null, { timeout: 60_000 }).catch(() => {});
  await p.waitForTimeout(500);
  return { ctx, p };
}

try {
  for (const [lang, vp] of [['en', { width: 1280, height: 800 }], ['de', { width: 412, height: 860 }]]) {
    const { ctx, p } = await page(lang, vp);
    const mapWords = lang === 'de' ? 'Karte für deine Gegend' : 'Map for your area';

    // 1. under 0.4 s: nothing
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().job('quick', 30, 100, 'map', true));
    await p.waitForTimeout(250);
    await p.evaluate(() => window.__wait.overlay().finish('quick'));
    await p.waitForTimeout(800); // stays off: a short wait shows nothing
    let s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    check(s.every((x) => !x.pill && !x.box), `${lang}: a wait of 0.25 s shows nothing (${s.length} looks: ${[...new Set(s.map((x) => `${x.pill}|${x.box}`))].join(', ')})`);

    // 2. a map the user waits for (the window's map, the app's MapLoadUi.asked – WaitForm.MAP_MS): nothing up to
    // 1 s, then the box at once, no pill before it (WaitForm.of(…, map = true)); its button „OK“ (the
    // window goes, the map loads on – F-PLAN-33)
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().job('held', 30, 100, 'map', true));
    await p.waitForFunction(() => !!document.getElementById('waitwin'), null, { timeout: 3_000 }).catch(() => {});
    await p.waitForTimeout(800);
    if (shots) { fs.mkdirSync(shots, { recursive: true }); await p.screenshot({ path: path.join(shots, `box-${lang}.png`) }); }
    const button = await p.$eval('#waitwin .wwcancel', (b) => b.textContent).catch(() => '');
    s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    await p.evaluate(() => window.__wait.overlay().finish('held'));
    const mapBox = s.find((x) => x.box)?.ms ?? -1;
    check(s.filter((x) => x.ms < 950).every((x) => !x.pill && !x.box), `${lang}: a map – up to 1 s nothing`);
    check(s.every((x) => !x.pill), `${lang}: a map – no pill before its box (${[...new Set(s.map((x) => x.pill))].join(', ')})`);
    check(mapBox >= 950 && mapBox <= 1_500, `${lang}: a map – the box at 1 s (at ${mapBox} ms)`);
    check(s.filter((x) => x.box).every((x) => x.title === mapWords), `${lang}: a map – the box's words „${mapWords}“`);
    check(button === (await p.evaluate(() => window.__t('maps_to_background'))), `${lang}: a map – the button „OK“ („${button}“)`);
    check(s.every((x) => x.old.length === 0), `${lang}: none of the old signs (run bar, ring, sign beside, wait line, spinners) – ${[...new Set(s.flatMap((x) => x.old))].join(', ') || 'none'}`);
    await p.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
    check(await p.evaluate(() => !document.getElementById('waitwin') && (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() === ''), `${lang}: the wait over – no sign left`);

    // 3. a wait that is no map (a route, a search – a source of its own on the faces): the pill from 0.4 s in its words,
    // its box from 5 s
    const words = 'Testing words';
    await p.evaluate(sampler);
    await p.evaluate((w) => { const t0 = performance.now(); window.__boxAt = -1;
      window.__wait.faces().start('other', { text: () => w, box: () => { window.__boxAt = performance.now() - t0; }, boxShown: () => false }); }, words);
    await p.waitForFunction(() => (() => { const e = document.getElementById('waitpill'); return e && !e.hidden && e.getClientRects().length ? e.textContent : ''; })() !== '', null, { timeout: 3_000 }).catch(() => {});
    const placed = await p.evaluate(() => { const e = document.getElementById('waitpill'); if (!e) return null; const r = e.getBoundingClientRect(), m = document.getElementById('map').getBoundingClientRect();
      return { inMap: r.left >= m.left - 1 && r.right <= m.right + 1 && r.top >= m.top && r.bottom <= m.bottom, noPress: getComputedStyle(e).pointerEvents === 'none' }; });
    check(!!placed && placed.inMap && placed.noPress, `${lang}: the pill stands on the visible map and takes no press (${JSON.stringify(placed)})`);
    if (shots) { await p.waitForTimeout(600); await p.screenshot({ path: path.join(shots, `pill-${lang}.png`) }); }
    await p.waitForFunction(() => window.__boxAt >= 0, null, { timeout: 8_000 }).catch(() => {});
    s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    const boxAt = await p.evaluate(() => { window.__wait.faces().stop('other'); return window.__boxAt; });
    const early = s.filter((x) => x.ms < 350), mid = s.filter((x) => x.ms > 500 && x.ms < 4_900);
    check(early.length > 0 && early.every((x) => !x.pill && !x.box), `${lang}: under 0.4 s nothing (${early.length} looks)`);
    check(mid.length > 50 && mid.every((x) => x.pill === words && !x.box), `${lang}: 0.4–5 s only the pill „${words}“ (${[...new Set(mid.map((x) => `${x.pill}|${x.box}`))].join(', ')})`);
    const firstPill = s.find((x) => x.pill)?.ms ?? -1;
    check(firstPill >= 350 && firstPill <= 650 && boxAt >= 4_950 && boxAt <= 5_500, `${lang}: the limits are the app's (pill at ${firstPill} ms, box at ${Math.round(boxAt)} ms)`);
    await p.waitForTimeout(300);

    // 4. a map area the server cannot be reached for (offline, paused): a map too – the box at 1 s, no pill (the map
    // rule comes before PAUSE_MS in WaitForm.of)
    await p.evaluate(sampler);
    await p.evaluate(() => window.__wait.overlay().areas([{ id: 'paused-area', state: 'offline', progress: 0, message: 'offline' }]));
    await p.waitForFunction(() => !!document.getElementById('waitwin'), null, { timeout: 8_000 }).catch(() => {});
    await p.waitForTimeout(500);
    s = await p.evaluate(() => { clearInterval(window.__facesTimer); return window.__faces; });
    await p.evaluate(() => window.__wait.overlay().areas([]));
    const pBox = s.find((x) => x.box)?.ms ?? -1;
    check(s.filter((x) => x.ms < 950).every((x) => !x.pill && !x.box), `${lang}: paused – up to 1 s nothing`);
    check(s.every((x) => !x.pill), `${lang}: paused – no pill`);
    check(pBox >= 950 && pBox <= 1_500, `${lang}: paused – the box at 1 s (at ${pBox} ms)`);
    // 5. a map sent to the background („OK“): the app's MapBackground sign top right on the map – green
    // and turning while it loads, then with a ✓ „Karte geladen“ once there, nothing over the search card or a note (Chriss,
    // captain 2026-12-04); a note that says it already: no sign; a tap while it loads brings the window back
    await p.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
    const sign = () => p.evaluate(() => { const e = document.getElementById('bgsign'); if (!e) return null; const r = e.getBoundingClientRect(), m = document.getElementById('map').getBoundingClientRect();
      const hit = [...document.querySelectorAll('#topbar, #mapnotes > *')].filter((x) => x.offsetParent !== null).map((x) => x.getBoundingClientRect())
        .some((b) => b.width && r.left < b.right && r.right > b.left && r.top < b.bottom && r.bottom > b.top);
      return { text: e.textContent, cls: e.className, turning: !!e.querySelector('.sp'), right: Math.round(m.right - r.right), top: Math.round(r.top - m.top), hit, n: document.querySelectorAll('.bgsign').length }; });
    await p.evaluate(() => window.__areas.onBackground('building\nready', false));
    let g = await sign();
    check(!!g && g.text === `${mapsWord(lang, 'maps_sign_loading')} …` && /green/.test(g.cls) && g.turning, `${lang}: background map – its loading words, green, turning (${JSON.stringify(g)})`);
    check(!!g && g.right >= 0 && g.right <= 16 && !g.hit && g.n === 1, `${lang}: the sign stands top right on the map, over nothing, only one (${JSON.stringify(g)})`);
    if (shots) await p.screenshot({ path: path.join(shots, `bgsign-${lang}.png`) });
    await p.evaluate(() => window.__areas.onBackground('ready\nready', false));
    g = await sign();
    check(!!g && g.text === (lang === 'de' ? 'Karte geladen' : 'Map loaded') && /green/.test(g.cls) && !g.turning, `${lang}: there – „Karte geladen“, green (${JSON.stringify(g)})`);
    // on the test planner its „Test“ sign stands in the same corner: never one over the other (Chriss 2026-12-27)
    // (a wide window: the tool bar leaves the corner free there)
    if (vp.width > 700) await p.setViewportSize({ width: 1900, height: 900 });
    await p.waitForTimeout(500);
    const apart = await p.evaluate(() => {
      document.querySelectorAll('.testpill').forEach((x) => { x.hidden = false; });
      window.__areas.onBackground('ready\nready', false);
      const a = document.getElementById('bgsign').getBoundingClientRect();
      const over = [...document.querySelectorAll('.testpill')].filter((x) => x.offsetParent !== null).map((x) => x.getBoundingClientRect())
        .some((b) => b.width && a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top);
      document.querySelectorAll('.testpill').forEach((x) => { x.hidden = true; });
      return !over; });
    await p.setViewportSize(vp);
    await p.waitForTimeout(500);
    await p.evaluate(() => { window.__areas.onBackground('building', false); window.__areas.onBackground('ready', false); }); // the moved map asked its own areas
    check(apart, `${lang}: the sign and the „Test“ sign stand apart`);
    // green 10 s, then grey until the map is touched (F-PLAN-33, the app's MapBackgroundState.touched): it stayed for good
    // in the planner (Chriss 2026-12-27); a press on the sign itself is a press on the map under it
    const press = async (x, y) => { await p.mouse.move(x, y); await p.mouse.down(); await p.mouse.up(); await p.waitForTimeout(200); };
    const onMap = await p.evaluate(() => { const r = document.getElementById('map').getBoundingClientRect(); return [r.right - 40, r.top + r.height / 2]; });
    await press(...onMap);
    check(/green/.test((await sign())?.cls ?? ''), `${lang}: while green a touch leaves it`);
    await p.waitForFunction(() => /grey/.test(document.getElementById('bgsign')?.className ?? ''), null, { timeout: 15_000 }).catch(() => {});
    check(/grey/.test((await sign())?.cls ?? ''), `${lang}: grey after its ten seconds, without a touch it stays`);
    const at = await p.evaluate(() => { const r = document.getElementById('bgsign').getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; });
    await press(...at);
    check(await sign() === null, `${lang}: grey – a press on it or the map takes it away`);
    await p.waitForTimeout(700); // the twice-a-second look must not bring it back
    check(await sign() === null, `${lang}: … and it stays away`);
    await p.evaluate(() => window.__areas.onBackground('failed', true));
    check(await sign() === null, `${lang}: the map's note says the failure – no sign beside it`);
    await p.evaluate(() => window.__areas.onBackground('', false));
    check(await sign() === null, `${lang}: nothing in the background – no sign`);
    await p.waitForFunction(() => !document.getElementById('waitwin'), null, { timeout: 10_000 }).catch(() => {});
    await ctx.close();

    // 6. a click beside the route: its spot is measured on the paths (1.2 s here), its point set, the route run (1.5 s more):
    // one pill from the click to the route, never gone and back (Chriss 2026-12-29)
    const c = await browser.newContext({ viewport: vp, deviceScaleFactor: 1, locale: lang === 'de' ? 'de-DE' : 'en-US' });
    const h = await c.newPage();
    await h.goto(url + `index.html?lang=${lang}#p=${LINK}`);
    await h.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__wait?.ready() && document.querySelector('#summary .big') && document.body.dataset.planning !== '1'
      && !document.getElementById('waitwin') && !window.__wait.overlay().active, null, { timeout: 240_000 });
    await h.evaluate(() => {
      const e = window.__engine, call = e.call.bind(e), plan = e.plan.bind(e), ms = (n) => new Promise((r) => setTimeout(r, n));
      e.call = async (fn, ...a) => { if (fn !== 'holdOnMap') return call(fn, ...a); await ms(1200); return JSON.stringify({ action: 'ADD', index: window.__state.points.length, why: 'test' }); };
      e.plan = async (...a) => { await ms(1500); const r = await plan(...a); window.__routedAt = window.__faces.at(-1).ms; return r; };
    });
    // a question goes before every pill (F-PLAN-32): the first visit's „load maps?“ is answered with its first button (close)
    await h.waitForSelector('#msgcards .msgcard button', { timeout: 30_000 }).then((b) => b.click(), () => {});
    await h.waitForFunction(() => !document.querySelector('#msgcards .msgcard, dialog[open]') && !window.__wait.overlay().active, null, { timeout: 60_000 }).catch(() => {});
    const n0 = await h.evaluate(() => window.__state.points.length);
    // the map at rest first: a click on a map still drawing waits for it (main.ts settledPoint) before any wait begins
    const rest = await h.evaluate(() => new Promise((done) => { const m = window.__map; setTimeout(() => done(false), 60_000); m.once('idle', () => done(true)); m.triggerRepaint(); }));
    await h.evaluate(sampler);
    // measured in the page: from the click's own time stamp to the first frame with the pill (or the box)
    await h.evaluate(() => { const m = window.__map, c0 = m.getCenter(), at = { lng: c0.lng + 0.01, lat: c0.lat + 0.01 };
      const click = new MouseEvent('click'), seen = (id) => { const e = document.getElementById(id); return !!e && !e.hidden && e.getClientRects().length > 0; };
      const frame = () => { if (seen('waitpill') || seen('waitwin')) window.__firstSign = Math.round(performance.now() - click.timeStamp); else requestAnimationFrame(frame); };
      requestAnimationFrame(frame);
      m.fire('click', { lngLat: at, point: m.project(at), originalEvent: click }); });
    await h.waitForFunction((n) => window.__state.points.length === n + 1 && document.body.dataset.planning === '1', n0, { timeout: 15_000 }).catch(() => {});
    await h.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 60_000 }).catch(() => {});
    // the new point's own map may still load after the route: its window is no part of this
    const { looks, routedAt, first } = await h.evaluate(() => { clearInterval(window.__facesTimer);
      return { looks: window.__faces.map((x) => ({ ms: x.ms, sign: x.box ? 'box' : x.pill ? 'pill' : 'nothing' })), routedAt: window.__routedAt ?? -1, first: window.__firstSign ?? -1 }; });
    const n1 = await h.evaluate(() => window.__state.points.length);
    const from = looks.findIndex((x) => x.sign !== 'nothing');
    const wait = from < 0 ? [] : looks.slice(from).filter((x) => x.ms < routedAt);
    check(n1 === n0 + 1 && wait.length > 0 && first >= 350 && first <= 1_400 && routedAt >= 2_600 && wait.every((x) => x.sign !== 'nothing'),
      `${lang}: a click beside the route – one sign from the click to the route (first sign ${first} ms after the click, map ${rest ? 'at rest' : 'not at rest'}; ${looks.filter((x, k) => !k || looks[k - 1].sign !== x.sign).map((x) => `${x.ms} ${x.sign}`).join(', ')}; the route at ${routedAt}; points ${n0} → ${n1})`);
    await c.close();
  }
} finally {
  await browser.close();
  server.close();
}
if (fails.length) { console.log(`\n${fails.length} FAILED`); process.exit(1); }
console.log('\nwaitfaces-smoke: all ok');
