// A plan emptied is a new plan (captain 2026-12-06 after donald's smoke on fb13da244, the app's PlanDocument.cutLink): a saved
// route opened, every point deleted in the Points list, a new plan clicked on the map and saved under a new name – the saved
// route stays as it was, the new one is a second route. Undo of the step that emptied the plan brings the link back, Redo cuts
// it again. Needs no map data (the plan's points are enough).
// Usage: node test/newplan-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { waitTrue } from './waittrue.mjs';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { gotoLink } from './replaceask.mjs';
import { segmentsDir, start } from './harness.mjs';

const A = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = segmentsDir(process.argv[2]);
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1() };
const { server, url, browser, check, fails, errors } = await start({ segments, sync: (r) => handleSync(r, env) });
try {
  const P = globalThis.__P = await (await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE' })).newPage();
  P.on('pageerror', (e) => errors.push(String(e)));
  await gotoLink(P, url + 'index.html#p=' + A);
  await P.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
  await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 60_000 });
  const list = () => P.evaluate(async () => (await window.__sync.list()).filter((p) => !p.deleted).map((p) => ({ id: p.id, title: p.title, plan: p.plan })));
  const save = async (name) => {
    const n = (await list()).length;
    await P.click('#menuSavePlan');
    await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
    await P.fill('#saveTitle', name); await P.click('#saveOk');
    await waitTrue(P, async ([k, nm]) => { const l = (await window.__sync.list()).filter((p) => !p.deleted); return l.length > k || l.some((p) => p.title === nm); }, [n, name], 30_000).catch(() => {});
    await P.waitForTimeout(300);
  };
  const savedId = () => P.evaluate(() => window.__state.savedId);
  await save('Plan A');
  const a = (await list()).find((p) => p.title === 'Plan A');
  check(!!a && (await savedId()) === a.id, `plan A saved and open (${JSON.stringify(await list())})`);
  // every point deleted in the Points list
  for (let k = 2; k > 0; k--) {
    await P.click('#points li:last-child .del');
    await P.waitForFunction((n) => window.__state.points.length === n - 1, k, { timeout: 10_000 });
  }
  check((await savedId()) === null, 'the plan emptied: no longer plan A');
  await P.click('#undo'); await P.waitForFunction(() => window.__state.points.length === 1, null, { timeout: 10_000 });
  check((await savedId()) === a.id, 'Undo of the step that emptied it: plan A again');
  await P.click('#redo'); await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 10_000 });
  check((await savedId()) === null, 'Redo: no longer plan A');
  // a new plan clicked on the map, saved under a new name
  const px = (lon, lat) => P.evaluate(([lo, la]) => { const r = window.__map.getCanvas().getBoundingClientRect(); const q = window.__map.project([lo, la]); return [r.left + q.x, r.top + q.y]; }, [lon, lat]);
  const c = await P.evaluate(() => window.__map.getCenter());
  let xy = await px(c.lng, c.lat); await P.mouse.click(xy[0], xy[1]);
  await P.waitForSelector('.pointmenu', { timeout: 10_000 }); await P.click('.pointmenu button:first-of-type');
  await P.waitForFunction(() => window.__state.points.length === 1, null, { timeout: 10_000 });
  xy = await px(c.lng + 0.01, c.lat + 0.006); await P.mouse.click(xy[0], xy[1]);
  await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 10_000 }).catch(() => {});
  if ((await P.evaluate(() => window.__state.points.length)) !== 2) { await P.waitForSelector('.pointmenu', { timeout: 5_000 }).catch(() => {}); await P.click('.pointmenu button:first-of-type').catch(() => {}); }
  await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 10_000 });
  await save('Plan B');
  const l = await list();
  const a2 = l.find((p) => p.id === a.id);
  check(!!a2 && a2.title === 'Plan A' && a2.plan === a.plan, `plan A unchanged (${JSON.stringify(a2)})`);
  check(l.filter((p) => p.title === 'Plan B').length === 1 && l.length === 2, `plan B a second route (${JSON.stringify(l.map((p) => p.title))})`);
  // Undo back to no point is an empty plan too (the app's long run, seed 399): plan B's points taken back one by one, a new plan
  // clicked and saved under a new name – plan B stays
  const b = (await list()).find((p) => p.title === 'Plan B');
  for (let k = 2; k > 0; k--) { await P.click('#undo'); await P.waitForFunction((n) => window.__state.points.length === n - 1, k, { timeout: 10_000 }); }
  check((await savedId()) === null, 'Undo to no point: no longer plan B');
  xy = await px(c.lng - 0.012, c.lat - 0.004); await P.mouse.click(xy[0], xy[1]);
  await P.waitForSelector('.pointmenu', { timeout: 10_000 });
  await P.click('.pointmenu button:first-of-type');
  await P.waitForFunction(() => window.__state.points.length === 1, null, { timeout: 10_000 });
  await P.waitForTimeout(600); // the click before must not count as a double click
  xy = await px(c.lng - 0.004, c.lat + 0.006); await P.mouse.click(xy[0], xy[1]);
  await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 10_000 }).catch(() => {});
  if ((await P.evaluate(() => window.__state.points.length)) !== 2) { await P.waitForSelector('.pointmenu', { timeout: 5_000 }).catch(() => {}); await P.click('.pointmenu button:first-of-type').catch(() => {}); }
  await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 10_000 });
  await save('Plan C');
  const l3 = await list();
  const b2 = l3.find((p) => p.id === b?.id);
  check(!!b2 && b2.title === 'Plan B' && b2.plan === b.plan, `after Undo to no point: plan B unchanged (${JSON.stringify(b2)})`);
  check(l3.length === 3 && l3.some((p) => p.title === 'Plan C'), `plan C a third route (${JSON.stringify(l3.map((p) => p.title))})`);
  check(errors.length === 0, `no page errors (${errors.join(' | ')})`);
} catch (e) {
  await globalThis.__P?.screenshot({ path: new URL('../../engine/build/', import.meta.url).pathname + 'newplan-fail.png' }).catch(() => {});
  console.log('DBG sheet', JSON.stringify(await globalThis.__P?.evaluate(() => { const r = (s) => document.querySelector(s)?.getBoundingClientRect(); return { sheet: r('#sheet'), menu: r('.pointmenu'), vw: innerWidth, vh: innerHeight }; }).catch(() => null)));
  check(false, 'smoke ran: ' + e);
} finally {
  await browser.close(); server.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
process.exit(fails.length ? 1 : 0);
