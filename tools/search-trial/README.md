# Search trial: a place search that runs only on request

A place search for the world without a server of its own: a Cloudflare Worker reads a prepared index from R2. For the test
app only; it touches no planner, no map server and no production.

**The index** (`build_index.py`): towns with their districts, other names and the map cells they reach; peaks, huts,
stations, well-known sights, hamlets, named fields and farms, hills, ridges, saddles, valleys, glaciers, lifts, viewpoints, waterfalls, caves, springs, ruins, shelters, parks, islands and lakes; and per z10 map cell the streets, house numbers, hamlets, sights, stops, car parks, shops, and places to eat and stay.
The first two lists are cut into some 35,000 small pieces by the letters of their words ("shards"). The pieces for a word as it is written
hold everything in the world that has a word beginning so; one with more than 12,000 names is cut by the next letter. The pieces for a typing
mistake (by the first two letters, the first and third, the second and third) are kept for each of seven parts of the world, with all
places there and the important ones everywhere: a village on another continent is found only when it is written right, and of the smallest
places (`RARELY`) everywhere the beginning. Pieces and cells lie in a
few big files, read in ranges (`*.dir.gz` says where). A question reads the pieces of its words and the person's own area side by side; when
no name is said so, the pieces for a mistake; then the areas of the towns it may mean and, for an address, the numbers of the matching
streets. So nothing big is loaded after a start. Of common words ("San", "Hill") nothing is read when the question has another word.
Pieces and areas stay in the worker's memory (`MEMORY`) and in Cloudflare's cache. Chinese, Japanese and Korean are searched by pairs of
letters, Greek and Cyrillic in Latin letters. Arabic, Hebrew, Armenian, Georgian, Ethiopic and the scripts of India and South-East Asia become
Latin letters as well (`src/letters.js`, read by both sides), marked so that they never match a word that is written in Latin ones.

**House numbers.** Beside single ones a street has lines of numbers between two known points (`addr:interpolation`; most of Canada), and in
Japan the house in its block and quarter. Outside Europe a district that has no town of its name is known with its busiest map cells, for
addresses that say only that ("Yuen Long District").

**Words for a kind** (`src/kinds.js`, the app's rule in core `QueryMeaning.kt`). "Bahnhof", "Sessellift", "Pizzeria" say what is looked for,
the other words what it is called, in any order. Alone, such a word shows the nearest ones, also without a name, within about 50 km or none.
With a name, a row of another kind that does not say the word never counts as exact; where nothing of the kind is called so, the ones at the
town, hamlet or peak of that name appear ("Café Les Houches"). A mistyped kind word is read as the kind, unless many names have the typed word.

**The answer.** `GET /api/?q=…&lat=…&lon=…&limit=10&lang=de` answers in Photon's form (GeoJSON, `src/photon.js`), with one
property more: `exact` is false when the row is only similar. `coverage` names the regions (boxes) around the asking person and kinds that the
service knows itself (`src/coverage.js`, written by `release.py`) – information only: the app and the planner ask no other search (owner 2026-12-27). Nothing found: 200 and no features. Errors: 400 and above.

**Which rows.** Rows that match exactly stand alone; without one the approximate ones appear. One exception: a far more
important town stays beside them ("Bozn" begins "Bozner", but means Bozen). And small places on another continent do not hide the similar
names. Outside Europe the local name stands first ("京都市 / Kyoto").
A country's name in any language leads to the country, before a town of that name ("Luxemburg"); a region stands behind the towns of its name when it is
called after one of them; a known island stands before the town on it that has its name, unless 100,000 people live there ("Capri", "Ibiza").
A word like "Insel", "See", "Berg" beside a name: of what is called just as typed, with or without that word (by one of its names), first what is of that kind,
or a place that has the word in its own name ("Zell am See"); then the others called so (a landing, a street); then the rest; in each group the known and near ones first.
The same rule as in the app (core QueryMeaning.kt). Without such a word a place of less than 20,000 people more than 3,000 km away, or an island little known, stands behind
what fits within 100 km with every typed word (core FarOffPlaces.kt, the same numbers).

**Run it.** Tests: `node --test`. The index: Actions → Search trial → quality (on GitHub alone): once
without input for the names of Europe, once with `countries` = world for the rest (about two hours; Geofabrik refuses some of GitHub's
machines: "Re-run failed jobs"), then with `reuse` = the numbers of both runs for the index and the hit rates (half an hour). Online:
deploy with `reuse` = the number of that run; the new version then waits beside the one online, `time` with `version` measures it,
and `switch` puts it online. The first deploy makes a bucket and a worker of its own, both named `onpath-search-trial`,
at search-test.free-your-pictures.org; remove deletes both again.
Every index lies in a folder named after its run, so the version online keeps its own, and `back` puts
the version before online again within seconds. To measure, open the address on a phone in Germany and leave it open
for about a minute: it asks fixed questions, sends no position, stores nothing, and shows a result to copy.

Or Actions → Search trial → time, with `reuse` = the run that holds the questions: a GitHub machine asks the service as the
app does (`time_service.mjs`). Those machines mostly stand in America, so a phone in Europe is faster.

**On a computer of our own** (`local_build.py`): it keeps the extracts (85 GB) and afterwards loads only the changes, reads each country once and
builds the index, only to count. What goes online still comes from GitHub. `load`, `update`, `read`, `index`: see the file.

**Regions and countries.** `extract_osm.py` takes countries, states, regions and mountain groups with a point of their own, else by their outline (levels 3 and 4);
counties and provinces (5 and 6) when Wikidata knows them and one of their names says no town near by: "Südtirol", "Cornwall", not "Provincia di Siena".

**Production.** search.onpath.earth is a worker and a bucket of its own (`onpath-search-production`, `wrangler.toml`) for the published app and
planner. Actions → Search production, from main only, waits for the owner's approval. First: deploy with `reuse` = the quality run whose
index the test service has proven; there is no version before it, so it goes online at once. Later: deploy, `time` twice with `version`,
switch, `back` if needed. Limits, by Cloudflare: 3000 questions a minute for everyone together, 60 for one device, by a hash of its
IP address that changes every day and with every deploy. The IP address is not stored or logged anywhere here, and neither is the question.

**Reading the result.** "Netz" is an empty request, "Speicher" the waits for R2, "Rest" everything else, mostly computing. A
Worker's clock stands still while it computes, so "Rest" is worked out from outside; the exact CPU time is in Cloudflare's
dashboard. "Alles neu gelesen" clears the worker's memory first, as after a start.

**It passes when**, in Germany, 9 of 10 answers take under 1 s when everything is read again and under 0.5 s warm, with
under 50 ms of computing per question.

**Hit rate.** "quality" counts how often the right place stands in the first three rows. It uses no key
and puts nothing online. `extract_osm.py` and `extract_cells.py` read Geofabrik's country extracts. The questions come from
other sources: towns, villages, peaks, huts and stations from GeoNames (`questions.py`), addresses and restaurants from the
open registers and business lists in Overture Maps (`questions_overture.py`), well-known sights and hotels from Wikidata
(`questions-sights.tsv`, drawn once with `questions_sights.py`, so that two runs can be compared), lifts, stops, huts, alps and other goals of a walk from Wikidata, GeoNames and the stops of
Switzerland (`questions-goals.tsv`, drawn with `questions_goals.py`; a lift or stop counts only when the row is one, not the inn beside it), also with a typing mistake and without the
town. `ask_questions.mjs` counts; with `before` = an earlier run its questions are asked again (a new list has other halves, because GeoNames changes daily). `countries` = ask puts the questions to the index of the run in `reuse` with the search as it is now, within minutes. Half of the questions ("dev") may be looked at while improving the search; the other half
("test") is only counted. "In the data" leaves out questions whose answer the index does not have.

**Released by country.** Outside Europe every country gets its own questions (`questions_world.py`). The yardstick is Photon with the same
questions (an own Photon, never the public one): a kind is released in a country when this search has at least 85 of 100 of Photon's right
answers in the first three rows. `coverage` says so in every answer; nothing depends on it, the app and the planner ask no other search. `release.py` makes the table and
`src/coverage.js` from the counts of both (`photon.tsv`); "quality" prints that file, to be copied by hand after reading. Its `coverage.js` in the
index artifact is only for looking: it uses fixed limits, 95 of 100 places, 90 peaks, 80 addresses, 80 restaurants.

**Data.** Towns: Overture Maps divisions, © OpenStreetMap contributors, Overture Maps Foundation; a few thousand of them from Land Information New Zealand (LINZ)
and Esri Community Maps, CC BY 4.0, named at `/sources`. Everything else: Geofabrik
extracts, © OpenStreetMap contributors. Questions: GeoNames, CC BY 4.0, Overture Maps and Wikidata, CC0. Index files are never committed.
The search index is a derivative of OpenStreetMap data under the [ODbL](https://opendatacommons.org/licenses/odbl/1-0/). Build it yourself with
[this code](https://github.com/happychriss/OnPath/tree/main/tools/search-trial), or ask us for the files: info@onpath.earth. `sources.txt` in every index, online at
`/sources`, names the extracts and the state of the map in each. **Keep** the bucket's folder of every version that was online as long as it is in
use and for 30 days afterwards, so that we can hand it out; the artifact on GitHub alone does not last that long, and "remove" deletes them all.
Neither the question nor the position is stored: logging is off (`wrangler.toml`), answers say "no-store", and the cache keeps only pieces of the index.
