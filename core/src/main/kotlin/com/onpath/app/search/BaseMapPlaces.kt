package com.onpath.app.search

import com.onpath.app.cells.Mvt
import com.onpath.app.cells.PmTiles
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import java.io.File
import java.io.RandomAccessFile

/**
 * Reads peaks, passes and place names (towns, villages, hamlets) from the base map (base.pmtiles,
 * OpenMapTiles schema, layers "mountain_peak" and "place") – pois.geojson has neither.
 * Scans the highest zoom level once (≈1–2 s on a phone for a region); the result is cached by
 * [OfflineIndex]. Minimal PMTiles v3 + Mapbox Vector Tile decoding, points only, no dependencies.
 */
object BaseMapPlaces {

    /** One extracted named point: name and second name in the app's language ([PlaceNames]), every other name, kind, class, elevation. */
    data class Item(val name: String, val alt: List<String>, val kind: String, val sub: String?, val lat: Double, val lon: Double, val ele: Int?,
                    val second: String? = null)

    private val PLACE_CLASSES = setOf("city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter",
        "isolated_dwelling", "locality")
    private val OTHER_NAMES = listOf("name", "name:de", "name_de", "name:it", "name_int", "name_en", "name:latin")

    fun read(file: File): List<Item> = readGrouped(file) { _, _, _ -> Unit }[Unit].orEmpty()

    /**
     * Like [read], but per group: [group] maps a tile (z, x, y of the highest zoom) to its group (e.g. the map area
     * that owns it) or null (tile not read at all – only the wanted areas' tiles are decoded). Deduplicated per group.
     */
    fun <K : Any> readGrouped(file: File, group: (Int, Int, Int) -> K?): Map<K, List<Item>> {
        val out = HashMap<K, ArrayList<Item>>()
        forEachMaxZoomTile(file, group) { tile, z, x, y, k ->
            try { decodeTile(tile, z, x, y, out.getOrPut(k) { ArrayList() }) } catch (ex: Exception) {
                Problems.warn("search", "Base map tile not decodable; its places are missing from search", ex)
            }
        }
        return out.mapValues { dedupe(it.value) }
    }

    /** One trail-name piece from overlays.pmtiles (layer "trailnames", t = "n"): name, a point on it, whole length, its names as in [Item]. */
    data class TrailName(val name: String, val lat: Double, val lon: Double, val len: Double, val alt: List<String> = emptyList(), val second: String? = null)

    /**
     * Trail names from a format-2 overlays.pmtiles (map package without trailnames.geojson): every t = "n" line piece
     * of the highest zoom, placed at its middle vertex (pieces whose middle lies in the tile buffer belong to the
     * neighbour tile). The caller merges pieces of one name. Never throws for a broken tile (logged, skipped).
     */
    fun readTrailNames(file: File): List<TrailName> = readTrailNamesGrouped(file) { _, _, _ -> Unit }[Unit].orEmpty()

    /** [readTrailNames] per group of tiles (see [readGrouped]). */
    fun <K : Any> readTrailNamesGrouped(file: File, group: (Int, Int, Int) -> K?): Map<K, List<TrailName>> {
        val out = HashMap<K, ArrayList<TrailName>>()
        forEachMaxZoomTile(file, group) { tile, z, x, y, k ->
            try { decodeTrailNames(tile, z, x, y, out.getOrPut(k) { ArrayList() }) } catch (ex: Exception) {
                Problems.warn("search", "Overlay tile not decodable; its trail names are missing from search", ex)
            }
        }
        return out
    }

    /**
     * Calls [onTile] with every tile of the file's highest zoom (decompressed MVT bytes, z, x, y, group) whose [group]
     * is not null; other tiles are not even read. MVT files only.
     */
    private fun <K : Any> forEachMaxZoomTile(file: File, group: (Int, Int, Int) -> K?, onTile: (ByteArray, Int, Int, Int, K) -> Unit) {
        if (!file.isFile) return
        RandomAccessFile(file, "r").use { raf ->
            val h = ByteArray(127)
            raf.readFully(h)
            if (String(h, 0, 7, Charsets.US_ASCII) != "PMTiles" || h[7].toInt() != 3) return
            fun u64(o: Int): Long { var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (h[o + i].toLong() and 0xff); return v }
            val rootOff = u64(8); val rootLen = u64(16)
            val leafOff = u64(40); val dataOff = u64(56)
            val internalComp = h[97].toInt(); val tileComp = h[98].toInt(); val tileType = h[99].toInt()
            val maxZoom = h[101].toInt()
            if (tileType != 1) return // not MVT
            val z = maxZoom
            val zStart = PmTiles.zoomStart(z); val zEnd = PmTiles.zoomStart(z + 1)
            fun readBytes(off: Long, len: Long): ByteArray { val b = ByteArray(len.toInt()); raf.seek(off); raf.readFully(b); return b }
            fun walk(off: Long, len: Long, depth: Int) {
                if (depth > 4) return
                val dir = PmTiles.decodeDirectory(PmTiles.decompress(readBytes(off, len), internalComp))
                for (e in dir) {
                    if (e.runLength == 0L) { walk(leafOff + e.offset, e.length, depth + 1); continue }
                    if (e.tileId + e.runLength <= zStart || e.tileId >= zEnd) continue
                    val wanted = ArrayList<Pair<Triple<Int, Int, Int>, K>>()
                    for (id in maxOf(e.tileId, zStart) until minOf(e.tileId + e.runLength, zEnd)) {
                        val t = PmTiles.tileIdToZxy(id)
                        group(t.first, t.second, t.third)?.let { wanted += t to it }
                    }
                    if (wanted.isEmpty()) continue
                    val tile = try { PmTiles.decompress(readBytes(dataOff + e.offset, e.length), tileComp) } catch (ex: Exception) {
                        Problems.warn("search", "Map tile (${file.name}) unreadable; its names are missing from search", ex); continue
                    }
                    for ((t, k) in wanted) onTile(tile, t.first, t.second, t.third, k)
                }
            }
            walk(rootOff, rootLen, 0)
        }
    }

    /** Trail-name lines (layer "trailnames", t = "n") of one tile → [out]. */
    fun decodeTrailNames(b: ByteArray, z: Int, x: Int, y: Int, out: MutableList<TrailName>) =
        Mvt.features(b, setOf("trailnames"), Mvt.LINE) { f ->
            if (f.props["t"] != "n") return@features
            val names = PlaceNames.of(f.props) ?: return@features
            val pts = f.parts().firstOrNull() ?: return@features // one part is enough for a search point
            val (px, py) = pts[pts.size / 2]
            if (f.inBuffer(px, py)) return@features // middle in the buffer: neighbour's piece
            out += TrailName(names.shown, f.lat(py, y, z), f.lon(px, x, z), (f.props["len"] as? Number)?.toDouble() ?: 0.0,
                PlaceNames.others(f.props, names), names.second)
        }

    /** Same name within 300 m (tile buffers, bilingual duplicates): keep one. */
    fun dedupe(items: List<Item>): List<Item> {
        val byName = HashMap<String, MutableList<Item>>()
        val out = ArrayList<Item>()
        for (it in items) {
            val list = byName.getOrPut(SearchText.normalize(it.name) + "|" + it.kind) { ArrayList() }
            if (list.none { o -> Geo.distance(o.lat, o.lon, it.lat, it.lon) < 300.0 }) { list += it; out += it }
        }
        return out
    }

    /** The places and peaks of one tile → [out]. */
    fun decodeTile(b: ByteArray, z: Int, x: Int, y: Int, out: MutableList<Item>) =
        Mvt.features(b, setOf("place", "mountain_peak"), Mvt.POINT) { f ->
            val (px, py) = f.point() ?: return@features
            if (f.inBuffer(px, py)) return@features // belongs to a neighbour
            toItem(f.props, f.layer == "mountain_peak", f.lon(px, x, z), f.lat(py, y, z))?.let { out += it }
        }

    private fun toItem(p: Map<String, Any?>, isPeak: Boolean, lon: Double, lat: Double): Item? {
        fun s(k: String) = (p[k] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val cls = s("class") ?: return null
        val (kind, sub) = if (isPeak) when (cls) {
            "peak", "volcano" -> "peak" to null
            "saddle" -> "saddle" to null
            else -> return null
        } else if (cls in PLACE_CLASSES) "place" to cls else return null
        val names = PlaceNames.of(p) ?: return null
        // found by every name the map knows, whatever the app's language
        val alt = OTHER_NAMES.mapNotNull { s(it) }.distinct().filter { it != names.shown }
        val ele = (p["ele"] as? Number)?.toInt()
        return Item(names.shown, alt, kind, sub, lat, lon, ele, names.second)
    }
}
