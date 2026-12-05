package com.onpath.app.flows

import com.onpath.app.data.AppSettings
import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.RouteItems
import com.onpath.app.plansync.SyncRouting
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.RealLife
import com.onpath.app.testkit.RouterFailure
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.app.ui.plan.PlanRouteHost
import com.onpath.app.ui.plan.PlanRoutePrefs
import com.onpath.app.ui.plan.PlanRouteSlice
import com.onpath.app.ui.plan.PlanStore
import com.onpath.app.ui.plan.RouterPort
import com.onpath.app.ui.plan.RoutingThreads
import com.onpath.app.ui.plan.TimesStore
import com.onpath.app.ui.progress.OneWait
import com.onpath.app.ui.progress.RouteWaitUi
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.routes.DayPick
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.SaveStore
import com.onpath.app.ui.sync.SyncedRoutingHost
import com.onpath.app.ui.sync.SyncedRoutingSlice
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_leg_no_path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

/**
 * Flow 1 of the test review 2026-12-05 („Tests auf das Wesentliche“ (b)), on the fakes as bad as real life ([RealLife]): a long
 * trip from the browser arrives on the phone – 9 days, only its stops (once with the planner's day numbers and overview line,
 * once without) – and the user at once plans a short route of his own. Checked is only what the user notices:
 * 1. his route gets the router in under 1 s (virtual time) – the 04.12. field case: 63 s behind the background trip;
 * 2. with the planner's numbers the phone does not route the whole trip;
 * 3. „Meine Touren“ never shows „0 km“ – and what it shows instead;
 * 4. a day opens with numbers, or says that they are not known yet – what the day sheet shows;
 * 5. at most one wait sign at any moment (flow 4, running along: the one owner [OneWait] on the inputs of every step);
 * 6. „kein Weg“ only where the router really said so (an unexpected engine failure is never „no path found“).
 * Made-up coordinates (a straight-ish line through Hesse and Lower Saxony), none of the owner's trips.
 *
 * Not here: the pairing and the pass that stores the trip (app's PlanSyncPass, CorePlanSyncTest – the rows below are what it
 * stores: the stops as the line, the days with or without the planner's derived parts); the app's composables (the list row
 * and the day sheet read [Tour.numbersUnknown] / [DayPick] rows, checked here).
 */
class LongTripArrivesFlowTest {
    @get:Rule val problems = ProblemsRule()
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val composeState = OwnComposeSnapshot()

    private val db = JdbcTours()
    private val closers = ArrayList<() -> Unit>()
    @After fun close() { closers.reversed().forEach { runCatching { it() } }; db.close() }

    /** 10 stops, ~75 km apart, 9 days (a night at every inner stop): ~680 km of straight line. */
    private val stops = (0..9).map { GeoPoint(50.10 + it * 0.55, 8.60 + it * 0.38) }
    /** The user's own short route near the first stop (~4 km). */
    private val mine = listOf(GeoPoint(50.12, 8.62), GeoPoint(50.15, 8.65))

    // ---------------- the harness: real slices, the real-life router on real threads ----------------

    private inner class Phone(val life: RealLife = RealLife(msPerKm = 860, cancelMs = 200)) {
        val gate = RouterGate { life.clock.now }.also { life.router.gate = it }
        private fun thread(name: String) = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }.asCoroutineDispatcher()
            .also { d -> closers += { d.close() } }
        val main = thread("main"); val io = thread("io")
        val threads = RoutingThreads(routing = thread("routing"), background = thread("bg"), check = thread("check"), hold = thread("hold"))
        val scope = CoroutineScope(SupervisorJob() + main)
        val plan = PlanDocument(object : PlanStore {
            override var points: List<GeoPoint> = emptyList(); override var pinned: Set<GeoPoint> = emptySet()
            override var savedName: String? = null; override var savedId: Long = -1L; override var savedPoints: List<GeoPoint>? = null
        })
        val router = object : RouterPort {
            override fun create(): RoutingEngine = life.router
            override val isRealRouter: Boolean get() = false
            override fun fingerprint() = "fp1"
            override val legsDir: File get() = File(tmp.root, "legs")
            override fun partVersion(part: Rd5Parts.Part) = "v1"
        }
        val planRoute = PlanRouteSlice(object : PlanRoutePrefs { override var activity = Activity.BIKE_TOURING; override var sac = 2 }, router,
            object : TimesStore {
                override fun loadSegments(id: Long) = db.loadSegments(id)
                override fun planGroups(id: Long, distanceM: Double): DoubleArray? = null
                override fun putPlanGroups(id: Long, distanceM: Double, groups: DoubleArray) {}
                override fun tourTimes(id: Long): TourTimes? = null
            }, object : PlanRouteHost {
                override val settings = AppSettings()
                override var route: PlannedRoute? = null
                override val routing = false
                override val longRouteAsk: Double? = null
                override val mode: AppMode = AppMode.PLAN
                override val touring: Boolean = false
                override fun recalc() {}
                override fun routeEvent(e: RouteRun.Event) {}
                override fun refreshTours() {}
                override fun clearShownNote() {}
                override fun showWhole(points: List<GeoPoint>) {}
            }, threads).also { s -> closers += { s.close() } }
        val store = object : SaveStore {
            override fun getTour(id: Long): Tour? = db.getTour(id)
            override fun loadSegments(id: Long) = db.loadSegments(id)
            override fun insertPlanned(name: String, row: PlannedRow): Long = error("not used")
            override fun replacePlanned(id: Long, row: PlannedRow): Boolean = db.replacePlanned(id, row.activity, row.sac, row.distanceM,
                row.ascentM, row.descentM, row.durationS, row.segments, row.stops, row.pins, difficulty = row.difficulty, days = row.days, anchors = row.anchors)
            override fun rename(id: Long, name: String) = db.rename(id, name)
            override fun setFavourite(id: Long, favourite: Boolean) = db.setFavourite(id, favourite)
        }
        val slice = SyncedRoutingSlice(plan, planRoute, store, object : SyncedRoutingHost {
            override fun opened(uuid: String, points: List<GeoPoint>): SyncRouting.Opened? = null
            override fun refreshRoutingTiles(tiles: List<String>, why: String) {}
            override fun refreshTours() {}
            override fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) {}
            override fun tourChanged(id: Long) {}
            override fun loadRoutingData(points: List<GeoPoint>) {}
        }, scope, io, gate = gate, routerFree = { kotlinx.coroutines.delay(10) })

        /** The user's own plan run at the router: what PlanRecalcSlice asks (a user request, no background flag), leg by leg. */
        fun planMine(pts: List<GeoPoint>): PlannedRoute =
            Planner(planRoute.routingEngine(null), RouteCancel()).plan(pts, Activity.BIKE_TOURING, 2)
    }

    /** What the pass stores for a browser trip: the stops as its line, 9 days with a night at every inner stop. */
    private fun arrive(withNumbers: Boolean): Long {
        val nights = (1..8).associateWith { NightMark.OVERNIGHT }
        val wps = stops.map { GpxWaypoint(it.lat, it.lon, null) }
        val line = if (withNumbers) overviewLine() else stops
        val id = db.insertTour(TourKind.PLANNED, "Trip from the browser", "BIKE_TOURING", 2, listOf(line.map { TrackPoint(it.lat, it.lon, 0.0) }),
            wps, uuid = "uuid-trip", days = MultiDay(9, nights = nights))
        if (withNumbers) {
            // the planner's numbers and overview line, bound to the plan code as the pass binds them (RouteItems.browserFacts)
            val t = db.getTour(id)!!
            val key = PlanCode.contentKey(RouteItems.planOf(t)!!)!!.parts
            val facts = (1..9).map { DayFacts(82_000, 410, 380, 5 * 3600) }
            // the pass stores the planner's sums as the trip's numbers (PlanContent.numbers = factsTotal), else 0 (shown as none)
            db.replacePlanned(id, "BIKE_TOURING", 2, 9 * 82_000.0, 9 * 410.0, 9 * 380.0, 9 * 5 * 3600.0, listOf(line.map { TrackPoint(it.lat, it.lon, 0.0) }), wps,
                days = MultiDay(9, nights = nights, facts = facts, derivedKey = key, overviewLine = true))
            assertTrue("set-up: the stored trip is a worked-out browser trip", RouteItems.browserTrip(db.getTour(id)!!))
        }
        return id
    }

    /** A thinned browser route through the stops (a point every ~5 km, a little wiggle). */
    private fun overviewLine(): List<GeoPoint> = stops.zipWithNext().flatMap { (a, b) ->
        (0 until 15).map { k -> val f = k / 15.0; GeoPoint(a.lat + (b.lat - a.lat) * f + 0.004 * kotlin.math.sin(k * 1.3), a.lon + (b.lon - a.lon) * f) }
    } + stops.last()

    /** Waits (for real, bounded) until [cond] – the threads work on their own. */
    private fun until(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < end) { "waited in vain: $what" }; Thread.sleep(2) }
    }

    /** Flow 4 running along: the one owner of the wait sign shows at most one sign for what is waited for now. */
    private val signs = ArrayList<OneWait.Shown>()
    private fun oneSign(w: OneWait, life: RealLife, mapWaited: Boolean, routeRuns: Boolean) {
        val map = if (mapWaited) MapLoadUi(MapLoadUi.Kind.LOADING, 30, 40, regions = 3, routing = true, asked = true, route = true, multiDay = true) else null
        val route = if (routeRuns) RouteWaitUi(20, WaitSteps.of(listOf("1 → 2" to null), 0), null, elapsedS = 1) else null
        val s = w.next(OneWait.In(map = map, route = route), life.clock.now)
        signs += s
        // one sign: the pill and the box exclude each other; with a box the offline chip is silent
        assertTrue("one sign at ${life.clock.now} ms: $s", (s.sign == OneWait.Sign.BOX) == (s.window != null) && (s.sign == OneWait.Sign.PILL) == (s.pill != null))
        if (s.sign == OneWait.Sign.BOX) assertTrue("the chip stays silent beside the box", s.chipSilent)
    }

    // ---------------- the flow ----------------

    private fun flow(withNumbers: Boolean) {
        val phone = Phone()
        val life = phone.life
        val w = OneWait()
        val id = arrive(withNumbers)

        // 3. „Meine Touren“ right after the pass: no numbers without a worked-out route – neither „0 km“ nor the length of the
        // straight line through the stops (0.18.19 showed „596 km · ↑ 0 m · 0 min“); the row shows numbers only when they are
        // known (RouteRowActions reads numbersUnknown) and then they are a route's: the planner's sums here
        val row = db.getTour(id)!!
        val straightM = com.onpath.app.data.Geo.length(stops)
        if (!row.numbersUnknown) {
            assertTrue("„Meine Touren“ would show „0 km“ (distance ${row.distanceM})", row.distanceM > 0.0)
            assertTrue("„Meine Touren“ would show the straight line's ${(straightM / 1000).toInt()} km as the trip's length",
                kotlin.math.abs(row.distanceM - straightM) > straightM * 0.01)
            assertEquals("the row's numbers are the planner's sums", RouteItems.browserFacts(row)!!.sumOf { it!!.distanceM.toDouble() }, row.distanceM, 1.0)
        }
        assertEquals("numbers on the row exactly when the browser worked the trip out", !withNumbers, row.numbersUnknown)

        // the pass hands the trip to the background routing (SyncedRoutingSlice, as SyncDriver does after a pass)
        phone.slice.routeSyncedPlans(listOf(id))
        // a second of virtual time: the background trip gets going (without numbers) – or nothing happens (with them)
        if (withNumbers) Thread.sleep(200) else until("the background trip routes") { life.clock.now >= 1_000 }
        oneSign(w, life, mapWaited = false, routeRuns = false)

        // the user plans his own short route at once (while the maps of the trip area would still build)
        life.maps.request(listOf("10-1-1", "10-1-2", "10-1-3"))
        oneSign(w, life, mapWaited = true, routeRuns = true)
        val r = phone.planMine(mine)
        oneSign(w, life, mapWaited = true, routeRuns = false)

        // 1. his route got the router in under 1 s
        val myVisits = life.router.visits.filter { !it.background }
        assertTrue("the user's route ran", myVisits.isNotEmpty() && r.legs.none { it.straight })
        val waited = myVisits.maxOf { it.waitedMs }
        assertTrue("the user's route stood ${waited} ms (virtual) at the router's door – the background trip held it", waited < 1_000)

        // 2. with the planner's numbers the phone never routes the whole trip
        val trip = life.router.visits.filter { it.background }
        if (withNumbers) assertTrue("the phone routed the browser's trip although it has the planner's numbers: $trip", trip.isEmpty())

        // 4. a day opens: with numbers, or the day sheet shows none – never a stand-in's numbers
        val t = db.getTour(id)!!
        val stored = db.loadSegments(id).flatten().map { GeoPoint(it.lat, it.lon) }
        val line = DayPick.daysLine(t, stored)
        if (withNumbers) {
            val (days, _) = DayPick.days(t, line.line!!, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
            val rows = DayPick.withNumbers(t, line.line!!, DayPick.rows(t, days, listOf(t), line.line!!), RouteItems.browserFacts(t))
            assertEquals(9, rows.size)
            assertTrue("every day opens with the planner's numbers: ${rows.map { it.known to it.distanceM }}", rows.all { it.known && it.distanceM == 82_000.0 })
        } else {
            val ln = line.line
            if (ln != null) {
                val (days, _) = DayPick.days(t, ln, Activity.BIKE_TOURING, com.onpath.app.time.Factors.ONE)!!
                val rows = DayPick.withNumbers(t, ln, DayPick.rows(t, days, listOf(t), ln), RouteItems.browserFacts(t))
                assertTrue("a day of a trip not routed yet never shows numbers of a straight line: ${rows.map { it.known to it.distanceM }}",
                    rows.none { it.known })
            }
        }

        // 6. „kein Weg“ only where the router said so: the same short route with an unexpected engine failure
        life.router.failWith = { RouterFailure.UNEXPECTED }
        val broken = phone.planMine(listOf(GeoPoint(50.20, 8.70), GeoPoint(50.24, 8.75)))
        life.router.failWith = { RouterFailure.NO_WAY }
        val noWay = phone.planMine(listOf(GeoPoint(50.30, 8.80), GeoPoint(50.34, 8.85)))
        life.router.failWith = { null }
        val noPath = Txt.s(Res.string.plan_leg_no_path)
        assertFalse("an engine failure said „${broken.error}“", broken.error.orEmpty().contains(noPath))
        assertTrue("a real no-route says it: „${noWay.error}“", noWay.error.orEmpty().contains(noPath))
    }

    @Test fun aLongTripWithThePlannersNumbersArrivesAndTheUserPlansAtOnce() = flow(withNumbers = true)

    @Test fun aLongTripWithoutNumbersArrivesAndTheUserPlansAtOnce() = flow(withNumbers = false)
}
