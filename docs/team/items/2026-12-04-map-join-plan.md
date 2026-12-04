# Map JOIN: the plan (captain, 2026-12-04 evening)

Owner 2026-12-04 18:38 UTC: think it through properly, he wants it in 0.18.19 or in 0.18.20 right after, and tests it
himself. Builds on `2026-12-04-map-join-cost.md` (cloud analysis) and donald's phone numbers. Read by the captain:
`CellStore.apply` (:235–385), `PmTiles.merge` (:150–232), `GeoJsonMerge`, `PoiTilesJoin`, and MapLibre Native
`android-v13.7.1` `platform/default/src/mln/storage/pmtiles_file_source.cpp` + `local_file_source.cpp` /
`local_file_request.cpp`. Numbers marked *estimate* are not measured.

## 0. Status (measured on the S10, updated 2026-12-04 late evening)
- **Step 1 works:** joining +1 area took **51 s before → 12–16 s now with the screen on**, **27 s with the phone locked**
  (Android then runs the app on the slow efficiency cores; the code takes the fast path in both cases).
- **Step 2 (append) measured 23–27 s** – no better than step 1, so it is **not in 0.18.19** (owner's decision). Its
  branch keeps maturing; it goes in only when the numbers beat step 1 and the crash tests of step 2 pass.

## 1. What the phones say
T ≈ a · store MB + b · added cells. S10: a ≈ 45 ms/MB, b ≈ 1.5 s/cell (g7 +1 cell at 691 MB: 33 s; g3 +45 cells at
594 MB: 95 s). Pixel 7: a ≈ 20 ms/MB, b ≈ 0.6–0.9 s/cell. The flash itself would do a plain 750 MB copy in roughly
5–9 s (S10) / 2–3 s (Pixel 7) (*estimate*): 4–7× of the time is not I/O.

## 2. Where it goes in the code (facts)
- One thread does everything, one piece after the other (`apply`: `for (n in LAYERS)`, then POIs, then POI tiles).
- Tile layers: one `transferTo` per tile (`PmTiles.merge` :223–226) – ~85 000 calls for 82 cells; the store is on
  `/sdcard/Android/data/…` (`DataFiles.kt:20`), i.e. behind Android's storage layer, where every small call costs.
- `pois.geojson`: every POI of every kept cell is parsed into a Gson tree and written again (`GeoJsonMerge.merge`);
  the laptop needs as long for these 10 % of the bytes as for all tile layers (§19.9).
- Added cells: each cell's POIs are encoded as vector tiles on the phone (`PoiTiles.build`, `POI_COST` 9) = the
  per-cell part b.
- Hard links (way b) are out: emulated external storage has no `link()`; and in app-private storage SELinux forbids it
  for apps (*from Android's rules, not probed on the phones*).

## 3. What MapLibre allows (facts, v13.7.1 source)
- The PMTiles header (bytes 0–126) is read once per **URL string** and cached for the process, never dropped
  (`header_cache`, :228, :243–295).
- Directories are fetched by `(offset, length)` taken from that header – the root too (`root_dir_offset`, :126); they
  need not sit in the first 16 KiB. Cache key `url|offset|length`, 100 entries, re-fetched by the same offsets (:473–528).
- Tiles: `tile_data_offset + entry.offset` (:603). The file is opened by path for every request, no descriptor is kept
  (`local_file_request.cpp:17–33`).
- Consequence: **a file that is only ever appended to stays valid for every header ever read from it.** A new
  generation needs a new URL string, not a new file: `…/store/g000009/../data-000007/base.pmtiles` is one.

## 4. Plan
### Step 0 – measure (built: `feat/join-measure`, traces only)
Per piece: each layer, pois.geojson, POI tiles, finish. On the Pixel 7 and the S10. Decides the order below with numbers.

### Step 1 – the same files, written faster (0.18.19, measured: see §0)
1. **Coalesce the tile copies** (way d): adjacent tiles of one input in one `transferTo`. Kept cells are contiguous per
   zoom in the previous generation, so ~85 000 calls become a few hundred. Output **byte-identical** (JVM test compares
   old writer vs new writer over add / replace / remove / package cases).
2. **POIs beside the tiles**: the POI work (GeoJSON merge + POI tiles) runs on a second thread while the tile layers
   are copied; wall time = the longer of the two, not the sum. Same files, byte-identical. Progress stays one number
   (`tell` made thread-safe).
3. Nothing else changes: generations, verify, fsync, rename, MapLibre – R-16 as today.
*Estimate* S10, 750 MB +7 cells: 38 s → 12–18 s. Proof: step 0's trace before / after on both phones.
**Measured** (S10, +1 area): 51 s → 12–16 s screen on, 27 s locked (§0).

### Step 2 – append instead of rewrite (measured 23–27 s on the S10: not in 0.18.19, owner; branch matures on)
Today every join is a full rewrite. New: a join that only adds areas **appends** to the current files:
- `store/data-NNNNNN/{base,overlays,terrain,contours,hillshade,pois}.pmtiles` are append-only. A join appends the new
  cells' tiles and a complete new directory (root + leaves + metadata, a few 100 KB), fsyncs, then writes
  `gNNNNNN/store.json` (per file: committed length + the 127 header bytes; temp + fsync + rename = the commit, as
  today), then the 127-byte headers in place.
- Start-up redo: a header that differs from the current generation's `store.json` is written again; bytes beyond the
  committed length (a join cut by a crash) are cut off. Rollback = the previous generation's headers written back.
- The map URL goes through the generation folder (`g…/../data-…/x.pmtiles`), so MapLibre reads the new header; the old
  URL keeps working from its cached header until the style reloads – old bytes never change.
- Replaced / removed cells leave dead bytes. Dead > ~30 % (or a format change, or anything unexpected): **full rewrite
  into a new `data-` folder with today's code** – today's behaviour is the fallback and the compaction.
- POIs: per-cell `pois/<cell>-<version>.geojson` listed in `store.json` instead of one merged file (search reads the
  list; the merged file is only built for the GeoJSON style fallback). No parse of kept cells at all.
- Gain: a join costs what the **new areas** cost, whatever the store size (*estimate* S10 +7 cells: 3–8 s; the rest is
  encoding the new cells' POI tiles), and it needs free space for the new areas only – today a 900 MB store needs
  900 MB free for every join.
- Risk: the map file is written in place for the first time (append + 127 bytes). Needs: crash tests at every step
  (cut after append, after store.json, after 2 of 5 headers), a device test that kills the app mid-join, a real tour
  (VISION), and a switch back to "always rewrite" in developer tools for the first release.

### Later, only if the numbers ask for it
- POI tiles built on the server and shipped with the cell (removes b, the per-cell encode on the phone).
- Not planned: base + delta sources (doubles ~120 style layers), MBTiles, one source per cell, a loopback tile server.

## 5. Open, not checked
- Whether Android 12 on the S10 serves `Android/data/<own package>` through FUSE or directly; step 0's numbers after
  step 1 show it (bulk copy far below 100 MB/s = the storage layer).
- How many tiles the region package inputs add to the per-tile loop.
