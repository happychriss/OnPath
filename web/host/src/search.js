// The planner's online place search: OnPath's own search (tools/search-trial), asked from here so that the browser talks to
// no other host than the planner's (owner 2026-12-27: no search goes to a foreign server) and needs no CORS.
//   GET /search/v1/places?q=…&limit=…&lang=…&lat=…&lon=…   → https://<SEARCH_HOST>/api/?…
// Only these parameters pass, rebuilt; the position is the page's rough one (OwnSearchProvider.query). The visitor's address
// and browser are not passed on, and neither the text nor the position is logged or kept.
// Without SEARCH_HOST (production: the search has only a test address so far) → 503 „not available“: the page says that the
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
  const url = new URL(request.url);
  if (url.pathname !== "/search/v1/places") return json({ error: "not found" }, 404);
  if (request.method !== "GET") return json({ error: "method not allowed" }, 405, { allow: "GET" });
  if (!env.SEARCH_HOST) return json({ error: "not available" }, 503);
  if (env.SEARCH_RATE) {
    const key = await ipHash(env, request.headers.get("cf-connecting-ip") ?? "?", new Date(now).toISOString().slice(0, 10));
    if (!(await env.SEARCH_RATE.limit({ key })).success) return json({ error: "too many requests" }, 429, { "retry-after": "60" });
  }
  const ask = parameters(url.searchParams);
  if (!ask) return json({ error: "q, limit, lang, lat, lon expected" }, 400);
  try {
    const r = await fetchImpl(`https://${env.SEARCH_HOST}/api/?${ask}`, { headers: { accept: "application/json" }, signal: AbortSignal.timeout(UPSTREAM_MS) });
    if (!r.ok) { console.warn(`search proxy: HTTP ${r.status}`); return json({ error: "search not answering" }, r.status === 429 ? 429 : 502); }
    return new Response(await r.text(), { headers: { "content-type": "application/json", "cache-control": "no-store" } });
  } catch (e) {
    console.warn(`search proxy: not reachable (${e?.name ?? "error"})`); // the name only: a message could carry the address with the text
    return json({ error: "search not reachable" }, 502);
  }
}
