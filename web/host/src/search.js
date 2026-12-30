// The planner's online place search: OnPath's own search (tools/search-trial), asked from here so that the browser talks to
// no other host than the planner's (owner 2026-12-27: no search goes to a foreign server) and needs no CORS.
//   GET /search/v1/places?q=…&limit=…&lang=…&lat=…&lon=…   → https://<SEARCH_HOST>/api/?…
//   GET /search/v1/sources   → redirected to https://<SEARCH_HOST>/sources, the page that names every source („Quellen“ under the results)
// Only these parameters pass, rebuilt; the position is the page's rough one (OwnSearchProvider.query). The visitor's browser is
// not passed on; the address only through the service binding SEARCH, for the service's own limit per device (as the doorman).
// Neither the text nor the position is logged or kept: nothing here writes a log line, and nothing is thrown (Cloudflare
// would log it). Any refusal, 429 too, is a failure like an outage for the page.
// Without SEARCH_HOST (wrangler.toml) → 503 „not available“: the page says that the
// online search is not answering and shows towns and places from the maps.
import { ipHash } from "./maps.js";

const UPSTREAM_MS = 6_000; // the page gives up after 6 s too (client.ts ONLINE_TIMEOUT_MS)
const MAX_TEXT = 200;

const json = (body, status = 200, extra = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "cache-control": "no-store", ...extra } });

/** The upstream's parameters from the page's, or null when they are not a search. */
function parameters(from) {
  const q = (from.get("q") ?? "").trim(), limit = Number(from.get("limit") ?? 20), lang = from.get("lang") ?? "en";
  const lat = Number(from.get("lat") || NaN), lon = Number(from.get("lon") || NaN);
  if (!q || q.length > MAX_TEXT || !(limit >= 1 && limit <= 50) || !/^[a-z]{2}$/.test(lang)) return null;
  if (!(Math.abs(lat) <= 90) || !(Math.abs(lon) <= 180)) return null;
  // two decimals at most, whatever was asked: never an exact position
  return new URLSearchParams({ q, limit: String(Math.floor(limit)), lang, lat: lat.toFixed(2), lon: lon.toFixed(2) });
}

export async function handleSearch(request, env, fetchImpl = fetch, now = Date.now()) {
  try { return await answer(request, env, fetchImpl, now); }
  catch { return json({ error: "search not reachable" }, 502); } // expected: down, or no answer in time – never logged, the page says it
}

async function answer(request, env, fetchImpl, now) {
  const url = new URL(request.url);
  if (url.pathname === "/search/v1/sources" && env.SEARCH_HOST)
    return new Response(null, { status: 302, headers: { location: `https://${env.SEARCH_HOST}/sources`, "cache-control": "no-store" } });
  if (url.pathname !== "/search/v1/places") return json({ error: "not found" }, 404);
  if (request.method !== "GET") return json({ error: "method not allowed" }, 405, { allow: "GET" });
  if (!env.SEARCH_HOST && !env.SEARCH) return json({ error: "not available" }, 503);
  if (env.SEARCH_RATE) {
    const key = await ipHash(env, request.headers.get("cf-connecting-ip") ?? "?", new Date(now).toISOString().slice(0, 10));
    if (!(await env.SEARCH_RATE.limit({ key })).success) return json({ error: "too many requests" }, 429, { "retry-after": "60" });
  }
  const ask = parameters(url.searchParams);
  if (!ask) return json({ error: "q, limit, lang, lat, lon expected" }, 400);
  const to = `https://${env.SEARCH_HOST ?? "search"}/api/?${ask}`, headers = { accept: "application/json" }, signal = AbortSignal.timeout(UPSTREAM_MS);
  const r = env.SEARCH ? await env.SEARCH.fetch(new Request(to, { headers: { ...headers, "cf-connecting-ip": request.headers.get("cf-connecting-ip") ?? "?" }, signal }))
    : await fetchImpl(to, { headers, signal });
  if (!r.ok) return json({ error: "search not answering" }, r.status === 429 ? 429 : 502);
  return new Response(await r.text(), { headers: { "content-type": "application/json", "cache-control": "no-store" } });
}
