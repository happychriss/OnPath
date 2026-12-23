# search-sim – two-stage place search, simulated on the computer (2026-12-23/24)

No product code. First the town (GeoNames list), then the text in that map area's own files (`pois.geojson`,
`addresses.sqlite`), with OnPath's own search classes (`core.jar` of `fix/place-search-towns-first` c13d7f533).

| File | What |
| --- | --- |
| `wd_fetch.py`, `voyage_fetch.py`, `make_questions.py` | the questions; truth from Wikidata, Wikipedia, Wikivoyage – never from OpenStreetMap |
| `questions-core.tsv` | practice list, the search was improved on it · `questions-wide.tsv`: addresses, restaurants, named places = the unseen check run; the rest = names for the town-list comparison |
| `build_lists.py`, `build_postal.py`, `Names.java` | town lists of four sizes, postcodes, a name list from our own areas |
| `Sim.java`, `run.sh`, `ablation.sh` | the search; reads areas from donald's store, else from the production map server (cached, about 4 requests a second) |
| `Ceiling.java`, `score.py`, `report.py`, `there.py`, `lsfail.py` | is the wanted thing in our data at all; tables; what failed |
| `results/` | the runs: `check-1` (today) … `check-7` (final), each adds one improvement |

`Sim.java` was frozen (caf849441) before the check run. Data, jars and caches: `~/onpath-cells-work/search-sim/` on donald.
