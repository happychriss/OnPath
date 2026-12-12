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
