# Places for hikers that OpenStreetMap has and our maps leave out (donald, 2026-12-27)

Chriss 2026-12-27: „haben wir noch so ähnliche Sachen wie Lift, die wir übersehen haben?“ Counted in the OSM extracts of ten
areas (nine in the Alps, Winterberg); neighbouring extracts overlap, so the numbers are the order of size, not exact.

**Done on `feat/search-map-names`** (kinds the app has, nothing for the owner to decide; comes with the next map build):

| What | OSM | becomes |
| --- | ---: | --- |
| funicular stations | 57 | lift |
| U-Bahn stations (cities; Munich cutout: trains 62 → 160) | – | train |
| observation towers | 112, 30 read before | viewpoint |
| wells and troughs with drinking water | about 340 more | water |
| lift stations without a name | 9 to 35 per cutout | get their line's name |
| second language, a lift's line, other names | – | `alt`, for the search only |

**Proposed, needs a new kind (sign, word, Settings row) and so the owner's yes:**

| What | OSM | Advice |
| --- | ---: | --- |
| rescue points (`highway=emergency_access_point`) | 4909 | yes: the number to say in an emergency call |
| emergency phones | 727 | yes, same sign as rescue points |
| via ferrata, where they start | 915 lines | yes |
| pastures (Alm / Alpe / Malga) that are only a place name or a farm | 2329 | yes, search only: „is there food“ is unknown, so no hut sign |
| tram stops | 264, many more in cities | yes, as a stop |
| ferry landings | 80 | yes |
| bathing places | 288 | yes, low priority |
| summit crosses | 2636 | no: the peak is there already |
| signposts with a name | 8318 | no sign; perhaps later for the search |
| fords | 15255 | no sign; a warning on the route would be the better way |
| named bridges | 3852 | no; perhaps later for the search |
| climbing crags | 3334 | no |
| wayside crosses and shrines with a name | 3568 | no |
| pharmacies, doctors, cash machines | 880 / 2499 / 2660 | later, for towns |
| benches, gates | 83106 / 20219 | no |
