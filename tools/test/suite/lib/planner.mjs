// The full suite's planner helpers, shared by every Ablauf with a browser part: the browser with its own profile, the page
// opened and ready, a plan made by the page's own code, waits for a calm page and a finished plan, the red line, the GPX
// export of the open plan and its import.
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { config, repo, waitState, expect, handoff } from './steps.mjs';

const require = createRequire(path.join(repo, 'web/app/package.json'));
export const { chromium } = require('@playwright/test');
export const min = (m) => m * 60_000;

/** A browser with the profile dir [profile] (kept between calls: a pairing, the tours); [setup](ctx) before the first page. */
export async function browser(profile, setup) {
  const ctx = await chromium.launchPersistentContext(profile, { viewport: { width: config.viewport[0], height: config.viewport[1] },
    locale: config.lang, acceptDownloads: true, args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
  await setup?.(ctx);
  return { ctx, page: ctx.pages()[0] ?? await ctx.newPage() };
}

/** The planner at [hash], its engine ready. */
export async function openPlanner(page, hash = '') {
  await page.goto(config.planner + hash);
  await waitState(page, () => document.body.dataset.engine === 'ready', null, min(2), () => page.evaluate(() => document.body.dataset.engine ?? 'no engine sign'));
}

/** A plan code by the page's own encoder ([p]: points, activity, sac, …). */
export const code = (page, p) => page.evaluate((x) => window.__engine.encode({ pinned: [], names: {}, title: null, ...x }), p);

/** No wait window over the page (its veil takes clicks). */
export const calm = (page, ms = min(20)) => waitState(page, () => !document.querySelector('.waitveil'), null, ms,
  () => page.evaluate(() => `${document.querySelector('#waitwin .wwtitle')?.textContent ?? ''} ${document.getElementById('waitwin')?.dataset.pct ?? ''} %`));

/** A plan of at least [n] points on the map, nothing planning. */
export const planned = (page, n = 2, ms = min(4)) => waitState(page, (k) => document.body.dataset.planning !== '1' && window.__state?.plan && window.__state.points.length >= k,
  n, ms, () => page.evaluate(() => `planning ${document.body.dataset.planning}, ${window.__state?.points.length} points, plan ${!!window.__state?.plan}`));

/** The red line under the plan ('' = none). */
export const redLine = (page) => page.evaluate(() => { const n = document.getElementById('notice'); return n && !n.hidden && n.classList.contains('error') ? n.textContent.trim() : ''; });

/** „Plan speichern?“ answered with [which] (raDiscard / raSave / raCancel) when it comes within [ms]. */
export async function answerReplace(page, which = 'raDiscard', ms = 3_000) {
  if (await page.waitForSelector('dialog.replaceask[open]', { timeout: ms }).then(() => true, () => false)) await page.click(`dialog.replaceask[open] #${which}`);
}

/** The open plan's line as [lat, lon] and its metres. */
export const planLine = (page) => page.evaluate(() => ({ line: window.__state.plan.legs.flatMap((l) => l.points.map(([la, lo]) => [la, lo])), m: window.__state.plan.distanceM }));

/** Teilen → GPX exportieren: the file's text and name. */
export async function exportGpx(page) {
  await calm(page);
  await page.click('#share');
  const [dl] = await Promise.all([page.waitForEvent('download'), page.click('dialog.share #exportGpx')]);
  await page.click('#closeShare').catch(() => {});
  return { text: fs.readFileSync(await dl.path(), 'utf8'), name: dl.suggestedFilename() };
}

/** „GPX“ in the header with the file [file] (the phone width: Plan ▾ → GPX importieren); „Plan speichern?“ → Verwerfen. */
export async function importGpx(page, file) {
  await calm(page);
  const btn = await page.isVisible('#importGpx') ? '#importGpx' : (await page.click('#menuBtn'), '#menuImportGpx');
  const [fc] = await Promise.all([page.waitForEvent('filechooser'), page.click(btn)]);
  const asks = await page.evaluate(() => window.__replaceAsks?.() ?? false);
  await fc.setFiles(file);
  if (asks) await answerReplace(page, 'raDiscard', 15_000);
  await page.waitForSelector('dialog.trackbusy[open]', { timeout: 10_000 }).catch(() => {});
  await waitState(page, () => !document.querySelector('dialog.trackbusy[open]') && document.body.dataset.planning !== '1' && !!window.__state?.plan, null, min(12),
    () => page.evaluate(() => `${window.__state?.points.length} points, planning ${document.body.dataset.planning}, busy ${!!document.querySelector('dialog.trackbusy[open]')}`));
}

/** Metres between two [lat, lon]. */
export const metres = (p, q) => Math.hypot((q[1] - p[1]) * Math.cos(p[0] * Math.PI / 180), q[0] - p[0]) * 111_320;

/** The largest distance from any point of [a] to the line [b] (vertices, sampled): how far two lines lie apart. */
export function apart(a, b) {
  let worst = 0;
  for (const p of a.filter((_, i) => i % Math.max(1, Math.floor(a.length / 200)) === 0)) worst = Math.max(worst, Math.min(...b.map((q) => metres(p, q))));
  return Math.round(worst);
}

/**
 * „Handy verbinden“ (the header): the QR code holds exactly the pairing link (its modules against the same link encoded
 * with the page's own library and settings), hands { link, check } to the phone as <prefix>-pair, waits for the phone's
 * <prefix>-paired { check } – the same digits – and for the browser to see the phone. [ms] = how long the phone may take.
 */
export async function pairPhone(page, a, prefix, ms) {
  const qrcode = require('qrcode-generator');
  await calm(page);
  await page.click('#syncBadge');
  if (await page.waitForSelector('#pairPhone:not([hidden])', { timeout: 5_000 }).then(() => true, () => false)) await page.click('#pairPhone');
  await page.waitForSelector('#pairLink', { timeout: 60_000 });
  const shown = await page.evaluate(() => ({ link: document.getElementById('pairLink').value, check: document.getElementById('checkDigits')?.textContent,
    svg: document.querySelector('#pairBody .qr svg')?.outerHTML ?? '' }));
  const qr = qrcode(0, 'M'); qr.addData(shown.link, 'Byte'); qr.make();
  const dOf = (svg) => (svg.match(/ d="([^"]+)"/) ?? [])[1] ?? '';
  const want = dOf(qr.createSvgTag({ scalable: true, margin: 2 }));
  expect(/#pair=/.test(shown.link) && !!want && want === dOf(shown.svg), 'der QR-Code enthält genau den Verbindungslink',
    `${shown.link} (QR-Pfad ${dOf(shown.svg).length} Zeichen, erwartet ${want.length})`);
  handoff.put(a, `${prefix}-pair`, { link: shown.link, check: shown.check });
  const phone = await handoff.wait(a, `${prefix}-paired`, ms); // the phone opened the link, „Verbinden“, its digits
  expect(phone.check === shown.check, `die Ziffern am Handy wie im Browser (${shown.check})`, phone.check);
  await waitState(page, () => !!window.__sync.status.paired, null, ms, () => Promise.resolve('der Browser sieht kein verbundenes Handy'));
}
