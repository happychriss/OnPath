// The online place search (src/search.js): only the search's own parameters go to OnPath's own search, nothing of the visitor.
import { test } from "node:test";
import assert from "node:assert/strict";
import { handle } from "../src/index.js";

const ask = (query, init) => new Request("https://plan.example.org/search/v1/places?" + query, { headers: { "cf-connecting-ip": "1.2.3.4", "user-agent": "Browser", cookie: "a=b" }, ...init });
const env = { SEARCH_HOST: "search.example.org" };
const good = "q=Rose+Meran&limit=20&lang=de&lat=46.68123&lon=11.13";

test("one request to our own search: text, language, rough position – no address, no browser", async () => {
  const seen = [];
  const up = async (url, init) => { seen.push({ url, headers: Object.keys(init.headers) }); return Response.json({ type: "FeatureCollection", features: [] }); };
  const r = await handle(ask(good + "&extra=1"), env, up);
  assert.equal(r.status, 200);
  assert.deepEqual(await r.json(), { type: "FeatureCollection", features: [] });
  assert.equal(r.headers.get("cache-control"), "no-store");
  assert.deepEqual(seen, [{ url: "https://search.example.org/api/?q=Rose+Meran&limit=20&lang=de&lat=46.68&lon=11.13", headers: ["accept"] }]);
  // „Quellen“ under the results: the page of the very service that was asked
  const to = await handle(new Request("https://plan.example.org/search/v1/sources"), env, up);
  assert.deepEqual([to.status, to.headers.get("location"), seen.length], [302, "https://search.example.org/sources", 1]);
});

test("no address, a bad question, the search down: a plain error, nothing hangs, nothing on the console", async (t) => {
  const written = ["log", "info", "warn", "error", "debug"].map((k) => t.mock.method(console, k, () => {}));
  const never = async () => { throw new Error("must not be asked"); };
  assert.equal((await handle(ask(good), {}, never)).status, 503);
  assert.equal((await handle(ask(good, { method: "POST" }), env, never)).status, 405);
  for (const bad of ["", "q=&lat=1&lon=1", "q=x", "q=x&lat=100&lon=1", "q=x&lat=1&lon=1&lang=german", "q=" + "x".repeat(201) + "&lat=1&lon=1"])
    assert.equal((await handle(ask(bad), env, never)).status, 400, bad);
  assert.equal((await handle(ask(good), env, async () => { throw new TypeError("refused"); })).status, 502);
  assert.equal((await handle(ask(good), env, async () => new Response("busy", { status: 500 }))).status, 502);
  assert.equal((await handle(ask(good), { ...env, SEARCH_RATE: { limit: async () => ({ success: false }) } }, never)).status, 429);
  assert.equal((await handle(ask(good), { ...env, SEARCH_RATE: { limit: async () => { throw new Error("limiter"); } } }, never)).status, 502);
  assert.equal((await handle(ask(good), { SEARCH: { fetch: async () => { throw new Error("binding"); } } }, never)).status, 502);
  assert.deepEqual(written.map((m) => m.mock.callCount()), [0, 0, 0, 0, 0]);
});
