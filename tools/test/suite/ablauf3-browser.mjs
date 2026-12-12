// Full suite, Ablauf 3 „Der Tag, an dem alles schiefgeht, und der Abend danach“ – the browser's part of step 6
// (tests-onboarding-szenarien.md): the tour walked that day, sent from the phone as a link, is the same route in the browser;
// exported as GPX from the browser and imported again, it is the same route once more; the phone's own GPX of it (when it
// hands one over) lies on that route too. Real: the TEST planner, real clicks; the phone side writes the hand-over.
// Usage: node tools/test/suite/ablauf3-browser.mjs [--only Ablauf3:Schritt6] [--out dir]
import fs from 'node:fs';
import path from 'node:path';
import { args, config, steps, expect, handoff, waitState } from './lib/steps.mjs';
import { browser, openPlanner, planned, planLine, exportGpx, importGpx, apart, answerReplace, min } from './lib/planner.mjs';

const a = args();
const C = config.ablauf3, tol = C.tolerance;
const profile = path.join(a.out, 'ablauf3-profile');
fs.rmSync(profile, { recursive: true, force: true }); // a browser that never saw this tour
let ctx = null, page = null;

const list = [
  { n: 6, name: 'Abends: die Tour als Link im Browser, als GPX hinaus und wieder hinein – jedes Mal dieselbe Strecke', run: async ({ say }) => {
    // the phone: Meine Touren → the tour → Teilen as a link; { link, km, title } and, when it exported one, { gpx: path }
    const phone = await handoff.wait(a, 'ablauf3-link', min(C.minutes.phoneEvening));
    ({ ctx, page } = await browser(profile, (c) => c.route('**/near', (r) => r.fulfill({ status: 204 }))));
    await openPlanner(page);
    await page.goto(/^https?:/.test(phone.link) ? phone.link : config.planner + phone.link);
    await answerReplace(page);
    await waitState(page, () => document.body.dataset.engine === 'ready', null, min(2), () => Promise.resolve('no engine'));
    await planned(page, 2, min(C.minutes.plan));
    const shared = await planLine(page);
    const want = phone.km * 1000;
    expect(Math.abs(shared.m - want) <= Math.max(tol.kmMinM, want * tol.kmShare),
      `der Link zeigt dieselbe Strecke wie das Handy (${phone.km} km)`, `${(shared.m / 1000).toFixed(1)} km`);
    say(`  Link: ${(shared.m / 1000).toFixed(2)} km, Handy ${phone.km} km`);

    // GPX out of the browser and in again: the same route
    const out = await exportGpx(page);
    const file = path.join(a.out, 'ablauf3-export.gpx');
    fs.writeFileSync(file, out.text);
    await importGpx(page, file);
    await planned(page, 2, min(C.minutes.plan));
    const again = await planLine(page);
    const off = apart(again.line, shared.line);
    expect(Math.abs(again.m - shared.m) <= shared.m * tol.roundTripShare && off <= tol.apartM,
      'GPX exportiert und wieder importiert: dieselbe Strecke', `${(again.m / 1000).toFixed(2)} km statt ${(shared.m / 1000).toFixed(2)} km, bis ${off} m daneben`);

    // the phone's own GPX of the tour (Meine Touren → Exportieren), when handed over: its track on the same route
    if (phone.gpx && fs.existsSync(phone.gpx)) {
      await importGpx(page, phone.gpx);
      const track = await page.evaluate(() => (window.__gpx?.shown?.segments ?? []).flat().map((p) => [p[0], p[1]]));
      const tOff = track.length ? apart(track, shared.line) : Infinity;
      expect(track.length > 1 && tOff <= tol.trackApartM, 'die GPX-Datei vom Handy liegt auf derselben Strecke', track.length ? `bis ${tOff} m daneben` : 'keine Spur');
    } else say('  keine GPX-Datei vom Handy übergeben – nur Link und Browser-GPX geprüft');
  } },
];

const ok = await steps('Ablauf3', list, { a, page: () => page });
await ctx?.close();
process.exitCode = ok ? 0 : 1; // the report says which step
