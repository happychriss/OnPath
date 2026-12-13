// Waiting for a state the page only knows asynchronously (the engine worker, the sync store): page.waitForFunction does
// not await a promise – an async function, or one returning .then(…), counts as true at once and the wait passes without
// waiting (CI 2026-12-08). This polls page.evaluate, which does await, until the value is truthy.
/** The first truthy value of [fn]([arg]) in the page, polled every [every] ms; after [timeout] ms an Error naming the last
 *  value (a soft wait adds `.catch(() => {})` as before, the check line after it then fails on its own). */
export async function waitTrue(page, fn, arg = null, timeout = 10_000, every = 200) {
  const end = Date.now() + timeout;
  let v, failed = '';
  for (;;) {
    // a promise that never settles (no frame in a hidden page) must not hold the smoke: the rest of [timeout] at most
    const left = Math.max(end - Date.now(), every);
    let timer;
    try {
      v = await Promise.race([page.evaluate(fn, arg),
        new Promise((_, no) => { timer = setTimeout(() => no(new Error(`no answer within ${left} ms`)), left); })]);
      failed = '';
    } // expected below: a navigation in between or no answer – polled again until [timeout]
    catch (e) { v = undefined; failed = ` (evaluate failed: ${String(e).split('\n')[0]})`; }
    finally { clearTimeout(timer); }
    if (v) return v;
    if (Date.now() >= end) throw new Error(`waitTrue: still ${JSON.stringify(v)}${failed} after ${timeout} ms – ${String(fn).replace(/\s+/g, ' ').slice(0, 140)}`);
    await page.waitForTimeout(every);
  }
}

/** Test side: polls the async [fn] until it is truthy or [timeout] ms are over; never throws – the check line after it
 *  reads again and fails on its own line (testing.md: wait for the state, never read at a fixed moment). For a state
 *  that comes; a state that must stay off keeps its fixed wait, marked `// stays off: …`. */
export async function waitUntil(fn, timeout = 30_000, every = 150) {
  const end = Date.now() + timeout;
  for (;;) {
    try { if (await fn()) return true; } catch { /* expected: a page navigating or not ready yet – polled again */ }
    if (Date.now() >= end) return false;
    await new Promise((r) => setTimeout(r, every));
  }
}
