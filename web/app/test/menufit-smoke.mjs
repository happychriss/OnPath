// A point's menu is always whole in the free map (owner 2026-11-26: on a wide screen a stop's menu opened just above the
// big profile and „Löschen“ lay under it): a route point right above the profile, one right under the top bar and one at
// the map's left edge – each menu inside the map between the top bar and the profile, nothing of it covered.
// Usage: node test/menufit-smoke.mjs [segmentsDir]
import fs from 'node:fs';
import path from 'node:path';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

// Meraner Höhenweg, Hike T3, 12 points (legcache-smoke)
const CODE = 'AQUDDPiLugSE8YcBogbZH94K8yedLO898Q7VHK0ZuUWwL99M6GK6N7AHsFyWPLJgDOyUAauSAdlUAAABEU1lcmFuZXIgSMO2aGVud2VnAhEAR2FzdGhvZiBIb2NobXV0aAIKAUxlaXRlcmFsbQINAkhvY2hnYW5naGF1cwILA0dpZ2dlbGJlcmcCCgRIb2NoZm9yY2gCCwVVbnRlcnN0ZWxsAg4GS2F0aGFyaW5hYmVyZwIHB0Vpc2hvZgIRCFN0ZXR0aW5lciBIw7x0dGUCCQlQZmVsZGVycwIGClVsZmFzAhELR2FzdGhvZiBIb2NobXV0aA';
const segments = segmentsDir(process.argv[2]);
if (!fs.existsSync(path.join(segments, 'E10_N45.rd5'))) { console.log(`skip: no E10_N45.rd5 in ${segments}`); process.exit(0); }
const { server, url, browser, check, fails, errors } = await start({ segments });
const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, locale: 'de-DE' });
page.on('pageerror', (e) => errors.push(String(e)));
await gotoLink(page, url + 'index.html?lang=de&waitMs=0#p=' + CODE);
await page.waitForFunction(() => window.__engine?.lastPlanStats && document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 180_000 });
// the big profile opens after the route's render: waited for (up to 30 s), not looked at after a fixed 1.5 s
await page.waitForSelector('#bigProfile', { state: 'visible', timeout: 30_000 }).catch(() => {});
check(await page.locator('#bigProfile').isVisible(), 'the big profile is open (wide screen)');
// the first visit without a detailed map asks „Karten laden?“ over the map (a FRAGE until answered, wanted since 3368b3ab9):
// answered with „Schließen“ – this smoke checks the point's menu, not the first visit (captain 2026-12-10)
const welcome = page.locator('#msgcards .msgbtn', { hasText: 'Schließen' });
await welcome.first().waitFor({ state: 'visible', timeout: 15_000 }).catch(() => {}); // expected: no question on a host with maps
if (await welcome.count()) await welcome.first().click();
await page.waitForFunction(() => !document.querySelector('#msgcards .msgbtn'), null, { timeout: 10_000 }).catch(() => {});

/** Moves the map so plan point [i] sits at screen [x, y] (page pixels), clicks it and measures its menu. */
async function menuAt(i, x, y) {
  await page.keyboard.press('Escape');
  await page.evaluate(([i, x, y]) => {
    const m = window.__map, r = m.getCanvas().getBoundingClientRect(), pin = document.querySelectorAll('.pin')[i].getBoundingClientRect();
    m.panBy([pin.left + pin.width / 2 - x, pin.top + pin.height / 2 - y], { duration: 0 });
    void r;
  }, [i, x, y]);
  await page.waitForTimeout(400);
  await page.locator('.pin').nth(i).click();
  await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
  // a pan to make room (200 ms): waited until the map stands (CI run 49572111851 read it moving: 4 px into the profile)
  await page.waitForTimeout(100);
  await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
  await page.waitForTimeout(100);
  return page.evaluate(() => {
    const box = (s) => { const b = document.querySelector(s)?.getBoundingClientRect(); return b && b.height > 0 ? { top: b.top, bottom: b.bottom, left: b.left, right: b.right } : null; };
    return { menu: box('.holdpopup .maplibregl-popup-content'), profile: box('#bigProfile'), bar: box('#topbar'), stage: box('#stage'), sheet: box('#sheet') };
  });
}
const inside = (b, what) => {
  const m = b.menu, lo = b.profile ? b.profile.top : b.stage.bottom, hi = b.bar ? b.bar.bottom : b.stage.top;
  const sheetRight = b.sheet ? b.sheet.right : b.stage.left;
  check(!!m && m.bottom <= lo + 1 && m.top >= hi - 1 && m.left >= Math.max(b.stage.left, 0) - 1 && m.right <= b.stage.right + 1,
    `${what}: the menu ${m && Math.round(m.top)}–${m && Math.round(m.bottom)} lies between the top bar (${Math.round(hi)}) and the profile (${Math.round(lo)})`);
  // never under the side panel (CI run 49597815385: a menu centred on a point just right of a short panel, its first row covered)
  const under = !!m && !!b.sheet && m.left < sheetRight - 1 && m.top < b.sheet.bottom && m.bottom > b.sheet.top;
  check(!!m && !under, `${what}: the menu ${m && Math.round(m.left)}–${m && Math.round(m.right)} is not under the side panel (its edge ${Math.round(sheetRight)})`);
};
const geo = await page.evaluate(() => ({ prof: document.getElementById('bigProfile').getBoundingClientRect().top,
  bar: document.getElementById('topbar').getBoundingClientRect().bottom, sheet: document.getElementById('sheet').getBoundingClientRect().right }));
const midX = Math.round((geo.sheet + 1440) / 2);
inside(await menuAt(5, midX, geo.prof - 40), 'a stop just above the profile');
for (const d of [80, 120, 160, 200]) inside(await menuAt(5, midX, geo.prof - d), `a stop ${d} px above the profile`);
inside(await menuAt(5, midX, geo.bar + 30), 'a stop just under the top bar');
inside(await menuAt(5, midX, Math.round((geo.bar + geo.prof) / 2)), 'a stop in the middle');
inside(await menuAt(5, Math.round(geo.sheet + 40), Math.round((geo.bar + geo.prof) / 2)), 'a stop just right of the side panel');

// a low window (laptop, owner's screenshot): neither below nor above the point has room for the whole menu – the map
// moves so it fits
await page.setViewportSize({ width: 1440, height: 700 });
// the layout of the low window follows the page's next frames (software GL under load: seconds each): waited for the
// profile inside the 700 px (polled up to 60 s), not read after a fixed 800 ms
await page.waitForFunction(() => innerHeight === 700 && document.getElementById('bigProfile').getBoundingClientRect().bottom <= 701, null, { timeout: 60_000 }).catch(() => {});
const low = await page.evaluate(() => ({ prof: document.getElementById('bigProfile').getBoundingClientRect().top,
  bar: document.getElementById('topbar').getBoundingClientRect().bottom }));
inside(await menuAt(5, midX, Math.round((low.bar + low.prof) / 2)), `a low window (${Math.round(low.prof - low.bar)} px of map): a stop in the middle`);

// a small phone, the sheet half up: the strip of map is lower than the menu – every row still shows and takes its tap, none
// lies under the search (Chriss 2026-12-25: nothing on the map covers a menu)
await page.keyboard.press('Escape');
await page.setViewportSize({ width: 360, height: 640 });
await page.waitForFunction(() => innerWidth === 360 && !document.getElementById('bigProfile').getBoundingClientRect().height, null, { timeout: 60_000 }).catch(() => {});
await page.locator('.pin').nth(5).dispatchEvent('click');
await page.waitForSelector('.holdpopup .pointmenu', { timeout: 10_000 });
await page.waitForTimeout(300);
await page.waitForFunction(() => !window.__map.isMoving(), null, { timeout: 10_000 }).catch(() => {});
const covered = await page.$$eval('.holdpopup .menuhead, .holdpopup .pointmenu button', (rows) => rows.filter((b) => {
  const r = b.getBoundingClientRect(), at = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  return !at?.closest('.holdpopup');
}).map((b) => b.textContent.trim()));
check(covered.length === 0, `a small phone: no row of the menu is covered (${covered.join(' · ') || 'none'})`);

await browser.close(); server.close();
if (errors.length) { console.log('errors:', errors); fails.push('page errors'); }
process.exit(fails.length ? 1 : 0);
