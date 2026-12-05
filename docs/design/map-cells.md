# Map packages as grid cells, built on demand

Status: **built** – cells, app store and cloud hosting (owner decisions §16; hosting: `docs/design/map-hosting.md`;
when maps update: `docs/design/map-updates-ux.md`).
Related: `docs/map-pipeline.md` (region pipeline),
**`docs/design/map-data-size.md`** (how to make the data smaller – file formats may change, so this design keeps the
cell format versioned and does not fix the file list).
Requirements touched: F-OFF-01 (download an area), F-OFF-02 (route corridor secured automatically), F-OFF-03
(size before download, resume, Wi-Fi only), F-OFF-04 (monthly updates, old data works until new is verified),
F-OFF-05 (list + delete + storage used), R-01 (offline works), R-02 (resume, no partial files, checksums), R-11
(storage full), R-12 (route outside downloaded data → straight line, offer download), R-16 (keep last working
version, roll back).

## 1. The idea in one picture

```
 phone                               doorman (always on)                 builder (only while building)
 ─────                               ───────────────────                 ─────────────────────────────
 user holds on map → "Start here"
   │ POST /v1/cells/request ───────► queue (SQLite), dedupe ──start──►  osmium cut → planetiler → overlays
   │                                  │                                  → pois → terrain → contours
   │ GET /v1/cells/status (poll) ◄────┤ progress per cell ◄──report───   → manifest + sha256
   │                                  │                                  │
   │ GET manifest, then files ◄───────┴──── storage (folder / S3) ◄─────┘ upload
   ▼
 verify sha256 → join into local store → detailed map + routing appear, route recalculates
```

- The world is cut into fixed **cells**. A cell is built the first time anyone needs it, then kept for everyone.
- The app ships an **overview map**, so a new place is never blank. Details come where the user *plans*.
- Same pipeline image on zo (test machine) and Cloud Run (`tools/cells/Dockerfile`, `tools/cloud/Dockerfile.job`); only
  settings differ.

## 2. Cells

| Item | Decision |
| --- | --- |
| Grid | Web-mercator tiles at **zoom 10** (the same grid as map tiles) |
| Size | 360°/1024 = 0.352° wide; ~27 × 27 km in the Alps (at 46.5° N), smaller further north |
| Id | `z10/x/y` in URLs, `10-x-y` in file and folder names. Example: `10-543-361` |
| Example | x 543, y 361 = bbox `10.8984,46.5589,11.2500,46.8001` (Meran) |
| Ownership rule | A cell **owns** every map tile at zoom ≥ 10 inside it, and every point with `west ≤ lon < east`, `south < lat ≤ north` (half-open, so a point on a border has exactly one owner) |
| Low zooms (z0–9) | Not in cells (a z9 tile spans 4 cells). They come from the **overview** (see §7) and, where the user has cells, from **region packages** (z7–9, §20) |

Bbox of a cell (standard tile formula): `lon = x/1024·360 − 180`, `lat = atan(sinh(π·(1 − 2·y/1024)))`.
App and server use one shared function with a unit test on the Meran example.

## 3. Build steps per cell

Measured on zo (i3-8130U, 4 threads, cell 10-543-361, first run incl. downloads): **9 min, peak RAM 2.3 GB**.
Planetiler (212 s) and POIs (198 s) read the whole 130 MB Trentino extract; cutting first should bring the cell
to **3–4 min (estimate, not yet measured)**.

| # | Step | How | Measured / expected |
| --- | --- | --- | --- |
| 0 | Source extract | Regional `.osm.pbf` covering the cell + buffer (choice: `tools/cloud/osm_sources.py`, `docs/design/map-hosting.md` §7e). Refreshed monthly, all cells of one build round use the same OSM date | cached |
| 1 | **Cut** | `osmium extract -b <cell bbox + 5 km> -s smart -S types=multipolygon,route` → `cell.osm.pbf` (a few MB). `smart` keeps ways complete and multipolygons/route relations whole, so features crossing the edge are complete | ~10 s |
| 2 | Base | Planetiler on `cell.osm.pbf`, `--bounds=<exact cell bbox> --minzoom=10 --maxzoom=14`. Tiles align with the cell exactly; the tile buffer holds neighbour geometry from the 5 km buffer | was 212 s → ~40 s? |
| 3 | Overlays | `extract_overlays.py` on `cell.osm.pbf`, then clip per §4 | 63 s → less |
| 4 | POIs | `extract_pois.py` on `cell.osm.pbf`, keep only owned points (§4) | was 198 s → ~20 s? |
| 5 | Terrain | Terrarium z10–13 of the cell (exactly its tiles) | 7 s |
| 6 | Contours | From terrain of the cell **plus a 1-tile ring** (so lines meet the neighbour), output only the cell's tiles | 43 s |
| 7 | Manifest | Sizes, sha256, OSM date, format version (§6); upload; mark ready | <5 s |

Sizes of the example cell (format 1 = today's files): terrain 19 MB, base 6.1, paths 3.7, lowways 1.9, ways 1.6,
trails 1.6, routes 1.4, contours 1.1, trailnames 0.8, pois 0.6 → **38 MB unzipped, 28 MB zip**.
**Format 2** (proposed in map-data-size.md): terrain z10–12 WebP ≈ 1 MB, one vector `overlays.pmtiles` (paths, ways,
trails, routes, trail names, contours; tippecanoe) instead of the GeoJSON files, base without duplicate path lines →
**≈ 10 MB per cell**. Steps 3 and 6 then end in tiles too: tippecanoe runs on the buffered data and only the cell's
own z ≥ 10 tiles are kept. Contours are still built from the z13 AWS tiles.

Routing data is **not** in cells: BRouter `.rd5` (5° × 5°, ~200 MB) still comes from brouter.de, downloaded by the
phone (`SegmentDownloader`). An rd5 holds 25 separate 1° × 1° parts (5–13 MB each), so the phone can fetch only the
parts it needs by HTTP range (map-data-size.md §6); a cell touches 1–2 parts.

## 4. Seams: how neighbours join without gaps or duplicates

The rule: **build from the buffered extract, cut at the exact cell border at the very end, give every object one
owner.** Both neighbours then compute the same thing at the shared border. In **format 2** almost everything is
tiles at z ≥ 10, each tile owned by exactly one cell, so joining = copying tiles and there is nothing to clip; the
GeoJSON line rules below matter only for format 1 (the bridge) and for the cell's own POI points.

| Data | Problem at the border | Rule |
| --- | --- | --- |
| Vector tiles (base, contours, terrain) | none if tiles never overlap | Cell writes only its own z ≥ 10 tiles. Tile buffers come from the 5 km cut, so roads and areas run cleanly into the next tile. Disjoint tiles → no duplicates |
| Lines in GeoJSON (paths, ways, trails, lowways, routes) | A line crossing the border would be in both cells (drawn twice) or cut off | **Split each raw line at the border first** (insert the exact intersection point), **then** simplify/smooth each piece on its own (endpoints are kept by Douglas-Peucker and fixed for Chaikin). Keep only the pieces inside the cell. Both cells compute the same border point from the same raw segment → the halves meet exactly |
| Line attributes (`len`, `tier`, merged route lines) | Computed on half a line they would differ between cells | Compute attributes on the **whole** feature from the buffered extract (route relations are complete thanks to `-S types=route`), *then* split. Very long merged lines (> buffer) can still differ slightly – accepted, see open question Q7 |
| Line labels (trail names, route refs) | Each half may get its own label close to the border | MapLibre's collision usually drops one. Accepted for format 1; with overlays as vector tiles (format 2) this behaves like any tile border |
| Dashed / dotted lines (tracks, faint trails) | Dash pattern restarts at the cut | Barely visible, accepted |
| POIs (points) | A POI near the border must not appear twice | Owner by half-open rule (§2). Area POIs: representative point computed from the whole area, then owner rule. Bus-stop merge (40 m) is done on the buffered set, then owner rule on the merged point |
| Contours | Lines must meet | 1-tile terrain ring when building (§3 step 6) |

Different OSM dates in two neighbours (one refreshed, one not) can show a small step at the border until both are
refreshed. Accepted; refreshes of a used area happen together (§9).

## 5. Server: doorman + builder

> **Hosting decided (owner): Cloudflare Worker (doorman, D1 queue) + R2 (cells) + Google Cloud Run
> Jobs (builder) – see `docs/design/map-hosting.md`.** zo keeps `BUILDER_MODE=local` as the test machine. Queue,
> dedupe and priorities below are implemented as described, in D1.

Same Docker images everywhere (`docker compose`), switched by settings. On zo: code in `~/onpath` (git clone),
data in `~/onpath-data`. Public address through the owner's Cloudflare tunnel: **`maps.free-your-pictures.org`**
for now – in the app it is a **setting** (preset in dev builds), so a later move needs no app release.

| Setting | Values | Meaning |
| --- | --- | --- |
| `BUILDER_MODE` | `local` (zo, interim) | Builder container always running, waits on the queue |
| `STORAGE` | `local` (zo: `~/onpath-data/store`) | Files served by the doorman (through the tunnel) |
| `APP_KEYS` | list | Keys accepted from the app (against abuse of a public URL) |
| `MAX_BUILDERS` | 1 | Never more than one builder |

### Job queue and dedupe

One SQLite table on the doorman: `jobs(cell, format, state, priority, osm_date, requested_at, requests, attempts,
error)`.

| Situation when a cell is requested | What happens |
| --- | --- |
| Ready and fresh (OSM date < 35 days) | Answer `ready` at once, no job |
| Ready but old | Answer `ready` (old version usable now) **and** queue a refresh at low priority |
| Already queued or building | Join that job (`requests + 1`), no second job |
| Failed < 3 times | Queue again |
| Failed 3 times | Answer `failed` with a plain reason; owner sees it in the log; retried after the next code/source update |

Priority (high → low): the user's own point cell → close neighbours → route corridor → refresh. Inside one priority:
oldest request first. One cell at a time (zo has ~4 GB free RAM, a cell peaks at 2.3 GB).

## 6. Storage layout and manifest

```
store/
  cells/f1/10/543/361/                 f1 = format version 1
      2026-10-17/                      OSM date = version folder, immutable once written
          base.pmtiles terrain.pmtiles paths.geojson … manifest.json
      current.json                     {"version": "2026-10-17"}  – switched only after upload + verify
  overview/f1/…                        overview pack(s), same idea
  routing/  (not used now – rd5 from brouter.de)
```

Old version folders are deleted 7 days after `current.json` moved on (so a phone mid-download can finish).
Cells nobody requested for 12 months are deleted (storage is cheap; rebuilding is cheap too).

`manifest.json` of a cell:

```json
{
  "cell": "10-543-361",
  "format": 1,
  "bbox": [10.8984, 46.5589, 11.25, 46.8001],
  "osm_date": "2026-10-17",
  "built": "2026-10-18T03:12:44Z",
  "pipeline": "git:fb0cab3",
  "min_app": "0.8.0",
  "files": [
    {"name": "terrain.pmtiles", "size": 19034112, "sha256": "…", "url": "cells/f1/10/543/361/2026-10-17/terrain.pmtiles"},
    {"name": "base.pmtiles",    "size": 6396314,  "sha256": "…", "url": "…"},
    {"name": "paths.geojson",   "size": 3879731,  "sha256": "…", "url": "…"}
  ],
  "total_size": 39845888,
  "attribution": ["© OpenStreetMap contributors", "© OpenMapTiles", "Terrain: Mapzen / AWS Open Data"]
}
```

Format-2 cells also carry `"layers"`: per layer (`base`, `overlays`, `pois`, `addresses`, `terrain`, `contours`) the
schema it was built for and the version folder it was built in, plus `"reused_from"` after a partial rebuild
(map-hosting.md §7h "Partial rebuild"). The app ignores both; every file of a version still lies in its own folder.

`format` lets the file set change (map-data-size.md) without breaking old apps: the app sends the formats it
understands, the server builds/serves the newest of those. An old format is built only while app versions that need
it are still in use.

## 7. Overview map (shipped in the app)

Never a blank screen (R-01): the APK carries one small world overview – base z0–5 (Natural Earth: coast, water,
borders, country and city names) and a pre-rendered hill shade z0–7, no special case for any region (map-pipeline.md §9b). Up to zoom 9 the overview is over-zoomed; cells start at zoom 10.
From zoom 10 the overview goes on **underneath** the detailed layers (fills, lines, relief – no labels, no Natural Earth
urban areas), so the map is never empty beige outside the downloaded cells; an opaque cover in the background colour
over the installed cells / region package hides it there (no offset lakes, no doubled relief) – `map/Overview.kt`
(owner field test).
Size and exact zoom range: see map-data-size.md. Where a large part of the visible map (≥ 30 % of a 5 × 5 sample
grid, not just the centre) has no cell, the map shows a light persistent hint (z ≥ 10, Plan):
**"Overview only – set a point and the detailed map follows."**

## 8. API between app and doorman

Base `https://<server setting>/v1`. Every call carries `X-OnPath-Key: <app key>` and `X-OnPath-App: <version>`.
Wrong key → `401`. Too many requests → `429` with `Retry-After`. Later (payment) an `Authorization: Bearer <pass>`
header joins; the endpoints stay the same.

| Endpoint | Purpose |
| --- | --- |
| `POST /v1/cells/request` | Ask for cells (own point, neighbours, corridor, refresh). Returns status per cell |
| `GET /v1/cells/status?ids=10-543-361,10-544-361` | Progress per cell |
| `GET /v1/cells/10/543/361/manifest?format=1` | Current manifest (only when ready) |
| `GET /v1/files/<url from manifest>` | File download; supports HTTP `Range` (resume, R-02). Immutable → cacheable (Cloudflare); with S3 the manifest URLs point to the bucket directly |
| `GET /v1/health` | `ok` + queue length (Settings → Diagnostics) |

Request:

```json
POST /v1/cells/request
{"cells": ["10-543-361", "10-544-361"], "reason": "point", "formats": [1]}
```

`reason`: `point` (own cell, highest), `near` (neighbours), `corridor`, `refresh`.

Response (also the shape of `status`):

```json
{
  "cells": [
    {"id": "10-543-361", "state": "ready", "osm_date": "2026-10-17", "size": 28311552},
    {"id": "10-544-361", "state": "building", "step": "base", "progress": 0.4, "eta_s": 150},
    {"id": "10-545-361", "state": "queued", "position": 2, "eta_s": 520},
    {"id": "10-546-361", "state": "queued", "position": 3, "wait": "day", "retry_at": "2026-12-06T09:14:02.000Z"},
    {"id": "10-398-405", "state": "failed", "reason": "No map data exists for this area (open sea)"}
  ],
  "poll_s": 15
}
```

`wait` (only on a queued cell a limit holds – `hour`, `day`, `off`) and `retry_at`: map-hosting.md §7f „Why a queued
cell waits“; at `day` / `off` no `eta_s`.

**Polling:** every `poll_s` seconds (server decides; 15 s while something builds, 60 s when only queued) while the
app is in the foreground and the card is showing. In the background: no polling; on the next app start the app
asks again (requests are idempotent). Stop polling when all cells are `ready` or `failed`.

## 9. On the phone

### Trigger – when the map is fetched (owner)
Rule: **the map comes where you plan, look something up, ask for it or are** – a point you set, a search result, a
tap you confirm, the route, or your own position. Scrolling and zooming alone never download.

| # | Situation | What is requested | Decided |
|---|---|---|---|
| T1 | **Setting a point** (hold on map / hold on ring → Start here / Go here, POI → Go here) where no cell is on the phone | that cell (`point`) + close neighbours (`near`, Q1) | |
| T2 | **Search result** (search, or a place shared from Google Maps / geo: link) where there is no detailed map: the map flies there | that cell + close neighbours, at once (`CellWhy.SEARCHED`) | owner |
| T2b | **Short tap on the world map** where there is no detailed map | first a question "Load the map for this area? N regions · ≈ X MB" – **Load** / **Not now**; on Load that cell + close neighbours (`CellWhy.TAPPED`). Never a silent download from a tap; a tap where detail exists does nothing | owner |
| T3 | **App opened in Plan mode at a new place** – own GPS position has no cell on the phone (first start, holiday, travel) | own cell (`point`) + close neighbours | owner |
| T4 | **Route computed** | every missing corridor cell (within 10 km of the route either side for a hike, 20 km for a bike activity – `OfflineCorridor`, owner 2026-11-07; start and destination included – measured to the cell's border, F-OFF-02); cells the route crosses (≤ 1 km) are the card / loading window, the margin loads quietly (download chip) | owner (margin quiet: 0.13.4) |
| T4b | **Tour starts** on the planned route | the corridor cells (and routing parts) still missing – cancelled, failed, waiting – asked again, quiet (`CellTriggers.tourStarted`) | owner (0.13.4) |
| T5 | **Navigate / recording** and the own position moves towards the edge of the cells on the phone (e.g. a tour leaves the planned corridor) | the next cell ahead (`near`) | owner |
| T6 | **Refresh** – after every route computed in Plan, installed cells along it (10 km) are checked for a newer version (`CellTriggers.freshenAlong`, each at most hourly; `docs/design/map-updates-ux.md`) | new version (`refresh`) | – |
| – | Scrolling / zooming the map, looking at a POI, opening a saved tour that is fully covered | nothing | – |

**How it is shown (owner, `ui/MapLoad.kt`, `docs/design/map-updates-ux.md`):** when the user waits for the
map – T1, T2, T2b, T3, and T4 while the visible map has no detailed map (≥ 30 % of a 5 × 5 sample grid) – ONE modal
over the world map: "Preparing / Loading the map for your area", "N regions · about X MB" (sizes from the server when
known, else ≈ 9 MB per region), a bar with %, "About N minutes left", **Cancel** (hides it; the download goes on and
the plan sheet's card shows it). It closes by itself when every region it waits for is there – no "done" message.
On screen the cells are called **regions**, never "cells". T4 with detail in view, T5 and T6 stay quiet / in the
small card.

Notes:
- **Offline after planning (owner: "new route – even without signal"):** the corridor margin is what makes a change on
  the way work offline – a hut or a detour up to 10 km (hike) / 20 km (bike) beside the route has map and routing data. Field 0.13.3
  (emulator, A-019): Vellau → Leiteralm lies > 10 km from every border of 10-543-361, so one region loaded (correct);
  Gasthof Hochmuth appended in airplane mode is in the same region and routed offline, but the new leg came within
  ~7.5 km of the east border, T4 asked for 10-544-361 and the card said "No detailed map – loads when you're online"
  although the route had it. Since 0.13.4 margin cells never make that card. Typical size (map regions ≈ 10 MB, routing
  parts ≈ 10 MB, Monte Carlo over the Alps / Germany): a 10 km hike ≈ 4 regions + 2 parts ≈ 55 MB (p90 ≈ 60 MB); a
  50 km bike tour ≈ 6 regions + 2 parts ≈ 80 MB (p90 ≈ 115 MB). A 5 km margin would be ≈ 40 / 60 MB. No cap since 2026-11-29
  (Chriss 22:18 / 22:28, a1): a route from 300 MB of missing maps asks once („Karten für die Tour laden?“, `CellTriggers.routeAsk`),
  then loads all; Später = nothing now (T5 loads ahead on the tour). A multi-day trip is never asked (MD-11). A corridor is looked
  at up to 200 regions (`CORRIDOR_LIMIT`); a longer one is never "all there". Before a tour starts (route or followed track) the
  app looks whether map and ways of the whole margin are on the phone (`RouteOffline`); something missing → the one box
  (`StartBox`, with the straight parts), „Los geht's“ yellow with ⚠ goes anyway. What Plan's word top right
  knows of the line answers at once; unknown or over 2 s = the box too. A followed track's margin loads then, asked from 300 MB like a
  route. Never in a running tour, not in a build without a map key.
- T3/T5 are "own point" requests, so the same data rule applies as for T1 (own cell automatic, more asks with size on
  mobile data, Q2). A cell already on the phone or queued is never requested again.
- T3 runs once per app start / return to the app, only with a usable fix (accuracy ≤ ~500 m; a network fix is enough
  to pick the cell; the phone's first map: ≤ 2.5 km, Android's approximate position, Chriss 2026-11-29). The very first place (no detailed map on the phone) is always built and loaded, without „Detailkarte für hier?“, its window in front; Abbrechen hides the window, the loading goes on (Chriss 2026-11-29 22:10 / 22:28). No fix → nothing, and the overview map stays.
- The card says *why*: "Because you planned here" (T1/T4), "Because you are here" (T3/T5), "Because you searched
  here" (T2), "you asked for" (T2b).

### The card (persistent, in the plan sheet – no self-dismissing messages)

```
┌─────────────────────────────────────────────────────┐
│ Preparing map for this area – about 6 min           │
│ Because you planned here.                           │
│ ● Meran (your point)      ready – downloading 60 %  │
│ ◐ East of Meran           building                   │
│ ○ 2 more cells            waiting                    │
│ Route is a straight line until the map is ready.    │
└─────────────────────────────────────────────────────┘
```
Own cell first. Until routing data covers the route, the route is drawn as a straight line and marked (R-12); when
the rd5 and cell arrive the route **recalculates by itself** (no question needed – nothing the user decided changes).
The card stays until all cells are on the phone or the user closes it.

### Mobile data
Mobile data by default for everything (owner, `docs/design/map-updates-ux.md`); Settings → "Maps only on Wi-Fi" turns
it off (F-OFF-03).

### Download, verify, activate
1. Download each file to `cells/10-543-361/<osm_date>.part/` with Range resume (R-02).
2. Check size + sha256 of every file against the manifest. Free space checked before (R-11).
3. Rename `.part` → final folder, then add the cell to the local store (below). Only complete, verified cells are ever
   used. The previous version stays until the new one is active and the map loaded fine; then it is deleted (R-16,
   F-OFF-04).

### Joining cells into the local store – decided: B (PMTiles generations), see §19
Many cells as separate MapLibre sources would multiply the layers (too slow). Options considered:

| Option | How | For / against |
| --- | --- | --- |
| A. Merge tiles into one local tile store per layer (e.g. one MBTiles/SQLite file, MapLibre `mbtiles://`) | Cells are disjoint at z ≥ 10, so merging = insert tiles; removing a cell = delete its tiles | Clean, fast, one source per layer; needs MapLibre Native MBTiles support checked on Android, and **overlays as vector tiles** |
| B. Rewrite one PMTiles per layer when a cell is added | Simple reading | Rewrites large files on each add |
| C. Concatenate GeoJSON overlays per kind (format 1 only) | Works with today's files | Large in-memory GeoJSON, rebuild on each add; fine as a bridge |

**Decision:** B, written as a new store generation per change – robust offline, no second SQLite
library writing next to MapLibre's, testable on the JVM; reasons and measurements in §19.1. C is not needed (cells
ship in format 2 only, Q11).

### Refresh and storage
- Downloaded cells are kept. The app lists them (F-OFF-05: area, size, date, delete; total storage).
- **Refresh** along a computed route (T6): the app asks for the manifest; newer → download in the background
  (`refresh`), activate after verification. Old data keeps working.
- Server side: a refresh request of an old cell queues its rebuild, so used areas stay fresh and unused ones cost
  nothing.

## 10. Failure cases

| Case | What the user sees | What happens |
| --- | --- | --- |
| Offline when setting a point | Card: "No connection – the detailed map for this area will load when you are online." Overview + straight-line route | Request stored; sent on next connection |
| Server down / unreachable | Card: "Map server not reachable – trying again." (stays) | Retry with backoff (1, 2, 5, 10 min); diagnostics entry (INFO) |
| Build fails | Card line: "This area could not be prepared (reason). Planning still works with a straight line." | Server retries up to 3×; `Problems.warn` on the phone |
| Download breaks halfway | Card shows the % and "continues when connected" | Range resume; `.part` never used (R-02) |
| Checksum wrong | Card: "Download damaged – loading again." | Delete `.part`, retry once, then failed |
| Storage full | Card: "Not enough space (needs 85 MB). Delete old areas in Settings → Map data." | Nothing written (R-11) |
| New version broken | Nothing visible | Keep and roll back to the previous version (R-16) |
| Wrong / missing app key | Card: "Map server refused the request – update the app." | `Problems.error` |
| Builder stuck | Card keeps "building", ETA grows | Cloud Run stops the task at its timeout; the doorman cancels a late execution, the cell goes back to the queue (failed after the last attempt) |

## 11. Costs

See `docs/design/map-hosting.md` §3 (Cloudflare + Cloud Run).

## 13. Payment later (do not block it)

- **Region** = a named set of cells (e.g. "South Tyrol" = 18 cells). A **pass** gives downloads + updates for that
  region in one month. Downloaded maps keep working after the month.
- Free tier: overview map + a small home area (a few cells).
- Google Play Billing on the phone → pass token → `Authorization` header; doorman checks it per request. Cells,
  manifests and the API do not change.
- ODbL: we charge for the **service** (building, hosting, updates), not for the data; attribution stays.

## 16. Owner decisions ("all as recommended")

All questions below are decided as recommended (owner). Later owner decisions changed Q2 and Q5 (mobile data by
default, refresh along a route – `docs/design/map-updates-ux.md`) and Q4 (one world overview, §7).

| # | Question | Decision |
| --- | --- | --- |
| Q1 | Request all 8 neighbours or only close ones? | Only neighbours within ~5 km of the point (usually 0–3). Saves 20–30 min of building on zo; the corridor covers the rest |
| Q2 | Mobile data: own cell automatic, rest asks with size? | Yes |
| Q3 | Buffer for the osmium cut | 5 km (complete features at the edge); larger only if Q7 shows problems |
| Q4 | Overview in the APK: Alps only or Europe, how many MB? | Alps first; decide size with map-data-size.md |
| Q5 | Refresh: monthly for cells used in the last 6 months? | Yes, Wi-Fi only |
| Q6 | Delete server cells unused for 12 months? | Yes (rebuild takes minutes) |
| Q7 | Accept small differences of very long merged lines (route bands, trail-name tiers) at cell borders? | Yes for format 1; vector-tile overlays (map-data-size.md) remove most of it |
| Q8 | App key: one key compiled into the app is easy to extract. Enough for now? | Yes, plus rate limit per IP; real protection comes with the pass token |
| Q9 | Keep the current region zips (`south-tyrol`) working next to cells? | Yes until phase 2 is done, then drop them |
| Q10 | Routing: rd5 from brouter.de – fetch only the 1° parts (5–13 MB) by HTTP range, or whole 200 MB files? | 1° parts (map-data-size.md §6); own part automatic, others ask with size like neighbours |
| Q11 | Go straight to format 2 (≈ 10 MB/cell) for the first app release with cells, skipping GeoJSON cells? | Yes – phase 1 may test with format 1, but the app ships cells only in format 2 |

## 17. Phase 1 results on zo (measured 2026-10-20)

Built with `tools/cells/run.sh` (Docker `onpath-cell-builder`, `--memory 3g --cpus 3 --cpu-shares 512 --network host`),
format 1, source = Trentino extract of 2026-10-19, 5 km buffer.

| | Cell 10/543/361 (Meran) | Cell 10/544/361 (Bozen side) |
| --- | --- | --- |
| Wall time | **2 min 42 s** (region-style build before: 9 min) | 2 min 36 s |
| Biggest steps | base 63 s (peak 0.9 GB), contours 24 s, overlays 23 s, pois 19 s, renumber 10 s, terrain 9 s, cut 5 s | similar |
| Size (format 1) | 28 MB | 23 MB |

- **Cut memory:** `osmium extract -s smart` needs ~4 GB with today's node ids (~13e9) → over the 3 GB limit; the
  source is renumbered once first (`osmium renumber`, ~10 s, cached) → cut 5 s / 127 MB.
- **Seams (`tools/cells/seam_check.py`, border lon 11.25):** 0 lines crossing the border, 0 features in both cells,
  0 POIs in both cells, 0 pmtiles tiles (z ≥ 10) in both cells; line ends on the border pair up (paths 70/73, trails
  27/29, ways 44/46, routes 57/59 – the few unpaired ends are lines that end at the border in OSM or are merged
  differently); visual check of the lines across the border: they join.
- **zo impact:** load stayed low. Docker containers on the default bridge made the owner's Docbox mDNS daemon crash
  (systemd restarted the Docbox services) → `--network host` is the default.

## 18. Format 2 cells (measured 2026-10-20)

`tools/cells/build_cell.sh` builds **format 2 by default** (`FORMAT=2`, `FORMAT=1` still works; output under
`cells/f<FORMAT>/…`). File set and how each file is made: `tools/cells/README.md` "Format 1 and 2". In short:
trimmed base (Planetiler `--exclude_layers … --languages=de` + `trim_base.sh`), **one `overlays.pmtiles`**
(`extract_overlays.py --tiles --smooth` on the buffered cut → tippecanoe with `--clip <buffered bbox>` → only the
cell's own z ≥ 10 tiles), WebP terrain z10–12 (`build_terrain.py --cell`), contours from the AWS z12/z13 PNGs
(shared `TERRARIUM_CACHE`), `pois.geojson` (owner rule), **`addresses/10-X-Y.sqlite`** (`extract_addresses.py
--owner`: streets / places by the half-open owner rule; municipalities from whole boundaries – the cut also
completes `boundary` relations). Manifest `format: 2`; files in sub folders are listed with their path
(`addresses/10-543-361.sqlite`), `job_build.py` uploads them too.

**Decision: contours stay a separate `contours.pmtiles`** (not joined into overlays via `build_overlays.sh --extra`):
same file and style source as the region package, optional on its own (OptionalSources strips it), and joining
would not make the cell smaller. Routes' z9 tiles are dropped like every z < 10 tile (the overview's job, §7).

Built locally (laptop, Docker image with tippecanoe built from source, `--memory 3g --cpus 3`), Trentino extract of
2026-10-19, 5 km buffer, warm caches (Planetiler sources, part of the AWS tiles):

| | 10/543/361 f1 | 10/543/361 **f2** | 10/544/361 f1 | 10/544/361 **f2** |
| --- | --- | --- | --- | --- |
| Wall time | 165 s | **129 s** | 132 s | **137 s** |
| Peak RAM (one step) | 0.92 GB (base) | 0.74 GB (base) | 0.86 GB | 0.84 GB |
| base | 5.14 MB | 3.56 | 3.58 | 2.63 |
| overlays | 11.1 MB (6 GeoJSON) | 2.77 (`overlays.pmtiles`) | 7.95 | 2.25 |
| terrain | 10.79 | 1.02 | 10.79 | 1.01 |
| contours | 0.69 | 0.69 | 0.63 | 0.63 |
| pois | 0.63 | 0.63 | 0.26 | 0.26 |
| addresses | – | 0.63 | – | 0.30 |
| **Total** | **28.3 MB** | **9.3 MB** | **23.2 MB** | **7.1 MB** |

Format 2 steps (10/543/361): cut 3 s, base 51 s, base-trim 3 s, overlays 13 s + tippecanoe 8 s, pois 8 s,
addresses 8 s, terrain 24 s (partly AWS downloads), contours 9 s. A cell is ~3× smaller than format 1 and as fast.

**Seams (`seam_check.py`, border lon 11.25, format 2):** tiles held by both cells: 0 in base, terrain, contours and
overlays. Lines crossing the shared tile edge at z14 (west cell's tile vs east cell's tile): overlays paths 79/79
joined, trails 28/28, ways 49/49, routes 64/64, all with equal attributes; base transportation 24/24, waterway 15/15.
POIs in both cells 0; house numbers in both cells 0; 83 street names in both cells (streets crossing the border: one
row per cell, the app merges the same name within 2 km). Render of the overlay z14 tiles across the border: lines
meet. Contours (z13): 323 of 412 crossings within 3/4096 tile units, all 412 within 40 units – the same offset as at
any internal tile edge of one cell (339 of 449 within 3 units there): contour lines are traced per tile, not a seam
effect of cells. The format 1 check still passes unchanged (0 crossing lines, 0 duplicates).

Test region package in format 2 (`tools/build_region.sh --format 2`, bbox 10.70,46.30,11.60,46.85, OSM 2026-10-17):
base 21.1 MB, overlays 14.2, terrain 8.7, contours 4.1, pois 2.6, addresses 2.5 → **53 MB, zip 50 MB** (format 1, older build in
`onpath-build/out/`: ~125 MB without addresses). `build_region.sh` has one `--format` switch for every file.

The cloud builds and serves format 2 only (cloud builds of both cells: identical sizes and seam check, map-hosting.md
§7b). App download + store (joining cell tiles into one store, §9 "Joining cells"): §19.

## 19. App side: cell store, downloads, API for the UI

Code: `app/src/main/java/com/onpath/app/cells/`. No UI beyond a debug block (Settings → Diagnostics → "Map cells
(debug)": installed cells with version + size, Delete, cells in progress, "Request cell at map centre"). The triggers
(T1, T3–T6), the card, the overview hint and the Settings list are built on the API below.

### 19.1 Store decision: one PMTiles per layer, rewritten as a new generation (option B)

| | A. MBTiles (`mbtiles://`) | **B. PMTiles generations (chosen)** |
| --- | --- | --- |
| MapLibre 13.7.1 Android | `MBTilesFileSource` is in the native library (absolute paths only) – never used by us, untested on the phone | `pmtiles://file://` – every map of the app uses it today |
| New tiles visible | MapLibre keeps its own SQLite handle and caches tiles / TileJSON (bounds from the metadata table) → a style reload is needed anyway | new generation = new paths → a style reload shows them; no app restart (unlike replacing a file in place, which needs a restart because MapLibre keeps the PMTiles index per URL) |
| Crash safety | SQLite transaction | write `gNNNNNN.tmp`, verify every file, one atomic folder rename; the previous generation stays until the map loaded the new one |
| Concurrency | **our writes (Android's SQLite) and MapLibre's reads (its own bundled SQLite) on one file in one process** – two SQLite libraries in one process break each other's POSIX locks (sqlite.org/howtocorrupt.html §2.2) | MapLibre only reads finished, never-changing files |
| JVM tests | needs sqlite-jdbc + a writer anyway | pure Kotlin (`PmTiles.kt`), round trips + real cells tested |
| Cost | insert/delete only the cell's tiles | full rewrite per change: 2 real cells 0.4 s, 2 cells + the 53 MB region package 1 s on the laptop (phone ≈ 3–5×); cells change rarely |

Rewriting is cheap because a cell holds only its own z ≥ 10 tiles (§4, ~340 tiles per layer): joining = copying
tiles, no feature merging. The writer keeps tile bytes unchanged, stores identical tiles of one input once, writes
clustered archives with leaf directories when the root would exceed 16 KiB.

### 19.2 Layout and rules

```
<dataDir>/cells/store/g000007/   base.pmtiles overlays.pmtiles terrain.pmtiles contours.pmtiles pois.geojson pois.pmtiles store.json
<dataDir>/cells/download/10-543-361/2026-10-19.part/   downloading (Range resume, never read by the map)
<dataDir>/cells/download/10-543-361/2026-10-19/        complete, size + sha256 verified, waiting to be joined
<dataDir>/cells/requests.json   queue (survives restarts)      <dataDir>/cells/usage.json   last use per cell (T6)
<dataDir>/addresses/10-543-361.sqlite   the cell's addresses (AddressSearch already reads every file there)
```

- **Map folder** (`DataFiles.mapDir()`): the current generation when it holds ≥ 1 cell, else the data folder exactly as
  before. `StyleLoader` replaces `{DATA_DIR}` with it (style overrides still come from `<dataDir>/styles`), the
  missing-data check and the search index read it. Source ids stay `base`, `overlays`, `terrain`, `contours`, `pois` →
  the format-2 style works unchanged; `OptionalSources` still strips a missing optional file.
- **Ownership** decides where every tile / POI comes from: a tile at z ≥ 10 inside an installed cell, and a POI inside
  it (half-open rule §2), come only from that cell; everything else from the region package.
- **Region package + cells:** a **format-2** package in the data folder is joined as the bottom layer (fills areas
  without cells and z0–9); cells override it where both exist. A new import → `regionChanged()` → joined again.
  A **format-1** package is not joined (GeoJSON overlays, other terrain encoding – mixing would break the style):
  with the first cell the map shows cells only (+ overview). Without cells, both formats work as before.
- **POIs:** one merged `pois.geojson` per generation (same ownership rule, streamed) – read by the search index and
  the style's stand-in source. Chosen over one file per cell (would need a source per cell).
- **POI tiles** (`cells/PoiTiles.kt`, 2026-10-30): the map draws the POIs from `pois.pmtiles` (one MVT layer `pois`,
  z10–14, gzip, extent 8192, every property kept; a POI only from the zoom its kind is drawn: train z10, tier 1 z12,
  rest z14 – `PoiTilesStyleTest` keeps it in step with `make_style.py` POI_TIERS). Why: as one GeoJSON source
  MapLibre's geojson-vt held every POI with its properties in every tile it cut, ~5.5 KB per POI – 0.8 GB native heap
  for 145 k POIs (19 cells); from tiles only the tiles on screen (largest tile 18 KB). The **app** builds them while
  writing a generation (kept cells' tiles copied from the previous generation, added cells / region package encoded
  from their `pois.geojson`, joined by tile ownership like the other layers) – no cell format or schema change, every
  installed cell gets them. A store written by an older app is rewritten once at start (`needsPoiTiles`, not during a
  tour). Without `pois.pmtiles` (data folder only, a failed build – reported, `poiTilesFailed` in `store.json`, not
  retried at every start) the style's metadata `onpath:fallback-sources` makes `OptionalSources` swap in the GeoJSON
  source. Phone (Pixel 8, 19 cells + packages, Plan, cold start 60 s): PSS 1.49 → 0.45 GB, native heap 1.21 → 0.10 GB;
  the one-time rewrite took 21 s (294 MB).
- **Generations:** number = highest folder + 1; current = highest complete one with a readable `store.json`
  (`.tmp` / `.bad` / `.del` / unreadable folders are ignored and cleaned). After the map loaded a generation
  (`confirmLoaded`), older ones are deleted – each first renamed to `gNNNNNN.del` (atomic), so a reader that listed it a
  moment before finds it gone (skipped quietly, a trace), never half deleted; a folder that is there without a
  readable `store.json` stays an ERROR. If MapLibre fails to load it, `rollback` sets it aside and the previous
  becomes current (R-16) – its newly added cells must then be loaded again.
- **Reading is cheap and never waits** (`current()` / `DataFiles.mapDir()`, also on the main thread): not synchronized
  with a write in progress; the generations are kept in memory per store folder for the process – each call lists the
  folder names only, a new name's `store.json` is read once (the worker does it in `publish`, before `generation`
  changes). `apply` and `rollback` start a fresh count (a rolled-back number is used again). Field 2026-11-07 (Galaxy
  S10, 0.17.3): the map read on the main thread while the clean-up deleted g000013 → false "unreadable" ERROR + red
  notice (`CellStoreTest.generationDeletedWhileReadingRaisesNoError`).
- **Space (R-11):** before a download: free ≥ 2 × cell size + 32 MB; before writing a generation: free ≥ sum of its
  inputs + 32 MB. Otherwise nothing is written and the cell shows "Not enough space (needs N MB) …".
- The region package's files exist twice while cells are installed (data folder + store) – accepted, region packages
  are phased out (Q9).

### 19.3 Download flow (per cell, one worker coroutine)

request (`POST /v1/cells/request`, once per app run, grouped by reason) → poll `GET /v1/cells/status` every `poll_s`
**only while the app is in the foreground** (no WorkManager – not a dependency; the queue continues on the next start)
→ `ready` and allowed by the data rule → `GET …/manifest?format=2` (checks cell id, format 2, `min_app`) → each file
to `<name>.part` with `Range` resume → size + sha256 (wrong → deleted, one retry, then failed) → folder renamed from
`.part` → joined into a new generation → addresses moved → download folder deleted → `generation` changes → the app
reloads the style. A complete download found at start (crash before joining) is joined then.
HttpURLConnection like AppUpdater; headers `X-OnPath-Key`, `X-OnPath-App`.

**A new version downloads only what changed** (owner 2026-11-17; before, every schema bump loaded 9–23 MB per area
again). The store keeps no cell files – a cell's tiles and POIs live only inside the generation – so "reuse" has two
forms, both by the manifest's name + sha256 against the installed version's (`store.json` keeps per cell `sha`: the
sha256 of every file it was installed from, and `content`: a hash of the cell's own tiles per layer / of its POIs, taken
from the verified download):
- **tile layers and `pois.geojson`** with the installed sha256 are **not downloaded and not written to the download
  folder**; the folder's manifest is then `manifest.reuse.json` instead of `manifest.json` (`{"from": "<installed
  version>", "files": [...], "manifest": "<manifest text>"}` – one file, written synced before the folder rename; an
  app that does not know it finds no manifest, deletes the folder and loads the area again) and the join copies the
  cell's tiles / POIs of those layers from the current generation, like a kept cell's (`CellStore.Reuse`, `apply`).
  Before a layer counts, the cell's part of the current generation is read and hashed and must equal `content`
  (`CellStore.reusable`; real cell 23 MB: 55 ms on the PC) – a damaged store file is reported and downloaded;
- **`addresses/<cell>.sqlite` and `suggest.bin`** lie beside the store: copied into the download folder, the copy's
  size + sha256 checked (`MapCells.copyInstalled`); changed on the phone → reported and downloaded.

Nothing installed, a cell installed before the hashes were kept (no `sha` in `store.json`), or a changed file →
downloaded as before. The switch stays one generation rename: `apply` refuses a download whose note does not fit the
installed cell (other version, other file, cell deleted) and any download in which a tile layer / the POIs of its
manifest is neither a file nor left to the installed version (`ReuseException`, nothing written – a layer never goes
missing silently); the worker then deletes that download, reports it and asks for the area again, in full (as the
update it was, else as a refresh; an area that is not installed is dropped – the next point / route there asks).
Known cost (follow-up, not built): the POI check reads the generation's whole `pois.geojson` once per generation
(kept in memory per generation + file size / time, `poiHashesOf`) – with many areas tens of MB of JSON per refresh
batch; a per-cell POI index or the POI tiles' hash would avoid it. The size shown and the progress count only what
is downloaded; the trace says "Download finished: … (reused 6 files, 22.2 MB)". Storage: less than before (the reused
layers are never on disk twice outside the generations).

**Mobile data rule** (§9, Q2/Q5): unmetered network (`NET_CAPABILITY_NOT_METERED`) → always; refresh → Wi-Fi only;
`wifiOnly` setting → Wi-Fi only; else a cell requested with `ownPoint` loads at once, others wait as
`WaitingForWifi(bytes)` until Wi-Fi or `approveMobile(cells)`.

**Failures** (§10) → state + Problems: no network → `Offline` ("No connection – … will load when you are online.",
INFO), retried on network change or after 60 s; server down / 5xx / 429 → `Offline("Map server not reachable – trying
again.")`, backoff 1, 2, 5, 10 min (or `Retry-After`); 401 → `Failed(retryable = false)` "Map server refused the
request – update the app." (ERROR); build failed → `Failed("This area could not be prepared (reason). Planning still
works with a straight line.")` and dropped from the queue (the next trigger asks again); damaged twice / storage full /
store error → `Failed`.

### 19.4 API for the UI agent (`MapCells`, one instance: `AppCells.get(context)`, also `vm.cells`)

| Call / state | Use |
| --- | --- |
| `cellFor(p)`, `cellsAround(p, radiusM = 5000)` (own first), `cellsFor(s, w, n, e)`, `cellsAlong(line, corridorM = 10 000)` | cells for a point, box, route corridor (`CellId`: `id` "10-543-361", `bbox`, `center`) |
| `missing(cells)` | of these, not installed and not queued – what a trigger requests |
| `hasDetailedMap(p)` | installed cell or region package covers p → "Overview only" hint when false |
| `request(cells, CellReason.POINT/NEAR/CORRIDOR/REFRESH, ownPoint = reason == POINT)` → added cells | T1/T3: `request(listOf(own), POINT)` + `request(near, NEAR)`; T4: `CORRIDOR`; T5: `NEAR` with `ownPoint = true`; T6: `REFRESH` |
| `states: StateFlow<Map<CellId, CellState>>`, `state(c)` | `None`, `Requested`, `Queued(position, etaS)`, `Building(step, progress, etaS)`, `WaitingForWifi(bytes)`, `Downloading(done, total)` (`percent`), `Installing`, `Ready(version)`, `Offline(message)`, `Failed(message, retryable)`; `CellState.label()` gives a short line |
| `waitingForMobileApproval()` → (cell, bytes) · `approveMobile(cells)` | the card's "3 more cells, 85 MB – download now or on Wi-Fi?" |
| `wifiOnly` (var) | Settings "Wi-Fi only" (F-OFF-03) – not stored yet, the UI keeps it in AppSettings |
| `installed: StateFlow<List<InstalledCell>>` (id, version, built, `bytes` per file, `totalBytes`, installedAt) · `delete(cells)` | Settings list (F-OFF-05) |
| `cancel(cells)` | user closed the card / does not want them |
| `markUsed(cells)` | mark cells when planning / navigating |
| `generation: StateFlow<Int>` · `mapDir()` | the VM reloads the style when the map folder changed (done) |
| `setForeground(on)`, `networkChanged()` | done by MapHost / AndroidNetworkStatus |

Card text per §9 ("Because you planned here" / "Because you are here") is the UI's: the reason is the trigger's.

### 19.5 Tests (JVM)

`PmTilesTest` (spec tile ids, directory round trip, leaf directories, merge filter / override / dedupe, mixed tile
types refused, truncated file), `CellIdTest` (Meran values, half-open rule, neighbours, corridor), `CellStoreTest`
(add / neighbour / replace / delete / last delete, damaged input keeps the old generation, crash leftovers, low storage,
region join + re-join, format-1 not joined, rollback, search index on a generation), `CellDownloadTest` against a tiny
socket-based fake doorman (request / status / manifest, 401, offline, Range resume, sha256 damage, request → poll →
download → join, mobile-data rule, Wi-Fi only, offline → online, server failure, refresh, restart resume, delete),
`CellReuseTest` (a new version: only the changed file is fetched, a damaged file on the phone is fetched, nothing
installed / no hashes → everything, interrupted → goes on, never a mix of two versions, a download whose kept files no
longer fit → dropped and loaded in full), `CellStoreReuseTest` (the store's side).
The optional env-var tests on real cells (`RealCellsTest`, `StoreWriteCostTest`, 2026-11-19) are removed: they never ran
in CI; the join and the reuse are in `CellStoreTest` / `CellStoreReuseTest` / `CellReuseTest`, the write-time table of §19.9 stays as measured.

### 19.6 To check on the phone

1. Settings → Diagnostics → "Request cell at map centre" (map centred on Meran) → states → map shows the cell
   without restart; no seam at lon 11.25 after the second cell (Bozen side).
2. With the format-2 South Tyrol package installed: cell area and package area join; POI tap and search find POIs,
   peaks, trail names and addresses inside the cell.
3. Style reload while navigating (T5 later): location puck and app layers come back, camera untouched.
4. Speed of a generation write with ~9 cells (+ package) on the Pixel; mobile data vs Wi-Fi detection; resume after
   switching off Wi-Fi mid-download; app killed mid-join → joined at next start.


### 19.7 Triggers, card, hint, Settings

- **Triggers** (`cells/CellTriggers.kt`, pure, on the `CellSource` interface that `MapCells` implements; called by
  `AppViewModel`): T1 every new point value in a plan edit (hold → Start here / Go here, stops, moved points; more than 3
  new points at once = a loaded route → T4 only) → own cell `POINT` + neighbours within 5 km `NEAR`; T3 first fix ≤ 500 m
  after start / return in Plan; T4 every computed route → corridor 10 km hike / 20 km bike `CORRIDOR` (+ `markUsed`; cells within
  `ROUTE_M` = 1 km of the line in `CellJob.cells` = the card, the rest `CellJob.margin` = quiet, tagged for the download
  chip); T4b tour start on the plan (`startNavigation` → `tourStarted`) → the corridor's missing cells again + the routing
  parts (`RoutingTiles.forLine`), quiet; T5 on tour every
  300 m → cells within 5 km of the position without detailed map, `NEAR` + own-point rule, each cell at most every
  30 min, no card; T6 after a computed route `freshenAlong` → `REFRESH`, no card. A cell counts as covered when an
  installed cell or the region package covers its centre (no cells inside the region package are fetched).
- **Card** (`ui/CellCard.kt`, `CellCards.build` pure): in the plan sheet under the route note; one line in the MINI
  sheet (an open mobile-data question stays visible). Closed only by the user: OK (ready / not available), Not now
  (failed), × while loading (downloads go on). Several triggers join one open card; a finished card is replaced.
  Cells still loading from the last run show on the card at start.
- **Mobile data:** `AppSettings.mapsWifiOnly` (persisted) → `MapCells.wifiOnly`. "Yes" → `approveMobile` for the card's
  waiting cells; "Only on Wi-Fi" → the question goes, the card says how many areas wait for Wi-Fi.
- **Overview hint** (Plan, z ≥ 10, map centre without detailed map; checked off the main thread per ~1 km / generation).
- **Settings → Offline maps** (`ui/OfflineMapsSection.kt`): areas named by `RouteNamer.label` on the offline index
  (else coordinates), size, map date, Delete with in-page confirmation, total, Wi-Fi only switch, "Update maps now"
  (`REFRESH` for all installed areas). Debug block stays in Diagnostics.
- **No app key** (release builds today): `MapCells.downloadsAvailable = false` → nothing is requested; the card says
  "Map downloads not available in this build" once per app run; Settings says so too.

### 19.8 Routing data comes with the map (owner: "it's all the map for my area")

The user never sees "routing data" as a separate thing. BRouter's data loads as **1° × 1° parts** of the 5° rd5 files
(~5–19 MB each instead of ~200 MB; `Rd5PartStore`, map-data-size.md §6) by `RoutingDataLoader`, triggered with the map:
- every region job (`showCellJob` → `RoutingTiles.forCells`: the parts under the regions), a point set / the position /
  a search (`forPoints`, 2 km), a computed route and a tour start on it (`forLine`, corridor 10 km hike / 20 km bike, never in the modal);
- **one modal**: "Loading the map for your area · 4 regions · about 40 MB" with one % by bytes over regions + parts,
  one Cancel for both; only parts missing: "Loading the map for your area · about 10 MB" (sizes from the server's
  index before loading). No "routing data", no "+ routing data", no routing-only title;
- plan notice while a part under a planned point is missing: "The map for this area is still loading – the route is
  shown as a straight line until then."; offline: "The map for this area loads when you're online – the route is shown
  as a straight line until then.";
- **Settings → Offline maps**: a region's size includes its routing parts (a part under several regions counts once, for
  the first in the list – approximate); **Delete** removes the parts no other installed region needs (parts loaded for a
  point or a route outside every region stay; not during a tour). "Clear all" removes the parts under all regions;
- "Download routing data" is only in Settings → Diagnostics (parts at the map centre).

### 19.9 The cost of a generation (measured 2026-11-07) and how to lower it

Every generation rewrites the whole store. Field (owner's Galaxy S10, 0.17.3, planning, no tour): 5 generations in
13 min – 314 MB 11.5 s, 471 MB 19.8 s, 472 MB 19.9 s, 493 MB 20.8 s, 495 MB 19.4 s (≈ 40 ms per MB, linear). Two of
them (g13, g15) only added one **region package** that was ready on the server when the cells' join started – downloaded
0.5 s after it, then a full rewrite of its own. During a tour nothing is written (`holdUpdates`: joined once after it).

`StoreWriteCostTest` (measured with this optional test, removed 2026-11-19, see git history before 6e22a1ce9; `ONPATH_STORE_BENCH=1`; synthetic cells of real size, ~10 MB each in the store), laptop
(NVMe, warm page cache – the S10 is ≈ 20× slower):

| Store | +1 cell | | Store | +1 cell |
| --- | --- | --- | --- | --- |
| 1 cell, 10 MB | 136 ms | | 16 cells, 161 MB | 393 ms |
| 4 cells, 40 MB | 169 ms | | 32 cells, 321 MB | 623 ms |
| 8 cells, 80 MB | 252 ms | | 44 cells, 441 MB | 1 087 ms |

- Linear in the store size (≈ 2.2 ms/MB + 0.1 s), so a session that adds cells one at a time costs O(N²).
- Same 4 cells at 44: one generation 1.3 s, one by one 4.0 s (3×). Removing 4: 0.9 s. Rewrite with nothing new: 1.0 s.
- Where it goes (48 cells): the tile layers 424 MB copied in ~0.5 s (`transferTo`, ~850 MB/s); **`pois.geojson` 47 MB
  in 0.42 s** (every POI parsed, ownership-checked and written again) – ~40 % of the time for ~10 % of the bytes;
  `pois.pmtiles` 11 MB 43 ms; encoding the POI tiles of one added cell 43 ms; `verify` ~0.

Options (S10 estimates scaled from the field and the laptop ratios):

| Option | Saves | Cost / risk | Verdict |
| --- | --- | --- | --- |
| **Ready packages join the cells' generation** (`joinIfDue`: a package ready on the server, or not asked yet – one status call, ≤ 5 s – is waited for) | the field session: 5 → 3 generations, 91 → 52 s, 2.2 → 1.3 GB written | small; capped by `MAX_BATCH_MS` | **built** (`CellDownloadTest.readyPackagesJoinTheCellsGeneration`) |
| Batch joins (10 s quiet / 60 s max) | corridor cells already come in one generation (g12: +14) | – | exists since §19.3 |
| Copy the kept cells' POIs as raw bytes: `pois.geojson` grouped by owner cell, `store.json` keeps each cell's byte range, kept ranges `transferTo`, only added cells parsed | ~30–40 % of every generation (S10 ≈ 6–8 s of 20 s) | medium-small: `GeoJsonMerge` writer + ranges; readers (search index, style fallback) unchanged | **next** |
| Hard-link files a change does not touch (package-only join: terrain, contours, POIs; `Files.createLink`, copy when the volume refuses) | package / region-only joins ~30 % | small; `/storage/emulated` (FUSE) may refuse links → only a fallback path | maybe, after the POI copy |
| Base + delta archive per layer (new cells in a small second source, compacted when it grows) | a join writes ~10 MB instead of 500 | large: 2× sources and layers in the style (the S10 is already janky), a replaced cell is drawn twice | only if the field still shows many generations after the two above |
| One PMTiles per cell, a MapLibre source per cell | no rewrite | 46 cells × 5 layers = 230 sources, each with its style layers – far too many layers (§9) | no |
| Downloads go on while a generation is written (second coroutine) | cells finishing during the 20 s write join together next | medium: the worker is single-threaded by design (§19.3) | no – batching covers it |

## 20. Region packages: the region view at z7–9 (owner)

Without packages, below z10 only the world overview in the APK shows (z0–5 Natural Earth, magnified: coast, borders, city names
– no roads, forests, routes). A **region package** brings what a region view needs where the user has cells.

| Item | Decision |
| --- | --- |
| Id | the z7 tile: `7-66-42` (Düsseldorf / Ruhr; Bonn lies just south in `7-66-43`) – same API, queue, manifest, R2 paths as a cell (`cells/f2/7/66/42/<version>/`) |
| Size | ~200 × 200 km (8 × 8 cells); measured 3.2 / 3.3 MB; Germany ≈ 32 MB |
| Owns | the map tiles z7–9 under it (cells own z10+, the overview z0–6) |
| Files | `base.pmtiles` (OpenMapTiles z7–9, the cells' layer trim, landcover farmland dropped – ≈ 23 % of z8–9), `overlays.pmtiles` (layer `routes`: hiking / cycle routes of national and international networks, net ≥ 3 incl. EuroVelo; no regional / local / node networks), `hillshade.pmtiles` (the overview's pre-rendered relief for z7–9, every tile written) |
| Version / schema | `<osm_date>-s<N>`, N = `cells.py PACKAGE_SCHEMA` (1) – its own schema; the doorman compares it with `PACKAGE_SCHEMA` (wrangler vars), never with `CELL_SCHEMA`; cells and `CELL_SCHEMA` are unchanged |
| Build | `build_cell.sh 7 X Y` → `tools/cells/build_package.sh`: cut z7 tile + 10 km from the Geofabrik leaves (up to 20 for a package, `job_build.py`), Planetiler `--minzoom 7 --maxzoom 9`, tile-join farmland filter, `package_routes.py` + tippecanoe, `build_hillshade.py --keep-flat`. Measured on donald: 208 s / 138 s with cached sources (15 / 11 extracts) |
| Who asks | the app, quietly (`MapCells.ensurePackages`, reason `refresh` = background priority on the server): the packages under every installed or asked-for cell, plus the package across an edge a cell lies on; at start, with every request and after every join. Never in the card, the modal or Settings; dropped when no cell needs it any more; removed with the last cell under it; asked again after 30 days (newer version?) |
| Doorman | accepts z7 ids (map-hosting.md §7i); never queues a package by itself |

**On the map** (`map/Overview.kt`, `tools/make_style.py region_view`): with packages installed the detailed base /
relief layers start at z7 (instead of z10); outside the packages they find no tiles. The overview's fills and lines
lie at the bottom, and the packages' relief (`region-relief`, opaque tiles: shade composited onto the background, same
look as the overview's relief – its z7 equals the overview's z7) is drawn over them: inside a package the overview is
hidden and the relief is there, without a second cover polygon. Overview labels from z7 carry
`["!", ["within", <packages' boxes>]]` – checked on the Pixel 8 (MapLibre Native 13.x): no doubled town names. The
long-distance route lines (`routes-<kind>-major-low`) start at z7. The hill-shading switch in Settings does not hide
`region-relief` (it is also the cover).

Known: where the neighbouring package is not on the phone, the region view ends at a straight edge at z7–9 (the
overview goes on outside it) – a cell on a package edge asks for the neighbour too, so this shows only further away.
In the dense cycle network of NRW the long-distance (pink) lines are many at z7.
