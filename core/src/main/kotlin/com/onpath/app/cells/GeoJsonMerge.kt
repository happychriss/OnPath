package com.onpath.app.cells

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader

/**
 * Merges point GeoJSON files (pois.geojson of the region package and of every cell) into one FeatureCollection,
 * streaming feature by feature (a few MB, never the whole file as a tree). Like [PmTiles.merge]: each input says which
 * features it keeps (by the owner cell of the point, [CellId.at]).
 */
object GeoJsonMerge {
    private const val REPORT_BYTES = 64L * 1024

    /**
     * [own]: the file was written by [merge] (a map store generation): its features are passed on as text, read without a
     * tree (S10 2026-12-04: parsing a 68 MB store's POIs took 41 of a 51 s join). The output is byte for byte the same.
     */
    class Input(val file: File, val own: Boolean = false, val keep: (lat: Double, lon: Double) -> Boolean)

    /** [features] written, bytes taken from each input, features [skipped] for lack of coordinates. */
    data class Result(val features: Int, val bytesPerInput: List<Long>, val skipped: Int)

    /**
     * Writes [out]. Broken JSON throws (the caller keeps the old store); a feature without coordinates is skipped.
     * [progress]: the inputs' bytes read so far, every [REPORT_BYTES].
     */
    fun merge(inputs: List<Input>, out: File, progress: (Long) -> Unit = {}, fast: Boolean = true): Result =
        try { write(inputs, out, progress, fast) }
        catch (e: NotOwnException) {
            // a store file of another shape (an older app?): read the slow way, the same result
            com.onpath.app.debug.Problems.warn("cells", "Map POIs of the store read the slow way", e)
            write(inputs, out, progress, fast = false)
        }

    /** A file passed as [Input.own] is not as [merge] writes it. */
    class NotOwnException(message: String) : java.io.IOException(message)

    private fun write(inputs: List<Input>, out: File, progress: (Long) -> Unit, fast: Boolean): Result {
        out.parentFile?.mkdirs()
        var n = 0
        var skipped = 0
        val perInput = LongArray(inputs.size)
        var read = 0L; var said = 0L
        FileOutputStream(out).use { fo ->
            // bytes: a store's own features go through as the bytes they are (UTF-8, as OutputStreamWriter wrote them)
            val w = fo.buffered(1 shl 16)
            w.write(HEAD_BYTES)
            inputs.forEachIndexed { idx, input ->
                val before = read
                val tell = { b: Long -> read = before + b; if (read - said >= REPORT_BYTES) { said = read; progress(read) } }
                if (input.own && fast) {
                    var parsed = 0
                    forEachOwnFeature(input.file, tell) { f ->
                        // another shape than a plain point: this one feature the old way (counted, said once below)
                        val (lat, lon) = pointOf(f.bytes, f.size) ?: run { parsed++; firstPosition(JsonParser.parseString(f.text())) }
                            ?: run { skipped++; return@forEachOwnFeature }
                        if (!input.keep(lat, lon)) return@forEachOwnFeature
                        if (n > 0) w.write(COMMA)
                        w.write(f.bytes, 0, f.size); n++
                        perInput[idx] += f.chars().toLong()
                    }
                    if (parsed > 0) com.onpath.app.debug.Problems.warn("cells",
                        "$parsed map POIs of ${input.file.parentFile?.name}/${input.file.name} not in the usual point shape: read the slow way")
                    return@forEachIndexed
                }
                forEachFeature(input.file, tell) { f ->
                    val (lat, lon) = firstPosition(f) ?: run { skipped++; return@forEachFeature }
                    if (!input.keep(lat, lon)) return@forEachFeature
                    val s = f.toString()
                    if (n > 0) w.write(COMMA)
                    w.write(s.toByteArray(Charsets.UTF_8)); n++
                    perInput[idx] += s.length.toLong()
                }
            }
            w.write(END_BYTES)
            w.flush()
            fo.fd.sync()
        }
        return Result(n, perInput.toList(), skipped)
    }

    /** Calls [onFeature] for every element of "features". Throws on broken JSON (the caller keeps the old store). */
    /** [read]: the file's bytes read so far (in the reader's chunks), after each feature. */
    fun forEachFeature(f: File, read: (Long) -> Unit = {}, onFeature: (JsonElement) -> Unit) {
        if (!f.isFile) return
        var n = 0L
        val counting = object : java.io.FilterInputStream(f.inputStream()) {
            override fun read(): Int = super.read().also { if (it >= 0) n++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) n += it }
        }
        JsonReader(InputStreamReader(counting.buffered(1 shl 16), Charsets.UTF_8)).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "features" || r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); continue }
                r.beginArray()
                while (r.hasNext()) { onFeature(JsonParser.parseReader(r)); read(n) }
                r.endArray()
            }
            r.endObject()
        }
    }

    private const val HEAD = """{"type":"FeatureCollection","features":["""
    private val HEAD_BYTES = HEAD.toByteArray(Charsets.UTF_8)
    private val END_BYTES = "]}\n".toByteArray(Charsets.UTF_8)
    private const val COMMA = ','.code

    /** One feature of a store file as its UTF-8 bytes ([bytes] up to [size]; the array is reused for the next one). */
    class OwnFeature internal constructor(var bytes: ByteArray, var size: Int) {
        fun text(): String = String(bytes, 0, size, Charsets.UTF_8)
        /** Its length in UTF-16 chars (as String.length): a 4-byte sequence is two chars, a continuation byte none. */
        fun chars(): Int {
            var c = 0
            for (i in 0 until size) { val b = bytes[i].toInt() and 0xFF; if (b and 0xC0 != 0x80) c += if (b >= 0xF0) 2 else 1 }
            return c
        }
    }

    /**
     * Calls [onFeature] with every feature of a file [merge] wrote (`{"type":"FeatureCollection","features":[`, the
     * features as Gson wrote them, joined by `,`, then `]}` and a line end), as its bytes, without parsing them: only the
     * brackets and strings are followed (UTF-8 never has an ASCII byte inside a multi-byte character). Anything else –
     * another start, a cut end, brackets that do not close – throws [NotOwnException]. [read]: bytes read so far.
     */
    fun forEachOwnFeature(f: File, read: (Long) -> Unit = {}, onFeature: (OwnFeature) -> Unit) {
        if (!f.isFile) return
        f.inputStream().use { input ->
            // one tight loop over the read buffer (no calls per byte: the S10's debug build pays for every one)
            val name = f.name
            val buf = ByteArray(1 shl 16)
            var len = 0; var pos = 0; var total = 0L
            var feat = ByteArray(4096); var size = 0
            var phase = 0 // 0 = the start, 1 = a feature or the end, 2 = inside a feature, 3 = after a feature, 4 = "}", 5 = line end, 6 = done
            var head = 0
            var depth = 0; var inStr = false; var esc = false
            while (true) {
                if (pos == len) {
                    len = input.read(buf); pos = 0
                    if (len <= 0) { len = 0; break }
                    total += len
                }
                if (phase == 2) {
                    // copy the stretch of this feature that is in the buffer
                    val from = pos
                    var j = pos
                    while (j < len) {
                        val b = buf[j].toInt()
                        j++
                        if (inStr) { if (esc) esc = false else if (b == 0x5C) esc = true else if (b == 0x22) inStr = false }
                        else if (b == 0x22) inStr = true
                        else if (b == 0x7B || b == 0x5B) depth++
                        else if ((b == 0x7D || b == 0x5D) && --depth == 0) break
                    }
                    val n = j - from
                    if (size + n > feat.size) feat = feat.copyOf(maxOf(feat.size * 2, size + n))
                    System.arraycopy(buf, from, feat, size, n); size += n
                    pos = j
                    if (depth == 0) {
                        phase = 3
                        onFeature(OwnFeature(feat, size)); read(total - (len - pos))
                    }
                    continue
                }
                val b = buf[pos++].toInt() and 0xFF
                when (phase) {
                    0 -> { if (b != (HEAD_BYTES[head].toInt() and 0xFF)) throw NotOwnException("$name: not as the map store writes it (start)"); if (++head == HEAD_BYTES.size) phase = 1 }
                    1 -> when (b) {
                        0x7B -> { size = 0; feat[size++] = b.toByte(); depth = 1; inStr = false; esc = false; phase = 2 }
                        0x5D -> if (head == HEAD_BYTES.size) { head = -1; phase = 4 } else throw NotOwnException("$name: not as the map store writes it (a feature)")
                        else -> throw NotOwnException("$name: not as the map store writes it (a feature)")
                    }
                    3 -> when (b) { 0x2C -> { phase = 1; head = 0 }; 0x5D -> phase = 4
                        else -> throw NotOwnException("$name: not as the map store writes it (after a feature)") }
                    4 -> if (b == 0x7D) phase = 5 else throw NotOwnException("$name: not as the map store writes it (end)")
                    5 -> if (b == 0x0A) phase = 6 else throw NotOwnException("$name: not as the map store writes it (after the end)")
                    else -> throw NotOwnException("$name: not as the map store writes it (after the end)")
                }
            }
            if (phase != 5 && phase != 6) throw NotOwnException("$name: not as the map store writes it (${if (phase == 2) "cut off" else "end"})")
        }
    }

    /**
     * (lat, lon) of a feature's geometry.coordinates read from its bytes – the same answer as [firstPosition] – for the
     * plain case: an object whose one "geometry" key (at the top) holds an object whose one "coordinates" key holds
     * numbers or arrays whose first elements lead to two numbers. Strings and nesting are followed byte by byte; any other
     * shape (a key with an escape, a key twice, a string where a number belongs, a space, no geometry) gives null and the
     * caller parses that feature with Gson.
     */
    internal fun pointOf(t: ByteArray, size: Int): Pair<Double, Double>? {
        plainPoint(t, size)?.let { return it }
        var i = 0
        fun at(c: Char) = i < size && t[i] == c.code.toByte()
        /** A key at [i] (a string without escapes): its bytes' range, [i] after the colon; null otherwise. */
        fun key(): IntRange? {
            if (!at('"')) return null
            val s = ++i
            while (i < size && t[i] != '"'.code.toByte()) { if (t[i] == '\\'.code.toByte()) return null; i++ }
            if (i >= size) return null
            val r = s until i
            i++
            if (!at(':')) return null
            i++
            return r
        }
        fun isKey(r: IntRange, name: String) = r.last - r.first + 1 == name.length && name.indices.all { t[r.first + it] == name[it].code.toByte() }
        /** Skips one value at [i] (string, object, array, number, literal); false when it does not end inside the feature. */
        fun skip(): Boolean {
            var depth = 0; var inStr = false; var esc = false
            while (i < size) {
                val b = t[i].toInt()
                if (inStr) { if (esc) esc = false else if (b == '\\'.code) esc = true else if (b == '"'.code) { inStr = false; if (depth == 0) { i++; return true } } }
                else when (b) {
                    '"'.code -> inStr = true
                    '{'.code, '['.code -> depth++
                    '}'.code, ']'.code -> { if (depth == 0) return true; depth--; if (depth == 0) { i++; return true } }
                    ','.code -> if (depth == 0) return true
                    ' '.code, '\n'.code, '\r'.code, '\t'.code -> return false
                }
                i++
            }
            return false
        }
        fun number(): Double? {
            val s = i
            while (i < size) {
                val b = t[i].toInt()
                if (!(b in '0'.code..'9'.code || b == '-'.code || b == '+'.code || b == '.'.code || b == 'e'.code || b == 'E'.code)) break
                i++
            }
            if (i == s) return null
            return String(t, s, i - s, Charsets.US_ASCII).toDoubleOrNull()
        }
        /** The members of the object at [i]: [onKey] reads its value (or skips it) and says false to give up. */
        fun members(onKey: (IntRange) -> Boolean): Boolean {
            if (!at('{')) return false
            i++
            if (at('}')) { i++; return true }
            while (true) {
                val k = key() ?: return false
                if (!onKey(k)) return false
                when { at(',') -> i++; at('}') -> { i++; return true }; else -> return false }
            }
        }
        var point: Pair<Double, Double>? = null
        var geometries = 0
        val ok = members { k ->
            if (!isKey(k, "geometry")) return@members skip()
            if (++geometries > 1) return@members false
            var coordinates = 0
            members { g ->
                if (!isKey(g, "coordinates")) return@members skip()
                if (++coordinates > 1 || !at('[')) return@members false
                var open = 0
                while (at('[')) { i++; open++ }
                val lon = number() ?: return@members false
                if (!at(',')) return@members false
                i++
                val lat = number() ?: return@members false
                if (!at(',') && !at(']')) return@members false
                point = lat to lon
                // the rest of the arrays opened here
                while (open > 0) { if (!skip()) return@members false; if (at(',')) { i++; continue }; if (!at(']')) return@members false; i++; open-- }
                true
            } && coordinates == 1
        }
        return point.takeIf { ok && geometries == 1 && i == size }
    }

    private val PLAIN = """{"type":"Feature","geometry":{"type":"Point","coordinates":[""".toByteArray(Charsets.UTF_8)

    /**
     * The usual feature, one tight loop (S10 debug build: the general reader took 3.3 s for 355 000 POIs): it starts with
     * [PLAIN] and two plain numbers follow. Exact for a file Gson wrote: its objects are maps, so no key comes twice and
     * the geometry is this one. Null = read it with the general reader.
     */
    private fun plainPoint(t: ByteArray, size: Int): Pair<Double, Double>? {
        val p = PLAIN
        if (size <= p.size + 4) return null
        for (k in p.indices) if (t[k] != p[k]) return null
        var i = p.size
        val s1 = i
        while (i < size) { val b = t[i].toInt(); if (b in 0x30..0x39 || b == 0x2D || b == 0x2E || b == 0x2B || b == 0x65 || b == 0x45) i++ else break }
        if (i == s1 || i >= size || t[i] != 0x2C.toByte()) return null
        val e1 = i++
        val s2 = i
        while (i < size) { val b = t[i].toInt(); if (b in 0x30..0x39 || b == 0x2D || b == 0x2E || b == 0x2B || b == 0x65 || b == 0x45) i++ else break }
        if (i == s2 || i >= size || (t[i] != 0x5D.toByte() && t[i] != 0x2C.toByte())) return null
        val lon = String(t, s1, e1 - s1, Charsets.US_ASCII).toDoubleOrNull() ?: return null
        val lat = String(t, s2, i - s2, Charsets.US_ASCII).toDoubleOrNull() ?: return null
        return lat to lon
    }

    internal fun pointOf(t: CharSequence): Pair<Double, Double>? = t.toString().toByteArray(Charsets.UTF_8).let { pointOf(it, it.size) }

    /** (lat, lon) of the feature's first coordinate pair, null without usable geometry. */
    fun firstPosition(f: JsonElement): Pair<Double, Double>? = try {
        var c: JsonElement? = f.asJsonObject.getAsJsonObject("geometry")?.get("coordinates")
        while (c != null && c.isJsonArray && c.asJsonArray.size() > 0 && c.asJsonArray[0].isJsonArray) c = c.asJsonArray[0]
        val a = c?.takeIf { it.isJsonArray }?.asJsonArray
        if (a == null || a.size() < 2) null else a[1].asDouble to a[0].asDouble
    } catch (e: RuntimeException) {
        // expected: a feature that is not an object / has non-numeric coordinates – counted as skipped by merge()
        null
    }
}
