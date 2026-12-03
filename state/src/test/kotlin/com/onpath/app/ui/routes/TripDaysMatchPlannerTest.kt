package com.onpath.app.ui.routes

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import com.onpath.app.routing.WayAttrs
import com.onpath.app.routing.WaypointInsertion
import com.onpath.app.data.Geo
import com.onpath.app.time.Factors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The days of a trip on the phone are the planner's days (Chriss 2026-11-29, day 4 of his Munich–Venice trip): the same
 * start and end per day. The open (grey) day ends do not travel and the phone works them out along its stored line, which
 * has no way attributes – so with the very same line they land elsewhere than in the planner, whose line has them.
 */
class TripDaysMatchPlannerTest {
    /** ~100 km straight north, the first half rough ground (slower), the second half asphalt. */
    private val routed = (0..1000).map { i ->
        GeoPoint(47.0 + i * 0.0009, 11.0, 500.0, way = if (i < 500) WayAttrs("path", "ground") else WayAttrs("road", "asphalt"))
    }
    private val points = listOf(routed[0], routed[700], routed[1000]).map { GeoPoint(it.lat, it.lon) }
    private val plan = SharedPlan(points, Activity.BIKE_TOURING, days = 4, limits = DayLimits(240, 300), nights = mapOf(1 to NightMark.OVERNIGHT))

    @Test fun theOpenDayEndsOnThePhoneAreThePlanners() {
        val planner = PlanDays.of(plan, DayLine.of(routed, plan.activity, Factors.ONE))
        val sent = plan.copy(openEnds = PlanDays.openEnds(planner, WaypointInsertion.routeIndices(plan.points, routed)))
        // what arrives: the plan code; the phone's stored line is the same line as it is read from the database (no ways)
        val got = PlanCode.decode(PlanCode.encode(sent))!!
        val stored = routed.map { GeoPoint(it.lat, it.lon, it.ele) }
        val tour = Tour(1, TourKind.PLANNED, "Trip", 0L, got.activity.name, got.sac, 0.0, 0.0, 0.0, 0.0, "done",
            got.points.map { GpxWaypoint(it.lat, it.lon, null) }, uuid = "u", days = MultiDay.of(got))
        val phone = DayPick.days(tour, stored, got.activity, Factors.ONE)!!.first
        assertEquals("the number of days", planner.days.size, phone.days.size)
        assertTrue("the trip has open day ends", planner.proposals.isNotEmpty())
        for ((a, b) in planner.days.zip(phone.days)) {
            val off = if (a.end == null || b.end == null) 0.0 else Geo.distance(a.end!!.point, b.end!!.point)
            assertTrue("day ${a.number} ends ${off.toInt()} m from the planner's day end", off <= DayPick.SAME_END_M)
        }
    }

    /**
     * One day, one time (Chriss 2026-12-02 22:04: the same day showed 30 min on the phone and 35 in the planner): the route stored
     * on the phone keeps its way attributes, so its day sheet times every day – and the trip – as the planner does.
     */
    @Test fun aStoredTripsDaysHaveThePlannersTimes() {
        val planner = PlanDays.of(plan, DayLine.of(routed, plan.activity, Factors.ONE))
        val sent = plan.copy(openEnds = PlanDays.openEnds(planner, WaypointInsertion.routeIndices(plan.points, routed)))
        val got = PlanCode.decode(PlanCode.encode(sent))!!
        com.onpath.app.testkit.JdbcTours().use { db ->
            // the phone routes the trip itself and stores the line (SyncedRoutingSlice) – read back as the day sheet reads it
            val id = db.insertTour(TourKind.PLANNED, "Trip", got.activity.name, got.sac,
                segments = listOf(routed.map { com.onpath.app.gpx.TrackPoint.of(it) }), uuid = "u", days = MultiDay.of(got),
                waypoints = got.points.map { GpxWaypoint(it.lat, it.lon, null) })
            val stored = db.loadSegments(id).flatten().map { it.toGeo() }
            val phone = DayPick.days(db.getTour(id)!!, stored, got.activity, Factors.ONE)!!.first
            assertEquals(planner.days.size, phone.days.size)
            for ((a, b) in planner.days.zip(phone.days))
                assertEquals("day ${a.number}: the planner's time", a.timeS, b.timeS, 1.0)
            assertEquals("the trip", planner.days.sumOf { it.timeS }, phone.days.sumOf { it.timeS }, 1.0)
        }
    }
}
