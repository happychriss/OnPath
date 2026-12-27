# Left over from the tidy of 2026-12-27 (chore/tidy-2026-12-26, chore/tidy-2026-12-27)

**After feat/floating-window-2 is on main (it changes these files):**
- `MapLoadPanel` (MapLoad.kt): used by tests only. MapOverlays.kt: two equal blocks (around lines 380 and 407).
- ScreenshotTest: `holdAddMenuShot`, `planPointsSmallShot`, `t3Route` are probably unused – check first.

**After fix/one-location-sentence is on main (it works on the search):** dates in comments of SearchScreen and SearchState.

**Source-text checks that stay:** with the checked line broken no test but the source check itself went red, or nothing but the source
can say it (PlayBuildTest, BuildNameTest: build files, tools). Tried on 2026-12-27 without another red test: the hidden window's
`takeOver`, `loadWindowShown`, `asked` in MapDataFlow, the route's margin and cut-off in RouteOffline.
