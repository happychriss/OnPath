// The web planner's host (docs/design/web-planner.md §9): one hostname for everything the page reads, so the browser
// needs no CORS and no app key. The planner is public (Cloudflare Access is off since web-planner.md §18.5); the
// workers.dev and preview addresses stay off (wrangler.toml), so the custom domain is the one address.
//   /data/<key>       map cells straight from the maps R2 bucket – the same files and code as the app's /v1/files
//   /segments/<rd5>   BRouter's rd5 files from brouter.de, passed through with Range (brouter.de sends no CORS
//                     header, so the browser cannot read it directly; the app downloads from there too)
//   /sync/v1/…        the plan sync mailbox (src/sync.js, docs/design/web-sync.md) – encrypted blobs only; the
//                     mailbox token guards it (no login – the phone app has none)
//   /maps/v1/cells/… map areas on demand: request + status passed to the doorman with the app key added here
//                     (src/maps.js, web-planner.md §17) – the browser never holds the key
//   /.well-known/assetlinks.json  Android App Links: plan links (#p=) and pairing links (#pair=) open OnPath (A-016)
//   everything else   the built page (web/app/dist, static assets)
// Before the login goes (A-011, web-planner.md §18): per-IP limits for /data/ (DATA_RATE) and /segments/
// (SEGMENTS_RATE) – generous for planning, against mass downloads; and search engines are kept out until launch
// (X-Robots-Tag on every answer + the page's meta robots) – one switch: INDEXING = "on" in wrangler.toml [vars].
import { serveFile } from "../../../tools/cloud/worker/src/api.js";
import { handleSync, purgeIdle } from "./sync.js";
import { handleMaps, purgeQuota, ipHash } from "./maps.js";
import { handleLive, purgeLive } from "./live.js";

// Android App Links (A-016): the apps' signing certificates (public – not secrets). The test key
// (keystore/onpath-test.keystore) is 21:F8…; „OnPath Test“ (com.onpath.app.test) is signed with it. The Play app-signing
// key goes into the com.onpath.app list. Both apps on every host: a statement for an app a host does not serve is harmless.
const TEST_KEY = "21:F8:7F:27:34:AA:30:2E:9F:82:C5:8E:56:F3:B0:17:5E:20:D1:01:E2:FA:29:2A:D1:D3:31:DD:77:16:6D:C7";
const app = (package_name, sha256_cert_fingerprints) => ({
  relation: ["delegate_permission/common.handle_all_urls"],
  target: { namespace: "android_app", package_name, sha256_cert_fingerprints },
});
export const ASSET_LINKS = JSON.stringify([
  app("com.onpath.app", [TEST_KEY, "D9:16:09:F5:65:60:CC:F9:3A:D5:A2:9B:97:41:8E:49:6E:35:DC:67:86:63:C1:80:56:16:52:D6:10:2A:D8:C3"]),
  app("com.onpath.app.test", [TEST_KEY]),
]);

const RD5 = /^\/segments\/([EW]\d{1,3}_[NS]\d{1,2}\.rd5)$/;
const UPSTREAM = "https://brouter.de/brouter/segments4/";

/** The simple security headers on every answer of the worker (/data, /sync, /live/v1, /maps, /segments, version.json).
 *  The pages and static files get them – plus the Content-Security-Policy – from web/app/public/_headers (assets bypass
 *  the worker); host.test.js keeps the two lists equal. */
export const SECURITY_HEADERS = {
  "x-content-type-options": "nosniff",
  "referrer-policy": "strict-origin-when-cross-origin",
  "x-frame-options": "DENY",
  "permissions-policy": "geolocation=(self), camera=(), microphone=(), payment=(), usb=(), serial=(), interest-cohort=()",
};

function secured(r) {
  const out = new Response(r.body, r); // headers of an assets / fetch answer are read-only
  for (const [k, v] of Object.entries(SECURITY_HEADERS)) out.headers.set(k, v);
  return out;
}

/** Every answer: noindex until launch; at launch (INDEXING = "on") the page's meta robots is taken out instead. */
export async function handle(request, env, fetchImpl = fetch) {
  const r = secured(await route(request, env, fetchImpl));
  // the live tour's page (/live/) is never for search engines, also after launch: a shared tour is private
  if (env.INDEXING === "on" && !new URL(request.url).pathname.startsWith("/live")) {
    const html = (r.headers.get("content-type") ?? "").includes("text/html");
    // HTMLRewriter exists on Cloudflare (not in the Node tests)
    return html && typeof HTMLRewriter !== "undefined" ? new HTMLRewriter().on('meta[name="robots"]', { element: (e) => e.remove() }).transform(r) : r;
  }
  const out = new Response(r.body, r); // headers of an assets / fetch answer are read-only
  out.headers.set("x-robots-tag", "noindex, nofollow");
  return out;
}

const tooMany = () => new Response("too many requests – try again in a minute", { status: 429, headers: { "retry-after": "60", "cache-control": "no-store" } });

async function route(request, env, fetchImpl) {
  const url = new URL(request.url);
  const p = url.pathname;
  if (p.startsWith("/data/") || p.startsWith("/segments/")) {
    if (request.method !== "GET" && request.method !== "HEAD") return new Response("method not allowed", { status: 405 });
    const limit = p.startsWith("/data/") ? env.DATA_RATE : env.SEGMENTS_RATE;
    // keyed by the daily salted hash of the IP (as sync.js / maps.js), never the plain address
    const key = await ipHash(env, request.headers.get("cf-connecting-ip") ?? "?", new Date().toISOString().slice(0, 10));
    if (limit && !(await limit.limit({ key })).success) return tooMany();
  }
  // plan and pairing links have their own path (owner 2026-11-28: https://plan.onpath.earth/p/#p=… – a new app opens /p/
  // as its App Link): in a browser they go to the planner page; the #fragment (the plan, the pairing) is never sent to
  // the server and the browser keeps it across the redirect
  if (p === "/p" || p.startsWith("/p/")) return Response.redirect(url.origin + "/" + url.search, 302);
  if (p === "/.well-known/assetlinks.json") {
    return new Response(ASSET_LINKS, { headers: { "content-type": "application/json", "cache-control": "public, max-age=3600" } });
  }
  if (p.startsWith("/.well-known/")) return new Response("not found", { status: 404 });
  if (p.startsWith("/sync/")) return handleSync(request, env);
  if (p.startsWith("/live/v1/")) return handleLive(request, env); // the live tracking box (src/live.js); /live/ itself is a page
  if (p.startsWith("/maps/")) return handleMaps(request, env, fetchImpl);
  if (p.startsWith("/data/")) return serveFile({ BUCKET: env.MAPS }, request, decodeURIComponent(p.slice(6)));
  if (p.startsWith("/segments/")) {
    const m = RD5.exec(p);
    if (!m) return new Response("not found", { status: 404 });
    const headers = new Headers({ "user-agent": "OnPath-web-planner (+https://github.com/happychriss/OnPath)" });
    const range = request.headers.get("range");
    if (range) headers.set("range", range);
    const r = await fetchImpl(UPSTREAM + m[1], { method: request.method, headers, cf: { cacheEverything: true, cacheTtl: 86400 } });
    const out = new Headers();
    for (const h of ["content-type", "content-length", "content-range", "accept-ranges", "etag", "last-modified"]) {
      const v = r.headers.get(h);
      if (v) out.set(h, v);
    }
    out.set("cache-control", "public, max-age=86400");
    return new Response(r.body, { status: r.status, headers: out });
  }
  if (p === "/near") return near(request);
  if (p.startsWith("/overview/") && request.method === "GET" && request.headers.get("range")) return overviewRange(request, env);
  if (p === "/version.json") {
    // the deployed build (the page's version.ts asks on focus): never from a cache, or an open tab never learns of it
    const r = await env.ASSETS.fetch(request);
    const out = new Response(r.body, r);
    out.headers.set("cache-control", "no-store");
    return out;
  }
  return env.ASSETS.fetch(request);
}

/**
 * The planner's first view without a kept one (owner 2026-12-06 09:48: „beim ersten mal brauchen wir den ungefähren ort aus
 * der internet-adresse“): the place Cloudflare gives this request (request.cf, from the IP address), rounded to 0.1° – about
 * 10 km, a town, never an address – and the town's name (cf.city) for the first visit's question. Only the page is answered
 * (header x-onpath-page: 1 – a fixed sign, no browser id). Nothing is stored or logged, no third party; no place known → 204 and the page opens as before.
 * Never cached (another visitor is somewhere else).
 */
function near(request) {
  // the planner page says it is the page (a fixed header, no browser id – the privacy text names none); a bare fetcher gets nothing
  if (request.headers.get("x-onpath-page") !== "1") return new Response(null, { status: 204, headers: { "cache-control": "no-store" } });
  const cf = request.cf ?? {};
  const lat = Number(cf.latitude), lon = Number(cf.longitude);
  const headers = { "cache-control": "no-store", "content-type": "application/json" };
  if (!Number.isFinite(lat) || !Number.isFinite(lon) || Math.abs(lat) > 85 || Math.abs(lon) > 180) return new Response(null, { status: 204, headers: { "cache-control": "no-store" } });
  const r = (v) => Math.round(v * 10) / 10;
  // the town's name as Cloudflare gives it (owner 2026-12-06 11:08: „du bist vermutlich in der gegend von …“) – a town, never
  // an address: no country, postcode, region or IP
  const city = typeof cf.city === "string" && cf.city.trim() ? cf.city.trim().slice(0, 64) : undefined;
  return new Response(JSON.stringify({ lon: r(lon), lat: r(lat), ...(city ? { city } : {}) }), { headers });
}

/**
 * A range of an overview file (/overview/*.pmtiles: base 2.8 MB, hillshade 11.5 MB). The static assets answer a range with
 * the whole file, so the page loaded 14 MB on every start (planer-start-messung 2026-12-06); here the host cuts the range
 * from the asset's stream – only the bytes up to the range's end are read, only the range goes out (206). One range
 * `bytes=a-b` / `bytes=a-` (what pmtiles asks); anything else, or an asset without a size: the asset as it is.
 */
async function overviewRange(request, env) {
  const m = /^bytes=(\d+)-(\d*)$/.exec(request.headers.get("range") ?? "");
  const whole = await env.ASSETS.fetch(new Request(request.url, { method: "GET" }));
  if (!m || !whole.ok || !whole.body) return whole;
  const size = Number(whole.headers.get("content-length") ?? NaN);
  const start = Number(m[1]);
  const known = Number.isFinite(size);
  if (known && start >= size) {
    whole.body.cancel().catch(() => {}); // expected: the body is not needed
    return new Response(null, { status: 416, headers: { "content-range": `bytes */${size}`, "accept-ranges": "bytes" } });
  }
  const last = m[2] ? Number(m[2]) : (known ? size - 1 : Infinity);
  const end = known ? Math.min(last, size - 1) : last;
  if (!known && !Number.isFinite(end)) return whole; // an open range without a size: the whole file, as before
  const out = new Uint8Array(end - start + 1);
  let at = 0, got = 0;
  const reader = whole.body.getReader();
  while (got < out.length) {
    const { value, done } = await reader.read();
    if (done) break;
    const from = Math.max(0, start - at), to = Math.min(value.length, end + 1 - at);
    if (to > from) { out.set(value.subarray(from, to), got); got += to - from; }
    at += value.length;
  }
  reader.cancel().catch(() => {}); // expected: the rest of the file is not needed
  const total = known ? size : "*";
  const headers = new Headers({ "content-type": whole.headers.get("content-type") ?? "application/octet-stream", "accept-ranges": "bytes",
    "content-range": `bytes ${start}-${start + got - 1}/${total}`, "cache-control": whole.headers.get("cache-control") ?? "public, max-age=0, must-revalidate" });
  const etag = whole.headers.get("etag");
  if (etag) headers.set("etag", etag);
  return new Response(out.subarray(0, got), { status: 206, headers });
}

export default {
  fetch: (request, env) => handle(request, env),
  scheduled: (_event, env, ctx) => ctx.waitUntil(Promise.all([purgeIdle(env), purgeQuota(env), purgeLive(env)])),
};
