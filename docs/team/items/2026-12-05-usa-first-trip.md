# A first trip in a country without maps: New York → Boston (HP, measured 2026-12-05)

Owner 05.12. 09:20 / 09:28 UTC: a tester in America plans New York → Boston as a multi-day tour – does he wait for every map,
are maps built in parallel? "Wir sollten das durchspielen, gerade … in Ländern …, wo noch keine Karten gebaut sind."
Run: plan.onpath.earth (planner host `env.test` → doorman test, bucket `onpath-maps-test`), deployed d789d31d3, a fresh
Chromium, German, bike, 4 days. One run. Pictures and log: project files `usa-*.png`, `usa-timeline.log`.

| Minute | What |
| --- | --- |
| 0.03 | engine ready, 1 area (New York) ordered; routing data from brouter.de: 12 requests, 85.6 MB |
| 0.71 | **route there**: 407 km, 4 days, day numbers at once. No waiting for maps. |
| 1.0 | corridor: 9 more areas (10 in all, under the 12 per order); 3 builder runs at once (4 + 4 + 2 areas), inside a run one after the other |
| 10.8 | first area ready |
| 33.9 | last area ready; the wait window closes at 34.0 |

- Per area about 5–10 min here (the 2 min 42 s in map-cells.md was a small European cell). Only the first area downloaded
  the extract; the other two runs stood on "starting" for about half a minute, then no slowing down. Extracts: the smallest
  state extract (NY, CT, MA), well under `max_extract_mb` 2500. No trouble across state borders.
- The server's estimate was good (31.7 min predicted, 33.9 real). More parallel runs would about halve the time
  (not proven: follows from 4 areas in a row per run).
- Limits: per browser 15 new areas a day (60 a month), per IP 40, all together 200; doorman test: 16 runs an hour, 60 a
  day (`web/host/wrangler.toml` env.test :92–99, `tools/cloud/worker/wrangler.toml` env.test :58–65). This trip used 10
  of the browser's 15. 60 runs a day ≈ 20 such trips for all testers together.
- Where the areas land: `onpath-maps-test`. The tester APK (debug) and the Play build load from there too
  (`app/build.gradle.kts` :91–93, :111–113); a later release build takes the real server (:117–121) – built anew there.

## What would bother a tester (HP's list, captain's reading of the pictures)
1. The wait window "Karte für diesen Ort" stands over the map for 34 min although the route is ready after 43 s
   (unless he presses "Im Hintergrund laden").
2. Two times in one window: "etwa 30 Minuten" above, "noch etwa 7 Minuten" below.
3. About 10 min without movement at "wird vorbereitet".
4. The title says "diesen Ort", the wait is for 10 areas along a route.
5. The day limit of 15 areas per browser: one such trip plus some looking around reaches it.
6. Every day shows "6 h 00" (right: the days are spread evenly by time – but it looks wrong).
7. Captain, from the picture: in the day table's total row "Gesamt" runs into "407,0 km".

Not checked: the phone (downloading the areas), English, Firefox / Safari, a slow line, the real server, more than 12
areas, the size of other countries' extracts. Nothing decided, nothing built.

## 2026-12-05 11:05 UTC – measured again with one run per cell (test worker)

Owner 10:25: about 10 minutes is acceptable with a good message. Cloud Run docs: 1000 running job executions per project
and region by default, per-second billing – our own values were the brake. Test worker now `CELLS_PER_EXECUTION=1`,
`PARALLEL_BUILDS=10`, 40 runs/h, 120/day (main 9391d0962, env.test only).

Lisbon → Porto, bike, 4 days, 13 new cells: route after 0.38 min; first cell 4.3 min, last 13.0 min (before: 10.8 / 33.9
for 10 cells). 10 runs at once, start delay 0.8–1.0 min each, the last 3 waited ~6 min for a slot. No refusal from Google.
Calculated, not measured: with 15 slots the trip would be done after about 8–9 min.

## 2026-12-05 12:32 UTC – three measurements, test worker (one run per cell)

| run | machine | slots | cells | route after | last cell | cost a trip |
| --- | --- | --- | --- | --- | --- | --- |
| M1 Lisbon → Porto | 2 vCPU / 8 GiB | 10 | 13 | 0.38 min | 13.0 min | ~0.24 $ |
| M2 Madrid → Valencia | 8 vCPU / 32 GiB | 15 | 13 | 0.37 min | 8.1 min | ~0.75 $ |
| M3 Dublin → Cork | 2 vCPU / 8 GiB | 30 | 13 | 0.22 min | 11.6 min | ~0.33 $ |

M3 (answers logged uncut): all 13 runs building from 0.5 min, no refusal from Google – there is no limit at 8–9 runs (the
M2 guess came from a measuring script that cut every answer after 700 characters; withdrawn). M3 lost ~2 min because Ireland
was a new region: all 13 runs waited for the one country extract (job_build.py:295, download 140 s instead of ~30 s).
Owner 11:51: slots must never brake one route; the quantity limits (15 new cells per browser and day, runs per hour / day)
are the protection. Test worker now: 2 vCPU, 30 slots, 80/h, 160/day; a refused start no longer falls back to one builder
(2d5b218c8). Owner's own text for the wait window while cells are built: see memory / board (`feat/build-wait-text`, HP).
Tables: `/mnt/project-files/kartenbau-messungen-*.md`. Production untouched; machine size asked (card).
