// A changed plan is never lost when another replaces it (captain 2026-12-10, /mnt/project-files/captain/ungespeichert-bestand.md;
// Chriss 2026-12-10 22:19 „ja“): in the planner every way that replaces a changed plan (never saved, or changed since its
// save; two points at least) asks „Plan speichern?“ – Speichern · Verwerfen · Abbrechen. Speichern = the Save dialog, then
// the replace (its Cancel replaces nothing); Verwerfen = the replace, the old plan in the recycle bin (30 days); Abbrechen =
// nothing changes. Kept as before: Speichern's plan is a saved route, Zuletzt holds the replaced plan otherwise. Also the
// ways that lost a plan: a link opened in a new tab after the last one was closed (W4b), the multi-day guide's ✕ (W1b).
// Needs no map data (the plans' points are enough). Run by zuletzt-smoke.mjs (CI).
import { waitTrue } from './waittrue.mjs';

const enc = () => window.__state.points.map(([a, b]) => `${a.toFixed(6)},${b.toFixed(6)}`).join(';');
/** Two point lists ("lat,lon;…") the same within ~1 m (a routed plan's points are snapped a little after it was kept). */
const near = (x, y) => { const a = x.split(';'), b = y.split(';');
  return a.length === b.length && a.every((p, i) => p.split(',').every((v, k) => Math.abs(+v - +b[i].split(',')[k]) < 1e-5)); };

export async function unsavedFlows({ browser, url, check, errors, A, B, C }) {
  const recent = (P) => P.evaluate(() => { const l = JSON.parse(localStorage.getItem('onpath.recent') ?? '[]');
    return { drafts: l.filter((r) => r.deletedAt == null).map((r) => r.points), bin: l.filter((r) => r.deletedAt != null).map((r) => r.points) }; });
  const fresh = async (opts = {}) => {
    const c = await browser.newContext({ viewport: { width: 1280, height: 860 }, locale: 'de-DE', ...opts });
    const open = async (hash) => {
      const P = await c.newPage();
      P.on('pageerror', (e) => errors.push(String(e)));
      await P.goto(url + 'index.html' + hash);
      await P.waitForFunction(() => document.body.dataset.engine === 'ready' && document.getElementById('syncBadge')?.dataset.ready === '1', null, { timeout: 120_000 });
      return P;
    };
    return { c, open };
  };
  const two = (P) => P.waitForFunction(() => window.__state.points.length === 2 && document.body.dataset.planning !== '1', null, { timeout: 60_000 });
  /** The question, if it comes within [ms]: its title and buttons; null = none. */
  const question = (P, ms = 5_000) => P.waitForSelector('dialog.replaceask[open]', { timeout: ms }).then(() => P.evaluate(() => {
    const d = document.querySelector('dialog.replaceask[open]');
    return { title: d.querySelector('h2').textContent, buttons: [...d.querySelectorAll('button')].map((b) => b.textContent.trim()) };
  }), () => null);
  const answer = async (P, id) => { await P.click(`dialog.replaceask[open] #${id}`); await P.waitForSelector('dialog.replaceask', { state: 'detached', timeout: 10_000 }); };
  const keptWait = (P, n, which = 'drafts') => waitTrue(P, ([n, w]) => { const l = JSON.parse(localStorage.getItem('onpath.recent') ?? '[]');
    return l.filter((r) => (w === 'bin') === (r.deletedAt != null)).length >= n; }, [n, which], 15_000).catch(() => {});

  // W4b: the last tab closed with an unsaved plan, later a link opens the planner – the plan from before goes under
  // Zuletzt, the link never overwrites it (before: only a second tab still open handed it over). No question: no tab is there.
  {
    const { c, open } = await fresh();
    const P1 = await open('#p=' + A);
    await two(P1);
    // the folder's draft holds the plan (written with every change, read back as the next visit reads it)
    await waitTrue(P1, async () => !!(await window.__sync.draft())?.code, null, 30_000).catch(() => {});
    // the plan's points as kept: read once they rest – the link's points are snapped onto the way a moment after the route
    // (CI run 49568360112 read them before: 46.671700,11.150000, kept 46.671520,11.149710 – the same plan, ~20 m apart)
    let before = await P1.evaluate(enc);
    for (let same = 0, end = Date.now() + 30_000; same < 3 && Date.now() < end;) {
      await P1.waitForTimeout(500);
      const now = await P1.evaluate(enc);
      same = now === before && await P1.evaluate(() => document.body.dataset.planning !== '1') ? same + 1 : 0;
      before = now;
    }
    await P1.close();
    const P2 = await open('#p=' + B);
    await two(P2);
    check(!(await question(P2, 1_500)), 'W4b: a link in a new tab asks nothing (no tab with the plan is there)');
    await keptWait(P2, 1);
    const k = await recent(P2), now = await P2.evaluate(enc);
    check(!near(now, before) && k.drafts.length === 1 && near(k.drafts[0], before), `W4b: tab closed, later a link – the unsaved plan from before is under Zuletzt (${JSON.stringify(k)} / ${before})`);
    // a reload of the link's own address keeps nothing twice
    await P2.reload();
    await P2.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__state.points.length === 2, null, { timeout: 120_000 });
    await P2.waitForTimeout(1500);
    const k2 = await recent(P2);
    check(k2.drafts.length === 1 && k2.bin.length === 0, `W4b: a reload of the own address keeps nothing more (${JSON.stringify(k2)})`);
    await c.close();
  }

  // W4c: the same link opened again in a fresh load at another address (a query) – the plan restored from before IS the
  // link's plan, only snapped a little on its route (46.671522 / the code's 46.67152): no draft of it under Zuletzt, nothing
  // asked (CI import-smoke 48755161883 „Discard … {drafts:1}“: that draft, kept late, outlived the test's clean-up)
  {
    const { c, open } = await fresh();
    const P = await open('#p=' + A);
    await two(P);
    await waitTrue(P, () => window.__state.points[0][0] !== 46.67152, null, 15_000).catch(() => {}); // the route's snap on the plan
    await waitTrue(P, async () => !!(await window.__sync.draft())?.code, null, 30_000).catch(() => {});
    const snapped = await P.evaluate(() => JSON.stringify(window.__state.points[0]));
    await P.goto(url + 'index.html?again=1#p=' + A);
    await P.waitForFunction(() => document.body.dataset.engine === 'ready' && window.__state.points.length === 2 && document.body.dataset.planning !== '1', null, { timeout: 120_000 });
    await waitTrue(P, () => document.body.dataset.handed === 'done' && document.body.dataset.keeping === '0', null, 30_000).catch(() => {});
    const k = await recent(P);
    check(!k.drafts.length && !k.bin.length && !(await question(P, 500)),
      `W4c: the same link again in a fresh load (the plan before snapped: ${snapped}) keeps no draft of its own plan (${JSON.stringify(k)})`);
    await c.close();
  }

  // W1b: the multi-day guide's ✕ on its route does what Neu does (before: emptied without keeping it) – asked, Verwerfen
  // puts the plan in the recycle bin, one undo step back
  {
    // a phone's width: there „Mehrtagestour“ opens the guide over a plan (wide, a plan opens the days box – main.ts menuMultiDay)
    const { c, open } = await fresh({ viewport: { width: 390, height: 844 } });
    const P = await open('#p=' + C);
    await two(P);
    const before = await P.evaluate(enc);
    await P.click('#menuBtn');
    await P.click('#menuMultiDay');
    await P.waitForSelector('#tgDrop', { timeout: 30_000 });
    await P.click('#tgDrop');
    const q = await question(P);
    check(!!q, 'W1b: the guide\'s ✕ on a changed plan asks first, as Neu');
    if (q) await answer(P, 'raDiscard');
    await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 10_000 }).catch(() => {});
    await keptWait(P, 1, 'bin');
    const k = await recent(P);
    check(k.bin.length === 1 && near(k.bin[0], before), `W1b: the guide's ✕, Verwerfen – the plan is in the recycle bin like Neu's (${JSON.stringify(k)})`);
    await P.click('#undo');
    await P.waitForFunction(() => window.__state.points.length === 2, null, { timeout: 10_000 }).catch(() => {});
    check((await P.evaluate(() => window.__state.points.length)) === 2, 'W1b: one Undo brings the plan back');
    await c.close();
  }

  // The question at Neu: its words and buttons (German and English), Abbrechen changes nothing, Verwerfen replaces and puts
  // the plan in the recycle bin (Zuletzt as it was), Speichern saves it first – the Save dialog's Cancel replaces nothing.
  {
    const { c, open } = await fresh();
    const P = await open('#p=' + A);
    await two(P);
    const before = await P.evaluate(enc);
    await P.click('#newPlan');
    const q = await question(P);
    check(q?.title === 'Plan speichern?' && JSON.stringify(q?.buttons) === JSON.stringify(['Abbrechen', 'Verwerfen', 'Speichern']),
      `Neu on a changed plan: „Plan speichern?“ – Abbrechen · Verwerfen · Speichern (${JSON.stringify(q)})`);
    if (q) await answer(P, 'raCancel');
    await P.waitForTimeout(500);
    const k0 = await recent(P);
    check((await P.evaluate(enc)) === before && !k0.drafts.length && !k0.bin.length, `Abbrechen: the plan stays, nothing kept (${JSON.stringify(k0)})`);
    // Escape is Abbrechen too
    await P.click('#newPlan');
    if (await question(P)) { await P.keyboard.press('Escape'); await P.waitForSelector('dialog.replaceask', { state: 'detached', timeout: 10_000 }).catch(() => {}); }
    check((await P.evaluate(enc)) === before, 'Escape: the plan stays');
    // Speichern → the Save dialog; its Cancel: nothing replaced
    await P.click('#newPlan');
    if (await question(P)) await answer(P, 'raSave');
    const named = await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 }).then(() => true, () => false);
    check(named, 'Speichern: the Save dialog opens');
    if (named) {
      await P.click('dialog.savename[open] #saveCancel');
      await P.waitForTimeout(800);
      check((await P.evaluate(enc)) === before, 'Speichern, then the Save dialog\'s Cancel: nothing replaced');
    }
    // Speichern → named and saved → then Neu empties the map; the saved route is under Gespeichert, no draft
    await P.click('#newPlan');
    if (await question(P)) await answer(P, 'raSave');
    await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
    await P.fill('#saveTitle', 'Gefragt gespeichert'); await P.click('#saveOk');
    await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 30_000 }).catch(() => {});
    const saved = await waitTrue(P, async () => (await window.__sync.list()).some((p) => p.title === 'Gefragt gespeichert' && !p.deleted), null, 15_000).catch(() => false);
    const k1 = await recent(P);
    check(!!saved && (await P.evaluate(() => window.__state.points.length)) === 0 && !k1.drafts.length,
      `Speichern: saved as „Gefragt gespeichert“, then the map empty, no draft (${JSON.stringify(k1)})`);
    // a plan saved as it is: Neu asks nothing
    await P.goto(url + 'index.html#p=' + C);
    await two(P);
    await P.click('#menuSavePlan');
    await P.waitForSelector('dialog.savename[open] #saveTitle', { timeout: 10_000 });
    await P.fill('#saveTitle', 'Schon gespeichert'); await P.click('#saveOk');
    await waitTrue(P, () => !!window.__state.savedId, null, 15_000).catch(() => {});
    await P.waitForTimeout(800);
    const st = await P.evaluate(() => ({ id: window.__state.savedId, line: document.getElementById('savedLine')?.textContent }));
    await P.click('#newPlan');
    check(!(await question(P, 1_500)), `a plan saved as it is: Neu asks nothing (${JSON.stringify(st)})`);
    await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 10_000 }).catch(() => {});
    // Verwerfen: replaced, the plan in the recycle bin, Zuletzt keeps what it had
    await P.goto(url + 'index.html#p=' + B);
    await two(P);
    const b = await P.evaluate(enc);
    const zBefore = await recent(P);
    await P.click('#newPlan');
    if (await question(P)) await answer(P, 'raDiscard');
    await P.waitForFunction(() => window.__state.points.length === 0, null, { timeout: 10_000 }).catch(() => {});
    await keptWait(P, 1, 'bin');
    const k2 = await recent(P);
    check(k2.bin.some((x) => near(x, b)) && JSON.stringify(k2.drafts) === JSON.stringify(zBefore.drafts), `Verwerfen: replaced, the plan in the recycle bin, Zuletzt unchanged (${JSON.stringify({ before: zBefore, after: k2 })})`);
    await c.close();
  }

  // W12: a change past the points a tour holds (1000) is not taken – the plan stays as it was, the line says why.
  // A plan of exactly 1000 points (opened: allowed) out in the Atlantic, where no map data is (its legs fail at once, the
  // one engine worker is free again); „Rundtour“ would add its start as point 1001 – clicked in the page, as its run's
  // wait window may cover the sheet
  {
    const { c, open } = await fresh();
    let P = await open('');
    const code = await P.evaluate(async () => {
      const pts = []; for (let i = 0; i < 1000; i++) pts.push([30.0 + i * 0.0005, -40.0 + (i % 2) * 0.0005]);
      return await window.__engine.encode({ points: pts, activity: 'HIKE', sac: 2, pinned: [], names: {}, title: null, tour: null, anchors: '', trails: 0, live: true });
    });
    await P.close();
    P = await open('#p=' + code);
    await P.waitForFunction(() => window.__state.points.length === 1000, null, { timeout: 120_000 });
    await P.waitForFunction(() => document.body.dataset.planning !== '1', null, { timeout: 120_000 }).catch(() => {});
    await P.evaluate(() => document.getElementById('roundTrip').click());
    await waitTrue(P, () => (document.getElementById('status')?.textContent ?? '').length > 0 || window.__state.points.length !== 1000, null, 30_000).catch(() => {});
    await P.waitForTimeout(500);
    const after = await P.evaluate(() => ({ n: window.__state.points.length, line: document.getElementById('status')?.textContent ?? '' }));
    check(after.n === 1000 && after.line.includes('Nicht übernommen: Eine Tour hat höchstens 1000 Routenpunkte.'),
      `W12: Rundtour on a plan of 1000 points is not taken, the plan stays, the line says why (${JSON.stringify(after)})`);
    await c.close();
  }

  // English words; a GPX dropped / picked over a changed plan asks first – Abbrechen imports nothing
  {
    const { c, open } = await fresh({ locale: 'en-GB' });
    const P = await open('#p=' + C);
    await two(P);
    const before = await P.evaluate(enc);
    await P.click('#newPlan');
    const q = await question(P);
    check(q?.title === 'Save plan?' && JSON.stringify(q?.buttons) === JSON.stringify(['Cancel', 'Discard', 'Save']), `English: „Save plan?“ – Cancel · Discard · Save (${JSON.stringify(q)})`);
    if (q) await answer(P, 'raCancel');
    const gpx = '<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Dropped</name><trkseg>'
      + '<trkpt lat="46.6700" lon="11.1500"/><trkpt lat="46.6750" lon="11.1560"/><trkpt lat="46.6800" lon="11.1620"/></trkseg></trk></gpx>';
    await P.evaluate((text) => {
      const dt = new DataTransfer(); dt.items.add(new File([text], 'dropped.gpx', { type: 'application/gpx+xml' }));
      window.__map.getContainer().dispatchEvent(new DragEvent('drop', { dataTransfer: dt, bubbles: true, cancelable: true }));
    }, gpx);
    const qd = await question(P);
    check(!!qd, 'a GPX dropped on a changed plan asks first');
    if (qd) await answer(P, 'raCancel');
    await P.waitForTimeout(1500);
    const shown = await P.evaluate(() => !!window.__gpx.shown);
    check((await P.evaluate(enc)) === before && !shown, `Cancel: the dropped GPX is not imported, the plan stays (track shown: ${shown})`);
    await c.close();
  }
}
