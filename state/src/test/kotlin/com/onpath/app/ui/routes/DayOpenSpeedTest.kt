package com.onpath.app.ui.routes

import com.onpath.app.cells.MapCells
import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.plan.DayFollow
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.SharedPlan
import com.onpath.app.testkit.MemoryMultiDayPrefs
import com.onpath.app.ui.MultiDayFlow
import com.onpath.app.ui.TourMapAreas
import com.onpath.app.ui.plan.MultiDayHost
import com.onpath.app.ui.plan.MultiDaySlice
import kotlinx.coroutines.launch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * Field 2026-12-09, owner's Pixel 7 (captain's order „Opening a day computes only this day, not the whole trip again"): a browser
 * trip of 33 days, 2931 km, an overview line of ~3000 points, ~200 stops. My routes → its day sheet → „Tag 12" took 2.7–3.0 s
 * from the tap to the day on the map, every time (a one-day route: ~0.2 s). [MultiDaySlice.prepareDay] worked the whole trip's
 * days out along the whole line again on every tap (on the JVM 178 ms, 163 of them finding the 200 stops on the 54 784-point
 * dense line) – the same work the day sheet had just done when it opened ([DayPick.days]).
 *
 * The rule: the trip's days along its line are worked out once per trip version (the sheet does it when it opens); a tap on a day
 * only cuts that day out – with exactly the result of before (part, points, line, numbers). A changed trip is worked out anew.
 */
class DayOpenSpeedTest : RoutesFlowBase() {
    private val n = 3000

    /** The stored line: ~2931 km north-east, [n] points, wiggly, with heights. */
    private fun line(): List<TrackPoint> = (0 until n).map { k -> val f = k / (n - 1.0)
        TrackPoint(53.0 + 0.3 * sin(f * 20) + f * 2.0, 6.0 + f * 40.0, 20.0 + 30 * sin(k / 7.0)) }

    /** 200 stops on the line, 33 days (32 Übernachtungen); [overview] = the planner's overview line (made dense for the days). */
    private fun trip(overview: Boolean, nightShift: Int = 0): Long {
        val line = line()
        val stops = (0 until 200).map { i -> val k = (i * (n - 1)) / 199; GpxWaypoint(line[k].lat, line[k].lon, "S$i") }
        val nights = (1..32).associate { j -> (j * 199) / 33 + nightShift to NightMark.OVERNIGHT }
        return db.insertTour(TourKind.PLANNED, "route nordeutschland (2)", Activity.BIKE_TOURING.name, 2, listOf(line), stops,
            uuid = "nord$overview$nightShift", days = MultiDay(33, nights = nights, overviewLine = overview))
    }

    private fun slice(app: App) = MultiDaySlice(app.plan, app.planRoute, app.store, MemoryMultiDayPrefs(), object : MultiDayHost {
        override val mode: AppMode get() = app.mode
        override val route: PlannedRoute? get() = app.routeNow
        override val routedFor: List<GeoPoint>? get() = null
        override val touring: Boolean get() = app.touring
        override val cells: MapCells get() = error("not used")
        override fun placeNameOf(p: GeoPoint): String? = null
        override fun showDays(id: Long) {}
        override fun reloadTourList() {}
        override fun showSaveProblem(text: String) {}
        override fun tourChanged(id: Long) {}
        override fun syncChanged(why: String) {}
        override fun tourMaps(line: List<GeoPoint>): TourMapAreas? = null
        override fun loadTourMaps(day: List<com.onpath.app.cells.CellId>, rest: List<com.onpath.app.cells.CellId>,
                                  dayLine: List<GeoPoint>, line: List<GeoPoint>) {}
    }, { name, id, pts -> app.plan.setSaved(name, id, pts) }, app.scope, app.io, app.bg)

    private fun pick(app: App, md: MultiDaySlice) =
        DayPickSlice(app.routes, app.store, app.slice, md, app.planRoute, { app.touring }, {}, app.scope, app.io, app.bg)

    private fun stored(id: Long) = db.loadSegments(id).flatten().map { GeoPoint(it.lat, it.lon, it.ele) }

    private fun prepare(app: App, md: MultiDaySlice, t: Tour, n: Int): MultiDaySlice.DayStart {
        var got: MultiDaySlice.DayStart? = null
        app.scope.launch { got = md.prepareDay(t, stored(t.id), n) }
        app.settle()
        return assertNotNull("day $n worked out", got).let { got!! }
    }

    /** What a day opening gave before the fix (MultiDaySlice.prepareDay as of f3d844eda): the whole trip's days, then the day cut out. */
    private class Before(val whole: SharedPlan, val v: MultiDayFlow.DaysView, val part: com.onpath.app.domain.plan.DayPart,
                         val numbers: com.onpath.app.routing.StoredLine.DayNumbers?)

    private fun before(app: App, t: Tour, stored: List<GeoPoint>, n: Int): Before {
        val d = t.days!!
        val act = Activity.BIKE_TOURING
        val f = app.planRoute.planFactors(act)
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        val line = DayPick.daysLine(t, stored)
        val unrouted = DayPick.unrouted(t, stored)
        val names = t.waypoints.mapIndexedNotNull { i, w -> w.name?.takeIf { it.isNotBlank() }?.let { i to it } }.toMap()
        val anchors = t.anchors.filterKeys { it in pts.indices }
        val whole = d.into(SharedPlan(pts, act, t.sac, t.pinned.filter { it in pts.indices }.toSet(), names, t.name, anchors = anchors, trails = t.trails))
        val v = MultiDayFlow(MemoryMultiDayPrefs()) { -1L }.compute(whole, line, f, line)!!
        val raw = DayFollow.part(whole, v.days, v.pointAt, v.line, n, n)!!
        fun flat(p: GeoPoint) = GeoPoint(p.lat, p.lon)
        val part = raw.copy(points = raw.points.map(::flat), startAdded = raw.startAdded?.let(::flat), endAdded = raw.endAdded?.let(::flat))
        val numbers = if (unrouted) com.onpath.app.plansync.RouteItems.shownFacts(t)?.takeIf { it.size == v.days.days.size }
            ?.getOrNull(n - 1)?.let { com.onpath.app.routing.StoredLine.DayNumbers(it) }
            else v.days.days[n - 1].let { com.onpath.app.routing.StoredLine.DayNumbers(it.distanceM, it.ascentM, it.descentM, it.timeS) }
        return Before(whole, v, part, numbers)
    }

    private fun assertAsBefore(app: App, t: Tour, day: MultiDaySlice.DayStart, n: Int) {
        val b = before(app, t, stored(t.id), n)
        assertEquals("day $n: the whole trip as a plan", b.whole, day.whole)
        assertEquals("day $n: the trip's days", b.v.days, day.view.days)
        assertArrayEquals("day $n: the stops on the line", b.v.pointAt, day.view.pointAt)
        assertEquals("day $n: the line", b.v.line, day.view.line)
        assertEquals("day $n: its part (points, pins, names, ends)", b.part, day.part)
        assertEquals("day $n: its stretch of the line", b.v.line.subList(b.part.startLine, b.part.endLine + 1), day.dayLine)
        assertEquals("day $n: its numbers", b.numbers, day.shown.numbers)
        assertEquals("day $n: the stand-in's stops", b.part.points, day.standIn.waypoints.map { GeoPoint(it.lat, it.lon) })
    }

    /** The field's chain: the sheet opens (works the days out), then a tap on a day only cuts it out of what the sheet worked out. */
    @Test fun aDayTapReusesTheTripTheDaySheetWorkedOut() {
        for (overview in listOf(true, false)) {
            val t = db.getTour(trip(overview))!!
            val app = App()
            val md = slice(app)
            val pick = pick(app, md)
            pick.open(t); app.settle()
            val sheet = assertNotNull("the sheet shows", pick.ui).let { pick.ui!! }
            assertEquals(33, sheet.rows.size)
            val d12 = prepare(app, md, t, 12)
            assertSame("overview=$overview: day 12 is cut from the sheet's trip line, not worked out again", sheet.line, d12.view.line)
            val again = prepare(app, md, t, 12)
            val first = prepare(app, md, t, 1)
            val last = prepare(app, md, t, 33)
            assertSame("overview=$overview: day 12 a second time – the same trip view", d12.view, again.view)
            assertSame("overview=$overview: day 1 – the same trip view", d12.view, first.view)
            assertSame("overview=$overview: day 33 – the same trip view", d12.view, last.view)
        }
    }

    /** The result is exactly today's for the first, a middle and the last day – with and without a sheet opened before. */
    @Test fun theOpenedDayIsExactlyAsBefore() {
        for (overview in listOf(true, false)) {
            val t = db.getTour(trip(overview))!!
            val app = App()
            val md = slice(app)
            for (n in listOf(1, 12, 33)) assertAsBefore(app, t, prepare(app, md, t, n), n)
            val pick = pick(app, md)
            pick.open(t); app.settle()
            val act = Activity.BIKE_TOURING
            val days = DayPick.days(t, DayPick.daysLine(t, stored(t.id)), act, app.planRoute.planFactors(act))!!
            val facts = if (DayPick.unrouted(t, stored(t.id))) com.onpath.app.plansync.RouteItems.shownFacts(t) else null
            assertEquals("the sheet's rows as before", DayPick.withNumbers(t, stored(t.id), DayPick.rows(t, days.first, emptyList()), facts),
                pick.ui!!.rows.map { it.copy(riddenMs = null, startedMs = null) })
            for (n in listOf(1, 2, 12, 32, 33)) assertAsBefore(app, t, prepare(app, md, t, n), n)
        }
    }

    /** A changed trip (other nights; another trip) is worked out anew – never a day cut from an old version. */
    @Test fun aChangedTripIsWorkedOutAgain() {
        val app = App()
        val md = slice(app)
        val a = db.getTour(trip(overview = true))!!
        val d1 = prepare(app, md, a, 12)
        val b = db.getTour(trip(overview = true, nightShift = 2))!!
        val d2 = prepare(app, md, b, 12)
        assertNotSame("another trip: its own days", d1.view, d2.view)
        assertAsBefore(app, b, d2, 12)
        // the same trip saved with other nights (same id): worked out anew
        val moved = a.copy(days = a.days!!.copy(nights = b.days!!.nights))
        val d3 = prepare(app, md, moved, 12)
        assertNotSame(d1.view, d3.view)
        assertTrue("other nights move day 12", d1.part != d3.part)
        assertAsBefore(app, moved, d3, 12)
        // the activity's pace changed: worked out anew
        val other = a.copy(activity = Activity.HIKE.name)
        assertNotSame(d1.view, prepare(app, md, other, 12).view)
    }
}
