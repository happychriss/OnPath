# Planner: 14× 404 and one CSP block in the console after routing

- **Found:** donald, 2026-12-06 ~01:55 UTC, ChainE2ETest run 2 (test/chain-e2e, headless Chromium against the TEST planner plan.onpath.earth), right after the route was worked out.
- **What happened:** 14× „Failed to load resource: the server responded with a status of 404“, without the URL in the console text, plus one CSP message „inline script blocked“. The planner itself worked: route ready after 10 s, trip saved and synced.
- **Captain (2026-12-06 01:02):** a line for laptop; not for tonight.
- **Wanted:** first know which URLs fail. donald adds a network log to `chain-planner.mjs` (requests with status ≥ 400 and their URLs) and names them in the next chain run; then laptop decides fix or harmless.
- **Parity:** planner only.
