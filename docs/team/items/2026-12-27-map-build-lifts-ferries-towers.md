# One map build: lifts, ferry landings, funicular stations, observation towers

Chriss 2026-12-27: all of them in one build, no summit crosses. He sees the exact number of areas first; the build comes
only after the big test version.

**Areas to build** (OSM of 2026-12-27 against the 5,048 areas built by 2026-12-14; areas built on demand since then are missing)

| in the build | areas |
|---|---|
| lifts | 759 |
| + funicular stations | 797 |
| + ferry landings | 1,719 |
| + observation towers (all) | 3,018 |

Towers alone touch 2,409 areas, all without ferries 2,681. Of the 3,018 areas 620 are in Spain, Portugal and Great Britain.

**Two ways**

| | only the places | whole areas |
|---|---|---|
| how | `tools/dev/map_builder.py --only-layers pois` | as always |
| time on donald | about 5-7 h, 4 at a time (measured one at a time: 22-24 s per area; not measured in parallel) | about 18-26 h (115-170 areas/h in December) |
| upload | about 1 GB, the rest is copied inside the bucket | about 23 GB |
| a phone loads per area | 0.33 MB on average, 3.5 MB at most (sample of 250) | up to 7.5 MB on average |

Three areas were built locally on the first way (10-486-392, 10-553-364, 10-543-361): only `pois.geojson` differs.

**App 0.18.24 with the new files** (its own code, on the JVM, two of the areas): joins them, reuses the base map, trails, terrain
and contours; lifts and towers show with the signs it knows (`lift`, `viewpoint`). It has no sign for `ferry`: nothing is
drawn, the search finds a landing by its name and calls it „Ferry“. No error. Not tried on a phone.

**Watch out**
- The map job on the server needs this code before or with the build: an area refreshed with the old one loses the new places.
- „Only the places“ keeps the data date. Areas of 2026-11-26 are over a month old, so their normal refresh is due as well.
- „Map labels stage 2“ needs whole areas (trails, addresses): with the places-only way it waits for the next whole rebuild.
- Ferry stops tagged only `ferry=yes`, U-Bahn stations and more drinking-water wells are not in (not decided).
