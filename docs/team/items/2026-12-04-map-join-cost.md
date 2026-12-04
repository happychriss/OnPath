# Map JOIN cost: why a join rewrites the whole store, and how to make it cheaper (cloud, analysis only)

Asked by the captain on 2026-12-04 after the S10 field test (18:52: 7 small areas loaded in 17 s, then the JOIN wrote
g000008, 750 MB in 37.8 s). Read on `main` at `8f8617a`: `core/…/cells/CellStore.kt`, `PmTiles.kt`, `PoiTilesJoin.kt`,
`GeoJsonMerge.kt`, `app/…/cells/MapLoadService.kt`, `docs/design/map-cells.md` §4, §9, §19 (incl. §19.9, which already
measured the cost on 2026-11-07), plus donald's per-generation measurements of today (§2). No code changed, nothing
run by me. Numbers marked *estimate* are
inferred from the code and §19.9, not measured.

## 1. What a JOIN writes today, and why (10 lines)

1. `CellStore.apply` writes a whole new folder `store/gNNNNNN.tmp`, verifies it, renames it to `gNNNNNN` (R-16: the old
   generation stays untouched and current until the rename; MapLibre loaded the new one → old one pruned, else `rollback`).
2. Per layer in `LAYERS` (base, overlays, terrain, contours, hillshade) one new PMTiles: `PmTiles.merge` takes the
   region package's tiles outside all cells, **every kept cell's tiles from the previous generation**, the added cells' tiles.
3. Tile bytes are copied unchanged (`transferTo`), **one `transferTo` call per unique tile** (no coalescing of adjacent tiles).
4. `pois.geojson`: `GeoJsonMerge` parses **every POI of every kept cell** (Gson tree), checks ownership and writes it again.
5. `pois.pmtiles`: kept cells' tiles copied, added cells' GeoJSON encoded as MVT (`PoiTilesJoin`).
6. Each file is `fsync`ed, then `PmTiles.verify` reads its directories back; `store.json` atomically, then dir syncs.
7. So the bytes written ≈ the whole store, whatever the change: 7 small cells + 0.75 GB kept = 0.75 GB written, ~50 ms/MB
   on the S10 (today 4–21 MB/s on the S10, 14–26 MB/s on the Pixel 7, §2).
8. Why B and not in-place: MapLibre keeps a PMTiles index per URL (a changed file in place needs an app restart) and
   reads only finished, never-changing files; a store with in-place inserts would mean two SQLite libraries on one file (§19.1).
9. Batching (10 s quiet / 60 s max, `joinIfDue` for packages) already folds a burst into one generation; nothing is written
   during a tour (`holdUpdates`). So the remaining cost is per join: O(store size), and O(N²) over a session.
10. After the rename the app reloads the whole style (`styleGate`) and, 5 s later, the search index (`search.prepare`).

## 2. Measured on the phones (donald, 2026-12-04) and where the time probably goes

| Phone | Generation: cells added / total, store size, time |
| --- | --- |
| Galaxy S10 | g1 +3/3 44 MB 10.9 s · g2 +3/6 102 MB 13.8 s · g3 +45/51 594 MB 95.0 s · g4 +2/53 628 MB 47.2 s · g5 +5/58 643 MB 64.5 s · g6 +4/62 678 MB 35.5 s · g7 +1/63 691 MB 32.9 s · g8 +7/70 750 MB 37.8 s · g9 +12/82 887 MB 51.3 s (4–21 MB/s) |
| Pixel 7 | g3 +13/18 233 MB 16.7 s · g4 +12/30 375 MB 18.5 s · g5 +16/46 511 MB 20.6 s · g6 +11/57 618 MB 23.3 s (14–26 MB/s) |

S10 g9 (887 MB) by file: base 406.6 MB (46 %), overlays 280.7 MB (32 %), terrain 137.4 MB (15 %), pois.geojson 68.0 MB
(8 %), pois.pmtiles 28.0 MB (3 %), contours 9.3 MB (1 %), hillshade 0.35 MB, store.json 0.12 MB.

Read from it:
- 4–26 MB/s is far below what the phones' storage writes sequentially (hundreds of MB/s). The joins are **not bound by the
  bytes**; they are bound by CPU and per-call overhead – which is what (d) and (e) below attack.
- The time also grows with the **number of added cells** (S10 g3 +45 cells: 95 s; g7 +1 cell at a larger store: 33 s):
  each added cell's POIs are parsed and **encoded as POI tiles** (`POI_COST` 9 per byte) and its files read from the
  download folder. A fixed part (~30 s at 700 MB on the S10) is the store size, the rest the added cells.
- The S10 is 2–4× slower per MB than the Pixel 7, not 20× as the laptop comparison in §19.9 suggested.

From the code and §19.9's laptop split:

The trace line has only the total. From the code and §19.9's laptop split:

| Piece | Share on the laptop (§19.9, 48 cells) | On the S10 (*estimate*) |
| --- | --- | --- |
| Tile layers, ~424 MB copied | ~45 % | I/O plus ~10⁵ single-tile `transferTo` calls (75 cells × 5 layers × 341 tiles), each a syscall on f2fs/FUSE; at 20–60 µs per call that alone is 2–6 s |
| `pois.geojson` parsed + rewritten, ~47 MB | ~40 % for ~10 % of the bytes | JSON parse on the phone CPU: likely the largest single piece |
| `pois.pmtiles` copy + encode of the added cells | ~5 % | small |
| fsync, verify, store.json | ~0 | small |

The raw I/O of 0.75 GB read + 0.75 GB written is a few seconds on the S10's UFS storage; the rest is CPU and syscalls.
That is the point: most of the cost is **not** the bytes, it is how they are copied.

## 3. Ways compared

Columns: effort; risk for R-16 ("old map stays until the new one is complete"); effect on MapLibre (sources, reload).

| Way | How | Effort | R-16 risk | MapLibre | Gain for the S10 case |
| --- | --- | --- | --- | --- | --- |
| **(a) Base + small delta file per layer** | New cells go into `base-delta.pmtiles` etc.; compacted into the base by a full rewrite when the delta grows (or at idle) | **Large**: every style layer of base / overlays / contours / pois exists twice (source ids are fixed in the style, ~156 layers → +~120); app code that names layers (`routes-hike`, `poi-*`, `ActivityLayers`, POI tap) must handle both; a **replaced or deleted** cell would be drawn twice → those still need a full rewrite | none if the delta also goes through generations (combine with (b): base hard-linked, delta written) | +5–6 sources, ~2× layers: more draw work on the S10, which is already janky (§19.9 verdict "only if the field still shows many generations") | a join writes ~10–50 MB instead of 750 MB; compaction still costs the full 38 s, only less often |
| **(b) Hard-link unchanged files** | `Files.createLink` from the previous generation for every file the change does not touch, copy when the volume refuses | **Small** (one check per file: are its inputs only "previous generation, same ownership"?) | none: old and new generation share an inode, neither is ever written again | none: paths still change per generation, the style reload works as today | **≈ 0 for a join that adds cells** – see 3a. Helps only joins that leave a whole layer alone: package-only joins (terrain, contours, pois), a refresh whose new versions reuse terrain / contours / POIs (§19.3), hillshade (0.35 MB) in every cell join. Unknown whether the S10 (Android 12) allows `link()` under `Android/data` – needs a probe |
| **(c) MBTiles / SQLite, insert instead of rewrite** | One SQLite per layer, MapLibre `mbtiles://` | **Large**: new writer, all readers (search, POI tap, verify, reuse hashes, planner export?) | **high**: inserting into the file MapLibre reads means two SQLite libraries in one process on one file (sqlite.org howtocorrupt §2.2); to keep R-16 you must copy the file first – which is today's cost again | `MBTilesFileSource` untested on our phones; MapLibre caches TileJSON / bounds → still a reload | in theory ~10 MB per join, in practice either unsafe or no gain. **No** (as decided in §19.1) |
| **(d) Coalesce the tile copies** | In `PmTiles.merge`, merge consecutive `copies` from the same input whose source ranges touch into one `transferTo`. Kept cells' tiles are contiguous in the old file (Hilbert order: a z10 cell's descendants form one range per zoom), so ~10⁵ calls become a few thousand | **Very small**, pure Kotlin; output file byte-identical → a JVM test compares old vs new writer | none | none | *estimate* 2–6 s of 38 s; must be measured |
| **(e) Copy kept POIs as raw bytes** (§19.9 "next", not built) | `pois.geojson` grouped by owner cell, `store.json` keeps each cell's byte range, kept ranges copied with `transferTo`, only added cells parsed | **Medium-small**: `GeoJsonMerge` writer + ranges; readers unchanged | none | none | §19.9: 30–40 % of every join (*estimate* 11–15 s of 38 s) |
| **(f) POIs out of the generation** | Per-cell `pois/<cell>.geojson` beside the store, like `addresses/` and `suggest/` today; the merged GeoJSON only built when `pois.pmtiles` failed (style fallback) | Medium: search index + fallback path change | same pattern as addresses (installed after the generation is live) – accepted today, but a weaker R-16 than (e) | none | same as (e) plus the write; (e) is safer for the same gain |
| **(g) One file per cell behind one source** | MapLibre reads all cells through one URL via a custom protocol handler; a join then writes only the new cell + a small index | **Large / not available today**: MapLibre Native's plugin API with protocol handlers ships only in separate `…-with-plugin-api` artifacts (seen 2026.11.x, unverified on Android 13.7.1); an OkHttp-interceptor workaround meets MapLibre's offline request pause | strong (cell files immutable) | one source per layer as today | the real end state (no rewrite at all), but a research task, not a step |

### 3a. The captain's question: does (b) alone bring much because terrain, contours and POIs rarely change?

**No, for joins that add areas – which are all the field joins above.** Every format-2 cell ships its own
`terrain.pmtiles` (WebP z10–12), `contours.pmtiles` and `pois.geojson` (§18: per cell base 21 MB, overlays 14, terrain
8.7, contours 4.1, pois 2.6). A cell owns its z ≥ 10 tiles in every layer (§4), so adding one cell adds tiles to every
layer file and POIs to both POI files: no layer file of the new generation equals the old one, and none can be linked.
In `apply` this shows directly: each layer's inputs include `File(d.dir, n)` of every added download. The only file a
cell join leaves alone is `hillshade.pmtiles` (packages only), 0.35 MB of 887.

Where (b) does bring something:
- **package-only joins** (base, overlays, hillshade change; terrain, contours, POIs stay = 15 + 1 + 11 % of g9);
- **refresh to a new cell version** that reuses terrain / contours / POIs by sha256 (§19.3): the new generation's terrain
  etc. are then tile-for-tile the old ones – linkable if `apply` detects "same inputs, same ownership" (or: all reused);
- **removing** cells does change every file too (their tiles leave), so no gain there.

Conclusion: (b) is cheap and safe, but it does not touch the S10 joins we saw. It only becomes the big lever combined
with (a): base file linked, small delta written.

## 4. Other things noticed

- **No timing split in the trace.** `apply` logs only "N MB written in T ms". Without per-piece times (each layer, POI
  merge, POI tiles, verify, fsync) we guess where the S10 spends its 38 s. This is the gap to close first.
- **`reusable` reads the whole `pois.geojson`** of the generation to hash one cell's POIs (§19.3 "known cost"); (e)'s
  byte ranges would make that a range read too.
- **Style reload + search index after every join** (`AppViewModel` ~1816, ~1855): on the S10 the reload itself can stall
  the map; worth one trace line with its duration next to the join's.
- **Join vs "Los geht's"** (backlog donald item): a 38 s join is a long window for that race; a cheaper join shrinks it but
  does not fix it.
- **Space**: `need` counts old + new inputs; a 750 MB store needs ~1.5 GB free for every join. (a)/(g) would also lower that.

## 5. Recommendation

Smallest safe first step (one small change, no R-16 risk, no MapLibre change, JVM-testable):

1. **Measure**: in `CellStore.apply`, time each piece (each layer, POI merge, POI tiles, verify + fsync) and the number of
   copy calls, and write them into the existing "Generation g… written" trace. Same for the style reload duration.
2. **In the same step, (d) coalesce adjacent copies** in `PmTiles.merge` – a test proves the written file is byte-identical
   to today's.

Then, by what the S10 trace shows:
3. **(e) POIs as raw byte ranges** (already §19.9's "next"): the biggest expected gain, still no R-16 or MapLibre risk.
4. **(b) hard links** only as a cheap extra for package/region-only joins, after a `link()` probe on the S10 and Pixel 7.
5. **(a) base + delta** only if, after 1–3, the field still shows joins far above ~10 s; (g) as a research item for later.
   **(c)** stays rejected.

Expected after 1–3 (*estimate*): the S10 g8 join from ~38 s to ~15–20 s; joins with many new cells (g3) gain less from
(d)/(e) because encoding their POI tiles stays. It stays O(store size). Only (a) or (g) make a
join independent of the store size.
