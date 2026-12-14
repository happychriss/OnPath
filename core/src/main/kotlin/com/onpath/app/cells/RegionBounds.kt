package com.onpath.app.cells

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import java.io.File

/**
 * Where the region package's base map in [dataDir] really is a map: its box ([get]) and the cells it has detail tiles in
 * ([covers]) – read once per file version. A file that is broken, or holds no detail tile (a world overview, the tests'
 * placeholder), is no map anywhere: the downloaded areas load as without it, said once in Problems (field 2026-12-13, Chriss'
 * Pixel 7: one empty world tile counted as „there is a map here“ everywhere, no area was loaded and nothing said why).
 */
internal class RegionBounds(private val dataDir: File) {
    /** [box] = west, south, east, north; [cells] = the covered cells as ranges of [PmTiles] tile ids at zoom [CellId.Z], sorted. */
    private class Cover(val box: DoubleArray, val cells: List<LongRange>)
    private var cached: Pair<String, Cover?>? = null

    /** The package's box, or null without a usable one. */
    fun get(): DoubleArray? = cover()?.box

    /** [p]'s cell has detail tiles in the package, and [p] lies in its box. */
    fun covers(p: GeoPoint): Boolean {
        val c = cover() ?: return false
        if (p.lon < c.box[0] || p.lat < c.box[1] || p.lon > c.box[2] || p.lat > c.box[3]) return false
        val id = CellId.at(p)?.let { PmTiles.zxyToTileId(it.z, it.x, it.y) } ?: return false
        val i = c.cells.binarySearch { r -> if (id < r.first) 1 else if (id > r.last) -1 else 0 }
        return i >= 0
    }

    private fun cover(): Cover? {
        val base = File(dataDir, "base.pmtiles")
        if (!base.isFile) return null
        val key = "${base.length()}:${base.lastModified()}"
        cached?.let { if (it.first == key) return it.second }
        val c = try { PmTiles.Reader(base).use { r -> read(r) } }
            catch (e: Exception) { Problems.warn("cells", "Map package unreadable; it counts as no map here, areas load as without it", e); null }
        cached = key to c
        return c
    }

    private fun read(r: PmTiles.Reader): Cover? {
        val cells = ArrayList<LongRange>(); val entries = r.entries()
        for (z in DETAIL_ZOOM..r.header.maxZoom) {
            // tile ids follow the Hilbert curve: a tile's cell is its place in the zoom, divided by 4 per zoom step
            val start = PmTiles.zoomStart(z); val end = PmTiles.zoomStart(z + 1); val shift = 2 * (z - CellId.Z); val first = PmTiles.zoomStart(CellId.Z)
            for (e in entries) {
                val from = maxOf(e.tileId, start); val to = minOf(e.tileId + e.runLength, end) - 1
                if (from <= to) cells += (first + ((from - start) shr shift))..(first + ((to - start) shr shift))
            }
        }
        if (cells.isEmpty()) {
            Problems.warn("cells", "Map package without a detailed map (zoom ${r.header.minZoom}–${r.header.maxZoom}, ${r.file.length()} bytes); it counts as no map here, areas load as without it")
            return null
        }
        return r.header.let { h -> Cover(doubleArrayOf(h.minLonE7 / 1e7, h.minLatE7 / 1e7, h.maxLonE7 / 1e7, h.maxLatE7 / 1e7), joined(cells)) }
    }

    /** Sorted, touching and overlapping ranges in one. */
    private fun joined(ranges: List<LongRange>): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (r in ranges.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) out[out.size - 1] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }

    private companion object {
        /** From this zoom a tile is the detailed map (the region build writes z0–14, the overview in the APK ends far below). */
        const val DETAIL_ZOOM = 12
    }
}

/** The region package's map layers that open ([CellStore.regionFiles], asked often: each file version is looked at once, a broken one said once). */
internal class RegionLayers {
    /** name → its version and whether it opens. */
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Boolean>>()

    fun opens(f: File, version: String): Boolean {
        seen[f.name]?.let { if (it.first == version) return it.second }
        val ok = try { PmTiles.Reader(f).use { it.entries() }; true } catch (e: Exception) {
            Problems.warn("cells", "${f.name} of the map package is broken; left out of the map", e); false
        }
        seen[f.name] = version to ok
        return ok
    }
}
