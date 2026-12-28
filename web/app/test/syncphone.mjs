// What the smokes of the plan sync share: the page's Save, My routes, Phone window and pairing dialog driven as a person
// does, and a fake phone – the app's own shared sync code in the engine of an idle page – against the real host code.
//   const { open, showCode, call, rnd, box, Phone } = await syncPhones({ url, browser, check, errors, env });
import crypto from 'node:crypto';
import { handleSync } from '../../host/src/sync.js';
import { replacing } from './replaceask.mjs';
import { watchErrors } from './harness.mjs';

export const CODE = 'AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU'; // Hike T3, Meran → Vellau (PlanCodeTest)

/** Polls [fn] in the page until it is truthy (async predicates – waitForFunction does not wait for their promise). */
export async function until(P, fn, arg = null, opts = {}) {
  const end = Date.now() + (opts.timeout ?? 30_000);
  while (Date.now() < end) { if (await P.evaluate(fn, arg).catch(() => false)) return true; await new Promise((r) => setTimeout(r, 250)); }
  return false;
}
export const titles = (P, folder) => P.evaluate(async (f) => (await window.__sync.list(f ?? undefined)).map((x) => x.title).sort(), folder ?? null);
export const syncNow = (P) => P.evaluate(() => window.__sync.syncNow());
export const status = (P) => P.evaluate(() => ({ ...window.__sync.status }));
/** A plan bar entry: inline on a wide screen, behind Plan ▾ at phone width. */
export const menu = async (P, id) => { if (await P.isVisible('#menuBtn')) await P.click('#menuBtn'); await P.click(id); };
// the Phone window: paired the 📱 status itself (owner 2026-11-06); phone width through Plan ▾ → Phone. Not paired on a wide
// screen „To phone“ has no ▾ any more (Chriss 2026-12-09): it opens the pairing at once (pairStart)
export const phoneWin = async (P) => {
  if (await P.isVisible('#menuBtn')) { await P.click('#menuBtn'); await P.click(await P.isVisible('#menuPhone') ? '#menuPhone' : '#syncBadge'); }
  else await P.click('#syncBadge');
};
/** Pairing, not paired: the pairing dialog – straight from „To phone“ (wide), through the Phone window's „Pair phone“ (phone width). */
export const pairStart = async (P) => {
  await phoneWin(P);
  if (await P.waitForSelector('dialog.phone[open] #pairPhone', { timeout: 3_000 }).then(() => true, () => false)) await P.click('dialog.phone #pairPhone');
};
/** "To phone" (the plan bar): its label (paired: the phone's name), the second line ("synced …"), title, dot. */
export const entry = (P) => P.evaluate(() => { const b = document.getElementById('syncBadge'), d = b.querySelector('.syncdot'), sub = b.querySelector('.sub');
  const line = sub.hidden ? '' : sub.textContent;
  const l = b.querySelector('.lbl');
  return { label: l.textContent.trim(), shown: l.getClientRects().length > 0, sub: line, phone: b.classList.contains('paired') ? l.textContent.trim() : '', title: b.title, dot: !d.hidden, kind: d.dataset.kind,
    more: !!document.getElementById('phoneMore')?.getClientRects().length, mini: !!document.getElementById('syncNowMini')?.getClientRects().length }; });
/** The header's Save (§14.6): its state (dark / done / empty / full), label, whether it is filled, and that no hint is beside it. */
export const saveBtn = (P) => P.evaluate(() => { const b = document.getElementById('menuSavePlan');
  return { state: b.dataset.state, label: b.textContent.trim(), phone: !!b.querySelector('.savephone'), unsaved: b.classList.contains('unsaved'), filled: getComputedStyle(b).backgroundColor === 'rgb(36, 95, 70)' /* the bar's green (Chriss 2026-12-10) */,
    disabled: b.disabled, title: b.title, hint: !!document.getElementById('saveHint') || /Not saved on the phone/.test(document.getElementById('header').textContent) }; });
/** Save's name dialog (owner 2026-10-31: every Save asks): waits for it, types [name] (null = keep the proposal), Save. */
export async function answerSave(P, name) {
  await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
  if (name != null) await P.fill('#saveTitle', name);
  await P.click('#saveOk');
}
/** Renames the open saved route: Save, the dialog shows its name, [name], Save (overwrite + rename). */
export async function renameOpen(P, name) {
  await P.click('#menuSavePlan');
  await answerSave(P, name);
  await until(P, async (n) => (await window.__sync.list()).some((p) => p.title === n), name);
}
/** Save → the phone is done: a sync round ended after [sendMark] and nothing waits any more. Waiting for pending === 0
 *  alone passed too early – the page's status still showed the count from before the save (CI 2026-11-05). */
export const sendMark = (P) => P.evaluate(() => { window.__sendMark = window.__sync.status.lastSync ?? 0; });
export const sent = (P) => P.waitForFunction(() => (window.__sync.status.lastSync ?? 0) > window.__sendMark && window.__sync.status.pending === 0
  && !window.__sync.status.full, null, { timeout: 30_000 }).catch(async () => console.log('  (no send round seen after Save:', JSON.stringify(await P.evaluate(() => window.__sync.status)) + ')'));
/** The shown (new) route saved as [name]: Save, the dialog, [name], Save (paired, that also sends). */
export async function saveAs(P, name) {
  const n = (await P.evaluate(async () => (await window.__sync.list()).length));
  await P.click('#menuSavePlan');
  await answerSave(P, name);
  await until(P, async (k) => (await window.__sync.list()).length > k, n);
}
/** New plan, waited for until the map is empty: it keeps the old plan as Recent first (async) – a link opened before its
 *  Clear came would be cleared again (sync-smoke 2026-11-17, openRoute timed out). */
export const newPlan = async (P) => { await replacing(P, () => P.click('#newPlan')); await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 30_000 }); };
export const openRoute = async (P, hash) => { await replacing(P, () => P.evaluate((h) => { location.hash = h; }, hash)); await P.waitForFunction(() => document.getElementById('points')?.textContent?.includes('Vellau'), null, { timeout: 30_000 }); };
/** A row of My routes: where it lies (browser / phone / browser+phone, from the 🖥 📱 symbols), bold, the line below, open. */
// the saved row (under Saved – a row with an id; the plan on the map is its own Recent row, [liveRow])
export const listRow = (P, name) => P.evaluate((n) => { const li = [...document.querySelectorAll('#planList li[data-id]:not([data-zuletzt])')].find((l) => l.querySelector('.name')?.textContent === n);
  if (!li) return null;
  const where = [...li.querySelectorAll('.where .w')].map((w) => (w.classList.contains('browser') ? 'browser' : 'phone') + ':' + w.getAttribute('aria-label')).join(' ');
  return { where, bold: Number(getComputedStyle(li.querySelector('.name')).fontWeight) >= 700, sub: [...li.querySelectorAll('.actline > span')].map((s) => s.textContent.trim()).join(' '), kind: li.dataset.kind,
    current: li.classList.contains('current'), tag: li.querySelector('.tag')?.textContent ?? '', text: li.textContent.replace(/\s+/g, ' ').trim() }; }, name);
/** The plan on the map's row under Recent: its name and tags („In progress“, + „Saved“ when saved as it is), a Save on it. */
export const liveRow = (P) => P.evaluate(() => { const li = document.querySelector('#planList li[data-live]');
  return li ? { name: li.querySelector('.name').textContent, tags: [...li.querySelectorAll('.tag')].map((t) => t.textContent),
    save: [...li.querySelectorAll('button')].some((b) => /^(Save|Speichern)$/.test(b.textContent.trim())) } : null; });
export const HERE = 'browser:In this browser', PHONE = 'phone:On the phone', BOTH = HERE + ' ' + PHONE;
/** My routes → ⋮ of [name] → [item] (rename / export / del). */
export async function rowMenu(P, name, item) {
  await P.click(`#planList li:has(.name:text-is("${name}")) .more`);
  await P.click(`#planList li:has(.name:text-is("${name}")) .rowmenu .${item}`);
}

/** What needs the running planner: [env] = the host's fake mailbox store, the rest as harness.mjs `start` gives it. */
export async function syncPhones({ url, browser, check, errors, env }) {
  async function open(ctx, hash = '') {
    const page = await ctx.newPage();
    watchErrors(page, errors);
    await page.goto(url + 'index.html' + hash);
    await page.waitForFunction(() => window.__sync?.status && document.body.dataset.engine === 'ready', null, { timeout: 120_000 }).catch(() => {});
    await page.waitForFunction(() => document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 60_000 });
    return page;
  }
  /** Pair from the Phone window: a new code each time; returns the code (the part after #pair=) and the check digits. */
  async function showCode(P, other = false) {
    if (other) { await phoneWin(P); await P.click('dialog.phone #pairOther'); } else await pairStart(P);
    await P.waitForSelector('dialog.pair[open] #pairLink', { timeout: 30_000 });
    const link = await P.inputValue('#pairLink');
    check(new URL(link).pathname === '/p/', `pairing links have their own path /p/ (owner 2026-11-28): ${link.slice(0, 50)}`);
    return { code: link.split('#pair=')[1], check: await P.textContent('#checkDigits') };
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
    /**
     * Not paired yet: scans a browser's code → that mailbox is the phone's (hello role 1, then its routes). The hello says how
     * many tours it holds (field 14, PlanSyncPass.run) – [says] null: none, as an app before 2026-12-06 or the handshake
     * during a recording (PlanSyncPass.handshake).
     */
    async pairDirect(code, says) {
      this.pair = code; this.ledger = await call('syncRebase', this.ledger, 0);
      this.ledger = says === null ? await call('syncHelloAs', this.ledger, this.device, this.name, Date.now(), 1)
        : await call('syncHelloTours', this.ledger, this.device, this.name, Date.now(), 1, says ?? (await this.list()).length);
      await this.round();
    }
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
  return { open, showCode, call, rnd, box, Phone };
}
