// The trial's worker: GET /search?q=…&lat=…&lon=… → rows, and how long each step waited for the storage.
import { Reader, search } from "./search.js";

const memory = new Map(); // lives as long as this instance: the towns and the areas asked for last
let fresh = true;

export default {
  async fetch(request, env) {
    const url = new URL(request.url), headers = { "cache-control": "no-store", "content-type": "application/json", "x-robots-tag": "noindex" };
    const answer = (body, status = 200) => new Response(JSON.stringify(body), { status, headers });
    if (request.method !== "GET" || url.pathname !== "/search") return answer({ error: "not found" }, 404);
    if (env.RATE && !(await env.RATE.limit({ key: "all" })).success) return answer({ error: "too many requests" }, 429);
    const q = (url.searchParams.get("q") ?? "").slice(0, 120), num = (k, d, max) => { const v = Number(url.searchParams.get(k) ?? d); return Math.abs(v) <= max ? v : d; };
    if (url.searchParams.has("cold")) memory.clear(); // measure as after a start: everything is read again
    const started = fresh, t = Date.now(), reader = new Reader({ get: (k, o) => env.INDEX.get("search-trial/" + k, o) }, memory);
    fresh = false;
    try {
      const rows = await search(q, { lat: num("lat", 51.17, 85), lon: num("lon", 6.93, 180) }, reader);
      return answer({ rows, trial: { ms: Date.now() - t, fresh: started, reads: reader.reads, kB: Math.round(reader.bytes / 1000), steps: reader.steps, colo: request.cf?.colo } });
    } catch (e) {
      console.error(`search failed: ${String(e?.message ?? e).slice(0, 200)}`); // never the query itself
      return answer({ error: "search failed" }, 500);
    }
  },
};
