package com.onpath.app.flows

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellSource
import com.onpath.app.cells.CellTriggers
import com.onpath.app.data.AppSettings
import com.onpath.app.data.Geo
import com.onpath.app.data.MultiDay
import com.onpath.app.data.RoutingDataNotice
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.NotRouted
import com.onpath.app.domain.PlanStatus
import com.onpath.app.domain.WaitSteps
import com.onpath.app.domain.plan.FollowHistory
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.PlanGpx
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.navigation.FollowStore
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PhoneLongRule
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouteCost
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.search.Place
import com.onpath.app.testkit.FakeRecordingClient
import com.onpath.app.testkit.FakeRoutingEngine
import com.onpath.app.testkit.JdbcTourRows
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ManualExecutor
import com.onpath.app.testkit.MemoryPlanStore
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.RealLife
import com.onpath.app.testkit.RouterFailure
import com.onpath.app.testkit.VirtualDelayDispatcher
import com.onpath.app.testkit.held
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.Camera
import com.onpath.app.ui.MapViewHost
import com.onpath.app.ui.MapViewSlice
import com.onpath.app.ui.NoticeBoard
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.Position
import com.onpath.app.ui.Say
import com.onpath.app.ui.ShownTrack
import com.onpath.app.ui.plan.AddRole
import com.onpath.app.ui.plan.HoldRouter
import com.onpath.app.ui.plan.MapDataPort
import com.onpath.app.ui.plan.PlaceAddHost
import com.onpath.app.ui.plan.PlaceAddSlice
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.app.ui.plan.PlanEditHost
import com.onpath.app.ui.plan.PlanEditSlice
import com.onpath.app.ui.plan.PlanRecalcHost
import com.onpath.app.ui.plan.PlanRecalcSlice
import com.onpath.app.ui.plan.PlanRouteHost
import com.onpath.app.ui.plan.PlanRoutePrefs
import com.onpath.app.ui.plan.PlanRouteSlice
import com.onpath.app.ui.plan.PlanRunHost
import com.onpath.app.ui.plan.PlanRunSlice
import com.onpath.app.ui.plan.PointNames
import com.onpath.app.ui.plan.RouteSearchProgress
import com.onpath.app.ui.plan.RouterPort
import com.onpath.app.ui.plan.RoutingThreads
import com.onpath.app.ui.plan.TimesStore
import com.onpath.app.ui.progress.OneWait
import com.onpath.app.ui.progress.RouteWaitUi
import com.onpath.app.ui.routes.DraftRow
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.RecentPlans
import com.onpath.app.ui.routes.RecentPlansHost
import com.onpath.app.ui.routes.RoutesState
import com.onpath.app.ui.routes.RoutesStore
import com.onpath.app.ui.routes.SaveHost
import com.onpath.app.ui.routes.SaveSlice
import com.onpath.app.ui.routes.SaveStore
import com.onpath.app.ui.sync.PlanLinkFlow
import com.onpath.app.ui.sync.PlanLinkHost
import com.onpath.app.ui.tour.FollowPrefs
import com.onpath.app.ui.tour.TourEdits
import com.onpath.app.ui.tour.TourEditsHost
import com.onpath.app.ui.tour.TourFollow
import com.onpath.app.ui.tour.TourFollowHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random
import com.onpath.strings.plan_leg_direct

/**
 * Flow 6 of the test review 2026-12-05 („Tests auf das Wesentliche“ (b)): „Plan bearbeiten“ – the user edits a plan of five
 * points while the slow router ([RealLife]: ~860 ms of search per km, a cancel seen only 200 ms later, one lock behind the
 * [RouterGate]) is still computing it: puts a point in between two, moves a point in the Points list, deletes one, reverses
 * the plan, sets a new destination – one at a time, and as a seeded random sequence of all of them with the router stopped at
 * different legs. Every edit goes through the entry the UI calls ([PlaceAddSlice.addPoint] / [PlaceAddSlice.addPlace],
 * [PlanEditSlice.movePointInList] / [PlanEditSlice.deletePointFromList] / [PlanEditSlice.reverseRoute] /
 * [PlanEditSlice.makeDestination]); Save goes through the name dialog ([SaveSlice.request] + [SaveSlice.confirm]).
 * Checked after every step and when it settles – only what the user sees and can do:
 * 1. the numbers the sheet shows (time · km · ↑, and each leg's km in the Points list) belong to the points shown now, never
 *    to an older plan; while it calculates they are only shown in the calculating state (faded, `PlanPanel.calculating`);
 * 2. a leg the router did not route has no numbers (the sheet's rule `PlanUi.numbers`, the row's `legM` null) and a red line;
 * 3. at most one wait sign at any moment (flow 4: the one owner [OneWait] on the inputs of every step);
 * 4. Save: before it the „Geplant“ list does not change at all; after it exactly this plan – these points, these numbers –
 *    is under „Geplant“, once.
 * Real slices: [PlanDocument], [PlanRouteSlice], [PlanRunSlice], [PlanEditSlice], [PlanRecalcSlice], [PlaceAddSlice],
 * [TourFollow], [TourEdits], [MapViewSlice], [PlanLinkFlow], [SaveSlice] / [RoutesState] / [RecentPlans] over the real tables
 * ([JdbcTours]). The threads are held executors stepped by the test (as PlanRecalcFlowTest): main runs inline on a virtual
 * clock, the router's thread runs when the test steps it, and an edit „while it computes“ is done when the router gets the run's
 * request (the planner asks for the legs it does not know yet; before the search, which the edit's cancel then ends 200 ms
 * later, or after it, the result not yet taken) – where a user's tap lands while the router works. Legs routed by an earlier
 * run come from the leg cache, so a run after an edit routes only part of the plan. Deterministic, no real wait.
 * Made-up coordinates in Hesse (Vogelsberg), none of the owner's trips.
 */
class EditPlanFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()
    @get:Rule val composeState = OwnComposeSnapshot()

    private val db = JdbcTours()
    private val phones = ArrayList<Phone>()
    @After fun close() { phones.forEach { runCatching { it.close() } }; db.close() }

    /** Five made-up points, ~3–4 km apart. */
    private val p1 = GeoPoint(50.500, 9.200)
    private val p2 = GeoPoint(50.520, 9.240)
    private val p3 = GeoPoint(50.545, 9.275)
    private val p4 = GeoPoint(50.565, 9.310)
    private val p5 = GeoPoint(50.580, 9.340)
    private val five = listOf(p1, p2, p3, p4, p5)
    /** A spot the router finds no way to (an island in a reservoir, say): every leg to or from it fails with „no way“. */
    private val island = GeoPoint(50.540, 9.215)

    private val act = Activity.BIKE_TOURING
    private val level = 2

    private fun near(a: GeoPoint, b: GeoPoint, m: Double = 5.0) = Geo.distance(a, b) < m

    // ---------------- the harness ----------------

    /** One phone: the real slices, the real-life router, held threads. */
    private inner class Phone(failIsland: RouterFailure? = null, asksLong: Boolean = false) {
        val life = RealLife(msPerKm = 860, cancelMs = 200).also {
            // no real sleep per router step: the threads are stepped by the test, nobody needs the gaps
            it.router.realLife(it.clock, msPerKm = 860, cancelMs = 200, realMsPerStep = 0)
            it.router.gate = RouterGate { it.clock.now }
            if (failIsland != null) it.router.failWith = { c -> if (c.waypoints.any { p -> near(p, island) }) failIsland else null }
        }

        /** The routing data's fingerprint (RouterPort): new routing data → another one, the stored legs are routed again. */
        var dataFingerprint = "fp1"

        /** Routing data of the route's corridor is not on the phone (MapDataPort.PostRoute.tilesMissing). */
        var tilesMissing = false

        // threads
        val routingEx = ManualExecutor("routing")
        val defaultEx = ManualExecutor("default")
        val ioEx = ManualExecutor("io")
        val bgEx = ManualExecutor("bg")
        val main = VirtualDelayDispatcher { it.run() }
        val defaultD = VirtualDelayDispatcher { defaultEx.execute(it) }
        val ioD = VirtualDelayDispatcher { ioEx.execute(it) }
        val scope = CoroutineScope(main + SupervisorJob())
        var elapsed = 0L
        fun advance(ms: Long) { elapsed += ms; main.advance(ms); defaultD.advance(ms); ioD.advance(ms) }

        // the router, with the user's tap between two router steps
        /** The user's requests the router got (not the background's). */
        var asked = 0
        /** An edit armed for the [at]-th request: before its search, or after it. */
        inner class Tap(val at: Int, val before: Boolean, val edit: () -> Unit)
        var tap: Tap? = null
        /** Taps that came only after the run had ended (the router idle) – the flow must mostly tap while it computes. */
        var idleTaps = 0
        val engine = object : RoutingEngine by life.router {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                route(waypoints, activity, sacLimit, RouteLimits(30_000))
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
                if (limits.background) return life.router.route(waypoints, activity, sacLimit, limits)
                asked++
                val t = tap?.takeIf { it.at <= asked }
                if (t != null && t.before) { tap = null; t.edit() }
                try { return life.router.route(waypoints, activity, sacLimit, limits) }
                finally { if (t != null && !t.before) { tap = null; t.edit() } }
            }
        }

        // the view model's state the hosts own
        var routeNow: PlannedRoute? = null
        var errorNow: String? = null
        var highlightNow: GeoPoint? = null
        var reachNow: com.onpath.app.routing.PlanReach? = null
        var resultNow: com.onpath.app.routing.PlanResult? = null
        val names = HashMap<GeoPoint, String>()
        val client = FakeRecordingClient()

        val planStore = MemoryPlanStore()
        val plan = PlanDocument(planStore)

        /** The map areas asked for a newer version (the server has one for the installed area along the route), and the clock of the hour. */
        val newerAsked = ArrayList<List<CellId>>()
        var areaClock = 1_000_000L
        private val areas = CellTriggers(object : CellSource {
            override fun cellsAround(p: GeoPoint, radiusM: Double) = listOf(CellId(1, 1))
            override fun cellsAlong(line: List<GeoPoint>, corridorM: Double) = listOf(CellId(1, 1))
            override fun missing(cells: List<CellId>) = emptyList<CellId>()
            override fun hasDetailedMap(p: GeoPoint) = true
            override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> {
                if (reason == CellReason.REFRESH) newerAsked += cells
                return cells
            }
            override fun installedAmong(cells: List<CellId>) = cells
            override fun markUsed(cells: Collection<CellId>) = Unit
            override val downloadsAvailable = true
        }) { areaClock }

        val mapData = object : MapDataPort {
            override fun postRoute(r: PlannedRoute, pts: List<GeoPoint>, activity: Activity?) = MapDataPort.PostRoute(listOf("E9_N50"), tilesMissing, listOf(CellId(1, 1)))
            override fun routingForLine(keys: List<String>) = Unit
            override val routingLoading: Boolean get() = false
            override val routingComing: Boolean get() = false
            override fun corridorFollowsPlan(line: List<GeoPoint>?, activity: Activity?) = Unit
            override fun routeComputed(line: List<GeoPoint>, corridor: List<CellId>?, dest: GeoPoint?, activity: Activity?) = Unit
            override fun freshenAlong(line: List<GeoPoint>, corridor: List<CellId>?, activity: Activity?) { areas.freshenAlong(line, corridor, activity) }
        }

        lateinit var planRoute: PlanRouteSlice
        lateinit var planRun: PlanRunSlice
        lateinit var planEdit: PlanEditSlice
        lateinit var follow: TourFollow
        lateinit var edits: TourEdits
        lateinit var map: MapViewSlice
        lateinit var links: PlanLinkFlow
        lateinit var recalc: PlanRecalcSlice
        lateinit var add: PlaceAddSlice

        val host = object : PlanRecalcHost {
            override var route: PlannedRoute? get() = routeNow; set(v) { routeNow = v }
            override var routeError: String? get() = errorNow; set(v) { errorNow = v }
            override var highlight: GeoPoint? get() = highlightNow; set(v) { highlightNow = v }
            override var planReach: com.onpath.app.routing.PlanReach? get() = reachNow; set(v) { reachNow = v }
            override var planResult: com.onpath.app.routing.PlanResult? get() = resultNow; set(v) { resultNow = v }
            override val mode: AppMode get() = AppMode.PLAN
            override fun nameOfStop(p: GeoPoint): String? = names[p]
            override val multiDayOverview: Boolean get() = false
            override fun menuFollowsSnap(moves: Map<GeoPoint, GeoPoint>) = Unit
            override fun checkRoutingDataFor(line: List<GeoPoint>) = Unit
        }
        val followHost = object : TourFollowHost {
            override val route: PlannedRoute? get() = routeNow
            override val routedFor: List<GeoPoint>? get() = com.onpath.app.ui.plan.RoutedFor.of(routeNow, recalc.routeOwner, planRoute.activity, planRoute.sac, planRoute.trails) // the app's rule
            override val shown: ShownTrack? get() = null
            override fun placeName(p: GeoPoint): String? = names[p]
            override fun newRouteName(prefix: String) = "$prefix 5 Dec"
            override fun stopsAsSaved(pts: List<GeoPoint>) = pts.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, names[p] ?: "stop ${i + 1}") }
            override fun savedTourUuid(id: Long): String? = null
            override fun invalidateSplits() { edits.splitRequests.invalidate() }
            override fun routeEvent(e: RouteRun.Event) = Unit
            override fun tourChanged(id: Long) = Unit
        }
        val editsHost = object : TourEditsHost {
            override val route: PlannedRoute? get() = routeNow
            override fun replan() { recalc.recalc() }
            override fun mapsForNewPoints(before: List<GeoPoint>, after: List<GeoPoint>) = Unit
            override fun noPositionNote(note: com.onpath.app.ui.PlanGps.Note, text: org.jetbrains.compose.resources.StringResource) = Unit
            override fun placeName(p: GeoPoint): String? = names[p]
            override fun newRouteName(prefix: String) = "$prefix 5 Dec"
            override fun routeRunEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
            override fun closeShownTrack() = Unit
            override fun resumeNavigation() = Unit
        }

        // Save and the „Geplant“ list
        val routesStore = object : RoutesStore {
            override fun listTours() = db.listTours()
            override fun listDeleted() = db.listDeleted()
            override fun setDraft(id: Long, draft: Boolean) = db.setDraft(id, draft)
            override fun setDeleted(id: Long, deletedMs: Long?) = db.setDeleted(id, deletedMs)
            override fun loadSegments(id: Long) = db.loadSegments(id)
            override fun deleteForGood(id: Long) = db.deleteTour(id)
            override fun rename(id: Long, name: String) = db.rename(id, name)
        }
        val saveStore = object : SaveStore {
            override fun getTour(id: Long) = db.getTour(id)
            override fun loadSegments(id: Long) = db.loadSegments(id)
            override fun insertPlanned(name: String, row: PlannedRow) =
                db.insertTour(TourKind.PLANNED, name, row.activity, row.sac, row.segments, row.stops, distance = row.distanceM,
                    ascent = row.ascentM, descent = row.descentM, duration = row.durationS, pinned = row.pins, difficulty = row.difficulty, days = row.days)
            override fun replacePlanned(id: Long, row: PlannedRow) =
                db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS, row.segments, row.stops,
                    row.pins, difficulty = row.difficulty, days = row.days)
            override fun rename(id: Long, name: String) = db.rename(id, name)
            override fun setFavourite(id: Long, favourite: Boolean) = db.setFavourite(id, favourite)
        }
        val routes = RoutesState(routesStore, clock = { 5_000L })
        val saveScope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val recent = RecentPlans(routes, routesStore, object : RecentPlansHost {
            var created = 1_000L
            override fun updateDraft(id: Long, row: DraftRow): Boolean =
                db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS, row.segments, row.waypoints,
                    row.pinned, difficulty = row.difficulty, days = row.days, clearDays = row.days == null)
            override fun insertDraft(row: DraftRow): Long =
                db.insertTour(TourKind.PLANNED, row.name, row.activity, row.sac, row.segments, row.waypoints, distance = row.distanceM,
                    createdMs = created++, draft = true)
            override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = Unit
            override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?): String? = null
            override fun tourChanged(id: Long) = Unit
            override fun purged(uuid: String) = Unit
            override fun syncChanged(why: String) = Unit
            override fun refreshTours() { refresh() }
            override fun problem(text: String) = Unit
            override var trimmed = false
        }, saveScope, Dispatchers.Unconfined)
        val save = SaveSlice(plan, routes, recent, saveStore, object : SaveHost {
            override val route: PlannedRoute? get() = routeNow
            override val routedFor: List<GeoPoint>? get() = com.onpath.app.ui.plan.RoutedFor.of(routeNow, recalc.routeOwner, planRoute.activity, planRoute.sac, planRoute.trails)
            override val activity: Activity get() = planRoute.activity
            override val sac: Int get() = planRoute.sac
            override fun stops(points: List<GeoPoint>) = PlanGpx.stops(points) { names[points[it]] }
            override fun difficulty(route: PlannedRoute?, activity: Activity): String? = null
            override fun days(points: List<GeoPoint>): MultiDay? = null
            override fun overwriteWhole(name: String, then: (() -> Unit)?): Boolean = false
            override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?): String? = null
            override fun datedName() = "Route 5 Dec, 10:12"
            override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = Unit
            override fun forgetTimes(id: Long) = Unit
            override fun copyTimes(from: Long, to: Long, distanceM: Double) = Unit
            override fun tourChanged(id: Long) = Unit
            override fun syncChanged(why: String) = Unit
            override fun refreshTours() { refresh() }
            override fun saved(name: String?, id: Long, points: List<GeoPoint>?) { plan.setSaved(name, id, points) }
            override fun shownRenamed(id: Long, name: String) = Unit
            override fun say(text: String, kind: NoticeKind, place: NoticePlace) = Unit
        }, saveScope, Dispatchers.Unconfined)
        fun refresh() { routes.show(routes.load()) }

        init {
            planRoute = PlanRouteSlice(
                prefs = object : PlanRoutePrefs { override var activity = act; override var sac = level },
                router = object : RouterPort {
                    override fun create(): RoutingEngine = engine
                    override val isRealRouter: Boolean get() = false
                    override fun fingerprint() = dataFingerprint
                    override val legsDir: File get() = File(tmp.root, "legs")
                    override fun partVersion(part: Rd5Parts.Part) = if (dataFingerprint == "fp1") "v1" else "v2"
                },
                times = object : TimesStore {
                    override fun loadSegments(id: Long): List<List<TrackPoint>> = emptyList()
                    override fun planGroups(id: Long, distanceM: Double): DoubleArray? = null
                    override fun putPlanGroups(id: Long, distanceM: Double, groups: DoubleArray) = Unit
                    override fun tourTimes(id: Long): TourTimes? = null
                },
                host = object : PlanRouteHost {
                    override val settings: AppSettings get() = AppSettings()
                    override var route: PlannedRoute? get() = routeNow; set(v) { routeNow = v }
                    override val routing: Boolean get() = planRun.routing
                    override val longRouteAsk: Double? get() = planRun.longRouteAsk
                    override val mode: AppMode get() = AppMode.PLAN
                    override val touring: Boolean get() = false
                    override fun recalc() { this@Phone.recalc.recalc() }
                    override fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
                    override fun refreshTours() = Unit
                    override fun clearShownNote() = Unit
                    override fun showWhole(points: List<GeoPoint>) = Unit
                },
                threads = RoutingThreads(routing = held(routingEx), background = held(bgEx), check = held(ManualExecutor("check")), hold = held(ManualExecutor("hold"))),
            )
            planRun = PlanRunSlice(planRoute.runCauses, object : PlanRunHost {
                override fun points() = plan.points.toList()
                override fun clearRoute() { routeNow = null; errorNow = null }
                override fun noCorridor() = Unit
                override fun loadDeferredMaps(before: List<GeoPoint>) = Unit
                override fun recalc() { this@Phone.recalc.recalc() }
                override fun cancelRun(why: NotRouted) { planEdit.cancelRun(why) }
            }, if (!asksLong) RouteRun() else RouteRun(askSlow = false, longRule = PhoneLongRule({ RouteCost.DEFAULT_FACTOR }, // the app's (LongLegs.rule)
                { a, b, _ -> planRoute.legCache.has(a, b, planRoute.activity, planRoute.sac) }, lowEnd = true)))
            planEdit = PlanEditSlice(plan, planRun, planRoute.runCauses, object : PlanEditHost {
                override fun cancelHoldMeasure(why: String) { add.cancelHoldMeasure(why) }
                override fun stopFollowingWhenMapTurns() = Unit
                override fun closePointMenu(why: String) = Unit
                override fun clearFirstPointMenu() = Unit
                override fun clearHoldAddMenu() = Unit
                override fun clearHighlight() = Unit
                override fun removePin(why: String) = Unit
                override fun menuAction(what: String): Int? = null
                override fun setRoutingSpot(spot: GeoPoint?) = Unit
                override fun loadMapsForNewPoints(before: List<GeoPoint>) = Unit
                override fun keepAsDraft(why: String) = Unit
                override fun routeLine(): List<GeoPoint>? = routeNow?.points
                override fun recalc() = editsHost.replan()
                override fun restoreActivity(c: PlanStatus.Cause.ActivityChange) = Unit
                override fun planChanged() = Unit
                override fun myPosition(): GeoPoint? = null
                override fun touring(): Boolean = false
                override fun following(): Boolean = follow.followLine != null
                override fun followIsTrack(): Boolean = follow.followIsTrack
                override fun followsLine(line: List<GeoPoint>): Boolean = follow.followLine == line
                override fun followFromPlan(): Boolean = follow.followFromPlan
                override fun splitOf(before: List<GeoPoint>, after: List<GeoPoint>) = edits.splitOf(before, after)
                override fun sayNoDestination() = Unit
                override fun oneLeftGoesFromHere(before: List<GeoPoint>, mayEmpty: Boolean) = edits.oneLeftGoesFromHere(before, mayEmpty)
                override fun endGuidanceIfPlanEmpty() = edits.endGuidanceIfPlanEmpty()
                override fun clearFollow() = follow.clearFollow()
                override fun guidanceEndedByEmptyPlan() { follow.guidanceEndedByEmptyPlan = true }
                override fun stopName(p: GeoPoint): String? = names[p]
                override suspend fun pointNames(): PointNames = PointNames { null }
                override var searchMark: Place? = null
            }, scope, io = main)
            follow = TourFollow(plan, planRoute, client, FollowStore(tmp.root), object : FollowPrefs { override var followIsTrack: Boolean = false },
                JdbcTourRows(db), followHost, scope, VirtualDelayDispatcher { ManualExecutor("planCopy").execute(it) })
            edits = TourEdits(plan, planEdit, planRoute, follow, client, Position { null }, FollowHistory(), editsHost,
                Say { _, _, _ -> }, scope, planRoute.threads.routing)
            map = MapViewSlice(
                NoticeBoard(routesOpen = { false }, settingsOpen = { false }, mapShown = { true }),
                object : Camera {
                    override fun fit(points: List<GeoPoint>) = Unit
                    override fun centerOn(point: GeoPoint, zoom: Double) = Unit
                    override fun panTo(point: GeoPoint) = Unit
                },
                { null }, object : MapViewHost {
                    override val mode: AppMode get() = AppMode.PLAN
                    override val activity: Activity get() = planRoute.activity
                    override val headingUp: Boolean get() = false
                    override var navStartZoom: Double? = null
                    override val routePoints: List<GeoPoint>? get() = routeNow?.points
                    override val waypoints: List<GeoPoint> get() = plan.points
                    override val shown: ShownTrack? get() = null
                    override val followLine: List<GeoPoint>? get() = follow.followLine
                    override val navOriginal: List<GeoPoint>? get() = null
                    override val touring: Boolean get() = false
                    override val keepCameraUntilMs: Long get() = 0L
                    override fun highlight(at: GeoPoint?) = Unit
                    override fun closeSpots() = Unit
                    override fun spotLine(piece: List<GeoPoint>) = Unit
                    override fun appReturned(inPlan: Boolean) = Unit
                    override fun appLeft() = Unit
                },
                scope, uptimeMs = { main.now }, elapsedMs = { main.now })
            links = PlanLinkFlow(object : PlanLinkHost {
                override fun backToMap() = Unit
                override fun sayError(text: String, place: NoticePlace) = Unit
                override fun receivePairing(secret: ByteArray, via: String) = Unit
                override fun openSyncSettings() = Unit
                override suspend fun startModeKnown() = Unit
                override fun navigating(): Boolean = false
                override fun planPoints(): List<GeoPoint> = plan.points.toList()
                override fun savedPoints(): List<GeoPoint>? = plan.savedPoints
                override fun open(plan: com.onpath.app.routing.SharedPlan, via: String) = Unit
                override fun share(link: String, title: String?) = Unit
                override var storedLinkPoints: List<GeoPoint>? = null
            }, scope)
            recalc = PlanRecalcSlice(
                plan = plan, planRun = planRun, planRoute = planRoute, planEdit = planEdit, tourEdits = edits, tourFollow = follow,
                map = map, links = links, recording = client, mapData = mapData,
                searchProgress = RouteSearchProgress { _, _ -> null },
                say = Say { _, _, _ -> }, host = host,
                scope = scope, routingDispatcher = planRoute.threads.routing, io = ioD, main = main, default = defaultD,
                elapsedMs = { elapsed }, routerFree = { true },
            )
            add = PlaceAddSlice(plan, planEdit, planRun, object : PlaceAddHost {
                override fun closeMapOverlays(why: String) = Unit
                override fun openPointMenu(index: Int, via: String) = Unit
                override fun closePlaceCard() = Unit
                override fun planMode(): Boolean = true
                override fun canEditMap(): Boolean = true
                override fun activity(): Activity = planRoute.activity
                override fun sac(): Int = planRoute.sac
                override fun routeLine(): List<GeoPoint>? = routeNow?.points
                override fun touring(): Boolean = false
                override fun myPosition(): GeoPoint? = null
                override fun tourPassed(plan: List<GeoPoint>): Set<Int> = emptySet()
                override fun followLine(): List<GeoPoint>? = null
                override fun wayThereFrom(): GeoPoint? = null
                override fun fromMeStart(): com.onpath.app.domain.FromMe.Start? = null // no position in this flow
                override fun searchMark(): Place? = null
                override fun takePin(lat: Double, lon: Double): Place? = null
                override fun isCandidate(poi: com.onpath.app.poi.Poi): Boolean = false
                override fun rememberPlaceName(p: GeoPoint, name: String) { names[p] = name }
                override fun rememberPoiKind(p: GeoPoint, kind: String?) = Unit
                override fun stopIndexAt(lat: Double, lon: Double): Int = plan.points.indexOfFirst { it.lat == lat && it.lon == lon }
                override fun routeIndexOf(place: Place): Int? = plan.points.indexOfFirst { it.lat == place.lat && it.lon == place.lon }.takeIf { it >= 0 }
            }, HoldRouter { _, _, _, _, _ -> error("no hold measured in this flow") }, held(ManualExecutor("hold")), scope)
            refresh()
        }

        fun close() { scope.cancel(); saveScope.cancel(); planRoute.close() }

        // ---------------- what the user does ----------------

        /** The user's plan of [pts] (laid point by point, then routed – one undoable step as a loaded plan is). */
        fun lay(pts: List<GeoPoint>) = planEdit.set(pts)

        /** The router's thread, the default and io threads run what waits; virtual time moves on by [ms]. */
        fun step(ms: Long = 150) { advance(ms); routingEx.runAll(); defaultEx.runAll(); ioEx.runAll() }

        /** Nothing calculates or waits to run: the sheet shows the result. */
        val quiet: Boolean get() = !planRun.routing && !recalc.retrying && routingEx.size + defaultEx.size + ioEx.size == 0
    }

    // ---------------- what the user sees ----------------

    /** The sheet shows time · km · ↑ only for a fully routed route with known numbers (`PlanUi.numbers` in :app, word for word). */
    private fun numbersShown(r: PlannedRoute?): Boolean = r != null && r.numbersKnown && r.legs.none { it.straight }

    /** The numbers [pts] really have (the same router, nothing cut short), with the pace the sheet uses. */
    private fun Phone.truth(pts: List<GeoPoint>, failIsland: RouterFailure?): PlannedRoute {
        val e = FakeRoutingEngine().apply { if (failIsland != null) failWith = { c -> if (c.waypoints.any { p -> near(p, island) }) failIsland else null } }
        val r = Planner(e, RouteCancel()).plan(pts, act, level)
        return planRoute.withModelTime(r, act, planRoute.planFactors(act))
    }

    /** Flow 4 running along: the one owner of the wait sign, fed what waits now. */
    private fun Phone.oneSign(w: OneWait, where: String) {
        val progress = planRun.routeProgress
        val route = if (planRun.routing) RouteWaitUi(progress?.let { (d, t) -> if (t > 0) 100 * d / t else 0 } ?: 0,
            WaitSteps.of(listOf("1 → 2" to null), 0), null, elapsedS = (elapsed / 1000).toInt()) else null
        val s = w.next(OneWait.In(map = null, route = route), elapsed)
        assertTrue("$where: one sign at ${elapsed} ms: $s", (s.sign == OneWait.Sign.BOX) == (s.window != null) && (s.sign == OneWait.Sign.PILL) == (s.pill != null))
        if (s.sign == OneWait.Sign.BOX) assertTrue("$where: the chip stays silent beside the box", s.chipSilent)
    }

    /**
     * What the user sees now, checked: the numbers belong to the points shown (or are shown as calculating), a leg not routed
     * has none and a red line. [settled]: nothing calculates any more – then the numbers must be there, and be the truth.
     */
    private fun Phone.seen(where: String, failIsland: RouterFailure? = null, settled: Boolean = false) {
        val pts = plan.points.toList()
        val r = routeNow
        if (settled) assertTrue("$where: still calculating", quiet)
        if (planRun.routing) {
            // the older route may stay on the map while the new one is calculated – then its numbers are faded, the
            // calculating state (PlanPanel `calculating(ui.routing)`): nothing to read off as this plan's numbers
            return
        }
        if (pts.size < 2) { assertNull("$where: a route without two points", r); return }
        assertNotNull("$where: ${pts.size} points, nothing calculating, but no route", r); r!!
        val legEnds = r.legs.map { it.points.first() to it.points.last() }
        assertEquals("$where: the route's legs are not the plan's legs (plan ${pts.size} points)", pts.size - 1, r.legs.size)
        pts.zipWithNext().forEachIndexed { i, (a, b) ->
            assertTrue("$where: leg ${i + 1} runs ${legEnds[i]} – the plan shows $a → $b (an older plan's line)",
                near(legEnds[i].first, a, 30.0) && near(legEnds[i].second, b, 30.0))
        }
        // a leg is not routed exactly where the router said so – and then it has no numbers and a red line
        val noWay = pts.zipWithNext().map { (a, b) -> failIsland != null && (near(a, island) || near(b, island)) }
        assertEquals("$where: legs drawn straight (not routed)", noWay, r.legs.map { it.straight })
        val rows = planEdit.planPointRows(r)
        if (r.legs.any { it.straight }) {
            assertFalse("$where: a leg is not routed, yet the sheet shows ${r.distanceM.toInt()} m", numbersShown(r))
            val red = errorNow?.takeIf { !RoutingDataNotice.isNotice(it) } ?: resultNow?.gaps?.takeIf { it.isNotEmpty() }
            assertNotNull("$where: a leg is not routed and no red line says so (error=$errorNow)", red)
            noWay.forEachIndexed { i, straight ->
                if (straight) assertNull("$where: the not-routed leg into point ${i + 2} shows ${rows[i + 1].legM} m in the Points list", rows[i + 1].legM)
            }
        } else {
            assertTrue("$where: every leg routed, but the sheet shows no numbers", numbersShown(r))
            val t = truth(pts, failIsland)
            assertEquals("$where: km shown are not this plan's", t.distanceM, r.distanceM, t.distanceM * 0.01)
            assertEquals("$where: ↑ shown is not this plan's", t.ascentM, r.ascentM, 1.0)
            assertEquals("$where: the time shown is not this plan's", t.durationS, r.durationS, t.durationS * 0.01 + 1)
            assertNull("$where: a red line beside a fully routed plan: $errorNow", errorNow?.takeIf { !RoutingDataNotice.isNotice(it) })
        }
        // each leg's km in the Points list: this plan's legs, or none. The list cuts the line where it first passes within 25 m
        // of a point's closest approach (PlanPoints.legs, PASS_SLACK_M), so each end may sit up to ~25 m off along the line
        // (+ the fake's 10 m line step) – an older plan's leg would be off by far more
        rows.drop(1).forEachIndexed { i, row ->
            val m = row.legM ?: return@forEachIndexed
            val leg = Geo.distance(pts[i], pts[i + 1])
            assertEquals("$where: the Points list shows ${m.toInt()} m for the leg into point ${i + 2} – it is ${leg.toInt()} m", leg, m, leg * 0.02 + 60)
        }
    }

    /** Steps until nothing calculates, checking what is seen and the wait sign after every step. */
    private fun Phone.settle(w: OneWait, where: String, failIsland: RouterFailure? = null) {
        var n = 0
        while (!quiet) {
            step()
            oneSign(w, "$where, step $n")
            seen("$where, step $n", failIsland)
            if (++n > 2_000) fail("$where: never settled (routing=${planRun.routing}, retrying=${recalc.retrying})")
        }
        seen("$where, settled", failIsland, settled = true)
    }

    /** Steps until the armed tap was done (or the run ended without it: then the user taps now, the router idle). */
    private fun Phone.untilTapped(w: OneWait, where: String, failIsland: RouterFailure? = null) {
        var n = 0
        while (tap != null) {
            if (quiet) { val t = tap!!; tap = null; idleTaps++; t.edit(); break }
            step()
            oneSign(w, "$where, step $n")
            seen("$where, step $n", failIsland)
            if (++n > 2_000) fail("$where: the tap never came")
        }
        oneSign(w, "$where, tapped")
        seen("$where, tapped", failIsland)
    }

    // ---------------- „Geplant“ ----------------

    private data class Listed(val id: Long, val name: String, val points: List<Pair<Double, Double>>, val distanceM: Double, val ascentM: Double,
                              val durationS: Double, val line: List<Pair<Double, Double>>)

    /** What „Meine Touren“ → „Geplant“ lists (the planned routes, no plan kept under „Zuletzt“), as the list reads it. */
    private fun Phone.geplant(): List<Listed> = routes.load().filter { it.kind == TourKind.PLANNED && !it.draft }.sortedBy { it.id }.map { t ->
        Listed(t.id, t.name, t.waypoints.map { it.lat to it.lon }, t.distanceM, t.ascentM, t.durationS,
            db.loadSegments(t.id).flatten().map { it.lat to it.lon })
    }

    /** A route saved long ago that the edits must never touch. */
    private fun oldRoute(): Long {
        val pts = listOf(GeoPoint(50.47, 9.15), GeoPoint(50.49, 9.18))
        return db.insertTour(TourKind.PLANNED, "Alte Runde", act.name, level, listOf(pts.map { TrackPoint(it.lat, it.lon, 400.0) }),
            pts.map { GpxWaypoint(it.lat, it.lon, null) }, distance = 3_100.0, ascent = 40.0, descent = 40.0, duration = 900.0)
    }

    /** Save through the name dialog; then exactly this plan – its points, its numbers – is under „Geplant“, once, beside [before]. */
    private fun Phone.saveAndCheck(before: List<Listed>, where: String, name: String = "Vogelsberg Runde") {
        val pts = plan.points.toList()
        val r = routeNow
        assertEquals("$where: before Save „Geplant“ changed", before, geplant())
        save.request()
        assertNotNull("$where: Save opens its name dialog", save.ask)
        save.confirm(name)
        assertNull("$where: the save failed: ${save.problem}", save.problem)
        val after = geplant()
        assertEquals("$where: Save adds exactly one route to „Geplant“", before.size + 1, after.size)
        assertEquals("$where: the routes there before stay as they were", before, after.filter { o -> before.any { it.id == o.id } })
        val mine = after.single { o -> before.none { it.id == o.id } }
        assertEquals("$where: the saved route's name", name, mine.name)
        assertEquals("$where: the saved points are not the plan's", pts.map { it.lat to it.lon }, mine.points)
        assertEquals("$where: this plan is under „Geplant“ more than once", 1, after.count { it.points == mine.points })
        if (numbersShown(r)) {
            assertEquals("$where: saved km", r!!.distanceM, mine.distanceM, 0.5)
            assertEquals("$where: saved ↑", r.ascentM, mine.ascentM, 0.5)
            assertEquals("$where: saved time", r.durationS, mine.durationS, 0.5)
            assertEquals("$where: the saved line is not the route shown", r.points.map { it.lat to it.lon }, mine.line)
        }
    }

    // ---------------- the flows ----------------

    /** A plan of five points; while the router computes it ([before] the search or after it, not yet taken), the user does [edit]. */
    private fun editWhileComputing(what: String, before: Boolean = true, edit: Phone.() -> Unit) {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        oldRoute(); phone.refresh()
        val listed = phone.geplant()
        phone.lay(five)
        phone.oneSign(w, "$what: laid"); phone.seen("$what: laid")
        phone.tap = phone.Tap(phone.asked + 1, before) { phone.edit() }
        phone.untilTapped(w, what)
        assertEquals("$what: the edit came only after the router had finished", 0, phone.idleTaps)
        assertTrue("$what: the edit came while the router was computing the first plan", phone.planRun.routing)
        assertEquals("$what: „Geplant“ changed by an edit", listed, phone.geplant())
        phone.settle(w, what)
        assertEquals("$what: „Geplant“ changed by an edit", listed, phone.geplant())
        phone.saveAndCheck(listed, what)
        assertTrue("$what: a coroutine failed: ${problems.said("app", com.onpath.app.debug.Problems.Level.ERROR)}",
            problems.said("app", com.onpath.app.debug.Problems.Level.ERROR).isEmpty())
    }

    @Test fun insertAPointBetweenTwoWhileTheRouterComputes() = editWhileComputing("insert") {
        val n = plan.points.size
        add.addPoint(GeoPoint((p2.lat + p3.lat) / 2 + 0.002, (p2.lon + p3.lon) / 2 - 0.002))
        assertEquals("the point went in between ② and ③", n + 1, plan.points.size)
        assertTrue("the point went in between ② and ③: ${plan.points}", plan.points[1] == p2 && plan.points[3] == p3)
    }

    @Test fun moveAPointWhileTheRouterComputes() = editWhileComputing("move", before = false) {
        planEdit.movePointInList(3, 1)
        assertEquals(listOf(p1, p4, p2, p3, p5), plan.points.toList())
    }

    @Test fun deleteAPointWhileTheRouterComputes() = editWhileComputing("delete") {
        planEdit.deletePointFromList(2)
        assertEquals(listOf(p1, p2, p4, p5), plan.points.toList())
    }

    @Test fun reverseThePlanWhileTheRouterComputes() = editWhileComputing("reverse", before = false) {
        planEdit.reverseRoute()
        assertEquals(five.reversed(), plan.points.toList())
    }

    @Test fun setANewDestinationWhileTheRouterComputes() = editWhileComputing("new destination", before = false) {
        val goal = GeoPoint(50.595, 9.365)
        add.addPlace(Place("goal-1", "Ziel am Hang", "place", goal.lat, goal.lon), AddRole.DESTINATION)
        assertEquals(five + goal, plan.points.toList())
    }

    @Test fun makeAnotherPointTheDestinationWhileTheRouterComputes() = editWhileComputing("make destination") {
        planEdit.makeDestination(1)
        assertEquals(listOf(p1, p3, p4, p5, p2), plan.points.toList())
    }

    /**
     * Captain (Chriss „überall ein Abbrechen“): a change without a new point makes a leg long and the window asks –
     * „Abbrechen“ takes back exactly this change: points and route as before, ↶ then goes to the step before it.
     */
    @Test fun abbrechenAtTheLongQuestionTakesBackTheChangeThatMadeThePlanLong() {
        val north = GeoPoint(51.4, 9.3); val far = GeoPoint(52.3, 9.3) // ~94 km and ~195 km from ①: routed / asked
        val edits = mapOf<String, Phone.() -> Unit>(
            "a point moved on the map" to { planEdit.movePointOnMap(1, p2, far) },
            "a stop inserted" to { lay(listOf(p1, far, p2, p3)) },
            "the point between deleted" to { planEdit.deletePointFromList(1) },
        )
        for ((what, edit) in edits) {
            val phone = Phone(asksLong = true).also { phones += it }
            val w = OneWait()
            val between = what == "the point between deleted"
            val first = if (between) listOf(p1, north) else listOf(p1, p2)
            val plan = first + if (between) far else p3
            phone.lay(first); phone.settle(w, "$what: first plan")
            phone.lay(plan); phone.settle(w, "$what: the plan")
            val km = phone.routeNow!!.distanceM
            phone.edit()
            assertNotNull("$what: the window asks", phone.planRun.longRouteAsk)
            phone.planEdit.answerLong(yes = false)
            assertEquals("$what, Abbrechen: the points as before", plan, phone.plan.points.toList())
            assertNull("$what, Abbrechen: no window", phone.planRun.longRouteAsk)
            phone.settle(w, "$what, Abbrechen")
            assertEquals("$what, Abbrechen: the route as before", km, phone.routeNow!!.distanceM, 1.0)
            phone.planEdit.undoStep()
            phone.settle(w, "$what, Abbrechen, ↶")
            assertEquals("$what, ↶: the step before the change", first, phone.plan.points.toList())
        }
        aLongPlanLeftUnroutedStaysSo()
    }

    /** A long plan the user left without a route stays so when a change of it is taken back: no second question, nothing calculated. */
    private fun aLongPlanLeftUnroutedStaysSo() {
        val phone = Phone(asksLong = true).also { phones += it }
        val north = GeoPoint(50.6, 9.2); val far = GeoPoint(52.3, 9.3)
        val plan = listOf(p1, north, far)
        phone.plan.replace(plan); phone.planRoute.runCauses.other(); phone.recalc.recalc() // a plan restored at the start
        phone.planEdit.answerLong(yes = false)
        assertEquals("nothing to take back: the points stay", plan, phone.plan.points.toList())
        assertEquals(NotRouted.LONG, phone.planRun.notRouted)
        phone.planEdit.deletePointFromList(1)
        assertNotNull("still long: asked", phone.planRun.longRouteAsk)
        phone.planEdit.answerLong(yes = false)
        assertEquals("the change is taken back", plan, phone.plan.points.toList())
        assertNull("not asked about the plan left before", phone.planRun.longRouteAsk)
        assertEquals(NotRouted.LONG, phone.planRun.notRouted)
        assertFalse(phone.planRun.routing)
    }

    /** One of the five edits, chosen by [r], on the plan as it is now. */
    private fun Phone.randomEdit(r: Random, k: Int): String {
        val pts = plan.points.toList()
        val choices = buildList {
            add("insert"); add("move"); add("reverse"); add("destination")
            if (pts.size > 4) add("delete")
        }.filter { it != "insert" && it != "destination" || pts.size < 7 }
        return when (choices[r.nextInt(choices.size)]) {
            "insert" -> { val i = r.nextInt(pts.size - 1); val a = pts[i]; val b = pts[i + 1]
                add.addPoint(GeoPoint((a.lat + b.lat) / 2 + r.nextDouble(-0.002, 0.002), (a.lon + b.lon) / 2 + r.nextDouble(-0.002, 0.002))); "insert after ${i + 1}" }
            "move" -> { val from = r.nextInt(pts.size); var to = r.nextInt(pts.size - 1); if (to >= from) to++
                planEdit.movePointInList(from, to); "move ${from + 1}→${to + 1}" }
            "delete" -> { val i = r.nextInt(pts.size); planEdit.deletePointFromList(i); "delete ${i + 1}" }
            "reverse" -> { planEdit.reverseRoute(); "reverse" }
            else -> if (r.nextBoolean()) {
                val g = GeoPoint(r.nextDouble(50.50, 50.58), r.nextDouble(9.20, 9.34))
                add.addPlace(Place("goal-$k", "Ziel $k", "place", g.lat, g.lon), AddRole.DESTINATION); "new destination"
            } else { val i = r.nextInt(pts.size - 1); planEdit.makeDestination(i); "make ${i + 1} the destination" }
        }
    }

    /** A seeded day of editing: [edits] edits, each on the next router request (before or after its search, chosen by the seed). */
    /** Returns how many of its edits came only when the router was idle (the run before needed no router: all legs known). */
    private fun randomDay(seed: Int, edits: Int = 10, failIsland: RouterFailure? = null): Int {
        val r = Random(seed)
        val phone = Phone(failIsland).also { phones += it }
        val w = OneWait()
        oldRoute(); phone.refresh()
        val listed = phone.geplant()
        phone.lay(if (failIsland != null) listOf(p1, island, p3, p4, p5) else five)
        val log = ArrayList<String>()
        repeat(edits) { k ->
            val before = r.nextBoolean()
            phone.tap = phone.Tap(phone.asked + 1, before) { val idle = phone.quiet
                log += phone.randomEdit(r, k) + " (${if (idle) "router idle" else if (before) "before the search" else "after the search"}) n=${phone.plan.points.size}" }
            phone.untilTapped(w, "seed $seed edit $k ${log.lastOrNull()}", failIsland)
            assertEquals("seed $seed: „Geplant“ changed by an edit ($log)", listed, phone.geplant())
            // now and then the router gets a few steps before the next tap; now and then it finishes
            if (r.nextInt(4) == 0) phone.settle(w, "seed $seed after $log", failIsland)
        }
        phone.settle(w, "seed $seed after $log", failIsland)
        assertEquals("seed $seed: „Geplant“ changed by an edit ($log)", listed, phone.geplant())
        phone.saveAndCheck(listed, "seed $seed after $log")
        return phone.idleTaps
    }

    /** The days must be about editing WHILE it computes: most edits land on a router request (an edit whose run needs no router is idle). */
    private fun mostlyWhileComputing(idle: Int, edits: Int) =
        assertTrue("only ${edits - idle} of $edits edits came while the router computed", idle * 2 <= edits)

    @Test fun aSeededDayOfEditsWhileTheRouterComputes() = mostlyWhileComputing((1..6).sumOf { randomDay(it) }, 6 * 10)

    /**
     * One point the router cannot reach („kein Weg“): its two legs are drawn straight, have no numbers and a red line – through
     * every edit; moved, reversed, the legs that touch it stay red, the others routed; deleted, every number comes back.
     */
    @Test fun aLegWithoutAWayStaysRedWithoutNumbersThroughTheEdits() {
        mostlyWhileComputing((11..14).sumOf { randomDay(it, edits = 8, failIsland = RouterFailure.NO_WAY) }, 4 * 8)
        // and by hand: the island goes, the numbers come
        val phone = Phone(RouterFailure.NO_WAY).also { phones += it }
        val w = OneWait()
        phone.lay(listOf(p1, island, p3, p4))
        phone.settle(w, "island", RouterFailure.NO_WAY)
        assertFalse("a leg without a way: no numbers", numbersShown(phone.routeNow))
        phone.tap = phone.Tap(phone.asked + 1, true) { phone.planEdit.deletePointFromList(1) }
        phone.untilTapped(w, "island deleted", RouterFailure.NO_WAY)
        phone.settle(w, "island deleted", RouterFailure.NO_WAY)
        assertTrue("the island is gone: every leg routed, the numbers are back", numbersShown(phone.routeNow))
    }

    /**
     * Save tapped while the edited plan is still being calculated (☰ → „Route speichern“ is there from two points on): what
     * goes under „Geplant“ is this plan – its points, and its numbers or none (the line computed later) – never the numbers
     * or the line of the plan before the edit.
     */
    @Test fun saveWhileTheEditedPlanIsStillCalculatedStoresThisPlanNotTheOldOne() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        oldRoute(); phone.refresh()
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "first plan")
        val old = phone.routeNow!!
        // the user sets a new destination beyond ⑤ and taps Save while the router searches the new leg ⑤ → goal
        val goal = GeoPoint(50.600, 9.380)
        phone.add.addPlace(Place("goal-s", "Ziel am Hang", "place", goal.lat, goal.lon), AddRole.DESTINATION)
        assertEquals("before Save „Geplant“ changed", listed, phone.geplant())
        phone.tap = phone.Tap(phone.asked + 1, before = true) {
            assertTrue("the new plan is being calculated", phone.planRun.routing)
            phone.save.request(); phone.save.confirm("Gleich gespeichert")
        }
        phone.untilTapped(w, "save while calculating")
        assertEquals("the tap came while the router computed", 0, phone.idleTaps)
        assertNull(phone.save.problem)
        val mine = phone.geplant().single { o -> listed.none { it.id == o.id } }
        val pts = phone.plan.points.toList()
        assertEquals("the saved points are the plan's", (five + goal).map { it.lat to it.lon }, mine.points)
        val truth = phone.truth(pts, null)
        assertTrue("saved while calculating: the stored km (${mine.distanceM.toInt()} m) are neither none nor this plan's " +
            "(${truth.distanceM.toInt()} m) – the plan before the edit had ${old.distanceM.toInt()} m",
            mine.distanceM <= 0.0 || kotlin.math.abs(mine.distanceM - truth.distanceM) < truth.distanceM * 0.01)
        val end = mine.line.last().let { (la, lo) -> GeoPoint(la, lo) }
        assertTrue("saved while calculating: the stored line ends at $end – the plan before the edit's destination ⑤, not at the new destination $goal",
            near(end, goal, 30.0))
        phone.settle(w, "after the save")
        assertEquals("still once under „Geplant“", 1, phone.geplant().count { it.points == mine.points })
    }

    /**
     * „Los geht's“ while the edited plan is still calculated (captain 2026-12-05, flow 6's find): the start stays open during a run
     * (PlanStart.of asks only route != null – the route from before the edit counts) and saves a never-saved plan at once
     * ([com.onpath.app.ui.routes.SaveState.atTourStart], what the start's NAVIGATE_PLAN calls). Stored under „Geplant“: these
     * points, never the old plan's km or line.
     */
    @Test fun tourStartWhileTheEditedPlanIsStillCalculatedSavesThisPlanNotTheOldOne() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        oldRoute(); phone.refresh()
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "first plan")
        val old = phone.routeNow!!
        val goal = GeoPoint(50.600, 9.380)
        phone.add.addPlace(Place("goal-t", "Ziel am Hang", "place", goal.lat, goal.lon), AddRole.DESTINATION)
        assertEquals("before the start „Geplant“ changed", listed, phone.geplant())
        phone.tap = phone.Tap(phone.asked + 1, before = true) {
            assertTrue("the new plan is being calculated", phone.planRun.routing)
            assertTrue("the start is open: a route is shown (the one from before the edit)", phone.routeNow != null)
            phone.save.atTourStart()
        }
        phone.untilTapped(w, "start while calculating")
        assertEquals("the tap came while the router computed", 0, phone.idleTaps)
        phone.settle(w, "after the start")
        assertNull(phone.save.problem)
        val mine = phone.geplant().single { o -> listed.none { it.id == o.id } }
        val pts = phone.plan.points.toList()
        assertEquals("the saved points are the plan's", (five + goal).map { it.lat to it.lon }, mine.points)
        val truth = phone.truth(pts, null)
        assertTrue("started while calculating: the stored km (${mine.distanceM.toInt()} m) are neither none nor this plan's " +
            "(${truth.distanceM.toInt()} m) – the plan before the edit had ${old.distanceM.toInt()} m",
            mine.distanceM <= 0.0 || kotlin.math.abs(mine.distanceM - truth.distanceM) < truth.distanceM * 0.01)
        val end = mine.line.last().let { (la, lo) -> GeoPoint(la, lo) }
        assertTrue("started while calculating: the stored line ends at $end, not at the new destination $goal", near(end, goal, 30.0))
        assertEquals("once under „Geplant“", 1, phone.geplant().count { it.points == mine.points })
    }


    /** [edit] at the first router request that belongs to the plan's run (the settling and side checks also ask the router). */
    private fun Phone.atRunRequest(edit: () -> Unit) {
        lateinit var arm: () -> Unit
        arm = { tap = Tap(asked + 1, before = true) { if (planRun.routing) edit() else arm() } }
        arm()
    }

    // ---------------- the other way round (captain 2026-12-05): a plan that IS this plan's keeps its numbers ----------------

    /** Route [name] of [pts] saved earlier, its line and numbers those of the real route (as the phone stored it then). */
    private fun Phone.savedEarlier(pts: List<GeoPoint>, name: String): Pair<Long, PlannedRoute> {
        val t = truth(pts, null)
        val id = db.insertTour(TourKind.PLANNED, name, act.name, level, listOf(t.points.map { TrackPoint(it.lat, it.lon, 400.0) }),
            pts.map { GpxWaypoint(it.lat, it.lon, null) }, distance = t.distanceM, ascent = t.ascentM, descent = t.descentM, duration = t.durationS)
        refresh()
        return id to t
    }

    /**
     * „Meine Touren“ → open, as RoutesSlice.openTour / loadStoredLine does it when the legs are not in the leg store (another phone,
     * newer routing data): the stored line is shown at once (the stand-in) while the run routes again, the plan is the saved route.
     */
    private fun Phone.openSaved(id: Long, pts: List<GeoPoint>, name: String, line: List<GeoPoint>) {
        val preview = com.onpath.app.routing.StoredLine.preview(pts, act, level, emptySet(), planRoute.legCacheOf(null), line)
        assertNotNull("the stored line stands in (no leg in the leg store)", preview)
        recalc.standIn = com.onpath.app.ui.plan.PlanRecalcSlice.StandIn(pts, act, level, preview!!)
        planEdit.set(pts)
        plan.setSaved(name, id, pts)
    }

    /** Opened from „Meine Touren“, Save before its run again has ended: the saved route keeps its numbers and its line. */
    @Test fun aSavedRouteOpenedAndSavedWhileItIsRoutedAgainKeepsItsNumbers() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val (id, t) = phone.savedEarlier(five, "Vogelsberg alt")
        phone.tap = phone.Tap(phone.asked + 1, before = true) {
            assertTrue("the opened route is routed again", phone.planRun.routing)
            assertEquals("its stored line is shown meanwhile", t.points, phone.routeNow?.points)
            phone.save.request(); phone.save.confirm("Vogelsberg alt")
        }
        phone.openSaved(id, five, "Vogelsberg alt", t.points)
        phone.untilTapped(w, "save while the opened route is routed again")
        assertEquals("the tap came while the router computed", 0, phone.idleTaps)
        phone.settle(w, "after the save")
        assertNull(phone.save.problem)
        val mine = phone.geplant().single { it.id == id }
        assertEquals("the saved points", five.map { it.lat to it.lon }, mine.points)
        assertEquals("saved over the opened route: its km stay (never „not known“ for a route of exactly these points)", t.distanceM, mine.distanceM, 1.0)
        assertEquals("its ↑", t.ascentM, mine.ascentM, 1.0)
        assertEquals("its line", t.points.map { it.lat to it.lon }, mine.line)
    }

    /**
     * Opened while the routing data is missing (RoutesSlice field bug 2026-11-27: the stored line stays until the data comes –
     * PlanRecalcState keepStored): Save keeps the saved route's numbers and line, also after the run.
     */
    @Test fun aSavedRouteOpenedWithoutRoutingDataAndSavedKeepsItsNumbers() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val (id, t) = phone.savedEarlier(five, "Vogelsberg alt")
        phone.tilesMissing = true
        phone.life.router.failWith = { RouterFailure.NO_DATA }
        phone.openSaved(id, five, "Vogelsberg alt", t.points)
        phone.settle(w, "opened without routing data")
        assertEquals("the stored line stays on the map", t.points, phone.routeNow?.points)
        phone.save.request(); phone.save.confirm("Vogelsberg alt")
        phone.settle(w, "after the save")
        assertNull(phone.save.problem)
        val mine = phone.geplant().single { it.id == id }
        assertEquals("saved without routing data: its km stay", t.distanceM, mine.distanceM, 1.0)
        assertEquals("its line", t.points.map { it.lat to it.lon }, mine.line)
    }

    /**
     * The pace changed after the route stood (Settings → pace; PlanRouteSlice.retime gives the shown route a new time – a copy of it,
     * no run): Save stores this plan with its numbers, the new time among them (captain 2026-12-05: every place that sets the route).
     */
    @Test fun aRouteRetimedByAPaceChangeIsSavedWithItsNumbers() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "first plan")
        val before = phone.routeNow!!
        phone.planRoute.retime()
        assertTrue("the pace change set a new route object, no run", phone.routeNow !== before && !phone.planRun.routing)
        phone.saveAndCheck(listed, "after a pace change")
    }

    /**
     * Undo and Redo bring an earlier plan back (captain 2026-12-05: does Undo restore a remembered route without a run?): they change
     * the points and run again (PlanEditState.step → recalc; the legs come from the leg store) – after each, Save stores that plan
     * with its numbers.
     */
    @Test fun afterUndoAndRedoSaveStoresThatPlanWithItsNumbers() {
        for (redo in listOf(false, true)) {
            val phone = Phone().also { phones += it }
            val w = OneWait()
            val where = if (redo) "after undo and redo" else "after undo"
            val listed = phone.geplant()
            phone.lay(five)
            phone.settle(w, "$where: first plan")
            phone.add.addPlace(Place("goal-u", "Ziel am Hang", "place", 50.600, 9.380), AddRole.DESTINATION)
            phone.settle(w, "$where: a new destination")
            phone.planEdit.undoStep()
            phone.settle(w, "$where: undo")
            assertEquals("$where: the five points again", five, phone.plan.points.toList())
            if (redo) {
                phone.planEdit.redoStep()
                phone.settle(w, "$where: redo")
                assertEquals("$where: six points", 6, phone.plan.points.size)
            }
            phone.saveAndCheck(listed, where, if (redo) "Nach Wiederholen" else "Nach Rückgängig")
        }
    }

    /**
     * Field bug, Pixel 7 2026-12-28 (0.18.25): the areas on the phone kept their old map – a point set by hand and its route asked
     * the server for nothing (every edit looked like one a tour may follow). No tour: the route of the plan as it is now asks once for
     * the area along it; more edits within the hour ask nothing, the next one after it does. A point put in while the router still
     * computes adds no second ask.
     */
    @Test fun aRouteAfterAnEditAsksForNewerMapsAlongItOncePerHour() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val area = listOf(CellId(1, 1))
        fun goal(n: Int) = phone.add.addPlace(Place("goal-m$n", "Ziel $n", "place", 50.585 + n * 0.005, 9.350 + n * 0.01), AddRole.DESTINATION)
        phone.add.addPoint(p1); phone.add.addPoint(p2)
        phone.tap = phone.Tap(phone.asked + 1, before = true) { assertEquals("not while it is calculated", emptyList<List<CellId>>(), phone.newerAsked); goal(1) }
        phone.untilTapped(w, "a new destination while it computes")
        phone.settle(w, "the edited plan")
        assertEquals("the route of the edited plan asks once", listOf(area), phone.newerAsked)
        goal(2)
        phone.settle(w, "another edit within the hour")
        assertEquals("within the hour: not again", listOf(area), phone.newerAsked)
        phone.areaClock += CellTriggers.FRESH_CHECK_MS
        goal(3)
        phone.settle(w, "an edit after the hour")
        assertEquals("after the hour: again", listOf(area, area), phone.newerAsked)
    }

    /**
     * donald's chain on 5e2561505 (captain 2026-12-05, release blocker): a route stood, then routing data of the new area arrived
     * and the plan was computed again for the SAME points (AppViewModel.routingDataArrived → recalc; its legs from the cache). The
     * sheet showed the numbers; Save stored none and a straight line. Save after that run – and during it – stores this plan's route.
     */
    @Test fun aRouteComputedAgainForTheSamePointsIsSavedWithItsNumbers() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val where = "saved after it was computed again"
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "$where: first plan")
        phone.planRoute.dropEngine() // routing data arrived: a new engine reads it (its legs from the cache, as Route #10 on the phone)
        phone.recalc.recalc()
        phone.settle(w, "$where: the run again")
        repeat(400) { phone.step(150) } // a minute idle: the settling (PlanRecalcSlice.routeTaken → takeQuiet) may run
        phone.settle(w, "$where: idle a minute")
        phone.saveAndCheck(listed, where, "Wieder gerechnet")
        assertTrue("$where: its line, not the points", phone.geplant().last().line.size > five.size)
    }

    /**
     * „Markierten Wegen folgen“ changed while the route stood (captain 2026-12-05, the other way round): the plan routes again for the
     * same points with the new level – meanwhile the route shown is the old level's. Save stores no number of it: not the old
     * level's route under the new level (none while it is computed, or the new one).
     */
    @Test fun aMarkedTrailsChangeDuringTheRunStoresNotTheOldLevelsRoute() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "first plan")
        val old = phone.routeNow!!
        phone.atRunRequest {
            assertSame("the old level's route is still shown", old, phone.routeNow)
            phone.save.request(); phone.save.confirm("Andere Stufe")
        }
        phone.dataFingerprint = "fp2" // the app's fingerprint holds the level: the stored legs of the old level are routed again
        phone.planRoute.markedTrailsChanged()
        phone.untilTapped(w, "save while the new level is computed")
        phone.settle(w, "after the run")
        val mine = phone.geplant().single { o -> listed.none { it.id == o.id } }
        assertTrue("the old level's numbers are not stored as this plan's: ${mine.distanceM} m", mine.distanceM <= 0.0 || phone.routeNow !== old && kotlin.math.abs(mine.distanceM - phone.routeNow!!.distanceM) < 1.0)
    }

    /**
     * donald's diagnosis on the Pixel 7 (6efa84591, Karasjok, 2026-12-05 21:52): after „Plan computed again after 2 routing part(s)
     * arrived“ (Route #5 from the cache) Save said „not the owner's route (neither the object nor its legs list; owner 1 legs 5924 m,
     * shown 1 legs 5924 m)“ – the route on the map was a NEW object for the same points and profile, and the rule compared objects. The
     * path that showed it without the run's owner is not reproduced in these slices (the cache hit here sets the owner); its condition
     * is: the route shown is another object of the same plan. Save and Los geht's must take it – the sheet shows its numbers.
     */
    @Test fun aNewRouteObjectForTheSamePointsAndProfileIsSavedAndStarted() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val listed = phone.geplant()
        phone.lay(five)
        phone.settle(w, "first plan")
        val r = phone.routeNow!!
        // the same route as a new object with a new legs list (as on the phone: 1 legs 5924 m both)
        phone.routeNow = r.copy(legs = r.legs.map { it.copy(points = it.points.toList()) })
        assertTrue("another object, another legs list", phone.routeNow !== r && phone.routeNow!!.legs !== r.legs)
        phone.saveAndCheck(listed, "a new route object of the same plan", "Neues Objekt")
        val mine = phone.geplant().single { o -> listed.none { it.id == o.id } }
        assertEquals("its km, not „not known“", r.distanceM, mine.distanceM, 1.0)
    }

    /**
     * Chriss 2026-12-05 21:55 („nicht heimlich“): a goal 11 m from the last point the router has no way to – the plan keeps its
     * numbers (the 11 m count), the sheet says it in red (DirectLegs: the plan sheet's red line, MapScreen) and the map draws it
     * like a straight leg; Save stores the route (its numbers). The planner says the same (WebApi directText).
     */
    @Test fun aGoalElevenMetresAwayWithoutAWayIsADirectLineSaidInRed() {
        val phone = Phone().also { phones += it }
        val w = OneWait()
        val listed = phone.geplant()
        val last = five.last()
        val goal = GeoPoint(last.lat + 0.0001, last.lon) // ~11 m north of ⑤
        phone.life.router.failWith = { c -> if (c.waypoints.any { p -> p.lat == goal.lat && p.lon == goal.lon }) RouterFailure.NO_WAY else null }
        phone.lay(five + goal)
        phone.settle(w, "a goal 11 m away")
        val r = phone.routeNow!!
        assertEquals("the last leg is the direct line, the others ordinary", List(4) { false } + true, r.legs.map { it.direct })
        assertTrue("its numbers stay (not straight)", r.legs.none { it.straight } && r.numbersKnown)
        val text = com.onpath.app.domain.DirectLegs.text(r)
        assertEquals(com.onpath.strings.Txt.s(com.onpath.strings.Res.string.plan_leg_direct, 5, 6, com.onpath.app.data.Format.distance(com.onpath.app.data.Geo.length(r.legs.last().points))), text)
        phone.saveAndCheck(listed, "a direct leg saved", "Mit direkter Linie")
    }
}
