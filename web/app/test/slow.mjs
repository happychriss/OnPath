// Slow mode for the browser smokes: SMOKE_CPU_SLOW=<rate> (e.g. 4) makes every page of every Chromium the smoke launches
// run <rate> times slower (CDP Emulation.setCPUThrottlingRate). The GitHub runners draw the map in software and under load
// give a frame in seconds; a smoke that reads or clicks at a fixed moment passes on a fast machine and fails there at
// random. This mode makes that slowness on purpose, so a smoke that does not wait for its state fails every time.
// Loaded by serve.mjs (every smoke imports it); without the variable nothing is slower.
// The same launch hook makes every click wait for a drawing page (drawing.mjs clicksWaitForDrawing), at any speed.
import { clicksWaitForDrawing } from './drawing.mjs';

const rate = Number(process.env.SMOKE_CPU_SLOW ?? 0);

/** Throttles [page]'s CPU; a page whose CDP session cannot be opened (closed already, not Chromium) is skipped and said. */
async function slowDown(page) {
  clicksWaitForDrawing(page);
  if (rate <= 1) return;
  try {
    const s = await page.context().newCDPSession(page);
    await s.send('Emulation.setCPUThrottlingRate', { rate });
  } catch (e) { // expected: a page closed before its session opened, or a non-Chromium browser (browsers-check.mjs)
    console.log(`slow mode: page not throttled (${String(e).split('\n')[0]})`);
  }
}

function watch(context) {
  for (const p of context.pages()) slowDown(p);
  context.on('page', slowDown);
  return context;
}

function patch(type) {
  if (!type || type.__onpathSlow) return;
  type.__onpathSlow = true;
  const launch = type.launch.bind(type);
  type.launch = async (...a) => {
    const browser = await launch(...a);
    const newContext = browser.newContext.bind(browser);
    browser.newContext = async (...b) => watch(await newContext(...b));
    // browser.newPage makes its own context: the page is there before any 'page' event could be heard
    const newPage = browser.newPage.bind(browser);
    browser.newPage = async (...b) => { const p = await newPage(...b); await slowDown(p); watch(p.context()); return p; };
    return browser;
  };
  const persistent = type.launchPersistentContext?.bind(type);
  if (persistent) type.launchPersistentContext = async (...a) => watch(await persistent(...a));
}

if (rate > 1) console.log(`slow mode: every page's CPU ${rate}× slower (SMOKE_CPU_SLOW)`);
{
  for (const mod of ['@playwright/test', 'playwright']) {
    try { patch((await import(mod)).chromium); } catch { /* expected: the module is not installed (only one of them is) */ }
  }
}
