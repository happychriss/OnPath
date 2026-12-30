# Map build: service roads that connect two roads, from z12

Chriss 2026-12-29: yes (picture `/mnt/project-files/diagnose-vellau/mit-und-ohne-vellau.png`). After his holiday, in one
build with the salt pond of Santa Maria (backlog "Next"). Nothing of this is built yet.

## Why
At z12 a road ends in the middle of a slope: the piece through Vellau is `highway=service`, and service roads are in the
tiles only from z13 (overlays `streets`, z13–14). Showing all of them at z12 would be too busy.

## Data (`tools/extract_overlays.py`, layer `streets`)
Give a service way a copy at z12 (class `service`, no other attributes) when it leads from one road to another:
1. Candidates: `highway=service` without a `service=*` tag (no driveway, parking aisle, yard) and without access no / private.
2. Graph over OSM node ids (the script has the nodes; the picture had to snap ends within 12 m, real ids are exact).
3. A node on a residential / unclassified / living street / tertiary or bigger road is an anchor.
4. Cut dead ends again and again: a piece whose end is neither an anchor nor joined to another candidate goes.
5. Keep a connected group only with at least two anchors more than 250 m apart.
6. Work on the buffered cut (5 km), so both sides of a cell edge decide the same way.

Open: leave the ones in built-up land (`u` = 1) out? In Cologne the rule keeps 84 km in one cell, mostly short cuts
through blocks nobody needs at z12. Recommendation: yes, decide at a picture.

## Style (`tools/make_style.py`)
Two layers `road-service-casing-low` / `road-service-lane-low`, z12–13, source `overlays` / `streets`, looks of the minor
streets' `-low` layers. The present service layers start at z13, so an older app ignores the new tiles, and the new style
on older maps draws nothing extra.

## Measured (rule above, z14 tiles of 2026-11-26, z12 size re-encoded by hand, gzip)
| Cell | service roads without driveways | kept | more per cell at z12 |
| --- | --- | --- | --- |
| 10/543/361 Meran | 304 km | 31 km | about 2 KB |
| 10/545/362 Gröden (south) | 60 km | 5.5 km | about 1 KB |
| 10/531/343 Köln | 695 km | 84 km | about 7 KB |

## Cost
Only `overlays.pmtiles` changes. Every cell that shall show it must be built again and each phone loads that file anew
(5–6 MB per cell in Cologne), so join it with the next full build instead of a build of its own.

## Checks
- A step in `tools/test_extract_overlays.py`: two roads joined by service ways → z12 copy; a dead end, a driveway, a
  private way and a loop back to the same place → none.
- One cell first (10/543/361), picture Vellau z12.5; then one city cell; then the rest with Chriss' word.
