// Routing data (BRouter's rd5 files, up to ~200 MB each) for the page and the app: GET / HEAD /segments/<E10_N45>.rd5 with
// Range. Our own copy lies in the maps bucket, so brouter.de sees only this server and gives each version out once:
//   segments/<tile>         the file; customMetadata etag + modified = brouter.de's, the names of the version the app compares
//   segments/check/<tile>   empty; customMetadata at = when brouter.de was last asked for a newer version, etag = the copy's
//   segments/wanted/<tile>  empty; asked for, but not here (or older than brouter.de's) – the hourly cron copies it
// A file not here yet is passed through from brouter.de at once; the copy is made by the cron, because work after an answer
// ends after 30 s on Cloudflare. A kept file is compared with brouter.de at most once a day, when someone asks for it. With
// brouter.de silent the copy stays good. Both ways give brouter.de's ETag, so a version is the same version either way.
// SEGMENTS_COPY = "off" (wrangler.toml): only passed through – nothing is noted or copied, and a copy already there is not
// given out; brouter.de silent = 502.
// To brouter.de goes only the file name, the byte range and our own User-Agent – nothing else of the caller's request.
// Data: OpenStreetMap contributors (ODbL), made by BRouter; the app and the page name the source.
import { ipHash } from "./maps.js";

const RD5 = /^\/segments\/([EW]\d{1,3}_[NS]\d{1,2}\.rd5)$/;
const UPSTREAM = "https://brouter.de/brouter/segments4/";
const USER_AGENT = "OnPath-server (+https://onpath.earth)";
const FILE = "segments/", CHECK = "segments/check/", WANTED = "segments/wanted/";
const HOUR = 3_600_000, DAY = 24 * HOUR;
const ASK_MS = 5_000;
/** Requests per IP and day when the environment names no number (wrangler.toml SEGMENTS_PER_IP_DAY). */
const PER_IP_DAY = 3000;
/** One cron run: files copied at most, no new one after RUN_MS, one file at most COPY_MS (a run may last 15 min). */
const COPIES = 20, RUN_MS = 8 * 60_000, COPY_MS = 5 * 60_000;

const copies = (env) => env.SEGMENTS_COPY !== "off";
const plain = (text, status, headers = {}) => new Response(text, { status, headers: { "cache-control": "no-store", ...headers } });

export async function handleSegments(request, env, fetchImpl = fetch, now = Date.now()) {
  const tile = RD5.exec(new URL(request.url).pathname)?.[1];
  if (!tile) return plain("not found", 404);
  if (await overDay(request, env, now)) {
    return plain("too many requests today", 429, { "retry-after": String(Math.ceil((DAY - (now % DAY)) / 1000)) });
  }
  try {
    const kept = copies(env) && await current(env, tile, fetchImpl, now) && await fromStore(request, env, tile);
    if (kept) return kept;
  } catch (e) {
    console.warn(`segments: our copy of ${tile} not readable (${String(e).slice(0, 120)}) – passed through`);
  }
  try {
    const r = await passThrough(request, tile, fetchImpl);
    if (r.ok && copies(env)) await want(env, tile);
    if (r.status < 500) return r;
    console.warn(`segments: brouter.de answered ${r.status} for ${tile}`);
  } catch (e) {
    console.warn(`segments: brouter.de not reachable for ${tile} (${String(e).slice(0, 120)})`);
  }
  const last = copies(env) ? await fromStore(request, env, tile) : null; // the last copy, if there is one
  return last ?? plain("routing data not reachable", 502);
}

/** Counts the request for this IP (daily salted hash, table map_quota) – true = over the day's limit. A broken counter never blocks. */
async function overDay(request, env, now) {
  if (!env.SYNC) return false;
  const day = new Date(now).toISOString().slice(0, 10);
  try {
    const k = "rd5:" + await ipHash(env, request.headers.get("cf-connecting-ip") ?? "?", day);
    const n = await env.SYNC.prepare(`INSERT INTO map_quota (k, period, n) VALUES (?1, ?2, 1)
      ON CONFLICT(k, period) DO UPDATE SET n = n + 1 RETURNING n`).bind(k, day).first("n");
    return n > (Number(env.SEGMENTS_PER_IP_DAY) || PER_IP_DAY);
  } catch (e) {
    console.warn(`segments: request not counted (${String(e).slice(0, 120)})`);
    return false;
  }
}

/** Our copy of [tile] is there and is brouter.de's version – asked at most once a day, an hour later when it was silent. */
async function current(env, tile, fetchImpl, now) {
  const { at, etag } = (await env.MAPS.head(CHECK + tile))?.customMetadata ?? {};
  if (!at) return false;
  if (now - Number(at) < DAY) return true;
  let next = now;
  try {
    const r = await fetchImpl(UPSTREAM + tile, { method: "HEAD", headers: { "user-agent": USER_AGENT }, signal: AbortSignal.timeout(ASK_MS) });
    if (r.ok && version(r) !== etag) return false;
    if (!r.ok) throw new Error(`HTTP ${r.status}`);
  } catch (e) {
    console.warn(`segments: no word on a newer ${tile} (${String(e).slice(0, 120)}) – the copy stays`);
    next = now - DAY + HOUR;
  }
  await note(env, CHECK + tile, { at: String(next), etag });
  return true;
}

const version = (r) => r.headers.get("etag") ?? r.headers.get("last-modified") ?? "";

/** An empty marker object. Two requests at once may write the same one (R2: one write a second per key) – the other one did it. */
async function note(env, key, customMetadata = {}) {
  try { await env.MAPS.put(key, "", { customMetadata }); }
  catch (e) { console.warn(`segments: ${key} not written (${String(e).slice(0, 120)})`); }
}

async function want(env, tile) {
  const there = await env.MAPS.head(WANTED + tile).catch(() => null); // expected: R2 silent – the write below says so
  if (!there) await note(env, WANTED + tile);
}

function fileHeaders(o) {
  const h = new Headers({ "content-type": "application/octet-stream", "accept-ranges": "bytes", "cache-control": "public, max-age=86400" });
  if (o.customMetadata?.etag) h.set("etag", o.customMetadata.etag);
  if (o.customMetadata?.modified) h.set("last-modified", o.customMetadata.modified);
  return h;
}

/** The answer from our copy; null = no copy. One range `bytes=a-b` / `bytes=a-` (what the app and the page ask), else the whole file. */
async function fromStore(request, env, tile) {
  const key = FILE + tile;
  const m = request.method === "GET" && /^bytes=(\d+)-(\d*)$/.exec(request.headers.get("range") ?? "");
  // the size first: a finished download asked on (416) must never get bytes, the app would add them to its file
  const o = await env.MAPS.head(key);
  if (!o) return null;
  const h = fileHeaders(o);
  if (request.method === "HEAD" || !m) {
    h.set("content-length", String(o.size));
    if (request.method === "HEAD") return new Response(null, { headers: h });
    const all = await env.MAPS.get(key, { onlyIf: { etagMatches: o.etag } });
    return all?.body ? new Response(all.body, { headers: h }) : null; // replaced between the two reads: passed through this once
  }
  const from = Number(m[1]), to = Math.min(m[2] ? Number(m[2]) : Infinity, o.size - 1);
  if (from > to) return new Response(null, { status: 416, headers: { "content-range": `bytes */${o.size}`, "accept-ranges": "bytes" } });
  const part = await env.MAPS.get(key, { range: { offset: from, length: to - from + 1 }, onlyIf: { etagMatches: o.etag } });
  if (!part?.body) return null;
  h.set("content-range", `bytes ${from}-${to}/${o.size}`);
  h.set("content-length", String(to - from + 1));
  return new Response(part.body, { status: 206, headers: h });
}

async function passThrough(request, tile, fetchImpl) {
  const headers = new Headers({ "user-agent": USER_AGENT });
  const range = request.headers.get("range");
  if (range) headers.set("range", range);
  const r = await fetchImpl(UPSTREAM + tile, { method: request.method, headers });
  const out = new Headers();
  for (const h of ["content-type", "content-length", "content-range", "accept-ranges", "etag", "last-modified"]) {
    const v = r.headers.get(h);
    if (v) out.set(h, v);
  }
  out.set("cache-control", r.ok ? "public, max-age=86400" : "no-store");
  return new Response(r.body, { status: r.status, headers: out });
}

/** Cron (index.js scheduled): copies the wanted files one after the other. A broken copy leaves the old file and stays wanted. */
export async function keepWanted(env, fetchImpl = fetch, clock = Date.now) {
  if (!env.MAPS || !copies(env)) return;
  const start = clock();
  const { objects } = await env.MAPS.list({ prefix: WANTED, limit: COPIES });
  for (const { key } of objects) {
    if (clock() - start > RUN_MS) break;
    const tile = key.slice(WANTED.length);
    try {
      const r = await fetchImpl(UPSTREAM + tile, { headers: { "user-agent": USER_AGENT }, signal: AbortSignal.timeout(COPY_MS) });
      const size = Number(r.headers.get("content-length"));
      if (r.status !== 200 || !size) throw new Error(`HTTP ${r.status}, ${size} bytes`);
      // R2 takes a stream only with its length known, and refuses it when the bytes do not add up
      const body = typeof FixedLengthStream === "undefined" ? r.body : r.body.pipeThrough(new FixedLengthStream(size));
      const etag = version(r);
      await env.MAPS.put(FILE + tile, body, { customMetadata: { etag, modified: r.headers.get("last-modified") ?? "" } });
      await note(env, CHECK + tile, { at: String(clock()), etag });
      await env.MAPS.delete(key);
      console.log(`segments: ${tile} copied, ${Math.round(size / 1_048_576)} MB`);
    } catch (e) {
      console.warn(`segments: ${tile} not copied (${String(e).slice(0, 120)}) – the next run tries again`);
    }
  }
}
