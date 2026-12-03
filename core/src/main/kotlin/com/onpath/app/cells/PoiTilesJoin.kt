package com.onpath.app.cells

import com.onpath.app.cells.CellStore.Companion.POIS
import com.onpath.app.cells.CellStore.Companion.POI_COST
import com.onpath.app.cells.CellStore.Download
import com.onpath.app.cells.CellStore.Generation
import java.io.File

/**
 * The POI tiles of a new map store generation ([CellStore.apply]): which GeoJSON is encoded as tiles, which tiles are
 * taken from the previous generation, and what that costs in the join's progress (moved out of CellStore, 2026-12-03).
 */
internal class PoiTilesJoin(private val dataDir: File) {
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
            // tiles of an older PoiTiles.VERSION are encoded again from the previous generation's GeoJSON
            val prevTiles = prev?.let { File(it, PoiTiles.FILE) }?.takeIf { it.isFile && (cur?.poiTilesVersion ?: 0) >= PoiTiles.VERSION }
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
                val tiles = prevOf?.let { File(it, PoiTiles.FILE) }?.takeIf { it.isFile && (cur?.poiTilesVersion ?: 0) >= PoiTiles.VERSION }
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
        val tilesOk = (cur?.poiTilesVersion ?: 0) >= PoiTiles.VERSION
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
}
