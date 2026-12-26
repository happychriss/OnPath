// Search with the app's code: offline hits from the map cell in view (POIs, base-map places and peaks, trail names),
// a pick opens the found place's pin with its hold menu (the app's 6714ad6f – above the pin, else a card at the bottom) and
// adding a found place as a named, pinned stop.
// Online (Photon) only when ONLINE=1 (CI has network; the result is checked loosely).
// First the story of 2026-12-23 (Chriss, „Meran“ from Hilden): Photon refuses, the town still comes first – from the town
// list, then from the stand-in (its recorded answers) on „Search online again“ or Enter. No request leaves the machine.
// SHOTS=<dir> keeps its pictures.
// Usage: node test/search-smoke.mjs [segmentsDir] [mapStoreDir] [screenshot.png]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { segmentsDir, cellStoreDir, start, finish } from './harness.mjs';
import { waitUntil } from './waittrue.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segments = segmentsDir(process.argv[2]);
const dataDir = cellStoreDir(process.argv[3]);
const shot = process.argv[4] ?? path.join(here, '../../engine/build/search.png');
const proxy = process.env.ONLINE === '1' && process.env.HTTPS_PROXY ? { server: process.env.HTTPS_PROXY, bypass: '127.0.0.1,localhost' } : undefined;
const { server, url, browser, check, fails, errors } = await start({ segments, dataDir, launchOptions: { proxy } });
{
  // the airport of Sal (Chriss 2026-12-25), as the stand-in answers it
  const airport = JSON.stringify([{ osm_type: 'way', osm_id: 400064318, category: 'aeroway', type: 'aerodrome', addresstype: 'aeroway', lat: '16.7414', lon: '-22.9494', name: 'Aeroporto Internacional Amílcar Cabral',
    address: { road: 'Rua 5 de Março', town: 'Espargos', postcode: '4110', country: 'Cabo Verde', country_code: 'cv' }, namedetails: { name: 'Aeroporto Internacional Amílcar Cabral' } }]);
  const recorded = (q) => q.startsWith('Aeroporto') ? airport : fs.readFileSync(path.join(here, `../../../app/src/test/resources/nominatim/${q.toLowerCase()}-hilden.json`), 'utf8');
  const down = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE', deviceScaleFactor: process.env.SHOTS ? 2 : 1 });
  const asked = { nominatim: 0, towns: 0 };
  down.on('request', (r) => { if (r.url().includes('/search/towns.bin')) asked.towns++; });
  let slow = 0; // ms until Photon's failure
  await down.route('https://photon.komoot.io/**', async (r) => { if (slow) await new Promise((ok) => setTimeout(ok, slow)); await r.abort('connectionrefused').catch(() => {}); });
  await down.route('https://nominatim.openstreetmap.org/**', (r) => { asked.nominatim++;
    return r.fulfill({ status: 200, contentType: 'application/json', headers: { 'access-control-allow-origin': '*' }, body: recorded(new URL(r.request().url()).searchParams.get('q')) }); });
  const p = await down.newPage();
  await p.goto(url + 'index.html?at=6.93,51.16,12.5', { waitUntil: 'domcontentloaded', timeout: 60_000 });
  await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
  check(asked.towns === 0, 'the page starts without the town list');
  const rows = () => p.evaluate(() => [...document.querySelectorAll('#results .hit')].map((h) => h.innerText.replace(/\s+/g, ' ')));
  const picture = async (n) => { if (process.env.SHOTS) await p.screenshot({ path: path.join(process.env.SHOTS, `planner-search-${n}.png`), clip: { x: 0, y: 0, width: 640, height: Math.min(520, p.viewportSize().height) } }); };
  // the stand-in names every town in the page's language: „Merano“ is answered as „Meran“
  for (const [query, shown, way] of [['Meran', 'Meran', 'click'], ['Merano', 'Meran', 'Enter'], ['Bozen', 'Bozen', 'click']]) {
    const before = asked.nominatim;
    await p.fill('#q', ''); await p.fill('#q', query);
    await p.waitForSelector('.searchagain', { timeout: 20_000 });
    const list = await rows();
    check(list[0]?.startsWith(`● ${shown} `) && /Italien/.test(list[0]) && !/online/.test(list[0]), `Photon down, ${query}: the town first, from the town list („${list[0]}“)`);
    check(asked.nominatim === before, `${query}: typing never asks the stand-in`);
    await picture(`${query}-1-down`);
    if (way === 'click') await p.click('.searchagain'); else await p.press('#q', 'Enter');
    await p.waitForFunction(() => /online/.test(document.querySelector('#results .hit')?.textContent ?? ''), null, { timeout: 20_000 }).catch(() => {});
    const after = await rows();
    check(after[0]?.startsWith(`● ${shown} `) && /online/.test(after[0]) && after.filter((r) => r.startsWith(`● ${shown} `)).length === 1,
      `${query}, ${way}: the stand-in's town first and once (${JSON.stringify(after.slice(0, 4))})`);
    check(asked.nominatim === before + 1 && !(await p.$('.searchagain')), `${query}: one request, the row „search online again“ gone`);
    await picture(`${query}-2-answered`);
  }
  // more hits than fit: the row comes fixed at the list's lower edge, seen without scrolling; no hit moves; the last hit scrolls free of it
  {
    slow = 2000;
    await p.setViewportSize({ width: 1280, height: 480 }); // a low window: the list is longer than its box, whatever the map adds
    await p.fill('#q', ''); await p.fill('#q', 'Neustadt');
    await p.waitForFunction(() => /Neustadt/.test(document.querySelector('#results .hit')?.textContent ?? ''), null, { timeout: 20_000 });
    await p.evaluate(() => { document.getElementById('results').scrollTop = 40; });
    const look = () => p.evaluate(() => {
      const box = document.getElementById('results'), r = (e) => e?.getBoundingClientRect(), row = r(box.querySelector('.searchagain')), hits = [...box.querySelectorAll('.hit')].map(r);
      return { top: box.scrollTop, more: box.scrollHeight - box.clientHeight, hits: hits.map((h) => Math.round(h.top)), last: hits.at(-1)?.bottom, row: row && { top: row.top, bottom: row.bottom }, end: r(box).bottom };
    });
    const before = await look();
    check(!before.row, 'Neustadt: Photon still asked, no row yet');
    await p.waitForSelector('.searchagain', { timeout: 20_000 });
    const after = await look();
    check(after.more > 40 && Math.abs(after.row.bottom - after.end) <= 1, `a long list: the row at its lower edge without scrolling (${JSON.stringify(after)})`);
    check(JSON.stringify(after.hits) === JSON.stringify(before.hits), `the row's coming moves no hit (${before.hits} → ${after.hits})`);
    await picture('Neustadt-row');
    await p.evaluate(() => { document.getElementById('results').scrollTop = 9999; });
    const end = await look();
    check(end.last <= end.row.top && Math.abs(end.row.bottom - end.end) <= 1, `scrolled to the end: the last hit stands free above the row (${JSON.stringify(end)})`);
    slow = 0; await p.setViewportSize({ width: 1280, height: 800 });
  }
  check(asked.towns === 1, `the town list fetched once (${asked.towns})`);
  // a pasted address is a submitted search: the stand-in answers without a click, every word (the country too) fits; once
  // picked, the place is found while typing, without any service – and not after „Löschen“ (Chriss 2026-12-25)
  {
    const before = asked.nominatim, title = 'Aeroporto Internacional Amílcar Cabral', FOUND = '#results .hit:not(.compact)';
    await p.dispatchEvent('#q', 'paste'); await p.fill('#q', `${title}, Espargos 4110, Kap Verde`);
    await p.waitForSelector(`${FOUND}:has-text("${title}")`, { timeout: 20_000 }).catch(() => {});
    check((await rows())[0]?.includes(title) && asked.nominatim === before + 1 && !(await p.$('.searchagain')), `pasted: found with one request, no click (${(await rows())[0]})`);
    await p.click(FOUND);
    await p.waitForFunction(() => /Aeroporto/.test(localStorage.getItem('onpath.searchRecent') ?? ''), null, { timeout: 20_000 });
    await p.reload({ waitUntil: 'domcontentloaded' });
    await p.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
    await p.fill('#q', 'amilc');
    await p.waitForSelector(FOUND, { timeout: 20_000 }).catch(() => {});
    const again = await rows();
    check(again[0]?.includes(title) && !/online/.test(again[0]) && asked.nominatim === before + 1, `picked once: found again while typing (${again[0]})`);
    await picture('picked-again');
    await p.fill('#q', ''); await p.click('#results .clearrecent');
    await p.fill('#q', 'amilcar cabral'); // („amilc“ alone is one letter from the map's „Milchbar“)
    await p.waitForSelector('.searchagain.first', { timeout: 20_000 }).catch(() => {});
    check(await p.$('.searchagain.first') && (await rows()).length === 0, `cleared: not found any more, „search online again“ on top (${JSON.stringify(await rows())})`);
  }
  await down.close();
}
const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, ignoreHTTPSErrors: true });
// offline: Photon answers only „München“ – its real answer of 2026-11-19 (the city, stations, pubs, hospitals,
// streets: fixtures/photon-muenchen.json), a little late, so the chip „Orte“ is clicked while it is on its way
const MUC = fs.readFileSync(path.join(here, 'fixtures/photon-muenchen.json'), 'utf8');
if (process.env.ONLINE !== '1') await ctx.route('https://photon.komoot.io/**', async (r) => {
  if (!/q=M%C3%BCnchen&/.test(r.request().url())) return r.abort();
  await new Promise((ok) => setTimeout(ok, 800));
  await r.fulfill({ status: 200, contentType: 'application/json', headers: { 'access-control-allow-origin': '*', 'cache-control': 'no-store' }, body: MUC }).catch(() => {});
});
const page = await ctx.newPage();
page.on('pageerror', (e) => errors.push(String(e)));
page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); if (process.env.DEBUG && /\[(search|map)\]/.test(m.text())) console.log('  page:', m.text()); });

await page.goto(url + 'index.html', { waitUntil: 'domcontentloaded', timeout: 60_000 }); // the engine's ready state is waited for next – not every tile's load
await page.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 60_000 });
const titles = async () => page.$$eval('#results .hit b', (b) => b.map((x) => x.textContent));
// the list shown may still be an older one – the focus's "Type a name" hint or the last word's rows – while this word's
// search runs (the first one indexes the map areas, > 1 s on a slow machine): wait until the engine answered THIS text
await page.evaluate(() => {
  const engine = window.__engine, search = engine.search.bind(engine);
  // window.__searchDelay (ms): a slow engine answer (a busy worker, a map area still being indexed) – the chip must show anyway
  engine.search = async (text, ...rest) => {
    const hits = await search(text, ...rest);
    if (window.__searchDelay) await new Promise((ok) => setTimeout(ok, window.__searchDelay));
    window.__searched = text; return hits;
  };
});
const searchFor = async (t) => {
  await page.fill('#q', t);
  await page.waitForFunction((t) => window.__searched === t && (document.querySelector('#results .hit') || document.querySelector('#results .pad')), t, { timeout: 60_000 });
  await page.waitForTimeout(700);
  return titles();
};

const t0 = Date.now();
// the map areas in view are found a moment after the engine is ready (cells.ts): the first search may come too early
let hits = await searchFor('Vellau');
for (let i = 0; i < 5 && !hits.length; i++) { await page.waitForTimeout(1500); await page.fill('#q', ''); hits = await searchFor('Vellau'); }
console.log('Vellau →', hits.slice(0, 5), `${Date.now() - t0} ms incl. indexing`);
check(hits.some((h) => /Vellau/.test(h)), 'a place from the base map (Vellau)');
hits = await searchFor('Ifinger');
console.log('Ifinger →', hits.slice(0, 5));
check(hits.some((h) => /Ifinger/.test(h)), 'a peak (Ifinger)');
hits = await searchFor('hutte');
console.log('hutte →', hits.slice(0, 5));
check(hits.some((h) => /Hütte/.test(h)), 'accents stripped like the app (hutte → Hütte)');
hits = await searchFor('Waalweg');
console.log('Waalweg →', hits.slice(0, 5));
check(hits.length > 0, 'trail names (Waalweg)');

// the chips filter like the app's (SearchKinds.Category): „Orte“ = places, streets, addresses only – clicked while the
// online answer for the text without the chip is on its way, and with the full list on screen (owner's bug 2026-11-19:
// „München“ + „Orte“ still showed everything); unpicked → every kind again
if (process.env.ONLINE !== '1') {
  const kinds = () => page.$$eval('#results .hit', (b) => b.map((x) => x.dataset.kind));
  await page.fill('#q', '');
  const asked = page.waitForRequest((r) => r.url().startsWith('https://photon.komoot.io/'), { timeout: 30_000 });
  await page.fill('#q', 'München');
  await asked; // Photon asked for the text without the chip, its answer still on the way
  await page.waitForTimeout(100);
  const places = async (when) => {
    await page.click('#results .searchchips .chip[data-cat="PLACES"]');
    await page.waitForTimeout(2500); // every answer in
    const k = await kinds();
    console.log(`München + Orte (${when}) →`, await titles(), k);
    check(await page.locator('#results .searchchips .chip.on[data-cat="PLACES"]').count() === 1, `„Places“ chip is on (${when})`);
    check(k.length > 0 && k.every((x) => ['place', 'street', 'address'].includes(x)), `München + „Places“ ${when}: only places / streets / addresses (${k.join(', ')})`);
  };
  await places('while the answer without the chip is on its way');
  await page.click('#results .searchchips .chip[data-cat="PLACES"]');
  await page.waitForTimeout(2500);
  const k = await kinds();
  console.log('München, chip off →', await titles(), k);
  check(k.includes('train') && k.includes('place') && k.length >= 8, `the chip unpicked: every kind again (${k.join(', ')})`);
  // a slow engine answer (3 s) – no „dead chip“: within 100 ms of the tap the chip is on and only place / street /
  // address rows show; unpicked, within 100 ms every row shows again
  await page.evaluate(() => { window.__searchDelay = 3000; });
  const tap = () => page.evaluate(async () => {
    const sel = '#results .searchchips .chip[data-cat="PLACES"]';
    document.querySelector(sel).click();
    await new Promise((ok) => setTimeout(ok, 100));
    const chip = document.querySelector(sel), rows = [...document.querySelectorAll('#results .hit')];
    return { on: chip.classList.contains('on') && chip.getAttribute('aria-pressed') === 'true',
      busy: document.querySelector('#results').getAttribute('aria-busy') === 'true', all: rows.length,
      shown: rows.filter((r) => r.offsetParent !== null).map((r) => r.dataset.kind) };
  });
  let now = await tap();
  console.log('slow engine, „Places“ tapped, 100 ms later →', now);
  check(now.on && now.busy, `a slow engine: the chip is on at once, the list busy (on ${now.on}, busy ${now.busy})`);
  check(now.shown.length > 0 && now.shown.every((x) => ['place', 'street', 'address'].includes(x)) && now.all > now.shown.length,
    `a slow engine: within 100 ms only places / streets / addresses show (${now.shown.join(', ')} of ${now.all})`);
  now = await tap();
  console.log('slow engine, „Places“ unpicked, 100 ms later →', now);
  check(!now.on && now.shown.length === now.all && now.shown.includes('train'), `a slow engine: unpicked, every row shows again at once (${now.shown.join(', ')})`);
  await page.evaluate(() => { window.__searchDelay = 0; });
  await page.waitForTimeout(6000); // the delayed answer (3 s), then Photon (350 ms + 0.8 s)
  const answered = await page.evaluate(() => ({ busy: document.querySelector('#results').getAttribute('aria-busy') === 'true',
    kinds: [...document.querySelectorAll('#results .hit')].map((r) => r.dataset.kind), hidden: [...document.querySelectorAll('#results .hit')].filter((r) => r.offsetParent === null).length }));
  console.log('slow engine answered →', answered);
  check(!answered.busy && answered.hidden === 0 && answered.kinds.includes('train'), `the engine's answer replaces the list: not busy, every kind, nothing hidden (${answered.kinds.join(', ')})`);
  await places('with the full list on screen');
  await page.click('#results .searchchips .chip[data-cat="PLACES"]');
  await page.fill('#q', '');
}

// pick → the pin and, once the map is there, the pin's own hold menu opens by itself (app 6714ad6f, owner 2026-11-13
// "A mit Ausweich B"): the very rows a hold gives, in the same order (PinMenuItems), „Abbrechen“ last (Chriss 2026-12-24);
// above the pin when it fits, else under it, else the same rows as a card at the bottom. No "Set as start" card any more.
const menuRows = () => page.$$eval('.holdpopup.pinmenu .pointmenu button, #placecard.pinmenucard .pointmenu button',
  (b) => b.map((x) => x.querySelector('.txt > span')?.textContent?.trim() ?? ''));
const pinMenuOpen = () => page.waitForSelector('.holdpopup.pinmenu .pointmenu, #placecard.pinmenucard .pointmenu', { timeout: 30_000 });
const pickFirst = async (q) => { await searchFor(q); await page.click('#results .hit'); await pinMenuOpen(); await page.waitForTimeout(400); };
const box = (sel) => page.evaluate((s) => { const r = document.querySelector(s)?.getBoundingClientRect(); return r ? { x: r.x, y: r.y, w: r.width, h: r.height } : null; }, sel);
// every frame until the menu is there: does the name chip show on the way?
await page.evaluate(() => { window.__chipFrames = 0; const look = () => {
  if (document.querySelector('.pinchip')?.checkVisibility()) window.__chipFrames++;
  if (!document.querySelector('.pinmenu, .pinmenucard')) requestAnimationFrame(look); }; look(); });
await pickFirst('Vellau');
const chipFrames = await page.evaluate(() => window.__chipFrames);
const CANCEL = await page.evaluate(() => window.__t('common_cancel'));
let rows = await menuRows();
console.log('empty plan, menu:', rows.join(' · '));
check(rows.join('|') === `Set as start|Set as destination|Suggest round trips|Add to favorites|Google Maps|${CANCEL}`, `empty plan: the pin's menu opens by itself with the hold's rows + Cancel, no „Set as home“ (Zuhause off, owner 2026-11-19) (${rows.join(' · ')})`);
check(await page.locator('#placecard #cadd, #placecard #cstart, .pinchip .pinadd').count() === 0, 'no old place card / "Hierhin" button');
// one menu at a time (Chriss 2026-12-25): a click-menu left open when a place is looked for goes, as on the phone
{
  const m = await page.locator('#map').boundingBox(), beside = () => page.mouse.click(m.x + m.width - 120, m.y + m.height - 160);
  await beside(); // closes the place's menu, its pin and chip stay
  await page.waitForTimeout(500); // two clicks, no double click
  if (await page.locator('.holdpopup').count() === 0) await beside(); // the map's own menu
}
await page.waitForSelector('.holdpopup:not(.pinmenu)', { timeout: 30_000 });
await page.click('.pinchip');
await pinMenuOpen();
check(await page.locator('.holdpopup').count() === 1, 'the chip opens the place\'s menu in place of the map\'s, never beside it');
const pinBox = await box('.candidate'), menuBox = await box('.holdpopup.pinmenu');
check(!!menuBox && menuBox.y + menuBox.h <= pinBox.y + 2, `wide map: the menu above the pin (menu bottom ${menuBox && Math.round(menuBox.y + menuBox.h)}, pin top ${Math.round(pinBox.y)})`);
check(chipFrames === 0 && await page.locator('.pinchip').isHidden(), `the name chip shows neither on the flight (${chipFrames} frames) nor while the menu is open (the menu has the name on top)`);
await page.click('.holdpopup.pinmenu button:has-text("Set as start")');
await page.waitForFunction(() => document.querySelectorAll('.pin').length === 1, null, { timeout: 10_000 });
check(await page.locator('.candidate').count() === 0 && await page.locator('.holdpopup.pinmenu').count() === 0, 'Set as start: the place is the start, pin and menu gone');
await pickFirst('Ifinger');
rows = await menuRows();
check(rows.join('|') === `Set as destination|Add to favorites|Google Maps|${CANCEL}`, `only a start: "Set as destination", Google, Cancel (${rows.join(' · ')})`);
await page.waitForTimeout(800); // stays off: the results list stays closed – the online search would have answered by now (owner 2026-10-28: the list came back)
check(await page.isHidden('#results'), 'the results list stays closed while the menu is shown');
// a click elsewhere closes the menu; the pin and its chip "Name ›" stay, the chip opens the same menu again
{ const m = await page.locator('#map').boundingBox(); await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(m.x + m.width - 120, m.y + m.height - 160); }
await page.waitForTimeout(300); // stays off: the menu stays closed, pin and chip stay
check(await page.locator('.holdpopup.pinmenu').count() === 0 && await page.isVisible('.candidate') && await page.isVisible('.pinchip'),
  'a click elsewhere: the menu closes, pin and name chip stay');
check(/Ifinger.*›?/.test(await page.textContent('.pinchip')) && await page.locator('.pinchip button, .pinchip .pinmore').count() === 0, 'the chip is the name only');
await page.click('.pinchip');
await pinMenuOpen();
check((await menuRows())[0] === 'Set as destination', 'the chip opens the pin\'s menu again');
await page.click('.holdpopup.pinmenu button:has-text("Set as destination")');
check(await page.locator('.holdpopup.pinmenu').count() === 0, 'the menu closes after its action');
await page.waitForFunction(() => document.querySelector('#summary .big'), null, { timeout: 120_000 });
const pts = await page.textContent('#points');
console.log('points:', pts.replace(/\s+/g, ' '));
check(/Vellau/.test(pts) && /Ifinger/.test(pts), 'found places are named stops in the Points list');
check((await page.evaluate(() => location.hash)).length > 10, 'plan with pinned, named places in the link');
check(/Vellau/.test(pts.split(/Ifinger/)[0] ?? ''), 'the second place became the destination (after the start)');
// a start and a destination: a third place gets „Einfügen“ / „Neues Ziel“ (the app's PlaceAddMenu, owner 2026-11-15 /
// 2026-11-17: the matching one, one line each, nothing under „⋯ Mehr“), then Google, Cancel last
const strongRows = (sel) => page.$$eval(sel, (b) => b.filter((x) => x.classList.contains('strong')).map((x) => x.querySelector('.txt > span')?.textContent?.trim() ?? ''));
const oneLine = (sel) => page.$$eval(sel, (b) => b.every((x) => x.querySelectorAll('.txt > span').length === 1));
const PIN_BUTTONS = '.holdpopup.pinmenu .pointmenu button, #placecard.pinmenucard .pointmenu button';
await pickFirst('Meran');
rows = await menuRows();
console.log('third place:', rows.join(' · '), '– tinted:', await strongRows(PIN_BUTTONS));
// while planning (owner 2026-11-17): only the matching row in a clear case – Meran lies beside the leg, „Insert“ alone –
// both only when near equal (the likelier first and tinted)
const addRows = rows.slice(0, rows.indexOf('Add to favorites'));
check(['Set as stop', 'Set as destination', 'Set as stop|Set as destination', 'Set as destination|Set as stop'].includes(addRows.join('|'))
  && rows.slice(addRows.length).join('|') === `Add to favorites|Google Maps|${CANCEL}`,
  `two points: the matching add row ("Set as stop" / "Set as destination", both when near equal, the likelier first), Google, Cancel last, no More (${rows.join(' · ')})`);
check((await strongRows(PIN_BUTTONS)).join('|') === (addRows.length === 2 ? addRows[0] : '') && await oneLine(PIN_BUTTONS),
  `one add row untinted, two: the likelier first and the only one tinted; every row one line (${(await strongRows(PIN_BUTTONS)).join()})`);
check(!rows.some((r) => /Add as a stop|Make it the destination|Add as new destination|^More$/.test(r)), 'none of the old words');
await page.keyboard.press('Escape');
check(await page.locator('.holdpopup.pinmenu').count() === 0 && await page.locator('.candidate').count() === 0, 'Escape is Cancel: menu and pin gone');
// software GL (SwiftShader) can lag the page by many seconds on a busy machine; the screenshot waits for it within its
// own 30 s – the map's frames drawn so far are finished first (a 1-pixel read waits for them)
await page.evaluate(() => { const gl = window.__map.getCanvas().getContext('webgl2'); gl?.readPixels(0, 0, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(4)); });
await page.screenshot({ path: shot });
// B: a map too low for the menu above or under the pin – the same rows as a card at the bottom, name on top; the pin
// stays visible above it
await page.setViewportSize({ width: 1280, height: 430 });
await page.waitForTimeout(500);
await pickFirst('Meran');
const cardRows = await menuRows();
const cardBox = await box('#placecard.pinmenucard'), pinB = await box('.candidate');
console.log('low map:', cardRows.join(' · '), cardBox, pinB);
check(await page.isVisible('#placecard.pinmenucard') && await page.locator('.holdpopup.pinmenu').count() === 0 && cardRows.join('|') === rows.join('|'),
  `low map: the same rows as a card at the bottom (${cardRows.join(' · ')})`);
const overlap = cardBox && pinB && pinB.x < cardBox.x + cardBox.w && pinB.x + pinB.w > cardBox.x && pinB.y < cardBox.y + cardBox.h && pinB.y + pinB.h > cardBox.y;
check(!!cardBox && !!pinB && !overlap && pinB.y >= 0 && pinB.y + pinB.h <= 430, 'the pin stays visible, never under the card');
// Cancel: the pin goes, the plan and the map stay as they are; „Show whole route“ brings the plan back
const planLink = () => page.evaluate(() => location.hash);
const view = () => page.evaluate(() => { const c = window.__map.getCenter(); return [c.lng, c.lat, window.__map.getZoom()].map((n) => n.toFixed(5)).join(); });
const planInView = () => page.evaluate(() => !window.__map.isMoving() && window.__state.points.every(([la, lo]) => window.__map.getBounds().contains([lo, la])));
await waitUntil(() => page.evaluate(() => !window.__map.isMoving()));
const planBefore = await planLink(), viewBefore = await view();
await page.click(`#placecard.pinmenucard button:has-text("${CANCEL}")`);
check(await page.isHidden('#placecard') && await page.locator('.candidate').count() === 0, 'Cancel: card, pin and chip gone');
await page.waitForTimeout(1500); // stays off: no move of the map
check(await view() === viewBefore && await planLink() === planBefore, `Cancel: the plan as it was, the map where it was (${viewBefore} → ${await view()})`);
await page.click('#fitRoute');
await waitUntil(planInView);
await page.setViewportSize({ width: 1280, height: 800 });
await page.waitForTimeout(500);
// Save proposes a name like the app (RouteNamer: the places the stops came from)
await page.click('#menuSavePlan');
// the dialog opens with the date name; the place proposal replaces it when it arrives (5 s at most)
await page.waitForFunction(() => document.getElementById('saveTitle')?.value?.includes('→'), null, { timeout: 30_000 }).catch(() => {});
const proposed = await page.inputValue('#saveTitle');
console.log('proposed name:', proposed);
// in English the whole local name of the bilingual village (docs/i18n.md „Place names“)
check(proposed === 'Vellau - Velloi → Ifinger Hütte', 'Save proposes the two places by their local names (RouteNamer)');
await page.click('#saveCancel');

// A POI in view, away from the markers (a marker opens its own menu) and from an open menu or card (a click there is the menu's;
// the found place's menu with the kept-place rows is a card at the bottom where the big profile leaves too little room;
// the big profile itself lies over the map).
const findPoi = (skip = []) => page.waitForFunction((skip) => {
  const map = window.__map;
  if (!map.loaded() || map.isMoving()) return null;
  const layers = map.getStyle().layers.filter((l) => l.id.startsWith('poi-') && !l.id.endsWith('-name')).map((l) => l.id);
  const c = map.getCanvas(), w = c.clientWidth, h = c.clientHeight;
  const pins = [...document.querySelectorAll('.pin, .candidate')].map((e) => e.getBoundingClientRect()), cr = c.getBoundingClientRect();
  const menus = [...document.querySelectorAll('.maplibregl-popup, .pinchip, #placecard:not([hidden]), #bigProfile:not([hidden])')].map((e) => e.getBoundingClientRect());
  const fs = map.queryRenderedFeatures([[w * 0.35, h * 0.1], [w * 0.95, h * 0.9]], { layers }).filter((f) => {
    if (f.geometry.type !== 'Point' || !f.properties?.kind || f.properties.kind === 'bus' || !f.properties.name || skip.includes(String(f.properties.name))) return false;
    const p = map.project(f.geometry.coordinates), x = cr.x + p.x, y = cr.y + p.y;
    // its point in the box too: on a slow machine the rendered features can still hold the last placement's symbols, whose
    // point is far off this view (throttled: „Meran“ at -1282,1286 – the click went beside the page)
    if (p.x < w * 0.35 || p.x > w * 0.95 || p.y < h * 0.1 || p.y > h * 0.9) return false;
    return pins.every((r) => Math.hypot(x - (r.x + r.width / 2), y - (r.y + r.height / 2)) > 70)
      && menus.every((r) => x < r.left - 30 || x > r.right + 30 || y < r.top - 30 || y > r.bottom + 30);
  });
  if (!fs.length) return null;
  const p = map.project(fs[0].geometry.coordinates);
  return { name: String(fs[0].properties.name), x: p.x, y: p.y };
}, skip, { timeout: 60_000, polling: 500 }).then((h) => h.jsonValue());
const menuHead = () => page.textContent('.holdpopup:not(.pinmenu) .menuhead').catch(() => '');

// A click on a POI with the found place's menu open shows the POI at once – its menu in place of the closed one, no
// second click (the app ba904656, owner 2026-11-15 on a hike: a tap on a POI works everywhere)
// the big profile closed: with the kept-place rows the found place's menu is a card at the bottom otherwise, and the few
// POIs in view lie under it or the profile
if (await page.isVisible('#bigProfile .bpclose')) await page.click('#bigProfile .bpclose');
await pickFirst('Ifinger');
const poiOpen = await findPoi();
{ const mb = await page.locator('#map canvas').first().boundingBox(); await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(mb.x + poiOpen.x, mb.y + poiOpen.y); }
await page.waitForSelector('.holdpopup:not(.pinmenu) .pointmenu', { timeout: 15_000 }).catch(() => {});
check(await page.locator('.holdpopup.pinmenu').count() === 0 && (await menuHead()).includes(poiOpen.name),
  `a click on a POI with the found place's menu open: that menu closes, the POI's menu opens at once (${poiOpen.name})`);
await page.keyboard.press('Escape');
await page.waitForTimeout(300);
// A click on a POI right after the map moved: MapLibre's symbol placement (what the POI lookup reads) still has the old
// screen positions until its next placement – the click found nothing (flaky above, 1 in 3: the search's move for the
// menu ended just before the click). Made sure here: the map jumps and the click comes in the same task, before any frame.
{
  const moved = await findPoi();
  const r = await page.evaluate((p) => {
    const map = window.__map, c = map.getCanvas(), cr = c.getBoundingClientRect();
    const at = map.unproject([p.x, p.y]);
    map.panBy([0, -60], { animate: false });
    const q = map.project(at), x = cr.x + q.x, y = cr.y + q.y;
    const o = { bubbles: true, cancelable: true, clientX: x, clientY: y, button: 0, view: window };
    c.dispatchEvent(new MouseEvent('mousedown', { ...o, buttons: 1 }));
    c.dispatchEvent(new MouseEvent('mouseup', o));
    c.dispatchEvent(new MouseEvent('click', o));
    return { x: Math.round(q.x), y: Math.round(q.y) };
  }, moved);
  await page.waitForSelector('.holdpopup:not(.pinmenu) .pointmenu', { timeout: 15_000 }).catch(() => {});
  check((await menuHead()).includes(moved.name), `a click on a POI right after the map moved opens its menu (${moved.name} at ${r.x},${r.y})`);
  await page.keyboard.press('Escape');
  await page.evaluate(() => window.__map.panBy([0, 60], { animate: false }));
  await page.waitForTimeout(300);
}

// A POI's menu → „Neues Ziel“ / "New destination" (the app 0.17.10, PlaceAddMenu.keepsOldGoal, owner 2026-11-14 „beim
// Planen anhängen, unterwegs ersetzen“): the planner has no tours – it always appends, the old goal stays as stop 2 and
// the place becomes the destination. While planning (owner 2026-11-17, the hold's rule on the paths): only the matching
// row in a clear case (untinted – nothing to choose between), both only when near equal, the cheaper first and tinted.
const rowNames = () => page.$$eval('#points li .txt > span:first-child', (s) => s.map((x) => x.textContent));
const before = await rowNames();
const mapBox = await page.locator('#map canvas').first().boundingBox();
const POI_BUTTONS = '.holdpopup:not(.pinmenu) .pointmenu button';
// a POI whose menu offers „New destination“ (one where only „Insert“ fits is skipped – the next one in view)
let poi = null, poiRows = [], tinted = [];
for (const tried = []; tried.length < 6;) {
  const p = await findPoi(tried);
  await page.waitForFunction(() => !document.querySelector('.waitveil') && window.__map?.areTilesLoaded() !== false, null, { timeout: 60_000 }).catch(() => {}); await page.mouse.click(mapBox.x + p.x, mapBox.y + p.y);
  await page.waitForSelector('.pointmenu', { timeout: 15_000 });
  const rows = await page.$$eval(POI_BUTTONS, (b) => b.map((x) => x.querySelector('.txt > span')?.textContent?.trim() ?? ''));
  const strong = await strongRows(POI_BUTTONS), one = await oneLine(POI_BUTTONS);
  const add = rows.slice(0, rows.indexOf('Add to favorites'));
  console.log('POI menu:', p.name, '–', rows.join(' · '), '– tinted:', strong);
  check(['Set as stop', 'Set as destination', 'Set as stop|Set as destination', 'Set as destination|Set as stop'].includes(add.join('|'))
    && rows.slice(add.length).join('|') === 'Add to favorites|Google Maps'
    && strong.join('|') === (add.length === 2 ? add[0] : '') && one,
    `a POI's menu: one add row in a clear case (untinted), both when near equal (the cheaper first and tinted), Google, no More (${rows.join(' · ')})`);
  if (add.includes('Set as destination')) { poi = p; poiRows = rows; tinted = strong; break; }
  tried.push(p.name);
  await page.keyboard.press('Escape');
  await page.waitForTimeout(300);
}
check(!!poi, `a POI whose menu offers "New destination" found (${poi?.name})`);
console.log('POI for a new destination:', poi, poiRows.join(' · '), tinted);
await page.locator('.pointmenu button', { hasText: 'Set as destination' }).first().click();
await page.waitForFunction(() => document.querySelectorAll('#points li').length === 3, null, { timeout: 15_000 }).catch(() => {});
const after = await rowNames();
console.log('after "New destination":', before, '→', after);
check(after.length === 3 && after[0] === before[0] && after[1] === before[1] && after[2] !== before[1],
  `"New destination" appends: the old goal is stop 2, the place the destination (${after.join(' → ')})`);

// A click on a POI that is now the goal (its marker sits on it) shows the POI's details – the point menu's head names it
// with its kind (· elevation), as its own menu would (the app ba904656: a tap on a POI that is a route point shows it;
// the planner's click is the app's hold, so the point menu with the POI's details)
await page.waitForFunction((n) => [...document.querySelectorAll('.pin')].some((e) => e.title.includes(n)), poi.name, { timeout: 15_000 }).catch(() => {});
await page.waitForTimeout(500);
await page.evaluate((n) => [...document.querySelectorAll('.pin')].find((e) => e.title.includes(n))?.click(), poi.name);
await page.waitForSelector('.holdpopup .menuhead .poidetails', { timeout: 15_000 }).catch(() => {});
const goalHead = await menuHead(), details = await page.textContent('.holdpopup .menuhead .poidetails').catch(() => '');
const goalRows = await page.$$eval(POI_BUTTONS, (b) => b.map((x) => x.querySelector('.txt > span')?.textContent?.trim() ?? ''));
console.log('goal on a POI:', goalHead, '|', goalRows.join(' · '));
check(goalHead.includes(poi.name) && !!details?.trim() && goalRows.includes('Delete'),
  `a click on a POI that is the goal: its point menu shows the POI (${poi.name}: ${details})`);
await page.keyboard.press('Escape');

// the density limit for city POIs (app b71b1df9, owner 2026-11-13): in Köln (a dense cell of the store) restaurants /
// cafés / bars / snack bars / shops beyond 24 per map tile carry "dz" = 17 and are drawn only from z17 (the style's
// `zoom >= dz`); huts, toilets, bus stops … never
if (await page.evaluate(() => fetch('/data/cells/f2/10/531/342/current.json').then((r) => r.ok, () => false))) {
  await page.evaluate(() => window.__map.jumpTo({ center: [6.9583, 50.9413], zoom: 15.5 }));
  await page.waitForFunction(() => (window.__map.getSource('pois')?.serialize().data.features ?? []).some((f) => f.geometry.coordinates[0] > 6.9 && f.geometry.coordinates[0] < 7),
    null, { timeout: 60_000 }).catch(() => {});
  await page.waitForFunction(() => window.__map.loaded() && !window.__map.isMoving(), null, { timeout: 60_000 }).catch(() => {});
  await page.waitForTimeout(800);
  const LIMITED = ['restaurant', 'cafe', 'bar', 'fast_food', 'shop'];
  const shown = () => page.evaluate((lim) => {
    const m = window.__map, layers = m.getStyle().layers.filter((l) => l.id.startsWith('poi-') && !l.id.endsWith('-name')).map((l) => l.id);
    const f = m.queryRenderedFeatures({ layers }).filter((x) => lim.includes(x.properties.kind));
    return { n: f.length, late: f.filter((x) => Number(x.properties.dz ?? 0) > m.getZoom()).length, dz17: f.filter((x) => x.properties.dz === 17).length };
  }, LIMITED);
  const data = await page.evaluate((lim) => { const f = window.__map.getSource('pois').serialize().data.features;
    return { limited: f.filter((x) => lim.includes(x.properties?.kind)).length, dz: f.filter((x) => x.properties?.dz != null).length,
      otherDz: f.filter((x) => x.properties?.dz != null && !lim.includes(x.properties?.kind)).length }; }, LIMITED);
  let z15 = await shown();
  for (let i = 0; i < 20 && !z15.n; i++) { await page.waitForTimeout(500); z15 = await shown(); } // the symbols placed a moment after the tiles
  await page.evaluate(() => window.__map.jumpTo({ zoom: 17.2 }));
  await page.waitForFunction(() => window.__map.loaded() && !window.__map.isMoving(), null, { timeout: 60_000 }).catch(() => {});
  await page.waitForTimeout(800);
  let z17 = await shown();
  for (let i = 0; i < 20 && !z17.dz17; i++) { await page.waitForTimeout(500); z17 = await shown(); }
  console.log('Köln POIs:', data, 'z15.5:', z15, 'z17.2:', z17);
  check(data.dz > 0 && data.otherDz === 0, `Köln: ${data.dz} of ${data.limited} restaurants / cafés / bars / snack bars / shops wait for z17, no other kind`);
  check(z15.n > 0 && z15.late === 0, `z15.5: ${z15.n} of them drawn, none held back for z17 among them`);
  check(z17.dz17 > 0, `z17: the held-back ones are drawn (${z17.dz17})`);
} else console.log('skip: no Köln cell in this store (the density check needs a dense city)');

// the region view at detail zoom (owner 2026-12-06 16:41): where no area is built but a region package is (7-67-45 holds
// Meran's surroundings), the package's map goes on above zoom 9, magnified and paler – never the empty overview there
{
  const t2lon = (x) => (x / 1024) * 360 - 180, t2lat = (y) => (Math.atan(Math.sinh(Math.PI * (1 - (2 * y) / 1024))) * 180) / Math.PI;
  const at = [t2lon(539.5), t2lat(362.5)]; // area 10-539-362: in package 7-67-45, no area built there
  await page.evaluate((c) => window.__map.jumpTo({ center: c, zoom: 11 }), at);
  await page.waitForFunction(() => window.__map.loaded() && !window.__map.isMoving(), null, { timeout: 60_000 }).catch(() => {});
  const got = await page.waitForFunction(() => { const ids = window.__map.getStyle().layers.filter((l) => l.id.endsWith('~region')).map((l) => l.id);
    const f = ids.length ? window.__map.queryRenderedFeatures({ layers: ids }) : [];
    return f.length ? { n: f.length, layers: [...new Set(f.map((x) => x.layer.id))].length } : null; }, null, { timeout: 30_000 })
    .then((h) => h.jsonValue(), () => ({ n: 0, layers: 0 }));
  check(got.n > 0 && got.layers >= 2, `zoom 11 where no area is built: the region view goes on (${got.n} features in ${got.layers} layers)`);
  const note = await page.evaluate(() => document.getElementById('mapnotes')?.innerText ?? '');
  check(!/Detailed maps:/.test(note), `the region view is no detailed map: no line says it is loaded ("${note.slice(0, 80)}")`);
}

if (process.env.ONLINE === '1') {
  hits = await searchFor('Innsbruck');
  await page.waitForTimeout(2500);
  hits = await titles();
  console.log('online Innsbruck →', hits.slice(0, 5));
  check(hits.some((h) => /Innsbruck/.test(h)), 'online result (Photon) mixed in');
}

await finish({ browser, server, fails, errors, ignore: /ERR_FAILED|net::|CORS policy/ });
