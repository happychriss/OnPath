# Search trial: a place search that runs only on request

Answers one question: is a place search fast enough when it has no server of its own, only a Cloudflare Worker that reads
a prepared index from R2? Nothing in the app or the planner uses it; it is removed after the measurement.

**How it works.** `build_index.py` writes the towns of Europe into one file and the streets, houses and places of three map
areas (Hilden, Meran, Colmar) into one file each. The worker (`src/`) keeps the towns in memory, takes the three towns a query
may mean, reads their areas side by side and, for an address, the numbers of the matching streets. At most three waits in
a row: towns (only after a start), areas, house numbers.

**Which rows.** Rows that match exactly stand alone; without one the approximate ones appear. One exception: a far more
important town stays beside them ("Bozn" begins "Bozner", but means Bozen).

**Run it.** Tests: `node --test`. Online: Actions → Search trial → deploy (later: remove). Then, from Germany,
`python3 tools/search-trial/measure.py https://onpath-search-trial.<account>.workers.dev`.

**It passes when**, in Germany, 9 of 10 answers take under 1 s when everything is read again and under 0.5 s warm, with
under 50 ms of computing per question (Cloudflare's dashboard, CPU time).

**Data.** Towns: Overture Maps divisions, © OpenStreetMap contributors, Overture Maps Foundation. Areas: the published map
cells, © OpenStreetMap contributors. Index files are never committed. Queries are neither stored nor logged.
