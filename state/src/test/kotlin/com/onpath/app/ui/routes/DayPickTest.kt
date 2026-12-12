package com.onpath.app.ui.routes

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayEnd
import com.onpath.app.routing.DayEndKind
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.TourDay
import com.onpath.app.routing.TourDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The day sheet's rules (owner 2026-11-27): names per day, km / time per day, the days ridden, the next open day. */
class DayPickTest {
    private val pts = listOf(GeoPoint(51.17, 6.94), GeoPoint(50.36, 7.59), GeoPoint(50.0, 8.27), GeoPoint(48.14, 11.58))
    private val route = Tour(1, TourKind.PLANNED, "Von Hilden nach München", 0L, "BIKE_TOURING", 3, 616_000.0, 4200.0, 4100.0, 0.0, "done",
        listOf(GpxWaypoint(pts[0].lat, pts[0].lon, "Hilden"), GpxWaypoint(pts[1].lat, pts[1].lon, "Koblenz"),
            GpxWaypoint(pts[2].lat, pts[2].lon, null), GpxWaypoint(pts[3].lat, pts[3].lon, "München")),
        uuid = "uuid-hilden", days = MultiDay(4, nights = mapOf(1 to NightMark.OVERNIGHT, 2 to NightMark(Hotel("Hotel Mainzer Hof")))))

    private fun day(n: Int, km: Double, h: Double, end: DayEnd?) = TourDay(n, 0.0, 0.0, km * 1000, 100.0 * n, 50.0, h * 3600, end, emptySet())
    private val days = TourDays(listOf(
        day(1, 120.0, 6.0, DayEnd(DayEndKind.OVERNIGHT, 120_000.0, 10, pts[1], planIndex = 1)),
        day(2, 81.0, 4.5, DayEnd(DayEndKind.HOTEL, 201_000.0, 20, pts[2], planIndex = 2)),
        day(3, 200.0, 9.0, DayEnd(DayEndKind.PROPOSAL, 401_000.0, 30, GeoPoint(49.0, 10.0))),
        day(4, 215.0, 10.0, null),
    ), emptyList(), null)

    /** The day ends as the synthetic [days] put them (line indices 0, 10, 20, 30, end) on a line of 41 points. */
    private val synthLine = (0..40).map { i -> GeoPoint(51.0 - i * 0.05, 7.0 + i * 0.05) }
    private val synthEnds = DayPick.dayEnds(synthLine, DayPick.rows(route, days, emptyList()))
    private fun rode(id: Long, day: Int, ms: Long, deleted: Long? = null, uuid: String = "uuid-hilden", state: String = "done",
                     ends: Pair<GeoPoint, GeoPoint>? = synthEnds[day], reached: Boolean? = true) =
        Tour(id, TourKind.RECORDED, "Tour $id", ms, "BIKE_TOURING", 3, 1.0, 0.0, 0.0, 0.0, state, emptyList(), uuid = "r$id",
            deletedMs = deleted, planUuid = uuid, planDay = day, planEnds = ends, planReached = reached)

    /** Captain 2026-12-05: the sheet's facts line says the table's „Gesamt“ – the days' sum, not the stored router length. */
    @Test fun theFactsLineSaysTheTotalRowsNumbers() {
        val rows = DayPick.rows(route, days, emptyList())
        val ui = DayPickUi(route.copy(distanceM = 616_400.0), synthLine, rows, null)
        val f = DayPick.facts(ui)!!
        assertEquals(616_000.0, f.first, 0.1) // 120 + 81 + 200 + 215 km, not the stored 616,4
        assertEquals(1000.0, f.second, 0.1)
        assertEquals(com.onpath.app.data.Format.distance(f.first), DayPick.table(rows).total.km)
        assertNull(DayPick.facts(ui.copy(routed = false)))
    }

    @Test fun eachDayCarriesTheNamesAsThePlanHasThemElseNone() {
        val rows = DayPick.rows(route, days, emptyList())
        assertEquals(listOf(1, 2, 3, 4), rows.map { it.n })
        assertEquals("Hilden" to "Koblenz", rows[0].from to rows[0].to)
        // a point without a name: its night's hotel name
        assertEquals("Koblenz" to "Hotel Mainzer Hof", rows[1].from to rows[1].to)
        // a proposed day end has no name: the row says "Tag 3" only
        assertEquals("Hotel Mainzer Hof", rows[2].from); assertNull(rows[2].to)
        assertNull(rows[3].from); assertEquals("München", rows[3].to)
    }

    @Test fun eachDayCarriesItsKmAscentTimeAndEnd() {
        val rows = DayPick.rows(route, days, emptyList())
        assertEquals(81_000.0, rows[1].distanceM, 0.1)
        assertEquals(4.5 * 3600, rows[1].timeS, 0.1)
        assertEquals(200.0, rows[1].ascentM, 0.1)
        assertEquals(listOf(DayEndKind.OVERNIGHT, DayEndKind.HOTEL, DayEndKind.PROPOSAL, null), rows.map { it.end })
        // the stretches of the line follow each other
        assertEquals(listOf(0 to 10, 10 to 20, 20 to 30), rows.take(3).map { it.fromLine to it.toLine })
        assertEquals(30, rows[3].fromLine)
    }

    @Test fun ridenDaysAreThoseOfRecordedToursNotInTheBin() {
        val tours = listOf(route, rode(10, 1, 1_000L), rode(11, 2, 2_000L, deleted = 5_000L), rode(12, 1, 3_000L),
            rode(13, 3, 4_000L, uuid = "other"), rode(14, 4, 6_000L, state = "active"))
        val r = DayPick.ridden("uuid-hilden", tours, synthEnds)
        assertEquals("day 1: the newest tour's date; day 2's tour is in the bin; the other route's and a running tour do not count",
            mapOf(1 to 3_000L), r)
        assertTrue(DayPick.ridden("", tours, synthEnds).isEmpty())
        assertEquals(3_000L, DayPick.rows(route, days, tours, synthLine)[0].riddenMs)
        assertNull(DayPick.rows(route, days, tours, synthLine)[1].riddenMs)
        assertTrue("without the day's ends now nothing can be claimed", DayPick.ridden("uuid-hilden", tours, emptyMap()).isEmpty())
        assertTrue("a ride without its own ends neither", DayPick.ridden("uuid-hilden", listOf(rode(10, 1, 1L, ends = null)), synthEnds).isEmpty())
    }

    // ---------------------------------------------------------------- MD-5 (owner 2026-11-28): done only at the goal

    @Test fun aRideThatStoppedBeforeTheGoalIsStartedNotDone() {
        val tours = listOf(route, rode(10, 1, 1_000L, reached = false), rode(11, 2, 2_000L, reached = null))
        assertTrue("no ✓ without reaching the goal (not known = not claimed)", DayPick.ridden("uuid-hilden", tours, synthEnds).isEmpty())
        assertEquals("day 1 started; day 2 not known either way", mapOf(1 to 1_000L), DayPick.started("uuid-hilden", tours, synthEnds))
        val rows = DayPick.rows(route, days, tours, synthLine)
        assertNull(rows[0].riddenMs); assertEquals(1_000L, rows[0].startedMs)
        assertNull(rows[1].startedMs)
    }

    @Test fun aDayRiddenTwiceKeepsItsTickWithTheNewestFinishedDateAndNoStartedLine() {
        val tours = listOf(route, rode(10, 1, 1_000L), rode(11, 1, 3_000L), rode(12, 1, 5_000L, reached = false))
        assertEquals("the newest finished ride counts", mapOf(1 to 3_000L), DayPick.ridden("uuid-hilden", tours, synthEnds))
        assertTrue("a done day is not „angefangen“ too", DayPick.started("uuid-hilden", tours, synthEnds).isEmpty())
        val r = DayPick.rows(route, days, tours, synthLine)[0]
        assertEquals(3_000L to null, r.riddenMs to r.startedMs)
    }

    @Test fun theGoalIsReachedWhenTheTrackComesWithin200mAfterLeavingIt() {
        val goal = GeoPoint(47.0, 11.0)
        fun north(m: Double) = GeoPoint(goal.lat + m / 111_195.0, goal.lon)
        assertTrue("ends at the goal", DayPick.reached(listOf(north(5_000.0), north(2_000.0), north(150.0)), goal))
        assertTrue("passed the goal, stopped a bit further", DayPick.reached(listOf(north(5_000.0), north(100.0), north(-900.0)), goal))
        assertFalse("stopped 1 km before", DayPick.reached(listOf(north(5_000.0), north(1_000.0)), goal))
        assertFalse("a round day: standing at its start is not arriving", DayPick.reached(listOf(north(10.0), north(50.0)), goal))
        assertTrue("a round day ridden: away and back", DayPick.reached(listOf(north(10.0), north(3_000.0), north(20.0)), goal))
        assertFalse("no track", DayPick.reached(emptyList(), goal))
    }

    @Test fun theNextDayIsTheOneAfterTheLastRiddenElseTheFirstOpen() {
        assertEquals(1, DayPick.next(8, emptySet()))
        assertEquals(3, DayPick.next(8, setOf(1, 2)))
        assertEquals("skipped day 1 by train: the day after day 2", 3, DayPick.next(8, setOf(2)))
        assertEquals("the last day ridden: the first open one", 1, DayPick.next(8, setOf(8)))
        assertEquals(2, DayPick.next(3, setOf(1, 3)))
        assertNull(DayPick.next(3, setOf(1, 2, 3)))
    }

    @Test fun aSavedMultiDayRouteOpensTheDaySheetOthersTheOverview() {
        assertTrue(DayPick.opens(route))
        assertFalse(DayPick.opens(route.copy(days = null)))
        assertFalse(DayPick.opens(route.copy(draft = true)))
        assertFalse(DayPick.opens(rode(10, 1, 0L)))
        assertEquals(route, DayPick.route("uuid-hilden", listOf(rode(10, 1, 0L), route)))
        assertNull(DayPick.route("uuid-hilden", listOf(route.copy(deletedMs = 1L))))
    }

    @Test fun gemachtNamesTheRouteAndOpensItOnlyWhileItIsInMyRoutes() {
        val named = DayPick.named(listOf(route, rode(10, 3, 0L), rode(11, 2, 0L, uuid = "gone"), rode(12, 0, 0L)),
            { id -> if (id == 11L) "Alte Tour" else null }, { synthEnds })
        assertEquals("Von Hilden nach München" to true, named[1].planName to named[1].planOpens)
        assertEquals("the route is gone: the plan copy's name, no tap", "Alte Tour" to false, named[2].planName to named[2].planOpens)
        assertNull("no day: nothing", named[3].planName)
    }

    @Test fun theDaysAlongTheStoredLineAddUpToTheRoute() {
        val line = (0..400).map { i -> GeoPoint(51.0 - i * 0.01, 7.0 + i * 0.005, 100.0) }
        val t = route.copy(waypoints = listOf(GpxWaypoint(line.first().lat, line.first().lon, "A"), GpxWaypoint(line.last().lat, line.last().lon, "B")),
            days = MultiDay(3))
        val (d, _) = DayPick.days(t, line, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        assertEquals(3, d.days.size)
        val total = com.onpath.app.data.Geo.length(line)
        assertEquals(total, d.days.sumOf { it.distanceM }, total * 0.01)
        assertTrue(d.days.all { it.timeS > 0 })
        assertNull("no line: no days", DayPick.days(t, emptyList(), Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE))
    }

    // ---------------------------------------------------------------- owner 2026-11-27: the ✓ only while the day's ends match

    private val longLine = (0..400).map { i -> GeoPoint(51.0 - i * 0.01, 7.0 + i * 0.005, 100.0) }
    private val three = route.copy(waypoints = listOf(GpxWaypoint(longLine.first().lat, longLine.first().lon, "A"),
        GpxWaypoint(longLine.last().lat, longLine.last().lon, "B")), days = MultiDay(3))
    private fun endsOf(t: Tour): Map<Int, Pair<GeoPoint, GeoPoint>> {
        val (d, _) = DayPick.days(t, longLine, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        return DayPick.dayEnds(longLine, DayPick.rows(t, d, emptyList()))
    }
    /** A point [m] metres north of [p]. */
    private fun north(p: GeoPoint, m: Double) = GeoPoint(p.lat + m / 111_195.0, p.lon)

    @Test fun anUnchangedRouteKeepsTheTickAndTheGemachtLine() {
        val ends = endsOf(three)
        val ride = rode(20, 3, 7_000L, ends = ends[3])
        assertEquals(mapOf(3 to 7_000L), DayPick.ridden("uuid-hilden", listOf(three, ride), ends))
        val named = DayPick.named(listOf(three, ride), { null }, ::endsOf)
        assertEquals("Von Hilden nach München" to true, named[1].planName to named[1].planOpens)
    }

    @Test fun aSmallDriftBelowTheToleranceKeepsTheTick() {
        val ends = endsOf(three)
        val ride = rode(20, 3, 7_000L, ends = north(ends[3]!!.first, 150.0) to north(ends[3]!!.second, 120.0))
        assertEquals(mapOf(3 to 7_000L), DayPick.ridden("uuid-hilden", listOf(three, ride), ends))
    }

    @Test fun aDayEndMovedFiveKmTakesTheTickAndTheGemachtLineAway() {
        val ends = endsOf(three)
        val ride = rode(20, 3, 7_000L, ends = ends[3])
        val moved = ends + (3 to (ends[3]!!.first to north(ends[3]!!.second, 5_000.0)))
        assertTrue(DayPick.ridden("uuid-hilden", listOf(three, ride), moved).isEmpty())
        val named = DayPick.named(listOf(three, ride), { "Plan copy" }, { moved })
        assertNull("the ride claims no day any more – no line", named[1].planName)
        assertFalse(named[1].planOpens)
        assertEquals("the ride itself stays under Gemacht", 2, named.size)
        // also: the edge – one metre beyond the tolerance
        val edge = ends + (3 to (ends[3]!!.first to north(ends[3]!!.second, DayPick.SAME_END_M + 1)))
        assertTrue(DayPick.ridden("uuid-hilden", listOf(three, ride), edge).isEmpty())
    }

    @Test fun aDayAddedBeforeRenumbersTheDaysAndTheOldRideNoLongerMatches() {
        val before = endsOf(three)
        val ride = rode(20, 3, 7_000L, ends = before[3])
        val four = three.copy(days = MultiDay(4))
        val after = endsOf(four)
        assertTrue("day 3 of four days is another stretch", DayPick.ridden("uuid-hilden", listOf(four, ride), after).isEmpty())
        assertNull(DayPick.named(listOf(four, ride), { null }, ::endsOf)[1].planName)
        assertEquals(1, DayPick.next(4, emptySet()))
    }

    /**
     * Field 2026-12-04 (S10, 0.18.19): a trip not routed yet (its stored line = its stops). On the bare line a day between a stop
     * and a grey end had no stretch; the stand-in puts the planner's open ends in on their legs. Captain 2026-12-05 (rule 2, the
     * same as PlanDays.of): ends that are broken or none – the bare stops, the days worked out on them (cuts, the one fallback).
     */
    @Test fun aTripNotRoutedYetIsWorkedOutAtThePlannersDayEndsOnly() {
        val stops = listOf(GeoPoint(48.0, 11.0, 500.0), GeoPoint(48.2, 11.0, 700.0), GeoPoint(48.4, 11.0, 600.0))
        val end = com.onpath.app.routing.OpenEnd(0, 48.1, 11.001)
        fun trip(ends: List<com.onpath.app.routing.OpenEnd>?) = route.copy(waypoints = stops.map { GpxWaypoint(it.lat, it.lon, null) },
            days = MultiDay(3, nights = mapOf(1 to NightMark.OVERNIGHT), openEnds = ends))
        val t = trip(listOf(end))
        assertTrue(DayPick.unrouted(t, stops))
        val l = DayPick.daysLine(t, stops)
        assertEquals("the stops with the planner's end on its leg", listOf(stops[0], GeoPoint(48.1, 11.001), stops[1], stops[2]), l)
        val (days, _) = DayPick.days(t, l, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        assertEquals(3, days.days.size)
        assertTrue("every day has a stretch", days.days.all { it.distanceM > 1_000.0 })
        assertEquals("the grey end is exactly the planner's", GeoPoint(48.1, 11.001), days.proposals.single().point.let { GeoPoint(it.lat, it.lon) })
        // more ends than days: the ends count, the days follow them (one more)
        val two = trip(listOf(end, com.onpath.app.routing.OpenEnd(1, 48.3, 11.0)))
        val (more, _) = DayPick.days(two, DayPick.daysLine(two, stops), Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        assertEquals(4, more.days.size)
        // none / broken (an end on no leg): the bare stops, the days worked out on them – never "no day"
        for (bad in listOf(null, listOf(com.onpath.app.routing.OpenEnd(2, 48.5, 11.0)))) {
            val r = DayPick.daysLine(trip(bad), stops)
            assertEquals("$bad", stops, r)
            val (cut, _) = DayPick.days(trip(bad), r, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
            assertEquals("$bad", 3, cut.days.size)
        }
        // a routed line stays as it is, and is not "unrouted"
        val routed = stops + GeoPoint(48.5, 11.0)
        assertFalse(DayPick.unrouted(t, routed))
        assertTrue(DayPick.daysLine(t, routed) === routed)
    }


    /**
     * Captain 2026-12-04: field 12 is thinned at most to 100 m (PlanOverview.TOLERANCES) – and at the coarsest step the phone's
     * days on the overview line end exactly at every open end the planner wrote (owner 2026-12-05: the place always holds). The whole way:
     * a wiggly routed line → the planner's days and open ends → the line thinned at 100 m → the phone's daysLine / days.
     */
    @Test fun atTheCoarsestOverviewLineEveryOpenEndOfThePlannerIsHit() {
        val n = 4000
        // a winding road of ~140 km with a point every ~35 m (like a routed line), a bend every ~1.5 km
        val line = List(n + 1) { i ->
            val f = i.toDouble() / n
            GeoPoint(47.30 + 1.10 * f + 0.010 * kotlin.math.sin(i / 21.0), 12.80 - 0.60 * f + 0.012 * kotlin.math.sin(i / 47.0))
        }
        val stops = listOf(line.first(), line[n / 2], line.last())
        val at = com.onpath.app.routing.WaypointInsertion.routeIndices(stops, line)
        val planned = com.onpath.app.routing.PlanDays.of(com.onpath.app.routing.DayLine.of(line, Activity.BIKE_TOURING), at, 5,
            com.onpath.app.routing.DayLimits.NONE, emptyMap())
        val ends = com.onpath.app.routing.PlanDays.openEnds(planned, at)
        assertEquals(4, ends.size)
        val code = com.onpath.app.routing.PlanCode.encode(com.onpath.app.routing.SharedPlan(stops, Activity.BIKE_TOURING, days = 5, openEnds = ends))
        // the coarsest step: the largest room in which only 100 m fits
        val text = (20_000 downTo 200 step 25).asSequence().mapNotNull { com.onpath.app.sync.PlanOverview.makeDays(code, listOf(listOf(line), emptyList(), emptyList(), emptyList(), emptyList()), it) }
            .first { com.onpath.app.sync.PlanOverview.read(code, it)!!.toleranceM == 100 }
        val thin = com.onpath.app.sync.PlanOverview.read(code, text)!!.segments.single()
        assertTrue("really thinned (${thin.size} of ${line.size} points)", thin.size < line.size / 5)
        val t = route.copy(waypoints = stops.map { GpxWaypoint(it.lat, it.lon, null) }, days = MultiDay(5, openEnds = ends, overviewLine = true))
        val l = DayPick.daysLine(t, thin)
        val (days, _) = DayPick.days(t, l, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        assertEquals(5, days.days.size)
        val grey = days.proposals.sortedBy { it.lineIndex }
        grey.zip(ends).forEach { (g, e) -> assertEquals(GeoPoint(e.lat, e.lon), GeoPoint(g.point.lat, g.point.lon)) }
        assertEquals(100.0, com.onpath.app.sync.PlanOverview.TOLERANCES.max(), 0.0)
    }

    /**
     * Night decision 2026-12-04: a trip stored with the planner's overview line (marked – never guessed by its point count) is no
     * route of this phone: the day sheet shows the planner's numbers per day (km, ↑, time; a day above a limit by them), a day the
     * planner sent none for shows none (rule 2), the total only when every day is known; a routed line keeps its own rows.
     */
    @Test fun theDaySheetShowsThePlannersNumbersPerDayAndNoneForADayWithout() {
        val dense = (0..60).map { i -> GeoPoint(51.0 - i * 0.02, 7.0 + i * 0.02) }
        val marked = route.copy(days = MultiDay(4, com.onpath.app.routing.DayLimits(maxTimeMin = 300, maxAscentM = 500),
            facts = null, dayKeys = listOf(1L, 2L, 3L, 4L), overviewLine = true))
        assertTrue("the mark decides, not the point count", DayPick.unrouted(marked, dense))
        assertFalse(DayPick.unrouted(route.copy(days = MultiDay(4)), dense))
        val rows = DayPick.rows(marked, days, emptyList())
        val facts = listOf(com.onpath.app.routing.DayFacts(92_000, 620, 500, 19_000), null, com.onpath.app.routing.DayFacts(81_500, 300, 320, 17_000), com.onpath.app.routing.DayFacts(70_000, 200, 210, 15_000))
        val shown = DayPick.withNumbers(marked, dense, rows, facts)
        assertEquals(listOf(true, false, true, true), shown.map { it.known })
        assertEquals(92_000.0, shown[0].distanceM, 0.0); assertEquals(620.0, shown[0].ascentM, 0.0); assertEquals(19_000.0, shown[0].timeS, 0.0)
        assertEquals("above 300 min and 500 m by the planner's numbers", setOf(com.onpath.app.routing.DayLimitKind.TIME, com.onpath.app.routing.DayLimitKind.ASCENT), shown[0].over)
        assertTrue("a day without numbers is flagged by none", shown[1].over.isEmpty())
        assertEquals(81_500.0, shown[2].distanceM, 0.0)
        val table = DayPick.table(shown)
        assertEquals("the day without numbers shows none", listOf(true, false, true, true), table.lines.map { it.numbers })
        assertFalse("no total with a day unknown", shown.all { it.known })
        // no numbers at all (none came, or they no longer belong to the trip): no day shows any – never the line's values
        assertTrue(DayPick.withNumbers(marked, dense, rows, null).none { it.known })
        assertTrue("numbers for another day count are not shown", DayPick.withNumbers(marked, dense, rows, facts.take(3)).none { it.known })
        // a line this phone routed: its own rows, every one known
        val plain = route.copy(days = MultiDay(4))
        assertEquals(rows, DayPick.withNumbers(plain, dense, rows, facts))
        assertTrue(DayPick.table(rows).lines.all { it.numbers })
    }

    /**
     * Owner 2026-12-05 („Der Ort der Übernachtung gilt immer“): a planner's day end 300 m beside the line. With tag 10 the day sheet
     * keeps the browser's day numbers and the day ends exactly at the end (✓ checked there); without tag 10 the numbers are only the
     * routed line's (rule 2: no number over a straight piece to the end) – on a line that is no route of this phone: none.
     */
    @Test fun anEndBesideTheLineKeepsTheBrowsersNumbersAndTheRoutedLinesOnly() {
        val line = (0..200).map { i -> GeoPoint(50.0 + i * 0.001, 8.0) }
        val stops = listOf(line[0], line[120], line[200])
        val end = com.onpath.app.routing.OpenEnd(0, line[60].lat, 8.0042) // ~300 m east of km 6.7
        assertTrue(com.onpath.app.data.Geo.distance(line[60], GeoPoint(end.lat, end.lon)) in 280.0..320.0)
        val facts = listOf(com.onpath.app.routing.DayFacts(7_000, 10, 10, 1_500), com.onpath.app.routing.DayFacts(15_500, 20, 20, 3_300))
        val marked = route.copy(waypoints = stops.map { GpxWaypoint(it.lat, it.lon, null) },
            days = MultiDay(2, openEnds = listOf(end), facts = facts, dayKeys = listOf(1L, 2L), overviewLine = true))
        val l = DayPick.daysLine(marked, line)
        val (days, _) = DayPick.days(marked, l, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        assertEquals(2, days.days.size)
        assertEquals(GeoPoint(end.lat, end.lon), days.proposals.single().point)
        val rows = DayPick.rows(marked, days, emptyList(), l)
        val shown = DayPick.withNumbers(marked, line, rows, facts)
        assertEquals("the browser's numbers stay", listOf(7_000.0, 15_500.0), shown.map { it.distanceM })
        assertTrue(shown.all { it.known })
        val e = DayPick.dayEnds(l, shown)
        assertEquals("day 1 ends at the planner's place", GeoPoint(end.lat, end.lon), e[1]!!.second)
        assertEquals("day 2 starts there", GeoPoint(end.lat, end.lon), e[2]!!.first)
        // without tag 10 on that line: no numbers
        assertTrue(DayPick.withNumbers(marked, line, rows, null).none { it.known })
        // a line this phone routed: the numbers along it only, the 300 m to the end not added
        val routed = marked.copy(days = MultiDay(2, openEnds = listOf(end)))
        val (own, _) = DayPick.days(routed, DayPick.daysLine(routed, line), Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
        val alongLine = com.onpath.app.data.Geo.cumulative(line)[60]
        assertEquals(alongLine, own.days[0].distanceM, 0.5)
    }
}
