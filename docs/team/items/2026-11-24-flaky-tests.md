# Flaky tests – current list

Every test that went red in CI and green without a code change (same SHA, a rerun, or red on branches that did not touch
it), from the runs since 2026-12-01 and the older hunt. How to repair one: `docs/team/testing.md` (wait for states, no
fixed pauses, a timeout prints the state; class 1 only with a finding, never loosened). A train re-runs a job only with
`tools/ci/train.sh land --retry` (default: no re-run).

## Open
| Test | Evidence | Cause | Next |
|---|---|---|---|
| core `RouterClassCheckTest.matchingCellIsNotAskedForAgain:162` | 47321202323, 47578004075 (same SHA green), 47929455596 | a real race: `MapCells.request` cleared the cell from `sent` after the queue lock, so a worker round in between sent it twice | code fix on `fix/cells-request-sent-race` (captain's go); the test prints the calls |
| app `ScreenshotTest.missingData:1717` (Paparazzi) | 47694226476 (same SHA green) | unknown; no diff image kept | watch; a second red keeps the report |
| web multiday-smoke „the wait window keeps Cancel“ (:557) | HP local 2026-12-09 on perf/rd5-fewer-requests acf2a8ccd, once red; the same build and main 019d557d6 green on the next run | unknown; the check reads `#waitwin .wwcancel` right after the wait window shows (a far point) – likely read before the button is drawn | own small branch later: wait for the button's state, print the window's text on a timeout (captain 2026-12-09); not re-run |
| app `OverviewSwipeE2ETest.swipesThroughTheListAndKeepsThePictures` („the stored picture is shown again, not drawn anew“) | 49554739530 (on a deliberately broken probe branch); donald 3/3 green locally on main 741720558 | unknown; the probe's layer change may have touched the picture cache | watch; a second red on an unchanged branch = look closer |

## Class 1 – never re-run, never loosened, each needs a finding
| Test | Evidence | State |
|---|---|---|
| web sync-smoke „after a reload the same list is open, not paired (one list); Save not dark“ (~687) | 47719392031, 47733407644 (main f47852fb2, same SHA green) | open; the line prints the state |
| web sync-smoke „migration: the old phone's tour is in the list (waiting)“ (~869) | 47416429902 (same SHA green), 47419121375, 47412526101 | open since 2026-12-04, no red since |
| web sync-smoke „Save with a new name renames the open route“ | 47653729683 (same SHA green), 48665254473 (fix/unsaved-plan-gaps 6cac4615c, green on the next run) | open, twice |
| app `TourInterruptedReceiverTest` (initializationError, tracking) | 46564337733 attempt 1, green on rerun | open, once – class setup, not a test step |
| app `BackupSyncHooksThroughViewModelTest` (a wait of 20 s ran out) | 51803714036, 51821053948 (with the counter fix 0a5e64da9 in it) | repaired in the test, three causes: `busy()` missed (0a5e64da9); Robolectric's LEGACY looper forgets a message another thread posts to the main thread (under load 25 of 160 rounds red, 51827984582 and 51830108373: queue full, nothing scheduled; PAUSED 0 of 80) → PAUSED; the backup at the app start ran into the test (51831592581) → waited for. Repaired test under load 160 rounds green (51833609679). The other LEGACY tests can meet the same |
| app `BackupSyncHooksThroughViewModelTest` „a restore … and a GPX import tells it too“ (:59, a wait of 20 s ran out) | 51803714036 (2afc417ad, touches neither backup nor sync; not re-run) | repaired in the test, 0a5e64da9: it polled `PlanSync.busy()`, unpaired true for only 1.5 s, and a stalled test thread misses that; it now counts the asked passes. Proof with a 1.7 s stall: old test red at the same line (51808551006), new test green (51808553108). Which wait ran out in the first run is not in its log. **Red again with the repair**, same test and line: 51821053948 (fix/newcomer-speech-wait 78c77d150, touches neither backup nor sync) – open again; the job log does not print the wait's text, so first make it say which wait ran out |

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

## Real, not flaky
areas-smoke „while built … left“ (neighbour request) · areas/parity „2 h 15 min“ line break · GermanScreenshotTest
2026-12-04 (text change) · web-build „app changed since the web mirror was checked“ (parity, real) · CorePoiTapE2ETest ·
TourDbMigrationTest schema 9.

## Watch
Fixed waits are the likeliest next flakes: `waitForTimeout` in flows-shots, search-smoke, parity-smoke, zuletzt-smoke,
robust-smoke, areas-smoke; 139 `pause()` calls in the E2E.
