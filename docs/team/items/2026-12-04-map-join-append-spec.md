# Map store: append instead of rewrite – build spec (captain, 2026-12-04)

Owner 2026-12-04 18:47 UTC: steps 1 and 2 of `2026-12-04-map-join-plan.md` ship together (0.18.19 waits for it); he
tests it himself. This is the build order for step 2. Facts about MapLibre are in the plan §3 (v13.7.1 source):
header cached per URL string, everything else read by offsets from that header, file opened by path per request.

## 0. The one rule
**A byte that a committed generation refers to never changes.** Tile data and directories are only appended; the only
bytes ever rewritten are the 127 header bytes, and both the old and the new header are valid entry points. Everything
below follows from this rule. Today's full rewrite stays in the code as the reference, the fallback and the compaction.

## 1. Layout (store layout 2)
```
store/
  data-000007/  base.pmtiles overlays.pmtiles terrain.pmtiles contours.pmtiles hillshade.pmtiles pois.pmtiles   (append-only)
  g000009/      store.json  pois.geojson                                                                      (immutable, as today)
```
- `store.json` (generation): `"layout": 2`, `"data": "data-000007"`, and per tile archive `{ "length": committed
  length, "header": 127 bytes hex }`; cells as today plus each cell's byte range in `pois.geojson`.
- A generation's tile archives are addressed as `<store>/g000009/../data-000007/<name>` – a distinct URL string per
  generation for the same file (MapLibre reads the new header), no links needed (the store is on emulated storage).
  `Generation` gets `fun file(name): File`; nobody builds `File(gen.dir, "base.pmtiles")` any more (23 `mapDir()` uses,
  16 `.dir` uses to go through). `StyleLoader` gets the two folders.
- Never canonicalize these paths, never compare them as strings to find "the same file".

## 2. Appending one archive (`PmTiles.append`)
Input: the file, its committed length L and header H (from `store.json`, not from the file), a predicate for the old
entries, the added inputs (as `merge` takes them).
1. If the file is longer than max(L, the length of the generation MapLibre has loaded – `inUse`): cut it to that.
2. New directory = old entries the predicate keeps ∪ the added inputs' kept tiles (later inputs win, identical tiles
   of one input stored once, as today).
3. Append: the new tiles' bytes (coalesced `transferTo`), then leaves, root, metadata. `fsync`.
4. Return the new header: `dataOffset` fixed (the first byte after the reserved head, 4096), `dataLength` = start of
   the new leaves − `dataOffset`, root / leaf / metadata offsets = where they were appended, `clustered = false`,
   counts and zooms / bounds as `merge` computes them. **The header is not written here.**
The predicate reproduces today's ownership exactly: an old tile stays when a kept cell owns it, or – no cell owned it
before – when the region rule still gives it to the region under the new cell set. The oracle test (§6 T1) is the
definition: after any sequence of joins, tile id → bytes equals what the full rewrite produces.
`reuse` (a new cell version with the same file): the old entries of that cell stay – nothing is copied.
`PmTiles.verify` gets a variant that takes the header as an argument.

## 3. The join (`CellStore.apply`, append path)
1. Append every archive (§2); POI tiles of the added cells are encoded on a second thread meanwhile.
2. `pois.geojson`: written new into `gN.tmp/`, grouped by cell; kept cells' ranges copied as raw bytes from the
   previous generation's file, only added cells parsed. (Previous generation without ranges: parsed once, as today.)
3. `gN.tmp/store.json` (temp + fsync), rename `gN.tmp` → `gN`, sync the folders. **This rename is the commit**, as today.
4. Write the 127-byte headers in place, `fsync` each.
5. `changed()`, addresses / suggest files, prune – as today.
Free space needed: the added inputs + the new `pois.geojson` + margin (not the whole store).

## 4. Start-up, rollback, prune
- **Redo** (before anything reads the store, and inside `rollback`): for the current generation, every archive whose
  first 127 bytes differ from `store.json` gets them written again + `fsync`.
- A generation is readable only if every archive is at least as long as its recorded length; else it is skipped and
  reported, like an unreadable `store.json` today (the one before is then current, and redo gives it its headers).
- `rollback(n)`: as today, then redo for the generation that is current now. Its bytes are all still there.
- `prune`: a `g` folder goes as today; a `data-` folder goes when no remaining generation names it.

## 5. Full rewrite = compaction and fallback
Today's code path, writing a **new** `data-NNNNNN/` (never over a file a generation refers to). Taken when:
- the store has layout 1 (first join after the update – one last slow join), or no archive yet;
- the region package files changed, tile type / compression differ, or the POI tiles' `VERSION` changed;
- dead bytes (file length − bytes the directory refers to − head) exceed 30 % of the archives **and** there is room;
- the developer switch "Karte immer neu schreiben" is on;
- **anything in the append path throws**: reported with `Problems.error`, the appended tail is cut, the join is done
  again as a full rewrite in the same call. A join never fails because the append path did.
No room for a due compaction: keep appending, try again at the next join.

## 6. Tests first (JVM, `core`)
- **T1 oracle**: seeded random sequences (add, add package, replace by a new version, reuse, remove, region present /
  absent, duplicate tiles) run on an append store and on a rewrite store: after every step every layer's tile id →
  bytes map, the POI feature set and `store.json`'s cells are equal. Also after a forced compaction.
- **T2 crash at every step**: cut after the append of k of n archives; after `store.json` before the rename; after the
  rename before / between the headers. Reopen: the current generation is the right one, every tile reads correctly,
  the next join works.
- **T3 old view stays valid**: a reader that took its header before a join (what MapLibre does) reads the same bytes
  for every tile after one and after three more joins.
- **T4 rollback**, **T5 layout 1 → 2**, **T6 space** (a join needs room for the added cells only), **T7 fallback**
  (an injected exception in the append → the join succeeds as a rewrite, tail cut).
- `StoreWriteCostTest`-style numbers in the report: +1 and +7 cells at 100 / 500 / 900 MB, append vs rewrite.

## 7. On the phones (donald)
- Pixel 7: 20 joins with `am force-stop` at a random moment in half of them; after each restart the map shows, every
  installed area draws, the next join works. No app restart needed after a normal join (MapLibre shows the new areas).
- Trace per join: mode (append / rewrite + why), bytes appended, dead bytes, each piece's time.
- Before / after on the Pixel 7 and the S10 with the same areas; the S10 only on the owner's word.
- Then the owner's real tour.

## 8. Not in this build
POI tiles from the server; per-cell POI files; moving the store off emulated storage.

## 9. Amendments after reading the code (builder + captain, 2026-12-04 18:53 UTC) – these win over §1–§5
1. **Freed tiles come from the region.** When a tile is owned by the region now and was not before (a cell removed, the
   last package removed → z7–9 of the region back), the region package is one more appended input with
   `keep` = "the region owns it now and did not before". The same for the POI tiles. T1 covers removing a cell and the
   last package.
2. **Reuse:** the predicate for the old entries is, per layer, "owned by a kept cell ∪ by a reuse cell of this layer"
   (a reuse cell is in the added set, not the kept set).
3. **`dataOffset`** is taken from the committed header H (no fixed 4096, no reserved head): the compaction stays
   today's `merge`, byte for byte. The old directories at the front become a few KB of dead bytes. `dataLength` reaches
   up to the start of the newly appended directories.
4. **Commit and visibility.** The rename `gN.tmp` → `gN` stays the commit; the headers are written after it. Until
   every header is written and synced, the new generation is **hidden in the process** (a volatile "generation P still
   hidden", per store folder like the generation cache – `DataFiles` makes a new `CellStore` per call): `generations()`
   and `current()` filter it out, so `mapDir()` keeps showing the old generation and MapLibre never reads an old header
   under the new URL. A crash in between is done by the start-up redo. If writing the headers fails, `gN` is set aside
   as in `rollback`, and the old generation's headers are written back. Headers of a generation that is not valid
   never stay on disk. T2 has the case "`mapDir()` between rename and headers shows the old generation".
5. **Numbers only go up**, for `g` and `data-` folders: a high-water mark in a small file in the store, written
   atomically. A number is never given twice (MapLibre caches the header per URL string for the process). Test: after
   `rollback` the next join gets a new number.
6. **Cutting a tail** (§2.1): never below the largest committed length that any generation on disk, or `inUse`, names
   for that `data-` folder.
7. **`Generation.file(name)` everywhere** a tile archive of the store is read: `StyleLoader.load` / `fallback`
   (each `.pmtiles` replaced on its own; `pois.geojson` stays in the `g` folder), `DataFiles.mapDir` and its check
   list, `TerrainHeights`, `PoiTilesJoin`, `CellStore.reusable` / `downloadProblem` / `apply`, `Diagnostics`.
   `SearchAreas` reads only `pois.geojson` (stays in the `g` folder).
8. **No cells = no region.** `apply` joins the region package only while at least one cell is installed, so the
   region rule (for the old entries and for the freed-tiles input of 9.1) treats "no cells at all" as "the region
   owns nothing". The archive-level oracle (`PmTilesAppendTest`) models it so; `CellStore` takes it over.
9. **Root directory beyond the first 16 KiB – a deliberate departure from the PMTiles v3 spec.** After the first append
   the root (and the leaves, the metadata) lie at the end of the file, not within the first 16 KiB. MapLibre Native
   13.7.1 reads the root by `root_dir_offset` / `root_dir_bytes` from the header (plan §3), so it does not mind. Own
   readers checked (2026-12-04): `PmTiles.Reader` / `entries()` / `verify` and `PmTilesAppend.View` / `verify` walk
   from `header.rootOffset` (PmTiles.kt:111, PmTilesAppend.kt:88); `Diagnostics.pmtilesHeader` reads only the 127
   header bytes; `OverviewTowns` (:54) reads the bundled overview, never the store. `ROOT_LIMIT` (PmTiles.kt:25) only
   bounds the root's size when writing (`buildDirectories`), it assumes no position. The Python tools
   (`tools/*.py`, `tools/cells/`) build server archives and never read the phone's store. A store archive copied off
   the phone needs a reader that follows the header (the protomaps JS / Python readers do).
10. **A file shorter than `cutTo`** (shorter than a length a generation or the map still uses): `append` throws before
    writing anything; the caller falls back to the full rewrite (§5). Tested (`aFileShorterThanALengthInUseThrows`).
    T3's reader also reads the way MapLibre does: the header kept once, every directory and tile read by
    (offset, length), the file opened by path for each read (`readLikeMapLibre`).
11. **cutTo and every decision what is cut or deleted, or which number is given, count all generations on disk
    (listed), never only the visible ones.** (Captain 2026-12-04.) A start-up redo that fails for good: the
    generation it could not finish (newer than the visible current one) is lost – `apply` sets it aside and that
    join is a full rewrite into a NEW data folder (`rewrite: redo not done`), so no byte of the shared data folder
    changes; `rollback` goes back to the newest generation on disk whose headers can be put back and sets aside every
    newer one; a rewrite whose current layout-2 generation cannot get its headers back writes nothing (plain error).
    Tests: `aRedoThatFailsForGoodMakesTheNextJoinARewriteIntoANewDataFolder`,
    `aCrashInThatRewriteLeavesThePreviousGenerationReadable`, `rollbackNeverReturnsToAnUnredoableGeneration`,
    `aHiddenGenerationsBytesAreNeverCut`.
12. **A build without the layout-2 code must never meet a layout-2 store** (captain 2026-12-04, after the S10 run:
    a main build would find no map files in `g…` and leave the `data-` folder – 1.1 GB – orphaned). Owner 2026-12-04
    21:05 UTC: 0.18.19 ships without the append. Before the switch may ever be turned on for the owner there must be an
    answer to downgrades (e.g. a downgrade guard: an older app refuses or rewrites a layout-2 store, or the last
    layout-2-aware release writes layout 1 back first) – no go without it. Until then a phone that ran with the switch on
    is brought back to layout 1 with this branch's build (switch off + one join) before a main build is installed.
