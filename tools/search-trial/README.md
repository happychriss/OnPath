# Search trial: a place search that runs only on request

Answers one question: is a place search fast enough when it has no server of its own, only a Cloudflare Worker that reads
a prepared index from R2? Nothing in the app or the planner uses it; it is removed after the measurement.

**How it works.** `build_index.py` writes the towns of Europe into one file and the streets, houses and places of three map
areas (Hilden, Meran, Colmar) into one file each. The worker (`src/`) keeps the towns in memory, takes the three towns a query
may mean, reads their areas side by side and, for an address, the numbers of the matching streets. At most three waits in
a row: towns (only after a start), areas, house numbers.

**Which rows.** Rows that match exactly stand alone; without one the approximate ones appear. One exception: a far more
important town stays beside them ("Bozn" begins "Bozner", but means Bozen).

**Run it.** Tests: `node --test`. Online: Actions → Search trial → deploy. That makes a bucket and a worker of its own,
both named `onpath-search-trial`; remove deletes both again. To measure, open the worker's address on a phone in Germany and
leave it open for about a minute: it asks fixed questions, sends no position, stores nothing, and shows a result to copy.

**Reading the result.** "Netz" is an empty request, "Speicher" the waits for R2, "Rest" everything else, mostly computing. A
Worker's clock stands still while it computes, so "Rest" is worked out from outside; the exact CPU time is in Cloudflare's
dashboard. "Alles neu gelesen" clears the worker's memory first, as after a start.

**It passes when**, in Germany, 9 of 10 answers take under 1 s when everything is read again and under 0.5 s warm, with
under 50 ms of computing per question.

**Data.** Towns: Overture Maps divisions, © OpenStreetMap contributors, Overture Maps Foundation. Areas: the published map
cells, © OpenStreetMap contributors. Index files are never committed. Queries are neither stored nor logged.
