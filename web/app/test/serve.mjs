// Tiny static server for the tests: the built page (web/app/dist), cases.json, and rd5 files with HTTP range
// support (like brouter.de / R2). No dependencies.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import './slow.mjs'; // SMOKE_CPU_SLOW=<rate>: every page slower on purpose (slow.mjs); nothing without it

const types = { '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.wasm': 'application/wasm',
  '.json': 'application/json', '.css': 'text/css', '.svg': 'image/svg+xml', '.png': 'image/png', '.pmtiles': 'application/octet-stream' };

/**
 * [dataDir] = a map store root (cells/f2/10/<x>/<y>/…, like the R2 bucket), served at /data/.
 * [sync] = (Request) => Promise<Response> for /sync/ (the host's mailbox on a fake D1, see sync-smoke.mjs).
 * [live] = the same for /live/v1/ (the live tracking box, see live-smoke.mjs).
 * [maps] = the same for /maps/ (map areas on demand: the host's proxy with a fake doorman, see areas-smoke.mjs).
 * [headers] = response headers added to every answer (the security headers of public/_headers, csp-smoke.mjs).
 * [log] = an array that gets every request path (what the page fetched).
 * [intercept] = (req, res) => true when it answered the request itself (faults: 404, 429, slow – see cells-smoke.mjs).
 */
export function serve({ dist, segments, mapDir = null, dataDir = null, extra = {}, port = 0, sync = null, maps = null, live = null, log = null, intercept = null, headers = null }) {
  const server = http.createServer((req, res) => {
    for (const [k, v] of Object.entries(headers ?? {})) res.setHeader(k, v); // e.g. the host's security headers (csp-smoke.mjs)
    log?.push(req.url);
    if (intercept?.(req, res)) return;
    if (sync && req.url.startsWith('/sync/')) { forward(sync, req, res); return; }
    if (maps && req.url.startsWith('/maps/')) { forward(maps, req, res); return; }
    if (live && req.url.startsWith('/live/v1/')) { forward(live, req, res); return; } // the live box (live-smoke.mjs)
    // the online search (web/host/src/search.js): nothing found, unless a test answers it itself (ctx.route)
    if (req.url.startsWith('/search/v1/')) { res.writeHead(200, { 'Content-Type': 'application/json' }).end('{"type":"FeatureCollection","features":[]}'); return; }
    const url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
    // plan links under /p/ go to the page (web/host/src/index.js, owner 2026-11-28)
    if (url === '/p' || url.startsWith('/p/')) { res.writeHead(302, { Location: '/' + (new URL(req.url, 'http://x').search) }).end(); return; }
    let file;
    if (url.startsWith('/segments/')) file = path.join(segments, path.basename(url));
    else if (url.startsWith('/map/') && mapDir) file = path.join(mapDir, path.basename(url));
    else if (url.startsWith('/data/') && dataDir) file = path.join(dataDir, path.normalize(url.slice(6)));
    else if (extra[url]) file = extra[url];
    else file = path.join(dist, path.normalize(url === '/' ? '/index.html' : url.endsWith('/') ? url + 'index.html' : url));
    if (!file.startsWith(dist) && !file.startsWith(segments) && !(mapDir && file.startsWith(mapDir)) && !(dataDir && file.startsWith(dataDir)) && !Object.values(extra).includes(file)) { res.writeHead(403).end(); return; }
    fs.stat(file, (err, st) => {
      if (err || !st.isFile()) { res.writeHead(404).end(); return; }
      const head = { 'Content-Type': types[path.extname(file)] ?? 'application/octet-stream', 'Accept-Ranges': 'bytes' };
      const m = /^bytes=(\d+)-(\d*)$/.exec(req.headers.range ?? '');
      if (m) {
        const start = Number(m[1]); const end = m[2] ? Math.min(Number(m[2]), st.size - 1) : st.size - 1;
        res.writeHead(206, { ...head, 'Content-Range': `bytes ${start}-${end}/${st.size}`, 'Content-Length': end - start + 1 });
        fs.createReadStream(file, { start, end }).pipe(res);
      } else {
        res.writeHead(200, { ...head, 'Content-Length': st.size });
        fs.createReadStream(file).pipe(res);
      }
    });
  });
  return new Promise((resolve) => server.listen(port, '127.0.0.1', () => resolve({ server, url: `http://127.0.0.1:${server.address().port}/` })));
}

/** A node request → a fetch Request → [handler] → back to node (only for the small sync mailbox and the maps proxy). */
async function forward(handler, req, res) {
  const chunks = [];
  for await (const c of req) chunks.push(c);
  const body = chunks.length ? Buffer.concat(chunks) : undefined;
  const r = await handler(new Request('http://127.0.0.1' + req.url, {
    method: req.method, headers: req.headers, body: req.method === 'GET' || req.method === 'HEAD' ? undefined : body,
  }));
  res.writeHead(r.status, Object.fromEntries(r.headers));
  res.end(Buffer.from(await r.arrayBuffer()));
}
