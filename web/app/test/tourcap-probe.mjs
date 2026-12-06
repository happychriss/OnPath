// Plan sync with folders (owner order A-017, docs/design/web-sync.md §14; what the page shows: §14.6) end to end: two
// browser contexts (A = desktop, L = laptop) and fake phones against the host's real mailbox code (web/host/src/sync.js)
// on a fake D1 (Node's SQLite). A fake phone is the app's own shared sync code (com.onpath.app.sync in the Wasm engine
// of a third, idle page) driven from Node with the real crypto: its hello says role 1, it writes routes, renames,
// deletes, the JOIN redirect (§5.1) and "Unpair?" (DELETE) – what the phone app does. Proves: the plan bar's Save is
// always "Save" (paired it also sends), dark while anything is to save, light ✓ "Saved" when all is saved; routes
// planned without a phone join the next paired phone as waiting (bold, Save dark, nothing sent until the click → 🖥 📱);
// unsaved edits survive a reload and are not sent; My routes is one plain list (🖥 / 📱, ⋮ Rename / Export GPX /
// Delete, the open route light green, the phone's "New" / "Changed" tags, no heading, no Save box); a conflict keeps "(copy)"; delete both ways;
// GPX goes with Save; a friend's PC (another phone's folder is not visible, Save not dark); the same phone again brings
// its folder back with unsaved changes; a second browser via JOIN (transitional mailbox deleted); unpair on the phone;
// mailbox full (507) → amber Save, nothing lost; the server holds nothing readable.
// Needs no map data (routing may fail, the plan's points are enough). Usage: node test/sync-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleSync, LIMITS } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';

const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1() };
const { server, url } = await serve({ dist: path.resolve(here, '../dist'), segments, sync: (r) => handleSync(r, env) });
const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const fails = [];
const check = (ok, what) => { console.log((ok ? 'ok   ' : 'FAIL ') + what); if (!ok) fails.push(what); };
const errors = [];

async function open(ctx, hash = '') {
  const page = await ctx.newPage();
  page.on('pageerror', (e) => errors.push(String(e)));
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto(url + 'index.html' + hash);
  await page.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
  await page.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
  return page;
}
/** Polls [fn] in the page until it is truthy (async predicates – waitForFunction does not wait for their promise). */
async function until(P, fn, arg = null, opts = {}) {
  const end = Date.now() + (opts.timeout ?? 30_000);
  while (Date.now() < end) { if (await P.evaluate(fn, arg).catch(() => false)) return true; await new Promise((r) => setTimeout(r, 250)); }
  return false;
}
const titles = (P, folder) => P.evaluate(async (f) => (await window.__sync.list(f ?? undefined)).map((x) => x.title).sort(), folder ?? null);
const syncNow = (P) => P.evaluate(() => window.__sync.syncNow());
const status = (P) => P.evaluate(() => ({ ...window.__sync.status }));
/** A plan bar entry: inline on a wide screen, behind Plan ▾ at phone width. */
const menu = async (P, id) => { if (await P.isVisible('#menuBtn')) await P.click('#menuBtn'); await P.click(id); };
/** The Phone window: Aufs Handy ▾ on a wide screen, Plan ▾ → Phone at phone width. */
// the Phone window: To phone ▾ (not paired) or the 📱 status itself (paired, owner 2026-11-06); phone width through Plan ▾
const phoneWin = async (P) => {
  if (await P.isVisible('#menuBtn')) { await P.click('#menuBtn'); await P.click(await P.isVisible('#menuPhone') ? '#menuPhone' : '#syncBadge'); }
  else await P.click(await P.isVisible('#phoneMore') ? '#phoneMore' : '#syncBadge');
};
/** "To phone" (the plan bar): its label (paired: the phone's name), the second line ("synced …"), title, dot. */
const entry = (P) => P.evaluate(() => { const b = document.getElementById('syncBadge'), d = b.querySelector('.syncdot'), sub = b.querySelector('.sub');
  const line = sub.hidden ? '' : sub.textContent;
  const l = b.querySelector('.lbl');
  return { label: l.textContent.trim(), shown: l.getClientRects().length > 0, sub: line, phone: b.classList.contains('paired') ? l.textContent.trim() : '', title: b.title, dot: !d.hidden, kind: d.dataset.kind,
    more: !!document.getElementById('phoneMore')?.getClientRects().length }; });
/** The header's Save (§14.6): its state (dark / done / empty / full), label, whether it is filled, and that no hint is beside it. */
const saveBtn = (P) => P.evaluate(() => { const b = document.getElementById('menuSavePlan');
  return { state: b.dataset.state, label: b.textContent.trim(), phone: !!b.querySelector('.savephone'), unsaved: b.classList.contains('unsaved'), filled: getComputedStyle(b).backgroundColor === 'rgb(51, 90, 133)',
    disabled: b.disabled, title: b.title, hint: !!document.getElementById('saveHint') || /Not saved on the phone/.test(document.getElementById('header').textContent) }; });
/** Pair from the Phone window: a new code each time; returns the code (the part after #pair=) and the check digits. */
async function showCode(P, other = false) {
  await phoneWin(P);
  await P.click(other ? 'dialog.phone #pairOther' : 'dialog.phone #pairPhone');
  await P.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 });
  const link = await P.inputValue('#pairLink');
  check(new URL(link).pathname === '/p/', `pairing links have their own path /p/ (owner 2026-11-28): ${link.slice(0, 50)}`);
  return { code: link.split('#pair=')[1], check: await P.textContent('#checkDigits') };
}
/** Save's name dialog (owner 2026-10-31: every Save asks): waits for it, types [name] (null = keep the proposal), Save. */
async function answerSave(P, name) {
  await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
  if (name != null) await P.fill('#saveTitle', name);
  await P.click('#saveOk');
}
/** Renames the open saved route: Save, the dialog shows its name, [name], Save (overwrite + rename). */
async function renameOpen(P, name) {
  await P.click('#menuSavePlan');
  await answerSave(P, name);
  await until(P, async (n) => (await window.__sync.list()).some((p) => p.title === n), name);
}
/** The shown (new) route saved as [name]: Save, the dialog, [name], Save (paired, that also sends). */
/** Save → the phone is done: a sync round ended after [sendMark] and nothing waits any more. Waiting for pending === 0
 *  alone passed too early – the page's status still showed the count from before the save (CI 2026-11-05). */
const sendMark = (P) => P.evaluate(() => { window.__sendMark = window.__sync.status.lastSync ?? 0; });
const sent = (P) => P.waitForFunction(() => (window.__sync.status.lastSync ?? 0) > window.__sendMark && window.__sync.status.pending === 0
  && !window.__sync.status.full, null, { timeout: 30_000 }).catch(async () => console.log('  (no send round seen after Save:', JSON.stringify(await P.evaluate(() => window.__sync.status)) + ')'));
async function saveAs(P, name) {
  const n = (await P.evaluate(async () => (await window.__sync.list()).length));
  await P.click('#menuSavePlan');
  await answerSave(P, name);
  await until(P, async (k) => (await window.__sync.list()).length > k, n);
}
/** New plan, waited for until the map is empty: it keeps the old plan as Recent first (async) – a link opened before its
 *  Clear came would be cleared again (sync-smoke 2026-11-17, openRoute timed out). */
const newPlan = async (P) => { await P.click('#newPlan'); await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 30_000 }); };
const openRoute = async (P, hash) => { await P.evaluate((h) => { location.hash = h; }, hash); await P.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 30_000 }); };
/** A row of My routes: where it lies (browser / phone / browser+phone, from the 🖥 📱 symbols), bold, the line below, open. */
// the saved row (under Saved – a row with an id; the plan on the map is its own Recent row, [liveRow])
const listRow = (P, name) => P.evaluate((n) => { const li = [...document.querySelectorAll('#planList li[data-id]:not([data-zuletzt])')].find((l) => l.querySelector('.name')?.textContent === n);
  if (!li) return null;
  const where = [...li.querySelectorAll('.where .w')].map((w) => (w.classList.contains('browser') ? 'browser' : 'phone') + ':' + w.getAttribute('aria-label')).join(' ');
  return { where, bold: Number(getComputedStyle(li.querySelector('.name')).fontWeight) >= 700, sub: [...li.querySelectorAll('.actline > span')].map((s) => s.textContent.trim()).join(' '), kind: li.dataset.kind,
    current: li.classList.contains('current'), tag: li.querySelector('.tag')?.textContent ?? '', text: li.textContent.replace(/\s+/g, ' ').trim() }; }, name);
/** The plan on the map's row under Recent: its name and tags („In progress“, + „Saved“ when saved as it is), a Save on it. */
const liveRow = (P) => P.evaluate(() => { const li = document.querySelector('#planList li[data-live]');
  return li ? { name: li.querySelector('.name').textContent, tags: [...li.querySelectorAll('.tag')].map((t) => t.textContent),
    save: [...li.querySelectorAll('button')].some((b) => /^(Save|Speichern)$/.test(b.textContent.trim())) } : null; });
const HERE = 'browser:In this browser', PHONE = 'phone:On the phone', BOTH = HERE + ' ' + PHONE;
/** My routes → ⋮ of [name] → [item] (rename / export / del). */
async function rowMenu(P, name, item) {
  await P.click(`#planList li:has(.name:text-is("${name}")) .more`);
  await P.click(`#planList li:has(.name:text-is("${name}")) .rowmenu .${item}`);
}

// ---- the fake phone: the shared Kotlin in the engine of an idle page, HTTP straight to the host ----
const ctxP = await browser.newContext();
const enginePage = await open(ctxP);
const call = (fn, ...args) => enginePage.evaluate(([f, a]) => window.__sync.engine.call(f, ...a), [fn, args]);
const rnd = (n) => crypto.randomBytes(n).toString('base64url');
async function box(method, mailbox, token, { path: p = '', body, base, since } = {}, now = Date.now()) {
  const q = since != null ? `?since=${since}` : '';
  const r = await handleSync(new Request(`http://phone.test/sync/v1/${mailbox}${p}${q}`, { method, body,
    headers: { authorization: 'Bearer ' + token, 'user-agent': 'Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8)', ...(base != null ? { 'x-onpath-base': String(base) } : {}) } }), env, now);
  return { status: r.status, json: await r.json().catch(() => ({})) };
}
class Phone {
  constructor(name) { this.name = name; this.ledger = ''; this.pair = null; }
  async init() { this.device = await call('syncNewDevice', rnd(8)); return this; }
  async keys(pair = this.pair) { return JSON.parse(await call('syncKeys', pair)); }
  /** Not paired yet: scans a browser's code → that mailbox is the phone's (hello role 1, then its routes). */
  async pairDirect(code) { this.pair = code; this.ledger = await call('syncRebase', this.ledger, 0); this.ledger = await call('syncHelloAs', this.ledger, this.device, this.name, Date.now(), 1); await this.round(); }
  /** Already paired: scans another browser's code → one JOIN with its own code into that browser's fresh mailbox. */
  async redirect(code) {
    const k = await this.keys(code);
    await box('POST', k.mailbox, k.token);
    const [id, blob] = (await call('syncJoinBlob', code, this.device, this.pair, Date.now(), rnd(12))).split(' ');
    return (await box('PUT', k.mailbox, k.token, { path: '/' + id, body: Buffer.from(blob, 'base64url'), base: 0 })).status;
  }
  /**
   * One pass. A phone with kept places ([kept] = {home, favourites}, the app's SearchStore lines) does what the app's
   * PlanSyncPass does (web-sync.md §5.4): export before the round, import what the round changed after it.
   */
  async round() {
    if (!this.kept) return this.roundOnly();
    const seen = { home: this.kept.home, favourites: [...this.kept.favourites] };
    this.ledger = await call('syncPlacesExport', this.ledger, seen.home ?? '', seen.favourites.join('\n'), Date.now(), this.device, '');
    const before = this.ledger;
    const status = await this.roundOnly();
    const ids = await call('syncPlacesChanged', before, this.ledger);
    if (ids) this.kept = JSON.parse(await call('syncPlacesImport', this.ledger, ids, this.kept.home ?? '', this.kept.favourites.join('\n'),
      seen.home ?? '', seen.favourites.join('\n'), 1));
    return status;
  }
  /** The phone's ledger items of kind 5 (what the phone holds of the kept places): [{id, home, deleted, place}]. */
  async placeItems() { return JSON.parse(await call('syncPlaceItems', this.ledger)); }
  async roundOnly() {
    const k = await this.keys();
    for (let pass = 0; pass < 4; pass++) {
      const since = JSON.parse(await call('syncState', this.ledger)).since;
      let r = await box('GET', k.mailbox, k.token, { since });
      if (r.status === 404) { await box('POST', k.mailbox, k.token); r = await box('GET', k.mailbox, k.token, { since }); }
      if (r.status !== 200) return r.status;
      const out = await call('syncApply', this.ledger, this.pair, r.json.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n'), r.json.rev);
      this.ledger = out.slice(0, out.lastIndexOf('#bad '));
      let conflict = false;
      for (const line of (await call('syncOutbox', this.ledger, this.pair, rnd(12 * 64))).split('\n').filter(Boolean)) {
        const [id, base, blob, sent] = line.split(' ');
        const w = await box('PUT', k.mailbox, k.token, { path: '/' + id, body: Buffer.from(blob, 'base64url'), base });
        if (w.status === 409) { conflict = true; continue; }
        if (w.status !== 200) return w.status;
        this.ledger = await call('syncAcked', this.ledger, sent, w.json.rev);
      }
      if (!conflict) return 200;
    }
    return 200;
  }
  async list() { return JSON.parse(await call('syncList', this.ledger, this.device)); }
  async titles() { return (await this.list()).map((x) => x.title).sort(); }
  /** [routing] / [routingData] = sync fields 7 / 8 as the phone writes them (web-sync.md §5.2), '' = an older app. */
  async save(title, plan = CODE, routing = '', routingData = '') {
    const id = await call('syncNewId', rnd(16));
    this.ledger = await call('syncSave', this.ledger, id, plan, title, Date.now(), this.device, routing, routingData);
    return id;
  }
  async rename(id, title) { this.ledger = await call('syncRename', this.ledger, id, title, Date.now(), this.device); }
  async remove(id) { this.ledger = await call('syncDelete', this.ledger, id, Date.now(), this.device); }
  /** ☆ on the phone (the app's AppViewModel.setFavourite → SyncLedger.setFavourite, web-sync.md §5.3). */
  async star(id, on) { this.ledger = await call('syncSetFavourite', this.ledger, id, on ? 1 : 0, Date.now(), this.device); }
  idOf = async (title) => (await this.list()).find((x) => x.title === title)?.id;
  /** "Unpair?" on the phone: the mailbox ends for every browser. */
  async end() { const k = await this.keys(); return (await box('DELETE', k.mailbox, k.token)).status; }
}

const N = Number(process.env.N ?? 1);
const ctxM = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const M = await open(ctxM);
const pM = await new Phone('Pixel 8').init();
const pMc = await showCode(M);
await pM.pairDirect(pMc.code);
await M.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await M.click('#closePair').catch(() => {});
await until(M, async () => (await window.__sync.store.get('sendAfterPair')) == null);
// the old phone's folder with N tours (Pixel 7), as a browser had it before 2026-12-04
await M.evaluate(async ([code, dev, n]) => {
  const s = window.__sync, st = s.store, e = s.engine;
  let led = '';
  for (let k = 0; k < n; k++) led = await e.call('syncSaveRouted', led, await e.call('syncNewId', (Math.random().toString(36).slice(2) + Math.random().toString(36).slice(2) + 'AAAAAAAAAAAAAAAAAAAA').replace(/[^A-Za-z0-9]/g, 'A').slice(0, 22)), code, 'Alte Tour ' + k, Date.now() - 86_400_000 + k, dev);
  await st.set('fach:oldphone:ledger', led);
  const dir = JSON.parse(await st.get('folders'));
  dir.list.push({ key: 'oldphone', name: 'Pixel 7', mailbox: null, pairedAt: 1, seen: null });
  await st.set('folders', JSON.stringify(dir));
}, [CODE, (await new Phone('Pixel 7').init()).device, N]);
await M.reload();
await M.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
const st0 = await status(M);
console.log(`N=${N}: list ${(await M.evaluate(async () => (await window.__sync.list()).length))}, tours ${st0.tours}/${st0.maxTours}, joined ${JSON.stringify(st0.joined)}`);
// a new round trip, saved under a new name
const loop = await M.evaluate(() => window.__engine.encode({ points: [[46.6700, 11.1600], [46.6773, 11.1302], [46.6879, 11.1111], [46.6700, 11.1600]], activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null }));
await M.evaluate((c) => { location.hash = 'p=' + c; }, loop);
await M.waitForFunction(() => window.__state.points.length === 4, null, { timeout: 60_000 });
await M.waitForTimeout(2000);
await M.click('#menuSavePlan');
const dlg = await M.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 8_000 }).then(() => true, () => false);
if (dlg) { await M.fill('#saveTitle', 'Neue Rundtour'); await M.click('#saveOk'); }
await M.waitForTimeout(1500);
const after = await M.evaluate(async () => ({ inList: (await window.__sync.list()).some((p) => p.title === 'Neue Rundtour'), save: document.getElementById('menuSavePlan').dataset.state,
  note: [...document.querySelectorAll('#sheet .note, #status, .savednote, #saveHint, .msgcard')].map((e) => e.textContent.trim()).filter(Boolean).join(' | ').slice(0, 300),
  sheet: document.getElementById('sheet')?.innerText.replace(/\s+/g, ' ').slice(0, 300), st: { ...window.__sync.status, devices: undefined } }));
console.log('after Save: dialog ' + dlg + ' ' + JSON.stringify(after));
for (let r = 0; r < 12; r++) { await M.waitForTimeout(2500); await pM.round(); }
const pt = await pM.titles();
console.log(`phone after 12 rounds (30 s): ${pt.length} tours, has the new one: ${pt.includes('Neue Rundtour')}; browser pending ${(await status(M)).pending}`);
await browser.close(); server.close(); process.exit(0);
