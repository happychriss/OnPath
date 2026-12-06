// poc/orange-ways: the built planner (web/app/dist) on this computer, with the map and routing data of the live
// planner host passed through (server side – the host sends no CORS headers, so the page cannot fetch it itself).
// Only for trying the proof of concept: open http://localhost:5199/?orange=1 and drop GPX files on the map.
// Usage (after npm run build on this branch):  node scripts/orange-preview.mjs [--port 5199] [--upstream https://plan.onpath.earth]
// Passed through: /data/ (map cells), /segments/ (rd5, with Range), /maps/ (map areas on demand). Sync / live: not.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const arg = (name, def) => { const i = process.argv.indexOf(name); return i > 0 ? process.argv[i + 1] : def; };
const port = Number(arg('--port', '5199'));
const upstream = arg('--upstream', 'https://plan.onpath.earth').replace(/\/$/, '');
const dist = path.resolve(arg('--dist', path.join(here, '../dist')));
if (!fs.existsSync(path.join(dist, 'index.html'))) { console.error(`no ${dist}/index.html – run npm run build first`); process.exit(1); }
const types = { '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.wasm': 'application/wasm', '.json': 'application/json',
  '.css': 'text/css', '.svg': 'image/svg+xml', '.png': 'image/png', '.pbf': 'application/x-protobuf', '.woff2': 'font/woff2', '.txt': 'text/plain' };
const PASS = ['/data/', '/segments/', '/maps/'];

async function pass(req, res) {
  const headers = {};
  for (const h of ['range', 'content-type', 'if-none-match', 'accept']) if (req.headers[h]) headers[h] = req.headers[h];
  const body = req.method === 'GET' || req.method === 'HEAD' ? undefined : await new Promise((ok) => { const c = []; req.on('data', (d) => c.push(d)); req.on('end', () => ok(Buffer.concat(c))); });
  try {
    const r = await fetch(upstream + req.url, { method: req.method, headers, body, redirect: 'follow' });
    const out = {};
    for (const h of ['content-type', 'content-range', 'content-length', 'accept-ranges', 'etag', 'cache-control', 'last-modified']) { const v = r.headers.get(h); if (v) out[h] = v; }
    res.writeHead(r.status, out);
    if (req.method === 'HEAD' || !r.body) { res.end(); return; }
    for await (const chunk of r.body) res.write(chunk);
    res.end();
  } catch (e) {
    console.warn('upstream failed', req.url, e.message);
    if (!res.headersSent) res.writeHead(502);
    res.end();
  }
}

http.createServer((req, res) => {
  const url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  if (PASS.some((p) => url.startsWith(p))) { void pass(req, res); return; }
  const file = path.join(dist, path.normalize(url === '/' ? '/index.html' : url.endsWith('/') ? url + 'index.html' : url));
  if (!file.startsWith(dist)) { res.writeHead(403).end(); return; }
  fs.stat(file, (err, st) => {
    if (err || !st.isFile()) { res.writeHead(404).end(); return; }
    res.writeHead(200, { 'Content-Type': types[path.extname(file)] ?? 'application/octet-stream', 'Content-Length': st.size, 'Cache-Control': 'no-store' });
    fs.createReadStream(file).pipe(res);
  });
}).listen(port, () => console.log(`orange preview: http://localhost:${port}/?orange=1  (data from ${upstream})`));
