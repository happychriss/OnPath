// Plan sync with folders (owner order A-017, docs/design/web-sync.md; what the page shows: §14.6) end to end: two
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
import { waitUntil } from './waittrue.mjs';
import { handleSync, LIMITS } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { replacing } from './replaceask.mjs';
import { segmentsDir, start, watchErrors } from './harness.mjs';

const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
// the page's own English words from their source (web/strings/values/strings_web.xml – the CI smoke job has the
// checkout and the built page, not the generated src/gen/texts.ts): a wording change stays in one place
const stringsXml = fs.readFileSync(path.resolve(here, '../../strings/values/strings_web.xml'), 'utf8');
const word = (k) => {
  const m = new RegExp(`<string name="${k}">([^<]*)</string>`).exec(stringsXml);
  if (!m) throw new Error(`strings_web.xml has no ${k}`);
  return m[1].replace(/\\'/g, "'").replace(/\\"/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&');
};
/** A plural of strings_web.xml ([q] = one / other), its %1$d not filled in. */
const plural = (k, q) => {
  const m = new RegExp(`<plurals name="${k}">[\\s\\S]*?<item quantity="${q}">([^<]*)</item>`).exec(stringsXml);
  if (!m) throw new Error(`strings_web.xml has no ${k} ${q}`);
  return m[1].replace(/\\'/g, "'").replace(/\\"/g, '"').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&'); // as word()
};
/** The pill's second line in any of its states (Chriss 2026-12-13, variant A): ✓ all there, „in about a minute“, „next time
 *  OnPath opens“, or saved here and not sent yet. */
const PILL = { test: (x) => x === word('web_pill_all_on_phone') || ['web_pill_soon', 'web_pill_next_open', 'web_sync_not_on_phone'].some((k) =>
  ['one', 'other'].some((q) => new RegExp('^' + plural(k, q).replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace('%1\\$d', '\\d+') + '$').test(x))) };
const segArg = segmentsDir(process.argv[2]);
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1() };
const { server, url, browser, check, fails, errors } = await start({ segments, sync: (r) => handleSync(r, env) });

async function open(ctx, hash = '') {
  const page = await ctx.newPage();
  watchErrors(page, errors);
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
// the Phone window: paired the 📱 status itself (owner 2026-11-06); phone width through Plan ▾ → Phone. Not paired on a wide
// screen „To phone“ has no ▾ any more (Chriss 2026-12-09): it opens the pairing at once (pairStart)
const phoneWin = async (P) => {
  if (await P.isVisible('#menuBtn')) { await P.click('#menuBtn'); await P.click(await P.isVisible('#menuPhone') ? '#menuPhone' : '#syncBadge'); }
  else await P.click('#syncBadge');
};
/** Pairing, not paired: the pairing dialog – straight from „To phone“ (wide), through the Phone window's „Pair phone“ (phone width). */
const pairStart = async (P) => {
  await phoneWin(P);
  if (await P.waitForSelector('dialog.phone[open] #pairPhone', { timeout: 3_000 }).then(() => true, () => false)) await P.click('dialog.phone #pairPhone');
};
/** "To phone" (the plan bar): its label (paired: the phone's name), the second line ("synced …"), title, dot. */
const entry = (P) => P.evaluate(() => { const b = document.getElementById('syncBadge'), d = b.querySelector('.syncdot'), sub = b.querySelector('.sub');
  const line = sub.hidden ? '' : sub.textContent;
  const l = b.querySelector('.lbl');
  return { label: l.textContent.trim(), shown: l.getClientRects().length > 0, sub: line, phone: b.classList.contains('paired') ? l.textContent.trim() : '', title: b.title, dot: !d.hidden, kind: d.dataset.kind,
    more: !!document.getElementById('phoneMore')?.getClientRects().length, mini: !!document.getElementById('syncNowMini')?.getClientRects().length }; });
/** The header's Save (§14.6): its state (dark / done / empty / full), label, whether it is filled, and that no hint is beside it. */
const saveBtn = (P) => P.evaluate(() => { const b = document.getElementById('menuSavePlan');
  return { state: b.dataset.state, label: b.textContent.trim(), phone: !!b.querySelector('.savephone'), unsaved: b.classList.contains('unsaved'), filled: getComputedStyle(b).backgroundColor === 'rgb(36, 95, 70)' /* the bar's green (Chriss 2026-12-10) */,
    disabled: b.disabled, title: b.title, hint: !!document.getElementById('saveHint') || /Not saved on the phone/.test(document.getElementById('header').textContent) }; });
/** Pair from the Phone window: a new code each time; returns the code (the part after #pair=) and the check digits. */
async function showCode(P, other = false) {
  if (other) { await phoneWin(P); await P.click('dialog.phone #pairOther'); } else await pairStart(P);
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
const newPlan = async (P) => { await replacing(P, () => P.click('#newPlan')); await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 30_000 }); };
const openRoute = async (P, hash) => { await replacing(P, () => P.evaluate((h) => { location.hash = h; }, hash)); await P.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 30_000 }); };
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
  async pairDirect(code) { this.pair = code; this.ledger = await call('syncRebase', this.ledger, 0); this.ledger = await call('syncHelloTours', this.ledger, this.device, this.name, Date.now(), 1, (await this.list()).length); await this.round(); } // its count as the app says it (field 14)
  /** Already paired: scans another browser's code → one JOIN with its own code into that browser's fresh mailbox. */
  async redirect(code) {
    const k = await this.keys(code);
    await box('POST', k.mailbox, k.token);
    const [id, blob] = (await call('syncJoinBlob', code, this.device, this.pair, Date.now(), rnd(12))).split(' ');
    return (await box('PUT', k.mailbox, k.token, { path: '/' + id, body: Buffer.from(blob, 'base64url'), base: 0 })).status;
  }
  /**
   * One pass. A phone with kept places ([kept] = {home, favourites}, the app's SearchStore lines) does what the app's
   * PlanSyncPass does (web-sync.md): export before the round, import what the round changed after it.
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
  /** [routing] / [routingData] = sync fields 7 / 8 as the phone writes them (web-sync.md), '' = an older app. */
  async save(title, plan = CODE, routing = '', routingData = '') {
    const id = await call('syncNewId', rnd(16));
    this.ledger = await call('syncSave', this.ledger, id, plan, title, Date.now(), this.device, routing, routingData);
    return id;
  }
  async rename(id, title) { this.ledger = await call('syncRename', this.ledger, id, title, Date.now(), this.device); }
  async remove(id) { this.ledger = await call('syncDelete', this.ledger, id, Date.now(), this.device); }
  /** ☆ on the phone (the app's AppViewModel.setFavourite → SyncLedger.setFavourite, web-sync.md). */
  async star(id, on) { this.ledger = await call('syncSetFavourite', this.ledger, id, on ? 1 : 0, Date.now(), this.device); }
  idOf = async (title) => (await this.list()).find((x) => x.title === title)?.id;
  /** "Unpair?" on the phone: the mailbox ends for every browser. */
  async end() { const k = await this.keys(); return (await box('DELETE', k.mailbox, k.token)).status; }
}
const phone = await new Phone('Pixel 8').init();

// ---- 1. a fresh browser, no phone: "Save" (dark for the new route, light ✓ once saved); two routes, 🖥 only ----
const ctxA = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const A = await open(ctxA, '#p=' + CODE);
await A.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 60_000 });
let e = await entry(A);
check(e.label === 'Connect phone' && !e.dot && e.sub === '' && e.title.startsWith('Connect your phone'), `not paired: "To phone" without dot and second line, its title says it pairs (${JSON.stringify(e)})`);
await A.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 30_000 }).catch(() => {});
let sb = await saveBtn(A);
check(sb.state === 'dark' && sb.filled && sb.label === 'Save' && !sb.hint, `not paired, a new route: "Save", dark (filled), no hint beside it (${JSON.stringify(sb)})`);
// Save as the app (2026-10-31, "Save always asks for the name"): the dialog proposes the plan link's title "Waalweg",
// fully selected; Cancel saves nothing; Save again shows the saved name and renames the same route; a copy is My routes
// → ⋮ → Save as copy
await A.click('#menuSavePlan');
await A.waitForSelector('dialog.savename[open] #saveTitle');
const rf = await A.evaluate(() => { const i = document.getElementById('saveTitle'); return { value: i.value, selected: i.selectionEnd - i.selectionStart === i.value.length }; });
check(rf.value === 'Waalweg' && rf.selected, `Save: the name dialog proposes the link's title, selected (${JSON.stringify(rf)})`);
await A.click('#saveCancel');
await A.waitForTimeout(300); // stays off: Cancel saves nothing
check((await titles(A)).length === 0, 'Cancel saves nothing');
await A.click('#menuSavePlan');
await answerSave(A, null);
await until(A, async () => (await window.__sync.list()).length === 1);
await A.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
sb = await saveBtn(A);
check(JSON.stringify(await titles(A)) === '["Waalweg"]' && sb.state === 'done' && !sb.filled && sb.label === 'Saved' && await A.locator('dialog[open]').count() === 0,
  `Save → "Waalweg"; light "✓ Saved" (${JSON.stringify(sb)})`);
await renameOpen(A, 'Altroute');
// the stored list has the new name before the page's line does (renderSaved reads the store after the save): wait for the
// line itself, not a fixed time (PR 54's sync run, 2026-12-10)
await A.waitForFunction(() => document.getElementById('savedLine')?.textContent.includes('Saved as Altroute'), null, { timeout: 10_000 }).catch(() => {});
const altro = { titles: await titles(A), line: (await A.textContent("#savedLine")).trim() };
check(JSON.stringify(altro.titles) === '["Altroute"]' && altro.line.includes('Saved as Altroute'), `Save with a new name renames the open route: "Altroute", one route (${JSON.stringify(altro)})`);
// a copy, then opened: the open route from then on
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
await rowMenu(A, 'Altroute', 'copy');
await A.waitForSelector('dialog.savename[open] #saveTitle');
check(await A.inputValue('#saveTitle') === 'Altroute (2)', 'My routes ⋮ → Save as copy proposes "Altroute (2)"');
await answerSave(A, 'Zweitroute');
await until(A, async () => (await window.__sync.list()).length === 2);
await A.waitForSelector('dialog.plans[open] #planList li[data-id]');
await replacing(A, () => A.click('#planList li:has(.name:text-is("Zweitroute")) .open'));
check(!(await A.locator('dialog.overview[open]').isVisible()), 'a row tap opens the plan at once – no overview in between (owner 2026-11-13)');
await A.waitForFunction(() => document.getElementById('savedLine')?.textContent?.includes('Saved as Zweitroute'), null, { timeout: 30_000 }).catch(() => {});
check((await status(A)).folder.key === 'none' && JSON.stringify(await titles(A)) === '["Altroute","Zweitroute"]', 'the copy "Zweitroute" is a second route, "Altroute" stays (No phone)');
check((await A.textContent('#savedLine')).includes('Saved as Zweitroute'), 'the copy opened: the open route');
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
let row = await listRow(A, 'Zweitroute');
let lv = await liveRow(A);
check(row?.where === HERE && !row.bold && !row.current && row.sub === 'Hike · T3' && lv == null,
  `not paired: a row shows 🖥 only, not bold, its activity line "Hike · T3" (the app's L1 row); the open saved one has no Entwurf row (Chriss 2026-12-03) (${JSON.stringify({ row, lv })})`);
const dialogText = await A.textContent('dialog.plans');
check(!/Your planned routes|Save current route|Saved as|Without phone|Remove routes/.test(dialogText) && await A.locator('dialog.plans .rename.iconbtn, dialog.plans h3').count() === 0,
  'My routes is one plain list: no heading line, no Save box, no folder lines, no ✎ / 🗑 in the row');
await A.click('#closePlans');

// ---- 2. pairing: the routes planned without a phone join its folder and go up to it at once – no Save needed
// (owner field 2026-11-12: "erst Speichern drücken ist keine gute Idee") ----
const hw = await phone.save('Handweg');
const p1 = await showCode(A);
check(/^[A-Za-z0-9_-]{44}$/.test(p1.code) && /^\d{3} \d{3}$/.test(p1.check), 'Pair phone: a new 44-character code and six check digits');
await sendMark(A);
await phone.pairDirect(p1.code);
await A.waitForFunction(() => document.getElementById('pairBody')?.textContent?.includes('Connected to Pixel 8'), null, { timeout: 30_000 }).catch(() => {});
check((await A.textContent('#pairBody')).includes('Connected to Pixel 8'), 'the browser says "Connected to Pixel 8" (the phone\'s hello, role 1)');
check((await A.textContent('#pairBody')).includes('What you save in the browser comes to your phone – everything is kept there.') && (await A.textContent('#closePair')) === 'OK',
  'after pairing: the app\'s sentence (sync_paired_plan) with OK');
await A.click('#closePair');
let st = await status(A);
check(st.paired && st.folder.key === phone.device && st.phone === 'Pixel 8', `the phone's folder is open (key = its device id) ${JSON.stringify(st.folder)}`);
// the folders are read once the pairing's first round is over and no change holds the sync lock: "Connected" comes before
// that round (the phone's Handweg arrives with it – seen locally without it: ["Altroute","Zweitroute"]; train 0249,
// 48701120894: read while the move was not over, "No phone" not yet empty)
await sent(A);
await A.evaluate(() => navigator.locks.request('onpath-plans', async () => {}));
check(JSON.stringify(await titles(A)) === '["Altroute","Handweg","Zweitroute"]' && (await titles(A, 'none')).length === 0,
  'the routes planned without a phone joined the phone\'s folder (No phone is empty) ' + JSON.stringify({ phone: await titles(A), none: await titles(A, 'none') }));
check((await A.textContent('#points')).includes('Vellau'), 'the open route stays open (it joined the phone\'s folder too)');
await phone.round();
check(JSON.stringify(await phone.titles()) === '["Altroute","Handweg","Zweitroute"]', 'right after the pairing the waiting routes went to the phone by themselves – no Save ' + JSON.stringify(await phone.titles()));
await A.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
let sb2 = await saveBtn(A);
check(sb2.state === 'done' && !sb2.filled && sb2.label === 'Saved' && (await status(A)).pending === 0, `all on the phone: light "✓ Saved", nothing waits (${JSON.stringify(sb2)})`);
check(sb2.phone && sb2.title === 'Everything is on Pixel 8', `paired: Save carries a small phone, its tooltip says everything is on the phone (owner 2026-11-06) (${JSON.stringify(sb2)})`);
sb = sb2;
e = await entry(A);
// the pill's second line is a state, not a time (Chriss 2026-12-06 19:08): „Phone connected“ or how many tours the phone has not fetched
check(e.shown && !e.more && e.phone === 'Pixel 8' && PILL.test(e.sub) && e.dot && e.kind === 'fresh' && /^Pixel 8 · /.test(e.title) && !e.mini,
  `paired: To phone is the phone's status "📱 Pixel 8 🟢 / <state>", no ⟳ beside it (Chriss 2026-12-11), no ▾ (${JSON.stringify(e)})`);
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
for (const n of ['Altroute', 'Zweitroute']) {
  row = await listRow(A, n);
  check(row?.where === BOTH && !row.bold, `"${n}" sent: 🖥 📱, not bold (${JSON.stringify(row)})`);
}
row = await listRow(A, 'Handweg');
check(row?.where === PHONE && !row.bold && !/New from the phone/.test(row.text), `the phone's route: 📱 only, not bold, no "New from the phone" mark (${JSON.stringify(row)})`);
await A.click('#closePlans');

// ---- 3. the Phone window: state + one sentence, Sync now · Unpair (no question), "How does it work?", small lines ----
await phoneWin(A);
await A.waitForSelector('dialog.phone[open] #unpair:not([hidden])');
const buttons = await A.evaluate(() => [...document.querySelectorAll('#phoneRow button')].filter((b) => !b.hidden).map((b) => b.textContent));
check(buttons.length === 0 && !(await A.$('dialog.phone #syncNow')), 'the Phone window: no „Sync now“ text button any more (opening the window runs the round) ' + JSON.stringify(buttons));
const unp = await A.evaluate(() => { const u = document.getElementById('unpair'), s = document.getElementById('phoneRow'), line = document.getElementById('unpairLine');
  const other = document.getElementById('pairOther'), close = document.getElementById('closePhone');
  return { shown: !u.hidden && !line.hidden && u.checkVisibility(), red: getComputedStyle(u).color === 'rgb(198, 40, 40)', below: u.getBoundingClientRect().top - s.getBoundingClientRect().bottom,
    focused: document.activeElement === u, text: u.textContent, plain: u.children.length === 0, popup: u.getAttribute('aria-haspopup'),
    apart: getComputedStyle(line).borderTopWidth === '1px' && getComputedStyle(line).borderTopStyle === 'solid' && line.getBoundingClientRect().top >= other.getBoundingClientRect().bottom,
    aboveClose: u.getBoundingClientRect().bottom <= close.getBoundingClientRect().top,
    heads: document.querySelectorAll('dialog.phone h3, dialog.phone .sechead, dialog.phone section').length, second: !!document.getElementById('unpairDialog') };
});
check(unp.shown && unp.red && unp.below > 40 && !unp.focused && unp.text === 'Disconnect' && unp.plain && unp.popup === 'dialog' && unp.apart && unp.aboveClose
  && unp.heads === 0 && !unp.second,
  `Unpair: a small red text button (no chevron) set apart under a thin line below the links, above Close, away from Sync now, never focused; no section headings; its window not open yet (${JSON.stringify(unp)})`);
check((await A.textContent('#phoneWhy')) === 'Connected to Pixel 8', 'the Phone window names the folder\'s phone');
check(await A.isHidden('#howBox') && await A.isVisible('#pairOther'), 'the explanation is behind "How does it work?"; "Pair another phone" small at the bottom');
await A.click('#howToggle');
check(await A.isVisible('#howBox') && /End-to-end encrypted/.test(await A.textContent('#howBox')) && await A.getAttribute('#howToggle', 'aria-expanded') === 'true',
  '"How does it work?" opens the explanation and the privacy line in place');
await A.click('#closePhone');
// field 2026-11-12 (owner): the phone had lost its pairing (it showed "Pair with browser"), the browser still said
// "Paired · phone last 4 days ago" – and "Sync now" showed nothing. Owner's rule ("like WhatsApp Web"): a click on
// Sync now answers in a short line; silent for 3 days and more the phone turns yellow, and its window says it in one
// sentence with one button "Connect again" (unpair + a new code in one step; the plans stay in the browser).
// since 2026-12-06 (Chriss „Zustand statt Knopf“): no answer sentence – the pill's state is it. Since 2026-12-11 (Chriss)
// no ⟳ beside the pill: opening the Phone window runs the round (plans.ts), the pill shows the state it brought
const byHand = async (P) => {
  await P.evaluate(() => { const s = window.__sync, t0 = s.status.lastSync; window.__byHand = false;
    const off = s.onChange(() => { if (s.status.lastSync !== t0) { window.__byHand = true; off(); } }); });
  await phoneWin(P);
  await P.waitForSelector('dialog.phone[open]', { timeout: 10_000 });
  await P.waitForFunction(() => window.__byHand, null, { timeout: 15_000 }).catch(() => {});
  await P.click('#closePhone');
  return (await entry(P)).sub;
};
const keysP = await phone.keys();
await box('GET', keysP.mailbox, keysP.token, { since: 0 }, Date.now() - 2 * 86_400_000);
await syncNow(A);
e = await entry(A);
check(e.kind === 'fresh' && PILL.test(e.sub), `phone away 2 days: still green, the state – no time in the pill (${JSON.stringify(e)})`);
let said = await byHand(A);
check(PILL.test(said) && !(await A.$('#phoneStatus:not(:empty)')), `the Phone window opened with the phone away a while: the round runs, the pill keeps its state, no sentence (${JSON.stringify(said)})`);
await box('GET', keysP.mailbox, keysP.token, { since: 0 }, Date.now() - 4 * 86_400_000);
await syncNow(A);
e = await entry(A);
check(e.kind === 'stale' && e.sub === 'not connected for 4 days' && e.phone === 'Pixel 8', `phone silent 4 days: yellow, "not connected for 4 days" (${JSON.stringify(e)})`);
const before4 = JSON.stringify(await titles(A));
await phoneWin(A);
await A.waitForSelector('dialog.phone[open] #pairAgain:not([hidden])', { timeout: 10_000 }).catch(() => {});
const away = await A.evaluate(() => ({ head: document.getElementById('phoneHead').textContent, why: document.getElementById('phoneWhy').textContent,
  buttons: [...document.querySelectorAll('#phoneRow button')].filter((b) => !b.hidden).map((b) => b.textContent),
  other: !document.getElementById('pairOther').hidden, removes: document.querySelectorAll('dialog.phone .removefolder').length,
  kind: document.getElementById('phoneState').dataset.kind }));
check(away.kind === 'stale' && away.head === 'Your phone has not connected for 4 days. Not syncing anymore? Then just connect again.' && !away.why
  && JSON.stringify(away.buttons) === '["Connect again"]' && !away.other && away.removes === 0,
  `the Phone window, phone silent: one sentence, one button "Connect again" (${JSON.stringify(away)})`);
if (process.env.SHOT) await A.screenshot({ path: process.env.SHOT });
await A.click('dialog.phone #pairAgain');
await A.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 }).catch(() => {});
const again = await A.evaluate(() => ({ link: document.getElementById('pairLink')?.value ?? '', paired: window.__sync.status.paired }));
check(/#pair=[A-Za-z0-9_-]{44}$/.test(again.link) && !again.paired, `"Pair again": unpaired and a new code shown in one step (${JSON.stringify(again)})`);
await phone.pairDirect(again.link.split('#pair=')[1]);
await A.waitForFunction(() => document.getElementById('pairBody')?.textContent?.includes('Connected to Pixel 8'), null, { timeout: 30_000 }).catch(() => {});
await A.click('#closePair').catch(() => {});
st = await status(A);
check(st.paired && st.folder.key === phone.device && JSON.stringify(await titles(A)) === before4,
  `paired again: the phone's folder is back with its plans (${JSON.stringify([st.folder, await titles(A), before4])})`);
await phone.round();
await syncNow(A);
check((await entry(A)).kind === 'fresh', 'the phone syncs again → green');
said = await byHand(A);
check(PILL.test(said), `the Phone window opened with the phone near: the state, never „everything is up to date“ (${JSON.stringify(said)})`);

// ---- 4. an unsaved change (⋮ Rename) stays over a reload and is NOT sent; Save sends it at once (no field) ----
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
A.once('dialog', (d) => d.accept('Waalweg'));
await rowMenu(A, 'Altroute', 'rename');
await A.waitForFunction(() => [...document.querySelectorAll('#planList .name')].some((n) => n.textContent === 'Waalweg'), null, { timeout: 10_000 }).catch(() => {});
await A.click('#closePlans');
sb = await saveBtn(A);
check(sb.unsaved && sb.state === 'dark', `unsaved rename: Save dark (${JSON.stringify(sb)})`);
check(sb.phone && sb.title === 'Save – to the phone too (Pixel 8)', `paired, something waits: Save's tooltip says it goes to the phone too (owner 2026-11-06) (${JSON.stringify(sb)})`);
// the pill's state (Chriss 2026-12-06 19:08): the renamed tour waits in this browser – „1 tour is not on the phone yet.“
await A.waitForFunction(() => window.__sync.status.notOnPhone > 0, null, { timeout: 10_000 }).catch(() => {});
const waitsHere = (await entry(A)).sub;
const nHere = await A.evaluate(() => window.__sync.status.notOnPhone);
// the rename waits here, and what went up since the phone's last visit is not fetched yet either – the count says both
check(nHere >= 1 && waitsHere === (nHere === 1 ? '1 tour is not on the phone yet.' : `${nHere} tours are not on the phone yet.`),
  `an unsaved rename: the pill counts it among the tours not on the phone yet (${nHere}: ${JSON.stringify(waitsHere)})`);
await syncNow(A);
await phone.round();
check(!(await phone.titles()).includes('Waalweg'), 'a pull does not send: the phone has no "Waalweg" yet');
await A.reload();
await A.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
await A.waitForFunction(() => document.getElementById('menuSavePlan')?.classList.contains('unsaved'), null, { timeout: 30_000 }).catch(() => {});
await A.waitForFunction(() => document.getElementById('savedLine')?.textContent?.includes('Saved as'), null, { timeout: 60_000 }).catch(() => {});
sb = await saveBtn(A);
check((await titles(A)).includes('Waalweg') && sb.unsaved, `after a reload: still there, Save still dark (${JSON.stringify(sb)})`);
check((await A.textContent('#savedLine')).includes('Saved as Zweitroute'), 'after a reload the shown route is still "Saved as Zweitroute" (its folder\'s draft)');
await phone.round();
check(!(await phone.titles()).includes('Waalweg'), 'still nothing on the phone');
await A.click('#menuSavePlan');
check(await A.locator('dialog.savename[open]').count() === 0, 'Save with only a waiting rename: no name dialog');
await A.waitForFunction(() => !document.getElementById('menuSavePlan').classList.contains('unsaved'), null, { timeout: 30_000 }).catch(() => {});
sb = await saveBtn(A);
check(!sb.unsaved && sb.state === 'done', `Save: the button is light again (${JSON.stringify(sb)})`);
const stillWaits = (await entry(A)).sub;
check([plural('web_pill_soon', 'one'), plural('web_pill_next_open', 'one')].map((x) => x.replace('%1$d', '1')).includes(stillWaits), `sent, the phone not here since: it comes in about a minute / next time OnPath opens (${JSON.stringify(stillWaits)})`);
await phone.round();
check((await phone.titles()).includes('Waalweg'), 'Save sent it: the phone has "Waalweg"');
// the phone's visit counts from the minute after our write (appSeen is the minute): its next visit a minute on
{ const kp = await phone.keys(); await box('GET', kp.mailbox, kp.token, { since: 0 }, Date.now() + 61_000); }
await syncNow(A);
const fetchedNow = (await entry(A)).sub;
check(fetchedNow === word('web_pill_all_on_phone'), `the phone came after it: ✓ all tours on the phone (${JSON.stringify(fetchedNow)})`);
// sync fields 7 / 8 (web-sync.md): the browser's Save writes its routing fingerprint and the rd5 day it routed with
const waal = (await phone.list()).find((x) => x.title === 'Waalweg');
const ownFp = (await A.evaluate(() => window.__diag())).match(/routing: (r1-[0-9a-f]{12})/)?.[1];
check(/^r1-[0-9a-f]{12}$/.test(waal?.routing ?? '') && waal.routing === ownFp && /^E10_N45:\d{5}$/.test(waal?.routingData ?? ''),
  `Save writes field 7 = the page's fingerprint, field 8 = the rd5 day (${waal?.routing} = ${ownFp}, ${waal?.routingData})`);

// ---- 5. the phone's changes arrive (📱, a "New" / "Changed" tag as in the app); a rename here via ⋮ is bold until Save
// sends it back (🖥 📱) ----
await phone.save('Vom Handy', CODE, 'r1-0123456789ab', 'E10_N45:20700'); // planned on the phone with other routing
await phone.rename(hw, 'Handweg neu');
await phone.round();
await A.evaluate(() => document.dispatchEvent(new Event('visibilitychange'))); // the tab is visible again → pull
await until(A, async () => (await window.__sync.list()).some((p) => p.title === 'Vom Handy'), null, { timeout: 30_000 }).catch(() => {});
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
row = await listRow(A, 'Vom Handy');
check(row?.where === PHONE && !row.bold && !/from the phone|on the phone/i.test(row.sub) && row.tag === 'New',
  `new from the phone: 📱, not bold, the tag "New" after the name (the app's RouteTag) (${JSON.stringify(row)})`);
const tagLook = await A.evaluate(() => { const g = getComputedStyle(document.querySelector('#planList .tag')); return [g.backgroundColor, g.color, g.borderRadius]; });
check(tagLook[0] === 'rgb(221, 229, 238)' && tagLook[1] === 'rgb(30, 53, 80)', `the tag's look = the app's TagContainer / TagInk (${tagLook})`);
row = await listRow(A, 'Handweg neu');
check(row?.where === PHONE && row.tag === 'Changed' && !/Changed on the phone/.test(row.text), `renamed on the phone: 📱, the tag "Changed" (${JSON.stringify(row)})`);
A.once('dialog', (d) => d.accept('Handweg hier'));
await rowMenu(A, 'Handweg neu', 'rename');
await A.waitForFunction(() => [...document.querySelectorAll('#planList .name')].some((n) => n.textContent === 'Handweg hier'), null, { timeout: 10_000 }).catch(() => {});
row = await listRow(A, 'Handweg hier');
check(row?.where === BOTH && row.bold && (await saveBtn(A)).state === 'dark', `⋮ → Rename: bold, 🖥 📱, Save dark (${JSON.stringify(row)})`);
await A.click('#closePlans');
await sendMark(A);
await A.click('#menuSavePlan');
await sent(A);
await phone.round();
check((await phone.titles()).includes('Handweg hier'), 'Save to phone sent the new name back');
await menu(A, '#menuPlans');
await replacing(A, () => A.click('#planList li:has-text("Vom Handy") .open'));
check(!(await A.locator('dialog.overview[open]').isVisible()), 'a plan from the phone never opened here (no line known) opens at once – no empty overview (owner 2026-11-13)');
await A.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 30_000 }).catch(() => {});
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
row = await listRow(A, 'Vom Handy');
lv = await liveRow(A);
check(lv == null && row && !row.tag, `a click on a row opens it: the saved route as it is has no Entwurf row (the app's LivePlanRows, showSaved = false), its New / Changed tag gone (${JSON.stringify({ lv, row })})`);
await A.click('#closePlans');
const note = await A.evaluate(() => [...document.querySelectorAll('#sheet *')].some((n) => /other routing|anderer Routenberechnung|may differ slightly/i.test(n.textContent ?? '')));
check(!note && !(await A.evaluate(() => document.getElementById('routingNote'))),
  'a plan from the phone with another fingerprint: no line (owner 2026-11-29: „da habe ich ja auch nichts von“) – the page routes it with its own engine as always');

// ---- 6. conflict: both kept – the version that reached the mailbox first keeps the route, the other is a "(copy)" ----
const wid = await phone.idOf('Waalweg');
await phone.rename(wid, 'Phone name');
await phone.round();
await A.waitForTimeout(20);
await A.evaluate((i) => window.__sync.rename(i, 'Browser name'), wid);
await syncNow(A);
const want = '["Browser name (copy)","Handweg hier","Phone name","Vom Handy","Zweitroute"]';
check(JSON.stringify(await titles(A)) === want, 'conflict (owner 2026-11-12: the version seen decides, not the clock): the phone reached the mailbox first and keeps the route, the browser’s rename it never saw stays as a copy ' + JSON.stringify(await titles(A)));
await sendMark(A);
await A.click('#menuSavePlan');
await sent(A);
await phone.round();
check(JSON.stringify(await phone.titles()) === want, 'after Save the phone has the same two ' + JSON.stringify(await phone.titles()));
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
check((await listRow(A, 'Browser name (copy)'))?.sub === 'Hike · T3', 'the copy is a row like any other');
await A.click('#closePlans');

// ---- 7. delete both ways ----
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
await rowMenu(A, 'Browser name (copy)', 'del'); // ⋮ → Delete (no 🗑 in the row)
// in the phone's folder no question any more (the app, owner 2026-11-06: the phone's recycle bin is the net)
await A.waitForFunction(() => ![...document.querySelectorAll('#planList .name')].some((n) => n.textContent === 'Browser name (copy)'), null, { timeout: 10_000 }).catch(() => {});
check(await A.locator('dialog.plans .confirm').count() === 0 && !(await A.evaluate(() => [...document.querySelectorAll('#planList .name')].some((n) => n.textContent === 'Browser name (copy)'))),
  'delete in the phone\'s folder: no question, the row goes (the phone\'s recycle bin is the net)');
// paired: the phone's recycle bin keeps it – not this browser's (owner 2026-11-15)
check((await A.evaluate(async () => (await window.__sync.binnedRoutes?.())?.length ?? -1)) === 0,
  'a paired delete: not in the browser\'s recycle bin (the phone\'s bin keeps it)');
await A.click('#closePlans');
await phone.round();
check((await phone.titles()).includes('Browser name (copy)'), 'deleted in the browser, not saved yet: still on the phone');
await sendMark(A);
await A.click('#menuSavePlan');
await sent(A);
await phone.round();
check(!(await phone.titles()).includes('Browser name (copy)'), 'deleted + Save → gone on the phone (its app moves it to the recycle bin)');
await phone.remove(await phone.idOf('Vom Handy'));
await phone.round();
await syncNow(A);
check(!(await titles(A)).includes('Vom Handy'), 'deleted on the phone → gone in the browser');

// ---- 8. GPX is one way into a plan: Save sends the plan, never a track; a track from the phone is a track row ----
await newPlan(A); // an empty map: only the file is new
const toursA = await A.evaluate(async () => (await window.__sync.list()).length);
await replacing(A, () => A.setInputFiles('#gpxFile', path.join(here, 'fixtures/komoot-hike.gpx')));
await until(A, () => !!window.__under && !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
check(await A.evaluate(async () => (await window.__sync.list()).length) === toursA, 'an imported GPX is no tour by itself (the plan made from it is)');
const afterImport = await saveBtn(A);
check(afterImport.unsaved, `the plan from the GPX is unsaved: Save dark (${JSON.stringify(afterImport)})`);
await sendMark(A);
await A.click('#menuSavePlan');
await answerSave(A, null); // the file's name is proposed
await sent(A);
await phone.round();
const fromGpx = (await phone.list()).filter((x) => x.title === 'Meran 2000 & Ifinger Hütte');
check(fromGpx.length === 1 && fromGpx[0].kind !== 'track', `Save sent the plan made from the GPX under the file's name, no track (${JSON.stringify((await phone.list()).map((x) => [x.kind, x.title]))})`);
await A.click('#closeTrack');
// a track recorded on the phone (the app's syncSaveTrack): its row in the browser and ⋮ → Export GPX
{
  const g = fs.readFileSync(path.join(here, 'fixtures/komoot-hike.gpx'), 'utf8');
  const segs = [...g.matchAll(/<trkpt lat="([\d.-]+)" lon="([\d.-]+)"/g)].map((m) => `${m[1]},${m[2]}`).join(';');
  const tr = await call('syncTrackFit', segs, '', 'HIKE', 2);
  const id = await call('syncNewId', rnd(16));
  phone.ledger = await call('syncSaveTrack', phone.ledger, id, tr, 'Ifinger & Meran 2000', Date.now(), phone.device);
  await phone.round();
  await syncNow(A);
}
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-kind="track"]');
let tr = await listRow(A, 'Ifinger & Meran 2000');
check(tr?.kind === 'track' && /^Hike · T\d$/.test(tr.sub), `a track from the phone: its row with the activity line "Hike · T2" (the app's L1 row) (${JSON.stringify(tr)})`);
const dl = A.waitForEvent('download', { timeout: 30_000 }).catch(() => null);
// the name the page gives (headless Chromium reports non-ASCII download names as "download")
await A.evaluate(() => { const c = HTMLAnchorElement.prototype.click; HTMLAnchorElement.prototype.click = function () { window.__dlName = this.download; return c.call(this); }; });
await rowMenu(A, 'Ifinger & Meran 2000', 'export');
const file = await dl;
const gpx = file ? fs.readFileSync(await file.path(), 'utf8') : '';
const dlName = await A.evaluate(() => window.__dlName);
check(dlName === 'Ifinger _ Meran 2000.gpx' && /<trkpt /.test(gpx), `⋮ → Export GPX: the track as a GPX file, named as the app names it (${dlName}, ${gpx.length} bytes)`);
await A.keyboard.press('Escape').catch(() => {});

// ---- 10. a second browser (laptop) via the phone's JOIN: since = 0, transitional mailbox deleted ----
const ctxL = await browser.newContext({ viewport: { width: 1100, height: 760 } });
const L = await open(ctxL);
const pL = await showCode(L);
const kL = await phone.keys(pL.code);
check(await phone.redirect(pL.code) === 200, 'the phone writes one JOIN into the laptop\'s fresh mailbox');
await L.waitForFunction(() => document.getElementById('pairBody')?.textContent?.includes('Connected to Pixel 8'), null, { timeout: 30_000 }).catch(() => {});
check((await L.textContent('#pairBody')).includes('Connected to Pixel 8'), 'the laptop: "Connected to Pixel 8"');
await L.click('#closePair');
st = await status(L);
check(st.folder.key === phone.device && JSON.stringify(await titles(L)) === JSON.stringify(await phone.titles()), 'the laptop opened the phone\'s folder and read its mailbox from the start ' + JSON.stringify(await titles(L)));
await L.waitForTimeout(300);
check((await box('GET', kL.mailbox, kL.token, { since: 0 })).status === 410, 'the laptop\'s transitional mailbox is deleted');
check(st.check === (await phone.keys()).check, 'the laptop now uses the phone\'s pairing');
await replacing(L, () => L.evaluate(() => { location.hash = '#p=AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; }));
await L.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 30_000 });
await sendMark(L);
await saveAs(L, 'Laptopweg'); // paired: the field's Save also sends
await sent(L);
await phone.round();
check((await phone.titles()).includes('Laptopweg'), 'Save on the laptop → on the phone');
await syncNow(A);
await menu(A, '#menuPlans');
await A.waitForSelector('#planList li[data-id]');
row = await listRow(A, 'Laptopweg');
check(row?.where === PHONE && !row.bold, `the desktop sees the laptop's route as on the phone: 📱, not bold (${JSON.stringify(row)})`);
await A.click('#closePlans');

// ---- 11. one list (owner 2026-12-04, docs/team/items/2026-12-04-planner-pairing-model.md): another phone asks first
//      (case 6) – Cancel keeps everything here and the other phone does not see this browser as connected; Unpair only
//      stops the sync, the tours stay visible (case 3); the same phone again goes on with them, no question (case 5) ----
await L.evaluate((i) => window.__sync.rename(i, 'Laptop unsaved'), await L.evaluate(async () => (await window.__sync.list()).find((p) => p.title === 'Laptopweg').id));
const friend = await new Phone('Pixel 8').init();
await friend.save('Freundesweg');
const before11 = await titles(L);
const pF = await showCode(L, true);
await friend.pairDirect(pF.code);
await L.waitForSelector('#askOther', { timeout: 30_000 }).catch(() => {});
const ask = await L.evaluate(() => document.getElementById('askOther')?.textContent ?? '');
check(/^This browser holds \d+ planned tours?\. (They go|It goes) to the new phone too\.$/.test(ask) && (await status(L)).ask?.tours === before11.length,
  `another phone answered: the question with the number of tours first (${ask})`);
await L.click('#askNo');
await L.waitForFunction(() => !window.__sync.status.ask, null, { timeout: 10_000 }).catch(() => {});
st = await status(L);
check(st.folder.key === phone.device && JSON.stringify(await titles(L)) === JSON.stringify(before11) && !st.ask,
  'Cancel: nothing changes in this browser (the last phone\'s tours, its unsaved change)');
await friend.round();
const friendSees = JSON.parse(await call('syncDevices', friend.ledger, friend.device));
check(friendSees.length === 0 && !(await friend.titles()).includes('Laptop unsaved'), `Cancel: the other phone does not see this browser as connected (${JSON.stringify(friendSees)}), nothing crossed`);
await phone.round();
check(!(await phone.titles()).includes('Freundesweg'), 'nothing of the other phone crossed to the first');
// Unpair (case 3): its own window „Disconnect phone“ (owner 2026-12-06), the checkbox off – the sync stops, the list stays
await phoneWin(L);
await L.click('dialog.phone #unpair');
await L.waitForSelector('dialog#unpairDialog[open]', { timeout: 10_000 }).catch(() => {});
const unpairWin = () => L.evaluate(() => { const u = document.getElementById('unpairDialog'), ph = document.querySelector('dialog.phone');
  if (!u) return { open: false, phoneShown: !!ph?.checkVisibility({ visibilityProperty: true }), phoneOpen: !!ph?.open };
  const r = u.getBoundingClientRect(), top = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  const bs = [...u.querySelectorAll('button')], row = u.querySelector('.row.end');
  return { open: u.open, shown: u.checkVisibility(), onTop: u.contains(top), phoneOpen: !!ph?.open, phoneShown: !!ph?.checkVisibility({ visibilityProperty: true }),
    title: u.querySelector('h2').textContent, text: u.querySelector('.utext').textContent, wipe: document.getElementById('unpairWipe').checked,
    label: u.querySelector('.wipegrid label[for="unpairWipe"]').textContent.trim(), hint: u.querySelector('.wipegrid p').textContent,
    buttons: bs.map((b) => b.id + ':' + b.textContent).join('|'), focused: document.activeElement?.id,
    goRed: getComputedStyle(document.getElementById('unpairGo')).color === 'rgb(198, 40, 40)',
    oneRow: bs.length === 2 && bs.every((b) => b.parentElement === row) && Math.abs(bs[0].getBoundingClientRect().top - bs[1].getBoundingClientRect().top) < 1,
    right: Math.abs(bs[1].getBoundingClientRect().right - row.getBoundingClientRect().right) < 1, unsent: document.getElementById('unpairUnsent').hidden };
});
const ub = await unpairWin();
check(ub.open && ub.shown && ub.onTop && ub.phoneOpen && !ub.phoneShown && ub.title === 'Disconnect phone'
  && ub.text === word('web_unpair_text') && !ub.wipe && ub.label === 'Also delete from this browser'
  && ub.hint.startsWith('For a shared computer:') && ub.buttons === 'unpairCancel:Cancel|unpairGo:Disconnect' && ub.focused === 'unpairCancel'
  && ub.goRed && ub.oneRow && ub.right && ub.unsent,
  `Unpair: its own window on top (the Phone window waits behind, unseen), the sentence, „Also delete from this browser“ off with its hint, exactly Cancel | red Disconnect right-aligned in one row, Cancel focused (${JSON.stringify(ub)})`);
// Cancel goes back to the Phone window: still paired, the checkbox forgotten; Esc the same
await L.check('#unpairWipe');
await L.click('#unpairCancel');
await L.waitForFunction(() => !document.getElementById('unpairDialog'), null, { timeout: 10_000 }).catch(() => {}); // the dialog's close event comes a task later
const back11 = { ...(await unpairWin()), paired: await L.evaluate(() => window.__sync.status.paired), focus: await L.evaluate(() => document.activeElement?.id) };
await L.click('dialog.phone #unpair');
await L.waitForSelector('dialog#unpairDialog[open]', { timeout: 10_000 }).catch(() => {});
const again2 = await unpairWin();
await L.keyboard.press('Escape');
await L.waitForFunction(() => !document.getElementById('unpairDialog'), null, { timeout: 10_000 }).catch(() => {}); // the dialog's close event comes a task later
const esc2 = { ...(await unpairWin()), paired: await L.evaluate(() => window.__sync.status.paired) };
check(!back11.open && back11.phoneOpen && back11.phoneShown && back11.paired && back11.focus === 'unpair' && again2.open && !again2.wipe
  && !esc2.open && esc2.phoneOpen && esc2.phoneShown && esc2.paired,
  `Unpair: Cancel (and Esc) closes the window back to the Phone window, still paired; opened again the checkbox is off (${JSON.stringify({ back11, again2, esc2 })})`);
await L.click('dialog.phone #unpair');
await L.waitForSelector('dialog#unpairDialog[open]', { timeout: 10_000 }).catch(() => {});
await L.click('#unpairGo');
await L.waitForFunction(() => !window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
st = await status(L);
check(!st.paired && st.folder.key === phone.device && JSON.stringify(await titles(L)) === JSON.stringify(before11),
  'Unpair: the sync stops, every tour stays visible here (case 3)');
await L.waitForFunction(() => document.getElementById('phoneStatus')?.textContent?.startsWith('Disconnected. Planned tours from Pixel 8'), null, { timeout: 10_000 }).catch(() => {}); // CI draws it a moment later
const quiet = await L.textContent('#phoneStatus');
check(quiet.startsWith('Disconnected. Planned tours from Pixel 8'), 'the quiet line says the routes stay ' + quiet);
check(st.closed.length === 0, 'no hidden folders (one list)');
await L.waitForFunction(() => !document.getElementById('unpairDialog'), null, { timeout: 10_000 }).catch(() => {}); // the dialog's close event comes a task later
const after11 = await L.evaluate(() => ({ second: !!document.getElementById('unpairDialog'), phone: !!document.querySelector('dialog.phone')?.checkVisibility({ visibilityProperty: true }),
  pair: !document.getElementById('pairPhone').hidden, line: document.getElementById('unpairLine').hidden, focus: document.activeElement?.id }));
check(!after11.second && after11.phone && after11.pair && after11.line && after11.focus === 'pairPhone',
  `after Disconnect its window closes; the Phone window shows the unpaired state with „Pair phone“ focused (${JSON.stringify(after11)})`);
await L.click('#closePhone');
// the same phone again (it is still paired, so it redirects): no question, the list goes on, the unsaved change goes up
const pL2 = await showCode(L);
await phone.redirect(pL2.code);
await L.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
check(await L.locator('#askOther').count() === 0, 'the same phone: no question');
await L.click('#closePair').catch(() => {});
await L.waitForFunction(() => window.__sync.status.pending === 0 && !document.getElementById('menuSavePlan')?.classList.contains('unsaved'), null, { timeout: 30_000 }).catch(() => {});
await phone.round();
check((await titles(L)).includes('Laptop unsaved') && !(await saveBtn(L)).unsaved && (await phone.titles()).includes('Laptop unsaved'),
  'the same phone paired again: the list goes on and the unsaved change went to the phone at once (no Save)');

// ---- 12. mailbox full (507): Save amber (its tooltip says why), nothing lost ----
LIMITS.items = 1; // the test's limit in the host
await newPlan(L);
await openRoute(L, '#p=' + CODE); // a new route on the map
await saveAs(L, 'Neuweg'); // a new item – the host counts items, a rename of one it has is fine
await L.waitForFunction(() => window.__sync.status.full, null, { timeout: 30_000 }).catch(() => {});
sb = await saveBtn(L);
check(sb.state === 'full' && sb.title.startsWith('Mailbox full') && !sb.hint && (await status(L)).pending >= 1, `507: Save amber, tooltip "Mailbox full – …", the change kept (${JSON.stringify(sb)})`);
LIMITS.items = 1000;
await L.evaluate(() => { const s = window.__sync, f = s.changed.bind(s); s.changed = () => setTimeout(f, 3000); }); // PROOF: the redraw 3 s late
await sendMark(L);
await L.click('#menuSavePlan');
await sent(L);
await phone.round();
// the button follows the status only at the end of the round's refresh – [sent] passes before that (train 51750251240)
await waitUntil(async () => (await saveBtn(L)).state === 'done');
const room = { phone: await phone.titles(), save: (await saveBtn(L)).state, status: await status(L) };
check(room.phone.includes('Neuweg') && room.save === 'done', `room again: Save sends it, no longer amber (${JSON.stringify(room)})`);

await L.evaluate(() => { delete window.__sync.changed; });
if (process.env.PROOF_STOP) { console.log('PROOF fails:', JSON.stringify(fails)); process.exit(fails.length ? 1 : 0); }
// ---- 13. the server holds nothing readable ----
const rows = env.SYNC.sqlite.prepare('SELECT blob FROM item').all();
const raw = rows.map((r) => Buffer.from(r.blob, 'base64url').toString('latin1')).join('|');
check(rows.length >= 5 && !/Waalweg|Browser name|Phone name|Pixel|Chrome|Altroute/.test(raw), `server stores ${rows.length} blobs, no route or name readable`);

// ---- 14. "Unpair?" on the phone (case 4): every browser stops the sync, keeps every tour visible, the quiet line ----
check(await phone.end() === 200, 'the phone ends the pairing (DELETE)');
await syncNow(A);
await syncNow(L);
for (const [P, n] of [[A, 'desktop'], [L, 'laptop']]) {
  const s = await status(P);
  check(!s.paired && s.folder.key === phone.device && s.message === 'The connection was ended on the phone.' && (await titles(P)).length >= 3,
    `${n}: the sync stopped, the tours stay in the list, "The connection was ended on the phone." (${s.message})`);
}
e = await entry(A);
check(!e.dot && e.sub === '', 'the plan bar follows: "To phone" without the phone\'s line');
await A.reload();
// the reloaded saved route is unchanged: Save never shows dark „Speichern“ meanwhile (it did for 0.2–4 s, until the saved
// link came back from the draft – CI 47733407644 caught it), from the first look until it settles
{
  const seen = [];
  for (let k = 0; k < 30; k++) { const st = await A.evaluate(() => document.getElementById('menuSavePlan')?.dataset.state ?? '');
    if (seen.at(-1) !== st) seen.push(st); await A.waitForTimeout(100); }
  check(!seen.includes('dark') && seen.at(-1) === 'done', `after a reload an unchanged saved route never shows Save dark (${seen.join(' → ')})`);
}
await A.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
{
  const r = { paired: (await status(A)).paired, titles: await titles(A), save: (await saveBtn(A)).state,
    open: await A.evaluate(() => ({ title: window.__state.title, savedId: window.__state.savedId, settle: document.body.dataset.settle ?? '' })) };
  check(!r.paired && r.titles.includes('Zweitroute') && r.save !== 'dark', `after a reload the same list is open, not paired (one list); Save not dark (${JSON.stringify(r)})`);
}

// ---- 14b. two tabs of one browser (incident 2026-10-31; one active tab since Chriss 2026-12-09, onetab.ts): the newer tab
// takes over, the other one writes nothing; a pairing / unpairing in the active tab is there when the other takes over again
// („Continue here“) – no tab ever writes into the old folder ----
env.SYNC_NEW_PER_IP_DAY = '50'; // two more pairings below (the test host's 50 a day; the default 5 is reached by now)
const ctxT = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const T1 = await open(ctxT);
const T2 = await open(ctxT);
const inactive = (P) => P.evaluate(() => document.body.dataset.tab === 'inactive');
const takeOver = async (P) => {
  await Promise.all([P.waitForEvent('load'), P.click('#tabContinue')]);
  await P.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
};
check(await inactive(T1) && !(await inactive(T2)), 'two tabs: the newer one is active, the first one stands aside');
const tabPhone = await new Phone('Tab phone').init();
const pT = await showCode(T2);
await tabPhone.pairDirect(pT.code);
await T2.waitForFunction((d) => window.__sync.status.folder.key === d, tabPhone.device, { timeout: 30_000 }).catch(() => {});
await T2.click('#closePair').catch(() => {});
await takeOver(T1);
await T1.waitForFunction((d) => window.__sync.status.folder.key === d && window.__sync.status.paired, tabPhone.device, { timeout: 10_000 }).catch(() => {});
// the header's pill draws a moment after the status (CI is slower than the status check)
await T1.waitForFunction(() => document.querySelector('#syncBadge.paired .lbl')?.textContent?.startsWith('Tab phone'), null, { timeout: 10_000 }).catch(() => {});
const t1 = await status(T1);
check(t1.paired && t1.folder.key === tabPhone.device && (await entry(T1)).phone === 'Tab phone' && await inactive(T2),
  `paired in tab 2 → tab 1 shows it once it takes over, tab 2 stands aside (${JSON.stringify(t1.folder)}, "${(await entry(T1)).sub}")`);
await phoneWin(T1);
await T1.click('dialog.phone #unpair');
await T1.click('#unpairGo');
await T1.waitForFunction(() => !window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await T1.click('#closePhone').catch(() => {});
await takeOver(T2);
await T2.waitForFunction(() => !window.__sync.status.paired, null, { timeout: 10_000 }).catch(() => {});
await T2.waitForFunction(() => document.querySelector('#syncBadge .sub')?.hidden, null, { timeout: 10_000 }).catch(() => {});
check(!(await status(T2)).paired && !(await entry(T2)).dot && (await entry(T2)).sub === '', 'unpaired in tab 1 → tab 2 shows "To phone" without the phone once it takes over');
await openRoute(T2, '#p=' + CODE);
await T2.evaluate(() => window.__sync.save(location.hash.slice(3), 'Zweiter Tab'));
await syncNow(T2);
await tabPhone.round();
check(!(await tabPhone.titles()).includes('Zweiter Tab') && (await titles(T2)).includes('Zweiter Tab'),
  'tab 2 saves after the unpairing: into the list, nothing written to the phone\'s mailbox');
await ctxT.close();

// ---- 14c. the phone unpairs itself and only deletes its hello (the app's guard b585cbc): the browser closes the folder ----
const ctxH = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const H1 = await open(ctxH);
const helloPhone = await new Phone('Hello phone').init();
const pH = await showCode(H1);
await helloPhone.pairDirect(pH.code);
await H1.waitForFunction((d) => window.__sync.status.folder.key === d, helloPhone.device, { timeout: 30_000 }).catch(() => {});
await H1.click('#closePair').catch(() => {});
helloPhone.ledger = await call('syncDelete', helloPhone.ledger, await call('syncHelloId', helloPhone.device), Date.now(), helloPhone.device);
await helloPhone.round();
await syncNow(H1);
const hs = await status(H1);
check(!hs.paired && hs.folder.key === helloPhone.device && hs.message === 'The connection was ended on the phone.' && !(await entry(H1)).dot,
  `the phone's hello deleted: the sync stops, the list stays, "The connection was ended on the phone.", no phone dot (${hs.message})`);
await ctxH.close();

// ---- 14d. after Unpair (case 3): the tours stay in the list, visible; „Also delete from this browser“ (case 7) asks
//      once more when something was never sent, then empties this browser only – the phone keeps everything ----
const ctxR = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const R = await open(ctxR);
const restPhone = await new Phone('Rest phone').init();
await restPhone.save('Handyroute');
const pR = await showCode(R);
await restPhone.pairDirect(pR.code);
await R.waitForFunction((d) => window.__sync.status.folder.key === d, restPhone.device, { timeout: 30_000 }).catch(() => {});
await R.click('#closePair').catch(() => {});
await until(R, async () => (await window.__sync.list()).some((p) => p.title === 'Handyroute'));
await R.evaluate((c) => window.__sync.save(c, 'Nie gesendet'), CODE); // saved here, never sent (no Save to the phone)
await phoneWin(R);
await R.click('dialog.phone #unpair');
await R.click('#unpairGo');
await R.waitForFunction(() => !window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await R.click('#closePhone');
await menu(R, '#menuPlans');
await R.waitForSelector('#planList li', { timeout: 10_000 });
const listR = await R.textContent('#planList');
check(listR.includes('Handyroute') && listR.includes('Nie gesendet') && (await status(R)).closed.length === 0,
  'after Unpair My tours still shows every tour, the never-sent one too (case 3, one list)');
await R.click('#closePlans');
// case 7: pair again, then Unpair with „Also delete from this browser“ – the never-sent tour is counted, a second tap
const pR2 = await showCode(R);
await restPhone.redirect(pR2.code);
await R.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await R.click('#closePair').catch(() => {});
await until(R, async () => (await window.__sync.list()).some((p) => p.title === 'Nie gesendet' && !p.dirty)); // the pairing's first round sent „Nie gesendet“
await R.evaluate((c) => window.__sync.save(c, 'Noch nicht gesendet'), CODE);
// a favourite, the home and a recent search in this browser (what „Also delete“ empties too)
const PLACE7 = 'addr:7\tHauptstraße 7\taddress\t\t46.671200\t11.150000\t\t\tPOI\t\tAlgund\t';
await R.evaluate(async (pc) => { await window.__sync.places.merge(async () => ({ home: pc, favourites: [pc] }));
  localStorage.setItem('onpath.searchRecent', JSON.stringify([pc])); }, PLACE7);
// the phone holds kept places too (the app's PlanSyncPass, web-sync.md): one round each way, both sides have them
restPhone.kept = { home: null, favourites: [] };
await R.evaluate(() => window.__sync.syncNow()); await restPhone.round(); await R.evaluate(() => window.__sync.syncNow()); await restPhone.round();
check(restPhone.kept.home === PLACE7 && restPhone.kept.favourites.includes(PLACE7), 'set-up: the phone has the home and the favourite too');
await phoneWin(R);
await R.click('dialog.phone #unpair');
await R.check('#unpairWipe');
await R.click('#unpairGo');
await R.waitForFunction(() => document.getElementById('unpairUnsent')?.hidden === false || !window.__sync.status.paired, null, { timeout: 10_000 }).catch(() => {});
const warnR = await R.evaluate(() => ({ shown: document.getElementById('unpairUnsent')?.hidden === false, text: document.getElementById('unpairUnsent')?.textContent ?? null, paired: window.__sync.status.paired }));
check(warnR.shown && /^\d+ tours? (is|are) not on the phone yet and would be lost\. Click again to delete\.$/.test(warnR.text) && warnR.paired,
  `„Also delete“ with an unsent tour: the number first, still paired, nothing deleted (${JSON.stringify(warnR)})`);
await R.click('#unpairGo');
// unpair() stops the sync first (paired is false at once), then empties this browser and says the line – wait for the line
// (run 47429446669 read the status between the two: „line“ was still empty)
await R.waitForFunction(() => !window.__sync.status.paired && window.__sync.status.message.startsWith('Disconnected.'), null, { timeout: 30_000 }).catch(() => {});
await R.click('#closePhone').catch(() => {});
const wiped = await R.evaluate(async () => ({ tours: (await window.__sync.list()).length, line: window.__sync.status.message }));
await R.waitForTimeout(500); // the page empties the map, then Zuletzt (sync.onWipe)
const keptR = await R.evaluate(async () => ({ k: window.__sync.places.list(), recent: JSON.parse(localStorage.getItem('onpath.searchRecent') ?? '[]'),
  zuletzt: localStorage.getItem('onpath.recent'), bin: (await window.__sync.binnedRoutes()).length, map: window.__state.points.length }));
check(!keptR.k.home && keptR.k.favourites.length === 0 && keptR.recent.length === 0 && !keptR.zuletzt && keptR.bin === 0 && keptR.map === 0,
  `„Also delete“: favourites, home, recent searches, Zuletzt with its bin, the tours' bin and the draft gone from this browser (${JSON.stringify(keptR)})`);
check(wiped.tours === 0 && /^Disconnected\. Your planned tours stay on .+; nothing is left in this browser\.$/.test(wiped.line),
  `the second tap: this browser is empty, the line says the phone keeps them (${JSON.stringify(wiped)})`);
await restPhone.round();
check((await restPhone.titles()).includes('Handyroute') && (await restPhone.titles()).includes('Nie gesendet'), 'the phone keeps everything it had');
// the same phone paired again after the wipe (captain 2026-12-04): nothing of the wipe goes up as a delete – the phone
// still has every tour, the favourite and the home; this browser gets them back
const toursBefore = (await restPhone.titles()).sort();
const pR3 = await showCode(R);
await restPhone.redirect(pR3.code);
await R.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await R.click('#closePair').catch(() => {});
for (let i = 0; i < 3; i++) { await R.evaluate(() => window.__sync.syncNow()); await restPhone.round(); }
const back = await R.evaluate(async () => ({ tours: (await window.__sync.list()).map((p) => p.title).sort(), k: window.__sync.places.list() }));
check(JSON.stringify((await restPhone.titles()).sort()) === JSON.stringify(toursBefore) && restPhone.kept.home === PLACE7 && restPhone.kept.favourites.includes(PLACE7),
  `wipe, then the same phone again: the phone still has every tour, the favourite and the home (${JSON.stringify({ tours: await restPhone.titles(), kept: restPhone.kept })})`);
check(JSON.stringify(back.tours) === JSON.stringify(toursBefore) && back.k.home === PLACE7 && back.k.favourites.includes(PLACE7),
  `… and this browser has them back from the phone (${JSON.stringify(back)})`);
// the line without a phone name says „on the phone“, never „stay on ,“
check(await R.evaluate(() => window.__sync.wipedLine('')) === 'Disconnected. Your planned tours stay on the phone; nothing is left in this browser.'
  && await R.evaluate(() => window.__sync.wipedLine(null)) === 'Disconnected. Your planned tours stay on the phone; nothing is left in this browser.',
  'the wiped line without a phone name: „… stay on the phone …“');
await ctxR.close();

// ---- 14e. another phone and "Pair again" with a reinstalled phone (owner 2026-12-04, case 6): the question with the
// number of tours, then the list goes along to the new phone and up at once (no Save) – no hidden folder stays ----
const ctxW = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const W = await open(ctxW);
const older = await new Phone('Old S10').init();
const pO = await showCode(W);
await older.pairDirect(pO.code);
await W.waitForFunction((d) => window.__sync.status.folder.key === d, older.device, { timeout: 30_000 }).catch(() => {});
await W.click('#closePair').catch(() => {});
await W.evaluate((c) => window.__sync.save(c, 'S10-Weg'), CODE);
const firstPixel = await new Phone('Pixel 8').init();
await firstPixel.save('Handytour');
const pB = await showCode(W, true);
await firstPixel.pairDirect(pB.code);
await W.waitForSelector('#askOther', { timeout: 30_000 }).catch(() => {});
check(/^This browser holds 1 planned tour\. It goes to the new phone too\.$/.test(await W.evaluate(() => document.getElementById('askOther')?.textContent ?? '')), 'another phone: the question names the one tour of the S10');
await W.click('#askYes');
await W.waitForFunction((d) => window.__sync.status.folder.key === d && window.__sync.status.paired, firstPixel.device, { timeout: 30_000 }).catch(() => {});
await W.click('#closePair').catch(() => {});
await until(W, async () => (await window.__sync.list()).some((p) => p.title === 'Handytour'));
await W.evaluate((c) => window.__sync.save(c, 'Browsertour'), CODE);
await W.evaluate(() => window.__sync.sendAll());
await until(W, async () => window.__sync.status.pending === 0);
await firstPixel.round();
check(JSON.stringify(await firstPixel.titles()) === '["Browsertour","Handytour","S10-Weg"]', 'Connect: the S10\'s tour went along to the Pixel ' + JSON.stringify(await firstPixel.titles()));
check((await status(W)).closed.length === 0, 'no hidden folder of the S10 stays');
const kB = await firstPixel.keys();
await box('GET', kB.mailbox, kB.token, { since: 0 }, Date.now() - 4 * 86_400_000);
await W.evaluate(() => window.__sync.syncNow());
await phoneWin(W);
await W.waitForSelector('dialog.phone[open] #pairAgain:not([hidden])', { timeout: 10_000 }).catch(() => {});
await W.click('dialog.phone #pairAgain');
await W.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 }).catch(() => {});
const reinstalled = await new Phone('Pixel 8').init(); // the same phone after a reinstall: a new device id, no tours
check(reinstalled.device !== firstPixel.device, 'the reinstalled phone has a new device id');
await reinstalled.pairDirect((await W.inputValue('#pairLink')).split('#pair=')[1]);
await W.waitForSelector('#askOther', { timeout: 30_000 }).catch(() => {});
await W.click('#askYes');
await W.waitForFunction((d) => window.__sync.status.folder.key === d, reinstalled.device, { timeout: 30_000 }).catch(() => {});
await W.click('#closePair').catch(() => {});
await until(W, async () => window.__sync.status.pending === 0 && (await window.__sync.list()).length === 3);
const carried = await W.evaluate(async () => (await window.__sync.list()).map((p) => [p.title, p.dirty]).sort());
check((await status(W)).folder.key === reinstalled.device && JSON.stringify(carried) === '[["Browsertour",false],["Handytour",false],["S10-Weg",false]]',
  `"Pair again" + a new device id: after the question every tour came along and was sent at once – no Save (${JSON.stringify(carried)})`);
await reinstalled.round();
check(JSON.stringify(await reinstalled.titles()) === '["Browsertour","Handytour","S10-Weg"]', 'the reinstalled phone has every tour without any Save ' + JSON.stringify(await reinstalled.titles()));
await ctxW.close();

// ---- 14f. case 5 (owner 2026-12-04): the same phone again after separate work on both sides – the ledgers merge per
//      tour: (a) a tour deleted in the browser while apart is gone on the phone too and does not come back; (b) one
//      deleted on the phone is gone here; (c) both changed the same tour – the newer stays, the older as a named copy ----
const ctxF = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const F = await open(ctxF);
const p5 = await new Phone('Fall 5').init();
await p5.save('Gemeinsam'); await p5.save('Handyweg'); await p5.save('Beide');
const pF5 = await showCode(F);
await p5.pairDirect(pF5.code);
await F.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await F.click('#closePair').catch(() => {});
await until(F, async () => (await window.__sync.list()).length === 3);
await phoneWin(F);
await F.click('dialog.phone #unpair');
await F.click('#unpairGo');
await F.waitForFunction(() => !window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await F.click('#closePhone').catch(() => {});
const idF = (title) => F.evaluate(async (x) => (await window.__sync.list()).find((p) => p.title === x)?.id, title);
await F.evaluate((i) => window.__sync.remove(i), await idF('Gemeinsam')); // (a) deleted in the browser while apart
await p5.remove(await p5.idOf('Handyweg')); // (b) deleted on the phone while apart
await p5.rename(await p5.idOf('Beide'), 'Beide Handy'); // (c) the phone first …
await F.waitForTimeout(50);
await F.evaluate(async (i) => window.__sync.rename(i, 'Beide Browser'), await idF('Beide')); // … the browser later: newer
await p5.round();
const pF6 = await showCode(F);
await p5.redirect(pF6.code);
await F.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
check(await F.locator('#askOther').count() === 0, 'case 5: the same phone again – no question');
await F.click('#closePair').catch(() => {});
await until(F, async () => window.__sync.status.pending === 0);
await p5.round();
await F.evaluate(() => window.__sync.syncNow());
await p5.round();
const fT5 = (await titles(F)).sort(), pT5 = (await p5.titles()).sort();
check(!fT5.includes('Gemeinsam') && !pT5.includes('Gemeinsam'), `case 5a: deleted in the browser while apart – gone on both sides, not back (${JSON.stringify({ fT5, pT5 })})`);
check(!fT5.includes('Handyweg') && !pT5.includes('Handyweg'), `case 5b: deleted on the phone while apart – gone here too (${JSON.stringify({ fT5, pT5 })})`);
// (the shared SyncMerge.reconcile: the version already in the mailbox stays, the other comes back as „… (copy)“ – nothing lost)
const kept5 = fT5.filter((x) => /^Beide/.test(x));
check(kept5.length === 2 && kept5.includes('Beide Handy') && kept5.includes('Beide Browser (copy)') && JSON.stringify(fT5) === JSON.stringify(pT5),
  `case 5c: both changed it – both versions stay, the other one as a named copy „${kept5.find((x) => /\(copy\)$/.test(x))}“, the same on both sides (${JSON.stringify({ fT5, pT5 })})`);
await ctxF.close();

// ---- 14g. hidden folders of before 2026-12-04 join the list once (migration): nothing deleted, nothing sent without
//      Save; one quiet line that says so (paired: „… with the next Save“), × hides it for good ----
const ctxM = await browser.newContext({ viewport: { width: 1280, height: 800 } });
const M = await open(ctxM);
const pM = await new Phone('Neues Handy').init();
const pMc = await showCode(M);
await pM.pairDirect(pMc.code);
await M.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
await M.click('#closePair').catch(() => {});
// the pairing's own first round is over (it sends whatever waits at that moment, by design – CI 2026-12-04 runs
// 47412526101 / 47416429902: the old folder was put in before it ran and went up with it)
await until(M, async () => (await window.__sync.store.get('sendAfterPair')) == null);
// an old browser's state: a closed folder of an earlier phone with one tour, beside the open one
await M.evaluate(async ([code, dev]) => {
  const s = window.__sync, st = s.store, e = s.engine;
  const old = await e.call('syncSaveRouted', '', await e.call('syncNewId', 'AAECAwQFBgcICQoLDA0ODw'), code, 'Alte Tour', Date.now() - 86_400_000, dev);
  await st.set('fach:oldphone:ledger', old);
  const dir = JSON.parse(await st.get('folders'));
  dir.list.push({ key: 'oldphone', name: 'Altes Handy', mailbox: null, pairedAt: 1, seen: null });
  await st.set('folders', JSON.stringify(dir));
}, [CODE, p5.device]);
await M.reload();
await M.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
const mig = await M.evaluate(async () => ({ list: (await window.__sync.list()).map((p) => [p.title, p.dirty]), closed: window.__sync.status.closed.length, joined: window.__sync.status.joined }));
check(mig.list.some(([t, d]) => t === 'Alte Tour' && d) && mig.closed === 0 && mig.joined?.tours === 1,
  `migration: the old phone's tour is in the list (waiting), no hidden folder (${JSON.stringify(mig)})`);
await menu(M, '#menuPlans');
await M.waitForSelector('#planList li.joinedline', { timeout: 10_000 }).catch(() => {});
const jl = await M.evaluate(() => document.querySelector('#planList li.joinedline span')?.textContent ?? '');
check(jl === '1 tour from Altes Handy is back in the list. It goes to your phone too with the next Save.', `migration: the one quiet line says what happens („${jl}“)`);
await pM.round(); await M.evaluate(() => window.__sync.syncNow()); await pM.round();
check(!(await pM.titles()).includes('Alte Tour'), 'migration: nothing went to the phone without Save');
await M.click('#planList li.joinedline .x');
await M.click('#closePlans');
await M.evaluate(() => window.__sync.sendAll());
await until(M, async () => window.__sync.status.pending === 0);
await pM.round();
check((await pM.titles()).includes('Alte Tour'), 'migration: with Save it goes to the phone');
await M.reload();
await M.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
await menu(M, '#menuPlans');
await M.waitForSelector('#planList li[data-id]', { timeout: 10_000 }).catch(() => {});
check(await M.locator('#planList li.joinedline').count() === 0, 'migration: the line came once – after × and a reload it is gone');
await ctxM.close();


// ---- 15. the host's cap on new mailboxes per IP and day ----
env.SYNC_NEW_PER_IP_DAY = '1';
await pairStart(A);
await A.waitForSelector('#pairBody .status.error', { timeout: 30_000 }).catch(() => {});
check(((await A.textContent('#pairBody').catch(() => '')) ?? '').includes('Too many new connections from this network today'), 'over the new-mailbox cap: the page says so');

// ---- 16. the owner's two scenarios with the plan bar (owner 2026-11-06, A): + Neu · Öffnen · Speichern ▾ · Aufs Handy ----
// (1) first visit: empty, not paired → a plan → Speichern keeps it in this browser → after a reload Öffnen lists it →
//     Aufs Handy pairs the phone and, once paired, the plan goes onto it; (2) second visit: Öffnen → the search finds
//     it → open → change → Speichern sends; Speichern ▾ → Speichern unter makes a second plan
env.SYNC_NEW_PER_IP_DAY = '1000';
const ownerPhone = await new Phone('Owner phone').init();
const ctxO = await browser.newContext({ viewport: { width: 1280, height: 800 } });
let O = await open(ctxO);
check(await O.isDisabled('#newPlan') && await O.isDisabled('#menuSavePlan') && await O.isEnabled('#menuPlans') && await O.isEnabled('#syncBadge'),
  'scenario 1: an empty first visit – New and Save greyed, Open and To phone ready');
await openRoute(O, '#p=' + CODE);
// the route planned (and its points snapped) before saving – a snap after Save would read as "changed"
await O.waitForFunction(() => document.querySelector('#summary .big') && document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
await O.waitForTimeout(1500);
await O.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 30_000 }).catch(() => {});
await O.click('#menuSavePlan');
await answerSave(O, 'Meine Runde');
await until(O, async () => (await window.__sync.list()).some((p) => p.title === 'Meine Runde'));
await O.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'done', null, { timeout: 30_000 }).catch(() => {});
check((await O.getAttribute('#menuSavePlan', 'data-state')) === 'done' && (await O.textContent('#menuSavePlan')).trim() === 'Saved', 'scenario 1: Save keeps it in this browser – "✓ Saved"');
await O.reload();
await O.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
await O.click('#menuPlans');
await O.waitForSelector('#planList li[data-id]', { timeout: 10_000 }).catch(() => {});
check(!!(await listRow(O, 'Meine Runde')) && await O.isVisible('#planSearch') && await O.isVisible('#plansImportGpx'),
  'scenario 1: after a reload Open lists "Meine Runde" (with the search field and Import GPX)');
await O.click('#closePlans');
await O.click('#syncBadge'); // not paired: the pairing window at once
await O.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 });
// while the pairing moves the open route into the phone's folder (openDraft) the page must keep knowing it is the saved
// "Meine Runde" (its "Saved as" line stays): a moment without it let OK (Save follows the pairing) ask for a name
// again – CI 2026-11-13, "no extra question" red
await O.evaluate(() => { const l = document.getElementById('savedLine'); window.__savedLine = [l.hidden ? 'hidden' : l.textContent];
  new MutationObserver(() => window.__savedLine.push(l.hidden ? 'hidden' : l.textContent)).observe(l, { attributes: true, childList: true, subtree: true, characterData: true }); });
await ownerPhone.pairDirect((await O.inputValue('#pairLink')).split('#pair=')[1]);
await O.waitForFunction(() => document.getElementById('pairBody')?.textContent?.includes('Connected to Owner phone'), null, { timeout: 30_000 }).catch(() => {});
// the owner reads the dialog a moment: the pairing's own first round has sent "Meine Runde" before OK – OK then found
// nothing waiting and Save asked for the name of the saved plan (CI 2026-11-13 run 43396231433: the slow machine's
// timing; here made certain by waiting for that round)
await O.waitForFunction(() => window.__sync.status.paired && window.__sync.status.pending === 0 && window.__sync.status.lastSync, null, { timeout: 30_000 }).catch(() => {});
for (let end = Date.now() + 30_000; Date.now() < end && !(await ownerPhone.titles()).includes('Meine Runde');) { await new Promise((r) => setTimeout(r, 250)); await ownerPhone.round(); }
await sendMark(O);
await O.click('#closePair'); // OK: the plan follows the pairing (Save sends what waits)
await sent(O);
await ownerPhone.round();
const savedLine = await O.evaluate(() => window.__savedLine);
check(savedLine.every((x) => x.includes('Meine Runde')), `scenario 1: the pairing keeps the open route saved as "Meine Runde" throughout (${JSON.stringify([...new Set(savedLine)])})`);
const openDialogs = () => O.evaluate(() => [...document.querySelectorAll('dialog[open]')].map((d) => d.className + ': ' + d.textContent.replace(/\s+/g, ' ').trim().slice(0, 120)));
check((await ownerPhone.titles()).includes('Meine Runde') && (await openDialogs()).length === 0, 'scenario 1: To phone paired the phone and "Meine Runde" arrived on it, no extra question ' + JSON.stringify(await ownerPhone.titles()) + ' ' + JSON.stringify(await openDialogs()));
const e2 = await entry(O);
check(e2.dot && e2.phone === 'Owner phone', `paired: the 📱 status with the dot and the phone's name (${JSON.stringify(e2)})`);
// the saved, unchanged plan on the map is its own saved row („In Bearbeitung“) – no extra „Current plan“ row and no
// Save on it after the pairing moved it into the phone's folder (screenshot round 2026-11-07)
await O.click('#menuPlans');
await O.waitForSelector('#planList li[data-id]', { timeout: 10_000 }).catch(() => {});
const liveRows = await liveRow(O);
check(liveRows == null,
  `paired, saved and unchanged: the plan on the map has no Entwurf row – it is under Geplant only (Chriss 2026-12-03) (${JSON.stringify(liveRows)})`);
await O.click('#closePlans');
// (2) second visit
await O.close();
O = await open(ctxO);
await O.click('#menuPlans');
await O.waitForSelector('#planList li[data-id]', { timeout: 10_000 });
await O.fill('#planSearch', 'xyz');
await O.waitForFunction(() => document.getElementById('planList')?.textContent?.includes('Nothing called'), null, { timeout: 5_000 }).catch(() => {});
check((await O.textContent('#planList')).trim() === 'Nothing called “xyz” here', 'scenario 2: the search says when nothing fits (' + (await O.textContent('#planList')).trim() + ')');
await O.fill('#planSearch', 'MEINE runde');
await O.waitForFunction(() => document.querySelectorAll('#planList li[data-id]').length === 1, null, { timeout: 5_000 }).catch(() => {});
check(await O.locator('#planList li[data-id]').count() === 1 && !!(await listRow(O, 'Meine Runde')), 'scenario 2: the search finds "Meine Runde" (every word, any case)');
await O.click('#planSearchClear');
check((await O.inputValue('#planSearch')) === '' && await O.locator('#planList li[data-id]').count() >= 1, 'the search\'s ✕ clears it, the whole list again');
await O.fill('#planSearch', 'runde');
await replacing(O, () => O.click('#planList li:has(.name:text-is("Meine Runde")) .open'));
await O.waitForFunction(() => document.getElementById('savedLine')?.textContent?.includes('Meine Runde'), null, { timeout: 30_000 }).catch(() => {});
const before = (await ownerPhone.list()).find((x) => x.title === 'Meine Runde');
await O.click('#reverse');
await O.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 30_000 }).catch(() => {});
await sendMark(O);
await O.click('#menuSavePlan');
await answerSave(O, null);
await sent(O);
await ownerPhone.round();
const after = (await ownerPhone.list()).find((x) => x.title === 'Meine Runde');
check(!!after && JSON.stringify(after) !== JSON.stringify(before) && (await ownerPhone.titles()).filter((x) => x === 'Meine Runde').length === 1,
  'scenario 2: opened, changed, Save – the changed "Meine Runde" is on the phone (still one)');
// Speichern ▾ → Speichern unter: a second plan under a new name, the open one from then on
await O.click('#saveMore');
await O.click('#saveAsItem');
await O.waitForSelector('dialog.savename[open] #saveTitle');
check((await O.textContent('dialog.savename h2')) === 'Save as …' && (await O.inputValue('#saveTitle')) === 'Meine Runde (2)', 'Save ▾ → Save as: its own dialog, "Meine Runde (2)" proposed');
await sendMark(O);
await answerSave(O, 'Andere Runde');
await sent(O);
await ownerPhone.round();
check(JSON.stringify((await ownerPhone.titles()).filter((x) => /Runde/.test(x))) === '["Andere Runde","Meine Runde"]' && (await O.textContent('#savedLine')).includes('Andere Runde'),
  'Save as: "Andere Runde" next to "Meine Runde" (both on the phone), the new one is open');

// ---- 16b. the star both ways (owner 2026-11-13: „auch beim Planer unterstützt und mit synchronisiert“, web-sync.md):
// starred on the phone → starred here (★ on the row); starred here → with Save on the phone; a star never makes a copy –
// also when the phone renamed the route meanwhile ----
const favOf = async (P, name) => (await P.evaluate(async () => window.__sync.list())).filter((p) => p.title === name).map((p) => !!p.favourite);
const pull = async (P) => { await sendMark(P); await P.evaluate(() => window.__sync.syncNow());
  await P.waitForFunction(() => (window.__sync.status.lastSync ?? 0) > window.__sendMark, null, { timeout: 30_000 }).catch(() => {}); };
await ownerPhone.round();
const phoneCount = (await ownerPhone.list()).length;
await ownerPhone.star(await ownerPhone.idOf('Meine Runde'), true);
await ownerPhone.round();
await pull(O);
await O.click('#menuPlans');
await O.waitForSelector('#planList li[data-id]', { timeout: 10_000 });
// the activity filter starts on the planning activity: „All“ shows every row
await O.click('#planSort .actchip'); await O.click('#actFilterMenu .actpick[data-act="ALL"]'); await O.waitForTimeout(200);
const starOn = await O.evaluate(() => [...document.querySelectorAll('#planList li[data-id]:not([data-zuletzt])')].find((l) => l.querySelector('.name').textContent === 'Meine Runde')?.querySelector('.favstar')?.getAttribute('aria-pressed'));
check(JSON.stringify(await favOf(O, 'Meine Runde')) === '[true]' && starOn === 'true', `starred on the phone → ★ here, one row (${JSON.stringify(await favOf(O, 'Meine Runde'))}, star ${starOn})`);
await O.click('#planList li[data-id]:not([data-zuletzt]):has(.name:text-is("Andere Runde")) .favstar');
await O.waitForTimeout(300);
await O.click('#closePlans');
check(JSON.stringify(await favOf(O, 'Andere Runde')) === '[true]' && (await saveBtn(O)).state === 'dark', 'starred here: stored, Save dark (it goes with Save, like a rename)');
await sendMark(O);
await O.click('#menuSavePlan');
await sent(O);
await ownerPhone.round();
const onPhone = (await ownerPhone.list()).filter((x) => x.title === 'Andere Runde');
check(onPhone.length === 1 && onPhone[0].favourite === true && (await ownerPhone.list()).length === phoneCount, `starred here → ★ on the phone after Save, no copy (${onPhone.length} × favourite ${onPhone[0]?.favourite})`);
// the phone renames, the browser takes the star away before it saw the rename: the newer rename with the browser's star
await ownerPhone.rename(await ownerPhone.idOf('Meine Runde'), 'Meine Runde X');
await ownerPhone.round();
await O.evaluate(async () => { const s = window.__sync; const p = (await s.list()).find((x) => x.title === 'Meine Runde'); if (p) await s.setFavourite(p.id, false); });
await sendMark(O);
await O.click('#menuSavePlan');
if (await O.locator('dialog.savename[open]').count()) await answerSave(O, null);
await sent(O);
await ownerPhone.round();
await pull(O);
const pl = await ownerPhone.list();
const renamed = pl.filter((x) => /^Meine Runde/.test(x.title ?? ''));
check(renamed.length === 1 && renamed[0].title === 'Meine Runde X' && renamed[0].favourite === false && pl.length === phoneCount,
  `a star meeting a rename from the phone: one route, the phone's name, the browser's star – no copy (${JSON.stringify(renamed.map((x) => [x.title, x.favourite]))})`);
check(JSON.stringify(await favOf(O, 'Meine Runde X')) === '[false]' && !(await titles(O)).some((x) => /Kopie|copy/.test(x)), 'the browser agrees: "Meine Runde X", no star, no copy');

// ---- 17. the tour limit (owner 2026-11-07: 250; 2026-12-06: 500 – the shared SyncLimits, read from the engine, never typed
// in): „N of M tours“ in the Phone window, amber from 80 %; a NEW tour beyond M is refused before the name is asked (Save amber, why in its tooltip); room again
// after a delete. Seeded by the phone (its tours come over by sync) ----
const fillOf = async (P) => { await phoneWin(P); await P.waitForSelector('dialog.phone #phoneFill:not([hidden])', { timeout: 10_000 }).catch(() => {});
  const f = await P.evaluate(() => { const e = document.getElementById('phoneFill'), o = document.getElementById('phoneOver');
    return e ? { text: e.textContent.trim(), kind: e.dataset.kind, width: e.querySelector('.fillbar i').style.width, bar: e.querySelector('.fillbar').checkVisibility(),
      over: o.checkVisibility() ? o.textContent : null } : null; });
  await P.click('#closePhone'); return f; };
const toursAre = async (n) => { // one pull round brings them (a page is 200 items); once more if the first ran before the phone's last write
  for (let i = 0; i < 2 && (await status(O)).tours !== n; i++) {
    await sendMark(O); await O.evaluate(() => window.__sync.syncNow());
    await O.waitForFunction(() => (window.__sync.status.lastSync ?? 0) > window.__sendMark, null, { timeout: 120_000 }).catch(() => {});
  }
};
const seed = async (n) => { // the phone sends its outbox in batches (64 a round): rounds until nothing waits
  for (let i = 0; i < n; i++) await ownerPhone.save(`Seed ${ownerPhone.seeded = (ownerPhone.seeded ?? 0) + 1}`);
  for (let r = 0; r < 10; r++) { await ownerPhone.round(); if (JSON.parse(await call('syncState', ownerPhone.ledger)).pending === 0) break; }
};
const { max: CAP, warn: WARN } = JSON.parse(await call('syncLimits'));
await seed(WARN - 1 - (await ownerPhone.list()).length);
await toursAre(WARN - 1);
let fl = await fillOf(O);
check(fl?.text === `${WARN - 1} of ${CAP} tours` && fl.kind === 'ok' && fl.bar && fl.over === null, `${CAP} tours: the Phone window says "${WARN - 1} of ${CAP} tours" (${JSON.stringify(fl)})`);
await seed(1);
await toursAre(WARN);
fl = await fillOf(O);
check(fl?.text === `${WARN} of ${CAP} tours` && fl.kind === 'warn' && fl.width === '80%' && fl.bar && fl.over === null, `from ${WARN} (80 %) the fill is amber (${JSON.stringify(fl)})`);
await seed(CAP - WARN);
await toursAre(CAP);
fl = await fillOf(O);
check(fl?.text === `OnPath manages up to ${CAP} tours; you have ${CAP}.` && fl.kind === 'full' && !fl.bar && fl.over === 'Delete some tours to add new ones. Editing and sync keep working.',
  `at ${CAP} the amber line in the owner's words (10:39) and the fact line instead of a full bar (owner 2026-12-06) (${JSON.stringify(fl)})`);
await newPlan(O);
await openRoute(O, '#p=' + CODE);
await O.waitForFunction(() => document.getElementById('menuSavePlan')?.dataset.state === 'dark', null, { timeout: 60_000 }).catch(() => {});
await O.click('#menuSavePlan');
// the button's tooltip, not status.full: refuseTour sets full before its line (say), the button follows both
await O.waitForFunction(() => { const b = document.getElementById('menuSavePlan'); return b?.dataset.state === 'full' && !!b.title; }, null, { timeout: 10_000 }).catch(() => {});
sb = await saveBtn(O);
check(sb.state === 'full' && sb.title === `${CAP} tours on the phone – delete some first.` && await O.locator('dialog.savename[open]').count() === 0
  && (await ownerPhone.list()).length === CAP, `the ${CAP + 1}st tour is refused before its name is asked: Save amber, "${CAP} tours on the phone – …" (${JSON.stringify(sb)})`);
// a good sync round right after the refusal keeps the line (train 2026-12-08: a round's say('') cleared it, the tooltip was empty)
await O.evaluate(() => window.__sync.syncNow());
await waitUntil(async () => (await saveBtn(O)).state === 'full');
sb = await saveBtn(O);
check(sb.state === 'full' && sb.title === `${CAP} tours on the phone – delete some first.`, `a sync round after the refusal keeps Save amber with its line (${JSON.stringify(sb)})`);
await ownerPhone.remove(await ownerPhone.idOf('Seed 1'));
await ownerPhone.round();
await toursAre(CAP - 1);
await waitUntil(async () => (await saveBtn(O)).state !== 'full'); // as above: the button follows a moment after the count
const roomO = { full: (await status(O)).full, save: (await saveBtn(O)).state };
check(!roomO.full && roomO.save !== 'full', `a tour deleted on the phone: room again, Save no longer amber (${JSON.stringify(roomO)})`);
await O.click('#menuSavePlan');
await answerSave(O, 'Tour last');
await until(O, async () => (await window.__sync.list()).some((p) => p.title === 'Tour last'));
await O.waitForFunction((n) => window.__sync.status.tours === n, CAP, { timeout: 10_000 }).catch(() => {}); // the count follows the save a moment later
check((await status(O)).tours === CAP, `the ${CAP}th tour may be saved`);
await ctxO.close();

// ---- 18. kept places (owner 2026-11-15 „Ja, mit Abgleich“, web-sync.md): a place kept in the browser before the
// pairing joins the phone, the phone's Zuhause comes here; ★ here → the phone with the next round (no Save); unkeep both
// ways; two homes at once (the first stays Zuhause, the other a favourite everywhere); an unreadable store here never
// deletes the phone's places – they come back. The page's kept store is reached through the sync (window.__sync.places).
const HUT = 'n:4711\tLeiter Alm\talpine_hut\t\t46.689000\t11.140000\t1522\t\tPOI\t\t\t';
const PEAK = 'n:12\tMutspitze\tpeak\t\t46.720300\t11.125100\t2295\t\tPOI\t\t\t';
const CAFE = 'n:77\tWaldcafé\tcafe\t\t46.700000\t11.150000\t\t\tPOI\t\t\t';
const HOME1 = 'addr:1\tHauptstraße 3\taddress\t\t46.671200\t11.150000\t\t\tPOI\t\tAlgund\t';
const HOME2 = 'addr:2\tBahnhofstraße 1\taddress\t\t46.665000\t11.159000\t\t\tPOI\t\t\t';
const nameOf = (l) => (l ? l.split('\t')[1] : null);
const placesPhone = await new Phone('Places phone').init();
placesPhone.kept = { home: HOME1, favourites: [] };
const ctxK = await browser.newContext({ viewport: { width: 1280, height: 800 } });
let K = await open(ctxK);
const keptK = () => K.evaluate(() => window.__sync.places.list());
const keptDo = (op, line) => K.evaluate(([o, l]) => window.__sync.places[o](l), [op, line]);
const kNames = async () => { const k = await keptK(); return { home: nameOf(k.home), favs: k.favourites.map(nameOf) }; };
const pNames = () => ({ home: nameOf(placesPhone.kept.home), favs: placesPhone.kept.favourites.map(nameOf) });
/** The phone's passes until [pred] holds (the browser's round runs by itself a moment after a change). */
const phoneUntil = async (pred) => { for (let end = Date.now() + 30_000; Date.now() < end;) { await placesPhone.round(); if (pred()) return true; await new Promise((r) => setTimeout(r, 300)); } return false; };
const browserUntil = async (pred) => { for (let end = Date.now() + 30_000; Date.now() < end;) { await pull(K); if (pred(await kNames())) return true; await new Promise((r) => setTimeout(r, 300)); } return false; };
await K.evaluate(() => { window.__sync.placesDelayMs = 200; });
await keptDo('keep', HUT);
check(JSON.stringify(await kNames()) === '{"home":null,"favs":["Leiter Alm"]}', 'not paired: ★ Leiter Alm kept in this browser only');
const pk = await showCode(K);
await placesPhone.pairDirect(pk.code);
await K.waitForFunction(() => window.__sync.status.paired && window.__sync.status.lastSync, null, { timeout: 30_000 }).catch(() => {});
await K.click('#closePair').catch(() => {});
check(await phoneUntil(() => pNames().favs.includes('Leiter Alm')), `pairing: the place kept in the browser before joins the phone (${JSON.stringify(pNames())})`);
const hutItem = (await placesPhone.placeItems()).find((i) => i.place === HUT);
check(hutItem && !hutItem.deleted && hutItem.id === 'COgvE3Dj8pbgW9pnl8DPxw', `the phone reads the item: kind 5, the app's line, the app's id (${JSON.stringify(hutItem)})`);
check(await browserUntil((k) => k.home === 'Hauptstraße 3'), `the phone's Zuhause arrives here (${JSON.stringify(await kNames())})`);
// ★ here after the pairing: with the next round, no Save
const saveState = await K.evaluate(() => document.getElementById('menuSavePlan')?.dataset.state);
await keptDo('keep', PEAK);
check(await phoneUntil(() => pNames().favs.includes('Mutspitze')), `★ Mutspitze here → on the phone with the next round, no Save (${JSON.stringify(pNames())})`);
check(await K.evaluate(() => document.getElementById('menuSavePlan')?.dataset.state) === saveState, 'a kept place is no route: Save stays as it was');
// unkeep both ways
placesPhone.kept.favourites = placesPhone.kept.favourites.filter((l) => l !== HUT);
await placesPhone.round();
check(await browserUntil((k) => !k.favs.includes('Leiter Alm')), `☆ Leiter Alm off on the phone → gone here (${JSON.stringify(await kNames())})`);
await keptDo('unkeep', PEAK);
check(await phoneUntil(() => !pNames().favs.includes('Mutspitze')), `☆ Mutspitze off here → gone on the phone (${JSON.stringify(pNames())})`);
check((await placesPhone.placeItems()).some((i) => i.deleted && i.place === PEAK), 'the phone reads its tombstone, carrying the line');
// two homes at once: the phone's reaches the mailbox first and stays Zuhause; the browser's stays a favourite everywhere
await K.evaluate(() => { window.__sync.placesDelayMs = 600_000; });
await keptDo('setHome', CAFE);
placesPhone.kept.home = HOME2;
await placesPhone.round();
await K.evaluate(() => { window.__sync.placesDelayMs = 200; });
check(await browserUntil((k) => k.home === 'Bahnhofstraße 1' && k.favs.includes('Waldcafé')),
  `two homes at once: here the phone's Bahnhofstraße 1 is Zuhause, Waldcafé stays a favourite (${JSON.stringify(await kNames())})`);
check(await phoneUntil(() => pNames().home === 'Bahnhofstraße 1' && pNames().favs.includes('Waldcafé')),
  `… and on the phone the same (${JSON.stringify(pNames())})`);
// an unreadable store here: nothing is sent as a delete; the phone's places come back into it
const phoneBefore = JSON.stringify(pNames());
const tombsBefore = (await placesPhone.placeItems()).filter((i) => i.deleted).length;
await K.evaluate(() => localStorage.setItem('onpath.keptPlaces', '{"v":1,"home":'));
await K.reload();
await K.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
check(await browserUntil((k) => k.home === 'Bahnhofstraße 1' && k.favs.includes('Waldcafé')),
  `an unreadable store: the phone's places come back here (${JSON.stringify(await kNames())})`);
await placesPhone.round();
check(JSON.stringify(pNames()) === phoneBefore && (await placesPhone.placeItems()).filter((i) => i.deleted).length === tombsBefore,
  `an unreadable store: nothing deleted on the phone (${JSON.stringify(pNames())})`);
const stored = await K.evaluate(() => { try { return JSON.parse(localStorage.getItem('onpath.keptPlaces')); } catch { return null; } });
check(stored && !stored.restore && stored.home === HOME2, `the store is written again, restored (${JSON.stringify(stored)})`);
await ctxK.close();

// ---- 15. Chriss's first install (2026-12-13): a route saved on the phone and one in the browser before the first pairing;
//      the phone's hello comes up before its route and the browser reads in between. The phone's route still comes within
//      seconds (not the minute's tick), and the browser's route the phone fetched in the same minute is not counted as
//      missing on the phone (the host's appRev, exact – not the minute of appSeen) ----
{
  const ctxF = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const F = await open(ctxF);
  await F.evaluate((c) => window.__sync.save(c, 'Browserroute'), CODE);
  const ph = await new Phone('Pixel 9').init();
  await ph.save('Handyroute');
  const pf = await showCode(F);
  // the app's first pass, cut after its hello (with its tour count, field 14): the rest follows below
  ph.pair = pf.code; ph.ledger = await call('syncRebase', ph.ledger, 0);
  ph.ledger = await call('syncHelloTours', ph.ledger, ph.device, ph.name, Date.now(), 1, 1);
  const kf = await ph.keys();
  const r0 = await box('GET', kf.mailbox, kf.token, { since: 0 });
  const out0 = await call('syncApply', ph.ledger, ph.pair, r0.json.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n'), r0.json.rev);
  ph.ledger = out0.slice(0, out0.lastIndexOf('#bad '));
  for (const line of (await call('syncOutboxOf', ph.ledger, ph.pair, rnd(12 * 4), await call('syncHelloId', ph.device))).split('\n').filter(Boolean)) {
    const [id, base, blob, sentBytes] = line.split(' ');
    const w = await box('PUT', kf.mailbox, kf.token, { path: '/' + id, body: Buffer.from(blob, 'base64url'), base });
    ph.ledger = await call('syncAcked', ph.ledger, sentBytes, w.json.rev);
  }
  await F.waitForFunction(() => window.__sync.status.paired && window.__sync.status.phone === 'Pixel 9', null, { timeout: 30_000 }).catch(() => {});
  await F.click('#closePair').catch(() => {});
  await F.waitForFunction(() => window.__sync.status.pending === 0, null, { timeout: 30_000 }).catch(() => {});
  check(JSON.stringify(await titles(F)) === '["Browserroute"]', `the browser read the phone's hello before its route (${JSON.stringify(await titles(F))})`);
  await ph.round(); // the rest of the phone's first pass: its route up, the browser's route down
  check(JSON.stringify(await ph.titles()) === '["Browserroute","Handyroute"]', `the phone has both routes (${JSON.stringify(await ph.titles())})`);
  const t0 = Date.now();
  const came = await until(F, async () => (await window.__sync.list()).some((x) => x.title === 'Handyroute'), null, { timeout: 15_000 });
  check(came, `the phone's route reaches the browser within seconds, not only with the minute's tick (${Math.round((Date.now() - t0) / 1000)} s)`);
  await syncNow(F);
  const fe = await entry(F);
  check((await status(F)).notOnPhone === 0 && fe.sub === word('web_pill_all_on_phone'),
    `the phone fetched the browser's route in the same minute: the pill says it is connected, no tour counted as missing (${JSON.stringify(fe.sub)})`);
  await ctxF.close();
}

// ---- 16. The same first install, the phone's route up before the browser looks: nothing of the phone is awaited any more when
//      the folder opens – the browser's own route still is, on the phone. Once the phone fetched it the pill goes within
//      seconds by itself (found while checking the phone's follow-up, 2026-12-13: it stayed until the minute's tick) ----
{
  const ctxG = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const G = await open(ctxG);
  await G.evaluate((c) => window.__sync.save(c, 'Browserroute'), CODE);
  const ph = await new Phone('Pixel 9').init();
  await ph.save('Handyroute');
  const pg = await showCode(G);
  await ph.pairDirect(pg.code); // hello and route in one pass
  await G.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
  await G.click('#closePair').catch(() => {});
  await G.waitForFunction(() => window.__sync.status.pending === 0, null, { timeout: 30_000 }).catch(() => {});
  await G.waitForTimeout(4_000); // stays off: the phone's next pass is seconds away, the browser's rounds right after the pairing are over
  check((await status(G)).notOnPhone === 1, `the browser's route is up, the phone has not fetched it yet (${(await status(G)).notOnPhone})`);
  await ph.round(); // the phone's follow-up pass
  check((await ph.titles()).includes('Browserroute'), `the phone has it (${JSON.stringify(await ph.titles())})`);
  const t0 = Date.now();
  const gone = await until(G, () => window.__sync.status.notOnPhone === 0, null, { timeout: 15_000 });
  check(gone, `the pill that a tour is missing there goes within seconds, not only with the minute's tick (${Math.round((Date.now() - t0) / 1000)} s)`);
  const ge = await entry(G);
  check(ge.sub === word('web_pill_all_on_phone'), `it says connected (${JSON.stringify(ge.sub)})`);
  await ctxG.close();
}

// ---- 17. No flood of requests (Chriss 2026-12-13): the phone paired and went away. The quick rounds get slower and end after two
//      minutes; from then on only the 30 s tick. The page's clock is moved, the host counts the browser's calls ----
{
  const ctxH = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  await ctxH.clock.install();
  const H = await open(ctxH);
  await H.evaluate((c) => window.__sync.save(c, 'Browserroute'), CODE);
  const ph = await new Phone('Pixel 9').init();
  const p17 = await showCode(H);
  await ph.pairDirect(p17.code);
  await H.waitForFunction(() => window.__sync.status.paired, null, { timeout: 30_000 }).catch(() => {});
  await H.click('#closePair').catch(() => {});
  let calls = 0;
  H.on('request', (r) => { if (r.url().includes('/sync/v1/')) calls++; });
  /** [s] seconds of the page's clock, a second at a time; every round that starts is over before the next second. */
  const pass = async (s) => { for (let i = 0; i < s; i++) { await H.clock.fastForward(1000); await H.evaluate(() => navigator.locks.request('onpath-plans', async () => {})); } };
  await pass(125);
  const first = calls;
  check(first >= 10 && first <= 30, `the phone stays away: the browser follows it for two minutes with at most 30 calls (${first})`);
  calls = 0;
  await pass(300);
  // the 30 s tick (captain 2026-12-13), plus the pill's „in about a minute“ rounds every 15 s up to 3 min after they began
  // (the page's clock is moved, the host's is not: the phone counts as here a moment ago)
  check(calls >= 5 && calls <= 20, `then only the 30 s tick (and the 15 s of „in about a minute“ until its 3 minutes are over): five minutes, ${calls} calls`);
  check((await status(H)).notOnPhone === 1, 'the pill still says what is missing on the phone');
  await ctxH.close();
}

// ---- 19. the pill says when a tour reaches the phone (Chriss 2026-12-13, variant A, /mnt/project-files/sync-pille-ux):
//      (a) the phone was here within 2 minutes → „N tours reach the phone in about a minute“ with a quiet wait ring, the
//      browser asks every 15 s; the phone reads → (c) „All tours on the phone“ within ~15 s, no click; (b) the phone away
//      long → „N tours arrive next time OnPath opens“ ----
{
  const ctxG = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const G = await open(ctxG);
  const ph = await new Phone('Pixel 10').init();
  const pg = await showCode(G);
  await ph.pairDirect(pg.code);
  await G.waitForFunction(() => window.__sync.status.paired && window.__sync.status.phone === 'Pixel 10', null, { timeout: 30_000 }).catch(() => {});
  await G.click('#closePair').catch(() => {});
  await ph.round();
  await syncNow(G);
  const pill = () => G.evaluate(() => { const sub = document.querySelector('#syncBadge .sub');
    const ring = getComputedStyle(sub, '::before');
    return { text: sub.textContent, state: sub.dataset.state ?? '', anim: ring.animationName, dur: parseFloat(ring.animationDuration) || 0 }; });
  let pl = await pill();
  check(pl.state === 'done' && pl.text === word('web_pill_all_on_phone'), `nothing waits: (c) „all tours on the phone“ (${JSON.stringify(pl)})`);
  // (a): the phone was just here; a route saved and sent
  await G.evaluate((c) => window.__sync.save(c, 'Bald'), CODE);
  await G.evaluate(() => window.__sync.sendAll());
  pl = await pill();
  const soon1 = plural('web_pill_soon', 'one').replace('%1$d', '1');
  check(pl.state === 'soon' && pl.text === soon1, `the phone was here a moment ago: (a) „${soon1}“ (${JSON.stringify(pl)})`);
  check(pl.anim !== 'none' && pl.dur >= 1, `(a): a quiet wait ring – turning slowly, no blink (${JSON.stringify(pl)})`);
  // the phone reads (its once-a-minute fetch): the pill turns to (c) by itself – the browser asks every 15 s in (a)
  await ph.round();
  const t0 = Date.now();
  const done = await until(G, () => document.querySelector('#syncBadge .sub')?.dataset.state === 'done', null, { timeout: 25_000 });
  check(done && Date.now() - t0 <= 20_000, `the phone read it: (c) by itself within ~15 s, no click (${Math.round((Date.now() - t0) / 1000)} s, ${JSON.stringify(await pill())})`);
  // (b): the phone away for long (its last visit 10 minutes ago); another route sent
  { const kp = await ph.keys(); await box('GET', kp.mailbox, kp.token, { since: 0 }, Date.now() - 10 * 60_000); }
  await syncNow(G);
  await G.evaluate((c) => window.__sync.save(c, 'Später'), CODE);
  await G.evaluate(() => window.__sync.sendAll());
  pl = await pill();
  const later1 = plural('web_pill_next_open', 'one').replace('%1$d', '1');
  check(pl.state === 'later' && pl.text === later1, `the phone away for long: (b) „${later1}“ (${JSON.stringify(pl)})`);
  await ctxG.close();
}

// a made-up pairing link on a freshly loaded engine (its own process: a small stack, Wasm's slow tier)
check(spawnSync(process.execPath, [path.join(here, 'pairlink-engine.mjs')], { stdio: 'inherit' }).status === 0, 'a long made-up pairing link is plainly no code');

await browser.close(); server.close();
const real = errors.filter((e) => !/status of (404|409|410|429|507)/.test(e) && !/ERR_INTERNET_DISCONNECTED|Failed to fetch/.test(e) && !/^\[Problems\] (INFO|WARN|TRACE) /.test(e));
if (real.length) { console.log('errors:', real); fails.push('page errors'); }
console.log(fails.length ? `FAILED: ${fails.length}` : 'all ok');
process.exit(fails.length ? 1 : 0);
