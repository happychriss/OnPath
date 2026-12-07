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
| web gpx import-smoke „Reverse: the new route draws itself“ (~255) | older (43477413309) | 0.5 s reveal sampled by frames | sample the reveal's own state |
| web nowebgl-smoke „the wait box … 32 % …“ | older (43965797223) | text compared while the percent ticks | regexp without the number |
| web areas-smoke „polling: the doorman's 40 % moves the bar“ (~176) | older (44924598176, 45062448790) | the time-based bar is already above 40 % | wait for the doorman's poll, not the bar |
| e2e ReleaseRundgang flow10 c) name chip | older (44497175210) | chip looked up once, 10 s | `waitUntil` the chip |
| Playwright install „exited with code 100“ | older (43764893116) | apt mirror | web.yml: second try after 20 s (a workflow PR) |

## Class 1 – never re-run, never loosened, each needs a finding
| Test | Evidence | State |
|---|---|---|
| web sync-smoke „after a reload the same list is open, not paired (one list); Save not dark“ (~687) | 47719392031, 47733407644 (main f47852fb2, same SHA green) | open; the line prints the state |
| web sync-smoke „migration: the old phone's tour is in the list (waiting)“ (~869) | 47416429902 (same SHA green), 47419121375, 47412526101 | open since 2026-12-04, no red since |
| web sync-smoke „Save with a new name renames the open route“ | 47653729683 (same SHA green) | open, once |
| app `TourInterruptedReceiverTest` (initializationError, tracking) | 46564337733 attempt 1, green on rerun | open, once – class setup, not a test step |

## Repaired on the test side (no red since)
RealLifeTest:55 · PoiTilesRebuildTest:85 and :39 · CellReuseTest:181 · MapAreaNetworkLostFlowTest:133 ·
NoStaleDownloadsTest (sentinel cell, 248e8fcd3) · AddressDbClosingTest (states, e62f8df81) · cells-smoke „E generation“ ·
routes-smoke `pickAct` and ui-smoke :213/:218/:225 (wait for two frames, `test/drawing.mjs`) · kept-smoke `fill('')` ·
poipin / search `goto` (domcontentloaded, 6f6800615) · phonelink Cancel in the overlay (waits for the route's Cancel) ·
robust-smoke long plan „time left“ (checks the step line, d10f74cc1) · phonelink 4 × 120 s timeouts (908339cc2) ·
OverviewSwipeE2ETest pill · areas-smoke own-area wait window and beside-sign race · robust-smoke 10(a).
On `test/wobblers-since-1-12`: live-smoke „the tab comes back“ (waits for the question, 47780851754) · areas-smoke B2
„joined while that wait was still running“ (DOM observer, 47592798023) · WebImportTest (English before each test;
WebWaitTest left German, 47550397407).

## Real, not flaky
areas-smoke „while built … left“ (neighbour request) · areas/parity „2 h 15 min“ line break · GermanScreenshotTest
2026-12-04 (text change) · web-build „app changed since the web mirror was checked“ (parity, real) · CorePoiTapE2ETest ·
TourDbMigrationTest schema 9.

## Watch
Fixed waits are the likeliest next flakes: `waitForTimeout` in flows-shots, search-smoke, parity-smoke, zuletzt-smoke,
robust-smoke, areas-smoke; 139 `pause()` calls in the E2E.
