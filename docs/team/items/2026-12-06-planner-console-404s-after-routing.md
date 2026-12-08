# Planner: 14× 404 and one CSP block in the console after routing

- **Found:** donald, 2026-12-06 ~01:55 UTC, ChainE2ETest run 2 (test/chain-e2e, headless Chromium against the TEST planner plan.onpath.earth), right after the route was worked out.
- **What happened:** 14× „Failed to load resource: the server responded with a status of 404“, without the URL in the console text, plus one CSP message „inline script blocked“. The planner itself worked: route ready after 10 s, trip saved and synced.
- **Captain (2026-12-06 01:02):** a line for laptop; not for tonight.
- **Wanted:** first know which URLs fail. donald adds a network log to `chain-planner.mjs` (requests with status ≥ 400 and their URLs) and names them in the next chain run; then laptop decides fix or harmless.
- **Parity:** planner only.
- **Run 3 (2026-12-06 ~02:00 UTC, Spain, seed 2026, network log on, test/chain-e2e 805bb335e):** no response ≥ 400 in either planner step – the 404s did not come back (maybe tied to the Polish area or that moment). The CSP „inline script blocked“ message showed again, so that one is reproducible.
- **Run 4 (2026-12-06 ~02:15 UTC, Romania, seed 4242):** one line in the network log: `404 GET https://plan.onpath.earth/data/cells/f2/10/581/364/current.json` – a neighbour cell of the two areas just built, which does not exist. Likely the planner asks for neighbour cells along the map edge; run 2's 14× 404 were probably the same. Wanted: the planner treats a missing neighbour as „not built“ without a 404 (or the 404 is accepted as harmless).
- **Finding (laptop, 2026-12-08, closed by the captain):** both are harmless, nothing to build.
  - **404:** `/data/cells/f2/10/x/y/current.json` of neighbour areas that are not built. `cells.ts` reads 404 on purpose as
    „not built“ (map areas on demand asks for those); Chromium logs every failed load as „Failed to load resource“ and the
    page cannot stop that. A 204 from the host was weighed and declined (a host change rolls out the test server, nobody
    asked for it).
  - **CSP „inline script blocked“:** not OnPath's script – Cloudflare injects its own bot / challenge script
    (`window.__CF$cv$params`) into the HTML; the planner's CSP (`script-src 'self' 'wasm-unsafe-eval' 'unsafe-eval'`)
    blocks it, the planner works. Only the zone's Cloudflare setting (bot / JS detection) would remove the line.
