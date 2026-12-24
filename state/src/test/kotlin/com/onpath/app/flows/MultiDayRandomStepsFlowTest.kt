package com.onpath.app.flows

import androidx.compose.runtime.snapshots.Snapshot
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellStore
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.data.AppSettings
import com.onpath.app.data.Geo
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
import com.onpath.app.plansync.RouteItems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.SharedPlan
import com.onpath.app.search.Place
import com.onpath.app.sync.PlanOverview
import com.onpath.app.sync.SyncItem
import com.onpath.app.testkit.FakeRecordingClient
import com.onpath.app.testkit.FakeRoutingEngine
import com.onpath.app.testkit.JdbcTourRows
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ManualExecutor
import com.onpath.app.testkit.MemoryMultiDayPrefs
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.VirtualDelayDispatcher
import com.onpath.app.testkit.held
import com.onpath.app.time.Pace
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
import com.onpath.app.ui.TourMapAreas
import com.onpath.app.ui.plan.MapDataPort
import com.onpath.app.ui.plan.MultiDayHost
import com.onpath.app.ui.plan.MultiDaySlice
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
import com.onpath.app.ui.routes.DraftRow
import com.onpath.app.ui.routes.DayPickRow
import com.onpath.app.ui.routes.DayPickSlice
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.RecentPlans
import com.onpath.app.ui.routes.RecentPlansHost
import com.onpath.app.ui.routes.RoutesHost
import com.onpath.app.ui.routes.RoutesSlice
import com.onpath.app.ui.routes.RoutesState
import com.onpath.app.ui.routes.RoutesStore
import com.onpath.app.ui.routes.SaveHost
import com.onpath.app.ui.routes.SaveSlice
import com.onpath.app.ui.routes.ToursStore
import com.onpath.app.ui.sync.PlanLinkFlow
import com.onpath.app.ui.sync.PlanLinkHost
import com.onpath.app.ui.sync.SyncedRoutingHost
import com.onpath.app.ui.sync.SyncedRoutingSlice
import com.onpath.app.ui.tour.FollowPrefs
import com.onpath.app.ui.tour.TourController
import com.onpath.app.ui.tour.TourEdits
import com.onpath.app.ui.tour.TourEditsHost
import com.onpath.app.ui.tour.TourFollow
import com.onpath.app.ui.tour.TourFollowHost
import com.onpath.app.ui.tour.TourRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sin
import kotlin.random.Random

/**
 * Multi-day trips as a seeded random „day“ of the user (the owner's goal 2026-12-05: a fault-free internal test version; the plan
 * edits have theirs in [EditPlanFlowTest], the recording in RecordingRandomStepsFlowTest). Multi-day tours are a core feature
 * (docs/design/multi-day-tours.md, MD-0 … MD-12). Each day draws user and system steps at random – a trip arrives from the
 * browser (with the planner's day numbers and overview line, or only its stops: then routed whole on the phone in the
 * background), My routes' day sheet opens and a day is ridden as the plan (through the trip's card or the sheet), the day's
 * points are edited (a point in between, moved, deleted, reversed, a new destination – its start or goal moved: MD-4), the
 * activity or the T level changes (MD-12), Save (over the whole trip – MD-3 – or as its own tour, or cancelled), the pace
 * changes, routing data arrives (no data at the start of some days: the plan and the trips are routed again for the same
 * points), Neu planen, Undo / Redo, time passes, the app restarts (the followed day kept in the prefs) – and after EVERY step
 * checks:
 * 1. no trip is lost or doubled: every trip that arrived stays in the list, once (one row per uuid), with its number of days and
 *    its days in the day sheet; a day's unsaved change goes under Zuletzt as the day – never with the trip's days (MD-1); a Save
 *    writes only the route the plan is linked to – a trip only while one of its days is the plan and still belongs to it
 *    (MD-3); a day that left its trip is saved as a tour of its own beside it, without days (MD-4);
 * 2. „Geplant“ (saved, non-draft planned routes) changes only by a Save, by a trip arriving (added) and by the background
 *    routing of a trip waiting to be routed (its line and numbers only – the browser's „two states“: numbers or being routed);
 * 3. never the numbers of another route or another day: the plan sheet's numbers (when nothing calculates any more) are those
 *    of the plan's points, or – while the opened day's stand-in shows – exactly that day's numbers of the day sheet (or none),
 *    never 0 km; every day the day sheet shows with numbers has more than 0 km; the trip's total in My routes is the sum of its
 *    days; a saved trip's numbers belong to its line and its line runs through its points; every other planned route with
 *    numbers has those of its points;
 * 4. no crash: no exception escapes a step, nothing is reported at ERROR.
 *
 * Real slices, wired as the view model wires them: [MultiDaySlice], [DayPickSlice] / [RoutesSlice] (the day sheet and My routes'
 * openTour with its stand-in), [SyncedRoutingSlice] (a trip routed whole in the background), [PlanDocument], [PlanRouteSlice] /
 * [PlanRunSlice] / [PlanEditSlice] / [PlanRecalcSlice] (the plan really routed by [FakeRoutingEngine] on a held routing thread – a
 * third of the steps leave a route calculating), [TourFollow] / [TourEdits] (no tour runs), [SaveSlice] / [RoutesState] /
 * [RecentPlans] over the real tables ([JdbcTours]), [MapCells] on a temp folder. A trip arrives as the browser's sync item through
 * the pass's own reading ([RouteItems.planContent]) and is stored as the pass stores it. Threads: main inline on a virtual clock,
 * io / default / background routing / routing held and stepped; Compose state on the global snapshot, its observers told at
 * every settle (the multi-day write-back is a `snapshotFlow`).
 *
 * Not driven: a recording of a day (RecordingRandomStepsFlowTest drives the tour; MultiDaySliceTest pins a day's edits during a
 * tour), the same trip arriving again with changes (CorePlanSyncTest), the map areas' download (MultiDaySliceTest), the screens.
 *
 * The gate runs a fixed list of seeds ([gateSeeds]). The long run only with `ONPATH_RANDOM_LONG=true`:
 * `ONPATH_RANDOM_LONG=true tools/dev/gradle_slot.sh -- ./gradlew :state:test -Ponpath.coreTests=explicit --tests 'com.onpath.app.flows.MultiDayRandomStepsFlowTest'`
 * (`ONPATH_RANDOM_SEEDS=1-500` / `ONPATH_RANDOM_STEPS=80`). A failure prints the seed and the steps; a step list replays with
 * [day]. A real bug found is cut to its shortest step list as a test of its own, named `red_…`, and left red until the production
 * code is fixed (the invariant is never loosened for it).
 */
class MultiDayRandomStepsFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    // ======================================================================================================================
    // the steps
    // ======================================================================================================================

    enum class Op { ARRIVE, OPEN_DAY, EDIT, ENDS, ACTIVITY, SAVE, PACE, DATA, NEW_PLAN, UNDO, ROUTE, RESTART }

    /** One step; [a] and [b] choose its details (taken modulo what the moment offers), so a list of steps replays as it is. */
    data class Step(val op: Op, val a: Int = 0, val b: Int = 0) {
        override fun toString() = "Step(Op.$op, $a, $b)"
    }

    private val gateSeeds = 1..3
    private val gateSteps = 40

    @Test fun aSeededDayWithMultiDayTripsKeepsEveryTripGeplantAndTheDaysNumbers() {
        for (seed in gateSeeds) randomDay(seed.toLong(), gateSteps)
    }

    /**
     * Was RED (fixed 2026-12-06, fix/multiday-moved-start-keeps-night: a border moved within DayFollow.BORDER_KEEP_M keeps its
     * night). A real bug (found by the long run, seeds 17, 22, 39 of 100; cut to its shortest list). Invariant 1
     * (a trip keeps its day borders) and 3 (the other days' numbers): trip „Drei Tage“ (4 stops, 3 days, a night at stops 2 and 3)
     * arrives without the planner's numbers and is routed on the phone; day 3 is ridden as the plan (stop 3 → stop 4). The user moves
     * the day's start ~100 m (deletes it in the Points list, takes a place „Als Start“) – within DayPick.SAME_END_M, so the day
     * still belongs to its trip (MD-5) – and saves: MD-3 writes the day over the trip. The trip now has ONE night for its 3 days:
     * the night at stop 3 is gone, so the day sheet splits days 2 and 3 anew (15,523 / 14,876 m → 15,213 / 15,204 m – day 2's end
     * no longer at its overnight place). On a trip with the planner's numbers (seed 17) the lost night changes the day keys of
     * the days beside it: no day keeps its numbers, the trip loses all of the planner's numbers and is routed whole.
     * Cause (reading): DayFollow.writeBack (core/src/main/kotlin/com/onpath/app/domain/plan/DayFollow.kt:143-149) takes the
     * nights of the day's range only by value – `nightOf(p)` = MultiDayFlow.marks[p] (state/.../ui/MultiDayFlow.kt:138); the
     * border point that moved more than SNAP_KEEP_M (5 m, DayFollow.kt:132-133) has no mark, so the night at that border is
     * dropped (PlanDays.clean), although MultiDayFlow.DayContext.endsKept (200 m) still treats it as the day's start.
     */
    @Test fun aDaysStartMovedWithin200mAndSavedKeepsTheTripsNightThere() =
        day(22L, Step(Op.OPEN_DAY, 1, 2), Step(Op.ENDS, 0, 1), Step(Op.SAVE, 2, 1))

    /**
     * Was RED (long run 2026-12-06 after the fix above, seeds 71, 114, 140, 144, 150): the day's goal moved ~100 m keeps the
     * trip's night – but the plan's marks go by value and the moved point had none, so the next edit (a point put in on the
     * way) wrote the day back without it and Save stored the trip with one night for three days. The moved point now carries
     * the mark.
     */
    @Test fun aDaysGoalMovedThenEditedKeepsTheTripsNightThere() = day(150L, Step(Op.OPEN_DAY, 983, 654), Step(Op.ENDS, 181, 109), Step(Op.EDIT, 334, 808), Step(Op.EDIT, 35, 352), Step(Op.SAVE, 183, 799))

    /**
     * Seed 271 of the long run 2026-12-06, cut to 8 steps (green, the check made exact – captain 2026-12-06): a browser trip with the
     * planner's numbers; day 2's start moved ~100 m and saved over the trip (days 1 and 2 lose the planner's numbers – they are
     * no longer for their points); day 3 edited and saved, the trip is routed whole on the phone: day 1 gets numbers – those of
     * exactly its points (19,866 m = the router's answer for its stops), which the check now allows.
     */
    @Test fun aDayWithoutNumbersGetsOnlyItsOwnPointsNumbersAfterASaveOverAnotherDay() =
        day(271L, Step(Op.ARRIVE, 700, 687), Step(Op.ARRIVE, 905, 900), Step(Op.OPEN_DAY, 890, 406), Step(Op.ENDS, 692, 3), Step(Op.SAVE, 458, 261),
            Step(Op.OPEN_DAY, 851, 470), Step(Op.EDIT, 734, 529), Step(Op.SAVE, 697, 611))

    /**
     * Was RED (fixed 2026-12-06: the plan emptied has no link) – donald's smoke on fb13da244 (2026-12-06): plan A (start S, goal X) saved; „Neu planen“; plan B with the same start S
     * and another goal Y, saved under a new name. A must stay as it was (name, points, line, numbers), B a second route. Then
     * B overwrote A: RouteRules.linkedToSaved – one shared point keeps the link to the saved route (since 2026-10-23).
     * The same with every point deleted in the Points list instead.
     */
    @Test fun aNewPlanWithTheSameStartIsSavedAsANewRouteAfterThePlanWasEmptied() {
        newPlan(sS, sY) { it.planEdit.clearPlan() }
        newPlan(sS, sY) { p -> while (p.plan.points.isNotEmpty()) { p.planEdit.deletePointFromList(p.plan.points.lastIndex); settle(routing = true) } }
    }

    /**
     * Captain 2026-12-24: a saved plan is open and a new one begins at a place too far to route – the menu's „Als Start“ or the
     * window's „Von hier starten“: Save stores a tour of its own, the saved one stays as it was – also when the new plan
     * comes back over the saved start (was RED: it overwrote the saved plan). ↶ of that step is the saved plan again.
     */
    @Test fun aNewPlanFarAwayIsSavedAsANewRouteAndUndoIsTheSavedOneAgain() {
        val far = GeoPoint(48.10, 11.50) // ~320 km from S
        val menu = { p: Phone -> p.planEdit.startNew(far) }
        val window = { p: Phone ->
            p.weighsLegs = true
            p.planEdit.change { add(far) }; settle(routing = true)
            assertEquals("the window for the point too far away", far, p.planEdit.farNewPoint(p.planRun.routeRun.longAskLeg))
            p.planEdit.startAtFarPoint(far)
            p.weighsLegs = false
        }
        for (start in listOf(menu, window)) {
            newPlan(GeoPoint(48.15, 11.55), start = start)
            newPlan(sS, sY, start = start)
            val (p, a) = savedPlanA()
            start(p); settle(routing = true)
            assertEquals(listOf(far), p.plan.points.toList())
            assertEquals("a new plan has no saved name", null, p.plan.savedName)
            p.planEdit.undoStep(); settle(routing = true)
            assertEquals("Undo: plan A, its name and link", listOf(sS, sX), p.plan.points.toList())
            assertEquals("Plan A", p.plan.savedName); assertEquals(a.id, p.plan.savedId)
            p.planEdit.redoStep(); settle(routing = true)
            p.planEdit.change { add(sS) }; settle(routing = true)
            assertEquals("Redo: the new plan again, never A", -1L, p.plan.savedId)
        }
    }

    /**
     * Was RED (fixed 2026-12-06: an Undo that empties the plan cuts the link too) – the long run on main 27808810a (seed 399 of 500, cut to 5 steps): a plan saved („Mein Tag 3“), Undo back to no point,
     * a new plan with the same start saved – it overwrites „Mein Tag 3“. Undo to an empty plan empties it as „Neu planen“ does:
     * a new plan after it is a new route (Redo of that Undo brings the link back).
     */
    @Test fun aNewPlanAfterUndoToNoPointIsSavedAsANewRoute() =
        day(399L, Step(Op.EDIT, 535, 789), Step(Op.SAVE, 247, 205), Step(Op.UNDO, 509, 518), Step(Op.EDIT, 199, 156), Step(Op.SAVE, 69, 678))

    /** Stays: a saved plan opened, changed and saved is overwritten as ever (Geplant changes only by the Save). */
    @Test fun aSavedPlanChangedAndSavedIsStillOverwritten() {
        val (p, a) = savedPlanA()
        p.planEdit.change { add(1, GeoPoint(50.43, 8.97)) }; settle(routing = true)
        assertEquals("Geplant changes only by a Save", geplantRow(a), geplantRow(a))
        saveAs(p, null)
        val now = db.getTour(a.id)!!
        assertEquals("Plan A", now.name)
        assertEquals(3, now.waypoints.size)
        assertEquals("no second route", 1, db.listTours().count { it.kind == TourKind.PLANNED && !it.draft && it.days == null })
    }

    /** Stays: „Neu planen“, then Undo – the plan is the saved route again (its name), Save overwrites it, no second route. */
    @Test fun undoOfNeuPlanenBringsTheSavedRouteBack() {
        val (p, a) = savedPlanA()
        p.planEdit.clearPlan(); settle(routing = true)
        assertEquals(null, p.plan.savedName)
        p.planEdit.undoStep(); settle(routing = true)
        assertEquals("Plan A", p.plan.savedName)
        assertEquals(a.id, p.plan.savedId)
    }

    private val sS = GeoPoint(50.40, 8.90)
    private val sX = GeoPoint(50.45, 8.95)
    private val sY = GeoPoint(50.36, 8.84)

    private fun geplantRow(t: Tour) = geplant()[t.id]

    /** Saves the plan: the name dialog answered with [name] (null = take what it offers); a Save without a dialog just saves. */
    private fun saveAs(p: Phone, name: String?) {
        p.save.request(); settle(routing = false)
        p.save.ask?.let { ask -> p.save.confirm(name ?: ask.name) }
        settle(routing = true)
    }

    private fun savedPlanA(): Pair<Phone, Tour> {
        begin(1L)
        val p = phone!!
        p.planEdit.clearPlan(); settle(routing = true)
        p.planEdit.change { add(sS) }; settle(routing = true)
        p.planEdit.change { add(sX) }; settle(routing = true)
        saveAs(p, "Plan A")
        val a = db.listTours().single { it.name == "Plan A" }
        return p to a
    }

    /** Plan A saved, a new plan begun by [start], [then] added, saved as „Plan B“: A as it was, B a second route. */
    private fun newPlan(vararg then: GeoPoint, start: (Phone) -> Unit) {
        val (p, a) = savedPlanA()
        val before = geplantRow(a)
        val aLine = line(a.id)
        start(p); settle(routing = true)
        val points = p.plan.points.toList() + then
        for (q in then) { p.planEdit.change { add(q) }; settle(routing = true) }
        saveAs(p, "Plan B")
        val now = db.getTour(a.id) ?: fail("plan A is gone from the database (deleted: ${db.listDeleted().any { it.id == a.id }})")
        assertEquals("plan A unchanged (name, points, numbers)", before, geplantRow(now))
        assertEquals("plan A's line unchanged", aLine, line(a.id))
        val b = db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft && it.name == "Plan B" }
        assertEquals("plan B a second route: ${geplant().values}", 1, b.size)
        assertEquals(points, b.single().waypoints.map { GeoPoint(it.lat, it.lon) })
    }

    /** The long run, off in the gate (see the class comment). */
    @Test fun manySeededDaysWithMultiDayTrips() {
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
        println("MultiDayRandomSteps long run: ${seeds.count()} seeds × $steps steps in ${"%.1f".format(s)} s, ${failed.size} failed")
        failed.forEach { println("  $it") }
        if (failed.isNotEmpty()) throw AssertionError("${failed.size} of ${seeds.count()} days failed:\n" + failed.joinToString("\n"))
    }

    // ======================================================================================================================
    // the world
    // ======================================================================================================================

    private var dir: File = File(".")
    private var db = JdbcTours()

    @After fun close() {
        runCatching { phone?.close() }
        db.close()
    }

    /**
     * Two trips the browser can send (made-up places in Hesse): [A] four stops ~15 km apart, 3 days, a night at each inner stop;
     * [B] three stops, 3 days: a night at the middle stop and one open day end (grey, the planner's) on the second leg.
     */
    private class Template(val name: String, val stops: List<GeoPoint>, val days: Int, val nights: Map<Int, NightMark>, val ends: List<OpenEnd>?)
    private val A = Template("Drei Tage Wetterau", listOf(GeoPoint(50.30, 8.70), GeoPoint(50.42, 8.80), GeoPoint(50.55, 8.88), GeoPoint(50.66, 9.00)),
        3, mapOf(1 to NightMark.OVERNIGHT, 2 to NightMark.OVERNIGHT), null)
    private val B = Template("Vogelsberg Runde", listOf(GeoPoint(50.30, 9.10), GeoPoint(50.45, 9.25), GeoPoint(50.60, 9.30)),
        3, mapOf(1 to NightMark.OVERNIGHT), listOf(OpenEnd(1, 50.525, 9.275)))
    private val templates = listOf(A, B)
    /** Points beside the trips' ways (edits, Neu planen). */
    private val extra = listOf(GeoPoint(50.36, 8.74), GeoPoint(50.48, 8.86), GeoPoint(50.60, 8.95), GeoPoint(50.37, 9.19),
        GeoPoint(50.52, 9.24), GeoPoint(50.58, 9.33), GeoPoint(50.44, 9.02))

    private val planStore = object : PlanStore {
        override var points: List<GeoPoint> = emptyList()
        override var pinned: Set<GeoPoint> = emptySet()
        override var savedName: String? = null
        override var savedId: Long = -1L
        override var savedPoints: List<GeoPoint>? = null
        override var linkCut: Boolean = false // kept across a restart, as the app's prefs keep it (planLinkCut)
    }
    private val routePrefs = object : PlanRoutePrefs { override var activity: Activity = Activity.BIKE_TOURING; override var sac: Int = 2 }
    private val followPrefs = object : FollowPrefs { override var followIsTrack: Boolean = false }
    private var mdPrefs = MemoryMultiDayPrefs()
    private var settings = AppSettings()
    /** No routing data on the phone (the straight-line stand-in engine) until [Op.DATA]. */
    private var noData = false

    private var phone: Phone? = null

    private inner class Phone {
        val client = FakeRecordingClient()
        /** The phone's rule weighs the legs (a leg beyond its capacity is asked about); off: the made-up plans are routed at once. */
        var weighsLegs = false
        private val phoneRule = com.onpath.app.routing.PhoneLongRule({ 8.0 }, lowEnd = true)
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
        var navStartZoom: Double? = null
        val names = HashMap<GeoPoint, String>()
        val plan = PlanDocument(planStore)
        val files = FollowStore(dir)
        val rows = JdbcTourRows(db)
        val board = NoticeBoard(routesOpen = { false }, settingsOpen = { false }, mapShown = { true })
        val history = FollowHistory()
        var saveProblem: String? = null
        val net = object : NetworkStatus { override fun connected() = true; override fun unmetered() = true }
        val cells = MapCells(CellStore(File(dir, "cells").also { it.mkdirs() }), null, net, CoroutineScope(SupervisorJob()), "0.8.0", regionPackages = false)

        private fun exec(ex: ManualExecutor): kotlinx.coroutines.ExecutorCoroutineDispatcher = object : java.util.concurrent.AbstractExecutorService() {
            override fun execute(command: Runnable) = ex.execute(command)
            override fun shutdown() = Unit
            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
            override fun isShutdown() = false
            override fun isTerminated() = false
            override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit) = true
        }.asCoroutineDispatcher()

        lateinit var planRoute: PlanRouteSlice
        lateinit var planRun: PlanRunSlice
        lateinit var planEdit: PlanEditSlice
        lateinit var follow: TourFollow
        lateinit var edits: TourEdits
        lateinit var map: MapViewSlice
        lateinit var links: PlanLinkFlow
        lateinit var recalc: PlanRecalcSlice
        lateinit var save: SaveSlice
        lateinit var multiDay: MultiDaySlice
        lateinit var routesSlice: RoutesSlice
        lateinit var dayPick: DayPickSlice
        lateinit var checker: DayPickSlice
        lateinit var synced: SyncedRoutingSlice

        val mode: AppMode get() = AppMode.PLAN
        fun routedFor(): List<GeoPoint>? = RoutedFor.of(routeNow, recalc.routeOwner, planRoute.activity, planRoute.sac, planRoute.trails)

        val mapData = object : MapDataPort {
            override fun postRoute(r: PlannedRoute, pts: List<GeoPoint>, activity: Activity?) = MapDataPort.PostRoute(listOf("E9_N50"), false, listOf(CellId(1, 1)))
            override fun routingForLine(keys: List<String>) = Unit
            override val routingLoading: Boolean get() = false
            override val routingComing: Boolean get() = false
            override fun corridorFollowsPlan(line: List<GeoPoint>?, activity: Activity?) = Unit
            override fun routeComputed(line: List<GeoPoint>, corridor: List<CellId>?, dest: GeoPoint?, activity: Activity?) { multiDay.otherRoute() }
            override fun freshenAlong(line: List<GeoPoint>, corridor: List<CellId>?, activity: Activity?) = Unit
        }

        val recalcHost = object : PlanRecalcHost {
            override var route: PlannedRoute? get() = routeNow; set(v) { routeNow = v }
            override var routeError: String? get() = errorNow; set(v) { errorNow = v }
            override var highlight: GeoPoint? get() = highlightNow; set(v) { highlightNow = v }
            override var planReach: com.onpath.app.routing.PlanReach? get() = reachNow; set(v) { reachNow = v }
            override var planResult: com.onpath.app.routing.PlanResult? get() = resultNow; set(v) { resultNow = v }
            override val mode: AppMode get() = this@Phone.mode
            override fun nameOfStop(p: GeoPoint): String? = names[p]
            override val multiDayOverview: Boolean get() = multiDay.overview
            override fun menuFollowsSnap(moves: Map<GeoPoint, GeoPoint>) = Unit
            override fun checkRoutingDataFor(line: List<GeoPoint>) = Unit
        }
        val followHost = object : TourFollowHost {
            override val route: PlannedRoute? get() = routeNow
            override val routedFor: List<GeoPoint>? get() = routedFor() // the app's rule (AppViewModel)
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
            override fun resumeNavigation() = Unit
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
        /** The view model's tour store (AppViewModel.toursStore): every argument through, as TourDb takes it. */
        val tours = object : ToursStore {
            override fun getTour(id: Long): Tour? = db.getTour(id)
            override fun loadSegments(id: Long): List<List<TrackPoint>> = db.loadSegments(id)
            override fun insertPlanned(name: String, row: PlannedRow): Long = db.insertTour(TourKind.PLANNED, name, row.activity, row.sac, row.segments,
                row.stops, distance = row.distanceM, ascent = row.ascentM, descent = row.descentM, duration = row.durationS, pinned = row.pins,
                difficulty = row.difficulty, days = row.days, anchors = row.anchors, trails = row.trails)
            override fun replacePlanned(id: Long, row: PlannedRow): Boolean = db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM,
                row.descentM, row.durationS, row.segments, row.stops, row.pins, difficulty = row.difficulty, days = row.days, anchors = row.anchors, trails = row.trails)
            override fun rename(id: Long, name: String) = db.rename(id, name)
            override fun setFavourite(id: Long, favourite: Boolean): Boolean = db.setFavourite(id, favourite)
            override fun planPoints(id: Long) = db.getTour(id)?.waypoints
            override fun tourTimes(): Map<Long, TourTimes> = emptyMap()
            override fun listTours(): List<Tour> = db.listTours()
            override fun getTourPlan(id: Long) = db.getTourPlan(id)
        }
        val routes = RoutesState(routesStore, clock = { 5_000L })
        var draftCreated = 1_000L
        val recent = RecentPlans(routes, routesStore, object : RecentPlansHost {
            override fun updateDraft(id: Long, row: DraftRow): Boolean =
                db.replacePlanned(id, row.activity, row.sac, row.distanceM, row.ascentM, row.descentM, row.durationS, row.segments, row.waypoints,
                    row.pinned, difficulty = row.difficulty, days = row.days, clearDays = row.days == null, anchors = row.anchors)
            override fun insertDraft(row: DraftRow): Long =
                db.insertTour(TourKind.PLANNED, row.name, row.activity, row.sac, row.segments, row.waypoints, distance = row.distanceM,
                    ascent = row.ascentM, descent = row.descentM, duration = row.durationS, createdMs = draftCreated++, draft = true,
                    pinned = row.pinned, days = row.days, anchors = row.anchors)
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

        val tour = TourController(object : TourRecorder {
            override fun start(activity: String, sac: Int) = Unit
            override fun continueTour(tourId: Long) = Unit
            override fun pause(pause: Boolean) = Unit
            override fun stop() = Unit
        })
        val gate = RouterGate { main.now }

        init {
            planRoute = PlanRouteSlice(
                prefs = routePrefs,
                router = object : RouterPort {
                    override fun create(): RoutingEngine = if (noData) com.onpath.app.routing.StraightLineEngine() else FakeRoutingEngine()
                    override val isRealRouter: Boolean get() = false
                    override fun fingerprint() = "fp1"
                    override val legsDir: File get() = File(dir, "legs")
                    override fun partVersion(part: Rd5Parts.Part) = "v1"
                },
                times = object : TimesStore {
                    override fun loadSegments(id: Long): List<List<TrackPoint>> = db.loadSegments(id)
                    override fun planGroups(id: Long, distanceM: Double): DoubleArray? = null
                    override fun putPlanGroups(id: Long, distanceM: Double, groups: DoubleArray) = Unit
                    override fun tourTimes(id: Long): TourTimes? = null
                },
                host = object : PlanRouteHost {
                    override val settings: AppSettings get() = this@MultiDayRandomStepsFlowTest.settings
                    override var route: PlannedRoute? get() = routeNow; set(v) { routeNow = v }
                    override val routing: Boolean get() = planRun.routing
                    override val longRouteAsk: Double? get() = planRun.longRouteAsk
                    override val mode: AppMode get() = this@Phone.mode
                    override val touring: Boolean get() = false
                    override fun recalc() { this@Phone.recalc.recalc() }
                    override fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
                    override fun refreshTours() { routesSlice.refreshTours() }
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
            }, RouteRun(longRule = { points, activity -> (if (weighsLegs) phoneRule else RouteRun().longRule).ask(points, activity) }))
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
            follow = TourFollow(plan, planRoute, client, files, followPrefs, rows, followHost, scope, held(pcEx))
            edits = TourEdits(plan, planEdit, planRoute, follow, client, Position { null }, history, editsHost, Say(::say), scope,
                planRoute.threads.routing)
            map = MapViewSlice(board, object : Camera {
                override fun fit(points: List<GeoPoint>) = Unit
                override fun centerOn(point: GeoPoint, zoom: Double) = Unit
                override fun panTo(point: GeoPoint) = Unit
            }, Position { null }, object : MapViewHost {
                override val mode: AppMode get() = this@Phone.mode
                override val activity: Activity get() = planRoute.activity
                override val headingUp: Boolean get() = false
                override var navStartZoom: Double?
                    get() = this@Phone.navStartZoom
                    set(v) { this@Phone.navStartZoom = v }
                override val routePoints: List<GeoPoint>? get() = routeNow?.points
                override val waypoints: List<GeoPoint> get() = plan.points.toList()
                override val shown: ShownTrack? get() = shownNow
                override val followLine: List<GeoPoint>? get() = follow.followLine
                override val navOriginal: List<GeoPoint>? get() = null
                override val touring: Boolean get() = false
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
                say = Say(::say), host = recalcHost,
                scope = scope, routingDispatcher = planRoute.threads.routing, io = ioD, main = main, default = defaultD,
                elapsedMs = { elapsed }, routerFree = { true },
            )
            synced = SyncedRoutingSlice(plan, planRoute, tours, object : SyncedRoutingHost {
                override fun opened(uuid: String, points: List<GeoPoint>): com.onpath.app.plansync.SyncRouting.Opened? = null
                override fun refreshRoutingTiles(tiles: List<String>, why: String) = Unit
                override fun refreshTours() { routesSlice.refreshTours() }
                override fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) = follow.setSaved(name, id, points)
                override fun tourChanged(id: Long) = Unit
                override fun loadRoutingData(points: List<GeoPoint>) = Unit
            }, scope, ioD, gate = gate, routerFree = { kotlinx.coroutines.delay(1_000) })
            multiDay = MultiDaySlice(plan, planRoute, tours, mdPrefs, object : MultiDayHost {
                override val mode: AppMode get() = this@Phone.mode
                override val route: PlannedRoute? get() = routeNow
                override val routedFor: List<GeoPoint>? get() = routedFor()
                override val touring: Boolean get() = false
                override val cells: MapCells get() = this@Phone.cells
                override fun placeNameOf(p: GeoPoint): String? = names[p]
                override fun showDays(id: Long) { dayPick.show(id) }
                override fun reloadTourList() = routesSlice.refreshTours()
                override fun showSaveProblem(text: String) { saveProblem = text }
                override fun tourChanged(id: Long) = Unit
                override fun syncChanged(why: String) = Unit
                override fun tourMaps(line: List<GeoPoint>): TourMapAreas = TourMapAreas(listOf(CellId(1, 1)), emptyList(), 0L)
                override fun loadTourMaps(day: List<CellId>, rest: List<CellId>, dayLine: List<GeoPoint>, line: List<GeoPoint>) = Unit
                override fun routeWhole(id: Long) = synced.routeSyncedPlans(listOf(id), routed = dayPick::routed)
            }, { n, i, p -> follow.setSaved(n, i, p) }, scope, ioD, defaultD)
            save = SaveSlice(plan, routes, recent, tours, object : SaveHost {
                override val route: PlannedRoute? get() = routeNow
                override val routedFor: List<GeoPoint>? get() = routedFor()
                override fun routeNotThePlansWhy(points: List<GeoPoint>) = RoutedFor.why(routeNow, recalc.routeOwner, planRoute.activity, planRoute.sac, planRoute.trails, points)
                override val activity: Activity get() = planRoute.activity
                override val sac: Int get() = planRoute.sac
                override val trails: Int get() = planRoute.trails
                override fun stops(points: List<GeoPoint>) = PlanGpx.stops(points) { names[points[it]] }
                override fun difficulty(route: PlannedRoute?, activity: Activity): String? = null
                override fun days(points: List<GeoPoint>) = multiDay.daysFor(points)
                override fun overwriteWhole(name: String, then: (() -> Unit)?) = multiDay.overwriteWhole(name, then)
                override fun leavesTrip() = multiDay.leavesTrip()
                override fun leavesTripNote() = multiDay.leavesTripNote() ?: super.leavesTripNote()
                override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?): String? = null
                override fun datedName() = "Route 5 Dec, 10:12"
                override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = Unit
                override fun forgetTimes(id: Long) = Unit
                override fun copyTimes(from: Long, to: Long, distanceM: Double) = Unit
                override fun tourChanged(id: Long) = Unit
                override fun syncChanged(why: String) = Unit
                override fun refreshTours() { routesSlice.refreshTours() }
                override fun saved(name: String?, id: Long, points: List<GeoPoint>?) { follow.setSaved(name, id, points) }
                override fun shownRenamed(id: Long, name: String) = Unit
                override fun say(text: String, kind: NoticeKind, place: NoticePlace) = this@MultiDayRandomStepsFlowTest.say(text, kind, place)
            }, scope, ioD)
            routesSlice = RoutesSlice(plan, routes, save, tour, planRoute, tours, object : Camera {
                override fun fit(points: List<GeoPoint>) = Unit
                override fun centerOn(point: GeoPoint, zoom: Double) = Unit
                override fun panTo(point: GeoPoint) = Unit
            }, routesHost(), scope, ioD, main) { main.now }
            dayPick = DayPickSlice(routes, tours, routesSlice, multiDay, planRoute, { false }, { say(it, NoticeKind.ERROR, NoticePlace.ROUTES) }, scope, ioD, defaultD)
            checker = DayPickSlice(routes, tours, routesSlice, multiDay, planRoute, { false }, { }, scope, ioD, defaultD)
            client.onSend = { }
            // the view model's start-up order: the follow's collector, the list, recalc, the multi-day start (kept areas, write-back)
            follow.start()
            refresh()
            recalc.recalc()
            multiDay.start()
        }

        /** The view model's RoutesHost (AppViewModel.routesHost) with no tour running. */
        private fun routesHost() = object : RoutesHost {
            override val touring: Boolean get() = false
            override val recordingTourId: Long? get() = null
            override val mode: AppMode get() = this@Phone.mode
            override fun enterMode(m: AppMode) = Unit
            override fun syncMarkSeen(t: Tour) = Unit
            override fun rememberActivity(a: Activity) { routePrefs.activity = a }
            override fun rememberSac(level: Int) { routePrefs.sac = level }
            override fun loadedOnTheWay(on: Boolean) { edits.loadedOnTheWay = on }
            override fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
            override fun change(block: MutableList<GeoPoint>.() -> Unit) = planEdit.change(block)
            override fun rememberPlaceName(p: GeoPoint, name: String) { names[p] = name }
            override fun saved(name: String?, id: Long, points: List<GeoPoint>?) = follow.setSaved(name, id, points)
            override fun opened(t: Tour, pts: List<GeoPoint>) = multiDay.opened(t, pts)
            override fun openDays(t: Tour) { dayPick.open(t) }
            override fun routeSavedPlan(id: Long) = synced.routeSyncedPlans(listOf(id), routed = dayPick::routed)
            override fun syncRoutingCheck(t: Tour, pts: List<GeoPoint>) = Unit
            override fun standIn(pts: List<GeoPoint>, act: Activity, level: Int, preview: com.onpath.app.routing.StoredLine.Preview) {
                recalc.standIn = PlanRecalcSlice.StandIn(pts, act, level, preview)
            }
            override fun withMaps(t: Tour) = multiDay.withMaps(t)
            override fun kickThumbs() = Unit
            override fun clearHighlight() { highlightNow = null }
            override fun followShownNow() = edits.followShownNow()
            override fun ensureRoutingData(parts: List<String>): List<String> = emptyList()
            override fun routingParts(track: List<GeoPoint>, act: Activity) = listOf("E9_N50")
            override fun tourChanged(id: Long) = Unit
            override fun syncForget(uuid: String) = Unit
            override fun syncChanged(why: String) = Unit
            override val route: PlannedRoute? get() = routeNow
            override val routedFor: List<GeoPoint>? get() = routedFor()
            override val routing: Boolean get() = planRun.routing
            override val followIsTrack: Boolean get() = follow.followIsTrack
            override fun undoStep() = planEdit.undoStep()
            override fun continueNavigation() = Unit
            override suspend fun share(name: String, gpx: () -> com.onpath.app.gpx.GpxFile) = Unit
            override fun stopName(p: GeoPoint) = names[p]
            override fun holdCameraForSharedPlace() = Unit
            override var followMe: Boolean = true
            override var freeLookAt: GeoPoint? = null
            override fun say(text: String, kind: NoticeKind, place: NoticePlace) = this@MultiDayRandomStepsFlowTest.say(text, kind, place)
        }

        fun close() { scope.cancel(); planRoute.close() }
    }

    private fun say(text: String, kind: NoticeKind, place: NoticePlace) { phone?.board?.say(text, kind, place) }

    // ======================================================================================================================
    // time and settling
    // ======================================================================================================================

    private fun passTime(ms: Long) {
        var left = ms
        while (left > 0) { val d = minOf(left, 10_000L); phone!!.advance(d); left -= d }
    }

    /** Runs everything that waits (io, default, the plan copy, the background routing, the plan's routing when [routing]) until nothing moves. */
    private fun settle(routing: Boolean) {
        var idle = 0; var n = 0
        while (idle < 3) {
            val p = phone!!
            Snapshot.sendApplyNotifications()
            val w = intArrayOf(p.pcEx.runAll(), p.ioEx.runAll(), p.defaultEx.runAll(), p.bgEx.runAll(), if (routing) p.routingEx.runAll() else 0)
            Snapshot.sendApplyNotifications()
            // the default thread's work alone is no progress: a wait sign's ticker runs there as long as a route is calculated
            if (w.sum() - w[2] == 0) { idle++; passTime(200) } else idle = 0
            check(++n < 2_000) { "never settled: planCopy/io/default/bg/routing ran ${w.toList()} in the last round" }
        }
    }

    // ======================================================================================================================
    // one day
    // ======================================================================================================================

    private val done = ArrayList<Step>()
    private var seedNow = 0L
    private var errorsBefore = 0
    private var lastGeplant: Map<Long, String> = emptyMap()
    private var lastRows: Map<Long, Tour> = emptyMap()
    /** Every trip that arrived: id → its uuid, number of days and day borders (nights + open ends). */
    private class Trip(val uuid: String, val days: Int, val borders: Int)
    private val trips = LinkedHashMap<Long, Trip>()
    private var arrived = 0
    /** The day the user rode last: the trip, the day, the sheet's row at the tap, the plan's points right after. */
    private class Ride(val trip: Long, val n: Int, val row: DayPickRow, var points: List<GeoPoint>?)
    private var ride: Ride? = null
    /** Before a step: the plan's link, whether a followed day still belonging to its trip was the plan. */
    private var linkBefore = -1L
    /**
     * The saved route the user has open, as the test sees it (not the app's link): a day opened, a Save; none after the plan was
     * emptied (Neu planen, every point deleted) – Undo of that brings it back. A Save never changes a saved plan that is not
     * open (captain 2026-12-06 after donald's smoke on fb13da244: a new plan sharing only the start overwrote a saved one).
     */
    private var opened = -1L
    private var openedBefore = -1L
    private var openedCut: Pair<List<GeoPoint>, Long>? = null
    private var dayBelongedBefore = false
    private var leftTripBefore = false
    /** Before a step: the followed day (its trip and number), while it still belongs to its trip. */
    private var dayBefore: Pair<Long, Int>? = null
    /** The day sheet of every trip as the last check saw it: per day, its numbers (null = none shown). */
    private val lastSheet = HashMap<Long, List<Double?>>()
    /** What the day really exercised (printed at its end, so a green day that never followed a day is seen). */
    private val seen = java.util.TreeMap<String, Int>()
    private fun saw(what: String) { seen[what] = (seen[what] ?: 0) + 1 }

    fun randomDay(seed: Long, n: Int) {
        val rnd = Random(seed)
        begin(seed)
        repeat(n) { run(draw(rnd)) }
        finish()
    }

    fun day(seed: Long, vararg steps: Step) {
        begin(seed)
        steps.forEach { run(it) }
        finish()
    }

    private fun begin(seed: Long) {
        runCatching { phone?.close() }
        phone = null; done.clear(); trips.clear(); arrived = 0; ride = null; seen.clear()
        lastGeplant = emptyMap(); lastRows = emptyMap(); lastSheet.clear()
        db.close(); db = JdbcTours()
        dir = File(tmp.root, "day-$seed-${System.nanoTime()}").also { it.mkdirs() }
        opened = -1L; openedBefore = -1L; openedCut = null
        planStore.points = emptyList(); planStore.pinned = emptySet(); planStore.savedName = null; planStore.savedId = -1L; planStore.savedPoints = null; planStore.linkCut = false
        routePrefs.activity = Activity.BIKE_TOURING; routePrefs.sac = 2; followPrefs.followIsTrack = false
        mdPrefs = MemoryMultiDayPrefs(); settings = AppSettings()
        noData = seed % 4 == 0L // some days start without routing data on the phone
        Problems.clear(); errorsBefore = 0
        seedNow = seed
        phone = Phone()
        settle(routing = true)
        // the day starts with one trip from the browser
        run(Step(Op.ARRIVE, seed.toInt(), (seed / 2).toInt()))
    }

    private fun finish() {
        guard("the day settles", Op.ROUTE) { settle(routing = true) }
        println("day $seedNow: ${done.size} steps ${done.groupingBy { it.op }.eachCount()}; trips ${trips.size}, " +
            "Geplant ${lastGeplant.size}, drafts ${db.listTours().count { it.draft }}; seen $seen")
    }

    private fun draw(rnd: Random): Step {
        val p = phone!!
        val w = LinkedHashMap<Op, Int>()
        w[Op.ARRIVE] = if (trips.size < 3) 2 else 0
        w[Op.OPEN_DAY] = 6
        val following = p.multiDay.flow.following
        w[Op.EDIT] = if (p.plan.points.size >= 2) 6 else 1
        w[Op.ENDS] = if (following) 2 else 0
        w[Op.ACTIVITY] = 2; w[Op.SAVE] = 4; w[Op.PACE] = 1; w[Op.DATA] = if (noData) 3 else 1
        w[Op.NEW_PLAN] = 1; w[Op.UNDO] = 3; w[Op.ROUTE] = 2; w[Op.RESTART] = 1
        var k = rnd.nextInt(w.values.sum())
        val op = w.entries.first { (_, n) -> (k < n).also { if (!it) k -= n } }.key
        return Step(op, rnd.nextInt(1000), rnd.nextInt(1000))
    }

    private fun run(s: Step) {
        done += s
        val p = phone!!
        linkBefore = p.plan.linkId
        openedBefore = opened
        val ptsBefore = p.plan.points.toList()
        dayBelongedBefore = p.multiDay.flow.following && !p.multiDay.leavesTrip()
        dayBefore = p.multiDay.flow.day?.takeIf { dayBelongedBefore }?.let { it.tour.id to it.part.first }
        leftTripBefore = p.multiDay.flow.following && p.multiDay.leavesTrip()
        guard("step ${done.size} ${s.op}", s.op) {
            act(s)
            settle(routing = s.b % 3 != 0 || s.op == Op.ROUTE) // a third of the steps leave a route calculating
            followOpened(s.op, ptsBefore) // after the settle: a Save / an opened day links when its work is done
        }
    }

    /** [opened] after a step (see there). */
    private fun followOpened(op: Op, ptsBefore: List<GeoPoint>) {
        val p = phone!!
        val now = p.plan.points.toList()
        when {
            op == Op.NEW_PLAN || (now.isEmpty() && ptsBefore.isNotEmpty()) -> { openedCut = ptsBefore to opened; opened = -1L }
            op == Op.UNDO && ptsBefore.isEmpty() && openedCut?.first == now -> opened = openedCut!!.second
            op == Op.OPEN_DAY || op == Op.SAVE -> opened = p.plan.linkId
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
            Op.ARRIVE -> arrive(templates[Math.floorMod(a, templates.size)], withNumbers = Math.floorMod(b, 2) == 0, dayWithout = Math.floorMod(b, 5) == 1)
            Op.OPEN_DAY -> openDay(a, b)
            Op.EDIT -> edit(a, b)
            Op.ENDS -> moveEnd(a, b)
            Op.ACTIVITY -> when (a % 4) {
                0 -> p.planRoute.selectActivity(listOf(Activity.HIKE, Activity.BIKE_TOURING, Activity.MTB, Activity.BIKE_TREKKING)[b % 4])
                // the picker's T level is there for Hike only: „Wandern T4“ = the activity, then the level
                1 -> { if (p.planRoute.activity != Activity.HIKE) p.planRoute.selectActivity(Activity.HIKE); p.planRoute.selectSac(1 + b % 5) }
                // back to the trip's own profile (MD-12: the day belongs to it again)
                else -> p.multiDay.flow.day?.whole?.let { w ->
                    if (p.planRoute.activity != w.activity) p.planRoute.selectActivity(w.activity)
                    if (w.activity == Activity.HIKE) p.planRoute.selectSac(w.sac)
                } ?: p.planRoute.selectActivity(Activity.BIKE_TOURING)
            }
            Op.SAVE -> {
                p.save.request(); settle(routing = false)
                p.save.ask?.let { ask ->
                    when (a % 6) {
                        0 -> p.save.cancel()
                        1 -> p.save.confirm("Mein Tag ${done.size}")
                        else -> p.save.confirm(ask.name)
                    }
                }
            }
            Op.PACE -> {
                val pace = Pace.entries[a % Pace.entries.size]
                settings = settings.copy(hikePace = pace, bikePace = Pace.entries[b % Pace.entries.size])
                p.planRoute.retime()
            }
            Op.DATA -> {
                // routing data arrives (AppViewModel's refresh: a new engine, the plan computed again for the same points; the pass
                // routes the trips still waiting)
                noData = false
                p.planRoute.dropEngine()
                if (p.plan.points.size >= 2) { p.recalc.routingDataBefore = p.routeNow?.points; p.planRun.routeEvent(RouteRun.Event.NewerData); p.recalc.recalc() }
                val waiting = db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft && it.days?.routePending == true }.map { it.id }
                p.synced.routeSyncedPlans(waiting, routed = p.dayPick::routed)
            }
            Op.NEW_PLAN -> {
                // half of the new plans start where the open one did (the same start, another goal – donald's smoke 2026-12-06)
                val start = p.plan.points.firstOrNull()?.takeIf { b % 2 == 0 }
                val pts = listOfNotNull(start) + extra.shuffled(Random(a.toLong())).filter { it != start }.take(2 + b % 3 - (if (start != null) 1 else 0))
                p.planEdit.clearPlan(); p.planEdit.set(pts)
            }
            Op.UNDO -> if (a % 3 == 0) p.planEdit.redoStep() else p.planEdit.undoStep()
            Op.ROUTE -> passTime(1_000)
            Op.RESTART -> { p.close(); phone = Phone() }
        }
    }

    private val nowAt get() = 1_793_000_000_000L + done.size

    /** A trip from the browser, stored as the pass stores it (PlanSyncPass → RouteItems.planContent), then routed when it has no numbers. */
    private fun arrive(t: Template, withNumbers: Boolean, dayWithout: Boolean) {
        val p = phone!!
        arrived++
        val act = if (arrived % 2 == 0) Activity.HIKE else Activity.BIKE_TOURING
        val via = t.stops.flatMapIndexed { i, s -> listOf(s) + t.ends.orEmpty().filter { it.after == i }.map { GeoPoint(it.lat, it.lon) } }
        // the planner's routed line, day by day (every via point is a day border in both templates), wiggling like a road
        val overviewDays = via.zipWithNext().map { (a, b) ->
            listOf((0 until 30).map { j -> val f = j / 30.0; GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f + if (j == 0) 0.0 else 0.002 * sin(j / 3.0)) } + b)
        }
        val facts = overviewDays.mapIndexed { i, d ->
            val m = Geo.length(d.single())
            if (dayWithout && i == 1) null else DayFacts(m.toInt(), 200 + 10 * i, 180 + 10 * i, (m / 4.5).toInt())
        }
        val plan = SharedPlan(t.stops, act, 3, days = t.days, nights = t.nights, openEnds = t.ends, dayFacts = if (withNumbers) facts else null)
        val code = PlanCode.encode(plan)
        val item = SyncItem("i$arrived", nowAt, "web", kind = SyncItem.PLAN, title = "${t.name} $arrived", plan = code,
            overview = if (withNumbers) PlanOverview.makeDays(code, overviewDays) else null)
        val c = RouteItems.planContent(item) ?: error("set-up: the trip's plan code does not read")
        val n = c.numbers
        val id = db.insertTour(TourKind.PLANNED, item.title!!, c.activity.name, c.sac, c.line.map { s -> s.map { TrackPoint(it.lat, it.lon, null) } },
            c.stops, distance = n[0], ascent = n[1], descent = n[2], duration = n[3], uuid = "trip-$arrived", pinned = c.pinned,
            days = c.multiDay, anchors = c.anchors, trails = c.trails)
        trips[id] = Trip("trip-$arrived", t.days, t.nights.size + t.ends.orEmpty().size)
        // what SyncDriver does after a pass: the list read again, the new routes handed to the background routing
        p.routesSlice.refreshTours()
        p.synced.routeSyncedPlans(listOf(id), routed = p.dayPick::routed)
    }

    /** My routes: a trip's card (its day sheet opens – MD-0) or the open sheet, then one tap on a day (MD-2). */
    private fun openDay(a: Int, b: Int) {
        val p = phone!!
        if (trips.isEmpty()) return
        val id = trips.keys.toList()[a % trips.size]
        val t = p.routes.tours.firstOrNull { it.id == id } ?: db.getTour(id) ?: return
        if (a % 3 == 0) p.routesSlice.openTour(t) else p.dayPick.open(t)
        settle(routing = false)
        val sheet = p.dayPick.ui ?: return
        if (sheet.rows.isEmpty()) return
        val n = 1 + b % sheet.rows.size
        val row = sheet.rows[n - 1]
        p.dayPick.ride(n)
        settle(routing = false)
        ride = Ride(id, n, row, p.plan.points.toList().takeIf { p.multiDay.flow.following && p.multiDay.flow.day?.tour?.id == id })
        saw(if (ride!!.points != null) "day followed" else "day not followed")
        if (row.known) saw("day with numbers") else saw("day without numbers")
    }

    private fun edit(a: Int, b: Int) {
        val p = phone!!
        val pts = p.plan.points.toList()
        if (pts.size < 2) { p.planEdit.set(extra.shuffled(Random(a.toLong())).take(2 + b % 3)); return }
        when (a % 5) {
            0 -> if (pts.size > 2) p.planEdit.deletePointFromList(1 + b % (pts.size - 2)) else p.planEdit.change { add(1, extra[b % extra.size]) }
            1 -> p.planEdit.movePointInList(b % pts.size, (b / 7) % pts.size)
            2 -> if (pts.size > 2) p.planEdit.deletePointFromList(b % pts.size) else p.planEdit.change { add(1, extra[b % extra.size]) }
            3 -> if (p.planEdit.canReverse() && b % 2 == 0) p.planEdit.reverseRoute() else p.planEdit.makeDestination(b % pts.size)
            else -> {
                // a point in between (a day's „Planen“ on the way): beside the way of its leg
                val i = 1 + b % (pts.size - 1)
                val q = GeoPoint((pts[i - 1].lat + pts[i].lat) / 2 + 0.004 * ((b % 3) - 1), (pts[i - 1].lon + pts[i].lon) / 2 + 0.003)
                if (q !in pts) p.planEdit.change { add(i, q) }
            }
        }
    }

    /**
     * The day's start or goal moved, as the plan sheet lets the user do it: the old one deleted in the Points list, a place taken
     * „Als Start“ / „Als Ziel“ (PlaceAddState: add(0, p) / add(p)) – nudged (~100 m: still the day, DayPick.SAME_END_M) or km
     * away (MD-4: its own tour).
     */
    private fun moveEnd(a: Int, b: Int) {
        val p = phone!!
        val pts = p.plan.points.toList()
        if (pts.size < 2) return
        val start = a % 2 == 0
        val i = if (start) 0 else pts.lastIndex
        val far = b % 2 == 0
        val q = GeoPoint(pts[i].lat + if (far) 0.03 else 0.0009, pts[i].lon + if (far) 0.02 else 0.0)
        if (q in pts) return
        p.planEdit.deletePointFromList(i)
        if (start) p.planEdit.change { add(0, q) } else p.planEdit.change { add(q) }
    }

    // ======================================================================================================================
    // the invariants
    // ======================================================================================================================

    private val truthCache = HashMap<List<GeoPoint>, PlannedRoute>()
    /** What the router gives for [points] (the same fake router as the phone's, nothing cut short). */
    private fun truth(points: List<GeoPoint>): PlannedRoute =
        truthCache.getOrPut(points) { Planner(FakeRoutingEngine(), RouteCancel()).plan(points, Activity.HIKE, 3) }

    private fun line(id: Long) = db.loadSegments(id).flatten().map { GeoPoint(it.lat, it.lon) }

    /** [t]'s days as their points: split at its nights, a planner's open end put in (a point of both days beside it). */
    private fun dayPoints(t: Tour): List<List<GeoPoint>> {
        val d = t.days ?: return emptyList()
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        val out = ArrayList<List<GeoPoint>>()
        var cur = mutableListOf(pts.first())
        for (i in 1 until pts.size) {
            for (e in d.openEnds.orEmpty().filter { it.after == i - 1 }) {
                val q = GeoPoint(e.lat, e.lon); cur += q; out += cur; cur = mutableListOf(q)
            }
            cur += pts[i]
            if (i < pts.lastIndex && d.nights.containsKey(i)) { out += cur; cur = mutableListOf(pts[i]) }
        }
        out += cur
        return out
    }

    private fun geplant(): Map<Long, String> = db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft }.associate { t ->
        t.id to "${t.name} ${t.activity}/T${t.sac} ${t.waypoints.joinToString(",") { "%.5f/%.5f".format(it.lat, it.lon) }} " +
            "${t.distanceM.toInt()} m ↑${t.ascentM.toInt()} days=${t.days?.days} pending=${t.days?.routePending} line=${line(t.id).size}"
    }

    private fun close(want: Double, got: Double) = Math.abs(want - got) <= want * 0.01 + 1.0

    private fun verify(where: String, op: Op) {
        val p = phone!!
        val all = db.listTours()
        val planned = all.filter { it.kind == TourKind.PLANNED && !it.draft }
        val byId = planned.associateBy { it.id }

        // 1. no trip lost or doubled
        for ((id, v) in trips) {
            val uuid = v.uuid; val n = v.days
            val t = byId[id] ?: fail("$where: trip $id ($uuid) is gone from „Geplant“ (deleted: ${db.listDeleted().any { it.id == id }})")
            if (t.days == null) fail("$where: trip $id \"${t.name}\" lost its days")
            if (t.days!!.days != n) fail("$where: trip $id \"${t.name}\" has ${t.days!!.days} days – it came with $n")
            // its day borders stay: an overnight place is always a border (owner 2026-12-05 „Der Ort der Übernachtung gilt immer“); a
            // grey open end turned blue by a change is a night now – the count of borders stays
            val borders = t.days!!.nights.size + t.days!!.openEnds.orEmpty().size
            if (borders != v.borders) fail("$where: trip $id \"${t.name}\" has $borders day border(s) (nights ${t.days!!.nights.keys.sorted()} of " +
                "${t.waypoints.size} points, open ends ${t.days!!.openEnds.orEmpty().size}) – it came with ${v.borders} for its $n days")
            val same = all.filter { it.uuid == uuid }
            if (same.size != 1) fail("$where: trip $uuid is ${same.size} rows: ${same.map { "${it.id} draft=${it.draft}" }}")
        }
        val strange = planned.filter { it.days != null && it.id !in trips }
        if (strange.isNotEmpty()) fail("$where: a planned route with days that no browser sent: ${strange.map { "${it.id} \"${it.name}\" ${it.waypoints.size} points" }}")
        all.filter { it.draft && it.days != null }.takeIf { it.isNotEmpty() }?.let { d ->
            fail("$where: a draft under Zuletzt carries a trip's days (MD-1: a day goes there as the day): ${d.map { "${it.id} \"${it.name}\" days=${it.days?.days}" }}")
        }

        // 2. Geplant only by a save (or a trip arriving, or a waiting trip routed in the background)
        val g = geplant()
        val changedNow = lastGeplant.keys.filter { g[it] != lastGeplant[it] }.toSet()
        if (g != lastGeplant) {
            val changed = lastGeplant.keys.filter { g[it] != lastGeplant[it] }
            val added = g.keys - lastGeplant.keys
            val removed = lastGeplant.keys - g.keys
            if (removed.isNotEmpty()) fail("$where: gone from „Geplant“: ${removed.map { lastGeplant[it] }}")
            // the background routing of a trip waiting for it: only its line and numbers change
            fun routedInBackground(id: Long): Boolean {
                val was = lastRows[id] ?: return false
                val now = byId[id] ?: return false
                if (was.days?.routePending == true && now.days?.routePending != true) saw("trip routed in the background")
                return was.days?.routePending == true && now.days?.routePending != true && was.waypoints == now.waypoints &&
                    was.name == now.name && was.days?.days == now.days?.days && was.activity == now.activity && was.sac == now.sac
            }
            val bySave = changed.filter { !routedInBackground(it) }
            when (op) {
                Op.SAVE -> {
                    // a Save writes only the route the plan was linked to – a trip only while one of its days still belonging to it was the plan
                    bySave.forEach { saw(if (it in trips) "save over a trip" else "save over a route") }
                    added.forEach { saw(if (leftTripBefore) "save: own tour of a day" else "save: new route") }
                    val wrong = bySave.filter { id -> id != linkBefore || id != openedBefore || (id in trips && !dayBelongedBefore) }
                    if (wrong.isNotEmpty()) fail("$where: Save changed ${wrong.map { "$it: ${lastGeplant[it]} → ${g[it]}" }} – the plan was linked to " +
                        "$linkBefore, the route open $openedBefore – a Save never changes a saved plan that is not open (a day of its trip that still belongs to it: $dayBelongedBefore)")
                    if (leftTripBefore && bySave.isNotEmpty()) fail("$where: the day had left its trip (MD-4/MD-12) – Save still wrote ${bySave.map { lastGeplant[it] + " → " + g[it] }}")
                    val ownWithDays = added.filter { byId[it]?.days != null && it !in trips }
                    if (ownWithDays.isNotEmpty()) fail("$where: Save made a route with days: ${ownWithDays.map { g[it] }}")
                }
                Op.ARRIVE -> if (bySave.isNotEmpty()) fail("$where: a trip arriving changed ${bySave.map { "$it: ${lastGeplant[it]} → ${g[it]}" }}")
                else -> if (bySave.isNotEmpty() || added.isNotEmpty()) fail("$where: „Geplant“ changed without a save: " +
                    "changed ${bySave.map { "$it: ${lastGeplant[it]} → ${g[it]}" }}, added ${added.map { g[it] }}")
            }
            lastGeplant = g
        }
        val rowsBefore = lastRows
        lastRows = byId

        // 3. never another route's or another day's numbers
        // 3a. the trips: My routes' total, the day sheet's days, the stored line
        for (id in trips.keys) {
            val t = byId[id]!!
            val l = line(id)
            if (!t.numbersUnknown) {
                if (t.distanceM <= 0.0) fail("$where: trip $id shows ${t.distanceM} m in My routes")
                if (t.days!!.overviewLine) {
                    val fs = RouteItems.shownFacts(t)
                    if (fs == null || null in fs) fail("$where: trip $id (the browser's overview line) shows numbers without every day's: $fs")
                    val sum = fs!!.sumOf { it!!.distanceM.toDouble() }
                    if (!close(sum, t.distanceM)) fail("$where: trip $id's total ${t.distanceM.toInt()} m is not its days' sum ${sum.toInt()} m")
                } else if (!close(Geo.length(l), t.distanceM)) fail("$where: trip $id \"${t.name}\" has ${t.distanceM.toInt()} m – its line is ${Geo.length(l).toInt()} m")
            }
            // its line runs through its points (the planner's line, its stops, or a route of this phone)
            val dense = com.onpath.app.ui.routes.DayPick.dense(l, 25.0)
            for ((i, w) in t.waypoints.withIndex()) {
                val wp = GeoPoint(w.lat, w.lon)
                val d = dense.minOf { Geo.distance(it, wp) }
                if (d > 60.0) fail("$where: trip $id's line passes its point ${i + 1} of ${t.waypoints.size} ${d.toInt()} m away – the line of other points")
            }
            // the day sheet as My routes shows it
            p.checker.open(t)
            settleChecks()
            val sheet = p.checker.ui ?: fail("$where: the day sheet of trip $id \"${t.name}\" does not open (${problemsSaid()})")
            if (sheet.rows.size != t.days!!.days) fail("$where: the day sheet of trip $id shows ${sheet.rows.size} days – the trip has ${t.days!!.days}")
            // a day's numbers change only when its trip was written: a Save over the trip changes only the followed day's (owner
            // 2026-12-05: a day changed on the phone touches only that day); the background routing of a waiting trip all of them
            val nums = sheet.rows.map { r -> r.distanceM.takeIf { r.known } }
            lastSheet[id]?.let { before ->
                val mayChange: Set<Int> = when {
                    id !in changedNow -> emptySet()
                    // the followed day, and its neighbours when its start or goal (their shared border) moved within the 200 m
                    op == Op.SAVE && dayBefore?.first == id && rowsBefore[id]?.days?.routePending != true -> dayBefore!!.second.let { setOf(it - 1, it, it + 1) }
                    else -> nums.indices.map { it + 1 }.toSet()
                }
                // a day without numbers may get some only when they were worked out for exactly its points (captain 2026-12-06,
                // seed 271: after a Save over day 3 the whole trip was routed on the phone and day 1 got its own numbers)
                val own = dayPoints(t)
                fun ownNumbers(k: Int) = before[k] == null && nums[k] != null && own.size == nums.size && close(truth(own[k]).distanceM, nums[k]!!)
                for (k in nums.indices) if ((k + 1) !in mayChange && !ownNumbers(k) &&
                    !(before[k] == null && nums[k] == null || before[k] != null && nums[k] != null && close(before[k]!!, nums[k]!!)))
                    fail("$where: day ${k + 1} of trip $id showed ${before[k]?.toInt()} m in the day sheet, now ${nums[k]?.toInt()} m " +
                        "(trip written this step: ${id in changedNow}; the followed day: $dayBefore) – days before ${before.map { it?.toInt() }}, now ${nums.map { it?.toInt() }}")
            }
            lastSheet[id] = nums
            for (r in sheet.rows) if (r.known && (r.distanceM <= 0.0 || r.timeS <= 0.0))
                fail("$where: day ${r.n} of trip $id shows ${r.distanceM.toInt()} m · ${r.timeS.toInt()} s")
            if (sheet.rows.any { it.known }) saw("sheet with numbers")
            if (!t.numbersUnknown && sheet.rows.all { it.known }) {
                val sum = sheet.rows.sumOf { it.distanceM }
                if (!close(t.distanceM, sum)) fail("$where: trip $id's total ${t.distanceM.toInt()} m in My routes – its days in the day sheet are ${sheet.rows.map { it.distanceM.toInt() }} (${sum.toInt()} m)")
            }
            if (t.numbersUnknown && sheet.rows.all { it.known } && !t.days!!.overviewLine && t.days!!.routePending)
                fail("$where: trip $id waits to be routed (no numbers in My routes) – its day sheet shows numbers for every day: ${sheet.rows.map { it.distanceM.toInt() }}")
        }
        p.checker.close()
        // 3b. every other planned route with numbers has those of its points
        for (t in all) if (t.kind == TourKind.PLANNED && t.id !in trips && t.distanceM > 0 && t.waypoints.size >= 2) {
            val want = truth(t.waypoints.map { GeoPoint(it.lat, it.lon) })
            if (!close(want.distanceM, t.distanceM)) fail("$where: planned route ${t.id} \"${t.name}\" (draft=${t.draft}, ${t.waypoints.size} points) " +
                "has ${t.distanceM.toInt()} m – its points are ${want.distanceM.toInt()} m")
        }
        // 3c. the plan sheet
        val r = p.routeNow
        val pl = p.plan.points.toList()
        val settled = !p.planRun.routing && p.routingEx.size == 0
        if (r != null && r.numbersKnown && r.distanceM <= 0.0) fail("$where: the plan sheet shows ${r.distanceM} m (dayStandIn=${r.dayStandIn})")
        val rd = ride
        // the day's stand-in (set for exactly its points – RouteOwner.stored); while a run calculates the map may still show the
        // route from before (another day's stand-in included) – the sheet shows that one as calculating (PlanPanel.calculating)
        val owner = p.recalc.routeOwner
        if (r != null && r.dayStandIn && owner?.points != pl && !p.planRun.routing)
            fail("$where: nothing calculates, the plan sheet shows a day's stand-in (${r.distanceM.toInt()} m, numbers=${r.numbersKnown}) of " +
                "other points (${owner?.points?.size}) than the plan's ${pl.size}")
        if (r != null && r.dayStandIn && rd != null && rd.points == pl && owner?.points == pl) {
            saw("stand-in checked")
            if (rd.row.known != r.numbersKnown) fail("$where: day ${rd.n}'s stand-in shows numbers=${r.numbersKnown} – the day sheet showed numbers=${rd.row.known} for it")
            if (r.numbersKnown && !close(rd.row.distanceM, r.distanceM))
                fail("$where: day ${rd.n}'s stand-in shows ${r.distanceM.toInt()} m – the day sheet showed ${rd.row.distanceM.toInt()} m for it")
        }
        if (settled && r != null && r.numbersKnown && !r.dayStandIn && pl.size >= 2 && r.legs.none { it.straight }) {
            saw("plan sheet checked")
            if (p.routedFor() != pl) fail("$where: nothing calculates, the plan sheet shows ${r.distanceM.toInt()} m of a route that is not the plan's " +
                "${pl.size} points (routedFor ${p.routedFor()?.size})")
            val want = truth(pl)
            if (!close(want.distanceM, r.distanceM)) fail("$where: the plan sheet's route for the plan's ${pl.size} points has ${r.distanceM.toInt()} m – " +
                "they are ${want.distanceM.toInt()} m")
        }

        // 4. no error reported
        val errors = errors()
        if (errors.size > errorsBefore) fail("$where: an error was reported")
        errorsBefore = errors.size
    }

    /** Runs the day sheet's check work (io / default) without letting the plan's routing go on. */
    private fun settleChecks() {
        val p = phone!!
        var n = 0
        while (p.ioEx.size + p.defaultEx.size > 0) { p.ioEx.runAll(); p.defaultEx.runAll(); Snapshot.sendApplyNotifications(); check(++n < 100) }
    }

    private fun problemsSaid() = Problems.events().take(5).joinToString(" | ") { "[${it.area}] ${it.message}" }

    private fun errors() = Problems.snapshot().filter { it.level >= Problems.Level.ERROR }

    private fun fail(what: String): Nothing {
        val errs = errors()
        val trace = Problems.events().take(30).reversed()
        throw AssertionError(buildString {
            append("seed $seedNow, ${done.size} steps: $what\n")
            append("replay: day(${seedNow}L, ${done.drop(1).joinToString(", ")})\n")
            append("errors reported (${errs.size}):\n")
            errs.forEach { append("  [${it.area}] ${it.message}${it.detail?.lineSequence()?.firstOrNull()?.let { d -> " – $d" } ?: ""}\n") }
            append("last trace:\n")
            trace.forEach { append("  [${it.area}] ${it.message}\n") }
        })
    }
}
