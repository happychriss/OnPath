// Pairing refuses above the tour limit (SyncLimits – 500 since 2026-12-06 13:21; owner 2026-12-06 09:40, then 250: „250 touren sind hart und gelten für beide zusammen. der browser
// schickt die fehlermeldung beim koppeln und lehnt die kopplung ab, bis 250 unterschritten ist“): browser + phone together,
// twins once. 251 → refused, nothing merged, nothing sent, both keep their tours, the phone does not see this browser as
// connected; 250 → paired as ever; 371 tours of earlier phones back in the list (joinHidden) + a phone → refused with the
// same sentence, neither openFolder nor adopt; an already paired phone (JOIN, its mailbox read whole) → the exact number.
// Fake host (the real sync.js on a fake D1) and fake phones (the shared sync code in the engine). Usage: node test/pairing-cap-smoke.mjs [segmentsDir]
import path from 'node:path';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { handleSync } from '../../host/src/sync.js';
import { fakeD1 } from '../../host/test/fake-d1.js';
import { segmentsDir, start } from './harness.mjs';
import { status, syncNow, titles, CODE, syncPhones } from './syncphone.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const segArg = segmentsDir(process.argv[2]);
const segments = fs.existsSync(segArg) ? segArg : here;
const env = { SYNC: fakeD1(), SYNC_NEW_PER_IP_DAY: '100' }; // many pairings from one IP in this test
const { server, url, browser, check, fails, errors } = await start({ segments, sync: (r) => handleSync(r, env) });
const { open, showCode, call, rnd, box, Phone } = await syncPhones({ url, browser, check, errors, env });

/**
 * A phone that writes like the app (SyncRound: [WRITES_PER_ROUND] = 30 items per pass, [MAX_PASSES] = 2 per round, the hello
 * first): a phone with many tours uploads them over several rounds – the browser sees only part of them at first.
 */
class AppPhone extends Phone {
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

/** Pairs [ph] (not paired before) with [P]'s code ([says]: its hello's count, null = none); returns what both sides show afterwards. */
async function pairDirect(P, ph, says) {
  const c = await showCode(P);
  await ph.pairDirect(c.code, says);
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

// 1. (M − 100) + 101 = M + 1, the phone's hello without its count (an app before 2026-12-06, the handshake during a recording)
//    and its tours coming up 60 a round: refused – never paired on the part read so far (CI run 49577177510: the plain
//    phone's hello came before its 51 tours, the browser read 450 + a part, paired and merged to 501)
{
  const { P, ctx } = await browserWith(M - 100);
  const ph = await phoneWith(101, 'Pixel 8', true);
  const r = await pairDirect(P, ph, null);
  check(!r.paired, `${M + 1} (${M - 100} here + 101 on a phone whose hello has no count, 60 a round): the pairing is refused (${JSON.stringify({ paired: r.paired })})`);
  check(SENTENCE.en.test(r.text), `${M + 1}: the pairing window says the sentence („${r.text}“)`);
  check(r.browserTours === M - 100 && r.phoneTours === 101, `${M + 1}: nothing merged, nothing sent – browser ${r.browserTours}, phone ${r.phoneTours}`);
  check(r.phoneSees.length === 0, `${M + 1}: the phone does not see this browser as connected (${JSON.stringify(r.phoneSees)})`);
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
