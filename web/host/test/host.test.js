// The host's routing: map files from R2 (with Range), routing data from our copy of brouter.de's, the page from the assets.
import { test } from "node:test";
import assert from "node:assert/strict";
import { handle } from "../src/index.js";
import { handleSegments, keepWanted } from "../src/segments.js";
import { purgeQuota } from "../src/maps.js";
import { fakeD1 } from "./fake-d1.js";

const files = { "cells/f2/10/543/361/current.json": '{"version":"2026-10-23-s4"}', "cells/f2/10/543/361/2026-10-23-s4/base.pmtiles": "0123456789",
  // a region package (z7 tile, map-cells.md): same layout as a cell
  "cells/f2/7/68/44/current.json": '{"version":"2026-10-28-s1"}', "cells/f2/7/68/44/2026-10-28-s1/hillshade.pmtiles": "abcdefghij" };
const bucket = {
  async head(k) { return k in files ? obj(k) : null; },
  async get(k, opts = {}) {
    if (!(k in files)) return null;
    const range = opts.range?.get?.("range");
    const m = range && /bytes=(\d+)-(\d+)/.exec(range);
    const body = m ? files[k].slice(Number(m[1]), Number(m[2]) + 1) : files[k];
    return { ...obj(k), body: new Response(body).body, range: m ? { offset: Number(m[1]), length: Number(m[2]) - Number(m[1]) + 1 } : undefined };
  },
};
const obj = (k) => ({ size: files[k].length, httpEtag: '"e"', writeHttpMetadata() {} });
const env = { MAPS: bucket, ASSETS: { fetch: async (r) => new Response("page " + new URL(r.url).pathname) } };
const H = "https://planer.example.org";

test("map cell file with Range", async () => {
  const r = await handle(new Request(H + "/data/cells/f2/10/543/361/2026-10-23-s4/base.pmtiles", { headers: { range: "bytes=2-4" } }), env);
  assert.equal(r.status, 206);
  assert.equal(await r.text(), "234");
  assert.equal(r.headers.get("content-range"), "bytes 2-4/10");
});

test("current.json is not cached long; missing cell is 404", async () => {
  const r = await handle(new Request(H + "/data/cells/f2/10/543/361/current.json"), env);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get("cache-control"), "no-cache");
  assert.equal((await handle(new Request(H + "/data/cells/f2/10/1/1/current.json"), env)).status, 404);
});

test("region package files (z7) are served like cells", async () => {
  const c = await handle(new Request(H + "/data/cells/f2/7/68/44/current.json"), env);
  assert.equal(c.status, 200);
  assert.equal((await c.json()).version, "2026-10-28-s1");
  const r = await handle(new Request(H + "/data/cells/f2/7/68/44/2026-10-28-s1/hillshade.pmtiles", { headers: { range: "bytes=0-2" } }), env);
  assert.equal(r.status, 206);
  assert.equal(await r.text(), "abc");
  assert.equal((await handle(new Request(H + "/data/cells/f2/7/1/1/current.json"), env)).status, 404);
});

test("only cell files are readable from the bucket", async () => {
  for (const p of ["/data/status/f2/x.json", "/data/cells/../secret", "/data/"])
    assert.equal((await handle(new Request(H + p), env)).status, 404, p);
  assert.equal((await handle(new Request(H + "/data/cells/f2/10/543/361/current.json", { method: "PUT", body: "x" }), env)).status, 405);
});

/** R2 as the routing data uses it: head / get with a range and a condition / put / delete / list. */
function fakeR2() {
  const m = new Map();
  const meta = (k) => ({ key: k, size: m.get(k).data.length, etag: m.get(k).data, customMetadata: m.get(k).customMetadata });
  return {
    m, async head(k) { return m.has(k) ? meta(k) : null; },
    async get(k, opts = {}) {
      if (!m.has(k)) return null;
      const all = m.get(k).data, r = opts.range;
      if (opts.onlyIf && opts.onlyIf.etagMatches !== all) return meta(k); // R2: the object without a body
      return { ...meta(k), body: new Response(r ? all.slice(r.offset, r.offset + r.length) : all).body };
    },
    async put(k, body, { customMetadata } = {}) { m.set(k, { data: await new Response(body).text(), customMetadata }); },
    async delete(k) { m.delete(k); },
    async list({ prefix, limit = 1000 }) { return { objects: [...m.keys()].filter((k) => k.startsWith(prefix)).slice(0, limit).map(meta) }; },
  };
}

// Anna's phone needs Meran, later Ben's; brouter.de brings a new version, then it is down. What the phone reads (range, size,
// ETag, date) is the same from the copy as from brouter.de, and brouter.de never learns who asked.
test("routing data: passed through once, then from our copy; a new version comes within a day; brouter.de down does not matter", async () => {
  const DAY = 86_400_000, T = Date.parse("2026-12-25T10:00:00Z"), TILE = "/segments/E10_N45.rd5";
  let remote = { data: "0123456789", etag: '"v1"', modified: "Sat, 19 Dec 2026 02:00:00 GMT" }, down = false;
  const asked = [];
  const brouter = async (url, init) => {
    asked.push({ url, method: init.method ?? "GET", headers: Object.fromEntries(new Headers(init.headers)) });
    if (down) throw new Error("connect timeout");
    const r = /^bytes=(\d+)-(\d+)$/.exec(new Headers(init.headers).get("range") ?? "");
    const part = r ? remote.data.slice(Number(r[1]), Number(r[2]) + 1) : remote.data;
    return new Response(init.method === "HEAD" ? null : part, { status: r ? 206 : 200, headers: { etag: remote.etag, "last-modified": remote.modified,
      "content-length": String(part.length), ...(r ? { "content-range": `bytes ${r[1]}-${r[2]}/${remote.data.length}` } : {}) } });
  };
  const e = { MAPS: fakeR2(), SYNC: fakeD1(), MAP_KEY: "k" };
  const phone = (at, headers = { range: "bytes=2-4" }, method = "GET") => handleSegments(new Request(H + TILE, { method, headers: {
    "user-agent": "OnPath/0.18.25 (+https://onpath.earth)", "cf-connecting-ip": "203.0.113.7", "x-forwarded-for": "203.0.113.7",
    "accept-language": "de-IT", cookie: "a=b", referer: H + "/", ...headers } }), e, brouter, at);
  const reads = async (r, text, etag) => {
    assert.equal(r.status, 206);
    assert.equal(r.headers.get("content-range"), "bytes 2-4/10");
    assert.equal(r.headers.get("etag"), etag);
    assert.equal(await r.text(), text);
  };
  const quiet = console.warn, log = console.log; console.warn = console.log = () => {}; // the server's own lines
  try {
    // nobody asked before: brouter.de's answer at once, the copy with the next cron
    await reads(await phone(T), "234", '"v1"');
    await keepWanted(e, brouter, () => T + 60_000);
    // the only things brouter.de saw: the file name, the range, our own fixed name
    assert.deepEqual(asked, [
      { url: "https://brouter.de/brouter/segments4/E10_N45.rd5", method: "GET", headers: { range: "bytes=2-4", "user-agent": "OnPath-server (+https://onpath.earth)" } },
      { url: "https://brouter.de/brouter/segments4/E10_N45.rd5", method: "GET", headers: { "user-agent": "OnPath-server (+https://onpath.earth)" } }]);

    // from now on the copy answers alone: a range, the date (HEAD), the whole file, a finished download asked on
    asked.length = 0;
    await reads(await phone(T + DAY / 2), "234", '"v1"');
    const head = await phone(T + DAY / 2, {}, "HEAD");
    assert.equal(head.headers.get("last-modified"), remote.modified);
    assert.equal(head.headers.get("content-length"), "10");
    assert.equal(await (await phone(T + DAY / 2, {})).text(), "0123456789");
    assert.equal((await phone(T + DAY / 2, { range: "bytes=10-" })).status, 416);
    assert.equal(asked.length, 0);

    // a day later brouter.de is asked once whether there is a newer one – not again that day
    await reads(await phone(T + 1.5 * DAY), "234", '"v1"');
    await reads(await phone(T + 1.6 * DAY), "234", '"v1"');
    assert.deepEqual(asked.map((a) => [a.method, Object.keys(a.headers)]), [["HEAD", ["user-agent"]]]);

    // the weekly new version: the next asker gets it at once, the copy follows
    remote = { data: "abcdefghij", etag: '"v2"', modified: "Sat, 26 Dec 2026 02:00:00 GMT" };
    await reads(await phone(T + 3 * DAY), "cde", '"v2"');
    await keepWanted(e, brouter, () => T + 3 * DAY + 60_000);

    // SEGMENTS_COPY = "off" (production): the same file and version straight from brouter.de, although a copy lies there; nothing is noted or copied
    const other = "/segments/E5_N50.rd5", before = (await e.MAPS.list({ prefix: "segments/" })).objects.length;
    const off = (init, tile = TILE) => handleSegments(new Request(H + tile, init), { ...e, SEGMENTS_COPY: "off" }, brouter, T + 3 * DAY + 120_000);
    asked.length = 0;
    await reads(await off({ headers: { range: "bytes=2-4" } }), "cde", '"v2"');
    assert.equal((await off({ method: "HEAD" })).headers.get("content-length"), "10");
    assert.equal((await off({}, other)).status, 200);
    await keepWanted({ ...e, SEGMENTS_COPY: "off" }, brouter, () => T + 3 * DAY + 180_000);
    assert.deepEqual(asked.map((a) => a.method), ["GET", "HEAD", "GET"]);
    assert.equal((await e.MAPS.list({ prefix: "segments/" })).objects.length, before);
    down = true;
    assert.equal((await off({})).status, 502);

    // brouter.de is down for days: the copy still answers, and brouter.de is tried once an hour, not by every phone
    down = true; asked.length = 0;
    await reads(await phone(T + 9 * DAY), "cde", '"v2"');
    await reads(await phone(T + 9 * DAY + 1000), "cde", '"v2"');
    assert.equal(asked.length, 1);
    // a file never asked for before: said honestly
    assert.equal((await handleSegments(new Request(H + "/segments/E5_N50.rd5"), e, brouter, T + 9 * DAY)).status, 502);
  } finally { console.warn = quiet; console.log = log; }
});

test("only rd5 file names go upstream", async () => {
  const fake = async () => { throw new Error("must not fetch"); };
  // "../" is resolved by the URL parser before we see it (→ a page path); odd names never reach brouter.de
  for (const p of ["/segments/../../etc", "/segments/x.rd5", "/segments/E10_N45.rd5.bak", "/segments/a/E10_N45.rd5"])
    await handle(new Request(H + p), env, fake); // the fake throws if called
  assert.equal((await handle(new Request(H + "/segments/x.rd5"), env, fake)).status, 404);
});

test("everything else is the page", async () => {
  assert.equal(await (await handle(new Request(H + "/index.html"), env)).text(), "page /index.html");
});

const limiter = (max) => { const n = new Map(); return { async limit({ key }) { n.set(key, (n.get(key) ?? 0) + 1); return { success: n.get(key) <= max }; } }; };

test("per-IP limits for /data/ and /segments/ (A-011): over the limit → 429 with Retry-After, other IPs go on", async () => {
  const e = { ...env, DATA_RATE: limiter(2), SEGMENTS_RATE: limiter(1) };
  const get = (p, ip) => handle(new Request(H + p, { headers: { "cf-connecting-ip": ip } }), e, async () => new Response("rd5"));
  const file = "/data/cells/f2/10/543/361/current.json";
  assert.equal((await get(file, "1.1.1.1")).status, 200);
  assert.equal((await get(file, "1.1.1.1")).status, 200);
  const r = await get(file, "1.1.1.1");
  assert.equal(r.status, 429);
  assert.equal(r.headers.get("retry-after"), "60");
  assert.equal((await get(file, "2.2.2.2")).status, 200);
  assert.equal((await get("/segments/E10_N45.rd5", "1.1.1.1")).status, 200, "segments count on their own");
  assert.equal((await get("/segments/E10_N45.rd5", "1.1.1.1")).status, 429);
  assert.equal((await get("/index.html", "1.1.1.1")).status, 200, "the page itself is not limited");

  // routing data counts per day too, on its own: it takes nothing from the day's new map areas
  const d = { ...env, MAPS: fakeR2(), SYNC: fakeD1(), MAP_KEY: "k", SEGMENTS_PER_IP_DAY: "2" }, noon = Date.parse("2026-12-25T12:00:00Z");
  const rd5 = (ip, at) => handleSegments(new Request(H + "/segments/E10_N45.rd5", { headers: { "cf-connecting-ip": ip } }), d, async () => new Response("rd5"), at);
  assert.deepEqual([(await rd5("1.1.1.1", noon)).status, (await rd5("1.1.1.1", noon)).status, (await rd5("2.2.2.2", noon)).status], [200, 200, 200]);
  const full = await rd5("1.1.1.1", noon);
  assert.equal(full.status, 429);
  assert.equal(full.headers.get("retry-after"), String(12 * 3600), "until the next day (UTC)");
  assert.equal((await rd5("1.1.1.1", noon + 86_400_000)).status, 200);
  const rows = d.SYNC.sqlite.prepare("SELECT k FROM map_quota").all().map((x) => x.k);
  assert.ok(rows.length === 3 && rows.every((k) => /^rd5:[0-9a-f]{32}$/.test(k)), "only daily hashes, no plain IP: " + rows);
  await purgeQuota(d, noon + 86_400_000); // the app's privacy page: two days at most – the first day's hashes are gone the next day
  assert.deepEqual(d.SYNC.sqlite.prepare("SELECT DISTINCT period FROM map_quota").all().map((x) => x.period), ["2026-12-26"]);
});

test("search engines kept out until launch: X-Robots-Tag on every answer; INDEXING = on drops it", async () => {
  for (const p of ["/", "/data/cells/f2/10/543/361/current.json", "/sync/v1/x"]) {
    assert.equal((await handle(new Request(H + p), env)).headers.get("x-robots-tag"), "noindex, nofollow", p);
  }
  assert.equal((await handle(new Request(H + "/"), { ...env, INDEXING: "on" })).headers.get("x-robots-tag"), null);
  // the live tour's page stays out of search engines also after launch (a shared tour is private)
  assert.equal((await handle(new Request(H + "/live/"), { ...env, INDEXING: "on" })).headers.get("x-robots-tag"), "noindex, nofollow");
});

test("Android App Links: assetlinks.json, 200, JSON, no redirect (A-016)", async () => {
  const r = await handle(new Request(H + "/.well-known/assetlinks.json"), env);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get("content-type"), "application/json");
  assert.equal(r.headers.get("location"), null);
  const j = await r.json();
  assert.equal(j[0].target.package_name, "com.onpath.app");
  assert.deepEqual(j[0].relation, ["delegate_permission/common.handle_all_urls"]);
  assert.deepEqual(j[0].target.sha256_cert_fingerprints, ["21:F8:7F:27:34:AA:30:2E:9F:82:C5:8E:56:F3:B0:17:5E:20:D1:01:E2:FA:29:2A:D1:D3:31:DD:77:16:6D:C7",
      "D9:16:09:F5:65:60:CC:F9:3A:D5:A2:9B:97:41:8E:49:6E:35:DC:67:86:63:C1:80:56:16:52:D6:10:2A:D8:C3"]);
  assert.equal(j[1].target.package_name, "com.onpath.app.test"); // „OnPath Test“, the test key
  assert.deepEqual(j[1].relation, ["delegate_permission/common.handle_all_urls"]);
  assert.deepEqual(j[1].target.sha256_cert_fingerprints, ["21:F8:7F:27:34:AA:30:2E:9F:82:C5:8E:56:F3:B0:17:5E:20:D1:01:E2:FA:29:2A:D1:D3:31:DD:77:16:6D:C7"]);
  assert.equal(j.length, 2);
  assert.equal((await handle(new Request(H + "/.well-known/other"), env)).status, 404);
});

test("plan links under /p/ (owner): /p and /p/… go to the planner page, the query kept (the #fragment stays in the browser)", async () => {
  for (const [path, to] of [["/p", "/"], ["/p/", "/"], ["/p/?lang=de", "/?lang=de"], ["/p/index.html", "/"]]) {
    const r = await handle(new Request(H + path, { redirect: "manual" }), env);
    assert.equal(r.status, 302, path);
    assert.equal(new URL(r.headers.get("location")).pathname + new URL(r.headers.get("location")).search, to, path);
  }
  // other paths that start with p are not plan links
  assert.notEqual((await handle(new Request(H + "/privacy"), env)).status, 302);
});

test("version.json (the deployed build, version.ts): never cached, an open tab sees a new planner", async () => {
  const r = await handle(new Request(H + "/version.json"), env);
  assert.equal(r.status, 200);
  assert.equal(r.headers.get("cache-control"), "no-store");
  assert.equal(await r.text(), "page /version.json");
});

test("the per-IP limits never see a plain IP: a daily salted hash is the key (owner, doorman 2e851ef)", async () => {
  const keys = [];
  const e = { ...env, MAP_KEY: "k", DATA_RATE: { limit: async ({ key }) => { keys.push(key); return { success: true }; } } };
  await handle(new Request(H + "/data/cells/f2/10/543/361/current.json", { headers: { "cf-connecting-ip": "203.0.113.7" } }), e);
  assert.equal(keys.length, 1);
  assert.ok(!keys[0].includes("203.0.113.7") && /^[0-9a-f]{16,}$/.test(keys[0]), keys[0]);
});

test("security headers: on every worker answer and equal to web/app/public/_headers (pages carry the CSP from there)", async () => {
  const { readFileSync } = await import("node:fs");
  const { SECURITY_HEADERS } = await import("../src/index.js");
  const file = readFileSync(new URL("../../app/public/_headers", import.meta.url), "utf8");
  const fromFile = Object.fromEntries([...file.matchAll(/^\s+([A-Za-z-]+):\s*(.*)$/gm)].map((m) => [m[1].toLowerCase(), m[2].trim()]));
  for (const [k, v] of Object.entries(SECURITY_HEADERS)) assert.equal(fromFile[k], v, k + " differs from _headers");
  assert.match(fromFile["content-security-policy"], /default-src 'self'.*frame-ancestors 'none'/);
  for (const p of ["/data/cells/f2/10/543/361/current.json", "/segments/nope", "/.well-known/x", "/version.json", "/page"]) {
    const r = await handle(new Request(H + p), env);
    for (const [k, v] of Object.entries(SECURITY_HEADERS)) assert.equal(r.headers.get(k), v, p + " " + k);
  }
});

// the overview files (/overview/*.pmtiles, 2.8 + 11.5 MB) are static assets – the assets answer a range with the whole file
// (measured: 14 MB on every start); the host cuts the range itself: 206, only the bytes asked for
const big = "0123456789".repeat(100000); // 1 MB
const envAssets = { ...env, ASSETS: { fetch: async (r) => new URL(r.url).pathname === "/overview/base.pmtiles"
  ? new Response(big, { headers: { etag: '"ov1"', "content-type": "application/octet-stream", "content-length": String(big.length) } }) : new Response("page", { status: 200 }) } };

test("overview file: a range comes back as 206 with only those bytes", async () => {
  const r = await handle(new Request(H + "/overview/base.pmtiles", { headers: { range: "bytes=500003-500012" } }), envAssets);
  assert.equal(r.status, 206);
  assert.equal(await r.text(), "3456789012");
  assert.equal(r.headers.get("content-range"), `bytes 500003-500012/${big.length}`);
  assert.equal(r.headers.get("accept-ranges"), "bytes");
  assert.equal(r.headers.get("etag"), '"ov1"');
});

test("overview file: an open range to the end, and no range = the whole file", async () => {
  const r = await handle(new Request(H + "/overview/base.pmtiles", { headers: { range: `bytes=${big.length - 4}-` } }), envAssets);
  assert.equal(r.status, 206);
  assert.equal(await r.text(), "6789");
  const w = await handle(new Request(H + "/overview/base.pmtiles"), envAssets);
  assert.equal(w.status, 200);
  assert.equal((await w.text()).length, big.length);
});

test("overview file: a range past the end is 416", async () => {
  const r = await handle(new Request(H + "/overview/base.pmtiles", { headers: { range: `bytes=${big.length + 10}-${big.length + 20}` } }), envAssets);
  assert.equal(r.status, 416);
  assert.equal(r.headers.get("content-range"), `bytes */${big.length}`);
});

// the first visit's rough place (owner: „beim ersten mal brauchen wir den ungefähren ort aus der
// internet-adresse“): /near answers Cloudflare's place of the request rounded to 0.1° (about 10 km) – nothing stored, no IP
test("near: the request's rough place, rounded to 0.1°, never cached", async () => {
  const req = new Request(H + "/near", { headers: { "x-onpath-page": "1" } });
  Object.defineProperty(req, "cf", { value: { latitude: "50.94129", longitude: "6.95777", city: "Köln", country: "DE" } });
  const r = await handle(req, env);
  assert.equal(r.status, 200);
  assert.deepEqual(await r.json(), { lon: 7, lat: 50.9, city: "Köln" });
  assert.equal(r.headers.get("cache-control"), "no-store");
});

test("near: no place known → 204, the page opens as before", async () => {
  const r = await handle(new Request(H + "/near", { headers: { "x-onpath-page": "1" } }), env);
  assert.equal(r.status, 204);
});

test("near: a fetcher without the page's sign gets nothing (204), even with a place – also with a browser id", async () => {
  const req = new Request(H + "/near", { headers: { "x-onpath-browser": "0123456789abcdef0123456789abcdef" } });
  Object.defineProperty(req, "cf", { value: { latitude: "50.94129", longitude: "6.95777", city: "Köln" } });
  const r = await handle(req, env);
  assert.equal(r.status, 204);
  assert.equal(r.headers.get("cache-control"), "no-store");
});

test("near keeps what the privacy text promises: only the rounded place to the browser, no binding touched, nothing logged", async () => {
  const touched = [];
  const watched = new Proxy({}, { get(_, k) { touched.push(String(k)); return undefined; } }); // any D1 / KV / R2 / limiter would show here
  const said = [];
  const keep = { log: console.log, info: console.info, warn: console.warn, error: console.error };
  for (const k of Object.keys(keep)) console[k] = (...a) => said.push(a.join(" "));
  try {
    const req = new Request(H + "/near", { headers: { "cf-connecting-ip": "203.0.113.7", "x-onpath-page": "1" } });
    Object.defineProperty(req, "cf", { value: { latitude: "50.94129", longitude: "6.95777", city: "Köln", postalCode: "50667", country: "DE" } });
    const r = await handle(req, watched);
    const body = await r.text();
    assert.equal(body, '{"lon":7,"lat":50.9,"city":"Köln"}', "only the place rounded to 0.1° and the town's name – no postcode, country or IP");
    assert.equal(r.headers.get("cache-control"), "no-store", "never cached: the next visitor is somewhere else");
    assert.ok(!r.headers.get("set-cookie"), "no cookie");
  } finally { Object.assign(console, keep); }
  // INDEXING is the deploy switch for robots headers (handle), no storage – every binding (D1, KV, R2, limiter) would show here
  assert.deepEqual(touched.filter((k) => !["then", "INDEXING"].includes(k)), [], `no binding read for /near (no D1, KV, R2, cache): ${touched}`);
  assert.deepEqual(said, [], "nothing logged");
});
