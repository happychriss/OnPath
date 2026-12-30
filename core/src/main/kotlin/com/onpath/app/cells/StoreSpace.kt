package com.onpath.app.cells

import java.io.File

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
