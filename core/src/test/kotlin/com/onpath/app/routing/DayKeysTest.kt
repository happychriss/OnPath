package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [PlanCode.dayKeys] – the one shared day key (captain 2026-12-05 „the day is the unit“): from the code's bytes only, places
 * only – never grey / blue, an index, a name or the night's kind.
 */
class DayKeysTest {
    private val pts = listOf(GeoPoint(47.0, 11.0), GeoPoint(47.1, 11.1), GeoPoint(47.2, 11.2), GeoPoint(47.3, 11.3), GeoPoint(47.4, 11.4))
    private val ends = listOf(OpenEnd(0, 47.05432, 11.05123), OpenEnd(2, 47.25, 11.25), OpenEnd(3, 47.35, 11.35))
    // days: 1 = p0 → e0, 2 = e0 → p1 (blue), 3 = p1 → p2 → e1, 4 = e1 → p3 → e2, 5 = e2 → p4
    private val trip = SharedPlan(pts, Activity.HIKE, sac = 3, pinned = setOf(2), days = 5, nights = mapOf(1 to NightMark.OVERNIGHT),
        trails = MarkedTrails.LESS, openEnds = ends,
        anchors = mapOf(2 to Anchors(listOf(GeoPoint(47.15, 11.16)), listOf(GeoPoint(47.22, 11.21))), 4 to Anchors(listOf(GeoPoint(47.38, 11.39)), emptyList())))
    private fun keys(p: SharedPlan) = PlanCode.dayKeys(PlanCode.encode(p))!!

    @Test fun oneKeyPerDay() = assertEquals(5, keys(trip).size)

    @Test fun keysAreBitIdenticalAfterEncodeDecode() {
        for (p in listOf(trip, trip.copy(anchors = emptyMap()), trip.copy(trails = null, pinned = emptySet()))) {
            val code = PlanCode.encode(p)
            assertEquals(PlanCode.dayKeys(code), PlanCode.dayKeys(PlanCode.encode(PlanCode.decode(code)!!)))
        }
    }

    /** grey → blue: an end turned into a plan point with a night mark at its 1e-5° place – every day keeps its key. */
    @Test fun aGreyEndTurnedBlueKeepsTheNeighboursKeys() {
        for (base in listOf(trip, trip.copy(anchors = emptyMap()))) {
            val e = ends[1]
            val blue = base.copy(points = pts.take(3) + GeoPoint(e.lat, e.lon) + pts.drop(3),
                pinned = base.pinned, nights = mapOf(1 to NightMark.OVERNIGHT, 3 to NightMark.OVERNIGHT),
                anchors = base.anchors.mapKeys { if (it.key >= 3) it.key + 1 else it.key },
                openEnds = listOf(ends[0], ends[2].copy(after = 4)))
            assertEquals(keys(base), keys(blue))
            // a hotel there, or pinned: still the same places
            assertEquals(keys(base), keys(blue.copy(nights = mapOf(1 to NightMark.OVERNIGHT, 3 to NightMark(Hotel("Post"))), pinned = base.pinned + 3)))
        }
    }

    /** A trip with only blue nights (no tag 9) has keys too. */
    @Test fun onlyBlueNightsHaveKeys() {
        val blue = SharedPlan(pts, Activity.BIKE_TOURING, days = 3, nights = mapOf(1 to NightMark.OVERNIGHT, 3 to NightMark(Hotel("Post"))))
        val k = keys(blue)
        assertEquals(3, k.size)
        assertEquals("the night's kind is no place", k, keys(blue.copy(nights = mapOf(1 to NightMark.OVERNIGHT, 3 to NightMark.OVERNIGHT))))
    }

    @Test fun aChangeInsideADayChangesOnlyThatDay() {
        val k = keys(trip)
        fun diff(p: SharedPlan) = keys(p).indices.filter { keys(p)[it] != k[it] }
        assertEquals("p2 moved", listOf(2), diff(trip.copy(points = pts.take(2) + GeoPoint(47.21, 11.2) + pts.drop(3))))
        assertEquals("p2 unpinned", listOf(2), diff(trip.copy(pinned = emptySet())))
        assertEquals("p2's detour", listOf(2), diff(trip.copy(anchors = trip.anchors - 2)))
        assertEquals("the end of day 3 moved: days 3 and 4", listOf(2, 3), diff(trip.copy(openEnds = listOf(ends[0], OpenEnd(2, 47.26, 11.25), ends[2]))))
        assertEquals("the night p1 moved: days 2 and 3", listOf(1, 2), diff(trip.copy(points = pts.take(1) + GeoPoint(47.11, 11.1) + pts.drop(2))))
        assertEquals("the last point's detour: day 5", listOf(4), diff(trip.copy(anchors = trip.anchors - 4)))
        assertEquals("names, title, description, limits: no day", emptyList<Int>(),
            diff(trip.copy(title = "x", names = mapOf(1 to "Hof"), description = "d", limits = DayLimits(300, 1000))))
        assertEquals("activity: every day", k.indices.toList(), diff(trip.copy(activity = Activity.MTB)))
        assertEquals("level: every day", k.indices.toList(), diff(trip.copy(sac = 2)))
        assertEquals("trails: every day", k.indices.toList(), diff(trip.copy(trails = MarkedTrails.MORE)))
    }

    @Test fun noKeysWhenTheCodeDoesNotGiveEveryDay() {
        assertNull("days − 1 ≠ marks + ends: the device works the ends out", PlanCode.dayKeys(PlanCode.encode(trip.copy(openEnds = ends.take(2)))))
        assertNull(PlanCode.dayKeys(PlanCode.encode(trip.copy(openEnds = null))))
        assertNull("a normal plan", PlanCode.dayKeys(PlanCode.encode(SharedPlan(pts, Activity.HIKE))))
        assertNull(PlanCode.dayKeys("not a code!"))
        assertNotNull("marks beyond N: N = marks + 1", PlanCode.dayKeys(PlanCode.encode(SharedPlan(pts, Activity.HIKE, days = 1, nights = mapOf(2 to NightMark.OVERNIGHT)))))
    }

    @Test fun twoEndsOnOneLegMakeADayWithoutInnerPoints() {
        val two = trip.copy(days = 6, openEnds = listOf(ends[0], ends[1], OpenEnd(2, 47.27, 11.27), ends[2]))
        val k = keys(two)
        assertEquals(6, k.size)
        assertEquals(k.size, k.toSet().size)
    }

    /**
     * Test vectors – the planner computes the same keys (shared code compiled into the web as it is); a change here is a
     * format change: every stored and synced number loses its day.
     */
    @Test fun vectors() {
        assertEquals(listOf(3653537076L, 698834678L, 1502852030L, 808107077L, 627138184L), keys(trip))
        val plain = SharedPlan(listOf(GeoPoint(48.0, 9.0), GeoPoint(48.5, 9.5), GeoPoint(49.0, 10.0)), Activity.BIKE_TOURING, days = 2,
            nights = mapOf(1 to NightMark.OVERNIGHT))
        // by hand: FNV-1a over [0, 2, 0, zz(4800000), zz(900000), 0, 0, zz(4850000), zz(950000), 0] and the same for day 2
        assertEquals(listOf(3391808052L, 4232107625L), keys(plain))
    }

    @Test fun keysDifferBetweenDays() {
        val k = keys(trip)
        assertNotEquals(k[0], k[1])
        assertEquals(k.size, k.toSet().size)
    }
}
