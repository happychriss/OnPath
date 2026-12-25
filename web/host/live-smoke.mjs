// Live smoke test of the deployed planner (docs/design/web-planner.md, owner step 6): run by CI after every deploy.
// Only reads; prints status codes, never the token. The Cloudflare Access service token is needed only when Access
// stands in front of the planner: without it the sign-in page answers, and the check ends red and says so.
// Usage: [CF_ACCESS_CLIENT_ID=… CF_ACCESS_CLIENT_SECRET=…] node web/host/live-smoke.mjs https://plan.onpath.earth/
const base = process.argv[2] ?? 'https://plan.onpath.earth/';
const { CF_ACCESS_CLIENT_ID: id, CF_ACCESS_CLIENT_SECRET: secret } = process.env;
const auth = id && secret ? { 'CF-Access-Client-Id': id, 'CF-Access-Client-Secret': secret } : {};
const fails = [];
async function check(what, path, ok, init = {}) {
  let r;
  for (let i = 0; i < 3 && !r; i++) { // a fresh deploy may need a few seconds everywhere
    try { r = await fetch(new URL(path, base), { ...init, headers: { ...auth, ...(init.headers ?? {}) }, redirect: 'manual' }); }
    catch (e) { if (i === 2) { fails.push(`${what}: ${e}`); console.log(`FAIL ${what}: ${e}`); return; } await new Promise((s) => setTimeout(s, 5000)); }
  }
  if (/cloudflareaccess\.com|\/cdn-cgi\/access\//.test(r.headers.get('location') ?? '')) { // Access sends to its sign-in
    console.log(`::error::Cloudflare Access is in front of ${base} – ${id && secret ? 'the service token was refused' : 'the service token is needed'} (CF_ACCESS_CLIENT_ID / CF_ACCESS_CLIENT_SECRET)`);
    process.exit(1);
  }
  const body = init.method === 'HEAD' ? '' : await r.text();
  const good = await ok(r, body);
  console.log(`${good ? 'ok  ' : 'FAIL'} ${what} (HTTP ${r.status})`);
  if (!good) fails.push(what);
}

await check('the page', '', (r, b) => r.status === 200 && b.includes('<div id="app">'));
await check('the routing engine (Wasm)', 'engine/onpath-web-engine.wasm', (r) => r.status === 200, { method: 'HEAD' });
await check('the world overview', 'overview/base.pmtiles', (r) => r.status === 200, { method: 'HEAD' });
await check('the merged style', 'style/onpath-overview-packages.json', (r, b) => r.status === 200 && b.includes('detail-cover'));
await check('a map cell from R2 (Meran)', 'data/cells/f2/10/543/361/current.json', (r, b) => r.status === 200 && /"version"/.test(b));
await check('routing data with Range, size and version (the app reads all three)', 'segments/E10_N45.rd5',
  (r) => r.status === 206 && /^bytes 0-199\/\d+$/.test(r.headers.get('content-range') ?? '') && !!r.headers.get('etag'), { headers: { Range: 'bytes=0-199' } });
await check('map areas on demand: status through the proxy (200, or 503 while the owner key step is open)', 'maps/v1/cells/status?ids=10-543-361',
  (r, b) => r.status === 200 ? /"state"/.test(b) : r.status === 503 && /no-key/.test(b));
if (fails.length) { console.log(`\n${fails.length} live check(s) failed`); process.exit(1); }
console.log('\nlive planner ok');
