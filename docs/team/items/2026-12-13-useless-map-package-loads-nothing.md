# A useless map package in the data folder: the app loads no maps and says nothing

- **Field, 2026-12-13 (Chriss, Pixel 7, „OnPath Test“):** an E2E run had left the tests' placeholder `base.pmtiles` (194 bytes, one
  empty tile, bounds = the whole world). `RegionBounds` → `MapCells.hasDetailedMap` is then true everywhere: no map is asked
  for, no offer, nothing in Problems. Shown with v0.18.20 on a fresh emulator: München loads without the file, not with it.
- **Done:** the tests remove their placeholder (branch `test/e2e-tiny-map-cleanup`).
- **First assess (captain 2026-12-13):** can this happen outside tests – an imported map package (Settings → Map data, zip) that
  is broken, empty or covers far more than it holds?
- **If yes:** say it in Problems (area `cells`) and ignore the package for „there is a map here“. Robust first.

## Assessed and fixed (donald, 2026-12-14, branch `fix/useless-map-package`)

- **Yes, it can happen outside tests.** „Import“ took any `.pmtiles` unseen. (1) A `base.pmtiles` without detail tiles, or with a box far
  larger than its tiles: no area loads there, silently. (2) Worse: one broken layer beside `overlays.pmtiles` (half a download) failed
  **every** join – no downloaded area ever arrived (`CellStoreTest.aBrokenRegionLayerNeverStopsTheAreas`, red before).
- **Now:** „there is a map here“ only in cells where the package has tiles from zoom 12 on (`RegionBounds.covers`); a package without any is
  no map, said in Problems (`cells`); a broken layer is left out of the join, said once; the import refuses a `.pmtiles` that does not open
  and keeps the old one (existing text „Import fehlgeschlagen – die Datei ist vielleicht beschädigt …“).
- **Tests' placeholder:** now one run of empty tiles over the world at zoom 12, so the E2E tests still load no maps; they remove it as before.
- **Left:** a format-1 package (no `overlays.pmtiles`) still counts as a map once downloaded areas are installed, though the map then shows
  areas only (map-cells.md Q9) – old packages only.
