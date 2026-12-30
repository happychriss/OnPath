package com.onpath.app.cells

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.onpath.app.poi.PoiKinds
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.tan

/**
 * POIs as vector tiles (`pois.pmtiles`, one MVT layer "pois"), built on the phone from the cells' `pois.geojson` when
 * a generation is written ([CellStore.apply]).
 *
 * Why: as one GeoJSON source MapLibre's geojson-vt keeps an index of every POI with its properties in every tile it ever
 * cut – ~5.5 KB per POI, 0.8 GB native heap for 145 k POIs (19 cells), more after each join. From PMTiles MapLibre only
 * holds the tiles on screen. `pois.geojson` stays in the generation (search index, the GeoJSON fallback).
 * Why on the phone and not in the cell builder: every installed cell gets it at once (no new cell schema, no rebuild),
 * and region packages / older cells need no second path.
 *
 * Tiles z10–14 (the style over-zooms 14), extent [EXTENT]; a POI goes into the tiles from [minZoom] of its kind on – the
 * zoom the style starts drawing it (PoiTilesStyleTest checks it against the generated styles). Every property is kept
 * (tap → details sheet reads them from the rendered feature). A point's tiles all belong to its owner cell
 * ([CellId.at]), so [PmTiles.merge] can join POI tiles of different cells by tile ownership like the other layers.
 */
object PoiTiles {
    const val FILE = "pois.pmtiles"
    /** [build]'s progress: the sorting pass, the encoding, the rest the join of the cells' tiles (measured on donald). */
    private const val SORT_SHARE = 0.3
    private const val ENCODE_SHARE = 0.65
    /** Progress is said in steps of at least this much (not once per point). */
    private const val STEP = 0.01
    const val LAYER = "pois"
    const val MIN_ZOOM = 10
    const val MAX_ZOOM = 14
    const val EXTENT = 8192

    /**
     * What the tiles hold; a store with tiles of an older version writes them again once ([CellStore.needsPoiTiles]).
     * 1 = every POI from its kind's zoom; 2 = the density limit for city POIs ([PoiDensity]); 3 = every kind
     * from z13 (owner); 4 = signs close together in quiet surroundings moved apart ([PoiSpread]); 5 = the same as 4;
     * 6 = lifts by their kind ([LIFT_KIND]).
     */
    const val VERSION = 6

    /** Every kind but the train stations and the big lifts is drawn from this zoom (tools/make_style.py POI_TIERS). */
    const val ALL_KINDS_ZOOM = 13

    /** Property of a "lift": what runs there (tools/extract_pois.py). Missing on older maps: drawn from [ALL_KINDS_ZOOM]. */
    const val LIFT_KIND = "lift_kind"
    /** Property of a "lift": 1 = OSM says it runs in summer, 0 = it does not. Missing = OSM says nothing, never read as 0. */
    const val LIFT_SUMMER = "lift_summer"
    /** The big lifts, many of them run in summer too: from [BIG_LIFTS_ZOOM] (Chriss 2026-12-29), unless OSM says not in summer;
     *  a [CHAIR] lift as well where OSM says it runs in summer. */
    val BIG_LIFTS = setOf("gondola", "cable_car", "funicular")
    const val CHAIR = "chair"
    const val BIG_LIFTS_ZOOM = 12
    /** Nobody on foot or by bike rides them: no sign at any zoom, the search still finds them (Chriss 2026-12-29). */
    val LIFTS_WITHOUT_SIGN = setOf("drag", "carpet", "goods")
    /** [minZoom] of a POI without a sign: in no tile. */
    const val NO_SIGN = MAX_ZOOM + 1

    /** Lowest tile zoom a POI of [kind] is in: train stations from z10, a lift by its [liftKind] and [summer], everything else from [ALL_KINDS_ZOOM]. */
    fun minZoom(kind: String?, liftKind: String? = null, summer: Int? = null): Int = when {
        kind == "train" -> 10
        kind != "lift" -> ALL_KINDS_ZOOM
        liftKind in BIG_LIFTS && summer != 0 || liftKind == CHAIR && summer == 1 -> BIG_LIFTS_ZOOM
        liftKind in LIFTS_WITHOUT_SIGN -> NO_SIGN
        else -> ALL_KINDS_ZOOM
    }

    /** Point input: a GeoJSON file and which points of it to keep (by owner cell, as for [GeoJsonMerge]). */
    class Input(val file: File, val keep: (lat: Double, lon: Double) -> Boolean)

    data class Result(val features: Int, val tiles: Int, val skipped: Int)

    val METADATA = """{"name":"OnPath POIs","format":"pbf","vector_layers":[{"id":"$LAYER","minzoom":$MIN_ZOOM,"maxzoom":$MAX_ZOOM,"fields":{}}]}"""

    /**
     * Writes [out] (PMTiles, gzip MVT) with the kept points of [inputs]. Returns null and writes nothing when no point is
     * kept. Streams: the points are first sorted into one file per owner cell in [work] (deleted afterwards), then each
     * cell's tiles are encoded on their own and the cells joined with [PmTiles.merge] – memory stays at one cell's POIs.
     * Broken JSON throws (the caller decides).
     *
     * [progress] 0..1 as the work is done (owner: the first map stood at 99 % while this ran): the
     * sorting pass by the points read ([SORT_SHARE], by the inputs' bytes), then each point encoded, then the join of the
     * cells' tiles; never back, 1 at the end.
     */
    fun build(inputs: List<Input>, out: File, work: File, progress: (Double) -> Unit = {}): Result? {
        work.deleteRecursively()
        if (!work.mkdirs()) throw IOException("could not create ${work.path}")
        var said = -1.0
        fun say(f: Double) { val v = f.coerceIn(0.0, 1.0); if (v >= said + STEP || v == 1.0 && said < 1.0) { said = v; progress(v) } }
        try {
            var n = 0; var skipped = 0
            val parts = LinkedHashMap<CellId, java.io.Writer>()
            val perCell = HashMap<CellId, Int>()
            val inBytes = inputs.sumOf { it.file.length() }.coerceAtLeast(1L)
            var before = 0L
            say(0.0)
            try {
                for (input in inputs) {
                    GeoJsonMerge.forEachFeature(input.file, { b -> say(SORT_SHARE * minOf(1.0, (before + b).toDouble() / inBytes)) }) { f ->
                        val text = f.toString()
                        val (lat, lon) = GeoJsonMerge.firstPosition(f) ?: run { skipped++; return@forEachFeature }
                        if (!input.keep(lat, lon)) return@forEachFeature
                        val cell = CellId.at(lat, lon) ?: run { skipped++; return@forEachFeature }
                        val w = parts.getOrPut(cell) { File(work, "${cell.id}.jsonl").bufferedWriter(Charsets.UTF_8) }
                        w.write(text); w.write("\n"); n++
                        perCell[cell] = (perCell[cell] ?: 0) + 1
                    }
                    before += input.file.length()
                }
            } finally {
                parts.values.forEach { it.close() }
            }
            say(SORT_SHARE)
            if (n == 0) { say(1.0); return null }
            val cellFiles = ArrayList<PmTiles.Input>()
            var tiles = 0
            var encoded = 0
            for (cell in parts.keys) {
                val ofCell = (perCell[cell] ?: 0).toDouble()
                val tilesOfCell = encodeCell(cell, File(work, "${cell.id}.jsonl"), ofCell.toInt()) { part ->
                    say(SORT_SHARE + ENCODE_SHARE * minOf(1.0, (encoded + part * ofCell) / n))
                }
                encoded += perCell[cell] ?: 0
                if (tilesOfCell.isEmpty()) continue
                tiles += tilesOfCell.size
                val f = File(work, "${cell.id}.pmtiles")
                PmTiles.write(tilesOfCell, f, PmTiles.TYPE_MVT, PmTiles.COMPRESSION_GZIP, METADATA)
                cellFiles += PmTiles.Input(f) { _, _, _ -> true }
            }
            if (cellFiles.isEmpty()) { say(1.0); return null }
            say(SORT_SHARE + ENCODE_SHARE)
            val merged = PmTiles.merge(cellFiles, out, metadataJson = METADATA)
            say(1.0)
            merged ?: return null
            return Result(n, tiles, skipped)
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * All tiles of one cell's POIs ("z/x/y" → gzip MVT). [part] 0..1 of the cell's work as it goes: the density pass
     * (first quarter), the [points] placed (up to three quarters), the tiles compressed (the rest).
     */
    private fun encodeCell(cell: CellId, jsonl: File, points: Int = 0, part: (Double) -> Unit = {}): Map<Triple<Int, Int, Int>, ByteArray> {
        val placed = placing(jsonl) { lineNo -> if (lineNo % 64 == 0 && points > 0) part(0.25 * minOf(1.0, lineNo.toDouble() / points)) }
        part(0.25)
        val layers = HashMap<Triple<Int, Int, Int>, LayerBuilder>()
        jsonl.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for ((lineNo, line) in lines.withIndex()) {
                if (lineNo % 64 == 0 && points > 0) part(0.25 + 0.5 * minOf(1.0, lineNo.toDouble() / points))
                if (line.isBlank()) continue
                val f = JsonParser.parseString(line)
                val (lat, lon) = GeoJsonMerge.firstPosition(f) ?: continue
                var props = properties(f)
                val kind = props.firstOrNull { it.first == "kind" }?.second as? String
                val from = minZoom(kind, props.firstOrNull { it.first == LIFT_KIND }?.second as? String,
                    (props.firstOrNull { it.first == LIFT_SUMMER }?.second as? Number)?.toInt())
                val mx = mercX(lon); val my = mercY(lat)
                // the density limit (PoiDensity): drawn only from its first zoom – left out of the tiles below it
                val dz = placed.firstZoom[lineNo] ?: 0
                if (dz > 0) props = props.filter { it.first != PoiDensity.PROP } + (PoiDensity.PROP to dz.toLong())
                // moved off a sign beside it in quiet surroundings (PoiSpread)
                placed.shifts[lineNo]?.let { props = props + it }
                for (z in maxOf(MIN_ZOOM, from, minOf(dz, MAX_ZOOM))..MAX_ZOOM) {
                    val s = 1 shl (z - CellId.Z)
                    val n = (1 shl z).toDouble()
                    // the tile inside the owner cell (a point on the cell's edge stays in its cell's tiles)
                    val tx = Math.floor(mx * n).toInt().coerceIn(cell.x * s, cell.x * s + s - 1)
                    val ty = Math.floor(my * n).toInt().coerceIn(cell.y * s, cell.y * s + s - 1)
                    val px = Math.round((mx * n - tx) * EXTENT).toInt().coerceIn(0, EXTENT - 1)
                    val py = Math.round((my * n - ty) * EXTENT).toInt().coerceIn(0, EXTENT - 1)
                    layers.getOrPut(Triple(z, tx, ty)) { LayerBuilder() }.add(px, py, props)
                }
            }
        }
        part(0.75)
        var zipped = 0
        return layers.mapValues { (_, l) ->
            PmTiles.gzip(l.tile()).also { if (++zipped % 32 == 0) part(0.75 + 0.25 * zipped / layers.size) }
        }.also { part(1.0) }
    }

    /** Line number → first zoom, only for POIs drawn later than their kind; line number → the shift properties of a sign that moves. */
    private class Placing(val firstZoom: Map<Int, Int>, val shifts: Map<Int, List<Pair<String, Any>>>)

    /**
     * First pass over one cell's POIs: what the density limit draws later ([PoiDensity]) and which signs move apart
     * ([PoiSpread]). Kept small: a position, kind, priority and flags per POI.
     */
    private fun placing(jsonl: File, onLine: (Int) -> Unit = {}): Placing {
        class Sign(val line: Int, val at: PoiDensity.Point, val merged: Boolean, val detail: Boolean)
        val signs = ArrayList<Sign>()
        jsonl.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for ((lineNo, line) in lines.withIndex()) {
                onLine(lineNo)
                if (line.isBlank()) continue
                val f = JsonParser.parseString(line)
                val p = f.asJsonObject.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val kind = p.get("kind")?.takeIf { it.isJsonPrimitive }?.asString ?: continue
                if (kind !in PoiDensity.KINDS && kind in PoiKinds.defaultHidden) continue
                // a lift without a sign moves no other sign aside
                if (minZoom(kind, p.get(LIFT_KIND)?.takeIf { it.isJsonPrimitive }?.asString) == NO_SIGN) continue
                val (lat, lon) = GeoJsonMerge.firstPosition(f) ?: continue
                val named = p.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.isNotBlank() == true
                val pr = p.get("pr")?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.toLong() ?: 0L
                signs += Sign(lineNo, PoiDensity.Point(mercX(lon), mercY(lat), kind, named, pr), p.has("merged"), p.has("detail"))
            }
        }
        val limited = signs.filter { it.at.kind in PoiDensity.KINDS }
        val zooms = PoiDensity.firstZooms(limited.map { it.at })
        val later = HashMap<Int, Int>()
        limited.forEachIndexed { i, s -> if (zooms[i] > PoiDensity.KINDS.getValue(s.at.kind)) later[s.line] = zooms[i] }
        val lineOf = ArrayList<Int>()
        val points = ArrayList<PoiSpread.Point>()
        for (s in signs) {
            points += PoiSpread.sign(s.at, later[s.line] ?: 0, s.merged, s.detail) ?: continue
            lineOf += s.line
        }
        val shifts = HashMap<Int, MutableList<Pair<String, Any>>>()
        PoiSpread.shifts(points).forEachIndexed { i, moved ->
            val z = PoiSpread.MIN_ZOOM + i
            for ((k, s) in moved) shifts.getOrPut(lineOf[k]) { ArrayList() }.let { it += PoiSpread.xProp(z) to s.x.toLong(); it += PoiSpread.yProp(z) to s.y.toLong() }
        }
        return Placing(later, shifts)
    }

    /** Properties in file order; null values left out, numbers as Long when whole, objects / arrays as JSON text. */
    internal fun properties(f: JsonElement): List<Pair<String, Any>> {
        val p = f.asJsonObject.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()
        val out = ArrayList<Pair<String, Any>>(p.size())
        for ((k, v) in p.entrySet()) {
            val value: Any = when {
                v == null || v.isJsonNull -> continue
                v.isJsonPrimitive && v.asJsonPrimitive.isBoolean -> v.asBoolean
                v.isJsonPrimitive && v.asJsonPrimitive.isNumber -> v.asString.toLongOrNull() ?: v.asDouble
                v.isJsonPrimitive -> v.asString
                else -> v.toString()
            }
            out += k to value
        }
        return out
    }

    fun mercX(lon: Double): Double = (lon + 180.0) / 360.0

    fun mercY(lat: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
    }

    // ------------------------------------------------------------------------------------------- MVT encoding

    /** One tile's "pois" layer (Mapbox Vector Tile 2.1): keys / values tables + point features. */
    private class LayerBuilder {
        private val keys = LinkedHashMap<String, Int>()
        private val values = LinkedHashMap<Any, Int>()
        private val features = ArrayList<ByteArray>()

        fun add(px: Int, py: Int, props: List<Pair<String, Any>>) {
            val f = Pb()
            val tags = Pb()
            for ((k, v) in props) {
                tags.varint(keys.getOrPut(k) { keys.size }.toLong())
                tags.varint(values.getOrPut(v) { values.size }.toLong())
            }
            if (tags.size() > 0) f.bytes(2, tags.toByteArray())
            f.tag(3, 0); f.varint(1) // type POINT
            val g = Pb()
            g.varint((1L and 7) or (1L shl 3)) // MoveTo, count 1
            g.varint(zigzag(px.toLong())); g.varint(zigzag(py.toLong()))
            f.bytes(4, g.toByteArray())
            features += f.toByteArray()
        }

        fun tile(): ByteArray {
            val l = Pb()
            l.tag(15, 0); l.varint(2) // version
            l.bytes(1, LAYER.toByteArray(Charsets.UTF_8))
            for (f in features) l.bytes(2, f)
            for (k in keys.keys) l.bytes(3, k.toByteArray(Charsets.UTF_8))
            for (v in values.keys) l.bytes(4, value(v))
            l.tag(5, 0); l.varint(EXTENT.toLong())
            return Pb().apply { bytes(3, l.toByteArray()) }.toByteArray()
        }

        private fun value(v: Any): ByteArray = Pb().apply {
            when (v) {
                is String -> bytes(1, v.toByteArray(Charsets.UTF_8))
                is Long -> { tag(6, 0); varint(zigzag(v)) }
                is Double -> { tag(3, 1); fixed64(java.lang.Double.doubleToRawLongBits(v)) }
                is Boolean -> { tag(7, 0); varint(if (v) 1 else 0) }
                else -> bytes(1, v.toString().toByteArray(Charsets.UTF_8))
            }
        }.toByteArray()
    }

    private fun zigzag(n: Long): Long = (n shl 1) xor (n shr 63)

    /** Minimal protobuf writer. */
    private class Pb : ByteArrayOutputStream() {
        fun varint(v: Long) {
            var x = v
            while (x and 0x7FL.inv() != 0L) { write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 }
            write(x.toInt())
        }
        fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())
        fun bytes(field: Int, b: ByteArray) { tag(field, 2); varint(b.size.toLong()); write(b) }
        fun fixed64(v: Long) { for (i in 0 until 8) write(((v ushr (8 * i)) and 0xFF).toInt()) }
    }
}
