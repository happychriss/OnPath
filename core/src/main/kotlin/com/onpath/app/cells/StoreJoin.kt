package com.onpath.app.cells

import com.onpath.app.cells.CellStore.Companion.ARCHIVES
import com.onpath.app.cells.CellStore.Companion.DATA_RE
import com.onpath.app.cells.CellStore.Companion.GEN
import com.onpath.app.cells.CellStore.Companion.LAYERS
import com.onpath.app.cells.CellStore.Companion.MARGIN
import com.onpath.app.cells.CellStore.Companion.MB
import com.onpath.app.cells.CellStore.Companion.POIS
import com.onpath.app.cells.CellStore.Companion.POI_COST
import com.onpath.app.cells.CellStore.Companion.POI_MERGE_COST
import com.onpath.app.cells.CellStore.Companion.STORE_JSON
import com.onpath.app.cells.CellStore.Companion.mergedMetadata
import com.onpath.app.cells.CellStore.Download
import com.onpath.app.cells.CellStore.Generation
import com.onpath.app.cells.CellStore.InstalledCell
import com.onpath.app.cells.CellStore.Join
import com.onpath.app.cells.CellStore.StoreException
import com.onpath.app.data.AtomicFiles
import com.onpath.app.debug.Problems
import com.onpath.strings.*
import java.io.File
import java.io.IOException

/*
 * The writers of a map store join ([CellStore.apply]), moved out of CellStore (file size): today's full rewrite
 * ([rewrite]: the developer switch off, layout 1 – and the append store's compaction and fallback, layout 2 into a new
 * data folder) and the append path ([appendJoin], docs/team/items/2026-12-04-map-join-append-spec.md).
 */

/** Start-up redo (spec §4): [g]'s archives get the headers it recorded where they differ. False when it failed (reported). */
internal fun redoOf(g: Generation): Boolean {
    val r = g.record ?: return true
    return try {
        val res = StoreLayout.redo(g.dir, r)
        if (res.rewritten.isNotEmpty()) Problems.info("cells", "Map store ${g.dir.name}: headers of ${res.rewritten} written again (a join was cut)")
        res.readable
    } catch (e: Exception) {
        Problems.error("cells", "Map store ${g.dir.name}: headers could not be written again", e)
        false
    }
}

/** Region rule (as [rewrite]'s region input): the region package owns tile z/x/y under the cell set [ids]. */
internal fun CellStore.regionOwns(z: Int, x: Int, y: Int, ids: Set<CellId>, inRegion: Boolean): Boolean =
    inRegion && ids.isNotEmpty() && !(z < CellId.Z && ids.any { it.isPackage }) &&
        (CellId.ofTile(z, x, y)?.let { it !in ids } ?: true)

/** Space today's full rewrite needs: the new generation is at most the sum of its inputs. */
internal fun CellStore.rewriteNeed(cur: Generation?, region: Map<String, String>, add: List<Download>): Long =
    LAYERS.sumOf { n ->
        (if (n in region) File(dataDir, n).length() else 0L) + (cur?.file(n)?.length() ?: 0L) +
            add.sumOf { File(it.dir, n).length() }
    } + (cur?.dir?.let { File(it, POIS).length() } ?: 0L) + add.sumOf { File(it.dir, POIS).length() } +
        (if (POIS in region) File(dataDir, POIS).length() else 0L) +
        // POI tiles: the previous ones + about the size of the new cells' GeoJSON
        (cur?.file(PoiTiles.FILE)?.length() ?: 0L) + add.sumOf { File(it.dir, POIS).length() } + MARGIN

/** Why this join cannot append (spec §5), null when it can. */
internal fun CellStore.appendBlocker(cur: Generation?, add: List<Download>, remove: Set<CellId>): String? {
    if (cur == null) return "no store yet"
    val rec = cur.record ?: return "layout 1"
    val addIds = add.map { it.manifest.cell }.toSet()
    val allIds = cur.cellIds.filter { it !in remove && it !in addIds }.toSet() + addIds
    if (allIds.isEmpty()) return "no cells"
    if (cur.cells.isEmpty()) return "no cells before"
    val region = regionFiles()
    if (cur.region != region) return "region changed"
    if (cur.poiTilesFailed || cur.poiTilesVersion < PoiTiles.VERSION) return "POI tiles version"
    for (n in ARCHIVES) {
        if (rec.archives[n] != null) continue
        val needs = n in region || (n == PoiTiles.FILE && POIS in region) ||
            add.any { File(it.dir, if (n == PoiTiles.FILE) POIS else n).isFile }
        if (needs) return "no archive $n"
    }
    // dead bytes over 30 % → compaction, when there is room for it (else go on appending, §5)
    var dead = 0L; var total = 0L
    for ((n, a) in rec.archives) {
        dead += StoreLayout.deadBytes(StoreLayout.fileOf(cur.dir, rec.data, n), a.header); total += a.length
    }
    if (total > 0 && dead * 100 > total * compactAt) {
        if (freeSpace(storeDir) >= rewriteNeed(cur, region, add)) return "dead ${dead * 100 / total} %"
        Problems.info("cells", "Map store ${dead / MB} MB of ${total / MB} MB unused; no room to write it anew, appended")
    }
    return null
}

/**
 * The append path (spec §2, §3, §9): the current generation's layout-2 archives get the added cells' tiles and a new
 * directory appended, the new generation's store.json records the new lengths + headers; the rename commits it,
 * then the 127-byte headers are written in place – until they all are, the new generation is hidden in this process.
 * Throws on any failure after it cut what it appended and, past the rename, set the new generation aside and wrote
 * the current one's headers back.
 */
internal fun CellStore.appendJoin(cur: Generation, add: List<Download>, remove: Set<CellId>, now: Long,
                       progress: (Long, Long) -> Unit, t0: Long): Generation {
    val rec = cur.record ?: throw IOException("layout 1")
    val addIds = add.map { it.manifest.cell }.toSet()
    val kept = cur.cells.filter { it.id !in remove && it.id !in addIds }
    val keptIds = kept.map { it.id }.toSet()
    val allIds = keptIds + addIds
    val curIds = cur.cellIds
    val region = regionFiles()
    val number = numbers.next(StoreLayout.Kind.G, maxOnDisk(GEN))
    val tmp = File(storeDir, "%s%06d.tmp".format("g", number))
    val final = File(storeDir, "%s%06d".format("g", number))
    // never cut below a length a generation on disk or the map's still uses (§9.6) – every generation listed on disk,
    // also one hidden from this process (§9.11), never only the visible ones
    val onDisk = listed()
    val inUseRec = inUse?.let { u -> onDisk.firstOrNull { it.number == u }?.record }
    val cutTo = StoreLayout.inUseLength(rec.data, onDisk.mapNotNull { it.record }, inUseRec)
    fun fileOf(n: String) = StoreLayout.fileOf(cur.dir, rec.data, n)
    val touched = LinkedHashSet<String>()
    var committed = false
    var trace = ""
    val result = try {
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw IOException("mkdirs failed: ${tmp.path}")
        // space: the added cells (tiles, POI tiles ~ their GeoJSON), the freed region parts, the new pois.geojson
        val freed = (curIds - allIds).filter { !it.isPackage }.toSet()
        val regionBack = freed.isNotEmpty() || (curIds.any { it.isPackage } && allIds.none { it.isPackage })
        val poiGeo = File(cur.dir, POIS).length() + add.sumOf { File(it.dir, POIS).length() } +
            (if (POIS in region) File(dataDir, POIS).length() else 0L)
        val need = add.sumOf { d -> LAYERS.sumOf { File(d.dir, it).length() } + 2 * File(d.dir, POIS).length() } + poiGeo +
            (if (regionBack) region.keys.sumOf { File(dataDir, it).length() } else 0L) + MARGIN
        val free = freeSpace(storeDir)
        if (free < need) throw StoreException(Txt.s(Res.string.maps_err_store_space, need / MB, free / MB))
        val addWork = add.sumOf { d -> LAYERS.sumOf { File(d.dir, it).length() } + File(d.dir, POIS).length() * POI_COST }
        val work = (addWork + poiGeo * POI_MERGE_COST).coerceAtLeast(1L)
        var inPieces = 0L
        var told = false
        fun tell(d: Long) { try { progress((inPieces + d).coerceAtMost(work), work) } catch (e: Exception) {
            if (!told) { told = true; Problems.warn("cells", "Join progress not reported", e) }
        } }
        tell(0)
        val bytes = HashMap<CellId, MutableMap<String, Long>>()
        val files = LinkedHashMap<String, Long>()
        val archives = LinkedHashMap<String, StoreLayout.Archive>()
        val times = ArrayList<String>()
        var appended = 0L; var dead = 0L
        /** Appends to archive [n]; [inputs] with their owners (null = the region). */
        fun appendOne(n: String, inputs: List<Pair<PmTiles.Input, CellId?>>, keepOld: (Int, Int, Int) -> Boolean,
                      bounds: DoubleArray?, meta: String?) {
            val a = rec.archives[n] ?: return
            val f = fileOf(n)
            val a0 = System.currentTimeMillis()
            touched += n
            val piece = inputs.sumOf { it.first.file.length() }
            val r = PmTilesAppend.append(f, a.length, a.header, keepOld, inputs.map { it.first }, bounds, meta,
                maxOf(cutTo[n] ?: a.length, a.length)) { w -> tell(minOf(w, piece)) }
            inPieces += piece; tell(0)
            if (r == null) return // no tile left in this layer: the generation has no such archive
            PmTilesAppend.verify(f, r.header)
            archives[n] = StoreLayout.Archive(r.length, r.header)
            files[n] = r.length
            appended += r.appended; dead += r.deadBytes
            r.bytesPerInput.forEachIndexed { i, b -> inputs[i].second?.let { c -> bytes.getOrPut(c) { HashMap() }[n] = b } }
            times += "$n ${System.currentTimeMillis() - a0} ms"
        }
        for ((k, n) in ARCHIVES.withIndex()) {
            if (n == PoiTiles.FILE) {
                // POI tiles: the freed cells' region POIs and the added cells' own POIs encoded, the rest stays
                val inRegion = POIS in region
                val reuseIds = add.filter { it.reuse?.names?.contains(POIS) == true && File(it.dir, POIS).isFile.not() }.map { it.manifest.cell }.toSet()
                val p0 = System.currentTimeMillis()
                poiJoin.appendInputs(tmp, if (inRegion) freed else emptySet(), allIds, add) { d -> tell(minOf(d, addWork)) }.use { ins ->
                    appendOne(n, ins.inputs, { z, x, y ->
                        val o = CellId.ofTile(z, x, y)
                        (o != null && (o in keptIds || o in reuseIds)) ||
                            (regionOwns(z, x, y, curIds, inRegion) && regionOwns(z, x, y, allIds, inRegion))
                    }, null, PoiTiles.METADATA)
                }
                times += "POI tiles in all ${System.currentTimeMillis() - p0} ms"
            } else if (rec.archives[n] != null) {
                val inRegion = n in region
                val reuseIds = add.filter { it.reuse?.names?.contains(n) == true }.map { it.manifest.cell }.toSet()
                val inputs = ArrayList<Pair<PmTiles.Input, CellId?>>()
                // tiles the region owns now and did not before (a cell or the last package removed, §9.1)
                if (inRegion && regionBack) inputs += PmTiles.Input(File(dataDir, n)) { z, x, y ->
                    regionOwns(z, x, y, allIds, true) && !regionOwns(z, x, y, curIds, true) } to null
                for (d in add) if (d.reuse?.names?.contains(n) != true) File(d.dir, n).takeIf { it.isFile }?.let { f ->
                    val c = d.manifest.cell
                    inputs += PmTiles.Input(f) { z, x, y -> c.ownsTile(z, x, y) } to c
                }
                val metaFiles = listOfNotNull(File(dataDir, n).takeIf { inRegion }, fileOf(n)) +
                    add.mapNotNull { d -> File(d.dir, n).takeIf { it.isFile } }
                appendOne(n, inputs, { z, x, y ->
                    val o = CellId.ofTile(z, x, y)
                    (o != null && (o in keptIds || o in reuseIds)) ||
                        (regionOwns(z, x, y, curIds, inRegion) && regionOwns(z, x, y, allIds, inRegion))
                }, boundsOf(allIds, if (inRegion) listOf(File(dataDir, n)) else emptyList()), mergedMetadata(metaFiles))
                // reused layers keep the installed version's bytes (nothing copied)
                for (c in reuseIds) cur.cell(c)?.bytes?.get(n)?.let { b -> bytes.getOrPut(c) { HashMap() }[n] = b }
            }
            StoreLayout.Faults.afterAppend(k)
        }
        for (c in add.filter { it.reuse?.names?.contains(POIS) == true }.map { it.manifest.cell })
            cur.cell(c)?.bytes?.get(PoiTiles.FILE)?.let { b -> bytes.getOrPut(c) { HashMap() }[PoiTiles.FILE] = b }
        // pois.geojson: written new into the generation folder, as the rewrite does
        val g0 = System.currentTimeMillis()
        mergePois(tmp, cur, region, keptIds, allIds, add, files, bytes) { b -> tell(b) }
        times += "$POIS ${System.currentTimeMillis() - g0} ms"
        inPieces = work; tell(0)
        val cells = cellsOf(kept, add, bytes, now, cur)
        val record = StoreLayout.Record(rec.data, archives)
        val gen = Generation(number, final, cells, region, files, now, false, PoiTiles.VERSION, record)
        AtomicFiles.writeText(File(tmp, STORE_JSON), toJson(gen).toString(1))
        StoreLayout.Faults.beforeRename()
        StoreLayout.Hidden.hide(storeDir, number)
        if (!tmp.renameTo(final)) throw IOException("rename ${tmp.name} failed")
        committed = true
        AtomicFiles.syncDir(final); AtomicFiles.syncDir(storeDir)
        StoreLayout.Faults.afterRename()
        // the headers in place (§3.4); the new generation shows only once they all are on disk
        for ((k, n) in ARCHIVES.withIndex()) {
            archives[n]?.let { a -> PmTilesAppend.writeHeader(StoreLayout.fileOf(final, rec.data, n), a.header) }
            StoreLayout.Faults.afterHeader(k)
        }
        StoreLayout.Hidden.unhide(storeDir, number)
        changed()
        lastJoin = Join("append", number, appended, dead)
        trace = "Generation ${final.name}: append, +${add.size} −${(remove - addIds).size} cells (${cells.size} total), " +
            "%.1f MB appended, %.1f MB unused in %s; %%d ms (%s)".format(java.util.Locale.ROOT, appended / MB.toDouble(),
                dead / MB.toDouble(), rec.data, times.joinToString(", "))
        gen
    } catch (e: Throwable) {
        // a simulated process death (tests): nothing more runs – only this process's mark goes, the start-up redo heals
        if (e is StoreLayout.CrashForTest) { StoreLayout.Hidden.unhide(storeDir, number); throw e }
        // an Exception, or an Error the process lives on after: the store as before this join
        var restored = true
        if (committed) {
            // the new generation is not valid without its headers: set aside, the current one's headers back (§9.4)
            changed()
            val aside = File(storeDir, final.name + ".bad")
            aside.deleteRecursively()
            if (!final.renameTo(aside)) Problems.error("cells", "Map store ${final.name} could not be set aside")
            aside.deleteRecursively()
            restored = try { StoreLayout.restoreHeaders(cur.dir, rec).readable } catch (e2: Exception) {
                Problems.error("cells", "Map store ${cur.dir.name}: headers could not be written back", e2); false
            }
            changed()
        }
        tmp.deleteRecursively()
        // what was appended goes again: back to the longest length still in use – never while a header on disk may
        // still name those bytes (the old headers not back)
        if (!restored) Problems.error("cells", "Map store ${rec.data}: appended bytes not cut (headers not back; cut at the next join)")
        else for (n in touched) try {
            val f = fileOf(n); val keep = maxOf(cutTo[n] ?: 0L, rec.archives[n]?.length ?: 0L)
            if (f.length() > keep) java.io.RandomAccessFile(f, "rw").use { it.setLength(keep); it.fd.sync() }
        } catch (e2: Exception) { Problems.warn("cells", "Map store ${rec.data}/$n: appended bytes not cut (cut at the next join)", e2) }
        StoreLayout.Hidden.unhide(storeDir, number)
        throw e
    }
    // committed and shown: nothing undoes it any more – a failure from here on is reported, never a failed join
    committedTail(final.name) {
        afterCommit(add, remove, addIds, number, cur)
        Problems.trace("cells", trace.format(System.currentTimeMillis() - t0))
    }
    return result
}

/** After the commit (all three paths, captain 2026-12-04): [work] failing is reported; the join stays done. */
internal fun committedTail(gen: String, work: () -> Unit) {
    try { work() } catch (e: Exception) {
        Problems.error("cells", "Map store $gen is in use; tidying up after it failed (addresses, suggest files or clean-up)", e)
    }
}

/** Sets generation [g] aside (renamed `.bad`, then deleted) – false, reported, when it cannot be renamed. */
internal fun CellStore.setAside(g: Generation, why: String): Boolean {
    val aside = File(storeDir, g.dir.name + ".bad")
    aside.deleteRecursively()
    if (!g.dir.renameTo(aside)) { Problems.error("cells", "Map store ${g.dir.name} ($why) could not be set aside"); return false }
    changed()
    aside.deleteRecursively()
    return true
}

/**
 * The start-up redo failed for good (spec §9.11): every layout-2 generation on disk newer than the current one is
 * lost – set aside, its areas load again. One that cannot be renamed goes with the prune after the next commit.
 */
internal fun CellStore.setAsideUnredone() {
    val cur = current()?.number ?: 0
    for (g in listed()) if (g.number > cur && g.record != null) {
        Problems.error("cells", "Map store ${g.dir.name}: its headers could not be written; set aside (its new areas load again)")
        setAside(g, "headers not written")
    }
}

/**
 * Where [CellStore.rollback] goes back to: the newest generation on disk below [below] whose headers can be put back –
 * one whose cannot is set aside too, and so is every generation on disk newer than the one returned (never back to,
 * nor left behind, a generation that cannot be read right). Null: none left.
 */
internal fun CellStore.rollbackTarget(below: Int): Generation? {
    while (true) {
        val onDisk = listed()
        val target = onDisk.lastOrNull { it.number < below }
        for (g in onDisk) if (g.number > (target?.number ?: 0)) setAside(g, "newer than the one gone back to")
        if (target == null || redoOf(target)) return target
        if (!setAside(target, "headers not written")) return null
    }
}

/** Highest number of the store's folders matching [re] (group 1), also unfinished / set aside ones; 0 when none. */
internal fun CellStore.maxOnDisk(re: Regex): Int = storeDir.listFiles().orEmpty().maxOfOrNull { f ->
    re.matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 } ?: 0


/** The cells of a new generation: the kept ones and the added ones with their bytes. */
internal fun CellStore.cellsOf(kept: List<InstalledCell>, add: List<Download>, bytes: Map<CellId, Map<String, Long>>, now: Long,
                    cur: Generation?): List<InstalledCell> = (kept + add.map { d ->
    InstalledCell(d.manifest.cell, d.manifest.version, d.manifest.built, d.manifest.format,
        bytes[d.manifest.cell].orEmpty(), addressFileOf(d)?.length() ?: 0L, now, d.manifest.wayclass,
        d.manifest.files.associate { it.name to it.sha256 }, contentOf(d, cur))
}).sortedBy { it.id }

/** pois.geojson of a new generation into [tmp]: same ownership as the tiles, by point. */
internal fun CellStore.mergePois(tmp: File, cur: Generation?, region: Map<String, String>, keptIds: Set<CellId>, allIds: Set<CellId>,
                      add: List<Download>, files: MutableMap<String, Long>, bytes: HashMap<CellId, MutableMap<String, Long>>,
                      tell: (Long) -> Unit): Long {
    fun reused(d: Download): File? = if (d.reuse != null && POIS in d.reuse.names) cur?.dir?.let { File(it, POIS) } else null
    val inputs = ArrayList<GeoJsonMerge.Input>(); val owners = ArrayList<CellId?>()
    if (POIS in region) { inputs += GeoJsonMerge.Input(File(dataDir, POIS)) { lat, lon -> CellId.at(lat, lon)?.let { it !in allIds } ?: true }; owners += null }
    cur?.dir?.let { File(it, POIS) }?.takeIf { it.isFile && keptIds.isNotEmpty() }?.let { f ->
        // written by GeoJsonMerge itself: passed on as text, no tree (S10: 41 of 51 s)
        val cells = CellId.Finder() // the POIs lie cell by cell: the last cell's edges first (S10: 1.8 s)
        inputs += GeoJsonMerge.Input(f, own = true) { lat, lon -> cells.at(lat, lon)?.let { it in keptIds } ?: false }; owners += null
    }
    for (d in add) (reused(d) ?: File(d.dir, POIS)).takeIf { it.isFile }?.let { f ->
        val c = d.manifest.cell
        inputs += GeoJsonMerge.Input(f) { lat, lon -> CellId.at(lat, lon) == c }; owners += c
    }
    val pin = inputs.sumOf { it.file.length() }
    if (inputs.isNotEmpty()) {
        val out = File(tmp, POIS)
        val g0 = System.currentTimeMillis()
        val r = GeoJsonMerge.merge(inputs, out, { b -> tell(minOf(b, pin) * POI_MERGE_COST) }, fastPois)
        if (r.skipped > 0) Problems.warn("cells", "${r.skipped} points of interest without coordinates left out of the map")
        files[POIS] = out.length()
        part(POIS, tmp.name.removeSuffix(".tmp"), System.currentTimeMillis() - g0, null, out.length())
        r.bytesPerInput.forEachIndexed { i, b -> owners[i]?.let { c -> bytes.getOrPut(c) { HashMap() }[POIS] = b } }
    }
    return pin
}

/** After a generation became current: addresses, suggest files, clean-up. */
internal fun CellStore.afterCommit(add: List<Download>, remove: Set<CellId>, addIds: Set<CellId>, number: Int, cur: Generation?) {
    afterCommitTest?.invoke()
    // the cells' addresses go where the search reads them; only after the generation is active
    for (d in add) installAddresses(d)
    for (c in remove - addIds) deleteAddresses(c)
    for (d in add) installSuggest(d)
    for (c in remove - addIds) deleteSuggest(c)
    prune(keep = setOfNotNull(number, cur?.number, inUse))
}

/**
 * Today's full rewrite (the developer switch off: [layout2] false, the tile archives in the generation folder), also
 * the append path's compaction and fallback ([layout2] true: the tile archives into a NEW `data-` folder, never over
 * a file a generation refers to – spec §5). [why]: for the developer log.
 */
internal fun CellStore.rewrite(cur: Generation?, add: List<Download>, remove: Set<CellId>, now: Long,
                    progress: (Long, Long) -> Unit, t0: Long, layout2: Boolean, why: String): Generation {
    // a layout-2 generation is read through its recorded headers: make sure the files carry them (§4) – when they
    // cannot be written, its tiles would be read through another generation's directory: nothing is written
    if (cur != null && !redoOf(cur) && cur.record != null) throw StoreException(Txt.s(Res.string.maps_err_store_failed),
        IOException("headers of ${cur.dir.name} could not be written"))
    val addIds = add.map { it.manifest.cell }.toSet()
    /** The current generation's file a download takes [n] from, null when it brought its own. */
    fun reused(d: Download, n: String): File? = if (d.reuse != null && n in d.reuse.names) cur?.file(n) else null
    val kept = cur?.cells.orEmpty().filter { it.id !in remove && it.id !in addIds }
    val keptIds = kept.map { it.id }.toSet()
    val allIds = keptIds + addIds
    val region = if (allIds.isEmpty()) emptyMap() else regionFiles()
    val hasPackages = allIds.any { it.isPackage }
    // above every folder number on disk (also unreadable ones), so the rename below never meets an old folder; with
    // the append store on, never a number given before (§9.5: MapLibre keeps a header per path)
    val number = if (layout2) try { numbers.next(StoreLayout.Kind.G, maxOf(cur?.number ?: 0, maxOnDisk(GEN))) } catch (e: Exception) {
            throw StoreException(Txt.s(Res.string.maps_err_store_failed), e)
        }
        else maxOf(cur?.number ?: 0, storeDir.listFiles().orEmpty().maxOfOrNull { f ->
            GEN.matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 } ?: 0) + 1
    val tmp = File(storeDir, "%s%06d.tmp".format("g", number))
    val final = File(storeDir, "%s%06d".format("g", number))
    var data: File? = null
    var trace = ""
    val result = try {
        tmp.deleteRecursively()
        if (!tmp.mkdirs()) throw StoreException(Txt.s(Res.string.maps_err_store_not_writable),
            IOException("mkdirs failed: ${tmp.path}"))
        // space: the new generation is at most the sum of its inputs
        val need = rewriteNeed(cur, region, add)
        val free = freeSpace(storeDir)
        if (free < need) throw StoreException(Txt.s(Res.string.maps_err_store_space, need / MB, free / MB))
        val out0 = if (!layout2) tmp else File(storeDir, StoreLayout.dataName(numbers.next(StoreLayout.Kind.DATA, maxOnDisk(DATA_RE)))).also { d ->
            data = d
            d.deleteRecursively()
            if (!d.mkdirs()) throw StoreException(Txt.s(Res.string.maps_err_store_not_writable), IOException("mkdirs failed: ${d.path}"))
        }
        // the pieces' bytes: what [need] counts without the margin, the POI tiles by their cost ([poiWork]);
        // [inPieces] = the pieces that are in
        val poiEstimate = (cur?.file(PoiTiles.FILE)?.length() ?: 0L) + add.sumOf { File(it.dir, POIS).length() }
        val poiWork = poiJoin.poiTilesWork(cur, region, keptIds, add)
        // the POIs' GeoJSON is parsed and written again: it counts POI_MERGE_COST per byte (need counts it once)
        val poiMergeBytes = (cur?.dir?.let { File(it, POIS).length() } ?: 0L) + add.sumOf { File(it.dir, POIS).length() } +
            (if (POIS in region) File(dataDir, POIS).length() else 0L)
        val work = (need - MARGIN - poiEstimate + poiWork + (POI_MERGE_COST - 1) * poiMergeBytes).coerceAtLeast(1L)
        var inPieces = 0L
        var told = false
        fun tell(d: Long) { try { progress((inPieces + d).coerceAtMost(work), work) } catch (e: Exception) {
            // the join itself goes on; said once, not every few MB
            if (!told) { told = true; Problems.warn("cells", "Join progress not reported", e) }
        } }
        tell(0)
        val bytes = HashMap<CellId, MutableMap<String, Long>>()
        val files = LinkedHashMap<String, Long>()
        for (n in LAYERS) {
            val inputs = ArrayList<PmTiles.Input>()
            val owners = ArrayList<CellId?>() // per input: the added cell it carries (null = region / previous store)
            if (n in region) {
                inputs += PmTiles.Input(File(dataDir, n)) { z, x, y ->
                    if (hasPackages && z < CellId.Z) false else CellId.ofTile(z, x, y)?.let { it !in allIds } ?: true
                }
                owners += null
            }
            cur?.file(n)?.takeIf { it.isFile && keptIds.isNotEmpty() }?.let { f ->
                inputs += PmTiles.Input(f) { z, x, y -> CellId.ofTile(z, x, y)?.let { it in keptIds } ?: false }; owners += null
            }
            // an added cell's tiles: from its download, or – same file as the installed version – from the current generation
            for (d in add) (reused(d, n) ?: File(d.dir, n)).takeIf { it.isFile }?.let { f ->
                val c = d.manifest.cell
                inputs += PmTiles.Input(f) { z, x, y -> c.ownsTile(z, x, y) }; owners += c
            }
            if (inputs.isEmpty()) continue
            val out = File(out0, n)
            val bounds = boundsOf(allIds, inputs.zip(owners).filter { it.second == null && it.first.file.parentFile == dataDir }.map { it.first.file })
            val piece = inputs.sumOf { it.file.length() }
            val m0 = System.currentTimeMillis()
            val r = try { PmTiles.merge(inputs, out, bounds, mergedMetadata(inputs.map { it.file }), tileRun) { w -> tell(minOf(w, piece)) } }
            catch (e: PmTiles.IncompatibleException) { throw StoreException(Txt.s(Res.string.maps_err_store_incompatible), IOException(n, e)) }
            inPieces += piece; tell(0)
            if (r == null) continue
            val v0 = System.currentTimeMillis()
            files[n] = PmTiles.verify(out).let { out.length() }
            part(n, final.name, v0 - m0, System.currentTimeMillis() - v0, out.length(), "${r.copies} tiles in ${r.copyCalls} copies")
            r.bytesPerInput.forEachIndexed { i, b -> owners[i]?.let { c -> bytes.getOrPut(c) { HashMap() }[n] = b } }
        }
        // POIs: same ownership, by point
        inPieces += mergePois(tmp, cur, region, keptIds, allIds, add, files, bytes) { b -> tell(b) } * POI_MERGE_COST; tell(0)
        // POIs as vector tiles (PoiTiles): kept cells' tiles copied from the previous generation, the rest encoded
        // here. Robust first: a failure leaves the map with the GeoJSON POIs (style fallback), never without a map.
        val p0 = System.currentTimeMillis()
        val poiOut = File(out0, PoiTiles.FILE)
        val poiTilesFailed = try {
            poiJoin.poiTiles(tmp, cur, region, keptIds, allIds, add, poiOut) { d -> tell(minOf(d, poiWork)) }?.let { (size, per) ->
                files[PoiTiles.FILE] = size
                part(PoiTiles.FILE, final.name, System.currentTimeMillis() - p0, null, size)
                per.forEach { (c, b) -> bytes.getOrPut(c) { HashMap() }[PoiTiles.FILE] = b }
            }
            false
        } catch (e: Exception) {
            poiOut.delete()
            Problems.error("cells", "Map POIs could not be prepared as tiles; drawn the old way (more memory)", e)
            true
        }
        inPieces = work; tell(0)
        val cells = cellsOf(kept, add, bytes, now, cur)
        val record = data?.let { d ->
            StoreLayout.Record(d.name, ARCHIVES.filter { File(d, it).isFile && it in files }.associateWith { n ->
                File(d, n).let { f -> StoreLayout.Archive(f.length(), PmTilesAppend.readHeader(f)) }
            })
        }
        data?.let { AtomicFiles.syncDir(it) }
        val gen = Generation(number, final, cells, region, files, now, poiTilesFailed, PoiTiles.VERSION, record)
        // on disk before the folder becomes a generation: temp + fsync + rename – a cut write never leaves a renamed generation
        // with an empty store.json (emulator 2026-12-02, „g000020 unreadable“; backlog „store.json without fsync“)
        val f0 = System.currentTimeMillis()
        AtomicFiles.writeText(File(tmp, STORE_JSON), toJson(gen).toString(1))
        if (!tmp.renameTo(final)) throw StoreException(Txt.s(Res.string.maps_err_store_failed), IOException("rename ${tmp.name} failed"))
        // committed: from here on nothing throws a failed join (review 2026-12-04 – before, a failure in the clean-up
        // threw although the generation was current, and a layout-2 rewrite then deleted the data folder it names)
        // the generation's folder and the store's entry for it on disk too (captain 2026-12-04); reported, never thrown
        AtomicFiles.syncDir(final); AtomicFiles.syncDir(storeDir)
        changed()
        lastJoin = Join("rewrite: $why", number)
        trace = "Join part finish of ${final.name}: ${System.currentTimeMillis() - f0} ms (store.json, rename, folder syncs)"
        gen
    } catch (e: StoreException) {
        tmp.deleteRecursively(); data?.deleteRecursively(); throw e
    } catch (e: Exception) {
        tmp.deleteRecursively(); data?.deleteRecursively()
        val low = freeSpace(storeDir) < MARGIN
        throw StoreException(if (low) Txt.s(Res.string.maps_err_store_low) else Txt.s(Res.string.maps_err_store_failed), e)
    }
    committedTail(final.name) {
        Problems.trace("cells", trace)
        afterCommit(add, remove, addIds, number, cur)
        // the cost of each generation in the event log (a whole region is rewritten per generation)
        Problems.trace("cells", "Generation ${final.name}: rewrite ($why${data?.let { ", into ${it.name}" } ?: ""}), " +
            "+${add.size} −${(remove - addIds).size} cells (${result.cells.size} total), " +
            "${result.files.values.sum() / MB} MB written in ${System.currentTimeMillis() - t0} ms (POIs ${(result.files[POIS] ?: 0L) / MB} MB)")
    }
    return result
}
