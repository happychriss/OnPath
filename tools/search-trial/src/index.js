// The trial's worker: GET / the page that measures · /ping an empty answer, the way through the network alone ·
// /api/?q=…&lat=…&lon=…&limit=…&lang=… the answer of the app's online search, in Photon's form (photon.js) ·
// /search?q=…&lat=…&lon=… → rows, and how long each step waited for the storage.
import { PAGE } from "./page.js";
import { photon } from "./photon.js";
import { Reader, search } from "./search.js";

const memory = new Map(); // lives as long as this instance: the towns and the areas asked for last
let fresh = true;

export default {
  async fetch(request, env) {
    const url = new URL(request.url), headers = { "cache-control": "no-store", "content-type": "application/json", "x-robots-tag": "noindex", "x-version": env.VERSION?.id ?? "" };
    const answer = (body, status = 200) => new Response(JSON.stringify(body), { status, headers });
    if (request.method !== "GET" || !["/", "/ping", "/search", "/api/", "/api"].includes(url.pathname)) return answer({ error: "not found" }, 404);
    if (env.RATE && !(await env.RATE.limit({ key: "all" })).success) return answer({ error: "too many requests" }, 429);
    if (url.pathname === "/") return new Response(PAGE, { headers: { ...headers, "content-type": "text/html; charset=utf-8", "content-security-policy": "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'" } });
    if (url.pathname === "/ping") return answer({});
    const q = (url.searchParams.get("q") ?? "").slice(0, 120), num = (k, d, max) => { const v = Number(url.searchParams.get(k) ?? d); return Math.abs(v) <= max ? v : d; };
    if (url.searchParams.has("cold")) memory.clear(); // measure as after a start: everything is read again
    const started = fresh, t = Date.now(), reader = new Reader({ get: (k, o) => env.INDEX.get((env.INDEX_DIR ?? "") + k, o) }, memory);
    fresh = false;
    try {
      const rows = await search(q, { lat: num("lat", 51.17, 85), lon: num("lon", 6.93, 180) }, reader);
      if (url.pathname.startsWith("/api")) return answer(photon(rows, url.searchParams.get("lang"), num("limit", 10, 50)));
      return answer({ rows, trial: { ms: Date.now() - t, fresh: started, reads: reader.reads, kB: Math.round(reader.bytes / 1000), steps: reader.steps, colo: request.cf?.colo } });
    } catch (e) {
      console.error(`search failed: ${String(e?.message ?? e).slice(0, 200)}`); // never the query itself
      return answer({ error: "search failed" }, 500);
    }
  },
};
