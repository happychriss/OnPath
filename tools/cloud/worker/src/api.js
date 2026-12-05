// HTTP API /v1 (docs/design/map-cells.md §8).
import { config } from "./config.js";
import { parseCellId } from "./cells.js";
import { slotCount } from "./eta.js";
import { globalFetch } from "./gcp.js";
import { HttpError, log, pickFormat, pump, requestCells, statusFor } from "./queue.js";

const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

export const json = (body, status = 200, headers = {}) =>
  new Response(JSON.stringify(body), { status, headers: { ...JSON_HEADERS, ...headers } });

const enc = new TextEncoder();

async function sha(s) {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", enc.encode(s)));
}

/** Constant-time check of X-OnPath-Key against the comma-separated secret APP_KEYS (rotation: old,new). */
export async function keyOk(env, given) {
  const keys = String(env.APP_KEYS || "").split(",").map((k) => k.trim()).filter(Boolean);
  if (!given || !keys.length) return false;
  const g = await sha(given);
  let ok = false;
  for (const k of keys) {
    const h = await sha(k);
    let diff = 0;
    for (let i = 0; i < h.length; i++) diff |= h[i] ^ g[i];
    ok = ok || diff === 0;
  }
  return ok;
}

/**
 * The rate-limit key of an IP: "ip:" + HMAC-SHA-256(salt, ip), 32 hex chars – the plain address is never stored.
 * The salt rotates daily (UTC): SHA-256 of the secret APP_KEYS (sorted, so the order in the secret does not matter)
 * and the day – no extra secret; without APP_KEYS the doorman answers 503 before any rate limit. Yesterday's hashes
 * cannot be linked to today's, and without the secret they cannot be turned back into addresses (IPv4 is small enough
 * to try them all, hence a secret salt, not a public one). The window is one minute and starts at :00, so the daily
 * change (at 00:00) never splits a window; a key rotation restarts at most one minute's count.
 */
export async function ipKey(env, ip, now = Date.now()) {
  const keys = String(env.APP_KEYS || "").split(",").map((k) => k.trim()).filter(Boolean).sort().join(",");
  const day = new Date(now).toISOString().slice(0, 10);
  const salt = await sha(`onpath-ratelimit|${day}|${keys}`);
  const k = await crypto.subtle.importKey("raw", salt, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const mac = new Uint8Array(await crypto.subtle.sign("HMAC", k, enc.encode(ip)));
  return "ip:" + [...mac.subarray(0, 16)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** Fixed-window counter per IP (as [ipKey]) and minute in D1; rows older than 2 minutes go with the cron's
 *  housekeeping. Fails open (a broken counter must not block the app). */
export async function rateLimited(env, cfg, ip, now = Date.now(), limit = cfg.rateLimitPerMin, prefix = "") {
  if (!limit) return false;
  const win = Math.floor(now / 60_000);
  try {
    const r = await env.DB.prepare(`INSERT INTO ratelimit (key, win, count) VALUES (?1, ?2, 1)
        ON CONFLICT (key) DO UPDATE SET count = CASE WHEN win = ?2 THEN count + 1 ELSE 1 END, win = ?2
        RETURNING count`).bind(prefix + (await ipKey(env, ip, now)), win).first();
    return r.count > limit;
  } catch (e) {
    log({ ev: "ratelimit-error", err: String(e) });
    return false;
  }
}

/**
 * Read calls (status polls, manifests) count apart from the build requests (owner report 2026-12-02: a household –
 * phone + planner on one IP – polling status used up the 30 requests a minute). Through the Workers rate-limit
 * binding READ_RATE (wrangler.toml: no D1 write per poll – D1 free plan: 100 000 writes a day); without it (local
 * dev) a D1 counter of its own (key "r" + ip key) with READ_RATE_LIMIT_PER_MIN. Fails open like [rateLimited].
 */
export async function readLimited(env, cfg, ip, now = Date.now()) {
  if (!env.READ_RATE) return rateLimited(env, cfg, ip, now, cfg.readRateLimitPerMin, "r");
  try {
    return !(await env.READ_RATE.limit({ key: await ipKey(env, ip, now) })).success;
  } catch (e) {
    log({ ev: "ratelimit-error", err: String(e) });
    return false;
  }
}

const FILE_KEY = /^(cells|overview)\/[A-Za-z0-9._\-/]+$/;

function fileHeaders(key, obj) {
  const h = new Headers();
  obj.writeHttpMetadata?.(h);
  h.set("etag", obj.httpEtag);
  h.set("accept-ranges", "bytes");
  // version folders (…/2026-10-17/…) never change; current.json does
  h.set("cache-control", /\/\d{4}-\d{2}-\d{2}\//.test(key) ? "public, max-age=31536000, immutable" : "no-cache");
  if (!h.has("content-type")) h.set("content-type", key.endsWith(".json") ? "application/json" : "application/octet-stream");
  return h;
}

/** GET/HEAD /v1/files/<key> straight from R2, with Range (resume, R-02) and If-None-Match. */
export async function serveFile(env, request, key) {
  if (!FILE_KEY.test(key) || key.split("/").some((p) => p === "" || p === "." || p === "..")) {
    return json({ error: "not found" }, 404);
  }
  if (request.method === "HEAD") {
    const o = await env.BUCKET.head(key);
    if (!o) return json({ error: "not found" }, 404);
    const h = fileHeaders(key, o);
    h.set("content-length", String(o.size));
    return new Response(null, { headers: h });
  }
  let obj;
  try {
    obj = await env.BUCKET.get(key, { range: request.headers, onlyIf: request.headers });
  } catch (e) {
    // R2 throws on a range it cannot satisfy
    const o = await env.BUCKET.head(key);
    if (!o) return json({ error: "not found" }, 404);
    return new Response(null, { status: 416, headers: { "content-range": `bytes */${o.size}` } });
  }
  if (!obj) return json({ error: "not found" }, 404);
  const h = fileHeaders(key, obj);
  if (!("body" in obj) || obj.body === undefined) return new Response(null, { status: 304, headers: h });
  const r = obj.range;
  if (request.headers.has("range") && r) {
    const offset = r.offset ?? (r.suffix !== undefined ? obj.size - r.suffix : 0);
    const length = r.length ?? (r.suffix !== undefined ? r.suffix : obj.size - offset);
    h.set("content-range", `bytes ${offset}-${offset + length - 1}/${obj.size}`);
    h.set("content-length", String(length));
    return new Response(obj.body, { status: 206, headers: h });
  }
  h.set("content-length", String(obj.size));
  return new Response(obj.body, { headers: h });
}

async function manifest(env, cfg, url, z, x, y) {
  const fmt = url.searchParams.has("format") ? pickFormat(cfg, [Number(url.searchParams.get("format"))]) : pickFormat(cfg);
  if (fmt === null) return json({ error: "format not served" }, 404);
  const base = `cells/f${fmt}/${z}/${x}/${y}`;
  const cur = await env.BUCKET.get(`${base}/current.json`);
  if (!cur) return json({ error: "not ready" }, 404);
  const { version } = JSON.parse(await cur.text());
  const m = await env.BUCKET.get(`${base}/${version}/manifest.json`);
  if (!m) return json({ error: "not ready" }, 404);
  return new Response(m.body, { headers: { ...JSON_HEADERS, "cache-control": "no-cache", etag: m.httpEtag } });
}

export async function handle(request, env, ctx, fetchImpl = globalFetch) {
  const cfg = config(env);
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method;
  try {
    if (path === "/v1/health" && method === "GET") {
      const q = await env.DB.prepare(`SELECT SUM(CASE WHEN job = 'queued' THEN 1 ELSE 0 END) AS queued,
          SUM(CASE WHEN job = 'building' THEN 1 ELSE 0 END) AS building FROM cells`).first();
      return json({ ok: true, env: cfg.environment, queue: q?.queued || 0, building: q?.building || 0,
        builds_enabled: cfg.buildsEnabled, formats: cfg.formats, slots: await slotCount(env.DB, cfg, Date.now()) });
    }
    if (!path.startsWith("/v1/")) return json({ error: "not found" }, 404);
    if (!env.APP_KEYS) return json({ error: "server not configured" }, 503); // fail closed
    if (!(await keyOk(env, request.headers.get("x-onpath-key")))) return json({ error: "unknown app key" }, 401);

    if (path.startsWith("/v1/files/") && (method === "GET" || method === "HEAD")) {
      return await serveFile(env, request, decodeURIComponent(path.slice("/v1/files/".length)));
    }
    const ip = request.headers.get("cf-connecting-ip") || "unknown";
    // build requests (POST) on the strict per-IP counter; status and manifests (GET) on the read limit
    const limited = method === "GET" ? await readLimited(env, cfg, ip) : await rateLimited(env, cfg, ip);
    // code: which limit (the app and the planner say it plainly – owner 2026-12-02)
    if (limited) return json({ error: "too many requests", code: "rate" }, 429, { "retry-after": "60" });

    if (path === "/v1/cells/request" && method === "POST") {
      let body;
      try {
        body = await request.json();
      } catch {
        throw new HttpError(400, "JSON body expected");
      }
      const res = await requestCells(env, cfg, body, Date.now(), { quotaKey: await ipKey(env, ip) });
      if (res.cells.some((c) => c.state === "queued")) ctx?.waitUntil?.(pump(env, cfg, Date.now(), fetchImpl).catch((e) => log({ ev: "pump-error", err: String(e) })));
      return json(res);
    }
    if (path === "/v1/cells/status" && method === "GET") {
      const ids = (url.searchParams.get("ids") || "").split(",").map((s) => s.trim()).filter(Boolean);
      if (!ids.length || ids.length > cfg.maxCellsPerRequest) throw new HttpError(400, `ids: 1–${cfg.maxCellsPerRequest} cell ids`);
      const cells = ids.map(parseCellId);
      if (cells.some((c) => !c)) throw new HttpError(400, "bad cell id");
      const fmt = url.searchParams.has("format") ? pickFormat(cfg, [Number(url.searchParams.get("format"))]) : pickFormat(cfg);
      if (fmt === null) throw new HttpError(400, "format not served");
      const res = await statusFor(env, cfg, [...new Set(cells.map((c) => c.id))], fmt);
      // a builder published an area: recorded now, not in the next cron pump (≤ 1 min) – the app's next poll gets the map
      // (M8 2026-12-05: ready at 203 s, the app saw it at 257 s)
      if (res.published) ctx?.waitUntil?.(pump(env, cfg, Date.now(), fetchImpl).catch((e) => log({ ev: "pump-error", err: String(e) })));
      return json(res);
    }
    const m = /^\/v1\/cells\/(\d+)\/(\d+)\/(\d+)\/manifest$/.exec(path);
    if (m && method === "GET") {
      const c = parseCellId(`${m[1]}-${m[2]}-${m[3]}`);
      if (!c) throw new HttpError(400, "bad cell id");
      return await manifest(env, cfg, url, c.z, c.x, c.y);
    }
    return json({ error: "not found" }, 404);
  } catch (e) {
    if (e instanceof HttpError) return json({ error: e.message, ...e.extra }, e.status, e.headers);
    log({ ev: "error", path, err: String(e?.stack || e).slice(0, 500) });
    return json({ error: "internal error" }, 500);
  }
}
