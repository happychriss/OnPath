package com.onpath.app.sync

import com.onpath.app.data.Geo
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

/** Field 12, the overview line (captain 2026-12-04 night decision): derived, bound to its plan code, a gap where no route. */
class PlanOverviewTest {
    private val phone = SyncFormat.newDevice(ByteArray(8) { 1 })
    private val web = SyncFormat.newDevice(ByteArray(8) { 2 })
    private val id = SyncFormat.newId(ByteArray(16) { 5 })
    private val stops = listOf(GeoPoint(47.29, 13.05), GeoPoint(47.94, 11.50), GeoPoint(49.25, 10.24))
    private val trip = SharedPlan(stops, Activity.BIKE_TOURING, days = 3, openEnds = listOf(OpenEnd(0, 47.6, 12.3), OpenEnd(1, 48.6, 10.9)),
        dayFacts = listOf(DayFacts(100_000, 900, 800, 20_000), null, DayFacts(90_000, 300, 400, 18_000)))
    private val code = PlanCode.encode(trip)

    /** A wiggly line of [km] with a point every ~30 m (like a routed line: 12 395 points for 424 km). */
    private fun wiggly(from: GeoPoint, to: GeoPoint, km: Double): List<GeoPoint> {
        val n = (km * 1000 / 34).toInt()
        return List(n + 1) { i ->
            val t = i.toDouble() / n
            GeoPoint(from.lat + (to.lat - from.lat) * t + 0.004 * sin(i / 40.0), from.lon + (to.lon - from.lon) * t + 0.004 * sin(i / 23.0))
        }
    }

    private fun off(p: GeoPoint, line: List<GeoPoint>): Double = line.zipWithNext().minOf { (a, b) -> Geo.distanceToSegment(p, a, b) }

    @Test fun roundTripKeepsTheGapAndStaysWithinTheTolerance() {
        val a = wiggly(stops[0], stops[1], 120.0); val b = wiggly(stops[1], stops[2], 180.0)
        val text = PlanOverview.make(code, listOf(a, b))!!
        val line = PlanOverview.read(code, text)!!
        assertEquals("two stretches, a gap between", 2, line.segments.size)
        assertEquals(30, line.toleranceM)
        for ((orig, thin) in listOf(a, b).zip(line.segments)) {
            assertEquals(orig.first().lat, thin.first().lat, 1e-5); assertEquals(orig.last().lon, thin.last().lon, 1e-5)
            orig.filterIndexed { i, _ -> i % 7 == 0 }.forEach { p ->
                assertTrue("every real point within 30 m + rounding (${off(p, thin)})", off(p, thin) < 32.0)
            }
        }
    }

    @Test fun aLongTripStillFitsAnItem() {
        // 877 km in pieces like the owner's MV-MT trip: plan code + line stay under the blob size
        val legs = listOf(stops[0] to stops[1], stops[1] to stops[2], stops[2] to GeoPoint(51.17, 6.93))
        val line = legs.map { (f, t) -> wiggly(f, t, 877.0 / 3) }
        val text = PlanOverview.make(code, line)!!
        val item = SyncItem(id, 10, web, title = "MV-MT", plan = code, overview = text)
        val bytes = SyncFormat.encode(item)
        assertTrue("item ${bytes.size} bytes", bytes.size + 12 + 16 + 1 <= SyncFormat.MAX_BLOB)
        assertEquals(item, SyncFormat.decode(bytes))
    }

    @Test fun theLineOfAnotherPlanIsDropped() {
        val text = PlanOverview.make(code, listOf(wiggly(stops[0], stops[2], 50.0)))!!
        assertNotNull(PlanOverview.read(PlanCode.encode(trip.copy(title = "renamed", dayFacts = null)), text))
        assertNull(PlanOverview.read(PlanCode.encode(trip.copy(points = stops.take(2) + GeoPoint(49.3, 10.2))), text))
        assertNull(PlanOverview.read(PlanCode.encode(trip.copy(activity = Activity.MTB)), text))
        assertNull(PlanOverview.read(code, "AAAA"))
        assertNull(PlanOverview.read(code, null))
    }

    @Test fun nothingToWriteWithoutARoutedStretch() {
        assertNull(PlanOverview.make(code, emptyList()))
        assertNull(PlanOverview.make(code, listOf(listOf(stops[0]))))
        assertNull(PlanOverview.make("not a code!", listOf(stops)))
    }

    /** Derived: new numbers or a new line alone are the same content – no new version, no conflict copy. */
    @Test fun dayNumbersAndTheLineAreNoContent() {
        val bare = PlanCode.encode(trip.copy(dayFacts = null))
        val a = SyncItem(id, 10, phone, title = "MV", plan = bare)
        val b = SyncItem(id, 20, web, title = "MV", plan = code, overview = PlanOverview.make(code, listOf(stops)))
        assertTrue(a.sameContent(b.copy(updatedAt = 10, device = phone)))
        val m = SyncMerge.merge(a, b)
        assertEquals(b, m.winner); assertNull("no copy for new numbers", m.copy)
        val moved = SyncItem(id, 10, phone, title = "MV", plan = PlanCode.encode(trip.copy(points = stops.take(2) + GeoPoint(49.3, 10.2))))
        assertTrue("a moved point is content", !moved.sameContent(b))
    }

    @Test fun anOldReaderSkipsTheLine() {
        val plain = SyncItem(id, 10, web, title = "MV", plan = code)
        val text = PlanOverview.make(code, listOf(stops))!!
        val bytes = SyncFormat.encode(plain.copy(overview = text))
        val head = SyncFormat.encode(plain).size
        assertEquals(12, bytes[head].toInt())
        val renumbered = bytes.copyOf().also { it[head] = 99 }
        assertEquals("a tag it does not know: the plan as before", plain, SyncFormat.decode(renumbered))
    }

    @Test fun theLineOnlyTravelsWithALivePlan() {
        val text = PlanOverview.make(code, listOf(stops))!!
        assertNull(SyncFormat.decode(SyncFormat.encode(SyncItem(id, 10, web, deleted = true, plan = code, overview = text)))!!.overview)
        assertNull(SyncFormat.decode(SyncFormat.encode(SyncItem(id, 10, web, kind = SyncItem.TRACK, overview = text)))!!.overview)
    }

    /** The phone saves the trip again (a rename): the planner's numbers and line pass on; after a moved point both are gone. */
    @Test fun theLedgerPassesThemOnUnchangedAndDropsThemWithTheLine() {
        val l = SyncLedger.empty()
        val text = PlanOverview.make(code, listOf(stops))!!
        l.save(id, code, "MV", 10, web, overview = text)
        val phoneCode = PlanCode.encode(trip.copy(title = "MV (Handy)", dayFacts = null))
        val renamed = l.save(id, phoneCode, "MV (Handy)", 20, phone)!!
        assertEquals(trip.dayFacts, PlanCode.decode(renamed.plan!!)!!.dayFacts)
        assertEquals(text, renamed.overview)
        assertEquals(renamed, SyncLedger.read(l.write()).get(id))
        val moved = l.save(id, PlanCode.encode(trip.copy(points = stops.take(2) + GeoPoint(49.3, 10.2), dayFacts = null)), "MV", 30, phone)!!
        assertNull(PlanCode.decode(moved.plan!!)!!.dayFacts)
        assertNull(moved.overview)
    }
}
