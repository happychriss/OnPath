package com.onpath.app.cells

import com.onpath.app.debug.Problems
import java.io.File

/** [west, south, east, north] of the region package's base map in [dataDir] ([get]; null without one) – read once per file version (moved out of [MapCells]). */
internal class RegionBounds(private val dataDir: File) {
    private var cached: Pair<String, DoubleArray?>? = null

    fun get(): DoubleArray? {
        val base = File(dataDir, "base.pmtiles")
        if (!base.isFile) return null
        val key = "${base.length()}:${base.lastModified()}"
        cached?.let { if (it.first == key) return it.second }
        val b = try { PmTiles.Reader(base).use { r -> r.header.let { h -> doubleArrayOf(h.minLonE7 / 1e7, h.minLatE7 / 1e7, h.maxLonE7 / 1e7, h.maxLatE7 / 1e7) } } }
            catch (e: Exception) { Problems.warn("cells", "Region map bounds unreadable", e); null }
        cached = key to b
        return b
    }
}
