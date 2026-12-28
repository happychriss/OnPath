# Left over from the tidy of 2026-12-27 (chore/tidy-2026-12-26, chore/tidy-2026-12-27)

**After fix/one-location-sentence is on main (it works on the search):** dates in comments of SearchScreen and SearchState.

**Source-text checks that stay:** with the checked line broken no test but the source check itself went red, or nothing but the source
can say it (PlayBuildTest, BuildNameTest: build files, tools). Tried on 2026-12-27 without another red test: the hidden window's
`takeOver`, `loadWindowShown`, `asked` in MapDataFlow, the route's margin and cut-off in RouteOffline.

**After the search bundle 42cbba3d6 and PR 99:** the ranking of rows without `exact` (OfflineIndex.kt `SearchRanking`, OnlineSearch.kt) –
left out of chore/tidy-2026-12-28 because the bundle rewrites the same places.
