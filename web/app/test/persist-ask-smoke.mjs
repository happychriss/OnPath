// The browser's storage question (Firefox: „Daten im dauerhaften Speicher speichern?“) comes only on the first Save ever
// in this browser and only while the storage is not kept yet – never on opening (owner 2026-12-13). The page's
// navigator.storage is replaced by a counter, so the check runs in Chromium too (it answers persist() silently).
// Firefox runs as well when Playwright's Firefox is installed. Needs no map data (the plan's points are enough).
// Usage: node test/persist-ask-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { chromium, firefox } from '@playwright/test';
import { serve } from './serve.mjs';
import { waitTrue } from './waittrue.mjs';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { gotoLink } from './replaceask.mjs';
import { SEGMENTS } from './harness.mjs';

const A = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? SEGMENTS);
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1() };
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, sync: (r) => handleSync(r, env) });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };

/** Counts persist()/persisted() in sessionStorage (survives a reload); `kept` = what persisted() answers. */
const stub = (kept) => {
  const n = (k) => { const v = Number(sessionStorage.getItem(k) ?? 0) + 1; sessionStorage.setItem(k, String(v)); };
  const st = navigator.storage;
  Object.defineProperty(st, 'persist', { configurable: true, value: async () => { n('t.persist'); return false; } });
  Object.defineProperty(st, 'persisted', { configurable: true, value: async () => { n('t.persisted'); return kept; } });
};
const counts = (P) => P.evaluate(() => ({ persist: Number(sessionStorage.getItem('t.persist') ?? 0), persisted: Number(sessionStorage.getItem('t.persisted') ?? 0) }));

async function run(name, type, args) {
  let browser;
  try { browser = await type.launch(args ? { args } : {}); } catch (e) { console.log(`skip  ${name}: not installed (${String(e).split('\n')[0].slice(0, 80)})`); return; }
  const errors = [];
  const open = async (ctx) => {
    const P = await ctx.newPage();
    P.on('pageerror', (e) => errors.push(String(e)));
    await gotoLink(P, url + 'index.html#p=' + A);
    await P.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
    await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 60_000 });
    return P;
  };
  const save = async (P, title) => {
    const n = (await P.evaluate(async () => (await window.__sync.list()).filter((p) => !p.deleted).length));
    await P.click('#menuSavePlan');
    await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
    await P.fill('#saveTitle', title); await P.click('#saveOk');
    await waitTrue(P, async ([k]) => (await window.__sync.list()).filter((p) => !p.deleted).length > k, [n], 30_000).catch(() => {});
    await P.waitForTimeout(500);
  };
  try {
    // storage not kept yet
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE' });
    await ctx.addInitScript(stub, false);
    let P = await open(ctx);
    await P.waitForTimeout(3000); // stays off: no storage question on opening
    let c = await counts(P);
    check(c.persist === 0, `${name}: opening a link asks nothing (persist ${c.persist}×)`);
    await save(P, 'Plan A');
    c = await counts(P);
    check(c.persist === 1 && c.persisted >= 1, `${name}: first Save asks once, after persisted() (persist ${c.persist}×, persisted ${c.persisted}×)`);
    await save(P, 'Plan B');
    c = await counts(P);
    check(c.persist === 1, `${name}: second Save asks no more (persist ${c.persist}×)`);
    await P.reload(); await P.waitForFunction(() => document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
    await P.waitForFunction(() => window.__state.points.length >= 2, null, { timeout: 60_000 }).catch(() => {});
    await P.waitForTimeout(2000);
    await save(P, 'Plan C');
    c = await counts(P);
    check(c.persist === 1, `${name}: after a reload a Save asks no more (persist ${c.persist}×)`);
    await ctx.close();
    // storage already kept: never asked
    const ctx2 = await browser.newContext({ viewport: { width: 1280, height: 800 }, locale: 'de-DE' });
    await ctx2.addInitScript(stub, true);
    P = await open(ctx2);
    await save(P, 'Plan D');
    c = await counts(P);
    check(c.persist === 0 && c.persisted >= 1, `${name}: storage already kept → Save asks nothing (persist ${c.persist}×, persisted ${c.persisted}×)`);
    await ctx2.close();
    check(errors.length === 0, `${name}: no page errors ${errors.slice(0, 2).join(' | ')}`);
  } finally { await browser.close(); }
}

try {
  await run('chromium', chromium, ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader']);
  await run('firefox', firefox);
} finally { server.close(); }
if (fails.length) { console.log(`\n${fails.length} FAIL`); process.exit(1); }
console.log('\nall ok');
