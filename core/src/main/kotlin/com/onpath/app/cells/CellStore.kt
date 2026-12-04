package com.onpath.app.cells

import com.onpath.app.data.AtomicFiles
import com.onpath.strings.*
import com.onpath.app.debug.Problems
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The local cell store (docs/design/map-cells.md §19): all installed cells – plus a format-2 region package, if one is
 * in the data folder – joined into ONE set of map files that MapLibre draws with the unchanged format-2 style:
 *
 * ```
 * <dataDir>/cells/store/g000007/   base.pmtiles overlays.pmtiles terrain.pmtiles contours.pmtiles pois.geojson pois.pmtiles store.json
 * <dataDir>/cells/download/10-543-361/2026-10-19.part/   while downloading (never used)
 * <dataDir>/cells/download/10-543-361/2026-10-19/        complete + verified, waiting to be joined
 * <dataDir>/addresses/10-543-361.sqlite                  the cell's addresses (search reads every file there)
 * <dataDir>/suggest/10-543-361.bin                       the cell's suggest file (schema 9 cells; tour suggestions)
 * ```
 *
 * Every change (add, replace, delete a cell, new region package) writes a new **generation** `gNNNNNN.tmp`, checks
 * every written file, then renames the folder to `gNNNNNN` – one atomic step. The highest complete generation is the
 * current one; a crash at any point leaves the previous generation untouched (R-16). New generation = new file paths,
 * so MapLibre (which keeps a PMTiles index per URL) sees the change after a style reload, without an app restart.
 * The previous generation is deleted once the map loaded the new one ([confirmLoaded]), or rolled back to
 * ([rollback]) when it does not load.
 *
 * A cell's own files are not kept: its tiles and POIs live only inside the generation. A new version of an installed
 * cell therefore reuses unchanged files in two ways ([reusable], [Reuse]): a tile layer / the POIs whose manifest
 * sha256 is the installed version's are left out of the download and copied from the current generation when the new
 * version is joined – after the cell's part of it was checked against the hash kept at install
 * ([InstalledCell.content]); the address and suggest files lie beside the store and are copied into the download
 * ([installedFile], sha256 checked by the caller).
 *
 * Ownership decides where every tile / POI comes from: a tile at zoom ≥ 10 inside an installed cell, and a POI inside
 * it (half-open rule), come only from that cell; everything else from the region package. So cells override the
 * region package where both exist, and the region package fills the rest (and z0–9).
 * Region packages (z7 tiles, [CellId.isPackage], map-cells.md §20) are joined the same way: a package owns the tiles
 * z7–9 under it (base, overlays "routes", hillshade). With any package installed, the region package's tiles below z10
 * are left out – the map then draws z7–9 from the detailed sources (map/Overview.kt), and a region package outside the
 * packages would double the overview there.
 * Not thread-safe by itself: [MapCells] calls it from one worker; methods are synchronized as a guard.
 * Only the one instance of AppCells' MapCells writes ([apply], [confirmLoaded], [rollback], [cleanTemp], [redoAtStart]);
 * every other instance (DataFiles, SearchAreas – one per call) only reads, never a header: @Synchronized per instance suffices.
 */
class CellStore(
    /** The data folder (/sdcard/Android/data/com.onpath.app/files/onpath). */
    val dataDir: File,
    /**
     * Developer switch "append map areas" (owner 2026-12-04: off by default, only in the developer tools): a join appends
     * to the store instead of rewriting it ([apply]). Off: today's rewrite; a store written with it on is still read.
     */
    private val append: () -> Boolean = { false },
    /** Free bytes on the data folder's volume (replaced in tests; last, so `CellStore(dir) { free }` stays this). */
    internal val freeSpace: (File) -> Long = { it.usableSpace },
) {
    /** Tests only: runs after the generation folders were listed and before they are read (a clean-up racing a reader). */
    var afterList: ((List<String>) -> Unit)? = null
    /** Tests only: runs first thing after a generation was committed (a failure there must not fail the join). */
    var afterCommitTest: (() -> Unit)? = null
    /** Tests only: the tile layers' copy run ([PmTiles.merge] maxRun); 0 = the old writer, one call per tile. */
    var tileRun: Long = PmTiles.WRITTEN_STEP
    /** Tests only: false = the old POI merge, every kept POI parsed into a tree ([GeoJsonMerge.merge] fast). */
    var fastPois: Boolean = true
    /** Percent of unused bytes in the archives above which a join writes the store anew (spec §5: 30; tests raise it). */
    var compactAt: Int = 30
    val root = File(dataDir, "cells")
    internal val poiJoin = PoiTilesJoin(dataDir)
    val storeDir = File(root, "store")
    val downloadDir = File(root, "download")
    val addressesDir = File(dataDir, "addresses")
    /** The cells' suggest files (`suggest.bin` of a schema-9 cell, docs/design/tour-suggestions.md §4a), one per cell. */
    val suggestDir = File(dataDir, "suggest")

    data class InstalledCell(
        val id: CellId,
        val version: String,
        val built: String?,
        val format: Int,
        /** Bytes this cell holds in each store file ("base.pmtiles" → n). */
        val bytes: Map<String, Long>,
        val addressBytes: Long,
        val installedAt: Long,
        /** Profile hash of the cell's router classes (manifest "wayclass"); null = unknown (older store, no classes). */
        val wayclass: String? = null,
        /** sha256 of every file of the version it was installed from (manifest name → hex); empty = installed before they were kept. */
        val sha: Map<String, String> = emptyMap(),
        /**
         * Hash of the cell's own part of each tile layer and of the POIs ([tileHash], [poiHashes]), taken from the
         * verified download ("base.pmtiles" → hex): what a later version checks the store against before it reuses it.
         */
        val content: Map<String, String> = emptyMap(),
    ) {
        val totalBytes: Long get() = bytes.values.sum() + addressBytes
    }

    data class Generation(
        val number: Int,
        val dir: File,
        val cells: List<InstalledCell>,
        /** Region package files merged in (name → "size:mtime"), empty when none. */
        val region: Map<String, String>,
        val files: Map<String, Long>,
        val createdAt: Long,
        /** Building [PoiTiles.FILE] failed for this generation (no retry at start, [needsPoiTiles]). */
        val poiTilesFailed: Boolean = false,
        /** [PoiTiles.VERSION] of its [PoiTiles.FILE] (1 = written before the version was kept). */
        val poiTilesVersion: Int = PoiTiles.VERSION,
        /** Layout 2 (the tile archives in an append-only `data-` folder, StoreLayout); null = layout 1 (in [dir]). */
        val record: StoreLayout.Record? = null,
    ) {
        val cellIds: Set<CellId> get() = cells.map { it.id }.toSet()
        fun cell(id: CellId) = cells.firstOrNull { it.id == id }

        /**
         * A file of this generation: a tile archive through the generation's folder into its `data-` folder
         * (`g000009/../data-000007/base.pmtiles`, never canonicalised – MapLibre keeps a header per path), anything
         * else – and every file of a layout-1 generation – in [dir].
         */
        fun file(name: String): File = record?.takeIf { name in it.archives }?.let { StoreLayout.fileOf(dir, it.data, name) } ?: File(dir, name)
    }

    /**
     * Files of a new version that were not downloaded because the installed version [from] has the same ones
     * (name + sha256): tile layers and the POIs ([names]), taken from the current generation when it is joined.
     * Kept with the download's manifest in [MANIFEST_REUSE].
     */
    data class Reuse(val from: String, val names: Set<String>)

    /** A complete, verified download waiting to be joined; [reuse] = what it leaves to the installed version. */
    data class Download(val manifest: CellManifest, val dir: File, val reuse: Reuse? = null)

    open class StoreException(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * The downloads of [cells] cannot be joined as they are: they leave files to an installed version that is not
     * there (any more) as they need it, or a map layer of their manifest is neither in the folder nor left to the
     * installed version. Nothing was written; they must be loaded again in full.
     */
    class ReuseException(val cells: Set<CellId>, message: String) : StoreException(message)

    /** Generation the loaded map style uses (set via [confirmLoaded]); never deleted. */
    @Volatile var inUse: Int? = null
        private set

    // ------------------------------------------------------------------------------------------- reading

    /**
     * The current generation, null when none (no cells ever installed). Never throws, never waits for a write in
     * progress (not synchronized: the map asks on the main thread while [apply] may run for 20 s). Cheap: one folder
     * listing; each generation's store.json is read once per process ([generations]).
     */
    fun current(): Generation? = generations().lastOrNull()

    /**
     * Folder the map, POI tap and search read from: the current generation when it holds at least one cell, else null
     * (then the data folder is used).
     */
    fun mapDir(): File? = current()?.takeIf { g -> g.cells.any { !it.id.isPackage } }?.dir

    fun installed(): List<InstalledCell> = current()?.cells.orEmpty()

    /**
     * The data folder exists and can be listed. False while the shared storage is not ready (right after a phone
     * restart): then the store only looks empty – nothing may be written or deleted ([apply] refuses).
     */
    fun readable(): Boolean = dataDir.isDirectory && dataDir.list() != null

    /**
     * Complete generations, oldest first; unreadable ones are skipped (and reported). Only `gNNNNNN` folders: a `.tmp`
     * may be half written by [apply] right now, a `.bad` was set aside, a `.del` is being deleted ([prune]).
     * [GEN] (with the suffixes) is only for numbering.
     *
     * Kept in memory per store folder for the whole process ([cache]): a complete generation never changes after its
     * rename, so only the folder names are listed each time (a generation removed by anyone is noticed at once) and
     * only a new name is read. A number comes back only after [rollback] – which, like [apply], starts a new [epochs]
     * count, so nothing read before is reused.
     */
    internal fun generations(): List<Generation> = visible(listed())

    /** Every complete, readable generation on disk, also a hidden one (see [generations]). */
    internal fun listed(): List<Generation> {
        val key = storeDir.absolutePath
        val epoch = epochs.computeIfAbsent(key) { AtomicInteger() }
        val e0 = epoch.get()
        val names = storeDir.list().orEmpty().filter { GEN.matchEntire(it)?.groupValues?.get(2)?.isEmpty() == true }.sorted()
        val snap = cache[key]?.takeIf { it.epoch == e0 }
        if (snap != null && snap.names == names) return snap.gens
        afterList?.invoke(names)
        val byName = LinkedHashMap<String, Generation?>()
        for (n in names) byName[n] = if (snap != null && snap.byName.containsKey(n)) snap.byName[n] else read(File(storeDir, n))
        val fresh = Snapshot(e0, names, byName.values.filterNotNull(), byName)
        if (epoch.get() == e0) cache[key] = fresh // changed meanwhile: the next call lists and reads again
        return fresh.gens
    }

    /**
     * [gens] without a generation still hidden by a join (§9.4: committed, headers not all written) – and, until this
     * process's start-up redo ran ([redoAtStart], on the worker), without a newest layout-2 generation whose headers on
     * disk are not the ones it recorded (a join cut between rename and headers): a reader never writes a header.
     */
    private fun visible(gens: List<Generation>): List<Generation> {
        val h = StoreLayout.Hidden.hidden(storeDir)
        val out = if (h == null) gens else gens.filter { it.number != h }
        val last = out.lastOrNull() ?: return out
        if (last.record == null || storeDir.absolutePath in redone || StoreLayout.headersOnDisk(last.dir, last.record)) return out
        return out.dropLast(1)
    }

    /**
     * Start-up redo (spec §4), once per process on the worker before the map is told what to load ([MapCells] start,
     * and [apply]): the newest generation's archives get the headers it recorded. Storage not ready, or the redo failed:
     * not done – asked again later; until then readers do not show that generation ([visible]).
     */
    @Synchronized fun redoAtStart() {
        if (storeDir.absolutePath in redone || !readable()) return
        val newest = listed().let { g -> StoreLayout.Hidden.hidden(storeDir)?.let { h -> g.filter { it.number != h } } ?: g }.lastOrNull()
        if (newest == null || redoOf(newest)) redone += storeDir.absolutePath
    }

    /** The generations of a store folder as last listed ([generations]); a null entry = unreadable or gone. */
    private class Snapshot(val epoch: Int, val names: List<String>, val gens: List<Generation>, val byName: Map<String, Generation?>)

    /** This process changed the store's generations: the next read lists and reads them again. */
    internal fun changed() {
        epochs.computeIfAbsent(storeDir.absolutePath) { AtomicInteger() }.incrementAndGet()
        records.keys.removeIf { it.startsWith(storeDir.absolutePath + File.separator) } // a number may come back (layout 1)
    }

    private fun read(dir: File): Generation? = try {
        val o = JSONObject(File(dir, STORE_JSON).readText())
        val cells = o.optJSONArray("cells") ?: JSONArray()
        Generation(
            o.getInt("generation"), dir,
            (0 until cells.length()).map { i ->
                val c = cells.getJSONObject(i)
                val b = c.optJSONObject("bytes") ?: JSONObject()
                InstalledCell(CellId.parse(c.getString("id")) ?: error("bad cell id"), c.getString("version"),
                    c.optString("built").ifBlank { null }, c.optInt("format", 2),
                    b.keys().asSequence().associateWith { b.getLong(it) }, c.optLong("addressBytes"), c.optLong("installedAt"),
                    c.optString("wayclass").ifBlank { null },
                    c.optJSONObject("sha")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } }.orEmpty(),
                    c.optJSONObject("content")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } }.orEmpty())
            },
            o.optJSONObject("region")?.let { r -> r.keys().asSequence().associateWith { r.getString(it) } }.orEmpty(),
            o.optJSONObject("files")?.let { r -> r.keys().asSequence().associateWith { r.getLong(it) } }.orEmpty(),
            o.optLong("createdAt"),
            o.optBoolean("poiTilesFailed"),
            o.optInt("poiTilesVersion", 1),
            StoreLayout.fromJson(o)?.also { r ->
                // readable only when every archive holds at least what it committed (spec §4)
                for ((n, a) in r.archives) {
                    val f = StoreLayout.fileOf(dir, r.data, n)
                    if (!f.isFile || f.length() < a.length) throw IOException("${r.data}/$n: ${if (f.isFile) f.length() else -1} bytes, ${a.length} committed")
                }
            },
        )
    } catch (e: Exception) {
        if (!dir.exists()) {
            // expected: the clean-up ([prune], on the worker) removed this older generation after it was listed here –
            // the newer one is read anyway (field, Galaxy S10 0.17.3: was a false ERROR with the red notice)
            Problems.trace("cells", "Map store ${dir.name} removed while reading; skipped")
        } else Problems.error("cells", "Map store generation ${dir.name} unreadable; skipped (older one used)", e)
        null
    }

    // ------------------------------------------------------------------------------------------- region package

    /**
     * The region package files that can be joined with cells: only a format-2 package (overlays.pmtiles present),
     * name → "size:mtime". A format-1 package is not joined (GeoJSON overlays, other terrain encoding): once a cell is
     * installed the map shows cells only (format 1 is being phased out, map-cells.md Q9/Q11).
     */
    fun regionFiles(): Map<String, String> {
        if (!File(dataDir, "overlays.pmtiles").isFile) return emptyMap()
        return (LAYERS + POIS).mapNotNull { n -> File(dataDir, n).takeIf { it.isFile && it.length() > 0 }?.let { n to "${it.length()}:${it.lastModified()}" } }.toMap()
    }

    /** True when the current generation holds cells and the region package changed since it was written. */
    fun regionChanged(): Boolean = current()?.takeIf { it.cells.isNotEmpty() }?.let { it.region != regionFiles() } ?: false

    // ------------------------------------------------------------------------------------------- changing

    /**
     * Writes a new generation: the current cells minus [remove], plus / replaced by [add], joined with the region
     * package. Returns it (it is current from now on). Throws [StoreException] with a plain message (not enough space,
     * a broken file) – the previous generation then stays current and nothing changed.
     *
     * [progress] (owner 2026-11-19: the join-in reports how far it is – before, nothing was reported and the number stood):
     * the bytes of the pieces that are in of all to write – every map layer, the POIs, the POI tiles – as they are
     * written (each layer about every [PmTiles.WRITTEN_STEP]), (done, total); total once more at the end.
     *
     * With [append] on (developer switch, off by default – owner 2026-12-04) a join appends to the current layout-2
     * store instead of rewriting it (docs/team/items/2026-12-04-map-join-append-spec.md); every reason against it
     * (§5) and every failure in it falls back to the full rewrite in the same call. Off: today's rewrite, layout 1.
     */
    @Synchronized
    fun apply(add: List<Download> = emptyList(), remove: Set<CellId> = emptySet(), now: Long = System.currentTimeMillis(),
              progress: (Long, Long) -> Unit = { _, _ -> }): Generation {
        val t0 = System.currentTimeMillis()
        // the data folder must be readable: unreadable (storage not ready after a phone restart) it looks empty, and a
        // generation written now would hold only [add] – and the clean-up after it would delete the real ones
        if (!readable()) throw StoreException(Txt.s(Res.string.maps_err_store_not_writable),
            IOException("data folder not readable (storage not ready): ${dataDir.path}"))
        // a generation whose headers are not all written yet: no join on top of it (§9.4; normally only inside a join)
        StoreLayout.Hidden.hidden(storeDir)?.let { h ->
            throw StoreException(Txt.s(Res.string.maps_err_store_failed), IOException("map store g$h is still being finished"))
        }
        redoAtStart() // normally done at start already; a join never builds on a generation whose headers are not back
        // failed for good (§9.11): the generation it could not finish is lost; this join writes in full, never appends
        val redoFailed = storeDir.absolutePath !in redone
        if (redoFailed) setAsideUnredone()
        val cur = current()
        val addIds = add.map { it.manifest.cell }.toSet()
        // every map layer of a download's manifest is in its folder, or left to the installed version – and that only
        // while exactly that version is installed with the same files. Otherwise nothing is written (never a cell with
        // a layer of another version, or without one)
        add.filter { downloadProblem(it, cur) != null }.takeIf { it.isNotEmpty() }?.let { bad ->
            throw ReuseException(bad.map { it.manifest.cell }.toSet(), bad.joinToString { "${it.manifest.cell}: ${downloadProblem(it, cur)}" })
        }
        val on = try { append() } catch (e: Exception) {
            Problems.warn("cells", "Map append switch unreadable; the map store is written in full", e); false
        }
        if (!on) return rewrite(cur, add, remove, now, progress, t0, layout2 = false, why = "switch off")
        var why = if (redoFailed) "redo not done" else try { appendBlocker(cur, add, remove) } catch (e: Exception) {
            Problems.error("cells", "Map store could not be checked for appending; written in full instead", e); "failure"
        }
        if (why == null) {
            try {
                return appendJoin(cur!!, add, remove, now, progress, t0)
            } catch (e: Exception) {
                // robust first: the join is written in full instead, the append path's tail was cut
                Problems.error("cells", "Map areas could not be appended to the map store; written in full instead", e)
                why = "failure"
            }
        }
        return rewrite(cur, add, remove, now, progress, t0, layout2 = true, why = why)
    }

    /** What the last join did (developer log, tests): "append", or "rewrite: <why>". */
    data class Join(val mode: String, val generation: Int, val appended: Long = 0L, val dead: Long = 0L)
    @Volatile var lastJoin: Join? = null
        internal set

    internal val numbers = StoreLayout.Numbers(storeDir)

    /**
     * True when the current generation has its POIs only as GeoJSON (written by an app before [PoiTiles]) or as tiles of an
     * older [PoiTiles.VERSION], and building the tiles did not fail for it before: [MapCells] then writes a new generation at start.
     */
    fun needsPoiTiles(): Boolean = current()?.let { g ->
        g.cells.isNotEmpty() && !g.poiTilesFailed && File(g.dir, POIS).isFile &&
            (!g.file(PoiTiles.FILE).isFile || g.poiTilesVersion < PoiTiles.VERSION)
    } ?: false

    // ------------------------------------------------------------------------------------------- reuse for a new version

    /**
     * What a download of [m] may leave to the installed version of its cell: the tile layers and the POIs the manifest
     * names with the installed version's sha256 – each only after the cell's part of the current generation was read
     * and its hash is the one kept at install (a damaged store file is reported and downloaded). Null when there is
     * nothing: no installed version, one installed before the hashes were kept, everything changed. Never throws.
     * Reads the cell's tiles (a second or so on a phone): call from the worker.
     */
    fun reusable(m: CellManifest): Reuse? {
        val cur = current() ?: return null
        val old = cur.cell(m.cell)?.takeIf { it.sha.isNotEmpty() && it.version != m.version } ?: return null
        val names = LinkedHashSet<String>()
        for (f in m.files) {
            if (f.name !in LAYERS && f.name != POIS) continue
            val want = old.content[f.name]
            if (old.sha[f.name] != f.sha256 || want == null) continue
            try {
                val src = cur.file(f.name)
                val have = if (f.name == POIS) poiHashesOf(cur, src)[m.cell] else tileHash(src, m.cell)
                if (have == want) names += f.name
                else Problems.warn("cells", "Map area ${m.cell}: ${f.name} on the phone is not what was installed; downloaded again")
            } catch (e: Exception) {
                Problems.warn("cells", "Map area ${m.cell}: ${f.name} on the phone could not be checked; downloaded again", e)
            }
        }
        return if (names.isEmpty()) null else Reuse(old.version, names)
    }

    /**
     * [poiHashes] of every cell in [cur]'s joined POI file [src], read once per generation and state of the file (size,
     * time): a batch of refreshed areas checks one after the other, and the file holds the POIs of all of them.
     */
    private fun poiHashesOf(cur: Generation, src: File): Map<CellId, String> {
        val key = "${cur.dir.path}:${src.length()}:${src.lastModified()}"
        poiHashCache?.takeIf { it.first == key }?.let { return it.second }
        return poiHashes(src, cur.cellIds).also { poiHashCache = key to it }
    }
    @Volatile private var poiHashCache: Pair<String, Map<CellId, String>>? = null

    /**
     * The installed copy of a cell file that lies beside the store – the addresses, the suggest file – when the
     * installed version of [cell] has [f] with the same sha256; null otherwise (tiles and POIs: [reusable]). The
     * caller copies it and checks the copy's sha256 (the file may have been changed since).
     */
    fun installedFile(cell: CellId, f: CellManifest.File): File? {
        val old = current()?.cell(cell) ?: return null
        if (old.sha[f.name] != f.sha256) return null
        val src = when {
            f.name == SUGGEST -> suggestFile(cell)
            f.name == "addresses/${cell.id}.sqlite" -> File(addressesDir, "${cell.id}.sqlite")
            else -> return null
        }
        return src.takeIf { it.isFile }
    }

    /**
     * Why [d] cannot be joined against [cur], null when it can: a map layer / the POIs of its manifest that is neither
     * a file in its folder nor left to the installed version, or a [Reuse] that does not fit the installed cell.
     */
    private fun downloadProblem(d: Download, cur: Generation?): String? {
        for (f in d.manifest.files) {
            if (f.name !in LAYERS && f.name != POIS) continue
            if (!File(d.dir, f.name).isFile && d.reuse?.names?.contains(f.name) != true) return "${f.name} is missing in the download"
        }
        val r = d.reuse ?: return null
        val old = cur?.cell(d.manifest.cell) ?: return "version ${r.from} is not installed"
        if (old.version != r.from) return "version ${old.version} is installed, not ${r.from}"
        for (n in r.names) {
            val f = d.manifest.files.firstOrNull { it.name == n } ?: return "$n is not in the manifest"
            if (n !in LAYERS && n != POIS) return "$n cannot be taken from the map store"
            if (old.sha[n] != f.sha256 || old.content[n] == null) return "$n of the installed version is another file"
            if (File(d.dir, n).exists()) return "$n was downloaded too"
            if (!cur.file(n).isFile) return "$n is missing in the map store"
        }
        return null
    }

    /** [InstalledCell.content] of a cell being added: from its verified files; for reused ones the installed version's. */
    internal fun contentOf(d: Download, cur: Generation?): Map<String, String> {
        val c = d.manifest.cell
        val old = cur?.cell(c)
        val out = LinkedHashMap<String, String>()
        for (f in d.manifest.files) {
            val n = f.name
            if (n !in LAYERS && n != POIS) continue
            if (d.reuse != null && n in d.reuse.names) { old?.content?.get(n)?.let { out[n] = it }; continue }
            val src = File(d.dir, n).takeIf { it.isFile } ?: continue
            try { (if (n == POIS) poiHashes(src, setOf(c))[c] else tileHash(src, c))?.let { out[n] = it } } catch (e: Exception) {
                // the file itself was joined fine (or the join failed before): only its reuse by a later version is off
                Problems.warn("cells", "Map area $c: no content hash for $n (its next version downloads it again)", e)
            }
        }
        return out
    }

    /** Removes cells (their tiles, POIs and address files). */
    fun remove(ids: Set<CellId>): Generation = apply(remove = ids)

    /** The map loaded generation [number] fine: older generations are not needed any more. */
    @Synchronized fun confirmLoaded(number: Int) {
        inUse = number
        val cur = current()?.number ?: return
        prune(keep = setOfNotNull(number, cur))
    }

    /**
     * The map could not load generation [number] (R-16): it is set aside and the previous generation becomes current
     * again. Returns true when there was one to go back to (then reload the style).
     */
    @Synchronized fun rollback(number: Int): Boolean {
        val gens = generations()
        val bad = gens.lastOrNull()?.takeIf { it.number == number } ?: return false
        if (gens.size < 2) return false
        // layout 1: its number is used again by the next generation; layout 2 never (number mark, §9.5)
        if (!setAside(bad, "did not load")) return false
        // back to the newest generation on disk whose headers are put back (§4, §9.11) – never to one that cannot be read
        val back = rollbackTarget(bad.number)
        Problems.error("cells", "Map store ${bad.dir.name} did not load; went back to ${back?.dir?.name ?: "none"} " +
            "(cells ${bad.cellIds - back?.cellIds.orEmpty()} must be loaded again)")
        return true
    }

    /**
     * Deletes unfinished generations (crash leftovers) and generations not in [keep]. A complete generation is first
     * renamed to `.del` – one atomic step – so a reader that listed it a moment ago finds it gone, never half deleted
     * (a folder that is still there without its store.json is a broken generation and reported).
     */
    @Synchronized fun prune(keep: Set<Int>) {
        storeDir.listFiles().orEmpty().forEach { f ->
            val m = GEN.matchEntire(f.name) ?: return@forEach
            val complete = m.groupValues[2].isEmpty()
            if (complete && m.groupValues[1].toInt() in keep) return@forEach
            val gone = if (complete) File(storeDir, f.name + ".del").takeIf { d -> d.deleteRecursively() && f.renameTo(d) } ?: f else f
            if (!gone.deleteRecursively()) Problems.warn("cells", "Old map store ${f.name} could not be deleted (storage stays used)")
        }
        // a data- folder goes when no generation on disk names it (the one the map uses is kept above; spec §4)
        val dataDirs = storeDir.listFiles().orEmpty().filter { DATA_RE.matchEntire(it.name) != null }
        if (dataDirs.isEmpty()) return
        val named = HashSet<String>()
        for (g in storeDir.listFiles().orEmpty()) {
            if (GEN.matchEntire(g.name)?.groupValues?.get(2)?.isEmpty() != true) continue
            try { StoreLayout.fromJson(JSONObject(File(g, STORE_JSON).readText()))?.let { named += it.data } } catch (e: Exception) {
                // a generation whose store.json cannot be read may name any data folder: none is deleted now
                Problems.warn("cells", "Map store ${g.name} unreadable; its map files are kept", e); return
            }
        }
        for (d in dataDirs) if (d.name.endsWith(".del") || d.name !in named) {
            val gone = if (d.name.endsWith(".del")) d else File(storeDir, d.name + ".del").takeIf { x -> x.deleteRecursively() && d.renameTo(x) } ?: d
            if (!gone.deleteRecursively()) Problems.warn("cells", "Old map files ${d.name} could not be deleted (storage stays used)")
        }
    }

    /** Startup clean-up: a join cut between rename and headers gets its headers first (map-join-append-spec §4);
     *  unfinished generations go; every complete one stays until the map confirms one. */
    @Synchronized fun cleanTemp() {
        redoAtStart()
        storeDir.listFiles { f -> TEMP.any { f.name.endsWith(it) } }.orEmpty().forEach { it.deleteRecursively() }
    }

    // ------------------------------------------------------------------------------------------- downloads on disk

    /** Folder of a complete download of [m] (exists only after every file was verified). */
    fun completeDir(m: CellManifest) = File(File(downloadDir, m.cell.id), m.version)
    /** Folder a download of [m] is written to (never read by the map). */
    fun partDir(m: CellManifest) = File(File(downloadDir, m.cell.id), m.version + ".part")

    /** Complete downloads on disk (e.g. after a crash before they were joined). */
    fun pendingDownloads(): List<Download> = downloadDir.listFiles { f -> f.isDirectory }.orEmpty().flatMap { cellDir ->
        cellDir.listFiles { f -> f.isDirectory && !f.name.endsWith(".part") }.orEmpty().mapNotNull { dir ->
            try {
                // a folder that leaves files to the installed version has its manifest and that note in one file
                val noted = File(dir, MANIFEST_REUSE)
                if (noted.isFile) {
                    val o = JSONObject(noted.readText())
                    val a = o.getJSONArray("files")
                    Download(CellManifest.parse(o.getString("manifest")), dir,
                        Reuse(o.getString("from"), (0 until a.length()).map { a.getString(it) }.toSet()))
                } else Download(CellManifest.parse(File(dir, MANIFEST).readText()), dir)
            } catch (e: Exception) {
                Problems.warn("cells", "Downloaded map cell ${cellDir.name}/${dir.name} unreadable; deleted, loads again", e)
                dir.deleteRecursively(); null
            }
        }
    }

    /**
     * Writes the manifest that makes the download in [dir] complete – the last file before the folder is renamed;
     * written to a temp file, synced, renamed ([AtomicFiles]). Without [reuse]: [MANIFEST]. With it: [MANIFEST_REUSE],
     * the manifest and the note in ONE file under another name, so that the two can never be apart and an app that does
     * not know the note (older, downgraded) finds no manifest, deletes the folder and loads the area again – instead of
     * joining it without the layers it leaves out. Throws when it cannot be written.
     */
    @Throws(IOException::class)
    fun writeManifest(dir: File, m: CellManifest, reuse: Reuse?) {
        val plain = File(dir, MANIFEST)
        val noted = File(dir, MANIFEST_REUSE)
        val (write, other) = if (reuse == null) plain to noted else noted to plain
        if (other.exists() && !other.delete()) throw IOException("could not remove ${other.name}")
        AtomicFiles.writeText(write, if (reuse == null) m.json else
            JSONObject().put("from", reuse.from).put("files", JSONArray(reuse.names.toList())).put("manifest", m.json).toString())
    }

    /** Deletes download folders of [id] (after joining, or when a cell is deleted). */
    fun deleteDownloads(id: CellId) { File(downloadDir, id.id).deleteRecursively() }

    internal fun addressFileOf(d: Download): File? =
        d.manifest.files.firstOrNull { it.name.startsWith("addresses/") }?.let { File(d.dir, it.name) }?.takeIf { it.isFile }

    internal fun installAddresses(d: Download) {
        val src = addressFileOf(d) ?: return
        addressesDir.mkdirs()
        val dest = File(addressesDir, "${d.manifest.cell.id}.sqlite")
        // copy + rename (the download folder is deleted afterwards; a rename across folders works on one volume)
        try { AtomicFiles.replace(src, dest) } catch (e: IOException) {
            Problems.info("cells", "Addresses of cell ${d.manifest.cell} not moved; copied instead", e)
            val tmp = File(addressesDir, ".${dest.name}.tmp")
            try {
                src.copyTo(tmp, overwrite = true)
                AtomicFiles.replace(tmp, dest)
            } catch (e2: IOException) {
                tmp.delete()
                Problems.warn("cells", "Addresses of cell ${d.manifest.cell} could not be installed; address search there is missing", e2)
            }
        }
    }

    internal fun deleteAddresses(c: CellId) {
        val f = File(addressesDir, "${c.id}.sqlite")
        if (f.exists() && !f.delete()) Problems.warn("cells", "Address file of deleted cell $c could not be removed")
    }

    /** Where the tour suggestions read a cell's suggest file (missing = the cell came without one or before this app kept it). */
    fun suggestFile(id: CellId): File = File(suggestDir, "${id.id}.bin")

    internal fun installSuggest(d: Download) {
        val src = d.manifest.files.firstOrNull { it.name == SUGGEST }?.let { File(d.dir, it.name) }?.takeIf { it.isFile } ?: return
        installSuggest(d.manifest.cell, src)
    }

    /**
     * Puts [src] (a cell's verified `suggest.bin`; moved, or copied when it cannot be) where [suggestFile] reads it.
     * False when it failed (reported): the tour suggestions then say the map is being updated there.
     */
    fun installSuggest(id: CellId, src: File): Boolean {
        suggestDir.mkdirs()
        val dest = suggestFile(id)
        try { AtomicFiles.replace(src, dest); return true } catch (e: IOException) {
            Problems.info("cells", "Suggest file of cell $id not moved; copied instead", e)
        }
        val tmp = File(suggestDir, ".${dest.name}.tmp")
        return try {
            src.copyTo(tmp, overwrite = true)
            AtomicFiles.replace(tmp, dest)
            true
        } catch (e: IOException) {
            tmp.delete()
            Problems.warn("cells", "Suggest file of cell $id could not be installed; tour suggestions there wait for it", e)
            false
        }
    }

    internal fun deleteSuggest(c: CellId) {
        val f = suggestFile(c)
        if (f.exists() && !f.delete()) Problems.warn("cells", "Suggest file of deleted cell $c could not be removed")
    }

    // ------------------------------------------------------------------------------------------- helpers

    internal fun boundsOf(cells: Set<CellId>, regionInputs: List<File>): DoubleArray? {
        var b: DoubleArray? = null
        fun add(x: DoubleArray) { b = b?.let { doubleArrayOf(minOf(it[0], x[0]), minOf(it[1], x[1]), maxOf(it[2], x[2]), maxOf(it[3], x[3])) } ?: x }
        for (c in cells) add(c.bbox)
        for (f in regionInputs) try {
            PmTiles.Reader(f).use { r -> val h = r.header; add(doubleArrayOf(h.minLonE7 / 1e7, h.minLatE7 / 1e7, h.maxLonE7 / 1e7, h.maxLatE7 / 1e7)) }
        } catch (e: Exception) { Problems.warn("cells", "Region map ${f.name} bounds unreadable; taken from the tiles", e) }
        return b
    }

    internal fun toJson(g: Generation) = JSONObject()
        .put("generation", g.number).put("format", 2).put("createdAt", g.createdAt)
        .apply { if (g.poiTilesFailed) put("poiTilesFailed", true) }
        .put("poiTilesVersion", g.poiTilesVersion)
        .put("region", JSONObject(g.region as Map<*, *>))
        .put("files", JSONObject(g.files as Map<*, *>))
        .apply { g.record?.let { StoreLayout.toJson(it, this) } }
        .put("cells", JSONArray(g.cells.map { c ->
            JSONObject().put("id", c.id.id).put("version", c.version).put("built", c.built ?: "").put("format", c.format)
                .put("bytes", JSONObject(c.bytes as Map<*, *>)).put("addressBytes", c.addressBytes).put("installedAt", c.installedAt)
                .apply { c.wayclass?.let { put("wayclass", it) } }
                .apply { if (c.sha.isNotEmpty()) put("sha", JSONObject(c.sha as Map<*, *>)) }
                .apply { if (c.content.isNotEmpty()) put("content", JSONObject(c.content as Map<*, *>)) }
        }))

    /** One part of a join in the event log (captain 2026-12-04): its time ([verifyMs] for a tile layer) and its size. */
    internal fun part(name: String, gen: String, ms: Long, verifyMs: Long?, bytes: Long, more: String? = null) =
        Problems.trace("cells", "Join part $name of $gen: ${ms + (verifyMs ?: 0)} ms" +
            (verifyMs?.let { " (merge $ms ms, verify $it ms)" } ?: "") + ", " + "%.1f".format(java.util.Locale.ROOT, bytes / MB.toDouble()) + " MB" +
            (more?.let { ", $it" } ?: ""))

    companion object {
        /** Generation number of a store folder ("…/cells/store/g000007" → 7), null for any other folder (data folder). */
        fun generationOf(dir: File?): Int? =
            dir?.takeIf { it.parentFile?.name == "store" }?.let { GEN.matchEntire(it.name) }?.takeIf { it.groupValues[2].isEmpty() }
                ?.groupValues?.get(1)?.toIntOrNull()

        const val STORE_JSON = "store.json"
        const val MANIFEST = "manifest.json"
        /**
         * In a download folder that leaves files to the installed version ([Reuse]), instead of [MANIFEST]:
         * `{"from": "<version>", "files": [...], "manifest": "<the manifest's JSON text>"}` ([writeManifest]).
         */
        const val MANIFEST_REUSE = "manifest.reuse.json"
        const val POIS = "pois.geojson"
        /**
         * Tile layers of a format-2 map (style sources base, overlays, terrain, contours; region-shade = the region
         * packages' pre-rendered relief z7–9, map-cells.md §20).
         */
        /** A cell's suggest file in its manifest (cell layer `suggest`, schema 9). */
        const val SUGGEST = "suggest.bin"
        val LAYERS = listOf("base.pmtiles", "overlays.pmtiles", "terrain.pmtiles", "contours.pmtiles", "hillshade.pmtiles")
        internal val GEN = Regex("""^g(\d{6})(\.tmp|\.bad|\.del)?$""")
        private val TEMP = listOf(".tmp", ".bad", ".del")
        /** A layout-2 data folder (StoreLayout), also one being deleted. */
        internal val DATA_RE = Regex("""^data-(\d{6})(\.del)?$""")
        /** The tile archives of a generation, in the order the append path passes them (StoreLayout.Faults points). */
        val ARCHIVES = LAYERS + PoiTiles.FILE
        /** Store folders whose start-up redo ran in this process ([visible]). */
        private val redone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        /**
         * A map file of [mapDir] – a generation folder (layout 2: a tile archive in its data folder, [Generation.file])
         * or the data folder (region package): what the style, the terrain and the checks read. Never throws.
         */
        fun archiveFile(mapDir: File, name: String): File {
            if (generationOf(mapDir) == null) return File(mapDir, name)
            // a listed generation is known (null record = layout 1); any other is read once and remembered ([records])
            val listed = cache[mapDir.parentFile.absolutePath]?.byName?.takeIf { mapDir.name in it }
            val rec = if (listed != null) listed[mapDir.name]?.record else records.getOrPut(mapDir.absolutePath) {
                Known(try {
                    File(mapDir, STORE_JSON).takeIf { it.isFile }?.let { StoreLayout.fromJson(JSONObject(it.readText())) }
                } catch (e: Exception) {
                    Problems.warn("cells", "Map store ${mapDir.name} unreadable; its files read from the folder", e); null
                })
            }.record
            return rec?.takeIf { name in it.archives }?.let { StoreLayout.fileOf(mapDir, it.data, name) } ?: File(mapDir, name)
        }
        /** [archiveFile]'s generations not in the listing (folder path → record, null = layout 1); dropped by [changed]. */
        private val records = java.util.concurrent.ConcurrentHashMap<String, Known>()
        private class Known(val record: StoreLayout.Record?)
        /** [generations] per store folder (absolute path), for the whole process – every instance on a folder shares it. */
        private val cache = java.util.concurrent.ConcurrentHashMap<String, Snapshot>()
        private val epochs = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

        /**
         * Hash of the tiles [cell] owns in archive [f] (tile id + stored bytes, in tile-id order): the same for the
         * cell's downloaded file and for any generation its tiles were copied into ([PmTiles.merge] keeps tile bytes).
         */
        fun tileHash(f: File, cell: CellId): String = PmTiles.Reader(f).use { r ->
            val md = java.security.MessageDigest.getInstance("SHA-256")
            val one = java.security.MessageDigest.getInstance("SHA-256")
            val seen = HashMap<Long, ByteArray>() // data offset → hash of that tile's bytes (repeated tiles are read once)
            val id8 = java.nio.ByteBuffer.allocate(8)
            for (e in r.entries()) {
                if (e.runLength > 1_000_000) throw IOException("${f.name}: run of ${e.runLength} tiles not supported")
                for (id in e.tileId until e.tileId + e.runLength) {
                    val (z, x, y) = PmTiles.tileIdToZxy(id)
                    if (!cell.ownsTile(z, x, y)) continue
                    // Buffer.clear(): :core is compiled against the JDK, whose ByteBuffer.clear() (9+) is missing on Android 8–12
                    (id8 as java.nio.Buffer).clear(); id8.putLong(id); md.update(id8.array())
                    md.update(seen.getOrPut(e.offset) { one.digest(r.tileBytes(e)) })
                }
            }
            hex(md.digest())
        }

        /**
         * Hash of the POIs each of [cells] owns in GeoJSON [f], in file order – as [GeoJsonMerge] writes them, so the
         * same for the cell's downloaded file and for a generation's joined file. One pass; a cell without POIs gets
         * the hash of nothing.
         */
        fun poiHashes(f: File, cells: Set<CellId>): Map<CellId, String> {
            val mds = cells.associateWith { java.security.MessageDigest.getInstance("SHA-256") }
            GeoJsonMerge.forEachFeature(f) { feature ->
                val (lat, lon) = GeoJsonMerge.firstPosition(feature) ?: return@forEachFeature
                val md = mds[CellId.at(lat, lon)] ?: return@forEachFeature
                md.update(feature.toString().toByteArray(Charsets.UTF_8)); md.update(0)
            }
            return mds.mapValues { hex(it.value.digest()) }
        }

        private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

        /**
         * Tests: a new process on [storeDir] – everything this process knows of it goes (listing, start-up redo,
         * remembered records, a hidden generation); the next read lists and reads it again.
         */
        fun forget(storeDir: File) {
            val key = storeDir.absolutePath
            cache.remove(key); redone.remove(key); StoreLayout.Hidden.reset(storeDir)
            records.keys.removeIf { it.startsWith(key + File.separator) }
        }
        internal const val MB = 1_048_576L
        /** Kept free besides the new generation (the phone needs room to work). */
        const val MARGIN = 32L * MB
        /**
         * A byte of POI GeoJSON encoded as tiles ([PoiTiles]) costs about this many bytes of map layers merged – the
         * join's progress weights it so (measured on donald 2026-12-03, cell 10-531-342: 16 MB of layers in 170 ms,
         * 3.2 MB of POIs in 313 ms → ~9). Without it the POI part was a few percent of the bar and stood at 99 %.
         */
        const val POI_COST = 9L
        /** A byte of POI GeoJSON merged into the generation's pois.geojson (parsed + written once): a third of [POI_COST]. */
        const val POI_MERGE_COST = 3L

        /**
         * Metadata of the joined archive: the first input's, with `vector_layers` united by id (a cell may lack a
         * layer the region has). Never throws (falls back to the first input's metadata).
         */
        fun mergedMetadata(files: List<File>): String? {
            val metas = files.mapNotNull { f ->
                try { PmTiles.Reader(f).use { JSONObject(it.metadata()) } } catch (e: Exception) {
                    Problems.warn("cells", "Map file metadata of ${f.name} unreadable; left out", e); null
                }
            }
            val first = metas.firstOrNull() ?: return null
            val seen = LinkedHashMap<String, JSONObject>()
            for (m in metas) m.optJSONArray("vector_layers")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { l -> seen.putIfAbsent(l.optString("id"), l) }
            }
            if (seen.isNotEmpty()) first.put("vector_layers", JSONArray(seen.values.toList()))
            return first.toString()
        }
    }
}
