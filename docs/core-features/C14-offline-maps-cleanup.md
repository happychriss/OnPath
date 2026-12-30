# C14 – Offline maps clean up


Part of the core features (`docs/core-features.md`): every core feature has JVM regression tests; a field bug first gets a failing test, then the fix.


| # | Core feature | Field bugs guarded against | Regression tests |
| --- | --- | --- | --- |
| C14 | **Offline maps: Delete unused maps** (owner, Settings → Offline maps → Downloaded maps) – the button first shows which maps would go, with their sizes and why, nothing before „Delete 2 maps“; none unused: the window says so. What stays: the maps along the current plan, saved plans and the running tour, those a recorded tour runs through (only the areas under its track; Chriss 2026-12-30), and 10 km around the position; position not known: the window says that maps around the user may be among them. There is no „clear all“ (Chriss 2026-12-30): a single map goes with its own Delete. Removal goes through the store generation path: batched in one generation, never while the map is dragged, never during a tour (applied after it); routing parts only removed areas needed go too; every removal is in the events trace | – | `MapCleanupTest`, `CellDownloadTest.removalWaitsForTheTourAndTheGestureAndIsBatched` / `freshInstallAndResetLoadTheMapAgain`, `MapsNeverTouchToursTest`, `StorageNotReadyTest` (storage not ready: nothing removed); screenshots `SettingsScreenshotTest.offlineMaps*` |
