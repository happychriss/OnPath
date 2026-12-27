# One map build: lifts, ferry landings, funicular stations, observation towers

Chriss 2026-12-27: all of them in one build, no summit crosses. He sees the exact number of areas first; the build comes
only after the big test version.

**Areas to build** (OSM of 2026-12-27 against the 5,048 areas built by 2026-12-14; areas built on demand since then are missing)

| in the build | areas |
|---|---|
| lifts | 759 |
| + funicular stations | 797 |
| + ferry landings | 1,719 |
| + observation towers | 3,018 |
| + ferry stops tagged only `ferry=yes` | 3,035 |
| + U-Bahn stations | 3,043 |
| + more drinking-water wells (all that is in) | 3,141 |

**Also in since 22:43 (Chriss: „alle vier ist ok“):** rescue points and emergency phones (3,681 areas with them), via ferratas (3,190), tram stops
(3,169), pastures that are only a place name (3,143, counted in the Alps only); all four together 3,712 areas – the motorway's emergency phones are left out, so a few fewer. All 5,048 areas would also give
the rest their second-language names for the search; on the places-only way about 8-10 h (estimated).


**Two ways**

| | only the places | whole areas |
|---|---|---|
| how | `tools/dev/map_builder.py --only-layers pois` | as always |
| time on donald | about 5-6 h for 3,141 areas, 4 at a time (measured one at a time: 22-27 s per area; not measured in parallel) | about 19-27 h (115-170 areas/h in December) |
| upload | about 1 GB, the rest is copied inside the bucket | about 23 GB |
| a phone loads per area | 0.33 MB on average, 3.5 MB at most (sample of 250) | up to 7.5 MB on average |

Four areas were built locally on the first way (10-486-392, 10-553-364, 10-543-361, 10-544-355): only `pois.geojson` differs.

**App 0.18.24 with the new files** (its own code, on the JVM, two of the areas): joins them, reuses the base map, trails, terrain
and contours; lifts and towers show with the signs it knows (`lift`, `viewpoint`). It has no sign for `ferry`: nothing is
drawn, the search finds a landing by its name and calls it „Ferry“. No error. Not tried on a phone.

**Watch out**
- The map job on the server needs this code before or with the build: an area refreshed with the old one loses the new places.
- „Only the places“ keeps the data date. Areas of 2026-11-26 are over a month old, so their normal refresh is due as well.
- „Map labels stage 2“ needs whole areas (trails, addresses): with the places-only way it waits for the next whole rebuild.
- U-Bahn stations are drawn from z13 (`detail`), railway stations from z10; app 0.18.24 does not know that and draws both from z10.

## Running it (Chriss 2026-12-27: step by step; the map files may go online when they are good and tested once)

1. **Build, local only:** `tools/dev/map_builder.py --local ~/onpath-cells-work/pois-all/store --only-layers pois --rev c4571bd69 …`
   (the store holds the published `current.json` + `manifest.json` of 3,712 areas, read 23:22-23:31). Packages: Alps 448, then lifts /
   funiculars / ferries 1,396, then the rest 1,868. The files stay right as long as `tools/extract_pois.py` and the `pois` step of
   `tools/cells/build_cell.sh` do not change.
2. **Test with a few areas** (one with via ferratas, one with a ferry): app 0.18.24, the new app, the planner of today.
3. **Online, package by package:** `tools/dev/upload_maps_to_production.py ~/onpath-cells-work/pois-all/store --update-places
   --journal … --cells <package>/cells.txt` (dry run first). An area rebuilt on the server meanwhile is left alone. Back:
   `--rollback <journal>`, all or single areas; the old version's folder stays. First on TEST: the same with `--target test`,
   the TEST credentials and a journal of its own – only areas that are there („OnPath Test“ reads that server).

## The map job on the production server needs this code before 2026-12-31 (prepared, NOT done – Chriss' own word)

Why: most areas have data of 2026-11-26, and `REFRESH_DAYS` is 35. From 12-31 on an area somebody asks for is built again
by the server's job. With today's job the new places are gone from it. From that day the doorman also no longer takes over
(`adoptable`) a new version with that data date, so the upload has to be done before.

- **What goes out:** Actions → „Maps deploy“ → `production` on the `main` commit that contains this branch: the builder image
  (Cloud Run job) and the doorman Worker of the same commit. The diff to the last production deploy has to be read first – it brings
  everything on `main` under `tools/cloud/`, `tools/cells/`, `tools/*.py` since then, not only the places.
- **Before:** the same commit runs on TEST (automatic on `main`); there one area is refreshed and its `pois.geojson` has the new kinds.
- **Check after:** `/v1/health`; one stale area asked for on production: built, `pipeline` = the new commit, new kinds in it.
- **Way back:** the environment „production“ takes only `main`, so an older commit cannot be deployed directly. Within 30 days
  „Re-run all jobs“ of the last production run (12-12, run 49027678701, possible until about 2027-01-11); later a revert on
  `main` and a new run. Both need Chriss' approval on GitHub again. Areas built meanwhile stay readable for every app.
- **Read 2026-12-27 against d6a2f3860:** what changes is `extract_pois.py` and the licence entry in the manifest; the places-only mode is
  off without its environment variables. Worker, database and schema numbers: comments only, so no area is rebuilt because of it.
