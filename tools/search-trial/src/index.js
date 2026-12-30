// The trial's worker: GET / the page that measures (production: what this is) · /ping an empty answer, the way through the network alone ·
// /api/?q=…&lat=…&lon=…&limit=…&lang=… the answer of the app's online search, in Photon's form (photon.js) ·
// /sources the map extracts of the index online, with their dates, and whom Overture's towns come from ·
// /search?q=…&lat=…&lon=… → rows, and how long each step waited for the storage.
import { ABOUT, PAGE, TOWNS_FROM } from "./page.js";
import { photon } from "./photon.js";
import { Reader, search, twice } from "./search.js";

const memory = new Map(); // lives as long as this instance: the pieces and areas asked for last
let fresh = true;

/** The index in R2 behind Cloudflare's cache of the place where the worker runs, which outlives the instance: files never change, a
 *  new index has a folder of its own. [cached] = false reads past it, to measure. */
function storeOf(env, ctx, host, cached) {
  const cache = globalThis.caches?.default, dir = env.INDEX_DIR ?? "";
  let again = 0; // second reads of this question, at most 8
  const load = async (key, o) => { const found = await env.INDEX.get(dir + key, o); return found && await found.arrayBuffer(); };
  return {
    async get(key, o) {
      if (!cache) return env.INDEX.get(dir + key, o);
      const at = new Request(`https://${host}/index/${dir}${key}?${o ? `${o.range.offset}+${o.range.length}` : ""}`);
      const kept = cached && await cache.match(at);
      if (kept) return { size: Number(kept.headers.get("content-length")), body: kept.body };
      const data = await twice(() => load(key, o), () => again++ < 8);
      if (!data) return null;
      ctx.waitUntil(cache.put(at, new Response(data, { headers: { "cache-control": "public, max-age=2592000", "content-length": data.byteLength } })));
      return { size: data.byteLength, body: new Response(data).body };
    },
  };
}

/** Whose question this is, for the limit alone: a hash of the IP address, another one every day, kept nowhere here. SALT is
 *  drawn anew at every deploy and known to nobody (search-trial.yml). */
async function device(request, env) {
  const text = `${env.SALT}|${new Date().toISOString().slice(0, 10)}|${request.headers.get("cf-connecting-ip") ?? "?"}`;
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
  return [...hash.slice(0, 16)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url), headers = { "cache-control": "no-store", "content-type": "application/json", "x-robots-tag": "noindex", "x-version": env.VERSION?.id ?? "" };
    const answer = (body, status = 200) => new Response(JSON.stringify(body), { status, headers });
    if (!["GET", "HEAD"].includes(request.method) || !["/", "/ping", "/sources", "/search", "/api/", "/api"].includes(url.pathname)) return answer({ error: "not found" }, 404);
    if (env.RATE && !(await env.RATE.limit({ key: "all" })).success) return answer({ error: "too many requests" }, 429);
    if (env.RATE_EACH && !(await env.RATE_EACH.limit({ key: await device(request, env) })).success) return answer({ error: "too many requests" }, 429);
    if (url.pathname === "/") return new Response(env.RATE_EACH ? ABOUT : PAGE, { headers: { ...headers, "content-type": "text/html; charset=utf-8", "content-security-policy": "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'" } });
    if (url.pathname === "/sources") {
      const list = await env.INDEX.get(`${env.INDEX_DIR ?? ""}sources.txt`);
      return new Response(list ? await new Response(list.body).text() + TOWNS_FROM : "unknown", { status: list ? 200 : 404, headers: { ...headers, "content-type": "text/plain; charset=utf-8" } });
    }
    if (url.pathname === "/ping") return answer({});
    const q = (url.searchParams.get("q") ?? "").slice(0, 120), num = (k, d, max) => { const v = Number(url.searchParams.get(k) ?? d); return Math.abs(v) <= max ? v : d; };
    const cold = url.searchParams.has("cold"); // measure at the worst: everything is read from the storage again
    if (cold || url.searchParams.has("start")) memory.clear(); // as after a start
    const started = fresh, t = Date.now(), reader = new Reader(storeOf(env, ctx, url.host, !cold), memory);
    fresh = false;
    try {
      const near = { lat: num("lat", 51.17, 85), lon: num("lon", 6.93, 180) }, rows = await search(q, near, reader);
      if (url.pathname.startsWith("/api")) return answer(photon(rows, url.searchParams.get("lang"), num("limit", 10, 50), near));
      return answer({ rows, trial: { ms: Date.now() - t, fresh: started, reads: reader.reads, kB: Math.round(reader.bytes / 1000), steps: reader.steps, colo: request.cf?.colo } });
    } catch (e) {
      console.error(`search failed: ${String(e?.message ?? e).slice(0, 200)}`); // never the query itself
      return answer({ error: "search failed" }, 500);
    }
  },
};
