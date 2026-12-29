# Flaky tests – current list

Every test that went red in CI and green without a code change (same SHA, a rerun, or red on branches that did not touch
it), from the runs since 2026-12-01 and the older hunt. How to repair one: `docs/team/testing.md` (wait for states, no
fixed pauses, a timeout prints the state; class 1 only with a finding, never loosened). A train re-runs a job only with
`tools/ci/train.sh land --retry` (default: no re-run).

## Open
| Test | Evidence | Cause | Next |
|---|---|---|---|
| core `RouterClassCheckTest.matchingCellIsNotAskedForAgain:162` | 47321202323, 47578004075 (same SHA green), 47929455596 | a real race: `MapCells.request` cleared the cell from `sent` after the queue lock, so a worker round in between sent it twice | code fix on `fix/cells-request-sent-race` (captain's go); the test prints the calls |
| app `RandomTapsPlanE2ETest.wildTapsInPlanLoseNothing` | 52318880920 (train/8; green on train/9 78cc720fe), 52566062658 try 1 (a26dwy 17eff5277, green on its one rerun; branches did not touch it) | unknown: a hold in Meran set no start, an overlay stood over the map (overlayOpen true, menu null); second: „a tap found a drawn POI the list did not have (0 listed, read 3 s before)“ | watch; a third red: find the cause |
| web waitfaces-smoke „a click beside the route – one sign from the click to the route“ (de and en) | 52613076229 (8q9crj 227ba6519, 1950 ms), 52603116672 (gb2rxk 3048a9723, 1700 ms), 52615315267 (train/16 b7aa64466, de 1500 ms; green on its one rerun) – none of them touched the wait sign | the check timed with Playwright's clock, and a click on a map still drawing waited in settledPoint before the wait began | repair on claude/project-thread-oyjcih (measured in the page from the click; the wait begins at the click, app and planner); until it lands: one rerun of only this check (captain 2026-12-29) |
| app `NewcomerE2ETest.newcomerStartOffline` „Routing data E10_N45.rd5 … could not be downloaded (partial file kept)“ | 52602824711 (j0v72g 9ab2a396c, a map-build-only branch) | unknown: the rd5 download in the E2E run; the branch does not touch it | not re-run; a second red with the same line: find the cause |
| app `ScreenshotTest.missingData:1717` (Paparazzi) | 47694226476 (same SHA green) | unknown; no diff image kept | watch; a second red keeps the report |
| web multiday-smoke „the wait window keeps Cancel“ (:557) | HP local 2026-12-09 on perf/rd5-fewer-requests acf2a8ccd, once red; the same build and main 019d557d6 green on the next run | unknown; the check reads `#waitwin .wwcancel` right after the wait window shows (a far point) – likely read before the button is drawn | own small branch later: wait for the button's state, print the window's text on a timeout (captain 2026-12-09); not re-run |
| web cells-smoke „D 429: one line in the strip, not the areas' note beside it“ (cells-edit) | 46382277997 (same SHA green), 49530333690, 51877640879 (the strip empty: „()“; the same search code green in 51877569876) | the test's own 429, no real server; it read the strip a second time after the wait – every line steps back while the wait window shows (`MapNotices.cover`; read in the code, not reproduced) → [item](2026-11-30-flaky-cells-smoke-d-429-one-line-in-the.md) | repaired in the test on `fix/cells-smoke-one-read`: the lines come from the wait itself, still exactly one; a new red = look closer |
| web robust-smoke 9b „one long leg: the window shows the leg as its step (0 pictures)“ | 51877569876 (feat/own-search-test 4af872099); green on the train head 1914d6b78 with the same code (51877640879) and on 7208d5049 (51873265036). In `web/` the branch changes only `parity.json`; its shared search code (core, state) runs only for a search, which this step does not do | unknown: within 90 s the page's log had no picture of the window with the leg as its step | not re-run; next: print the whole window log and the page's state when the wait runs out |
| app `FirstMapDownloadE2ETest` „on the way only the overview“ (far flight, :198) | 51914242546 (main cc0f8d71d, nightly), 51916652237 attempt 1 (d8023c16a, does not touch it; same SHA green on attempt 2); before: about 2 of 12 on main (51885798392, 51888978489) | the flight runs by the clock (about 3.5 s), the detail layers step back only when a drawn frame is above zoom 10 (`SoftDetail`). In the measured reds the first camera moves came 1.7–6.6 s after the start, too late. Same check as the turning ring (`WaitMotion.mapFlies`), another trigger: here everything was loaded, the sign said „Map loaded“, no ring. The flight began 2.6 and 3.3 s after the style with the new area; what keeps the emulator busy then is not proven | not re-run. A red now prints every camera move, the layers away and the words on the screen (`test/far-flight-reason`). App fix on `fix/far-flight-clock`: the details go by the flight's clock too → [item](2026-12-26-far-flight-without-the-overview.md) |
| app `NewcomerE2ETest.newcomerStartOffline` „problems on the newcomer path“ | 51914242546 (the second red of that job) | GitHub answered the app's update check with 504; the app tried once more, its WARN line is a „problem“ for the test | repaired on `fix/far-flight-clock`: a stand-in answers the update check in every E2E class on `E2EBase` (`AppUpdater.connectForTests`), the check of the problem list is as strict as before |
| app `NewcomerE2ETest.newcomerStartOffline` „unknown pbf field type exception“ | 51963343995, 51963342062 (feat/floating-window); 51967692074 (app code of main a8cb4b7fa: the same warning in the log, the test ended just before it) | newcomerPath wrote g000001 with 1 area, the wiped store gave newcomerStartOffline g000001 again with 3: MapLibre keeps an archive's index by its path until the app ends and reads the new file at the old offsets. The same after a rollback in the app | `fix/map-file-number-once`: a number is never given twice while the app runs (`CellStoreTest.cachedGenerationFollowsEveryChange`) |
| app `NewcomerE2ETest` (which method: unknown) – **open** | 51921822713 (0338dbb8f, `fix/far-flight-clock`; the first-map test in the same job was green) | stopped after 3:08, reason not readable, branch from before PR 89. The branch changes this very path (the stand-in for the update check), so the change itself is not ruled out | not re-run. The next head has PR 89, so a red says its reason in the log; `newcomerPath` now also fails when the update check did not reach the stand-in |
| web multiday-smoke „Undo: the day rows as before“, then „Cannot read properties of null (reading 'ends')“ (gpx) | 51929042030 (train 20261226-1036); the same planner code green in 51922101195 | read in the code: after an Undo the route is planned first (`body[data-planning]` off), the days are worked out after it (`MultiDay.render` sets the view to null, then asks the place names and the engine); the smoke read the rows and `lastView` in between. No look at the wait window or its button | repaired on claude/project-thread-dt6lv3: it waits for the rows and the view, the check is the same |

## Class 1 – never re-run, never loosened, each needs a finding
| Test | Evidence | State |
|---|---|---|
| web sync-smoke „after a reload the same list is open, not paired (one list); Save not dark“ (~687) | 47719392031, 47733407644 (main f47852fb2, same SHA green) | open; the line prints the state |
| web sync-smoke „migration: the old phone's tour is in the list (waiting)“ (~869) | 47416429902 (same SHA green), 47419121375, 47412526101 | open since 2026-12-04, no red since |
| web sync-smoke „Save with a new name renames the open route“ | 47653729683 (same SHA green), 48665254473 (fix/unsaved-plan-gaps 6cac4615c, green on the next run) | open, twice |
| app `TourInterruptedReceiverTest` (initializationError, tracking) | 46564337733 attempt 1, green on rerun | open, once – class setup, not a test step |
| app `BackupSyncHooksThroughViewModelTest` (a wait of 20 s ran out) | 51803714036, 51821053948 (with the counter fix 0a5e64da9 in it) | repaired in the test, three causes: `busy()` missed (0a5e64da9); Robolectric's LEGACY looper forgets a message another thread posts to the main thread (under load 25 of 160 rounds red, 51827984582 and 51830108373: queue full, nothing scheduled; PAUSED 0 of 80) → PAUSED; the backup at the app start ran into the test (51831592581) → waited for. Repaired test under load 160 rounds green (51833609679). No Robolectric test uses LEGACY any more; a new one never does (PAUSED is the default) |

## Repaired on the test side (no red since)
RealLifeTest:55 · PoiTilesRebuildTest:85 and :39 · CellReuseTest:181 and :189 (class 1, finding: the app's own retry before it was closed, resumed right – 49314646785; counts the tries) · MapAreaNetworkLostFlowTest:133 ·
NoStaleDownloadsTest (sentinel cell, 248e8fcd3) · AddressDbClosingTest (states, e62f8df81) · cells-smoke „E generation“ ·
routes-smoke `pickAct` and ui-smoke :213/:218/:225 (wait for two frames, `test/drawing.mjs`) · kept-smoke `fill('')` ·
poipin / search `goto` (domcontentloaded, 6f6800615) · phonelink Cancel in the overlay (waits for the route's Cancel) ·
robust-smoke long plan „time left“ (checks the step line, d10f74cc1) · phonelink 4 × 120 s timeouts (908339cc2) ·
OverviewSwipeE2ETest pill · areas-smoke own-area wait window and beside-sign race · robust-smoke 10(a) ·
areas-smoke B2 title (read when the join shows, 208583537) · import-smoke Discard (waits for `handed` / `keeping`, beff379fd).
import-smoke Reverse (waits for `__revealDone`, `test/open-wobblers`) · areas-smoke „the doorman's 40 %“ (accepts a bar
already ≥ 80 %) · ReleaseRundgang flow10 chip (30 s wait) · nowebgl-smoke wait box (check removed) · Playwright install
(second try after 20 s, PR 47).
robust-smoke „changed on the phone meanwhile“ (51698602803: read the line right after the list had the copy; waits for the line).
On `test/wobblers-since-1-12`: live-smoke „the tab comes back“ (waits for the question, 47780851754) · areas-smoke B2
„joined while that wait was still running“ (DOM observer, 47592798023) · WebImportTest (English before each test;
WebWaitTest left German, 47550397407).

On `feat/far-view-without-map`: LiveLaneTest `aNewProcessGoesOnWithTheStoredShare` (read the shown state right after the upload,
before the lane shows it; waits for both now, 51798343095).

Open: any test that ends with „no problems“ can go red on `MapLibre (Mbgl-MapRenderer): std::bad_alloc` (WARN, emulator, 1–8 s
after a style load, native heap about 25 MB, the map goes on drawing). Runs 51796005718, 51725747634, 51702510516,
51701435464, 51811186941 on five heads, four of them without the far flight; the first-map test then ran six times green
(51813602281). Cause inside MapLibre not known, phones not checked for it. Nothing loosened.
Also NewcomerE2ETest, run 51926412998 (std::bad_alloc with native 64 MB, 1116 MB free, no memory pressure).
Found 2026-12-26: a dropped frame, not missing memory – MapLibre 13.7.1 (OpenGL) takes an old GL error for it
([issue 5114](https://github.com/maplibre/maplibre-native/issues/5114), open fix [PR 4578](https://github.com/maplibre/maplibre-native/pull/4578)).
Pixel 7, first map, 15 runs each: 9 with our native position layer, 0 without. `fix/lost-map-frame`: the app asks for the frame again;
FirstMapDownloadE2ETest and NewcomerE2ETest check that the map is drawn instead of the warning. This entry goes when that is on main.

CorePlanE2ETest#losGehtsInMyRoutesStartsTheTourOnThatRoute, run 52018361727 (5e3cee4d4), „the place's menu stands, the map moved for
it“: a fault of the app, not a short wait. MapLibre loses a frame (std::bad_alloc) and the camera move stops part way (1338 of 1358 px
for 15 s). Shown on GitHub 2026-12-27 with a throwaway probe (a 638 px move, the pin appears 150 ms into it, 10 app starts each,
bad_alloc in every start): 5e3cee4d4 stopped 2 of 10 times, at 342 and 460 px, and one more frame brought the map home (run
52030243914); with fix/lost-map-frame 5b5281765 0 of 10 (run 52030256865). That the red run was this same loss is inferred: its
logcat shows only the first bad_alloc of the process. A small number, but it fits the mechanism.
CorePlanE2ETest, second place: run 52324115997 (train/9 78cc720fe, green on its one rerun): „‚Abbrechen‘ removes the pin (points: 2) – menu open true, pin there true“, same pattern (menu and pin at the map frame).

## Real, not flaky
areas-smoke „while built … left“ (neighbour request) · areas/parity „2 h 15 min“ line break · GermanScreenshotTest
2026-12-04 (text change) · web-build „app changed since the web mirror was checked“ (parity, real) · CorePoiTapE2ETest ·
TourDbMigrationTest schema 9.

## Watch
Fixed waits are the likeliest next flakes: `waitForTimeout` in flows-shots, search-smoke, parity-smoke, zuletzt-smoke,
robust-smoke, areas-smoke; 139 `pause()` calls in the E2E.
