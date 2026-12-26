package com.onpath.app.testkit

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/** A hand-encoded vector tile (MVT) of the base map: points and lines of one [layer] with their tags (texts and whole numbers). */
class MapTile(val z: Int, val x: Int, val y: Int, private val layer: String) {
    val id = Triple(z, x, y)
    private val keys = ArrayList<String>(); private val values = ArrayList<Any>()
    private val feats = ArrayList<ByteArray>()

    fun point(tags: Map<String, Any>, lat: Double, lon: Double) = feature(tags, 1, listOf(lat to lon))

    fun line(tags: Map<String, Any>, vararg pts: Pair<Double, Double>) = feature(tags, 2, pts.toList())

    private fun feature(tags: Map<String, Any>, type: Long, pts: List<Pair<Double, Double>>) {
        val t = ArrayList<Int>()
        for ((k, v) in tags) {
            t += keys.indexOf(k).takeIf { it >= 0 } ?: keys.size.also { keys += k }
            t += values.indexOf(v).takeIf { it >= 0 } ?: values.size.also { values += v }
        }
        val g = ArrayList<Int>()
        var cx = 0; var cy = 0
        pts.forEachIndexed { i, (lat, lon) ->
            val px = Math.round((tileX(lon, z) - x) * EXTENT).toInt(); val py = Math.round((tileY(lat, z) - y) * EXTENT).toInt()
            if (i == 0) g += (1 or (1 shl 3)) else if (i == 1) g += (2 or ((pts.size - 1) shl 3))
            g += zz(px - cx); g += zz(py - cy); cx = px; cy = py
        }
        feats += W().apply { packed(2, t.toIntArray()); uint(3, type); packed(4, g.toIntArray()) }.o.toByteArray()
    }

    fun bytes(): ByteArray {
        val l = W()
        l.str(1, layer)
        feats.forEach { l.bytes(2, it) }
        keys.forEach { l.str(3, it) }
        values.forEach { v -> l.bytes(4, W().apply { if (v is String) str(1, v) else uint(4, (v as Number).toLong()) }.o.toByteArray()) }
        l.uint(5, EXTENT.toLong()); l.uint(15, 2)
        // another layer first: a reader skips it
        val other = W().apply { str(1, "water"); uint(5, EXTENT.toLong()); uint(15, 2) }
        return W().apply { bytes(3, other.o.toByteArray()); bytes(3, l.o.toByteArray()) }.o.toByteArray()
    }

    private fun zz(n: Int) = (n shl 1) xor (n shr 31)

    private class W {
        val o = ByteArrayOutputStream()
        fun varint(v: Long) { var x = v; while (x >= 0x80) { o.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; o.write(x.toInt()) }
        fun key(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())
        fun bytes(field: Int, b: ByteArray) { key(field, 2); varint(b.size.toLong()); o.write(b) }
        fun str(field: Int, s: String) = bytes(field, s.toByteArray())
        fun packed(field: Int, v: IntArray) { val w = W(); v.forEach { w.varint(it.toLong() and 0xffffffffL) }; bytes(field, w.o.toByteArray()) }
        fun uint(field: Int, v: Long) { key(field, 0); varint(v) }
    }

    companion object {
        private const val EXTENT = 4096
        private fun tileX(lon: Double, z: Int) = (lon + 180) / 360 * (1 shl z)
        private fun tileY(lat: Double, z: Int) = (1 - ln(tan(Math.toRadians(lat)) + 1 / cos(Math.toRadians(lat))) / PI) / 2 * (1 shl z)

        /** The empty tile at zoom [z] that holds [lat] / [lon]. */
        fun at(z: Int, lat: Double, lon: Double, layer: String) = MapTile(z, floor(tileX(lon, z)).toInt(), floor(tileY(lat, z)).toInt(), layer)
    }
}
