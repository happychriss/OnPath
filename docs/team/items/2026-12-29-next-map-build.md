# Next map build – what goes into it

Owner 2026-12-29: one place for every change that needs a map build; after the holiday, one build for all areas (each
phone loads the changed files once). Built and on `main` since 2026-12-30: points 1–3 and most of 4. Each point: app and planner alike, pictures before / after.

1. **Service roads that join two streets, from z12** (Chriss 2026-12-29, yes on the Vellau picture): overlays only →
   [2026-12-29-service-roads-z12.md](2026-12-29-service-roads-z12.md). Open, at a picture: leave them out in towns (proposal: yes).
2. **A salt pond that is also wetland shows as wetland** (Chriss 2026-12-29, Santa Maria on Sal): base.pmtiles has the
   area twice, in `water` and as wetland in `landcover`, same feature id – drop the water twin after `trim_base.sh`.
3. **One sign per lift station** (Chriss 2026-12-30, Talstation Wildkogelbahn): OSM has many stations as a building and as a point, PoiSpread moved
   the two apart – `extract_pois.py` without_outlines, one_station. **Lift signs by the kind of lift** (Chriss 2026-12-29): today `tools/extract_pois.py` makes every station „lift“.
   Carry the kind (aerialway=gondola / cable_car / funicular; chair_lift; drag_lift, t-bar, platter, magic_carpet) into
   the places: gondolas, cable cars and funiculars from z12; chair lifts from z13; drag lifts and carpets no sign. Where
   OSM says it runs in summer, use it. Then PoiTiles.VERSION 5 → 6, so that every phone writes its POI tiles once more (5 = lifts at z12 in the tiles, the style draws them from z13 until then).
4. **Map labels stage 2** (Chriss 2026-12-26, „Örtlich groß, eigene Sprache klein“): built (docs/i18n.md „Place names“): trails and
   POI on `main`; route names, addresses and the world overview on `claude/project-thread-h7qs5p`, to land after 0.18.26. The overview
   is a file of its own: a new R2 folder and `ONPATH_OVERVIEW_URL` (owner); `overview_merge.py --names-only` renames a finished one. After landing and maps-deploy TEST:
   ask for 10-543-361 once (`REBUILD_ONCE`), then run FlowNewPhoneE2ETest (captain).
5. **Pre-computed relief**, only if MapLibre does not fix the pale z13 tile edges of the hillshade (13.7.1 and 13.8.1
   alike, probe/hillshade-edges 085f454d2). First: report it to MapLibre (Chriss' word).
6. **Long routes far out** – concept first (backlog line „long routes stay visible when zoomed out“); may need ranks in
   the map data and region packages.
7. **Router classes of the current profiles**: the cells on TEST and production (e.g. 10-512-340, version 2026-11-26) carry
   wayclass 2-0783f4383f06b941, the app since 0.18.25 (profile change 781607960) 2-470dd5e2c5d29ad9. The app warns once a
   run and asks for a refresh the server cannot give; green / forbidden ways may differ from the routes. Every area of the
   next build gets the current profiles (field: Chriss' diagnosis 2026-12-29).

**After the release of 0.18.26:** take `REFRESH_DAYS = "33"` (the default, 35, holds then) and `REBUILD_ONCE` out of `[env.test.vars]` in
`tools/cloud/worker/wrangler.toml` again – they only make TEST build areas anew when asked: those of 2026-11-26, and a named one once.
