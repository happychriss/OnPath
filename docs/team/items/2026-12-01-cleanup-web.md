# Clean-up list `web/` (laptop, 2026-12-01, main 1c86b8359) – list only, nothing deleted

**Captain 2026-12-01 02:09: „freigegeben“ = removed on main (a6f500cac, fb5cfb9ff, 537033bed); „bleibt“ = stays (backlog or the morning report).**

Chriss 2026-11-30 22:30 („Code Cleanup … History, Duplicated, alt, überflüssige Testfälle“). Found with `tsc --noUnusedLocals`,
a grep of every export / `@JSExport` / `web/strings` key against `web/app/src`, `test`, `index.html`, `live`, and `git cherry`.

**(1) Code without callers**
- `web/app/src/longroute.ts:62` `notRoutedLong` – set in two places, never read (tsc 6133) · sicher · **freigegeben**
- `web/app/src/main.ts:50` imports `distance`, `locale` from i18n – unused (tsc) · sicher · **freigegeben**
- `web/app/src/multiday.ts:504` `const tourOn` (second one) – never read (tsc) · sicher · **freigegeben**
- `web/app/src/cardanchor.ts:75` `boxesOf` – no caller anywhere · sicher · **freigegeben**
- `web/app/src/diag.ts:29` `problemList` – no caller anywhere · sicher · **freigegeben**
- `web/app/src/plans.ts:1068` `openInAppIntent` – no caller (the „In OnPath öffnen“ chain uses `openAppStep`) · unsicher (check the chain once) · **bleibt** (backlog)
- `WebApi.kt:1602` `signTick` / `signSeed` + `WebWait.kt:413` `object WebSign` + its `WebWaitTest` case – unused since besidesign.ts went (8a17f7e63); already in the backlog („remove the unused WebSign“) · sicher once „no background sign“ is final · **bleibt** (the app has a background sign again, planner open)
- `WebApi.kt:1473` `planChainProbe` – no caller in page, tests or tools · unsicher (a debug probe?) · **bleibt** (backlog)
- ~100 exports used only in their own file (e.g. `plans.ts` `rowActions`, `profile.ts` `gradeAt`) – live code, only the `export` is extra; not worth a change · **bleibt**

**(2) Texts DE/EN without use** (`web/strings/values*/strings_web.xml`, both languages) – all six **freigegeben**
- `web_bg_counted` – last user cfec009c9 / gone with 8a17f7e63 (beside sign) · sicher
- `web_plans_open` – gone with 9f967f056 (Meine Touren like the app) · sicher
- `web_sync_busy` – gone with 3f1cb3133 · sicher
- `web_google_title` – gone with 85969d42c · sicher
- `web_kind_gpx`, `web_kind_route` – no use, also not built dynamically · sicher
- (`web_lang_name_de/_en` look unused but are read as `'web_lang_name_' + l`, main.ts:193 – keep)

**(3) Duplicates** – nothing found with proof in this pass (the shared rules come from the engine; mirrors are in `web/parity.json`).

**(4) Tests that check nothing any more** – no source pins in `web/` (the `*-check.mjs` import the modules and test behaviour).
Behaviour tests that run nowhere (not in `web.yml`, not in `check-web.sh`) – not superfluous, but unseen:
- `cancel-smoke`, `recalc-smoke` (2026-11-28), `legcache-tour-smoke`, `menufit-smoke` (2026-11-27), `node-smoke` (2026-10-23), `suggest-smoke` (backlog) · unsicher: run once, then into CI or delete · **bleibt** (backlog: after the release run them, then CI or out with a reason)
- `*-shots.mjs`, `perf-terrain`, `poi-fps`, `fly-calm`, `live-load`, `browsers-check` are manual picture / measuring tools – keep

**(5) Comments / docs about removed things**
- `web/app/src/routesort.ts:1,8,19,56`, `plans.ts:300`, `style.css:819` name the app's `RouteSortChips` – gone in the app since Meine Touren V1 (dbeaf787a); the planner keeps its chips (captain 2026-11-30) → say „the app's former RouteSortChips“ · sicher · **freigegeben**
- `WebPlanChain.kt:460` „Was the plan menu's row Ganz neu berechnen“, `main.ts:2386` same – history notes; may stay or go · unsicher · **bleibt**

**(6) Old branches, completely in main** – **bleibt** tonight: no branch is deleted without Chriss' own word; the list goes into the morning report; `web-spike` stays in any case. (merged, or every commit patch-equal in main – `git cherry` „-“)
- merged: `laptop/plan-format-merge`, `laptop/plan-trails`, `laptop/plan-trails-parity`, `laptop/wait-forms`, `laptop/planner-security-headers`, `wip/laptop-2026-11-22-stitch-readers`, `wip/laptop-2026-11-22-stitch-wasm`, `wip/laptop-2026-11-25-writers-web` · sicher
- patch-equal: `laptop/no-restore-ask`, `laptop/no-routing-note`, `laptop/open-ends`, `laptop-long-multiday-red`, `laptop-longask`, `laptop-onlinepoint-failing-test`, `laptop-open-in-app`, `laptop-open-in-app-2` · sicher
- `web-spike` – merged, but CLAUDE.md calls it frozen · unsicher (the owner's)
- Not in main (stay, not on this list): `laptop/poi-zoom-13` (one smoke check, waits for donald's style), 13 older `wip/laptop-*`.
