package com.onpath.app.cells

import java.io.IOException

/**
 * A tiny protobuf reader over [b] from [pos] until [end] – the Mapbox vector tiles of the street names, the search's
 * places and the overview's towns. Never reads past [end]: a truncated or broken message throws [IOException].
 */
class ProtoReader(val b: ByteArray, var pos: Int, val end: Int) {
    fun more() = pos < end

    fun varint(): Long {
        var shift = 0; var v = 0L
        while (true) {
            if (pos >= end) throw IOException("protobuf truncated")
            val c = b[pos++].toInt() and 0xff
            v = v or ((c and 0x7f).toLong() shl shift)
            if (c < 0x80) return v
            shift += 7
            if (shift > 63) throw IOException("bad varint")
        }
    }

    /** Field number and wire type of the next field. */
    fun key(): Pair<Int, Int> { val k = varint(); return (k ushr 3).toInt() to (k and 7).toInt() }

    /** A length-delimited field: its start and end in [b]; the reader stands behind it. */
    fun slice(): Pair<Int, Int> {
        val len = varint().toInt()
        if (len < 0 || len > end - pos) throw IOException("protobuf truncated")
        val s = pos; pos += len; return s to pos
    }

    /** A length-delimited field as a reader of its own. */
    fun sub(): ProtoReader { val (s, e) = slice(); return ProtoReader(b, s, e) }

    fun string(): String { val (s, e) = slice(); return String(b, s, e - s, Charsets.UTF_8) }

    fun fixed32(): Int { need(4); var v = 0; for (i in 3 downTo 0) v = (v shl 8) or (b[pos + i].toInt() and 0xff); pos += 4; return v }

    fun fixed64(): Long { need(8); var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[pos + i].toLong() and 0xff); pos += 8; return v }

    /** A packed repeated varint field. */
    fun packed(): IntArray {
        val sub = sub()
        val out = ArrayList<Int>()
        while (sub.more()) out += sub.varint().toInt()
        return out.toIntArray()
    }

    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> { need(8); pos += 8 }
            2 -> slice()
            5 -> { need(4); pos += 4 }
            else -> throw IOException("wire type $wire")
        }
    }

    private fun need(n: Int) { if (n > end - pos) throw IOException("protobuf truncated") }

    companion object {
        /** A zigzag-encoded signed number (vector tile geometry). */
        fun zigzag(n: Int) = (n ushr 1) xor -(n and 1)
    }
}
