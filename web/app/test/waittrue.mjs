// Waiting for a state the page only knows asynchronously (the engine worker, the sync store): page.waitForFunction does
// not await a promise – an async function, or one returning .then(…), counts as true at once and the wait passes without
// waiting (CI 2026-12-08). This polls page.evaluate, which does await, until the value is truthy.
/** The first truthy value of [fn]([arg]) in the page, polled every [every] ms; after [timeout] ms an Error naming the last
 *  value (a soft wait adds `.catch(() => {})` as before, the check line after it then fails on its own). */
export async function waitTrue(page, fn, arg = null, timeout = 10_000, every = 200) {
  const end = Date.now() + timeout;
  let v, failed = '';
  for (;;) {
    try { v = await page.evaluate(fn, arg); failed = ''; } // expected below: a navigation in between – polled again
    catch (e) { v = undefined; failed = ` (evaluate failed: ${String(e).split('\n')[0]})`; }
    if (v) return v;
    if (Date.now() >= end) throw new Error(`waitTrue: still ${JSON.stringify(v)}${failed} after ${timeout} ms – ${String(fn).replace(/\s+/g, ' ').slice(0, 140)}`);
    await page.waitForTimeout(every);
  }
}
