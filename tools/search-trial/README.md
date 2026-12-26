# Search trial: a place search that runs only on request

A place search for Europe without a server of its own: a Cloudflare Worker reads a prepared index from R2. For the test
app only; it touches no planner, no map server and no production.

**The index** (`build_index.py`): towns with their districts, other names and the map cells they reach; peaks, huts,
stations and well-known sights; and per z10 map cell the streets, house numbers, hamlets, sights, and places to eat and stay.
The first two lists are cut into some 2,600 small pieces by the letters of the words ("shards"): by the first two, and, for a mistake in
one of those, by the first and third and by the second and third. All pieces lie in one file, all cells in a few big ones, read in
ranges. A question reads the pieces of its words and the person's own area side by side; when no name is said so, the pieces for a mistake;
then the areas of the towns it may mean and, for an address, the numbers of the matching streets. So nothing big is loaded after a start, and
the index can cover the world. Pieces and areas stay in the worker's memory (`MEMORY`) and in Cloudflare's cache.

**The answer.** `GET /api/?q=…&lat=…&lon=…&limit=10&lang=de` answers in Photon's form (GeoJSON, `src/photon.js`), with one
property more: `exact` is false when the row is only similar. `coverage` names the regions (boxes) and kinds that the
service knows itself (`src/coverage.js`); elsewhere the app asks another search as well. Nothing found: 200 and no features. Errors: 400 and above.

**Which rows.** Rows that match exactly stand alone; without one the approximate ones appear. One exception: a far more
important town stays beside them ("Bozn" begins "Bozner", but means Bozen).

**Run it.** Tests: `node --test`. The index: Actions → Search trial → quality (about an hour, on GitHub alone). Online:
deploy with `reuse` = the number of that run; the new version then waits beside the one online, `time` with `version` measures it,
and `switch` puts it online. The first deploy makes a bucket and a worker of its own, both named `onpath-search-trial`,
at search-test.free-your-pictures.org; remove deletes both again.
Every index lies in a folder named after its run, so the version online keeps its own, and `back` puts
the version before online again within seconds. To measure, open the address on a phone in Germany and leave it open
for about a minute: it asks fixed questions, sends no position, stores nothing, and shows a result to copy.

Or Actions → Search trial → time, with `reuse` = the run that holds the questions: a GitHub machine asks the service as the
app does (`time_service.mjs`). Those machines mostly stand in America, so a phone in Europe is faster.

**Reading the result.** "Netz" is an empty request, "Speicher" the waits for R2, "Rest" everything else, mostly computing. A
Worker's clock stands still while it computes, so "Rest" is worked out from outside; the exact CPU time is in Cloudflare's
dashboard. "Alles neu gelesen" clears the worker's memory first, as after a start.

**It passes when**, in Germany, 9 of 10 answers take under 1 s when everything is read again and under 0.5 s warm, with
under 50 ms of computing per question.

**Hit rate.** "quality" counts how often the right place stands in the first three rows, for all of Europe. It uses no key
and puts nothing online. `extract_osm.py` and `extract_cells.py` read Geofabrik's country extracts. The questions come from
other sources: towns, villages, peaks, huts and stations from GeoNames (`questions.py`), addresses and restaurants from the
open registers and business lists in Overture Maps (`questions_overture.py`), well-known sights and hotels from Wikidata
(`questions-sights.tsv`, drawn once with `questions_sights.py`, so that two runs can be compared), also with a typing mistake and without the
town. `ask_questions.mjs` counts; with `before` = an earlier run its index gets the same questions. Half of the questions ("dev") may be looked at while improving the search; the other half
("test") is only counted. "In the data" leaves out questions whose answer OpenStreetMap does not have.

**Data.** Towns: Overture Maps divisions, © OpenStreetMap contributors, Overture Maps Foundation. Everything else: Geofabrik
extracts, © OpenStreetMap contributors. Questions: GeoNames, CC BY 4.0, Overture Maps and Wikidata, CC0. Index files are never committed.
Queries are neither stored nor logged.
