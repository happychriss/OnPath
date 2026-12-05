package com.onpath.app.domain.plan

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import com.onpath.app.routing.WaypointInsertion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner 2026-12-05 (docs/team/items/2026-12-05-long-trips-the-day-is-the-unit.md): „Der Ort der Übernachtung gilt immer. Das
 * Handy routet dann dahin.“ Every grey day end from the browser (tag 9) is a fixed day end on the phone: never moved, never
 * replaced by ends of its own, the day routes exactly there and the next day starts there. Captain's rules 1–5 of the same day.
 */
class NightPlaceHoldsTest {
    /** 300 km straight north, 1 km per line point, 3 min per km (as DayFollowTest). */
    private val n = 300
    private val pts = (0..n).map { GeoPoint(46.0 + it * 0.009, 11.0) }
    private val line = DayLine(pts, DoubleArray(n + 1) { it * 1000.0 }, DoubleArray(n + 1), DoubleArray(n + 1), DoubleArray(n + 1) { it * 180.0 })
    private val hotel = NightMark(Hotel("Gasthof Post", link = "https://b.example/p"))
    /** Plan points at km 0, 50, 100 (Übernachtung), 150, 220 (hotel), 300 – 4 days, one grey end on the leg 150 → 220. */
    private val tour = SharedPlan(listOf(0, 50, 100, 150, 220, 300).map { pts[it] }, Activity.BIKE_TOURING, days = 4,
        nights = mapOf(2 to NightMark.OVERNIGHT, 4 to hotel))
    private val at = WaypointInsertion.routeIndices(tour.points, pts)

    /** The planner's night place 300 m east of the phone's line at km 160 (a village beside the road). */
    private val beside = GeoPoint(pts[160].lat, 11.004)
    private val offEnd = OpenEnd(3, beside.lat, beside.lon)

    private fun warned(text: String) = Problems.snapshot().filter { it.message.contains(text) }.sumOf { it.count }

    @Test fun anEnd300mBesideTheLineStaysAndTheDayRoutesExactlyThere() {
        assertTrue("about 300 m beside", Geo.distance(beside, pts[160]) in 280.0..320.0)
        val whole = tour.copy(openEnds = listOf(offEnd))
        val days = PlanDays.of(line, at, 4, whole.limits, whole.nights, whole.openEnds)
        assertEquals(4, days.days.size)
        val end = days.days[1].end!!
        assertEquals("placed on its leg at the nearest line point", 160, end.lineIndex)
        assertEquals("the end's own place, not the line's", beside, end.point)
        assertEquals(3, end.after)
        // the numbers along the line only: no straight piece to the end (rule 2)
        assertEquals(60_000.0, days.days[1].distanceM, 0.0)
        // day 2 routes to the end itself, day 3 starts there: no jump
        val two = DayFollow.part(whole, days, at, pts, 2, 2)!!
        assertEquals(listOf(pts[100], pts[150], beside), two.points)
        assertEquals(beside, two.endAdded)
        val three = DayFollow.part(whole, days, at, pts, 3, 3)!!
        assertEquals(listOf(beside, pts[220]), three.points)
        assertEquals(beside, three.startAdded)
        assertEquals(two.points.last(), three.points.first())
    }

    @Test fun anotherNumberOfEndsTheEndsCountAndTheDaysFollow() {
        val before = warned("open day end(s) from the planner for")
        val more = listOf(offEnd, OpenEnd(4, pts[260].lat, pts[260].lon))
        val d5 = PlanDays.of(line, at, 4, tour.limits, tour.nights, more)
        assertEquals("2 ends + 2 nights + 1", 5, d5.days.size)
        assertEquals(listOf(100, 160, 220, 260), d5.days.mapNotNull { it.end?.lineIndex })
        assertTrue(warned("open day end(s) from the planner for") > before)
        // fewer ends than N asks for: the days follow the ends, no end of this phone's beside them
        val d3 = PlanDays.of(line, at, 6, tour.limits, tour.nights, listOf(offEnd))
        assertEquals(4, d3.days.size)
        assertEquals(listOf(beside), d3.proposals.map { it.point })
        // no ends at all: unchanged, the days worked out here
        assertEquals(PlanDays.of(line, at, 4, tour.limits, tour.nights).days, PlanDays.of(line, at, 4, tour.limits, tour.nights, null).days)
    }

    @Test fun aBrokenTag9IsIgnoredReportedAndCutsApply() {
        val own = PlanDays.of(line, at, 4, tour.limits, tour.nights).days
        val before = warned("open day ends from the planner are ignored")
        // an index outside the plan (6 points: legs 0..4)
        assertEquals(own, PlanDays.of(line, at, 4, tour.limits, tour.nights, listOf(OpenEnd(7, beside.lat, beside.lon))).days)
        // out of order
        assertEquals(own, PlanDays.of(line, at, 4, tour.limits, tour.nights, listOf(OpenEnd(4, 47.0, 11.0), offEnd)).days)
        assertEquals(before + 2, warned("open day ends from the planner are ignored"))
        // and the same ends in a plan code: tag 9 is ignored on reading (reported there)
        val code = PlanCode.encode(tour.copy(openEnds = listOf(offEnd)))
        assertEquals(listOf(offEnd), PlanCode.decode(code)!!.openEnds)
    }

    /** Rule 3: the order and the leg suffice – a leg that passes the place twice takes the nearest point after the previous end. */
    @Test fun aLegThatPassesTheEndTwiceTakesTheFirstPassAndKeepsTheEnd() {
        val loop = pts.subList(0, 151) + pts.subList(100, 150).reversed() + pts.subList(101, 301)
        val dl = DayLine(loop, DoubleArray(loop.size) { it * 1000.0 }, DoubleArray(loop.size), DoubleArray(loop.size), DoubleArray(loop.size) { it * 180.0 })
        val ends = listOf(OpenEnd(0, pts[120].lat, pts[120].lon))
        val d = PlanDays.of(dl, intArrayOf(0, loop.lastIndex), 2, tour.limits, emptyMap(), ends)
        assertEquals(120, d.days[0].end!!.lineIndex)
        assertEquals(pts[120], d.days[0].end!!.point)
        // two ends at the same place: the second after the first (its second pass)
        val two = PlanDays.of(dl, intArrayOf(0, loop.lastIndex), 3, tour.limits, emptyMap(), ends + ends)
        assertEquals(listOf(120, 180), two.days.mapNotNull { it.end?.lineIndex })
    }

    /** A trip just opened (its line = its points until routed): the ends hold there too, the days follow them. */
    @Test fun onAStandInOfOnlyThePlanPointsTheEndsHold() {
        val stand = DayLine.of(tour.points, Activity.BIKE_TOURING)
        val d = PlanDays.of(stand, tour.points.indices.toList().toIntArray(), 4, tour.limits, tour.nights, listOf(offEnd))
        assertEquals(4, d.days.size)
        assertEquals(listOf(beside), d.proposals.map { it.point })
    }

    /**
     * Through the sync: the code read, a day opened, edited (a point of the day moved) and written back, the code made again –
     * the open ends are exactly the ones that came (tag 9 unchanged); with the day unchanged the whole code is the same bytes.
     */
    @Test fun aRoundTripThroughTheSyncKeepsTag9() {
        val code = PlanCode.encode(tour.copy(openEnds = listOf(offEnd, OpenEnd(4, pts[260].lat, 11.003))))
        val whole = PlanCode.decode(code)!!
        assertEquals("5 days (2 ends + 2 nights + 1)", 2, whole.openEnds!!.size)
        val wat = WaypointInsertion.routeIndices(whole.points, pts)
        val days = PlanDays.of(line, wat, whole.days!!, whole.limits, whole.nights, whole.openEnds)
        for (day in 1..days.days.size) {
            val p = DayFollow.part(whole, days, wat, pts, day, day)!!
            val nightOf = { g: GeoPoint -> whole.nights[whole.points.indexOf(g)] }
            val (same, _) = DayFollow.writeBack(whole, p, p.points, emptySet(), { null }, nightOf)
            assertEquals("day $day unchanged: the same code", code, PlanCode.encode(same))
            // a point of the day moved a little (the first one that is a plan point of the trip)
            val k = p.points.indices.firstOrNull { p.points[it] != p.startAdded && p.points[it] != p.endAdded } ?: continue
            val moved = p.points.toMutableList().also { it[k] = GeoPoint(it[k].lat + 0.001, it[k].lon + 0.001) }
            val (w, _) = DayFollow.writeBack(whole, p, moved, emptySet(), { null }, nightOf)
            assertEquals("day $day: tag 9 as it came", whole.openEnds, PlanCode.decode(PlanCode.encode(w))!!.openEnds)
        }
    }

    /**
     * Rule 5: an end inside the edited days drops alone, the others keep their places in tag 9. The phone opens one day at a time
     * (DayFollow.part(…, n, n)), so only a range of days has one – a safeguard.
     */
    @Test fun anEndInsideTheEditedDaysDropsAloneTheOthersStay() {
        val far = OpenEnd(4, pts[260].lat, pts[260].lon)
        val whole = tour.copy(openEnds = listOf(offEnd, far))
        val days = PlanDays.of(line, at, 4, whole.limits, whole.nights, whole.openEnds)
        // days 2–3: from the night at km 100 over the grey end at km 160 to the hotel at km 220
        val p = DayFollow.part(whole, days, at, pts, 2, 3)!!
        assertEquals(listOf(pts[100], pts[150], pts[220]), p.points)
        val before = warned("inside the edited days")
        val (w, _) = DayFollow.writeBack(whole, p, listOf(pts[100], pts[120], pts[150], pts[220]), emptySet(), { null },
            { g -> whole.nights[whole.points.indexOf(g)] })
        assertEquals("only the end inside went; the one behind the days moved on by the added point", listOf(far.copy(after = 5)), w.openEnds)
        assertTrue(warned("inside the edited days") > before)
    }

    @Test fun anEndAtAPlanPointsPlaceIsThatPoint() {
        val onPoint = OpenEnd(3, pts[150].lat, pts[150].lon)
        val whole = tour.copy(openEnds = listOf(onPoint))
        val days = PlanDays.of(line, at, 4, whole.limits, whole.nights, whole.openEnds)
        val two = DayFollow.part(whole, days, at, pts, 2, 2)!!
        assertNull(two.endAdded)
        assertEquals(listOf(pts[100], pts[150]), two.points)
        val three = DayFollow.part(whole, days, at, pts, 3, 3)!!
        assertEquals(pts[150], three.points.first())
    }
}
