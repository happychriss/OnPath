package com.onpath.app.sync

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * Field 13, the overview line per day (captain 2026-12-05 „the day is the unit“): derived, each day's piece bound to that day's
 * key, a gap where no route; whole days drop from the back when it does not fit. Field 12 (2026-12-04) is retired.
 */
class PlanOverviewTest {
    private val phone = SyncFormat.newDevice(ByteArray(8) { 1 })
    private val web = SyncFormat.newDevice(ByteArray(8) { 2 })
    private val id = SyncFormat.newId(ByteArray(16) { 5 })
    private val stops = listOf(GeoPoint(47.29, 13.05), GeoPoint(47.94, 11.50), GeoPoint(49.25, 10.24))
    private val e0 = GeoPoint(47.6, 12.3)
    private val e1 = GeoPoint(48.6, 10.9)
    // days: 1 = s0 → e0, 2 = e0 → s1 → e1, 3 = e1 → s2
    private val trip = SharedPlan(stops, Activity.BIKE_TOURING, days = 3, openEnds = listOf(OpenEnd(0, e0.lat, e0.lon), OpenEnd(1, e1.lat, e1.lon)),
        dayFacts = listOf(DayFacts(100_000, 900, 800, 20_000), null, DayFacts(90_000, 300, 400, 18_000)))
    private val code = PlanCode.encode(trip)
    /** Day 3 changed (its last point moved). */
    private val day3Moved = trip.copy(points = stops.take(2) + GeoPoint(49.3, 10.2), dayFacts = null)

    /** A wiggly line of [km] with a point every ~30 m (like a routed line: 12 395 points for 424 km). */
    private fun wiggly(from: GeoPoint, to: GeoPoint, km: Double): List<GeoPoint> {
        val n = (km * 1000 / 34).toInt()
        return List(n + 1) { i ->
            val t = i.toDouble() / n
            GeoPoint(from.lat + (to.lat - from.lat) * t + 0.004 * sin(i / 40.0), from.lon + (to.lon - from.lon) * t + 0.004 * sin(i / 23.0))
        }
    }

    private fun off(p: GeoPoint, line: List<GeoPoint>): Double = line.zipWithNext().minOf { (a, b) -> Geo.distanceToSegment(p, a, b) }

    private val short = listOf(listOf(listOf(stops[0], e0)), listOf(listOf(e0, stops[1], e1)), listOf(listOf(e1, stops[2])))

    @Test fun roundTripKeepsTheGapAndStaysWithinTheTolerance() {
        val a = wiggly(stops[0], e0, 60.0); val b1 = wiggly(e0, stops[1], 60.0); val b2 = wiggly(stops[1], e1, 90.0); val c = wiggly(e1, stops[2], 90.0)
        // day 2 has a gap (no route between its two stretches)
        val text = PlanOverview.makeDays(code, listOf(listOf(a), listOf(b1, b2), listOf(c)))!!
        val (tol, days) = PlanOverview.readDays(code, text)!!
        assertEquals(30, tol)
        assertEquals(listOf(1, 2, 1), days.map { it!!.size })
        val line = PlanOverview.read(code, text)!!
        assertEquals(4, line.segments.size)
        for ((orig, thin) in listOf(a, b1, b2, c).zip(line.segments)) {
            assertEquals(orig.first().lat, thin.first().lat, 1e-5); assertEquals(orig.last().lon, thin.last().lon, 1e-5)
            orig.filterIndexed { i, _ -> i % 7 == 0 }.forEach { p ->
                assertTrue("every real point within 30 m + rounding (${off(p, thin)})", off(p, thin) < 32.0)
            }
        }
    }

    @Test fun aLongTripStillFitsAnItem() {
        // 877 km in pieces like the owner's MV-MT trip: plan code + line stay under the blob size
        val far = GeoPoint(51.17, 6.93)
        val long = trip.copy(points = stops + far, days = 4, openEnds = trip.openEnds!! + OpenEnd(2, 50.0, 8.5), dayFacts = null)
        val lc = PlanCode.encode(long)
        val ends = listOf(stops[0], e0, e1, GeoPoint(50.0, 8.5), far)
        val text = PlanOverview.makeDays(lc, ends.zipWithNext().map { (f, t) -> listOf(wiggly(f, t, 877.0 / 4)) })!!
        val item = SyncItem(id, 10, web, title = "MV-MT", plan = lc, overview = text)
        val bytes = SyncFormat.encode(item)
        assertTrue("item ${bytes.size} bytes", bytes.size + 12 + 16 + 1 <= SyncFormat.MAX_BLOB)
        assertEquals(item, SyncFormat.decode(bytes))
        assertEquals(4, PlanOverview.readDays(lc, text)!!.second.count { it != null })
    }

    /** Decision 6: over 12 kB even at 100 m – whole days drop from the back; for them the one fallback holds. */
    @Test fun overTheLimitWholeDaysDropFromTheBack() {
        // a zigzag no tolerance up to 100 m thins: each day about the same size at every tolerance
        fun zig(from: GeoPoint, to: GeoPoint) = List(400) { i ->
            val t = i / 399.0
            GeoPoint(from.lat + (to.lat - from.lat) * t + if (i % 2 == 0) 0.003 else -0.003, from.lon + (to.lon - from.lon) * t)
        }
        val pieces = listOf(listOf(zig(stops[0], e0)), listOf(zig(e0, e1)), listOf(zig(e1, stops[2])))
        val all = PlanOverview.makeDays(code, pieces, maxBytes = 1_000_000)!!
        // room for about two days
        val limit = (B64.decode(all)!!.size * 0.72).toInt()
        val cut = PlanOverview.makeDays(code, pieces, maxBytes = limit)!!
        assertTrue(B64.decode(cut)!!.size <= limit)
        val days = PlanOverview.readDays(code, cut)!!.second
        assertEquals(100, PlanOverview.readDays(code, cut)!!.first)
        assertNotNull(days[0]); assertNotNull(days[1])
        assertNull("the last day dropped whole", days[2])
        assertNull("not even one day fits", PlanOverview.makeDays(code, pieces, maxBytes = 10))
    }

    /** Each day's piece belongs to that day: a changed day drops only its own. */
    @Test fun theLineOfAChangedDayIsDropped() {
        val text = PlanOverview.makeDays(code, short)!!
        assertEquals(3, PlanOverview.readDays(PlanCode.encode(trip.copy(title = "renamed", dayFacts = null)), text)!!.second.count { it != null })
        assertEquals(listOf(true, true, false), PlanOverview.readDays(PlanCode.encode(day3Moved), text)!!.second.map { it != null })
        assertNull("every day changed", PlanOverview.read(PlanCode.encode(trip.copy(activity = Activity.MTB)), text))
        assertNull(PlanOverview.read(code, "AAAA"))
        assertNull(PlanOverview.read(code, null))
    }

    @Test fun nothingToWriteWithoutARoutedStretch() {
        assertNull(PlanOverview.makeDays(code, listOf(emptyList(), emptyList(), emptyList())))
        assertNull(PlanOverview.makeDays(code, listOf(listOf(listOf(stops[0])), emptyList(), emptyList())))
        assertNull("another day count", PlanOverview.makeDays(code, short.take(2)))
        assertNull(PlanOverview.makeDays("not a code!", short))
        assertNull("field 12's writer is retired", PlanOverview.make(code, listOf(stops)))
    }

    /** Derived: new numbers or a new line alone are the same content – no new version, no conflict copy. */
    @Test fun dayNumbersAndTheLineAreNoContent() {
        val bare = PlanCode.encode(trip.copy(dayFacts = null))
        val a = SyncItem(id, 10, phone, title = "MV", plan = bare)
        val b = SyncItem(id, 20, web, title = "MV", plan = code, overview = PlanOverview.makeDays(code, short))
        assertTrue(a.sameContent(b.copy(updatedAt = 10, device = phone)))
        val m = SyncMerge.merge(a, b)
        assertEquals(b, m.winner); assertNull("no copy for new numbers", m.copy)
        // both sides wrote other numbers / pieces for the same plan: still no copy
        val c = b.copy(updatedAt = 15, device = phone, plan = PlanCode.encode(trip.copy(dayFacts = listOf(null, DayFacts(1, 2, 3, 4), null))),
            overview = PlanOverview.makeDays(code, listOf(short[0], emptyList(), emptyList())))
        assertNull("numbers alone never make a conflict copy", SyncMerge.merge(c, b).copy)
        val moved = SyncItem(id, 10, phone, title = "MV", plan = PlanCode.encode(day3Moved))
        assertTrue("a moved point is content", !moved.sameContent(b))
    }

    /** An app that knows fields up to 12 (0.18.19, the deployed planner) skips field 13 silently; field 12 is skipped now. */
    @Test fun anOldReaderSkipsTheLineWithoutAWarning() {
        Problems.clear()
        val plain = SyncItem(id, 10, web, title = "MV", plan = code)
        val text = PlanOverview.makeDays(code, short)!!
        val bytes = SyncFormat.encode(plain.copy(overview = text))
        val head = SyncFormat.encode(plain).size
        assertEquals(13, bytes[head].toInt())
        assertEquals("an older reader: the plan as before", plain, SyncFormat.decode(bytes, knownTags = 12))
        val asTwelve = bytes.copyOf().also { it[head] = 12 }
        assertEquals("field 12 is read no more", plain, SyncFormat.decode(asTwelve))
        assertEquals(emptyList<Problems.Entry>(), Problems.snapshot().filter { it.level >= Problems.Level.WARN })
    }

    @Test fun theLineOnlyTravelsWithALivePlan() {
        val text = PlanOverview.makeDays(code, short)!!
        assertNull(SyncFormat.decode(SyncFormat.encode(SyncItem(id, 10, web, deleted = true, plan = code, overview = text)))!!.overview)
        assertNull(SyncFormat.decode(SyncFormat.encode(SyncItem(id, 10, web, kind = SyncItem.TRACK, overview = text)))!!.overview)
    }

    /** The phone saves the trip again: a rename passes everything on; a changed day loses only its numbers and its piece. */
    @Test fun theLedgerPassesThemOnDayByDay() {
        val l = SyncLedger.empty()
        val text = PlanOverview.makeDays(code, short)!!
        l.save(id, code, "MV", 10, web, overview = text)
        val phoneCode = PlanCode.encode(trip.copy(title = "MV (Handy)", dayFacts = null))
        val renamed = l.save(id, phoneCode, "MV (Handy)", 20, phone)!!
        assertEquals(trip.dayFacts, PlanCode.decode(renamed.plan!!)!!.dayFacts)
        assertEquals("byte for byte", text, renamed.overview)
        assertEquals(renamed, SyncLedger.read(l.write()).get(id))
        val moved = l.save(id, PlanCode.encode(day3Moved), "MV", 30, phone)!!
        assertEquals(listOf(trip.dayFacts!![0], null, null), PlanCode.decode(moved.plan!!)!!.dayFacts)
        assertEquals(listOf(true, true, false), PlanOverview.readDays(moved.plan!!, moved.overview)!!.second.map { it != null })
        assertEquals("the kept pieces as they were", PlanOverview.readDays(code, text)!!.second.take(2), PlanOverview.readDays(moved.plan!!, moved.overview)!!.second.take(2))
        val other = l.save(id, PlanCode.encode(trip.copy(activity = Activity.MTB, dayFacts = null)), "MV", 40, phone)!!
        assertNull(PlanCode.decode(other.plan!!)!!.dayFacts)
        assertNull(other.overview)
    }

    /** The exact bytes of field 13 (for the planner's writer). */
    @Test fun theLayoutOfFieldThirteen() {
        val keys = PlanCode.dayKeys(code)!!
        val text = PlanOverview.makeDays(code, listOf(listOf(listOf(GeoPoint(47.0, 13.0), GeoPoint(47.00001, 13.00002))), emptyList(), emptyList()))!!
        val b = B64.decode(text)!!.map { it.toInt() and 0xff }
        val key = mutableListOf<Int>().apply { var y = keys[0]; while (y >= 0x80) { add(((y and 0x7f) or 0x80).toInt()); y = y ushr 7 }; add(y.toInt()) }
        fun zz(v: Long): List<Int> { var y = (v shl 1) xor (v shr 63); val o = mutableListOf<Int>(); while (y >= 0x80) { o += ((y and 0x7f) or 0x80).toInt(); y = y ushr 7 }; o += y.toInt(); return o }
        val entry = key + listOf(1, 2) + zz(4_700_000) + zz(1_300_000) + zz(1) + zz(2)
        assertEquals(listOf(1, 30, 1, entry.size) + entry, b)
    }
}
