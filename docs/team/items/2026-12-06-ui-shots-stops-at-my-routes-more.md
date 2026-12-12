# Planner ui-shots stops at My routes „…“ (also on main)

- **Found:** donald 2026-12-06 while checking feat/phone-dialog-layout-2. Same failure on plain main 9a2041b58 and on the branch 0eec75ee5, so not the branch.
- **Command (from its header; no workflow or tools/ script runs it):** in web/app after `npm run build`: `node test/ui-shots.mjs ~/onpath-routing/segments ~/onpath-cells-work/store <outDir>` (lang en). Engine build needs `generateWasmGC copyWasmGCRuntime`.
- **Error:** `page.click: Timeout 30000ms exceeded – waiting for locator('#planList li[data-id="b"] .more')` at ui-shots.mjs:95 (main). 12 desktop shots are written before it; the 390 px phone part never runs.
- **Why it matters:** ui-shots is not in CI, so nothing noticed; the phone-viewport pictures it should make are missing. Likely the My routes list changed (Meine Touren / row menu) and the script still looks for the old `.more` button – not checked.
- **Next:** fix the script's selector for the row menu (web side), run it whole once; decide whether it goes into web.yml.
