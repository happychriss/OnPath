# Clean-up list app / core / state (2026-12-01, thread „Meine Touren“, on main 1c86b8359)
**State (captain's release per line, night 2026-12-01).** Removed on `chore/cleanup-app`: 2, 3, 4, 7 (both unset halves), 12, 13, 14, 16, 17, 18 and the comments 26–29. Stays: 1, 5, 11b, 15, 19–25, 30, 31, 32–38 (no branch is deleted without Chriss's word).
Corrections found while removing: 7 – `routes_act_chip_free` **stays**, the planner uses it (`web/app/src/routefilter.ts:63`). 6 – **stays**, it is more than a removal: `RoutingSpotTest` is a field-bug test (Bug 02, KEEP in `test-audit.tsv` (deleted, see git history), named in `docs/core-features/C5-navigate.md` and the release round), `PlanEditFlowTest` asserts the spot in its log, `web/parity.json` (HP) names the file. 30 – MD-11 and F-PLAN-22 say the same and the code does both; only MD-11's "no sign over the map" goes stale with `feat/map-build-window`. New, not released: `nav_continue` (no use since 4 went).
How: every top-level and member name of `app|core|state/src/main` and every string key counted over all tracked `.kt/.ts/.mjs` (comments stripped), hits then read by hand. The vendored BRouter port, generated files and `experiments/` are left out. No behaviour, screen text or storage format.
**1 Code without callers**
1. `core/…/domain/PlanState.kt:96 class RouteRequests` – tests only; its last caller went with 7602cc8aa (2026-11-17, `RouteRun` replaced it). `PlanPointsTest` / `CoreDeletePointTest` test it, core feature – unsicher: check that `RouteRun` has the same cases first
2. `ui/PlanPanel.kt:509 object CollapsedFacts` – test only (`PlanSheetLayoutTest.rolledUpFactsWrapOnlyBetweenValues`), its last caller went with 9e0692991 (2026-11-26, Daumen-Karte) – sicher, with that test
3. `ui/MapFooter.kt:289 object UndoPillShape` – test only (`PlanControlsPlacementTest`), last caller gone with 815b2c0b0 (2026-11-08, two round buttons); KDoc :254 still names it – sicher, with that test and the KDoc
4. `ui/TourBar.kt:78 keepGoingLabel()` – no caller since 5557a4041 (2026-11-26), no test – sicher
5. `core/…/suggest/WayNet.kt` `linkUp`, `linkDown` – filled, never read; part of the stored net layout? – unsicher
6. `routingSpot` chain: `AppViewModel.kt:746-747` state, `PlanEditHost.setRoutingSpot`, `PlanEditState.kt:144,309`, `core RoutingSpot.kt`, `RoutingSpotTest`, web stub `WebPlanChain.kt:102` – written, nobody reads it since the spinner went (ed3f36ba9, backlog) – sicher, with HP (`DELAY_MS` named in the planner)
7. `ui/routes/Favourites.kt FavouriteChip` the „off“ half and `ActivityFilter.kt ActivityFilterChip` the light half, string `routes_act_chip_free` – since ac9fb59b0 both are drawn only when set (`RoutesHead.kt`) – sicher
8. `ui/progress/… BackgroundDownloadChip` – alive (drawn during a tour, `BatterySavePill.kt:28`): not a candidate, only its KDoc „form B“ is old (5.4)
9. `ui/MapLoad.kt:324 MapLoadPanel` and `Theme.kt:414 OnPathThemeValues` – test entry points only, harmless – leave
10. `wait`: the welcome page (`setupWelcome`, `onWelcomeNow`, `setup_welcome_now`) goes with `feat/first-start` fad47c84a, `SyncMenuUi` is gone since ac9fb59b0, `RestoreAsk` gone (946efe119), the calendar sign and the sort chips gone (ac9fb59b0): nothing left in code
11. `WebSign` (web/engine) + its `WebWaitTest` case – HP's, backlog line exists
11b. `PlanEditState.recalcRow` / `canRecalcFromScratch` / `recalcFromScratch` + `WebPlanChain.recalcRowShown/recalcFromScratch` (website role's find): only tests call them – F-PLAN-26 (owner's card 2026-11-28) keeps the full recalculation „for tests only“; `recalcRow` itself is the old menu row – unsicher, needs the owner's line changed first
**2 Texts DE + EN without a use** (no `.kt/.ts` names them; also the line in `tools/i18n/meta`) – all sicher unless said
12. `days_open_saved_line`, `days_over_limit`, `days_saved` (strings_days) · 13. `nav_plan_anyway`, `nav_add_stop`, `nav_wait` (strings_navigate) · 14. `plan_progress_km`, `plan_same_round_trip` (strings_plan)
15. `plan_from_my_position` (named by `PlaceAddMenuTest`), `plan_pin_add` (named by `FoundPlacePinTest`) – test names them only – unsicher
16. `routes_sac_title` (strings_routes) · 17. `settings_map_planning`, `settings_map_vibrate_sub`, `settings_nav_offroute_sub`, `settings_nav_vibrate_off_sub`, `settings_nav_guide_sub`, `settings_pace_learn` (strings_settings) · 18. `suggest_pill_map_edge`, `suggest_ui_wait`, `suggest_ui_loading` (strings_suggest)
**3 The same rule twice**
19. Browser problem: `PairCardState.of` (Settings card) and `SyncTrouble.attention` (row in Meine Touren) – two rules, they differ (a newer-app item makes the card amber, not the row) – unsicher, a behaviour decision
20. Date patterns: `routes_done_date(_year)` (mine, ac9fb59b0) and `settings_date_day(_year)` – same in DE, EN differs („MMM d“ / „d MMM“) – unsicher: merging changes EN text
21. `RouteRowDate.text` and `SettingsSummary.whenText` – both format „d. MMM“ by year – unsicher, see 20
22. Test helper: own `private fun src(p) = File("src/main/java/…").readText()` in many tests beside `testkit/Sources.kt` – backlog „Enforce the test inputs“ – sicher as a clean-up, own item
**4 Tests that check nothing any more** (a test of a behaviour is never on this list)
23. `NoSyncRoutingLineTest.noLineInThePlanSheet`, `RestoreRowTest.nothingAboutABackupOpensAtTheStart` (first asserts) – pin that a removed text/function is absent – unsicher, they guard a decision
24. The asserts in `SyncWiringTest` / `TourWiringTest` / `MultiDayWiringTest` / `StartBoxTest` / `SavePathsTest` that read source text – pins instead of behaviour where no flow test stands beside – unsicher, each needs a flow test first
25. Snapshots: 718 tracked, 0 without a test (checked by class and method); 1 `@Ignore` (`ClockJumpFlowTest.kt:189`, a known minor bug) – leave
**5 Comments and docs that describe something gone**
26. `MainActivity.kt:658`, `MapScreen.kt:478`, `PlanSync.kt:298`, `PairingFlow.kt:15` – „☰ → Pair with browser“, the amber ☰ item: gone since ac9fb59b0 – sicher (mine)
27. `Screens.kt:586-588` (TourCard: „84 dp“, ⋮ over the star, „the sort chips how new“, „The date line went“), `Screens.kt` KDoc of `sort` – new card since ac9fb59b0 – sicher
28. `ui/routes/DayPickCard.kt:27` „calendar sign“ – gone since ac9fb59b0 – sicher · `SetFilterChip.kt:34`, `Favourites.kt:31` „light sort chips“ – sicher
29. `MapWaitRules.kt:15-28` „form A“, „Background loads … show the sign beside the map instead (form B)“ – background loads show no sign on the Plan map since ed3f36ba9 – sicher · `MainActivity.kt:264`, `BackgroundDownloads.kt:28,136`, `OfflineMapsSection.kt:57,133`, `BesideSign.kt:41`, `LoadNames.kt:60`, `WaitProgress.kt:377,399` „form B / A turns into B“ – same, words only – sicher
30. `docs/design/multi-day-tours.md:27,44,298` MD-11 vs. `requirements F-PLAN-22` (two wordings of one rule), `PlanTopBar.kt:107` `planTopBarDp()` (gone) – unsicher
31. `docs/design/ui-style.md`, `umbau-phase-4b-inventory.md:122` (deleted, see git history) name `routesSortedByLength` „RoutesScreen with sort chips“ – unsicher (history document)
**6 Old branches fully in `main`** (git merge-base check; not `web-spike`, frozen on purpose)
32. `ci/donald-*` (12), `ci/laptop-2026-11-24-planner-smokes`, `ci/planner-wait`, `ci/tracking-*`, `ci/umbau-*` (3) – sicher · 33. `feat/{activity-c-nr2,context-menus,far-wifi-voice,first-map-approx,first-place,hint-texts,live-start-view,long-supports,next-round-2,settings-6,settings-b,setup-short,start-check,tours-page,wait-forms,wait-forms-main}` – sicher
34. `fix/{pixel7-on-wait,pixel7-three,settings-6-multiday,trip-maps-dropped,unit-flakes}`, `build/test-inputs`, `chore/web-aufraeumen`, `pr/{live-host-config,live-privacy,robolectric-reboot-receiver}` – sicher · 35. `laptop/{plan-format-merge,plan-trails,plan-trails-parity,planner-security-headers,wait-forms}` – HP's – sicher, with HP
36. `work/*` (13) and `wip/*` only those `git branch -r --merged` lists (28 other `wip/*` are not in main: not judged) – sicher · 37. `claude/{project-thread-3qt83f,upbeat-brahmagupta-nzeu1k}` – sicher
38. The 125 other remote branches are not in `main` by hash – not judged here (squashed or open work)
