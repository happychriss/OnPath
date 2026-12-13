# A useless map package in the data folder: the app loads no maps and says nothing

- **Field, 2026-12-13 (Chriss, Pixel 7, „OnPath Test“):** an E2E run had left the tests' placeholder `base.pmtiles` (194 bytes, one
  empty tile, bounds = the whole world). `RegionBounds` → `MapCells.hasDetailedMap` is then true everywhere: no map is asked
  for, no offer, nothing in Problems. Shown with v0.18.20 on a fresh emulator: München loads without the file, not with it.
- **Done:** the tests remove their placeholder (branch `test/e2e-tiny-map-cleanup`).
- **First assess (captain 2026-12-13):** can this happen outside tests – an imported map package (Settings → Map data, zip) that
  is broken, empty or covers far more than it holds?
- **If yes:** say it in Problems (area `cells`) and ignore the package for „there is a map here“. Robust first.
