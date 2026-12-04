package com.onpath.app.cells

import com.onpath.app.cells.CellStore.Companion.POIS
import com.onpath.app.cells.CellStore.Companion.POI_COST
import com.onpath.app.cells.CellStore.Download
import com.onpath.app.cells.CellStore.Generation
import java.io.Closeable
import java.io.File

/**
 * The POI tiles of a new map store generation ([CellStore.apply]): which GeoJSON is encoded as tiles, which tiles are
 * taken from the previous generation, and what that costs in the join's progress (moved out of CellStore, 2026-12-03).
 */
internal class PoiTilesJoin(private val dataDir: File) {
    /**
     * Writes [out] (default [tmp]/pois.pmtiles; the layout-2 rewrite: its data folder). Inputs like the tile layers: the
     * region package's POIs outside every cell, the kept cells' tiles of the previous generation (its GeoJSON when it has
     * no tiles yet), each added cell's GeoJSON. Returns (file size, bytes per added cell), null when there are no POIs.
     */
    fun poiTiles(tmp: File, cur: Generation?, region: Map<String, String>, keptIds: Set<CellId>, allIds: Set<CellId>,
                 add: List<Download>, out: File = File(tmp, PoiTiles.FILE), progress: (Long) -> Unit = {}): Pair<Long, Map<CellId, Long>>? {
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
            val prev = cur?.takeIf { keptIds.isNotEmpty() }
            // tiles of an older PoiTiles.VERSION are encoded again from the previous generation's GeoJSON
            val prevTiles = prev?.file(PoiTiles.FILE)?.takeIf { it.isFile && (cur.poiTilesVersion) >= PoiTiles.VERSION }
            if (prevTiles != null) {
                inputs += PmTiles.Input(prevTiles) { z, x, y -> CellId.ofTile(z, x, y)?.let { it in keptIds } ?: false }; owners += null
            } else prev?.let { File(it.dir, POIS) }?.takeIf { it.isFile }?.let { f ->
                encode(f) { lat, lon -> CellId.at(lat, lon)?.let { it in keptIds } ?: false }
                    ?.let { inputs += PmTiles.Input(it) { _, _, _ -> true }; owners += null }
            }
            for (d in add) {
                val c = d.manifest.cell
                val own = File(d.dir, POIS).takeIf { it.isFile }
                // POIs left to the installed version: its tiles of the previous generation, as for a kept cell
                val prevOf = if (own == null && d.reuse != null && POIS in d.reuse.names) cur else null
                val tiles = prevOf?.file(PoiTiles.FILE)?.takeIf { it.isFile && (cur?.poiTilesVersion ?: 0) >= PoiTiles.VERSION }
                if (tiles != null) { inputs += PmTiles.Input(tiles) { z, x, y -> c.ownsTile(z, x, y) }; owners += c }
                else (own ?: prevOf?.let { File(it.dir, POIS) }?.takeIf { it.isFile })?.let { f ->
                    encode(f) { lat, lon -> CellId.at(lat, lon) == c }
                        ?.let { inputs += PmTiles.Input(it) { z, x, y -> c.ownsTile(z, x, y) }; owners += c }
                }
            }
            if (inputs.isEmpty()) return null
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

    /** The encoded inputs of an append ([appendInputs]); closing deletes their part files. */
    class AppendInputs(val inputs: List<Pair<PmTiles.Input, CellId?>>, private val files: List<File>, private val work: File) : Closeable {
        override fun close() { work.deleteRecursively(); files.forEach { it.delete() } }
    }

    /**
     * The POI tiles an append adds (spec §2, §9.1): the region package's POIs inside [freed] (cells removed, the region
     * owns them again; owner null) and each added cell's own POIs (owner the cell). Encoded into part files in [tmp].
     * POIs left to the installed version add nothing – their tiles stay in the archive.
     */
    fun appendInputs(tmp: File, freed: Set<CellId>, allIds: Set<CellId>, add: List<Download>,
                     progress: (Long) -> Unit = {}): AppendInputs {
        val work = File(tmp, ".poi-work")
        val parts = ArrayList<File>()
        val out = ArrayList<Pair<PmTiles.Input, CellId?>>()
        var done = 0L
        fun encode(src: File, keep: (Double, Double) -> Boolean): File? {
            val f = File(tmp, ".poi-part-${parts.size}.pmtiles").also { parts += it }
            val cost = src.length() * POI_COST
            val r = PoiTiles.build(listOf(PoiTiles.Input(src, keep)), f, work) { x -> progress(done + (x * cost).toLong()) }
            done += cost; progress(done)
            return r?.let { f }
        }
        try {
            if (freed.isNotEmpty()) File(dataDir, POIS).takeIf { it.isFile }?.let { src ->
                encode(src) { lat, lon -> CellId.at(lat, lon)?.let { it in freed && it !in allIds } ?: false }
                    ?.let { out += PmTiles.Input(it) { _, _, _ -> true } to null }
            }
            for (d in add) {
                val c = d.manifest.cell
                val own = File(d.dir, POIS).takeIf { it.isFile } ?: continue
                encode(own) { lat, lon -> CellId.at(lat, lon) == c }?.let { out += PmTiles.Input(it) { z, x, y -> c.ownsTile(z, x, y) } to c }
            }
            return AppendInputs(out, parts, work)
        } catch (e: Exception) {
            work.deleteRecursively(); parts.forEach { it.delete() }
            throw e
        }
    }

    /**
     * The POI tiles' share of a join, in the units of [apply]'s progress (bytes): every GeoJSON [poiTiles] will encode
     * counts [POI_COST] per byte, tiles copied from the previous generation once. Mirrors [poiTiles]' choice of inputs.
     */
    fun poiTilesWork(cur: Generation?, region: Map<String, String>, keptIds: Set<CellId>, add: List<Download>): Long {
        val tilesOk = (cur?.poiTilesVersion ?: 0) >= PoiTiles.VERSION
        val prev = cur?.takeIf { keptIds.isNotEmpty() }
        var w = if (POIS in region) File(dataDir, POIS).length() * POI_COST else 0L
        prev?.let { g -> w += g.file(PoiTiles.FILE).takeIf { it.isFile && tilesOk }?.length() ?: (File(g.dir, POIS).length() * POI_COST) }
        for (dl in add) {
            val own = File(dl.dir, POIS).takeIf { it.isFile }
            w += own?.length()?.times(POI_COST) ?: if (dl.reuse != null && POIS in dl.reuse.names && cur != null)
                (cur.file(PoiTiles.FILE).takeIf { it.isFile && tilesOk }?.length() ?: (File(cur.dir, POIS).length() * POI_COST)) else 0L
        }
        return w
    }
}
