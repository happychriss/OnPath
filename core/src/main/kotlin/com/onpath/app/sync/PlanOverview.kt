package com.onpath.app.sync

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import kotlin.math.roundToLong

/**
 * The overview line of a synced multi-day tour (captain 2026-12-04 „route not ready“, night decision): the planner's routed
 * line thinned out, so the phone knows which maps and routing parts all days need, can guard the map clean-up and show a
 * preview without routing the whole trip. Sync item field 12 only (too big for a link or a QR code). Derived, never
 * content ([SyncItem.sameContent] ignores it), written only by the planner; the phone passes it on as it is.
 *
 * It belongs to the plan code it came with: it carries that code's [PlanCode.contentKey], and a reader whose plan has
 * another key (points, days, nights, ends, activity, level or trails changed) drops it. A stretch without a route (rule 2:
 * no way found, not routed) is a gap: the line is cut into segments there, the straight piece is never in it.
 *
 * Format 1 (bytes): varint format (1), the key ([PlanCode.ContentKey], five varints), varint tolerance in metres, varint segment count, per segment its point
 * count (varint), then per point lat and lon in 1e-5° as zigzag varint deltas to the point before (across segments).
 * Reading never throws: anything damaged is null (reported).
 *
 * Tolerance (measured 2026-12-04 on a routed 424 km bike line, 12 395 points): 30 m → 1 103 points, ~9.4 bytes a km, so
 * 877 km ≈ 8.3 kB; 100 m → ~4.2 bytes a km. [TOLERANCES] start at 30 m and stop at 100 m: the thinned line stays within the
 * tolerance of the real one – far inside the map corridor ([com.onpath.app.cells.TourCorridor.CORRIDOR_M], 10 km); the day
 * ends from the planner stay where it put them (placed on the line by order and leg, never dropped by a distance). Longer than
 * [MAX_BYTES] even at 100 m (beyond ~2 800 km) = no overview line: the phone routes as before (the one fallback).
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

    /**
     * The field text (Base64url) for the routed [segments] of [planCode] (each segment a stretch with a route; a gap
     * between them), thinned with the smallest tolerance that fits; null = nothing to write (no key, no points, too long).
     */
    fun make(planCode: String, segments: List<List<GeoPoint>>, maxBytes: Int = MAX_BYTES): String? {
        val key = PlanCode.contentKey(planCode) ?: return null
        val segs = segments.filter { it.size >= 2 }.take(MAX_SEGMENTS)
        if (segs.isEmpty()) return null
        for (tol in TOLERANCES) {
            val thin = segs.map { s -> TrackCode.simplify(s.map { TrackPt(it.lat, it.lon) }, tol).map { GeoPoint(it.lat, it.lon) } }
            val b = encode(key, tol.toInt(), thin)
            if (b.size <= maxBytes) return B64.encode(b)
        }
        Problems.info("sync", "Overview line not sent: ${segs.sumOf { it.size }} points do not fit $maxBytes bytes at ${TOLERANCES.last().toInt()} m")
        return null
    }

    /** The overview line in [text] for the plan [planCode]; null = none, damaged, or it belongs to another plan. */
    fun read(planCode: String?, text: String?): Line? {
        if (planCode == null || text == null) return null
        val b = B64.decode(text) ?: return null
        return try {
            val r = In(b)
            if (r.varint() != FORMAT) return damaged("another format")
            val theirs = PlanCode.ContentKey(List(PlanCode.ContentKey.PARTS.size) { r.varint() })
            val mine = PlanCode.contentKey(planCode)
            if (theirs != mine) {
                Problems.trace("sync", "Overview line dropped: ${theirs.changed(mine)} changed since the planner worked it out")
                return null
            }
            val tol = r.varint().also { require(it in 0..10_000) }.toInt()
            val n = r.varint().also { require(it in 1..MAX_SEGMENTS.toLong()) }.toInt()
            val sizes = IntArray(n) { r.varint().also { v -> require(v in 2..MAX_POINTS.toLong()) }.toInt() }
            require(sizes.sumOf { it.toLong() } <= MAX_POINTS)
            var lat = 0L; var lon = 0L
            val segs = sizes.map { size ->
                List(size) {
                    lat += r.zigzag(); lon += r.zigzag()
                    GeoPoint(lat / SCALE, lon / SCALE).also { p -> require(p.lat in -90.0..90.0 && p.lon in -180.0..180.0) }
                }
            }
            Line(segs, tol)
        } catch (e: IndexOutOfBoundsException) {
            damaged("cut off", e)
        } catch (e: IllegalArgumentException) {
            damaged("damaged", e)
        }
    }

    private fun damaged(why: String, e: Exception? = null): Line? {
        Problems.warn("sync", "Overview line of a synced plan ignored ($why) – the phone routes the trip itself", e)
        return null
    }

    private fun encode(key: PlanCode.ContentKey, tol: Int, segs: List<List<GeoPoint>>): ByteArray {
        val out = Out()
        out.varint(FORMAT); key.parts.forEach { out.varint(it) }; out.varint(tol.toLong()); out.varint(segs.size.toLong())
        segs.forEach { out.varint(it.size.toLong()) }
        var lat = 0L; var lon = 0L
        for (s in segs) for (p in s) {
            val la = (p.lat.coerceIn(-90.0, 90.0) * SCALE).roundToLong()
            val lo = (p.lon.coerceIn(-180.0, 180.0) * SCALE).roundToLong()
            out.zigzag(la - lat); out.zigzag(lo - lon); lat = la; lon = lo
        }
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
    }
}
