package com.onpath.app.navigation

import com.onpath.app.cells.PmTiles
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Where the voice gets a way's name (captain 2026-12-09, Developer tools → „Straßennamen ansagen“, default off):
 * "rechts in die Laurinstraße" ([VoiceGuide.Input.names], [Phrase.Junction.name]). Without a name the sentence of
 * today. The junction announcement (crossing a bigger road) is not part of it.
 */
fun interface StreetNameSource {
    /** The name of the way at [lat] / [lon] running along [bearingDeg] (either direction); null = none or not sure. */
    fun nameAt(lat: Double, lon: Double, bearingDeg: Double): String?
}

/**
 * The rules for a street name from the base map (OpenMapTiles layer "transportation_name", z14 – the cells keep the
 * names of path / track / cycleway / service there since 2026-12-09, `tools/trim_base.sh`):
 * - only ways one turns onto by name ([CLASSES]); no motorway exits, ferries, railways, ways under construction;
 * - never a route's name (captain): a way named like a route relation on it (`route_N_name`, "Neanderlandsteig") is
 *   not said; a road's number (`ref`) never;
 * - bilingual names ("Laurinstraße - Via Laurino"): only the part in the app's language (`name:<lang>`), else the first
 *   part as it stands on the sign ("Bozen - Bolzano" → "Bozen", "Bolzano / Bozen" → "Bolzano"; captain 2026-12-09) –
 *   also when the parts are not tagged;
 * - the line must run along the way right where the route is: within [MAX_OFF_M], at most [MAX_ANGLE_DEG] off its
 *   direction; two different names about as close ([AMBIGUOUS_M]) – nothing (a wrong name is worse than none).
 */
object StreetNames {
    const val LAYER = "transportation_name"
    /** The zoom the base map holds the names of every way at (the cells' highest). */
    const val ZOOM = 14
    val CLASSES = setOf("trunk", "primary", "secondary", "tertiary", "minor", "service", "path", "track")
    /** A line farther than this from the point is another way (a cycleway beside its road is still the road). */
    const val MAX_OFF_M = 8.0
    const val MAX_ANGLE_DEG = 35.0
    /** A second name within this of the nearest one: not sure which way it is. */
    const val AMBIGUOUS_M = 3.0
    private val BILINGUAL = Regex(""" - | – | / |;""")

    /** One named line of the base map, points as (lat, lon). */
    class Line(val name: String, val lat: DoubleArray, val lon: DoubleArray)

    /** The name the voice may say for a base-map feature's [tags] in the app language [lang] ("de" / "en"); null = none. */
    fun pick(tags: Map<String, Any?>, lang: String): String? {
        fun s(k: String) = (tags[k] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val cls = s("class") ?: return null
        if (cls !in CLASSES || s("subclass") == "junction") return null
        val name = s("name") ?: return null
        val said = s("name:$lang") ?: name.split(BILINGUAL).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val routes = tags.entries.filter { it.key.startsWith("route_") && it.key.endsWith("_name") }
            .mapNotNull { (it.value as? String)?.trim()?.lowercase() }
        if (said.lowercase() in routes || name.lowercase() in routes) return null
        return said
    }

    /** The name of the line that runs along [bearingDeg] right at [lat] / [lon]; null = none or two different ones. */
    fun best(lines: List<Line>, lat: Double, lon: Double, bearingDeg: Double): String? {
        val kx = 111_320.0 * cos(Math.toRadians(lat)); val ky = 111_320.0
        var bestM = Double.MAX_VALUE; var bestName: String? = null
        val near = HashMap<String, Double>()
        for (l in lines) {
            var lineM = Double.MAX_VALUE
            for (i in 0 until l.lat.size - 1) {
                val ax = (l.lon[i] - lon) * kx; val ay = (l.lat[i] - lat) * ky
                val bx = (l.lon[i + 1] - lon) * kx; val by = (l.lat[i + 1] - lat) * ky
                val dx = bx - ax; val dy = by - ay
                val len2 = dx * dx + dy * dy
                if (len2 < 1e-6) continue
                val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + t * dx, ay + t * dy)
                if (d > MAX_OFF_M || d >= lineM) continue
                val seg = Math.toDegrees(atan2(dx, dy))
                if (undirected(seg, bearingDeg) > MAX_ANGLE_DEG) continue
                lineM = d
            }
            if (lineM == Double.MAX_VALUE) continue
            near[l.name] = minOf(near[l.name] ?: Double.MAX_VALUE, lineM)
            if (lineM < bestM) { bestM = lineM; bestName = l.name }
        }
        val name = bestName ?: return null
        return name.takeIf { near.none { (n, d) -> n != name && d <= bestM + AMBIGUOUS_M } }
    }

    /** Angle between two directions as lines (0…90°). */
    private fun undirected(a: Double, b: Double): Double {
        val d = abs(((a - b) % 180 + 180) % 180)
        return minOf(d, 180 - d)
    }

    /** The named lines of one MVT tile's layer [LAYER] (decompressed bytes) whose name [pick] says in [lang]. */
    fun decode(tile: ByteArray, z: Int, x: Int, y: Int, lang: String): List<Line> {
        val out = ArrayList<Line>()
        val r = Proto(tile, 0, tile.size)
        while (r.more()) {
            val (field, wire) = r.key()
            if (field != 3 || wire != 2) { r.skip(wire); continue }
            val (start, end) = r.slice()
            var name: String? = null
            val keys = ArrayList<String>(); val values = ArrayList<Any?>()
            val feats = ArrayList<Long>()
            var extent = 4096
            val lr = Proto(tile, start, end)
            while (lr.more()) {
                val (f, w) = lr.key()
                when {
                    f == 1 && w == 2 -> name = lr.string()
                    f == 2 && w == 2 -> { val (s, e) = lr.slice(); feats += (s.toLong() shl 32) or e.toLong() }
                    f == 3 && w == 2 -> keys += lr.string()
                    f == 4 && w == 2 -> { val (s, e) = lr.slice(); values += value(tile, s, e) }
                    f == 5 && w == 0 -> extent = lr.varint().toInt()
                    else -> lr.skip(w)
                }
            }
            if (name != LAYER) continue
            for (fe in feats) {
                val fr = Proto(tile, (fe ushr 32).toInt(), (fe and 0xffffffffL).toInt())
                var type = 0; var tags: IntArray? = null; var geom: IntArray? = null
                while (fr.more()) {
                    val (f, w) = fr.key()
                    when {
                        f == 2 && w == 2 -> tags = fr.packed()
                        f == 3 && w == 0 -> type = fr.varint().toInt()
                        f == 4 && w == 2 -> geom = fr.packed()
                        else -> fr.skip(w)
                    }
                }
                if (type != 2 || geom == null) continue
                val props = HashMap<String, Any?>()
                tags?.let { t -> var i = 0; while (i + 1 < t.size) { keys.getOrNull(t[i])?.let { k -> props[k] = values.getOrNull(t[i + 1]) }; i += 2 } }
                val said = pick(props, lang) ?: continue
                for (part in parts(geom)) {
                    if (part.size < 2) continue
                    val lat = DoubleArray(part.size) { latOf(y + part[it].second.toDouble() / extent, z) }
                    val lon = DoubleArray(part.size) { lonOf(x + part[it].first.toDouble() / extent, z) }
                    out += Line(said, lat, lon)
                }
            }
        }
        return out
    }

    /** Every part (MoveTo … LineTo) of an MVT line geometry, in tile coordinates. */
    private fun parts(geom: IntArray): List<List<Pair<Int, Int>>> {
        val out = ArrayList<ArrayList<Pair<Int, Int>>>()
        var i = 0; var cx = 0; var cy = 0
        while (i < geom.size) {
            val cmd = geom[i] and 7; val count = geom[i] ushr 3; i++
            if (cmd != 1 && cmd != 2) break
            repeat(count) {
                if (i + 1 >= geom.size) return out // truncated geometry
                cx += zigzag(geom[i]); cy += zigzag(geom[i + 1]); i += 2
                if (cmd == 1) out += ArrayList<Pair<Int, Int>>()
                out.lastOrNull()?.add(cx to cy)
            }
        }
        return out
    }

    fun tileOf(lat: Double, lon: Double, z: Int = ZOOM): Pair<Int, Int> {
        val n = 1 shl z
        val x = floor((lon + 180) / 360 * n).toInt().coerceIn(0, n - 1)
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val y = floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    private fun lonOf(x: Double, z: Int) = x / (1 shl z) * 360.0 - 180.0
    private fun latOf(y: Double, z: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))
    private fun zigzag(n: Int) = (n ushr 1) xor -(n and 1)

    private fun value(b: ByteArray, s: Int, e: Int): Any? {
        val r = Proto(b, s, e)
        var v: Any? = null
        while (r.more()) {
            val (field, wire) = r.key()
            v = when {
                field == 1 && wire == 2 -> r.string()
                field in 4..6 && wire == 0 -> r.varint()
                field == 7 && wire == 0 -> r.varint() != 0L
                else -> { r.skip(wire); v }
            }
        }
        return v
    }

    /** Tiny protobuf reader over a byte range (as in search/BaseMapPlaces). */
    private class Proto(val b: ByteArray, var pos: Int, val end: Int) {
        fun more() = pos < end
        fun varint(): Long {
            var shift = 0; var v = 0L
            while (true) {
                val c = b[pos++].toInt() and 0xff
                v = v or ((c and 0x7f).toLong() shl shift)
                if (c < 0x80) return v
                shift += 7
                if (shift > 63) throw IllegalStateException("bad varint")
            }
        }
        fun key(): Pair<Int, Int> { val k = varint(); return (k ushr 3).toInt() to (k and 7).toInt() }
        fun slice(): Pair<Int, Int> { val len = varint().toInt(); val s = pos; pos += len; if (pos > end || len < 0) throw IllegalStateException("truncated"); return s to pos }
        fun string(): String { val (s, e) = slice(); return String(b, s, e - s, Charsets.UTF_8) }
        fun packed(): IntArray {
            val (s, e) = slice()
            val sub = Proto(b, s, e)
            val out = ArrayList<Int>()
            while (sub.more()) out += sub.varint().toInt()
            return out.toIntArray()
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> pos += varint().toInt()
                5 -> pos += 4
                else -> throw IllegalStateException("wire type $wire")
            }
        }
    }
}

/**
 * The street names of one loaded line's junctions for [VoiceGuide] ([line] after [JogRule.approach], [cum] its metres,
 * [idx] the junctions' points, [needed] the ones said, [turns] their turns). Junction k's name ([of]): the name of the way
 * where the way word is read ([VoiceGuide.ontoAt]: [VoiceGuide.WAY_SAMPLE_M] after the junction, before the next turn
 * said), along the route there. Not for a roundabout or a U-turn, not when the way before the junction has the same
 * name (the street bends at a crossing). Asked once per junction; a failing source = no name ([Problems.warn]).
 */
internal class JunctionNames(
    private val line: List<GeoPoint>, private val cum: DoubleArray, private val idx: IntArray,
    private val needed: BooleanArray, private val turns: List<Turn>,
) {
    private val names = arrayOfNulls<String>(idx.size)
    private val asked = BooleanArray(idx.size)

    /** The name to say with junction [k]; [src] null = the switch is off. */
    fun of(k: Int, src: StreetNameSource?): String? {
        if (src == null || k !in names.indices) return null
        if (asked[k]) return names[k]
        asked[k] = true
        if (turns[k] == Turn.ROUNDABOUT || turns[k] == Turn.U_TURN) return null
        val name = try {
            val i = idx[k]
            val next = (k + 1 until idx.size).firstOrNull { needed[it] }?.let { cum[idx[it]] }
            val w = VoiceGuide.WAY_SAMPLE_M
            val ahead = next?.let { (it - cum[i]) * VoiceGuide.WAY_SAMPLE_NEXT }?.takeIf { it > 0 }?.coerceAtMost(w) ?: w
            val outName = pointAt(cum[i] + ahead)?.let { (p, b) -> src.nameAt(p.lat, p.lon, b) }
            val inName = outName?.let { pointAt(cum[i] - w) }?.let { (p, b) -> src.nameAt(p.lat, p.lon, b) }
            outName?.takeIf { it != inName }
        } catch (e: Exception) {
            Problems.warn("voice", "Street name of a turn not read – said without it", e); null
        }
        names[k] = name
        return name
    }

    /** The point [d] metres along the line (clamped) and the line's bearing there; null for a line of one point. */
    private fun pointAt(d: Double): Pair<GeoPoint, Double>? {
        if (line.size < 2 || cum.size != line.size) return null
        val at = d.coerceIn(0.0, cum.last())
        var j = java.util.Arrays.binarySearch(cum, at).let { if (it >= 0) it else -it - 2 }
        j = j.coerceIn(0, line.size - 2)
        // a zero-length span (a doubled point) has no bearing: the next one with length
        var e = j + 1
        while (e < line.size - 1 && cum[e] - cum[j] < 0.01) e++
        val a = line[j]; val b = line[e]
        val span = cum[e] - cum[j]
        val t = if (span > 0) ((at - cum[j]) / span).coerceIn(0.0, 1.0) else 0.0
        return Geo.along(a, b, t) to Geo.bearing(a, b)
    }

    companion object {
        val NONE = JunctionNames(emptyList(), DoubleArray(0), IntArray(0), BooleanArray(0), emptyList())
    }
}

/**
 * [StreetNameSource] over the base map's z14 tiles ([file]: the current base.pmtiles – the map store's generation or the
 * region package; it may change between calls, then it is opened again). Reads only the tile under the point (the tiles'
 * buffer covers the few metres across its edge), keeps the last [CACHE] decoded tiles. Thread-safe; never throws: a
 * missing / broken file or tile is no name ([Problems.warn] once per file).
 */
class TileStreetNames(private val file: () -> File?, private val lang: () -> String) : StreetNameSource {
    private var open: Pair<String, PmTiles.Reader>? = null
    private var entries: List<PmTiles.Entry> = emptyList()
    private var ids = LongArray(0)
    private val tiles = object : LinkedHashMap<String, List<StreetNames.Line>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<StreetNames.Line>>?) = size > CACHE
    }
    private var warned: String? = null

    @Synchronized
    override fun nameAt(lat: Double, lon: Double, bearingDeg: Double): String? {
        val lines = linesAt(lat, lon) ?: return null
        return StreetNames.best(lines, lat, lon, bearingDeg)
    }

    /**
     * Reads the tile under each point now (a new route: call it off the thread that speaks), so the turns find it
     * decoded. Takes the lock per point – a turn asked meanwhile waits for one tile at most. Only the first [CACHE] tiles.
     */
    fun warm(points: List<Pair<Double, Double>>) {
        val seen = HashSet<Pair<Int, Int>>()
        for ((lat, lon) in points) {
            if (!seen.add(StreetNames.tileOf(lat, lon)) ) continue
            if (seen.size > CACHE) break
            synchronized(this) { linesAt(lat, lon) }
        }
    }

    private fun linesAt(lat: Double, lon: Double): List<StreetNames.Line>? {
        val f = try { file()?.takeIf { it.isFile } } catch (e: Exception) {
            Problems.warn("voice", "Base map for street names not found – turns are said without names", e); null
        } ?: return null
        val key = "${f.path}:${f.length()}:${f.lastModified()}"
        val r = reader(f, key) ?: return null
        val z = StreetNames.ZOOM
        val (x, y) = StreetNames.tileOf(lat, lon, z)
        val lg = lang()
        val tk = "$key/$lg/$x/$y"
        tiles[tk]?.let { return it }
        val lines = try {
            val id = PmTiles.zxyToTileId(z, x, y)
            val i = java.util.Arrays.binarySearch(ids, id).let { if (it >= 0) it else -it - 2 }
            val e = entries.getOrNull(i)?.takeIf { id < it.tileId + it.runLength }
            e?.let { StreetNames.decode(PmTiles.decompress(r.tileBytes(it), r.header.tileCompression), z, x, y, lg) }.orEmpty()
        } catch (ex: Exception) {
            if (warned != tk) { warned = tk; Problems.warn("voice", "Map tile $z/$x/$y unreadable – turns there are said without names", ex) }
            emptyList()
        }
        tiles[tk] = lines
        return lines
    }

    private fun reader(f: File, key: String): PmTiles.Reader? {
        open?.let { (k, r) -> if (k == key) return r }
        open?.second?.let { r ->
            try { r.close() } catch (e: Exception) {
                // expected: closing a reader of an older generation's file – nothing to recover
            }
        }
        open = null; tiles.clear()
        return try {
            val r = PmTiles.Reader(f)
            if (r.header.tileType != PmTiles.TYPE_MVT || r.header.maxZoom < StreetNames.ZOOM) { r.close(); return null }
            entries = r.entries(); ids = LongArray(entries.size) { entries[it].tileId }
            open = key to r
            r
        } catch (e: Exception) {
            if (warned != key) { warned = key; Problems.warn("voice", "Base map ${f.name} unreadable – turns are said without names", e) }
            null
        }
    }

    companion object {
        const val CACHE = 24
    }
}
