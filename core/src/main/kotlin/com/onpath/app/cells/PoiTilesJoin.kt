package com.onpath.app.cells

import com.onpath.app.cells.CellStore.Companion.POIS
import com.onpath.app.cells.CellStore.Companion.POI_COST
import com.onpath.app.cells.CellStore.Download
import com.onpath.app.cells.CellStore.Generation
import java.io.File

/**
 * The POI tiles of a new map store generation ([CellStore.apply]): which GeoJSON is encoded as tiles, which tiles are
 * taken from the previous generation, and what that costs in the join's progress (split out of CellStore).
 */
internal class PoiTilesJoin(private val dataDir: File) {
    /** The rewrite ended because something more urgent came ([CellStore.apply]'s stop): the map is as before. */
    class Stopped : CellStore.StoreException("stopped for something more urgent")

    /**
     * True when the previous generation's tiles are copied: they are of this [PoiTiles.VERSION], or an area comes or goes and they
     * are good enough to draw meanwhile ([KEEP_FROM]) – after an app update nobody waits for a new area until the signs of all the
     * others are written again (about a second each); that happens on its own later ([CellStore.needsPoiTiles]).
     */
    private fun copies(cur: Generation?, keptIds: Set<CellId>, add: List<Download>): Boolean {
        if (cur == null || !File(cur.dir, PoiTiles.FILE).isFile) return false
        val changes = add.isNotEmpty() || keptIds.size < cur.cells.size
        return cur.poiTilesVersion >= if (changes) KEEP_FROM else PoiTiles.VERSION
    }

    /** [PoiTiles.VERSION] of the generation [poiTiles] writes: the older one while it holds copied older tiles. */
    fun versionAfter(cur: Generation?, keptIds: Set<CellId>, add: List<Download>): Int =
        if (cur != null && copies(cur, keptIds, add) && (keptIds.isNotEmpty() || add.any { d -> d.reuse?.names?.contains(POIS) == true }))
            minOf(cur.poiTilesVersion, PoiTiles.VERSION) else PoiTiles.VERSION

    /**
     * Writes [tmp]/pois.pmtiles. Inputs like the tile layers: the region package's POIs outside every cell, the kept
     * cells' tiles of the previous generation (its GeoJSON when it has no tiles yet), each added cell's GeoJSON.
     * Returns (file size, bytes per added cell), null when there are no POIs.
     */
    fun poiTiles(tmp: File, cur: Generation?, region: Map<String, String>, keptIds: Set<CellId>, allIds: Set<CellId>,
                         add: List<Download>, progress: (Long) -> Unit = {}): Pair<Long, Map<CellId, Long>>? {
        val work = File(tmp, ".poi-work")
        val inputs = ArrayList<PmTiles.Input>()
        val owners = ArrayList<CellId?>()
        val parts = ArrayList<File>()
        var done = 0L // in [poiTilesWork]'s units: each GeoJSON encoded counts POI_COST per byte
        fun encode(src: File, keep: (Double, Double) -> Boolean): File? {
            val f = File(tmp, ".poi-part-${parts.size}.pmtiles").also { parts += it }
            val cost = src.length() * POI_COST
            val r = PoiTiles.build(listOf(PoiTiles.Input(src, keep)), f, work) { x -> progress(done + (x * cost).toLong()) }
            done += cost; progress(done)
            return r?.let { f }
        }
        try {
            if (POIS in region) encode(File(dataDir, POIS)) { lat, lon -> CellId.at(lat, lon)?.let { it !in allIds } ?: false }
                ?.let { inputs += PmTiles.Input(it) { _, _, _ -> true }; owners += null }
            val prev = cur?.dir?.takeIf { keptIds.isNotEmpty() }
            // tiles too old to keep ([copies]) are encoded again from the previous generation's GeoJSON
            val prevTiles = prev?.let { File(it, PoiTiles.FILE) }?.takeIf { copies(cur, keptIds, add) }
            if (prevTiles != null) {
                inputs += PmTiles.Input(prevTiles) { z, x, y -> CellId.ofTile(z, x, y)?.let { it in keptIds } ?: false }; owners += null
            } else prev?.let { File(it, POIS) }?.takeIf { it.isFile }?.let { f ->
                encode(f) { lat, lon -> CellId.at(lat, lon)?.let { it in keptIds } ?: false }
                    ?.let { inputs += PmTiles.Input(it) { _, _, _ -> true }; owners += null }
            }
            for (d in add) {
                val c = d.manifest.cell
                val own = File(d.dir, POIS).takeIf { it.isFile }
                // POIs left to the installed version: its tiles of the previous generation, as for a kept cell
                val prevOf = if (own == null && d.reuse != null && POIS in d.reuse.names) cur?.dir else null
                val tiles = prevOf?.let { File(it, PoiTiles.FILE) }?.takeIf { copies(cur, keptIds, add) }
                if (tiles != null) { inputs += PmTiles.Input(tiles) { z, x, y -> c.ownsTile(z, x, y) }; owners += c }
                else (own ?: prevOf?.let { File(it, POIS) }?.takeIf { it.isFile })?.let { f ->
                    encode(f) { lat, lon -> CellId.at(lat, lon) == c }
                        ?.let { inputs += PmTiles.Input(it) { z, x, y -> c.ownsTile(z, x, y) }; owners += c }
                }
            }
            if (inputs.isEmpty()) return null
            val out = File(tmp, PoiTiles.FILE)
            val r = PmTiles.merge(inputs, out, metadataJson = PoiTiles.METADATA) ?: return null
            val size = PmTiles.verify(out).let { out.length() }
            val per = HashMap<CellId, Long>()
            r.bytesPerInput.forEachIndexed { i, b -> owners[i]?.let { per[it] = b } }
            return size to per
        } finally {
            work.deleteRecursively()
            parts.forEach { it.delete() }
        }
    }

    /**
     * The POI tiles' share of a join, in the units of [apply]'s progress (bytes): every GeoJSON [poiTiles] will encode
     * counts [POI_COST] per byte, tiles copied from the previous generation once. Mirrors [poiTiles]' choice of inputs.
     */
    fun poiTilesWork(cur: Generation?, region: Map<String, String>, keptIds: Set<CellId>, add: List<Download>): Long {
        val tilesOk = copies(cur, keptIds, add)
        val prev = cur?.dir?.takeIf { keptIds.isNotEmpty() }
        var w = if (POIS in region) File(dataDir, POIS).length() * POI_COST else 0L
        prev?.let { d -> w += File(d, PoiTiles.FILE).takeIf { it.isFile && tilesOk }?.length() ?: (File(d, POIS).length() * POI_COST) }
        for (dl in add) {
            val own = File(dl.dir, POIS).takeIf { it.isFile }
            w += own?.length()?.times(POI_COST) ?: if (dl.reuse != null && POIS in dl.reuse.names && cur != null)
                (File(cur.dir, PoiTiles.FILE).takeIf { it.isFile && tilesOk }?.length() ?: (File(cur.dir, POIS).length() * POI_COST)) else 0L
        }
        return w
    }

    private companion object {
        /** Oldest [PoiTiles.VERSION] whose tiles this app's style still draws right: 3 = every kind from z13 (lifts by their kind only since 6). */
        const val KEEP_FROM = 3
    }
}

/** How much free space [CellStore] needs: each join and each removal writes the whole store once more beside the old one. */
internal class StoreSpace(private val dataDir: File, private val freeSpace: (File) -> Long) {
    /** Bytes of everything a new generation is written from: the region package, the current generation, the downloads [add]. */
    fun inputBytes(cur: CellStore.Generation?, region: Map<String, String>, add: List<CellStore.Download>): Long =
        (CellStore.LAYERS + CellStore.POIS).sumOf { n ->
            (if (n in region) File(dataDir, n).length() else 0L) + (cur?.dir?.let { File(it, n).length() } ?: 0L) + add.sumOf { File(it.dir, n).length() }
            // POI tiles: the previous ones + about the size of the new cells' GeoJSON
        } + (cur?.dir?.let { File(it, PoiTiles.FILE).length() } ?: 0L) + add.sumOf { File(it.dir, CellStore.POIS).length() }

    /**
     * Free space [CellStore.apply] needs: the new generation is at most the sum of its inputs, less what the removed cells hold – a full
     * phone must be able to delete maps. Nothing left in the store = nothing to write.
     */
    fun needed(cur: CellStore.Generation?, region: Map<String, String>, keptIds: Set<CellId>, addIds: Set<CellId>, add: List<CellStore.Download>): Long {
        if (keptIds.isEmpty() && addIds.isEmpty()) return 0L
        val gone = cur?.cells.orEmpty().filter { it.id !in keptIds && it.id !in addIds }.sumOf { it.bytes.values.sum() }
        return (inputBytes(cur, region, add) - gone).coerceAtLeast(0L) + CellStore.MARGIN
    }

    /**
     * Room for a newer version [m] of an installed cell that comes by itself ([NewerMaps]): its download without the [reused] bytes,
     * and then the join of it and of [waiting] (downloaded already) – a join writes the whole store once more beside the old one.
     */
    fun roomForNewer(root: File, cur: CellStore.Generation?, region: Map<String, String>, m: CellManifest, reused: Long, waiting: List<CellStore.Download>): Boolean {
        val load = (m.totalSize - reused).coerceAtLeast(0L)
        val join = needed(cur, region, cur?.cellIds.orEmpty(), emptySet(), waiting) + load + (m.files.firstOrNull { it.name == CellStore.POIS }?.size ?: 0L)
        return freeSpace(root) >= load + join
    }
}
