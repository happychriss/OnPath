import { chromium, firefox } from 'playwright';
for (const [n, t, o] of [['chrome', chromium, { channel: 'chrome' }], ['chromium', chromium, {}], ['firefox', firefox, {}]]) {
  const b = await t.launch(o).catch((e) => { console.log(n, 'not started', String(e).slice(0, 200)); return null; });
  if (!b) continue;
  for (const h of ['plan-test', 'plan']) {
    const p = await (await b.newContext({ deviceScaleFactor: 2 })).newPage();
    const seen = {}; const add = (k) => { seen[k] = (seen[k] ?? 0) + 1; };
    p.on('response', (r) => { if (r.url().includes('/sprites/')) add(`${r.status()} ${r.url().split('/').pop()} -> ${r.headers().location ?? ''}`); });
    p.on('requestfailed', (r) => { if (r.url().includes('/sprites/')) add(`FAILED ${r.url().split('/').pop()} ${r.failure()?.errorText}`); });
    p.on('console', (m) => { if (/sprite|could not be loaded/.test(m.text())) add('console: ' + m.text().slice(0, 70)); });
    await p.goto(`https://${h}.onpath.earth/?near=11.16,46.67,Meran`, { timeout: 60000 }).catch((e) => add(String(e).slice(0, 100)));
    await p.waitForTimeout(15000);
    const f = await p.evaluate(async () => { const o = {}; for (const u of ['onpath@2x.json', 'onpath%402x.json', 'onpath@2x.png', 'onpath.json']) o[u] = await fetch('/sprites/' + u, { cache: 'no-store' }).then((r) => r.status + (r.redirected ? ' redirected' : ''), (e) => String(e)); return o; });
    console.log(n, b.version(), h, JSON.stringify({ seen, fetch: f }, null, 1));
  }
  await b.close();
}
