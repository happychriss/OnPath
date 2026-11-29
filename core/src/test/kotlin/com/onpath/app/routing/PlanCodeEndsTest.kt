package com.onpath.app.routing

import com.onpath.app.data.MultiDay
import com.onpath.app.plansync.RouteItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tags 8 (marked trails) and 9 (open day ends) of the plan code (Chriss 2026-11-29), in both directions. */
class PlanCodeEndsTest {
    private val pts = listOf(GeoPoint(47.0, 11.0), GeoPoint(47.1, 11.1), GeoPoint(47.2, 11.2), GeoPoint(47.3, 11.3))
    private val ends = listOf(OpenEnd(0, 47.05432, 11.05123), OpenEnd(2, 47.25, 11.25))
    private val plan = SharedPlan(pts, Activity.BIKE_TOURING, days = 4, nights = mapOf(1 to NightMark.OVERNIGHT), trails = MarkedTrails.MORE, openEnds = ends)

    @Test fun trailsAndEndsSurviveTheRoundTrip() {
        val got = PlanCode.decode(PlanCode.encode(plan))!!
        assertEquals(MarkedTrails.MORE, got.trails)
        assertEquals(ends, got.openEnds)
        assertEquals("the same code again (no sync ping-pong)", PlanCode.encode(plan), PlanCode.encode(got))
    }

    @Test fun anOlderAppReadsANewCodeWithoutThem() {
        val old = PlanCode.decode(PlanCode.encode(plan), knownTags = 7)!!
        assertNull(old.trails); assertNull(old.openEnds)
        assertEquals(plan.nights, old.nights); assertEquals(4, old.days); assertEquals(pts, old.points)
    }

    @Test fun aNewAppReadsAnOldCodeAsUnknown() {
        val got = PlanCode.decode(PlanCode.encode(plan.copy(trails = null, openEnds = null)))!!
        assertNull(got.trails); assertNull(got.openEnds)
    }

    @Test fun aNormalPlanCarriesNoEndsAndANormalPlanWithoutTrailsKeepsItsBytes() {
        val p = SharedPlan(pts, Activity.HIKE)
        assertEquals(PlanCode.encode(p), PlanCode.encode(p.copy(openEnds = ends)))
        assertNull(PlanCode.decode(PlanCode.encode(p.copy(openEnds = ends)))!!.openEnds)
        assertEquals(MarkedTrails.LESS, PlanCode.decode(PlanCode.encode(p.copy(trails = MarkedTrails.LESS)))!!.trails)
    }

    @Test fun aTrailsValueOutOfRangeIsIgnored() {
        assertNull("not written", PlanCode.decode(PlanCode.encode(plan.copy(trails = 3)))!!.trails)
    }

    @Test fun damagedEndsAreIgnoredAndThePlanStays() {
        // cut off / a plan point that does not exist: ends that cannot be written are not written
        assertNull(PlanCode.decode(PlanCode.encode(plan.copy(openEnds = listOf(OpenEnd(3, 47.0, 11.0)))))!!.openEnds)
        assertNull(PlanCode.decode(PlanCode.encode(plan.copy(openEnds = listOf(OpenEnd(0, Double.NaN, 11.0)))))!!.openEnds)
        assertNotNull(PlanCode.decode(PlanCode.encode(plan.copy(openEnds = emptyList())))!!.openEnds)
    }

    @Test fun theStoredTourKeepsTheEndsAndPassesThemOn() {
        val days = MultiDay.of(plan)!!
        assertEquals(ends, MultiDay.fromJson(days.toJson())!!.openEnds)
        assertEquals(ends, days.into(SharedPlan(pts, plan.activity)).openEnds)
        assertTrue(RouteItems.samePlan(PlanCode.encode(plan), PlanCode.encode(days.into(plan.copy(days = null, openEnds = null)))))
        assertNull("older stored days", MultiDay.fromJson("{\"days\":4,\"nights\":[]}")!!.openEnds)
    }

    /** A plan saved before the level existed sends exactly what it sent before: an update of the app is no edit for the sync. */
    @Test fun aPlanWithoutALevelIsNoChangeForTheSync() {
        val t = com.onpath.app.data.Tour(1, com.onpath.app.data.TourKind.PLANNED, "Alt", 0L, "BIKE_TOURING", 2, 1.0, 0.0, 0.0, 0.0, "done",
            pts.map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, null) }, uuid = "u")
        assertTrue(RouteItems.samePlan(RouteItems.planOf(t), PlanCode.encode(SharedPlan(pts, Activity.BIKE_TOURING, 2))))
        assertEquals(false, RouteItems.samePlan(RouteItems.planOf(t.copy(trails = 1)), RouteItems.planOf(t)))
    }
}
