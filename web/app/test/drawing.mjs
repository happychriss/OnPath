// A click needs the page to draw: Playwright's „stable“ check wants the same box in two animation frames. Software GL
// (swiftshader in CI) under load can give no frame for seconds, so a click times out although nothing covers or moves
// the target. Before such a click a smoke waits until two frames come within half a second again.
/** True once the page draws two frames within 500 ms; false after [timeout] ms (the smoke then fails on its own line). */
export const waitForDrawing = (page, timeout = 120_000) => page.waitForFunction(() => new Promise((res) => {
  const t0 = performance.now();
  requestAnimationFrame(() => requestAnimationFrame(() => res(performance.now() - t0 < 500)));
}), null, { timeout, polling: 1000 }).then(() => true, () => false);
