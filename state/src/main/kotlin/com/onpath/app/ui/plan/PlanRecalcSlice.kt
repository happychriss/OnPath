package com.onpath.app.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.PlanGaps
import com.onpath.app.domain.RouteSpot
import com.onpath.app.domain.WaitBar
import com.onpath.app.recording.RecordingClient
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NotRoutedRetry
import com.onpath.app.routing.PlanDetour
import com.onpath.app.routing.PlanReach
import com.onpath.app.routing.PlanResult
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.StoredLine
import com.onpath.app.time.Factors
import com.onpath.app.ui.Cancellable
import com.onpath.app.ui.CoroutineBackground
import com.onpath.app.ui.MapViewSlice
import com.onpath.app.ui.PlanSize
import com.onpath.app.ui.Say
import com.onpath.app.ui.progress.RouteEstimate
import com.onpath.app.ui.progress.WaitForm
import com.onpath.app.ui.sync.PlanLinkFlow
import com.onpath.app.ui.tour.TourEdits
import com.onpath.app.ui.tour.TourFollow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's [Cancellable] for the route run: stops the coroutine [job] ([PlanRunSlice.routeJob]; `cancel()` on that same job). */
class JobHandle(val job: Job) : Cancellable {
    override fun cancel() = job.cancel()
}

/** How far the router's running search is, 0..1 (`BRouterEngine.searchProgress`, `:app`); null = not known. Asked off the main thread. */
fun interface RouteSearchProgress {
    fun of(engine: RoutingEngine?, thread: Thread): Double?
}

/** The app's [PlanRecalcPorts]: each member goes to the slice that owns it (read at call time, never at construction). */
private class RecalcPorts(
    private val planRoute: PlanRouteSlice,
    private val planEdit: PlanEditSlice,
    private val tourFollow: TourFollow,
    private val map: MapViewSlice,
    private val links: PlanLinkFlow,
) : PlanRecalcPorts {
    override val runCauses get() = planRoute.runCauses
    override val activity: Activity get() = planRoute.activity
    override val sac: Int get() = planRoute.sac
    override val legCache get() = planRoute.legCache
    override val trails: Int get() = planRoute.trails
    override fun legCacheOf(trails: Int?) = planRoute.legCacheOf(trails)
    override fun planFactors(a: Activity): Factors = planRoute.planFactors(a)
    override fun withModelTime(r: PlannedRoute, a: Activity, f: Factors): PlannedRoute = planRoute.withModelTime(r, a, f)
    override var activityBefore: PlannedRoute?
        get() = planRoute.activityBefore
        set(v) { planRoute.activityBefore = v }
    override var spotsOpen: Boolean
        get() = planRoute.spotsOpen
        set(v) { planRoute.spotsOpen = v }
    override var spotLine: List<GeoPoint>?
        get() = planRoute.spotLine
        set(v) { planRoute.spotLine = v }
    override var spotsMemo: Pair<Triple<List<GeoPoint>, Activity, Int>, List<RouteSpot>>?
        get() = planRoute.spotsMemo
        set(v) { planRoute.spotsMemo = v }
    override var routeChangedNotice: String?
        get() = planRoute.routeChangedNotice
        set(v) { planRoute.routeChangedNotice = v }
    override var planSize: PlanSize
        get() = planEdit.planSize
        set(v) { planEdit.planSize = v }
    override fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) = tourFollow.setSaved(name, id, points)
    override fun fitFirstRoute(line: List<GeoPoint>, pts: List<GeoPoint>, extraMs: Long) = map.fitFirstRoute(line, pts, extraMs)
    override fun linkSnapped(routed: List<GeoPoint>, snapped: List<GeoPoint>) = links.snapped(routed, snapped)
}

/** The app's [PlanTourPort]: the tour's edits / follow and the recording (read at call time, never at construction). */
private class RecalcTour(
    private val tourEdits: TourEdits,
    private val tourFollow: TourFollow,
    private val recordingClient: RecordingClient,
) : PlanTourPort {
    override var followCancel: RouteCancel?
        get() = tourEdits.followCancel
        set(v) { tourEdits.followCancel = v }
    override fun followEditedPlan() = tourEdits.followEditedPlan()
    override var planBaseline: List<GeoPoint>?
        get() = tourFollow.planBaseline
        set(v) { tourFollow.planBaseline = v }
    override fun followPlanned(checkNow: Boolean) = tourFollow.followPlanned(checkNow)
    override val recording: Boolean get() = recordingClient.state.value != null
}

/**
 * The plan's route run in the app [PlanRecalcState] (listed: the stages) with the coroutines –
 * [recalc] is its `begin` and the coroutine that routes (debounce, the slow timer, the wait bar's poll, the router on its own
 * thread, then `taken`). The view model keeps `recalc()` as a one-line forwarder for the callers in `:app` (the big `init`, the
 * activity restore, the arrival of routing data) and for the hosts of other slices.
 *
 * The head runs synchronously in the caller's turn (the big `init`'s first statement, [PlanEditSlice.change], the tour's
 * re-plan, multi-day). No work in the constructor, no `init`: constructed after [TourEdits] (it reaches `followCancel`) and above
 * the big `init`.
 */
class PlanRecalcSlice(
    plan: PlanDocument,
    private val planRun: PlanRunSlice,
    private val planRoute: PlanRouteSlice,
    planEdit: PlanEditSlice,
    tourEdits: TourEdits,
    tourFollow: TourFollow,
    map: MapViewSlice,
    links: PlanLinkFlow,
    recording: RecordingClient,
    private val mapData: MapDataPort,
    private val searchProgress: RouteSearchProgress,
    say: Say,
    host: PlanRecalcHost,
    private val scope: CoroutineScope,
    private val routingDispatcher: CoroutineDispatcher,
    io: CoroutineDispatcher,
    private val main: CoroutineDispatcher,
    private val default: CoroutineDispatcher,
    /** Milliseconds of real time since boot (the app: `SystemClock.elapsedRealtime`). */
    private val elapsedMs: () -> Long,
    /** The router has room for background work ([com.onpath.app.routing.RouterGate.free]): the reach search that gave way runs again. */
    private val routerFree: () -> Boolean = { RouterGate.shared.free },
) : PlanRecalcState(plan, planRun, RecalcPorts(planRoute, planEdit, tourFollow, map, links), RecalcTour(tourEdits, tourFollow, recording), mapData, say, host,
    CoroutineBackground(scope, io), elapsedMs) {
    private val ROUTING_SLOW_MS = WaitForm.BOX_MS
    /** How often the wait bar asks the router how far it is (ms). */
    private val WAIT_POLL_MS = 250L
    /** How often a reach search that gave way looks whether the router is free again (ms). */
    private val REACH_AGAIN_POLL_MS = 1_000L

    /**
     * A loaded route's stand-in line ([com.onpath.app.routing.StoredLine]), taken by the next [recalc] for exactly these
     * points, activity and T level: on the map at once while the run routes the legs it could not reuse. A [PlanStandIn].
     */
    class StandIn(points: List<GeoPoint>, activity: Activity, sac: Int, preview: StoredLine.Preview) :
        PlanStandIn(points, activity, sac, preview)

    private var routeJob: Job?
        get() = (planRun.routeJob as? JobHandle)?.job
        set(v) { planRun.routeJob = v?.let(::JobHandle) }

    // ---------------- idle settling (detour-stitch.md, piece W2) ----------------

    /** The settling goes on the plan run's own routing thread: a run that starts waits behind it only for the cancel, never beside it. */
    private val settleThread: CoroutineDispatcher get() = routingDispatcher
    // atomic: stopSettle also runs from the cache-clear hook on other threads; a plain null-out could wipe a newer settling's handle
    private val settleJob = java.util.concurrent.atomic.AtomicReference<Job?>(null)
    private val settleCancel = java.util.concurrent.atomic.AtomicReference<RouteCancel?>(null)
    /** true while the settling itself asks for the engine: its own engine start clears the cache and must not cancel it. */
    @Volatile private var ownEngine = false
    /** The settling's body and its leg cap (pure, shared with the planner page). */
    private val settle = PlanSettle()

    /** Stops the settling (main thread or the routing thread): its cancel signal and its coroutine; whatever is written stays. */
    private fun stopSettle() {
        settleCancel.getAndSet(null)?.cancel()
        settleJob.getAndSet(null)?.cancel()
    }

    /**
     * A tour is recorded, followed or Navigate is on. Read between legs on the routing thread: three plain flags, a stale read
     * costs one leg more – the main thread's [takeQuiet] check ([tourRuns]) is the one that decides what is shown.
     */
    private fun tourRuns() = planRoute.touring || recordingTour || navigating

    /** Every edit (every [begin]) stops the settling first – it is the lowest priority; the cache clear stops it too. */
    override fun beginning() {
        stopSettle()
        // set here, not in a constructor or init (no work there): the hook is in place before any run can start an engine
        planRoute.beforeClear = { if (!ownEngine) stopSettle() }
    }

    override fun routeTaken(run: Run, res: PlanResult) {
        val cache = planRoute.legCacheOf(run.trails)
        val work = settle.prepare(run, res, planPointsNow(), cache, ::tourRuns) ?: return
        val again = work.again
        val cancel = RouteCancel()
        stopSettle()
        settleCancel.set(cancel)
        planRun.besideRoute = besideRoute // a tour start stops it ([BesideRoute.stop]), as the detour check
        // the routing thread is the plan run's own: a run that starts waits behind a leg still routing for the time its cancel
        // takes, never works beside it – so the settling goes only while no run is going
        settleJob.set(scope.launchSafe("app", "settle") {
            val out = withContext(settleThread) {
                exceptions {
                    if (cancel.isCancelled) return@exceptions null
                    ownEngine = true
                    val eng = try { planRoute.routingEngine(run.trails) } finally { ownEngine = false }
                    if (cancel.isCancelled) return@exceptions null
                    settle.settle(work, eng, cache, cancel, ::tourRuns)
                }
            }
            out.onFailure { Problems.warn("routing", "Settling the plan's line failed – the line stays as it is", it) }
            val r = out.getOrNull() ?: return@launchSafe
            withContext(main) {
                if (!cancel.isCancelled && !tourRuns() && !takeQuiet(again, r)) Problems.trace("routing", "Settling: a newer run began – the settled line is not shown")
            }
        })
    }

    private val recalcHost = host
    private val planDoc = plan
    private val recordingClient = recording

    /** The detour hint's background step ([PlanDetourCheck]): after a route is shown, on the thread nobody waits for. */
    private val detourCheck = PlanDetourCheck(scope, { planRoute.threads.background }, main)

    /** A new run: the older detour check stops at once and its result goes. */
    override fun newRunStarts() = detourCheck.stop()

    /** The detours of the route now on the map; none while it is calculated or beside a failed leg (the more serious line). */
    fun detours(): List<PlanDetour> =
        if (planRun.routing || recalcHost.routeError != null) emptyList() else detourCheck.detoursFor(recalcHost.route, planDoc.points)

    /** What a hold and a tour start reach through [PlanRunSlice.besideRoute]; handed over when a check or the settling starts. */
    private val besideRoute = object : BesideRoute {
        /** A hold's measure has the router first; when it is over, a check it stopped looks again at the same route. */
        override fun holdMeasures(running: Boolean) {
            if (running) detourCheck.pause() else if (detourCheck.takePaused()) checkDetours(recalcHost.planResult)
        }
        /** A tour starts (TourSession: "Los geht's", Navigate): the detour check and the settling end now – its re-route needs the router. */
        override fun stop() {
            detourCheck.stop()
            if (settleJob.get()?.isActive == true) Problems.trace("routing", "Settling stopped: a tour began")
            stopSettle()
        }
    }

    /**
     * The detours for the reach line of a point the T level does not reach ([reach] a level fix): null while the check for
     * the route on the map still runs – that line names the detour in its final words, so it waits instead of showing
     * „② erst ab T2 erreichbar“ first and changing a second later („Nothing flashes“, captain). Else [detours].
     */
    fun reachDetours(reach: PlanReach?): List<PlanDetour>? =
        if (reach?.fix !is PlanReach.Fix.Level || planRun.routing || recalcHost.routeError != null) detours()
        else detourCheck.settledFor(recalcHost.route, planDoc.points)

    /** The plan sheet's red line for a detour ("② macht 4,2 km Umweg"), null = none. */
    fun detourText(): String? = PlanGaps.detourText(detours())

    /** What a tap on that line shows: the drawn route around the point. */
    fun detourWay(): List<GeoPoint>? = detours().firstOrNull()?.way

    /**
     * Looks for a detour the T level causes, once this run's [routed] result is the one on the map, in Plan only: no routing
     * beside a tour (its re-route needs the router) or a multi-day overview, none after a failed leg.
     */
    private fun checkDetours(routed: PlanResult?) {
        val res = recalcHost.planResult ?: return
        if (routed == null || res.route.legs !== routed.route.legs) return // superseded: not this run's result
        if (recalcHost.mode != AppMode.PLAN || recordingClient.state.value != null || recalcHost.multiDayOverview) return
        if (recalcHost.routeError != null || res.points != planDoc.points.toList()) return
        planRun.besideRoute = besideRoute
        detourCheck.start(res, recalcHost.planReach) { planRoute.routingEngine() }
    }

    // the support points' run: after the result is taken (posted), from the pieces just cut – nothing routed
    override fun supportsAdded() { scope.launchSafe("app", "supports", main) { recalc() } }

    fun recalc() {
        val run = begin() ?: return
        val gen = run.gen
        // the wait window's „etwa 1–2 min“: the legs still to route on this phone (RouteCost)
        RouteEstimate.set(gen, try { planRun.routeRun.longRule.runS(run.pts, run.act) } catch (e: Exception) {
            Problems.warn("routing", "Route #$gen: no search estimate for the wait window", e); null
        })
        // begin() made it just now; never null – if it were, the run would stay "calculating" unseen
        val cancel = planRun.routeCancel ?: run { Problems.error("routing", "Route #$gen: no cancel signal after the head – not routed"); return }
        routeJob = scope.launchSafe("app", "recalc") {
            delay(150) // debounce quick taps
            // the Cancel button appears only when it takes a while (no flicker for normal routes)
            val slowTimer = launch { delay(ROUTING_SLOW_MS); slow(gen) }
            // the wait bar within a leg (owner): the router's search, polled off the main thread
            val planThread = java.util.concurrent.atomic.AtomicReference<Thread?>(null)
            val bar = WaitBar()
            val poll = launch(default) {
                while (isActive) {
                    delay(WAIT_POLL_MS)
                    val t = planThread.get() ?: continue
                    val legs = planRun.routeProgress ?: continue
                    val barShare = bar.next(legs.first, legs.second, searchProgress.of(planRoute.engine, t))
                    withContext(main) { share(gen, barShare) }
                }
            }
            var planner: Planner? = null
            var reach: PlanReach? = null
            var reachBusy = false
            val result = withContext(routingDispatcher) {
                exceptions {
                    PlanRecalcState.route(run, planRoute.routingEngine(run.trails), planRoute.legCacheOf(run.trails), cancel,
                        progress = { done, total -> planThread.set(Thread.currentThread()); showProgress(gen, done, total) },
                        onPlanner = { planner = it })
                }.also { r ->
                    // a stop not reached: what does reach it ("② erst ab T2 erreichbar") – only the missing piece,
                    // after the plan route, on the same thread; the next edit cancels it with the route ([cancel])
                    r.getOrNull()?.result?.gaps?.firstOrNull()?.let { g ->
                        reach = PlanRecalcState.findReach(g, run.act, run.level, cancel, { planRoute.routingEngine(run.trails) }, elapsedMs) { reachBusy = true }
                    }
                }
            }
            slowTimer.cancel(); poll.cancel(); legsRouted() // every leg routed: the wait window checks the route (RouteShares)
            // the corridor work of a result off the main thread
            val post = result.getOrNull()?.let { r -> withContext(default) { mapData.postRoute(r.result.route, run.pts, run.act) } }
            val shown = result.map { untilDataIsHere(it.result, post) }
            val waits = shown.getOrNull() !== result.getOrNull()?.result
            taken(run, shown, reach.takeUnless { waits }, planner?.describeTries()?.takeIf { it.isNotEmpty() }, post, isActive)
            if (waits) return@launchSafe // the run after the data checks what it finds
            checkDetours(result.getOrNull()?.result) // after the route is on the map: it never waits for this
            if (reachBusy) result.getOrNull()?.result?.let { reachWhenFree(run, it, cancel) }
            // a run that really routed and whose route is the plan's now (not superseded, not the stored line kept, not the settling)
            result.getOrNull()?.result?.takeIf { isActive && recalcHost.route === it.route }?.let { notWorkedOutTaken(it.route) }
        }
    }

    // ---------------- legs not worked out (route-not-ready rule 2, captain) ----------------

    /** The plan screen's tries of legs not worked out: the same class the planner page holds (`WebApi`), one per plan screen. */
    private val notRoutedRetry = NotRoutedRetry()

    /**
     * Legs not worked out, tried once more by itself and failed again: the sheet's red line „Route von Punkt 1 bis Punkt 2
     * konnte nicht berechnet werden.“ with „Route erneut berechnen“ (owner). Also when the silent try did not come
     * to run (a cancel): the line is there then, and nothing runs without the user.
     */
    val retryAsk: Boolean get() = asked || (retryFor != null && recalcHost.route === retryFor && !retrying)
    private var asked by mutableStateOf(false)

    /** The route whose legs not worked out get the one silent try ([com.onpath.app.routing.NotRoutedRetry.Step.AGAIN]). */
    private var retryFor by mutableStateOf<PlannedRoute?>(null)
    /** The silent try waits for the router to be free. */
    private var retryWaiting by mutableStateOf(false)

    /**
     * The one silent try waits for the router or runs: the sheet shows the normal calculating state – no red line, no
     * numbers (owner: „Entweder es hat geklappt oder nicht“); only a second failure shows the line ([retryAsk]).
     */
    val retrying: Boolean get() = retryFor != null && recalcHost.route === retryFor && (retryWaiting || planRun.routing)

    /** „Route erneut berechnen“ pressed: that run is the one more try ([com.onpath.app.routing.NotRoutedRetry.userAsked]). */
    fun retryAsked() {
        notRoutedRetry.userAsked(); asked = false; retryFor = null
        Problems.trace("routing", "Legs not worked out: the user asked to try again")
        recalc()
    }

    /** What the shared retry says after a run's [route] became the plan's: nothing, once more by itself, or ask the user. */
    private fun notWorkedOutTaken(route: PlannedRoute) {
        val step = notRoutedRetry.after(route.notWorkedOut)
        asked = step == NotRoutedRetry.Step.ASK
        retryFor = if (step == NotRoutedRetry.Step.AGAIN) route else null
        if (step == NotRoutedRetry.Step.ASK) Problems.trace("routing", "${route.notWorkedOut.size} leg(s) not worked out twice – the sheet asks")
        if (step != NotRoutedRetry.Step.AGAIN) return
        // once more by itself when the router is free (rule 1: the user goes first) – for the route still on the map; an
        // edit's run meanwhile is the next try itself
        retryWaiting = true
        scope.launchSafe("app", "notRoutedAgain", main) {
            try {
                fun same() = recalcHost.route === route && !planRun.routing
                do delay(REACH_AGAIN_POLL_MS) while (!routerFree() && same())
                if (!same()) return@launchSafe
                Problems.trace("routing", "${route.notWorkedOut.size} leg(s) not worked out – routed once more by itself")
                recalc()
            } finally { retryWaiting = false }
        }
    }

    /**
     * The reach search gave way to a user route (rule 1): it runs once more when the router is free, for the route still on
     * the map – a newer run, a cancel or a reach already there and it is dropped. Until then the sheet shows the plain gap.
     */
    private fun reachWhenFree(run: Run, res: PlanResult, cancel: RouteCancel) {
        val g = res.gaps.firstOrNull() ?: return
        scope.launchSafe("app", "reachWhenFree", main) {
            fun same() = !cancel.isCancelled && recalcHost.route === res.route && recalcHost.planReach == null
            while (true) {
                do delay(REACH_AGAIN_POLL_MS) while (!routerFree() && same())
                if (!same()) return@launchSafe
                var busy = false
                val r = withContext(routingDispatcher) {
                    PlanRecalcState.findReach(g, run.act, run.level, cancel, { planRoute.routingEngine(run.trails) }, elapsedMs) { busy = true }
                }
                if (!same()) return@launchSafe
                if (!busy) { recalcHost.planReach = r; return@launchSafe }
            }
        }
    }

    /**
     * From the planning thread ([Planner]'s progress): the wait card's legs done / to route – only while
     * the run [gen] is the current one.
     */
    private fun showProgress(gen: Int, done: Int, total: Int) {
        scope.launchSafe("app", "showProgress", main) { progress(gen, done, total) }
    }

    /**
     * Like runCatching, but only for exceptions (a cancellation goes on to the coroutine, an Error
     * (OutOfMemoryError) is not taken for a failed route.
     */
    private inline fun <T> exceptions(block: () -> T): Result<T> = try { Result.success(block()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
}
