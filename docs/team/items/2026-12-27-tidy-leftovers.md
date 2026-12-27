# Left over from the tidy of 2026-12-27 (chore/tidy-2026-12-26)

**Class 1: only with its own plan and the sync E2E tests (captain 2026-12-27).**
- `Rd5PartStore.bytesToLoad`: used by tests only.
- `PlanSyncPass` (around lines 105 and 163) and `TourDb` (around 290 and 322): two similar blocks each.

**Locked or mirrored files (`web/parity.json`) during the tidy:**
- Dates in comments: MapFooter, SuggestWait, SearchScreen, PlanStatus, MapWaitRules, WaitRules, SearchState.
- `WebWait.kt`: the bar's seconds and label are a twin of MapWaitRules.
- `MapLoadPanel` (MapLoad.kt): used by tests only. MapOverlays.kt: two equal blocks (around lines 380 and 407).
- ScreenshotTest: `holdAddMenuShot`, `planPointsSmallShot`, `t3Route` are probably unused – check first.

**Tests:**
- Source-text checks without a proven functional test: StartBoxTest `wiring`, MapFooterCreditTest, MapLoadFlowTest `wiring`,
  the rest of MapBackgroundWiringTest, PlayBuildTest, BuildNameTest.
- `NewcomerSteps.holdOnMapAt`: on a slow emulator the drag was taken for a hold and a menu opened (GitHub run 52043208356);
  the step could check for an open menu after the drag.

**Needs the owner's word:** `PlanEditState.recalcFromScratch` is used by tests only; F-PLAN-26 keeps it.
