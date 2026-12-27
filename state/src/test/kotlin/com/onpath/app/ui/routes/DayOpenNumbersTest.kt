package com.onpath.app.ui.routes

import com.onpath.app.cells.MapCells
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.testkit.MemoryMultiDayPrefs
import com.onpath.app.time.TimeEstimate
import com.onpath.app.ui.TourMapAreas
import com.onpath.app.ui.plan.MultiDayHost
import com.onpath.app.ui.plan.MultiDaySlice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/**
 * Field finding S10 2026-12-05 (captain's order): one day of a trip planned in the browser opened from My routes' day sheet. The
 * day sheet shows the planner's numbers of that day (4 h 10 min); the plan sheet showed „3 h 30 min · 65,4 km“ from the stored line
 * for the ~6 s of routing, then the routed „4 h 10 min“. Rule 2: only computed things show numbers – until the day is routed the
 * plan sheet shows exactly the day's numbers of the day sheet, never a time worked out along the planner's overview line.
 *
 * The REAL chain: [DayPickSlice.open] (the sheet's rows) → [DayPickSlice.ride] → [MultiDaySlice.prepareDay] → [RoutesSlice.openTour]
 * → its stored-line stand-in handed to the host ([RoutesHost.standIn]); what the plan sheet shows of that stand-in until the run's
 * route replaces it is [shownUntilRouted] – the rule of `PlanRecalcState.begin` (PlanRecalcFlowTest pins that begin takes it).
 */
class DayOpenNumbersTest : RoutesFlowBase() {
    private val p0 = GeoPoint(50.0, 8.0)
    private val p1 = GeoPoint(50.5, 8.3)
    private val p2 = GeoPoint(51.0, 8.1)

    /** The planner's numbers of the two days (4 h 10 min for day 1 – the field's day). */
    private val day1 = DayFacts(65_500, 420, 380, 15_000)

    /** The planner's overview line, day by day: a wiggly road from stop to stop (no way attributes – it is no route of this phone). */
    private fun overviewDays(): List<List<List<GeoPoint>>> = listOf(p0 to p1, p1 to p2).map { (a, b) ->
        listOf((0..40).map { j -> val f = j / 40.0
            GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f + if (j == 0 || j == 40) 0.0 else 0.004 * sin(j / 3.0)) })
    }

    /** A 2-day trip from the browser as the sync stores it: its overview line and the planner's day numbers ([facts]). */
    private fun insertBrowserTrip(facts: List<DayFacts?>): Long {
        val trip = com.onpath.app.routing.SharedPlan(listOf(p0, p1, p2), Activity.BIKE_TOURING, 2, days = 2,
            nights = mapOf(1 to NightMark.OVERNIGHT), dayFacts = facts)
        val code = com.onpath.app.routing.PlanCode.encode(trip)
        val item = com.onpath.app.sync.SyncItem("i", 1L, "web", kind = com.onpath.app.sync.SyncItem.PLAN, title = "Reise", plan = code,
            overview = com.onpath.app.sync.PlanOverview.makeDays(code, overviewDays()))
        val p = com.onpath.app.plansync.RouteItems.planContent(item)!!
        assertTrue("the planner's derived parts came", p.multiDay!!.overviewLine)
        return db.insertTour(TourKind.PLANNED, "Reise", p.activity.name, p.sac, p.line.map { s -> s.map { TrackPoint(it.lat, it.lon, 300.0) } },
            p.stops, uuid = "reise", days = p.multiDay)
    }

    /** My routes' day sheet and the multi-day slice over the app's real neighbours (the view model wires them so). */
    private fun dayPick(app: App): DayPickSlice {
        val multiDay = MultiDaySlice(app.plan, app.planRoute, app.store, MemoryMultiDayPrefs(), object : MultiDayHost {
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
        }, { name, id, pts -> app.plan.setSaved(name, id, pts) }, app.scope, app.io, app.io)
        return DayPickSlice(app.routes, app.store, app.slice, multiDay, app.planRoute, { app.touring }, {}, app.scope, app.io, app.io)
    }

    /** What the plan sheet shows of [preview] until the run's route replaces it (`PlanRecalcState.begin`). */
    private fun shownUntilRouted(app: App, preview: com.onpath.app.routing.StoredLine.Preview, act: Activity): PlannedRoute =
        preview.day?.let { com.onpath.app.routing.StoredLine.dayShown(preview.route, it) }
            ?: com.onpath.app.routing.PlanResult.withModelTime(preview.route, act, app.planRoute.planFactors(act))

    @Test fun aBrowserTripsDayShowsTheDaySheetsNumbersUntilItIsRouted() {
        val id = insertBrowserTrip(listOf(day1, DayFacts(60_000, 300, 340, 14_000)))
        val app = App()
        val pick = dayPick(app)
        pick.open(db.getTour(id)!!); app.settle()
        val row = pick.ui!!.rows[0]
        assertTrue("the day sheet shows the planner's numbers of day 1", row.known)
        assertEquals(day1.timeS.toDouble(), row.timeS, 0.0)
        pick.ride(1); app.settle()
        val (pts, preview) = app.standIns.single()
        assertEquals("day 1 is the plan", 2, pts.size)
        val shown = shownUntilRouted(app, preview, Activity.BIKE_TOURING)
        assertTrue("a day with numbers shows them", shown.numbersKnown)
        assertEquals("the day sheet's time (rounded as every planned time)", TimeEstimate.round(row.timeS), shown.durationS, 0.0)
        assertEquals("its km", row.distanceM, shown.distanceM, 0.0)
        assertEquals("its ↑", row.ascentM, shown.ascentM, 0.0)
        assertEquals("its ↓ (the planner's)", day1.descentM.toDouble(), shown.descentM, 0.0)
        assertNotEquals("never the time along the overview line",
            com.onpath.app.routing.PlanResult.withModelTime(preview.route, Activity.BIKE_TOURING, app.planRoute.planFactors(Activity.BIKE_TOURING)).durationS,
            shown.durationS, 0.0)
    }

    /** A day the browser sent no numbers for (a stretch without a route there): no time, no km, no ↑ until it is routed (rule 2). */
    @Test fun aDayWithoutNumbersShowsNoneUntilItIsRouted() {
        val id = insertBrowserTrip(listOf(day1, null))
        val app = App()
        val pick = dayPick(app)
        pick.open(db.getTour(id)!!); app.settle()
        assertFalse("the day sheet shows none for day 2", pick.ui!!.rows[1].known)
        pick.ride(2); app.settle()
        val (_, preview) = app.standIns.single()
        assertFalse("the plan sheet neither", shownUntilRouted(app, preview, Activity.BIKE_TOURING).numbersKnown)
    }

    /** A trip this phone routed (its stored line is its route): the stand-in shows the day sheet's numbers along that line. */
    @Test fun aDayOfATripThisPhoneRoutedShowsItsDaySheetNumbers() {
        val line = overviewDays().flatMap { it.single() }.distinct().map { TrackPoint(it.lat, it.lon, 300.0 + 50 * sin(it.lat * 40)) }
        val id = db.insertTour(TourKind.PLANNED, "Eigene Reise", Activity.BIKE_TOURING.name, 2, listOf(line),
            listOf(p0, p1, p2).map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, null) }, uuid = "eigen",
            days = com.onpath.app.data.MultiDay(2, nights = mapOf(1 to NightMark.OVERNIGHT)))
        val app = App()
        val pick = dayPick(app)
        pick.open(db.getTour(id)!!); app.settle()
        val row = pick.ui!!.rows[0]
        assertTrue(row.known)
        pick.ride(1); app.settle()
        val (_, preview) = app.standIns.single()
        val shown = shownUntilRouted(app, preview, Activity.BIKE_TOURING)
        assertTrue(shown.numbersKnown)
        assertEquals(TimeEstimate.round(row.timeS), shown.durationS, 0.0)
        assertEquals(row.distanceM, shown.distanceM, 0.0)
        assertEquals(row.ascentM, shown.ascentM, 0.0)
    }

    /**
     * Crash on the owner's phone 2026-12-27 (ArrayIndexOutOfBounds in the profile): the browser's overview line has no heights. A
     * day whose first leg this phone routed before and whose last one is cut from that line has heights only on its first
     * part – the profile ends there, the way goes on.
     */
    @Test fun aDayWithHeightsOnlyAtItsStartHasAProfileThatEndsThere() {
        val m = overviewDays()[0].single()[20].let { GeoPoint(it.lat, it.lon) }
        val trip = com.onpath.app.routing.SharedPlan(listOf(p0, m, p1, p2), Activity.BIKE_TOURING, 2, days = 2,
            nights = mapOf(2 to NightMark.OVERNIGHT), dayFacts = listOf(day1, DayFacts(60_000, 300, 340, 14_000)))
        val code = com.onpath.app.routing.PlanCode.encode(trip)
        val p = com.onpath.app.plansync.RouteItems.planContent(com.onpath.app.sync.SyncItem("i", 1L, "web", kind = com.onpath.app.sync.SyncItem.PLAN,
            title = "Reise", plan = code, overview = com.onpath.app.sync.PlanOverview.makeDays(code, overviewDays())))!!
        // as the sync stores it (DbTourStore.lineOf): no heights
        val id = db.insertTour(TourKind.PLANNED, "Reise", p.activity.name, p.sac, p.line.map { s -> s.map { TrackPoint(it.lat, it.lon) } },
            p.stops, uuid = "reise", days = p.multiDay)
        val app = App()
        val pick = dayPick(app)
        pick.open(db.getTour(id)!!); app.settle()
        val routed = overviewDays()[0].single().take(21).mapIndexed { i, q -> q.copy(ele = 300.0 + i) }
        val (from, to) = p.stops.map { GeoPoint(it.lat, it.lon) }
        app.planRoute.legCacheOf(p.trails).put(from, to, Activity.BIKE_TOURING, 2,
            com.onpath.app.routing.RouteResult(routed, com.onpath.app.data.Geo.length(routed), 20.0, 0.0, 7_000.0))
        pick.ride(1); app.settle()
        val (_, preview) = app.standIns.single()
        assertEquals("one leg cut from the overview line", 1, preview.fromLine)
        val shown = shownUntilRouted(app, preview, Activity.BIKE_TOURING)
        assertTrue("the badge stands on the profile", shown.numbersKnown)
        val d = com.onpath.app.routing.ProfileData.of(shown.points)!!
        assertTrue("heights end half way: ${d.dist.last()} of ${d.total}", d.dist.last() < d.total * 0.6)
        assertEquals("under the badge: the last height known", 320.0, com.onpath.app.ui.ProfileAxis.highestFrom(d, d.total * 0.8), 0.0)
    }

    /** An ordinary saved route (no trip) is untouched: its stand-in shows the stored line's model time, as before. */
    @Test fun anOrdinarySavedRouteKeepsTheStoredLinesModelTime() {
        val app = App()
        app.slice.openTour(planned("Alm")); app.settle()
        val (_, preview) = app.standIns.single()
        assertNull("no trip day", preview.day)
        val shown = shownUntilRouted(app, preview, Activity.HIKE)
        assertTrue(shown.numbersKnown)
        assertEquals(com.onpath.app.routing.PlanResult.withModelTime(preview.route, Activity.HIKE, app.planRoute.planFactors(Activity.HIKE)).durationS,
            shown.durationS, 0.0)
    }

    /**
     * Captain's review 2026-12-05: "MV-MT" on the S10 – a row of the test build of 2026-12-04 (the whole trip's "derivedKey", no day
     * keys) whose line is the planner's thinned overview line. Never numbers along that thin line: the day sheet and the opened
     * day's stand-in show none, as for a browser trip whose numbers are missing.
     */
    @Test fun aTripOfTheTestBuildsWholeTripKeyShowsNoNumbersAlongItsThinLine() {
        val old = """{"days":2,"nights":[{"i":1}],"derivedKey":4711,"facts":[{"m":65500,"up":420,"down":380,"s":15000},{"m":60000,"up":300,"down":340,"s":14000}],"overviewLine":true}"""
        val thin = overviewDays().flatMap { it.single() }.distinct().filterIndexed { i, _ -> i % 4 == 0 || i == 80 }
            .map { TrackPoint(it.lat, it.lon, null) }
        val id = db.insertTour(TourKind.PLANNED, "MV-MT", Activity.BIKE_TOURING.name, 2, listOf(thin),
            listOf(p0, p1, p2).map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, null) }, uuid = "mv",
            days = com.onpath.app.data.MultiDay.fromJson(old))
        val app = App()
        val pick = dayPick(app)
        pick.open(db.getTour(id)!!); app.settle()
        assertTrue("no km / ↑ / time in the day sheet", pick.ui!!.rows.none { it.known })
        assertFalse("no total", pick.ui!!.routed)
        pick.ride(1); app.settle()
        val (_, preview) = app.standIns.single()
        assertFalse("the plan sheet shows none until the day is routed", shownUntilRouted(app, preview, Activity.BIKE_TOURING).numbersKnown)
    }
}
