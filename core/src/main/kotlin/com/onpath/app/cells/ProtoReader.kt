package com.onpath.app.cells

import java.io.IOException

/**
 * A tiny protobuf reader over [b] from [pos] until [end] – the Mapbox vector tiles ([Mvt]). Never reads past [end]:
 * a truncated or broken message throws [IOException].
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

/**
 * Features of a Mapbox Vector Tile with their properties – the street names, the search's places and trail names, the
 * overview's towns. A truncated or broken tile throws java.io.IOException ([ProtoReader]).
 */
object Mvt {
    const val POINT = 1
    const val LINE = 2

    /** [layer]: the layer's name; [geom]: MVT commands in tile coordinates, 0…[extent] inside the tile, beyond it the buffer. */
    class Feature(val layer: String, val extent: Int, val geom: IntArray, val props: Map<String, Any?>) {
        /** The first position of a point feature; null = no point there. */
        fun point(): Pair<Int, Int>? =
            if (geom.size < 3 || (geom[0] and 7) != 1) null else ProtoReader.zigzag(geom[1]) to ProtoReader.zigzag(geom[2])

        /** Every part (MoveTo … LineTo) of a line, in tile coordinates. */
        fun parts(): List<List<Pair<Int, Int>>> {
            val out = ArrayList<ArrayList<Pair<Int, Int>>>()
            var i = 0; var cx = 0; var cy = 0
            while (i < geom.size) {
                val cmd = geom[i] and 7; val count = geom[i] ushr 3; i++
                if (cmd != 1 && cmd != 2) break
                repeat(count) {
                    if (i + 1 >= geom.size) return out // truncated geometry
                    cx += ProtoReader.zigzag(geom[i]); cy += ProtoReader.zigzag(geom[i + 1]); i += 2
                    if (cmd == 1) out += ArrayList<Pair<Int, Int>>()
                    out.lastOrNull()?.add(cx to cy)
                }
            }
            return out
        }

        /** Tile coordinates outside the tile itself: the buffer, a copy of the neighbour's feature. */
        fun inBuffer(x: Int, y: Int) = x < 0 || y < 0 || x >= extent || y >= extent

        /** Tile coordinates of tile [tileX]/[tileY] at zoom [z] as degrees. */
        fun lat(y: Int, tileY: Int, z: Int) = CellId.latOf(tileY + y.toDouble() / extent, z)
        fun lon(x: Int, tileX: Int, z: Int) = CellId.lonOf(tileX + x.toDouble() / extent, z)
    }

    /** Every feature of [type] in the [layers] of one tile ([tile]: decompressed bytes) → [on]. */
    fun features(tile: ByteArray, layers: Set<String>, type: Int, on: (Feature) -> Unit) {
        val r = ProtoReader(tile, 0, tile.size)
        while (r.more()) {
            val (field, wire) = r.key()
            if (field == 3 && wire == 2) layer(r.sub(), layers, type, on) else r.skip(wire)
        }
    }

    private fun layer(r: ProtoReader, layers: Set<String>, type: Int, on: (Feature) -> Unit) {
        // first pass: name, keys, values, extent; the features are read after them
        var name: String? = null; var extent = 4096
        val keys = ArrayList<String>(); val values = ArrayList<Any?>(); val feats = ArrayList<ProtoReader>()
        while (r.more()) {
            val (field, wire) = r.key()
            when {
                field == 1 && wire == 2 -> { name = r.string(); if (name !in layers) return }
                field == 2 && wire == 2 -> feats += r.sub()
                field == 3 && wire == 2 -> keys += r.string()
                field == 4 && wire == 2 -> values += value(r.sub())
                field == 5 && wire == 0 -> extent = r.varint().toInt()
                else -> r.skip(wire)
            }
        }
        if (name == null) return
        for (f in feats) {
            var t = 0; var tags: IntArray? = null; var geom: IntArray? = null
            while (f.more()) {
                val (field, wire) = f.key()
                when {
                    field == 2 && wire == 2 -> tags = f.packed()
                    field == 3 && wire == 0 -> t = f.varint().toInt()
                    field == 4 && wire == 2 -> geom = f.packed()
                    else -> f.skip(wire)
                }
            }
            if (t != type || geom == null) continue
            val props = HashMap<String, Any?>()
            tags?.let { g -> var i = 0; while (i + 1 < g.size) { keys.getOrNull(g[i])?.let { k -> props[k] = values.getOrNull(g[i + 1]) }; i += 2 } }
            on(Feature(name, extent, geom, props))
        }
    }

    private fun value(r: ProtoReader): Any? {
        var v: Any? = null
        while (r.more()) {
            val (field, wire) = r.key()
            v = when (field) {
                1 -> r.string()
                2 -> java.lang.Float.intBitsToFloat(r.fixed32())
                3 -> java.lang.Double.longBitsToDouble(r.fixed64())
                4, 5 -> r.varint()
                6 -> r.varint().let { (it ushr 1) xor -(it and 1) }
                7 -> r.varint() != 0L
                else -> { r.skip(wire); v }
            }
        }
        return v
    }
}
