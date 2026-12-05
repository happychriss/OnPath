package com.onpath.app.flows

import com.onpath.app.cells.CellId
import com.onpath.app.data.AppSettings
import com.onpath.app.data.Geo
import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.NotRouted
import com.onpath.app.domain.PlanStatus
import com.onpath.app.domain.plan.FollowHistory
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.PlanGpx
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.navigation.FollowStore
import com.onpath.app.navigation.NavSession
import com.onpath.app.recording.RecordingCommand
import com.onpath.app.recording.RecordingWire
import com.onpath.app.rides.RideChoice
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.search.Place
import com.onpath.app.setup.LocationSaverMode
import com.onpath.app.testkit.FakeNavService
import com.onpath.app.testkit.FakeRecording
import com.onpath.app.testkit.FakeRecordingClient
import com.onpath.app.testkit.FakeRoutingEngine
import com.onpath.app.testkit.JdbcTourRows
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ManualExecutor
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.VirtualDelayDispatcher
import com.onpath.app.testkit.held
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.Camera
import com.onpath.app.ui.EndAsk
import com.onpath.app.ui.MapViewHost
import com.onpath.app.ui.MapViewSlice
import com.onpath.app.ui.NoticeBoard
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.Position
import com.onpath.app.ui.Say
import com.onpath.app.ui.ShownTrack
import com.onpath.app.ui.plan.HoldRouter
import com.onpath.app.ui.plan.MapDataPort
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
import com.onpath.app.ui.plan.PlanStore
import com.onpath.app.ui.plan.PointNames
import com.onpath.app.ui.plan.RouteSearchProgress
import com.onpath.app.ui.plan.RoutedFor
import com.onpath.app.ui.plan.RouterPort
import com.onpath.app.ui.plan.RoutingThreads
import com.onpath.app.ui.plan.TimesStore
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.RecentPlans
import com.onpath.app.ui.routes.RecentPlansHost
import com.onpath.app.ui.routes.RoutesState
import com.onpath.app.ui.routes.RoutesStore
import com.onpath.app.ui.routes.SaveHost
import com.onpath.app.ui.routes.SaveSlice
import com.onpath.app.ui.routes.SaveStore
import com.onpath.app.ui.routes.ToursStore
import com.onpath.app.ui.sync.PlanLinkFlow
import com.onpath.app.ui.sync.PlanLinkHost
import com.onpath.app.ui.tour.FollowPrefs
import com.onpath.app.ui.tour.TourController
import com.onpath.app.ui.tour.TourEdits
import com.onpath.app.ui.tour.TourEditsHost
import com.onpath.app.ui.tour.TourEndHost
import com.onpath.app.ui.tour.TourEndSlice
import com.onpath.app.ui.tour.TourFollow
import com.onpath.app.ui.tour.TourFollowHost
import com.onpath.app.ui.tour.TourSession
import com.onpath.app.ui.tour.TourSessionHost
import com.onpath.app.ui.tour.tourRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

/**
 * Recording a tour as a seeded random „day“ (the owner's goal 2026-12-05: a fault-free internal test version; the plan flows
 * have their random days in [EditPlanFlowTest] and [OneWaitSignFlowTest]). Recording is core feature 1 (docs/core-features.md:
 * never lose a track). Each day draws user and system steps at random – „Los geht's“ on a plan or „Nur aufzeichnen“, GPS fixes
 * (good, bad accuracy, jumps, gaps, standing still), Anhalten / Weiter, edits of the plan during the tour (and Undo), Plan ⇄
 * Navigate, Save, the app in the background and back, the screen's state rebuilt with the service alive, the process killed
 * (the service back by itself – sticky – before, during or after the app's start-up wait, or not at all), the battery saver,
 * „Tour beenden“ with its questions (save · delete · cancel · the ride summary), the interrupted tour's question (continue ·
 * save · delete), the arrival box, the short-recording box – and after EVERY step checks:
 * 1. no track is lost: every point of a tour in the database stays there (a tour's points after a step start with its points
 *    before it), every point the service shows as recorded is in the database, no tour row vanishes, a tour goes to the
 *    recycle bin only by the user's Löschen or as a short recording (with its Rückgängig), and there is exactly one tour row per
 *    recording the service started (a continued or restarted tour is no second one);
 * 2. „Geplant“ (saved, non-draft planned routes) changes only by an explicit save: Save in the dialog changes anything; the
 *    tour start's own save of a never-saved plan (`SaveSlice.atTourStart`) may only ADD a route; every other step leaves it as
 *    it was – rows, points and numbers;
 * 3. never the numbers of another route: every planned route (also under Zuletzt) and every tour's copy of its plan
 *    (`tour_plan`) that has numbers has the numbers of ITS points (what the same router gives for them), and the route the
 *    sheet holds for the plan's points ([RoutedFor]) has the numbers of these points;
 * 4. no crash: no exception escapes a step, and nothing is reported at ERROR (the steps inject no fault, so an error is a
 *    defect – a `launchSafe` catch included); the failure message lists every error reported.
 *
 * Real slices, as [com.onpath.app.ui.tour.TourSessionFlowTest] and [EditPlanFlowTest] wire them: [TourSession], [TourController],
 * [TourFollow], [TourEdits], [TourEndSlice], [PlanDocument], [PlanRouteSlice] / [PlanRunSlice] / [PlanEditSlice] /
 * [PlanRecalcSlice] (the plan really routed, by [FakeRoutingEngine], on a held routing thread: a step may leave a route still
 * calculating), [SaveSlice] / [RoutesState] / [RecentPlans] over the real tables ([JdbcTours], [JdbcTourRows]), [MapViewSlice],
 * [FollowStore] on a temp folder. The service is [FakeRecording] (its real core pieces: TourRun, PointFilter, PointQueue,
 * GpsWatchdog) with [FakeNavService] (the real Navigator) behind the app's [FakeRecordingClient]: a command is handled a
 * service turn after it was sent, the service's state is published into the client, a STOP ends the tour in the service's
 * order ([FakeRecordingClient.finish]). Threads: main inline on a virtual clock, io / plan copy / routing held and stepped.
 *
 * Not driven (the fakes cannot): the motion sensor, storage failures during the day (StorageFullFlowTest), the permission
 * taken away (PermissionRevokedFlowTest), clock jumps (ClockJumpFlowTest), the Android adapters and the screens.
 *
 * The gate runs a fixed list of seeds ([gateSeeds]). The long run (many seeds, longer days) runs only with the environment
 * variable `ONPATH_RANDOM_LONG=true` (the state module's test task passes no project property through):
 * `ONPATH_RANDOM_LONG=true tools/dev/gradle_slot.sh -- ./gradlew :state:test -Ponpath.coreTests=explicit --tests 'com.onpath.app.flows.RecordingRandomStepsFlowTest'`
 * (`ONPATH_RANDOM_SEEDS=1-500` / `ONPATH_RANDOM_STEPS=80` change its size). A failure prints the seed and the steps; a step list
 * replays with [day]. A real bug found is cut to its shortest step list as a test of its own, named `red_…`, and left red until
 * the production code is fixed (the invariant is never loosened for it).
 */
class RecordingRandomStepsFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()
    @get:Rule val composeState = OwnComposeSnapshot()

    // ======================================================================================================================
    // the steps
    // ======================================================================================================================

    enum class Op {
        LOS_GEHTS, RECORD_ONLY, NEW_PLAN, ROUTE, FIXES, BAD_FIX, JUMP, GAP, STAND, PAUSE, RESUME, EDIT, UNDO, TO_PLAN, CONTINUE,
        SAVE, BACKGROUND, RESTORE_APP, KILL, SAVER, END, ANSWER,
    }

    /** One step; [a] and [b] choose its details (taken modulo what the moment offers), so a list of steps replays as it is. */
    data class Step(val op: Op, val a: Int = 0, val b: Int = 0) {
        override fun toString() = "Step(Op.$op, $a, $b)"
    }

    private val gateSeeds = 1..3
    private val gateSteps = 40

    @Test fun aSeededDayOfRecordingKeepsEveryTrackGeplantAndTheNumbers() {
        for (seed in gateSeeds) randomDay(seed.toLong(), gateSteps)
    }

    /**
     * RED – a real bug, left red on purpose (found by the long run, seeds 22 and 93 of 300; cut to its shortest list). Invariant 3:
     * „Los geht's“ on the plan of five points (the tour follows it, its copy in `tour_plan` has the five points' 13.3 km), the user
     * deletes the destination during the tour (the plan is four points, its route still calculating – the map still holds the
     * five-point route), and taps Save before the new route is there. Save stores the plan without numbers (right: [RoutedFor]
     * says the route on the map is not this plan's), but `SaveHost.saved` → `TourFollow.setSaved` → `recopyFollowedPlan` →
     * `tourPlanNow` writes the tour's copy with the FOUR points and the old five-point route's line and numbers (13,341 m; the
     * four points are 10,644 m) – `tourPlanNow` takes `host.route` without asking whether it is the route of these points.
     * While the tour records, the route that arrives later writes the copy again; but when the tour ends (Tour beenden) or the
     * process dies before it arrives, the tour keeps the other route's numbers for good (both seen in the same harness: copy
     * „4 points 13341 m“ after the end and after a kill). Save after an Undo still calculating does the same (seed 93: 12,204 m on points
     * of 22,151 m).
     */
    @Test fun saveWhileTheEditedPlanIsCalculatedNeverGivesTheToursCopyTheOldRoutesNumbers() =
        day(0L, Step(Op.LOS_GEHTS, 1, 1), Step(Op.EDIT, 0, 9), Step(Op.SAVE, 1, 9))

    /** The long run, off in the gate (see the class comment). */
    @Test fun manySeededDaysOfRecording() {
        assumeTrue("the long run: ONPATH_RANDOM_LONG=true", System.getenv("ONPATH_RANDOM_LONG") == "true")
        val seeds = System.getenv("ONPATH_RANDOM_SEEDS")?.split("-")?.let { (f, t) -> f.toLong()..t.toLong() } ?: 1L..300L
        val steps = System.getenv("ONPATH_RANDOM_STEPS")?.toInt() ?: 80
        val failed = ArrayList<String>()
        val t0 = System.nanoTime()
        for (seed in seeds) {
            runCatching { randomDay(seed, steps) }.exceptionOrNull()?.let {
                failed += "seed $seed: " + it.message?.lineSequence()?.take(2)?.joinToString(" | ")
            }
        }
        val s = (System.nanoTime() - t0) / 1_000_000_000.0
        println("RecordingRandomSteps long run: ${seeds.count()} seeds × $steps steps in ${"%.1f".format(s)} s, ${failed.size} failed")
        failed.forEach { println("  $it") }
        if (failed.isNotEmpty()) throw AssertionError("${failed.size} of ${seeds.count()} days failed:\n" + failed.joinToString("\n"))
    }

    // ======================================================================================================================
    // the world: the database, the files, the service, the phone
    // ======================================================================================================================

    /** The day's folder (the follow files, the leg cache) and database: new for every day. */
    private var dir: File = File(".")
    private var db = JdbcTours()

    @After fun close() {
        runCatching { phone?.close() }
        db.close()
    }

    /** The service's elapsed realtime and wall clock in one (FakeRecording's two clocks), moved with the phone's. */
    private var now = 1_793_000_000_000L

    private val act = Activity.HIKE
    private val level = 3

    /** Five made-up points in Hesse (Vogelsberg), ~3–4 km apart, and five more ~300 m beside the way (for edits / new plans). */
    private val p1 = GeoPoint(50.500, 9.200)
    private val p2 = GeoPoint(50.520, 9.240)
    private val p3 = GeoPoint(50.545, 9.275)
    private val p4 = GeoPoint(50.565, 9.310)
    private val p5 = GeoPoint(50.580, 9.340)
    private val five = listOf(p1, p2, p3, p4, p5)
    private val extra = listOf(GeoPoint(50.512, 9.218), GeoPoint(50.531, 9.262), GeoPoint(50.556, 9.288), GeoPoint(50.571, 9.330),
        GeoPoint(50.505, 9.235))
    private val candidates = five + extra

    /** The line the walker walks (the five points' route): one point every 10 m. */
    private val walkLine: List<GeoPoint> by lazy { Planner(FakeRoutingEngine(), RouteCancel()).plan(five, act, level).points }
    private var walkAt = 0
    /** The phone's last GPS position (what Position gives the slices). */
    private var here: GeoPoint? = null

    // the stores that outlive a process: the plan (prefs), the activity, the followed-is-track flag
    private val planStore = object : PlanStore {
        override var points: List<GeoPoint> = five
        override var pinned: Set<GeoPoint> = emptySet()
        override var savedName: String? = null
        override var savedId: Long = -1L
        override var savedPoints: List<GeoPoint>? = null
    }
    private val routePrefs = object : PlanRoutePrefs { override var activity: Activity = act; override var sac: Int = level }
    private val followPrefs = object : FollowPrefs { override var followIsTrack: Boolean = false }

    // ---------------- the service process ----------------

    private inner class Service {
        val nav = FakeNavService(File(dir, NavSession.FILE), FakeRoutingEngine())
        val rec = FakeRecording(db, { now }, nav, wall = { now })
    }
    private var service: Service? = null
    /** Commands sent by the app, handled at the service's next turn (a command arrives a main-loop turn later). */
    private val pending = ArrayDeque<RecordingCommand>()
    /** Every tour row a START created (not a continue): one recording, one row. */
    private val toursStarted = LinkedHashSet<Long>()

    private fun serviceUp(): Service = service ?: Service().also { service = it }

    private fun handle(cmd: RecordingCommand) {
        val p = phone!!
        when (cmd.action) {
            RecordingWire.ACTION_START -> {
                val s = serviceUp()
                val cont = cmd.extras[RecordingWire.EXTRA_CONTINUE_ID] as Long?
                if (cont != null) s.rec.continueTour(cont)
                else {
                    val was = s.rec.running
                    s.rec.start(cmd.extras[RecordingWire.EXTRA_ACTIVITY] as String, cmd.extras[RecordingWire.EXTRA_SAC] as Int)
                    if (!was && s.rec.running) toursStarted += s.rec.state.value!!.tourId
                }
            }
            RecordingWire.ACTION_PAUSE -> service?.rec?.pause(true)
            RecordingWire.ACTION_RESUME -> service?.rec?.pause(false)
            RecordingWire.ACTION_STOP -> service?.rec?.let { r ->
                val id = r.state.value?.tourId
                r.stop()
                if (id != null && !r.running) p.client.finish(id)
            }
            RecordingWire.ACTION_FOLLOW_CHANGED -> service?.nav?.followChanged()
            else -> Unit // NAVIGATING, CHECK_NOW, SAY, the answers: nothing the recording keeps
        }
    }

    /** One service turn: the commands that came, the navigation's work, then the state into the app's client. */
    private fun serviceTurn(): Int {
        var n = 0
        while (pending.isNotEmpty()) { handle(pending.removeFirst()); n++ }
        val s = service ?: return n
        s.nav.settle()
        phone!!.client.publish(s.rec.state.value)
        return n
    }

    // ---------------- the phone (one app process / one view model) ----------------

    private var phone: Phone? = null

    private inner class Phone {
        val client = FakeRecordingClient()
        val routingEx = ManualExecutor("routing")
        val defaultEx = ManualExecutor("default")
        val ioEx = ManualExecutor("io")
        val bgEx = ManualExecutor("bg")
        val pcEx = ManualExecutor("planCopy")
        val main = VirtualDelayDispatcher { it.run() }
        val defaultD = VirtualDelayDispatcher { defaultEx.execute(it) }
        val ioD = VirtualDelayDispatcher { ioEx.execute(it) }
        val scope = CoroutineScope(main + SupervisorJob())
        var elapsed = 0L
        fun advance(ms: Long) { elapsed += ms; main.advance(ms); defaultD.advance(ms); ioD.advance(ms) }

        var routeNow: PlannedRoute? = null
        var errorNow: String? = null
        var highlightNow: GeoPoint? = null
        var reachNow: com.onpath.app.routing.PlanReach? = null
        var resultNow: com.onpath.app.routing.PlanResult? = null
        var shownNow: ShownTrack? = null
        val names = HashMap<GeoPoint, String>()
        val plan = PlanDocument(planStore)
        val files = FollowStore(dir)
        val rows = JdbcTourRows(db)
        val board = NoticeBoard(routesOpen = { false }, settingsOpen = { false }, mapShown = { true })
        val ctl = TourController(tourRecorder(client))
        val history = FollowHistory()

        private fun exec(ex: ManualExecutor): kotlinx.coroutines.ExecutorCoroutineDispatcher = object : java.util.concurrent.AbstractExecutorService() {
            override fun execute(command: Runnable) = ex.execute(command)
            override fun shutdown() = Unit
            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
            override fun isShutdown() = false
            override fun isTerminated() = false
            override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
        }.asCoroutineDispatcher()

        val mapData = object : MapDataPort {
            override fun postRoute(r: PlannedRoute, pts: List<GeoPoint>, activity: Activity?) = MapDataPort.PostRoute(listOf("E9_N50"), false, listOf(CellId(1, 1)))
            override fun routingForLine(keys: List<String>) = Unit
            override val routingLoading: Boolean get() = false
            override val routingComing: Boolean get() = false
            override fun corridorFollowsPlan(line: List<GeoPoint>?, activity: Activity?) = Unit
            override fun routeComputed(line: List<GeoPoint>, corridor: List<CellId>?, dest: GeoPoint?, activity: Activity?) = Unit
            override fun freshenAlong(line: List<GeoPoint>, corridor: List<CellId>?, activity: Activity?) = Unit
        }

        lateinit var planRoute: PlanRouteSlice
        lateinit var planRun: PlanRunSlice
        lateinit var planEdit: PlanEditSlice
        lateinit var follow: TourFollow
        lateinit var edits: TourEdits
        lateinit var map: MapViewSlice
        lateinit var links: PlanLinkFlow
        lateinit var recalc: PlanRecalcSlice
        lateinit var save: SaveSlice
        lateinit var end: TourEndSlice
        lateinit var session: TourSession

        val mode: AppMode get() = if (::session.isInitialized) session.mode else AppMode.PLAN
        val touring: Boolean get() = client.state.value != null
        fun routedFor(): List<GeoPoint>? = RoutedFor.of(routeNow, recalc.routeOwner, planRoute.activity, planRoute.sac, planRoute.trails)

        val recalcHost = object : PlanRecalcHost {
            override var route: PlannedRoute? get() = routeNow; set(v) { routeNow = v }
            override var routeError: String? get() = errorNow; set(v) { errorNow = v }
            override var highlight: GeoPoint? get() = highlightNow; set(v) { highlightNow = v }
            override var planReach: com.onpath.app.routing.PlanReach? get() = reachNow; set(v) { reachNow = v }
            override var planResult: com.onpath.app.routing.PlanResult? get() = resultNow; set(v) { resultNow = v }
            override val mode: AppMode get() = this@Phone.mode
            override fun nameOfStop(p: GeoPoint): String? = names[p]
            override val multiDayOverview: Boolean get() = false
            override fun menuFollowsSnap(moves: Map<GeoPoint, GeoPoint>) = Unit
            override fun checkRoutingDataFor(line: List<GeoPoint>) = Unit
        }
        val followHost = object : TourFollowHost {
            override val route: PlannedRoute? get() = routeNow
            override val routedFor: List<GeoPoint>? get() = routedFor() // the app's rule
            override val shown: ShownTrack? get() = shownNow
            override fun placeName(p: GeoPoint): String? = names[p]
            override fun newRouteName(prefix: String) = "$prefix 5 Dec"
            override fun stopsAsSaved(pts: List<GeoPoint>) = pts.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, names[p] ?: "stop ${i + 1}") }
            override fun savedTourUuid(id: Long): String? = db.getTour(id)?.uuid
            override fun invalidateSplits() { edits.splitRequests.invalidate() }
            override fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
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
            override fun closeShownTrack() { shownNow = null }
            override fun resumeNavigation() { session.continueNavigation() }
        }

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
        val tours = object : ToursStore {
            override fun getTour(id: Long): Tour? = db.getTour(id)
            override fun loadSegments(id: Long): List<List<TrackPoint>> = db.loadSegments(id)
            override fun insertPlanned(name: String, row: PlannedRow): Long = saveStore.insertPlanned(name, row)
            override fun replacePlanned(id: Long, row: PlannedRow): Boolean = saveStore.replacePlanned(id, row)
            override fun rename(id: Long, name: String) = db.rename(id, name)
            override fun setFavourite(id: Long, favourite: Boolean): Boolean = db.setFavourite(id, favourite)
            override fun planPoints(id: Long) = db.getTour(id)?.waypoints
            override fun tourTimes(): Map<Long, TourTimes> = emptyMap()
            override fun listTours(): List<Tour> = db.listTours()
            override fun getTourPlan(id: Long) = db.getTourPlan(id)
        }
        val routes = RoutesState(routesStore, clock = { now })
        var draftCreated = 1_000L
        val recent = RecentPlans(routes, routesStore, object : RecentPlansHost {
            override fun updateDraft(id: Long, row: RecentPlans.DraftRow): Boolean =
                db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS, row.segments, row.waypoints,
                    row.pinned, difficulty = row.difficulty, days = row.days, clearDays = row.days == null)
            override fun insertDraft(row: RecentPlans.DraftRow): Long =
                db.insertTour(TourKind.PLANNED, row.name, row.activity, row.sac, row.segments, row.waypoints, distance = row.distanceM,
                    ascent = row.ascentM, descent = row.descentM, duration = row.durationS, createdMs = draftCreated++, draft = true)
            override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = Unit
            override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?): String? = null
            override fun tourChanged(id: Long) = Unit
            override fun purged(uuid: String) = Unit
            override fun syncChanged(why: String) = Unit
            override fun refreshTours() { refresh() }
            override fun problem(text: String) = Unit
            override var trimmed = false
        }, scope, Dispatchers.Unconfined)
        fun refresh() { routes.show(routes.load()) }

        init {
            planRoute = PlanRouteSlice(
                prefs = routePrefs,
                router = object : RouterPort {
                    override fun create(): RoutingEngine = FakeRoutingEngine()
                    override val isRealRouter: Boolean get() = false
                    override fun fingerprint() = "fp1"
                    override val legsDir: File get() = File(dir, "legs")
                    override fun partVersion(part: Rd5Parts.Part) = "v1"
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
                    override val mode: AppMode get() = this@Phone.mode
                    override val touring: Boolean get() = this@Phone.touring
                    override fun recalc() { this@Phone.recalc.recalc() }
                    override fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
                    override fun refreshTours() = Unit
                    override fun clearShownNote() = Unit
                    override fun showWhole(points: List<GeoPoint>) = Unit
                },
                threads = RoutingThreads(routing = exec(routingEx), background = exec(bgEx), check = exec(ManualExecutor("check")), hold = exec(ManualExecutor("hold"))),
            )
            planRun = PlanRunSlice(planRoute.runCauses, object : PlanRunHost {
                override fun points() = plan.points.toList()
                override fun clearRoute() { routeNow = null; errorNow = null }
                override fun noCorridor() = Unit
                override fun loadDeferredMaps(before: List<GeoPoint>) = Unit
                override fun recalc() { this@Phone.recalc.recalc() }
                override fun cancelRun(why: NotRouted) { planEdit.cancelRun(why) }
            })
            planEdit = PlanEditSlice(plan, planRun, planRoute.runCauses, object : PlanEditHost {
                override fun cancelHoldMeasure(why: String) = Unit
                override fun stopFollowingWhenMapTurns() = Unit
                override fun closePointMenu(why: String) = Unit
                override fun clearFirstPointMenu() = Unit
                override fun clearHoldAddMenu() = Unit
                override fun clearHighlight() = Unit
                override fun removePin(why: String) = Unit
                override fun menuAction(what: String): Int? = null
                override fun setRoutingSpot(spot: GeoPoint?) = Unit
                override fun loadMapsForNewPoints(before: List<GeoPoint>) = Unit
                override fun keepAsDraft(why: String) = save.keepAsDraft(why)
                override fun routeLine(): List<GeoPoint>? = routeNow?.points
                override fun recalc() = editsHost.replan()
                override fun restoreActivity(c: PlanStatus.Cause.ActivityChange) = Unit
                override fun planChanged() = Unit
                override fun myPosition(): GeoPoint? = here
                override fun touring(): Boolean = this@Phone.touring
                override fun following(): Boolean = follow.followLine != null
                override fun followIsTrack(): Boolean = follow.followIsTrack
                override fun followsLine(line: List<GeoPoint>): Boolean = follow.followLine == line
                override fun followFromPlan(): Boolean = follow.followFromPlan
                override fun splitOf(before: List<GeoPoint>, after: List<GeoPoint>) = edits.splitOf(before, after)
                override fun sayNoDestination() { if (touring) client.say(RecordingWire.SAY_NO_DESTINATION) }
                override fun oneLeftGoesFromHere(before: List<GeoPoint>, mayEmpty: Boolean) = edits.oneLeftGoesFromHere(before, mayEmpty)
                override fun endGuidanceIfPlanEmpty() = edits.endGuidanceIfPlanEmpty()
                override fun clearFollow() = follow.clearFollow()
                override fun guidanceEndedByEmptyPlan() { follow.guidanceEndedByEmptyPlan = true }
                override fun stopName(p: GeoPoint): String? = names[p]
                override suspend fun pointNames(): PointNames = PointNames { null }
                override var searchMark: Place? = null
            }, scope, io = main)
            follow = TourFollow(plan, planRoute, client, files, followPrefs, rows, followHost, scope, held(pcEx))
            edits = TourEdits(plan, planEdit, planRoute, follow, client, Position { here }, history, editsHost, Say(::say), scope,
                planRoute.threads.routing)
            map = MapViewSlice(board, object : Camera {
                override fun fit(points: List<GeoPoint>) = Unit
                override fun centerOn(point: GeoPoint, zoom: Double) = Unit
                override fun panTo(point: GeoPoint) = Unit
            }, Position { here }, object : MapViewHost {
                override val mode: AppMode get() = this@Phone.mode
                override val activity: Activity get() = planRoute.activity
                override val headingUp: Boolean get() = false
                override fun setHeadingUp(on: Boolean) = Unit
                override var navStartZoom: Double?
                    get() = session.navStartZoom
                    set(v) { session.navStartZoom = v }
                override val routePoints: List<GeoPoint>? get() = routeNow?.points
                override val waypoints: List<GeoPoint> get() = plan.points.toList()
                override val shown: ShownTrack? get() = shownNow
                override val followLine: List<GeoPoint>? get() = follow.followLine
                override val navOriginal: List<GeoPoint>? get() = null
                override val touring: Boolean get() = this@Phone.touring
                override val keepCameraUntilMs: Long get() = 0L
                override fun highlight(at: GeoPoint?) = Unit
                override fun closeSpots() = Unit
                override fun spotLine(piece: List<GeoPoint>) = Unit
                override fun appReturned(inPlan: Boolean) = Unit
                override fun appLeft() = Unit
            }, scope, uptimeMs = { main.now }, elapsedMs = { main.now })
            links = PlanLinkFlow(object : PlanLinkHost {
                override fun backToMap() = Unit
                override fun sayError(text: String, place: NoticePlace) = Unit
                override fun receivePairing(secret: ByteArray, via: String) = Unit
                override fun openSyncSettings() = Unit
                override suspend fun startModeKnown() = Unit
                override fun navigating(): Boolean = mode == AppMode.NAVIGATE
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
                say = Say(::say), host = recalcHost,
                scope = scope, routingDispatcher = planRoute.threads.routing, io = ioD, main = main, default = defaultD,
                elapsedMs = { elapsed }, routerFree = { true },
            )
            save = SaveSlice(plan, routes, recent, saveStore, object : SaveHost {
                override val route: PlannedRoute? get() = routeNow
                override val routedFor: List<GeoPoint>? get() = routedFor()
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
                override fun saved(name: String?, id: Long, points: List<GeoPoint>?) { follow.setSaved(name, id, points) }
                override fun shownRenamed(id: Long, name: String) = Unit
                override fun say(text: String, kind: NoticeKind, place: NoticePlace) = this@RecordingRandomStepsFlowTest.say(text, kind, place)
            }, scope, ioD)
            end = TourEndSlice(ctl, routes, client, tours, rows, object : TourEndHost {
                override val activity: Activity get() = planRoute.activity
                override fun activityOrNull(name: String?): Activity? = Activity.entries.firstOrNull { it.name == name }
                override fun tourTimes(t: Tour): TourTimes? = TourTimes(movingS = t.durationS, breakS = 0.0)
                override fun nameRecordedTour(t: Tour) = Unit
                override fun refreshTours() { refresh() }
                override fun clearFollow() = follow.clearFollow()
                override fun enterMode(m: AppMode) = session.enter(m)
                override fun endGuidanceFlag() { follow.guidanceEndedByEmptyPlan = false }
                override fun kickThumbs() = Unit
                override fun demoEndedWithTour() = Unit
                override fun tourChanged(id: Long) = Unit
                override fun clearInterruptedNote() = Unit
                override val planPoints: Int get() = plan.points.size
                override val planPointList get() = plan.points.toList()
                override fun clearPlan(keepDraft: Boolean) = if (keepDraft) planEdit.clearPlan() else planEdit.clearPlanKeptByTour()
                override var routeBackAsk: Boolean
                    get() = planEdit.routeBackAsk
                    set(v) { planEdit.routeBackAsk = v }
                override var planSize: com.onpath.app.ui.PlanSize
                    get() = planEdit.planSize
                    set(v) { planEdit.planSize = v }
                override val shownTourId: Long? get() = shownNow?.tourId
                override fun reopenShownTour(t: Tour) = Unit
            }, Say(::say), scope, ioD, main)
            session = TourSession(plan, planEdit, planRun, planRoute, save, map, ctl, follow, client, rows, tours, history, object : TourSessionHost {
                override val errorCard: String? get() = board.errorCard
                override val route: PlannedRoute? get() = routeNow
                override val routedFor: List<GeoPoint>? get() = routedFor()
                override var shown: ShownTrack?
                    get() = shownNow
                    set(v) { shownNow = v }
                override val headingUp: Boolean get() = false
                override val hasGpsFix: Boolean get() = here != null
                override fun clearHints() = Unit
                override fun closeMenusForNavigate() = Unit
                override fun secureTourCorridor(line: List<GeoPoint>, last: GeoPoint?, activity: Activity) = Unit
            }, Say(::say), scope, ioD, main)
            session.clock = { now }
            client.onSend = { cmd -> pending += cmd }
            // the view model's start-up order: the follow's collector, recalc, the session's start-up work, the end's collector
            follow.start()
            refresh()
            recalc.recalc()
            session.start()
            end.start()
        }

        fun close() { scope.cancel(); planRoute.close() }

        val quiet: Boolean get() = !planRun.routing && routingEx.size + defaultEx.size + ioEx.size + pcEx.size == 0
    }

    private fun say(text: String, kind: NoticeKind, place: NoticePlace) { phone?.board?.say(text, kind, place) }

    // ======================================================================================================================
    // time, the service's ticks, settling
    // ======================================================================================================================

    /** Time passes: the phone's clocks and the service's; the service ticks (stats every 10 s, GPS lost, the watchdog). */
    private fun passTime(ms: Long) {
        var left = ms
        while (left > 0) {
            val d = minOf(left, 10_000L)
            now += d; phone!!.advance(d); left -= d
            service?.rec?.tick()
        }
    }

    /** Runs everything that waits (the service's turns, io, the plan copy, the routing when [routing]) until nothing moves. */
    private fun settle(routing: Boolean) {
        var idle = 0; var n = 0
        while (idle < 3) {
            val p = phone!!
            val w = intArrayOf(serviceTurn(), p.pcEx.runAll(), p.ioEx.runAll(), p.defaultEx.runAll(), p.bgEx.runAll(),
                if (routing) p.routingEx.runAll() else 0)
            // the default thread's work alone is no progress: a wait sign's ticker runs there as long as a route is calculated
            if (w.sum() - w[3] == 0) { idle++; passTime(200) } else idle = 0
            check(++n < 2_000) { "never settled: service/planCopy/io/default/bg/routing ran ${w.toList()} in the last round" }
        }
    }

    // ======================================================================================================================
    // the GPS
    // ======================================================================================================================

    private fun at(i: Int) = walkLine[i.coerceIn(0, walkLine.lastIndex)]
    private fun offset(p: GeoPoint, northM: Double, eastM: Double) =
        GeoPoint(p.lat + northM / 111_320.0, p.lon + eastM / (111_320.0 * Math.cos(Math.toRadians(p.lat))))

    /** A fix at [p] ([accuracyM]) and 5 s of the tour around it. */
    private fun fix(p: GeoPoint, accuracyM: Float = 5f, seconds: Int = 5) {
        passTime(seconds * 1000L)
        if (accuracyM <= 20f) here = p
        service?.rec?.fix(p, accuracyM)
        serviceTurn()
    }

    // ======================================================================================================================
    // one day
    // ======================================================================================================================

    private val done = ArrayList<Step>()
    private var seedNow = 0L
    /** Tours the user put into the recycle bin (Löschen) or that went there as a short recording. */
    private val binAllowed = HashSet<Long>()
    /** Tours whose points the user's ride choice cut (Save only until …, Split): their points start again from there. */
    private val cutByRides = HashSet<Long>()
    private val lastPoints = HashMap<Long, List<Triple<Double, Double, Long>>>()
    private var lastGeplant: Map<Long, String> = emptyMap()
    private var errorsBefore = 0

    /** A seeded day: [n] steps drawn from what the moment offers, each checked. */
    fun randomDay(seed: Long, n: Int) {
        val rnd = Random(seed)
        begin(seed)
        repeat(n) { run(draw(rnd)) }
        finish()
    }

    /** The day [steps] replays (a red case cut to its shortest list). */
    fun day(seed: Long, vararg steps: Step) {
        begin(seed)
        steps.forEach { run(it) }
        finish()
    }

    /** A new day: a new database and folder, nothing remembered from the day before, the plan of five points on the map. */
    private fun begin(seed: Long) {
        runCatching { phone?.close() }
        phone = null; service = null; pending.clear(); toursStarted.clear(); done.clear(); binAllowed.clear(); cutByRides.clear()
        lastPoints.clear(); lastGeplant = emptyMap()
        db.close(); db = JdbcTours()
        dir = File(tmp.root, "day-$seed-${System.nanoTime()}").also { it.mkdirs() }
        now = 1_793_000_000_000L; walkAt = 0; here = null
        planStore.points = five; planStore.pinned = emptySet(); planStore.savedName = null; planStore.savedId = -1L; planStore.savedPoints = null
        routePrefs.activity = act; routePrefs.sac = level; followPrefs.followIsTrack = false
        Problems.clear(); errorsBefore = 0
        seedNow = seed
        phone = Phone()
        settle(routing = true)
        verify("the start", Op.ROUTE)
    }

    /** At the end of a day: everything runs out (routing too), checked once more. */
    private fun finish() {
        guard("the day settles", Op.ROUTE) { settle(routing = true) }
        val recorded = (db.listTours() + db.listDeleted()).filter { it.kind == TourKind.RECORDED }
        println("day $seedNow: ${done.size} steps ${done.groupingBy { it.op }.eachCount()}; tours ${recorded.size} " +
            "(${recorded.count { it.state == "done" }} done, ${db.listDeleted().count { it.kind == TourKind.RECORDED }} in the bin), " +
            "points ${recorded.sumOf { pts(it.id).size }}, plan copies ${recorded.count { db.getTourPlan(it.id) != null }}, " +
            "Geplant ${lastGeplant.size}")
    }

    private fun draw(rnd: Random): Step {
        val p = phone!!
        val touring = service?.rec?.running == true
        val box = p.ctl.unfinished != null || p.ctl.unfinishedRides != null || p.ctl.endAsk != null || p.ctl.arrivalAsk ||
            p.ctl.shortBinned != null || p.ctl.finishedTour != null || p.session.startBox != null || p.session.straightAsk
        val w = LinkedHashMap<Op, Int>()
        if (!touring) { w[Op.LOS_GEHTS] = 6; w[Op.RECORD_ONLY] = 2; w[Op.NEW_PLAN] = 2 }
        else {
            w[Op.FIXES] = 12; w[Op.BAD_FIX] = 2; w[Op.JUMP] = 2; w[Op.GAP] = 2; w[Op.STAND] = 2; w[Op.PAUSE] = 2; w[Op.RESUME] = 2
            w[Op.TO_PLAN] = 2; w[Op.CONTINUE] = 2; w[Op.SAVER] = 1; w[Op.END] = 3; w[Op.LOS_GEHTS] = 1
        }
        w[Op.ROUTE] = 2; w[Op.EDIT] = 4; w[Op.UNDO] = 1; w[Op.SAVE] = 1; w[Op.BACKGROUND] = 2; w[Op.RESTORE_APP] = 1; w[Op.KILL] = 1
        w[Op.ANSWER] = if (box) 8 else 1
        var k = rnd.nextInt(w.values.sum())
        val op = w.entries.first { (_, n) -> (k < n).also { if (!it) k -= n } }.key
        return Step(op, rnd.nextInt(1000), rnd.nextInt(1000))
    }

    private fun run(s: Step) {
        done += s
        guard("step ${done.size} ${s.op}", s.op) {
            act(s)
            settle(routing = s.b % 3 != 0 || s.op == Op.ROUTE) // a third of the steps leave a route calculating
        }
    }

    private fun guard(where: String, op: Op, block: () -> Unit) {
        try {
            block()
        } catch (e: AssertionError) {
            throw e
        } catch (e: Throwable) {
            fail("$where: an exception escaped: $e\n${e.stackTrace.take(12).joinToString("\n") { "    at $it" }}")
        }
        verify(where, op)
    }

    // ---------------- what a step does ----------------

    private fun act(s: Step) {
        val p = phone!!
        val (a, b) = s.a to s.b
        when (s.op) {
            Op.LOS_GEHTS -> { p.session.startNavigation(); confirmStart(a) }
            Op.RECORD_ONLY -> p.session.startNavigation(recordOnly = true)
            Op.NEW_PLAN -> {
                val pts = candidates.shuffled(Random(a.toLong())).take(2 + b % 4)
                p.planEdit.clearPlan(); p.planEdit.set(pts)
            }
            Op.ROUTE -> passTime(1000)
            Op.FIXES -> repeat(1 + a % 8) { walkAt += 1; fix(at(walkAt), accuracyM = 3f + (b % 10)) }
            Op.BAD_FIX -> fix(offset(at(walkAt), (a % 200) - 100.0, (b % 200) - 100.0), accuracyM = 60f + a % 250)
            Op.JUMP -> { fix(offset(at(walkAt), 2_000.0 + a, 1_500.0 + b), seconds = 1); walkAt += 1; fix(at(walkAt)) }
            Op.GAP -> {
                val ms = listOf(40_000L, 180_000L, 600_000L, 1_800_000L)[a % 4]
                passTime(ms); walkAt += (ms / 7_000).toInt().coerceAtMost(400)
                if (b % 2 == 0) fix(at(walkAt))
            }
            Op.STAND -> repeat(2 + a % 6) { i -> fix(offset(at(walkAt), (i % 3) * 1.0, ((b + i) % 3) * 1.0)) }
            Op.PAUSE -> p.end.pauseRecording(true)
            Op.RESUME -> p.end.pauseRecording(false)
            Op.EDIT -> edit(a, b)
            Op.UNDO -> if (a % 3 == 0) p.planEdit.redoStep() else p.planEdit.undoStep()
            Op.TO_PLAN -> p.session.switchToPlan()
            Op.CONTINUE -> { p.session.continueNavigation(); if (p.session.straightAsk && a % 2 == 0) p.session.straightConfirmed() }
            Op.SAVE -> { p.save.request(); settle(routing = false); if (p.save.ask != null) { if (a % 5 == 0) p.save.cancel() else p.save.confirm("") } }
            Op.BACKGROUND -> {
                p.map.onLeaveApp()
                val ms = listOf(5_000L, 120_000L, 1_200_000L)[a % 3]
                if (b % 2 == 0 && service?.rec?.running == true) {
                    var t = 0L
                    while (t < ms) { walkAt += 1; fix(at(walkAt)); t += 5_000 }
                } else passTime(ms)
                p.map.onReturnToApp()
            }
            Op.RESTORE_APP -> newPhone()
            Op.KILL -> kill(a)
            Op.SAVER -> {
                service?.rec?.batterySaverChanged(true, LocationSaverMode.GPS_OFF_SCREEN_OFF)
                passTime(listOf(30_000L, 300_000L, 900_000L)[a % 3]); walkAt += 20 + a % 50
                service?.rec?.batterySaverChanged(false, LocationSaverMode.GPS_OFF_SCREEN_OFF)
                if (b % 2 == 0) fix(at(walkAt))
            }
            Op.END -> if (p.touring) { p.end.askEndTour(); settle(routing = false); answerEnd(b) }
            Op.ANSWER -> answer(a, b)
        }
    }

    private fun confirmStart(a: Int) {
        val p = phone!!
        settle(routing = false)
        if (p.session.startBox != null && a % 4 != 0) p.session.startConfirmed()
        else if (p.session.straightAsk && a % 4 != 0) p.session.straightConfirmed()
    }

    private fun edit(a: Int, b: Int) {
        val p = phone!!
        // the map is edited in Plan: during a tour the user slides to Plan first
        if (p.touring && p.mode == AppMode.NAVIGATE) p.session.switchToPlan()
        val pts = p.plan.points.toList()
        if (pts.size < 2) { p.planEdit.set(candidates.shuffled(Random(a.toLong())).take(2 + b % 3)); return }
        when (a % 5) {
            0 -> p.planEdit.deletePointFromList(b % pts.size)
            1 -> p.planEdit.movePointInList(b % pts.size, (b / 7) % pts.size)
            2 -> if (p.planEdit.canReverse()) p.planEdit.reverseRoute() else p.planEdit.deletePointFromList(b % pts.size)
            3 -> p.planEdit.makeDestination(b % pts.size)
            else -> {
                val q = extra[b % extra.size]
                if (q !in pts) p.planEdit.change { add(1 + b % (size - 1).coerceAtLeast(1), q) }
            }
        }
    }

    /** The end sheet: Save, Löschen or Abbrechen; the ride summary: one of its choices (or Löschen). */
    private fun answerEnd(b: Int) {
        val p = phone!!
        val id = p.client.state.value?.tourId
        when (val ask = p.ctl.endAsk) {
            EndAsk.Plain -> when (b % 4) {
                0 -> { id?.let { binAllowed += it }; p.end.endTourAndDelete() }
                1 -> p.ctl.dismissEndAsk()
                else -> p.end.endTour()
            }
            is EndAsk.Rides -> {
                val choice = RideChoice.entries[b % RideChoice.entries.size]
                if (b % 7 == 0) { binAllowed += ask.tourId; p.end.endTourAndDelete() }
                else {
                    if (choice == RideChoice.UNTIL || choice == RideChoice.SPLIT) cutByRides += ask.tourId
                    p.end.endTourWith(ask, choice)
                }
            }
            null -> Unit
        }
    }

    /** Whatever box is open gets its answer (the first one the user sees). */
    private fun answer(a: Int, b: Int) {
        val p = phone!!
        val c = p.ctl
        when {
            c.unfinished != null -> {
                val t = c.unfinished!!
                when (a % 3) {
                    0 -> p.end.continueRecording(t)
                    1 -> p.end.askSaveUnfinished(t)
                    else -> { binAllowed += t.id; p.end.deleteUnfinished(t) }
                }
            }
            c.unfinishedRides != null -> {
                val (t, _) = c.unfinishedRides!!
                val choice = RideChoice.entries[b % RideChoice.entries.size]
                if (choice == RideChoice.UNTIL || choice == RideChoice.SPLIT) cutByRides += t.id
                p.end.saveUnfinished(t, choice)
            }
            c.endAsk != null -> answerEnd(b)
            c.arrivalAsk -> if (a % 2 == 0) p.end.keepRecordingAfterArrival() else { p.end.askEndTour(saveIfNoRides = true); settle(false); answerEnd(b) }
            c.shortBinned != null -> if (a % 2 == 0) p.end.undoShortRecording() else p.end.closeShortRecording()
            c.finishedTour != null -> c.closeFinished()
            p.session.startBox != null -> if (a % 3 == 0) p.session.startCancelled() else p.session.startConfirmed()
            p.session.straightAsk -> if (a % 3 == 0) p.session.startCancelled() else p.session.straightConfirmed()
            else -> passTime(1_000)
        }
    }

    /** The screen's state is built again (the activity / view model gone), the service alive: a new phone on the same everything. */
    private fun newPhone() {
        phone!!.close()
        pending.clear() // what the old client sent and the service has not read: a command is not lost on Android, but
        // the app never sends one at this moment in the flows here (each step settles first)
        phone = Phone()
    }

    /** The process dies – the service with it; [a]: the service comes back by itself before the app, during its wait, or never. */
    private fun kill(a: Int) {
        service?.rec?.kill()
        service = null
        pending.clear()
        phone!!.close()
        when (a % 3) {
            0 -> { service = Service().also { it.rec.restartSticky() }; phone = Phone() }
            1 -> { phone = Phone(); serviceTurn(); passTime(500); service = Service().also { it.rec.restartSticky() } }
            else -> phone = Phone()
        }
    }

    // ======================================================================================================================
    // the invariants
    // ======================================================================================================================

    private fun pts(id: Long) = db.loadSegments(id).flatten().map { Triple(it.lat, it.lon, it.timeMs ?: 0L) }

    private val truthCache = HashMap<List<GeoPoint>, PlannedRoute>()
    /** What the router gives for [points] (the same fake router as the phone's, nothing cut short). */
    private fun truth(points: List<GeoPoint>): PlannedRoute =
        truthCache.getOrPut(points) { Planner(FakeRoutingEngine(), RouteCancel()).plan(points, act, level) }

    private fun geplant(): Map<Long, String> = db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft }.associate { t ->
        t.id to "${t.name} ${t.waypoints.joinToString(",") { "%.5f/%.5f".format(it.lat, it.lon) }} ${t.distanceM.toInt()} m ↑${t.ascentM.toInt()}"
    }

    private fun verify(where: String, op: Op) {
        val p = phone!!
        // 1. no track lost
        val recorded = (db.listTours() + db.listDeleted()).filter { it.kind == TourKind.RECORDED }
        for (id in lastPoints.keys) if (db.getTour(id) == null) fail("$where: tour $id vanished from the database")
        for (t in recorded) {
            val stored = pts(t.id)
            val before = lastPoints[t.id]
            if (before != null && t.id !in cutByRides) {
                if (stored.size < before.size) fail("$where: tour ${t.id} lost points: ${before.size} → ${stored.size}")
                if (stored.subList(0, before.size) != before) fail("$where: tour ${t.id}'s points changed under it (first difference at " +
                    "${before.indices.first { before[it] != stored[it] }} of ${before.size})")
            }
            lastPoints[t.id] = stored
        }
        cutByRides.clear()
        service?.rec?.state?.value?.let { st ->
            val stored = pts(st.tourId).map { it.first to it.second }.toHashSet()
            val shown = st.track.flatten().map { it.lat to it.lon }
            val missing = shown.filter { it !in stored }
            if (missing.isNotEmpty()) fail("$where: tour ${st.tourId} shows ${missing.size} recorded point(s) the database does not have")
        }
        for (t in db.listDeleted()) if (t.kind == TourKind.RECORDED && t.id !in binAllowed) {
            val short = p.ctl.shortBinned?.id == t.id
            if (short) binAllowed += t.id else fail("$where: tour ${t.id} is in the recycle bin – nobody deleted it")
        }
        val rowsNotParts = recorded.filter { it.id in toursStarted }.map { it.id }.toSet()
        if (rowsNotParts != toursStarted) fail("$where: the tours the service started are not all rows: started $toursStarted, rows $rowsNotParts")
        val active = db.listTours().filter { it.kind == TourKind.RECORDED && it.state == "active" }
        if (active.size > 1) fail("$where: ${active.size} tours marked as recording at once: ${active.map { it.id }}")

        // 2. Geplant only by a save
        val g = geplant()
        if (g != lastGeplant) {
            val changed = lastGeplant.filter { (id, v) -> g[id] != v }
            val added = g.keys - lastGeplant.keys
            val ok = when (op) {
                Op.SAVE -> true
                Op.LOS_GEHTS, Op.ANSWER, Op.CONTINUE -> changed.isEmpty()
                else -> false
            }
            if (!ok) fail("$where: „Geplant“ changed without a save: changed ${changed.keys.map { "$it: ${lastGeplant[it]} → ${g[it]}" }}, added ${added.map { g[it] }}")
            lastGeplant = g
        }

        // 3. never another route's numbers
        for (t in db.listTours() + db.listDeleted()) {
            if (t.kind == TourKind.PLANNED && t.distanceM > 0 && t.waypoints.size >= 2) {
                val want = truth(t.waypoints.map { GeoPoint(it.lat, it.lon) })
                if (!close(want.distanceM, t.distanceM)) fail("$where: planned route ${t.id} \"${t.name}\" (draft=${t.draft}, ${t.waypoints.size} points) " +
                    "has ${t.distanceM.toInt()} m – its points are ${want.distanceM.toInt()} m")
            }
            if (t.kind == TourKind.RECORDED) db.getTourPlan(t.id)?.let { c ->
                if (c.distanceM > 0 && c.waypoints.size >= 2) {
                    val want = truth(c.waypoints.map { GeoPoint(it.lat, it.lon) })
                    if (!close(want.distanceM, c.distanceM)) fail("$where: tour ${t.id}'s plan copy (${c.waypoints.size} points) has ${c.distanceM.toInt()} m – " +
                        "its points are ${want.distanceM.toInt()} m")
                }
            }
        }
        val r = p.routeNow
        val pl = p.plan.points.toList()
        if (r != null && pl.size >= 2 && p.routedFor() == pl && r.legs.none { it.straight }) {
            val want = truth(pl)
            if (!close(want.distanceM, r.distanceM)) fail("$where: the sheet's route for the plan's ${pl.size} points has ${r.distanceM.toInt()} m – " +
                "they are ${want.distanceM.toInt()} m")
        }

        // 4. no error reported
        val errors = errors()
        if (errors.size > errorsBefore) fail("$where: an error was reported")
        errorsBefore = errors.size
    }

    private fun close(want: Double, got: Double) = Math.abs(want - got) <= want * 0.01 + 1.0

    private fun errors() = Problems.snapshot().filter { it.level >= Problems.Level.ERROR }

    private fun fail(what: String): Nothing {
        val errs = errors()
        val trace = Problems.events().take(30).reversed()
        throw AssertionError(buildString {
            append("seed $seedNow, ${done.size} steps: $what\n")
            append("replay: day(${seedNow}L, ${done.joinToString(", ")})\n")
            append("errors reported (${errs.size}):\n")
            errs.forEach { append("  [${it.area}] ${it.message}${it.detail?.lineSequence()?.firstOrNull()?.let { d -> " – $d" } ?: ""}\n") }
            append("last trace:\n")
            trace.forEach { append("  [${it.area}] ${it.message}\n") }
        })
    }
}
