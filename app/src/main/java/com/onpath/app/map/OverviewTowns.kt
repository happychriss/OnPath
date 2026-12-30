package com.onpath.app.map

import android.content.Context
import com.onpath.app.cells.Mvt
import com.onpath.app.cells.PmTiles
import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.PlaceNames
import java.io.IOException

/**
 * Larger towns of the world overview map in the APK ([Overview], `overview/base.pmtiles`: Natural Earth populated
 * places in the OpenMapTiles `place` layer, class `city`; tools/overview_names.py) – to name a map area that loads in the
 * background ("near Ravensburg") when the app knows no better name. Read once, off the main thread; pure apart from
 * [load], unit-tested.
 */
object OverviewTowns {
    data class Town(val name: String, val lat: Double, val lon: Double, val rank: Int)

    /** A town farther than this from an area's centre does not name it. */
    const val MAX_M = 60_000.0

    /** The towns of the bundled overview; empty when the build has none. Blocking (≈ 3 MB read) – call off the main thread. */
    fun load(context: Context): List<Town> {
        if ("base.pmtiles" !in Overview.bundled(context)) return emptyList()
        return context.assets.open("${Overview.ASSET_DIR}/base.pmtiles").use { parse(it.readBytes()) }
    }

    /** The nearest town to [p] within [maxM], or null. */
    fun nearest(towns: List<Town>, p: GeoPoint, maxM: Double = MAX_M): Town? {
        var best: Town? = null; var bestD = maxM
        for (t in towns) {
            val d = Geo.distance(p.lat, p.lon, t.lat, t.lon)
            if (d <= bestD) { best = t; bestD = d }
        }
        return best
    }

    /** Every place (not country) of the last zoom level of the PMTiles archive [b], named as the map shows it: the local name, where the overview has none the app's language. */
    fun parse(b: ByteArray): List<Town> {
        val h = PmTiles.Header.parse(b.copyOf(PmTiles.HEADER_SIZE))
        fun slice(off: Long, len: Long): ByteArray {
            if (off < 0 || len < 0 || off + len > b.size) throw IOException("overview map truncated")
            return b.copyOfRange(off.toInt(), (off + len).toInt())
        }
        val entries = ArrayList<PmTiles.Entry>()
        fun walk(off: Long, len: Long, depth: Int) {
            if (depth > 4) throw IOException("overview map: directories nested too deep")
            for (e in PmTiles.decodeDirectory(PmTiles.decompress(slice(off, len), h.internalCompression))) {
                if (e.runLength == 0L) walk(h.leafOffset + e.offset, e.length, depth + 1) else entries += e
            }
        }
        walk(h.rootOffset, h.rootLength, 0)
        val z = h.maxZoom
        val lang = com.onpath.strings.Txt.language()
        val first = PmTiles.zoomStart(z); val last = PmTiles.zoomStart(z + 1)
        val out = LinkedHashMap<String, Town>()
        for (e in entries) {
            if (e.tileId + e.runLength <= first || e.tileId >= last) continue
            val places = ArrayList<Mvt.Feature>()
            Mvt.features(PmTiles.decompress(slice(h.dataOffset + e.offset, e.length), h.tileCompression), setOf("place"), Mvt.POINT) {
                if (it.props["class"] != "country") places += it
            }
            if (places.isEmpty()) continue
            for (i in 0 until e.runLength) {
                val (tz, x, y) = PmTiles.tileIdToZxy(e.tileId + i)
                if (tz != z) continue
                for (pt in places) {
                    val (px, py) = pt.point() ?: continue
                    if (pt.inBuffer(px, py)) continue // a neighbour's
                    val local = if ("name:latin" in pt.props) PlaceNames.of(pt.props, lang)?.shown else null
                    val name = (local ?: PlaceNames.own(pt.props, lang) ?: PlaceNames.tag(pt.props, "name")) ?: continue
                    val lon = pt.lon(px, x, z)
                    val lat = pt.lat(py, y, z)
                    val rank = (pt.props["rank"] as? Number)?.toInt() ?: 99
                    out.putIfAbsent("$name@${"%.2f".format(java.util.Locale.ROOT, lat)},${"%.2f".format(java.util.Locale.ROOT, lon)}", Town(name, lat, lon, rank))
                }
            }
        }
        return out.values.toList()
    }
}
