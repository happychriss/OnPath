// „Plan speichern?“ (Chriss 2026-12-10): asked before a changed plan is replaced – Neu, a GPX, a tour / Zuletzt plan /
// link opened (the rule and its three buttons: unsaved-flows.mjs). A smoke that replaces a plan answers it on purpose:
// [which] = 'raDiscard' (Verwerfen: the plan into the recycle bin), 'raSave' (Speichern: the Save dialog) or 'raCancel'
// (Abbrechen: nothing changes).

/** The question is there (it must come – a timeout fails the smoke): [which] pressed, the dialog gone. */
export async function answerReplace(page, which = 'raDiscard', timeout = 15_000) {
  await page.waitForSelector('dialog.replaceask[open]', { timeout });
  await page.click(`dialog.replaceask[open] #${which}`);
  await page.waitForSelector('dialog.replaceask', { state: 'detached', timeout: 10_000 });
}

/**
 * [act] replaces the plan (a click, a link, a file): when the page says the plan on the map is changed (main.ts
 * __replaceAsks, read before the act – the same rule the question follows) the question must come and is answered with
 * [which]; else none is waited for. [act] is not awaited before the answer: an import or a link waits for it. True = asked.
 */
export async function replacing(page, act, which = 'raDiscard') {
  const asks = await page.evaluate(() => window.__replaceAsks?.() ?? false);
  const done = act();
  if (asks) await answerReplace(page, which);
  await done;
  return asks;
}

/**
 * page.goto([to]) for a plan link: only the hash changes when the page is already at [to]'s address – the page opens the
 * link itself (hashchange) and a changed plan asks first, answered with [which]; any other address is a fresh load (nothing
 * asked). True = asked.
 */
export async function gotoLink(page, to, which = 'raDiscard') {
  const same = page.url().split('#')[0] === new URL(to, page.url() === 'about:blank' ? to : page.url()).href.split('#')[0];
  if (!same) { await page.goto(to); return false; }
  // the page's start is over first: a plan from before that comes back right after the look below would ask unanswered
  await page.waitForFunction(() => document.body.dataset.draft === 'done' || window.__state?.points.length > 0, null, { timeout: 15_000 }).catch(() => {}); // expected: no engine, no draft
  return replacing(page, () => page.goto(to), which);
}
