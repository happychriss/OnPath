import { waitTrue } from './waittrue.mjs';

// A click needs the page to draw: Playwright's „stable“ check wants the same box in two animation frames. Software GL
// (swiftshader in CI) under load can give no frame for seconds, so a click times out although nothing covers or moves
// the target. Before such a click a smoke waits until two frames come within half a second again.
/** True once the page draws two frames within 500 ms; false after [timeout] ms (the smoke then fails on its own line). */
// Polled with waitTrue: page.waitForFunction takes the returned promise as true at once and never waited (2026-12-09).
export const waitForDrawing = (page, timeout = 120_000) => waitTrue(page, () => new Promise((res) => {
  const t0 = performance.now();
  requestAnimationFrame(() => requestAnimationFrame(() => res(performance.now() - t0 < 500)));
}), null, timeout, 1000).then(() => true, () => false);

// Every click of every smoke waits for a drawing page first (captain 2026-12-12: pattern A solved in one place, not at
// 705 clicks): page.click and locator.click are wrapped once (Playwright's own prototypes), so a smoke keeps writing
// page.click(…) / locator.click(). A hidden page (a second tab) draws no frame and is not waited for. When the page
// still draws no frame after 30 s the click goes ahead anyway: it then fails on its own line, as before.
const drawsOrHidden = (page) => waitTrue(page, () => new Promise((res) => {
  if (document.visibilityState === 'hidden') { res(true); return; }
  const t0 = performance.now();
  requestAnimationFrame(() => requestAnimationFrame(() => res(performance.now() - t0 < 500)));
}), null, 30_000, 500).catch(() => {}); // expected: no frame for 30 s or a page gone – the click below says it
let wrapped = false;
/** Wraps click on [page]'s Page and Locator classes (once per process). Called for every page by slow.mjs's launch hook. */
export function clicksWaitForDrawing(page) {
  if (wrapped) return;
  wrapped = true;
  const wrap = (proto, pageOf) => {
    const click = proto.click;
    proto.click = async function (...a) { await drawsOrHidden(pageOf(this)); return click.apply(this, a); };
  };
  wrap(Object.getPrototypeOf(page), (p) => p);
  wrap(Object.getPrototypeOf(page.locator('body')), (l) => l.page());
}
