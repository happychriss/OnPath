package com.onpath.app.sync

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import kotlin.math.roundToLong

/**
 * The overview line of a synced multi-day tour, day by day (sync item field 13; captain 2026-12-05 „the day is the unit“ –
 * field 12, the one line bound to the whole trip of 2026-12-04, is retired: neither written nor read): the planner's routed
 * line of each day thinned out, so the phone knows which maps and routing parts all days need, can guard the map clean-up
 * and show a preview without routing the whole trip. Sync item only (too big for a link or a QR code). Derived, never content
 * ([SyncItem.sameContent] ignores it), written only by the planner; the phone passes on the pieces of the days that are
 * still the same ([pass]) and never writes its own.
 *
 * Each day's piece carries that day's key ([PlanCode.dayKeys]): a reader keeps the pieces whose day is still the same
 * places and drops the others – a day changed on the phone loses only its own piece. A stretch without a route (rule 2: no
 * way found, not routed) is a gap: the piece is cut into segments there, the straight piece is never in it.
 *
 * Format 1 (bytes): varint format (1), varint tolerance in metres, varint entry count (≤ [PlanCode.MAX_DAYS]), then per
 * entry in tour order: varint byte length, then the entry – varint day key, varint segment count (≥ 1), per segment its
 * point count (varint, ≥ 2), then per point lat and lon in 1e-5° as zigzag varint deltas to the point before (the first
 * to 0 / 0: each entry stands alone, so it is passed on byte for byte). A reader ignores extra bytes at the end of an entry
 * (a later format may add fields). Reading never throws: anything damaged is null (reported).
 *
 * Tolerance (measured 2026-12-04 on a routed 424 km bike line, 12 395 points): 30 m → 1 103 points, ~9.4 bytes a km, so
 * 877 km ≈ 8.3 kB; 100 m → ~4.2 bytes a km. [TOLERANCES] start at 30 m and stop at 100 m (one for all days): the thinned
 * line stays within the tolerance of the real one – far inside the map corridor
 * ([com.onpath.app.cells.TourCorridor.CORRIDOR_M], 10 km). Longer than [MAX_BYTES] even at 100 m (beyond ~2 800 km): whole
 * days drop from the back until it fits (captain 2026-12-05, decision 6) – for them the one fallback holds.
 */
object PlanOverview {
    const val FORMAT = 1L
    /** Room for the line in the sync item, so plan code + line stay under [SyncFormat.MAX_BLOB]. */
    const val MAX_BYTES = 12_000
    val TOLERANCES = listOf(30.0, 50.0, 80.0, 100.0)
    private const val SCALE = 100_000.0
    private const val MAX_POINTS = 200_000
    private const val MAX_SEGMENTS = 1_000

    /** A read overview line: its segments (gaps between them) and the tolerance it was thinned with. */
    data class Line(val segments: List<List<GeoPoint>>, val toleranceM: Int)

    /** One day's piece as read or made: its day key, its segments and its entry bytes (passed on as they are). */
    private class Entry(val key: Long, val segments: List<List<GeoPoint>>, val bytes: ByteArray)

    /**
     * Field 12's writer (the whole trip's line, 2026-12-04): retired – it writes nothing any more. The planner writes field 13
     * with [makeDays] (the planner's writer, captain 2026-12-05); kept only so the planner builds until it moves over.
     */
    @Suppress("UNUSED_PARAMETER")
    fun make(planCode: String, segments: List<List<GeoPoint>>, maxBytes: Int = MAX_BYTES): String? = null

    /**
     * The field text (Base64url) for the routed pieces of each day of [planCode] ([days]: one entry per day in tour order, each
     * the day's segments – a gap between them; empty = no route that day), thinned with the smallest tolerance that fits all
     * days; when none does, at the largest tolerance with whole days dropped from the back. Null = nothing to write (no day
     * keys, another day count, no routed day, not even the first day fits).
     */
    fun makeDays(planCode: String, days: List<List<List<GeoPoint>>>, maxBytes: Int = MAX_BYTES): String? {
        val keys = PlanCode.dayKeys(planCode) ?: return null
        if (keys.size != days.size) {
            Problems.warn("sync", "Overview line not sent: ${days.size} day piece(s) for a plan of ${keys.size} day(s)")
            return null
        }
        val pieces = days.map { d -> d.filter { it.size >= 2 }.take(MAX_SEGMENTS) }
        if (pieces.all { it.isEmpty() }) return null
        for (tol in TOLERANCES) {
            val entries = keys.indices.mapNotNull { i -> pieces[i].takeIf { it.isNotEmpty() }?.let { entry(keys[i], thin(it, tol)) } }
            val b = encode(tol.toInt(), entries)
            if (b.size <= maxBytes) return B64.encode(b)
            if (tol == TOLERANCES.last()) {
                // decision 6: whole days drop from the back until it fits; the one fallback holds for them
                for (n in entries.size - 1 downTo 1) {
                    val cut = encode(tol.toInt(), entries.take(n))
                    if (cut.size <= maxBytes) {
                        Problems.info("sync", "Overview line: the last ${entries.size - n} day piece(s) do not fit $maxBytes bytes – sent without them")
                        return B64.encode(cut)
                    }
                }
            }
        }
        Problems.info("sync", "Overview line not sent: not even the first day fits $maxBytes bytes at ${TOLERANCES.last().toInt()} m")
        return null
    }

    private fun thin(segs: List<List<GeoPoint>>, tol: Double) =
        segs.map { s -> TrackCode.simplify(s.map { TrackPt(it.lat, it.lon) }, tol).map { GeoPoint(it.lat, it.lon) } }

    /** The overview line in [text] for the plan [planCode]: the pieces of its days that are still the same, in tour order; null = none. */
    fun read(planCode: String?, text: String?): Line? {
        val (tol, days) = readDays(planCode, text) ?: return null
        return Line(days.filterNotNull().flatten(), tol)
    }

    /**
     * Per day of [planCode] its piece in [text] (null = none for that day: changed since, or not sent) and the tolerance; null
     * = no day has one, damaged, or no day keys.
     */
    fun readDays(planCode: String?, text: String?): Pair<Int, List<List<List<GeoPoint>>?>>? {
        if (planCode == null || text == null) return null
        val (tol, entries) = entries(text) ?: return null
        val keys = PlanCode.dayKeys(planCode) ?: return null
        val byKey = byKey(entries)
        val out = keys.map { byKey[it]?.segments }
        val lost = keys.size - out.count { it != null }
        if (lost > 0) Problems.trace("sync", "Overview line: $lost of ${keys.size} day piece(s) dropped (changed since the planner worked them out, or not sent)")
        return if (out.all { it == null }) null else tol to out
    }

    /**
     * [text] (field 13 of the version before) with only the pieces of the days of [planCode] that are still the same, in its
     * tour order, byte for byte – how the phone passes the planner's line on when it saves (it never writes its own). Null =
     * no day keeps its piece.
     */
    fun pass(planCode: String, text: String?): String? {
        if (text == null) return null
        val (tol, entries) = entries(text) ?: return null
        val keys = PlanCode.dayKeys(planCode) ?: return null
        val byKey = byKey(entries)
        val kept = keys.mapNotNull { byKey[it] }
        if (kept.isEmpty()) return null
        if (kept.size == entries.size && kept.indices.all { kept[it] === entries[it] }) return text
        return B64.encode(encode(tol, kept))
    }

    private fun byKey(entries: List<Entry>): Map<Long, Entry> {
        val m = HashMap<Long, Entry>()
        for (e in entries) if (e.key !in m) m[e.key] = e
        return m
    }

    /** The tolerance and the entries of [text]; null = damaged (reported) or empty. */
    private fun entries(text: String): Pair<Int, List<Entry>>? {
        val b = B64.decode(text) ?: return null
        return try {
            val r = In(b)
            if (r.varint() != FORMAT) return damaged("another format")
            val tol = r.varint().also { require(it in 0..10_000) }.toInt()
            val n = r.varint().also { require(it in 0..PlanCode.MAX_DAYS.toLong()) }.toInt()
            var total = 0L
            val out = List(n) {
                val len = r.varint().also { require(it in 1..r.left().toLong()) }.toInt()
                val bytes = r.take(len)
                val e = In(bytes)
                val key = e.varint().also { require(it in 0..0xffffffffL) }
                val segs = e.varint().also { require(it in 1..MAX_SEGMENTS.toLong()) }.toInt()
                val sizes = IntArray(segs) { e.varint().also { v -> require(v in 2..MAX_POINTS.toLong()) }.toInt() }
                total += sizes.sumOf { it.toLong() }
                require(total <= MAX_POINTS)
                var lat = 0L; var lon = 0L
                val pts = sizes.map { size ->
                    List(size) {
                        lat += e.zigzag(); lon += e.zigzag()
                        GeoPoint(lat / SCALE, lon / SCALE).also { p -> require(p.lat in -90.0..90.0 && p.lon in -180.0..180.0) }
                    }
                }
                Entry(key, pts, bytes) // extra bytes at the end of the entry: a later format's – ignored
            }
            if (out.isEmpty()) null else tol to out
        } catch (e: IndexOutOfBoundsException) {
            damaged("cut off", e)
        } catch (e: IllegalArgumentException) {
            damaged("damaged", e)
        }
    }

    private fun damaged(why: String, e: Exception? = null): Pair<Int, List<Entry>>? {
        Problems.warn("sync", "Overview line of a synced plan ignored ($why) – the phone routes the trip itself", e)
        return null
    }

    /** One day's entry: its key and its thinned segments. */
    private fun entry(key: Long, segs: List<List<GeoPoint>>): Entry {
        val out = Out()
        out.varint(key); out.varint(segs.size.toLong())
        segs.forEach { out.varint(it.size.toLong()) }
        var lat = 0L; var lon = 0L
        for (s in segs) for (p in s) {
            val la = (p.lat.coerceIn(-90.0, 90.0) * SCALE).roundToLong()
            val lo = (p.lon.coerceIn(-180.0, 180.0) * SCALE).roundToLong()
            out.zigzag(la - lat); out.zigzag(lo - lon); lat = la; lon = lo
        }
        return Entry(key, segs, out.toArray())
    }

    private fun encode(tol: Int, entries: List<Entry>): ByteArray {
        val out = Out()
        out.varint(FORMAT); out.varint(tol.toLong()); out.varint(entries.size.toLong())
        for (e in entries) { out.varint(e.bytes.size.toLong()); e.bytes.forEach { out.byte(it.toInt()) } }
        return out.toArray()
    }

    private class Out {
        private var buf = ByteArray(256)
        private var size = 0
        fun byte(v: Int) { if (size == buf.size) buf = buf.copyOf(buf.size * 2); buf[size++] = v.toByte() }
        fun varint(v: Long) { var x = v; while (x >= 0x80) { byte(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; byte(x.toInt()) }
        fun zigzag(v: Long) = varint((v shl 1) xor (v shr 63))
        fun toArray() = buf.copyOf(size)
    }

    private class In(private val b: ByteArray) {
        private var pos = 0
        fun left() = b.size - pos
        fun byte(): Int { if (pos >= b.size) throw IndexOutOfBoundsException(); return b[pos++].toInt() and 0xff }
        fun varint(): Long {
            var result = 0L; var shift = 0
            while (true) {
                val v = byte()
                result = result or ((v and 0x7f).toLong() shl shift)
                if (v and 0x80 == 0) return result
                shift += 7
                require(shift < 63)
            }
        }
        fun zigzag(): Long { val v = varint(); return (v ushr 1) xor -(v and 1) }
        fun take(n: Int): ByteArray { if (n > left()) throw IndexOutOfBoundsException(); return b.copyOfRange(pos, pos + n).also { pos += n } }
    }
}
