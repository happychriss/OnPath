// Pairing refuses above the tour limit (SyncLimits – 500 since 2026-12-06 13:21; owner 2026-12-06 09:40, then 250: „250 touren sind hart und gelten für beide zusammen. der browser
// schickt die fehlermeldung beim koppeln und lehnt die kopplung ab, bis 250 unterschritten ist“): browser + phone together,
// twins once. 251 → refused, nothing merged, nothing sent, both keep their tours, the phone does not see this browser as
// connected; 250 → paired as ever; 371 tours of earlier phones back in the list (joinHidden) + a phone → refused with the
// same sentence, neither openFolder nor adopt; an already paired phone (JOIN, its mailbox read whole) → the exact number.
// Fake host (the real sync.js on a fake D1) and fake phones (the shared sync code in the engine). Usage: node test/pairing-cap-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { chromium } from '@playwright/test';
import { serve } from './serve.mjs';
import { handleSync, LIMITS } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { replacing } from './replaceask.mjs';

const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)
const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = path.resolve(process.argv[2] ?? '/home/user/build/routing-test/segments');
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1(), SYNC_NEW_PER_IP_DAY: '100' }; // many pairings from one IP in this test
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
    more: !!document.getElementById('phoneMore')?.getClientRects().length }; });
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


/**
 * A phone that writes like the app (SyncRound: [WRITES_PER_ROUND] = 30 items per pass, [MAX_PASSES] = 2 per round, the hello
 * first): a phone with many tours uploads them over several rounds – the browser sees only part of them at first.
 */
class AppPhone extends Phone {
  /** The app's hello says how many tours it holds (field 14, PlanSyncPass.run). */
  async pairDirect(code, says = null) {
    this.pair = code; this.ledger = await call('syncRebase', this.ledger, 0);
    this.ledger = await call('syncHelloTours', this.ledger, this.device, this.name, Date.now(), 1, says ?? (await this.list()).length);
    await this.round();
  }
  async roundOnly() {
    const k = await this.keys();
    for (let pass = 0; pass < 2; pass++) {
      const since = JSON.parse(await call('syncState', this.ledger)).since;
      let r = await box('GET', k.mailbox, k.token, { since });
      if (r.status === 404) { await box('POST', k.mailbox, k.token); r = await box('GET', k.mailbox, k.token, { since }); }
      if (r.status !== 200) return r.status;
      const out = await call('syncApply', this.ledger, this.pair, r.json.items.map((i) => `${i.id} ${i.rev} ${i.blob}`).join('\n'), r.json.rev);
      this.ledger = out.slice(0, out.lastIndexOf('#bad '));
      const lines = (await call('syncOutbox', this.ledger, this.pair, rnd(12 * 64))).split('\n').filter(Boolean).slice(0, 30);
      if (!lines.length) return 200;
      for (const line of lines) {
        const [id, base, blob, sent] = line.split(' ');
        const w = await box('PUT', k.mailbox, k.token, { path: '/' + id, body: Buffer.from(blob, 'base64url'), base });
        if (w.status !== 200) continue;
        this.ledger = await call('syncAcked', this.ledger, sent, w.json.rev);
      }
    }
    return 200;
  }
}
// the limit from the shared SyncLimits (the engine's syncLimits – 500 since 2026-12-06, was 250): every case below is written
// against it, never a number typed in
const M = JSON.parse(await call('syncLimits')).max;
console.log(`   (the tour limit: ${M})`);
const SENTENCE = { de: new RegExp(`^OnPath verwaltet bis zu ${M} Touren für dich\\. Lösche (Touren|1 Tour|\\d+ Touren) im Browser oder auf dem Handy, um aufzuräumen\\.$`),
  en: new RegExp(`^OnPath manages up to ${M} tours for you\\. Delete (tours|1 tour|\\d+ tours) in the browser or on the phone to tidy up\\.$`) };
const NONE = 'none';
/** A fresh browser holding [n] tours in Without phone (and, with [old], [old] tours in a hidden folder of an earlier phone). */
async function browserWith(n, old = 0) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const P = await open(ctx);
  await P.evaluate(async ([code, n, old, dev]) => {
    const s = window.__sync, st = s.store, e = s.engine;
    const id = () => (Math.random().toString(36).slice(2) + Math.random().toString(36).slice(2) + 'AAAAAAAAAAAAAAAAAAAAAA').replace(/[^A-Za-z0-9]/g, 'A').slice(0, 22);
    const make = async (k, label, device) => { let led = ''; for (let i = 0; i < k; i++) led = await e.call('syncSaveRouted', led, await e.call('syncNewId', id()), code, `${label} ${i}`, Date.now() - 86_400_000 + i, device); return led; };
    const me = await s.device();
    if (n) await st.set('fach:none:ledger', await make(n, 'Browser', me));
    if (old) {
      await st.set('fach:oldphone:ledger', await make(old, 'Alte Tour', dev));
      const dir = JSON.parse((await st.get('folders')) ?? '{"open":"none","list":[]}');
      dir.list.push({ key: 'oldphone', name: 'Pixel 7', mailbox: null, pairedAt: 1, seen: null });
      await st.set('folders', JSON.stringify(dir));
    }
  }, [CODE, n, old, old ? (await new Phone('Pixel 7').init()).device : '']);
  await P.reload();
  await P.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
  return { P, ctx };
}
async function phoneWith(n, name = 'Pixel 8', app = false, label = `${name} Tour`) {
  const ph = await (app ? new AppPhone(name) : new Phone(name)).init();
  for (let i = 0; i < n; i++) await ph.save(`${label} ${i}`);
  return ph;
}
const listCount = (P) => P.evaluate(async () => (await window.__sync.list()).length);
const pairText = (P) => P.evaluate(() => document.querySelector('dialog.pair[open] #pairBody')?.textContent.trim() ?? '');

/** Pairs [ph] (not paired before) with [P]'s code; returns what both sides show afterwards. */
async function pairDirect(P, ph) {
  const c = await showCode(P);
  await ph.pairDirect(c.code);
  // the browser's next rounds see the phone's hello (and the routes the phone uploaded); a few more phone rounds
  for (let r = 0; r < 4; r++) { await P.evaluate(() => window.__sync.syncNow()); await P.waitForTimeout(800); await ph.round(); }
  await P.waitForTimeout(1000);
  return {
    paired: await P.evaluate(() => window.__sync.status.paired),
    text: await pairText(P),
    browserTours: await listCount(P),
    phoneTours: (await ph.titles()).length,
    phoneSees: JSON.parse(await call('syncDevices', ph.ledger, ph.device)),
  };
}

// 1. (M − 50) + 51 = M + 1: refused
{
  const { P, ctx } = await browserWith(M - 50);
  const ph = await phoneWith(51);
  const r = await pairDirect(P, ph);
  check(!r.paired, `${M + 1} (${M - 50} here + 51 on the phone): the pairing is refused (${JSON.stringify({ paired: r.paired })})`);
  check(SENTENCE.en.test(r.text), `251: the pairing window says the sentence („${r.text}“)`);
  check(r.browserTours === M - 50 && r.phoneTours === 51, `${M + 1}: nothing merged, nothing sent – browser ${r.browserTours}, phone ${r.phoneTours}`);
  check(r.phoneSees.length === 0, `251: the phone does not see this browser as connected (${JSON.stringify(r.phoneSees)})`);
  await ctx.close();
}
// 2. (M − 50) + 50 = M: paired as ever
{
  const { P, ctx } = await browserWith(M - 50);
  const ph = await phoneWith(50);
  const r = await pairDirect(P, ph);
  check(r.paired && r.phoneSees.length === 1, `${M} (${M - 50} + 50): paired as ever (${JSON.stringify({ paired: r.paired, sees: r.phoneSees.length, text: r.text.slice(0, 60) })})`);
  await ctx.close();
}
// 3. M + 121 tours of an earlier phone back in the list + a phone with 1 tour: refused with the same sentence, no adopt
{
  const OLD = M + 121;
  const { P, ctx } = await browserWith(0, OLD);
  const before = await listCount(P);
  const ph = await phoneWith(1);
  const r = await pairDirect(P, ph);
  check(before === OLD && !r.paired, `${OLD} back in the list + 1 on the phone: refused (${JSON.stringify({ before, paired: r.paired })})`);
  check(SENTENCE.en.test(r.text), `${OLD} + 1: the same sentence, not silence („${r.text}“)`);
  check(r.browserTours === OLD && r.phoneTours === 1 && r.phoneSees.length === 0, `${OLD} + 1: neither openFolder nor adopt – browser ${r.browserTours}, phone ${r.phoneTours}, phone sees ${r.phoneSees.length}`);
  await ctx.close();
}
// 4. an already paired phone (JOIN): its mailbox is read whole – the number is certain: 100 here + (M − 90) there → „Delete 10 tours“
{
  const ctxX = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const X = await open(ctxX);
  const ph = await phoneWith(M - 90);
  const cx = await showCode(X);
  await ph.pairDirect(cx.code);
  for (let r = 0; r < 8; r++) await ph.round(); // all up
  const { P, ctx } = await browserWith(100);
  const c = await showCode(P);
  check((await ph.redirect(c.code)) === 200, 'JOIN: the paired phone answers the new code with its own');
  for (let r = 0; r < 3; r++) { await P.evaluate(() => window.__sync.syncNow()); await P.waitForTimeout(800); }
  const text = await pairText(P);
  check(!(await P.evaluate(() => window.__sync.status.paired)) && text === `OnPath manages up to ${M} tours for you. Delete 10 tours in the browser or on the phone to tidy up.`,
    `${M + 10} via JOIN (100 here + ${M - 90} on the phone): refused with the exact number („${text}“)`);
  check((await listCount(P)) === 100 && (await ph.titles()).length === M - 90, `JOIN: nothing merged – browser 100, phone ${M - 90}`);
  await ctx.close(); await ctxX.close();
}
// 5. a first pairing of a phone that writes like the app (30 per pass, 2 passes a round): 100 here + (M + 50) there → refused too
{
  const { P, ctx } = await browserWith(100);
  const BIG = M + 50;
  const ph = await phoneWith(BIG, 'Pixel 8', true);
  const r = await pairDirect(P, ph);
  const seen = [];
  for (let t = 0; t < 8; t++) { await ph.round(); await P.evaluate(() => window.__sync.syncNow()); await P.waitForTimeout(600); seen.push(await listCount(P)); }
  console.log(`   (first pairing, app-like phone: paired ${r.paired}, browser list over the next rounds ${seen.join(' → ')}, phone ${(await ph.titles()).length}, save ${await P.evaluate(() => document.getElementById('menuSavePlan').dataset.state)}, line „${await P.evaluate(() => window.__sync.status.message)}“)`);
  check(!r.paired && seen.every((n) => n === 100), `first pairing 100 + ${BIG}, the phone uploading 60 a round: refused, nothing merged (paired ${r.paired}, browser list ${seen.join(' → ')})`);
  check(SENTENCE.en.test(await pairText(P)), `100 + ${BIG}: the pairing window says the sentence („${await pairText(P)}“)`);
  check((await ph.titles()).length === BIG && JSON.parse(await call('syncDevices', ph.ledger, ph.device)).length === 0, `100 + ${BIG}: the phone keeps its ${BIG} and does not see this browser as connected`);
  await ctx.close();
}
// 6. the same, under the limit by the hello's count: 100 + (M − 130) (the phone says it before they all came up) → paired at once
{
  const { P, ctx } = await browserWith(100);
  const ph = await phoneWith(M - 130, 'Pixel 8', true);
  const r = await pairDirect(P, ph);
  check(r.paired && r.phoneSees.length === 1, `first pairing 100 + ${M - 130}, app-like phone: paired (${JSON.stringify({ paired: r.paired, sees: r.phoneSees.length, text: r.text.slice(0, 60) })})`);
  await ctx.close();
}
// 7. M − 200 here + the same M − 200 on the phone (twins: a phone unpaired and paired again): 150 together – the browser waits until
//    all came up, counts the twins once and pairs; never refused on the sum of both counts
{
  const T = M - 200;
  const { P, ctx } = await browserWith(T);
  const ph = await phoneWith(T, 'Pixel 8', true, 'Browser');
  const c = await showCode(P);
  await ph.pairDirect(c.code);
  let paired = false, refused = null;
  for (let t = 0; t < 20 && !paired && !refused; t++) {
    await P.evaluate(() => window.__sync.syncNow()); await P.waitForTimeout(800); await ph.round();
    paired = await P.evaluate(() => window.__sync.status.paired); refused = await P.evaluate(() => window.__sync.status.refused);
  }
  check(paired && !refused, `${T} + the same ${T} (twins): paired once all came up (${JSON.stringify({ paired, refused, text: (await pairText(P)).slice(0, 80) })})`);
  await ctx.close();
}
// 8. the hello says more than ever comes up (tours deleted on the phone after its hello was stored, a track the server refuses
//    for good, a full mailbox – 507): after STALL_MS (2 minutes) and 2 rounds without a new phone tour the browser decides on
//    what it read (captain 2026-12-06: never wait without end). Above the limit, what is read is refused at once anyway.
for (const [here, says, comes] of [[100, M + 50, 120], [M - 240, 300, 180]]) {
  const { P, ctx } = await browserWith(here);
  const ph = await phoneWith(comes, 'Pixel 8', true);
  const c = await showCode(P);
  await ph.pairDirect(c.code, says);
  // the page's clock runs 30 s on per round once the phone is quiet
  await P.evaluate(() => { const real = Date.now.bind(Date); let off = 0; Date.now = () => real() + off; window.__later = (ms) => { off += ms; }; });
  let paired = false, rounds = 0;
  for (; rounds < 30 && !paired; rounds++) {
    if (rounds < 4) await ph.round(); else await P.evaluate(() => window.__later(30_000));
    await P.evaluate(() => window.__sync.syncNow());
    paired = await P.evaluate(() => window.__sync.status.paired);
  }
  const quiet = Math.max(0, rounds - 4);
  check(paired && !(await P.evaluate(() => window.__sync.status.refused)) && quiet >= 4,
    `the phone says ${says}, ${comes} come up, ${here} here: paired on what is read once nothing came for 2 minutes (${JSON.stringify({ paired, quietRounds: quiet })})`);
  await ctx.close();
}
console.log(fails.length ? `\n${fails.length} FAILED` : '\nall ok');
await browser.close(); server.close(); process.exit(fails.length ? 1 : 0);
