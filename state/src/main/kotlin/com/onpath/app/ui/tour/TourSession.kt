package com.onpath.app.ui.tour

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.PlanCamera
import com.onpath.app.domain.PlanStart
import com.onpath.app.domain.plan.FollowHistory
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.recording.RecordingClient
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.PlanSize
import com.onpath.app.ui.Say
import com.onpath.app.ui.MapViewSlice
import com.onpath.app.ui.ShownTrack
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.app.ui.plan.PlanEditSlice
import com.onpath.app.ui.plan.PlanRouteSlice
import com.onpath.app.ui.plan.PlanRunSlice
import com.onpath.app.ui.routes.SaveSlice
import com.onpath.app.ui.routes.ToursStore
import com.onpath.strings.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What [TourSession] asks from the rest of the app (main thread). The names differ from the view model's functions on purpose
 * (`ViewModelInitOrderTest` follows every name an `init` can reach).
 */
interface TourSessionHost {
    /** The red error box's text (null = none): a failed start says "recording did not start" only when no box shows. */
    val errorCard: String?
    /** The plan's route (the run's result; null = none yet). */
    val route: PlannedRoute?
    /**
     * The plan points [route] was worked out for ([com.onpath.app.ui.plan.RoutedFor]); null while a run goes (the map still shows the
     * route from before the edit) or without a route. „Los geht's“ starts, checks and follows only a route of exactly these points.
     */
    val routedFor: List<GeoPoint>?
    /** Diagnosis only: why the route shown is not this plan's ([com.onpath.app.ui.plan.RoutedFor.why]); null = not known. */
    fun routeNotThePlansWhy(points: List<GeoPoint>): String? = null
    /** The track shown on the map (My routes); the start closes it ("followed" or "just record"). */
    var shown: ShownTrack?
    /** The location tracker has a fix (not the tour's last recorded point: the tracker's own value). */
    val hasGpsFix: Boolean
    /** `tapHoldHint = false; offlineInfo = false`: the two lines of the plan sheet that stay until the user acts. */
    fun clearHints()
    /** The map's own menus close when Navigate is entered: POI card, hold menus, point menu, first-point menu, highlight (not `followMe`). */
    fun closeMenusForNavigate()
    /** The tour's corridor of map areas and routing parts is asked for again, quietly ([line] is the plan's route, [last] its last point). */
    fun secureTourCorridor(line: List<GeoPoint>, last: GeoPoint?, activity: Activity)
    /**
     * Is a map or way of [line]'s whole margin missing on the phone? [done] on the main thread; cannot tell = true (the box, never a
     * silent start). What Plan's word top right already knows of this line answers at once, unless [fresh].
     */
    fun mapsMissing(line: List<GeoPoint>, activity: Activity, fresh: Boolean, done: (Boolean) -> Unit) = done(false)
    /** The margin's missing maps are asked for (a track's the first time, a route's that stopped again); from 300 MB the question first. */
    fun loadMissingMaps(line: List<GeoPoint>, activity: Activity) = Unit
    /** OnPath is on the screen (else behind another app or the lock screen). */
    val inFront: Boolean get() = true
    /** The missing maps are on their way now: not failed, not held, a network is there. */
    val mapsLoading: Boolean get() = true
    /** The tour started from behind although maps of the route are missing: a notification says so. */
    fun startedWithoutMaps() = Unit
    /** "Los geht's" was tapped: the voice loads now, the tour's first sentence is due as soon as it starts. */
    fun prepareVoice() = Unit
}

/**
 * The ONE box before the start (owner): straight parts in the route ([straight]) and / or maps still missing ([mapsMissing]);
 * neither: the start waits after its route changed – the box says that the track is recorded ([TourSession.waiting]).
 */
data class StartBox(val straight: Boolean, val mapsMissing: Boolean)

/**
 * The tour's session: the mode (Plan / Navigate) and what entering one does, Start ("Los geht's":
 * guards, what is followed, the service's START, the wait for its first state), Continue, the seven answers to the service's
 * questions, the start-up work (the left-over line, the mode flip, the check for an interrupted tour) and the two collectors of
 * the service's state (`startFailed`, `state`).
 *
 * The service is told only through [recording] (the commands of [tour] and the answers) and through [follow] (the follow files
 * and their command, rule 1). No `init`, no work in the constructor; [start] runs everything the view model's big
 * `init` does between `refreshTours()` and the tour's end collector, in that order: the first
 * pass of the `state` collector runs inline on `Main.immediate` during construction (paper risk 1) and the mode flip comes
 * after `recalc()` (risk 2: the initial mode is Plan).
 *
 * A failed start can show two boxes. A failing `findActiveRecording` at start is reported and read as "no active tour", `startModeKnown` is always set; each pass of the `startFailed` and `state` collectors is guarded – a throw is reported and the collector goes on (a failed activity switch is repeated by the next state, at most [MAX_SYNC_RETRIES] times in a row).
 */
class TourSession(
    private val plan: PlanDocument,
    private val planEdit: PlanEditSlice,
    private val planRun: PlanRunSlice,
    private val planRoute: PlanRouteSlice,
    private val save: SaveSlice,
    private val map: MapViewSlice,
    private val tour: TourController,
    private val follow: TourFollow,
    private val recording: RecordingClient,
    private val rows: TourRows,
    private val tours: ToursStore,
    private val followHistory: FollowHistory,
    private val host: TourSessionHost,
    private val say: Say,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val main: CoroutineDispatcher,
    /** How long Start waits for the service's first state before saying that recording did not start. */
    private val startTimeoutMs: Long = 6_000L,
    /** How long the start-up check waits for a service that restarts by itself (sticky) before it asks about the interrupted tour. */
    private val stickyWaitMs: Long = 1_500L,
) {
    private val activity: Activity get() = planRoute.activity
    private val sac: Int get() = planRoute.sac
    private val waypoints get() = plan.points
    private val route: PlannedRoute? get() = host.route
    /**
     * The route „Los geht's“ goes by: only one worked out for exactly the plan's points – while a run goes the start waits for it
     * ([PlanStart.WAIT_FOR_ROUTE], as without a line), never the route from before the edit (flow 6, captain).
     */
    private val startRoute: PlannedRoute? get() = route?.takeIf { host.routedFor == waypoints.toList() }

    /** The plan sheet's „Los geht's“ can navigate the route: it is one of exactly these points (else the button waits). */
    val startReady: Boolean get() = startRoute != null
    private val recState get() = recording.state
    private val followName: String? get() = follow.followName
    private val followLine: List<GeoPoint>? get() = follow.followLine
    private val followIsTrack: Boolean get() = follow.followIsTrack
    private var shown: ShownTrack?
        get() = host.shown
        set(v) { host.shown = v }
    private val errorCard: String? get() = host.errorCard
    private fun sayError(text: String, place: NoticePlace) = say.say(text, NoticeKind.ERROR, place)
    private fun routeEvent(e: RouteRun.Event) { planRun.routeEvent(e) }
    private fun followPlanned(checkNow: Boolean = false) = follow.followPlanned(checkNow)
    private fun followShown() = follow.followShown()
    private fun clearFollow() = follow.clearFollow()
    private fun planFollowed(planLine: List<GeoPoint>?): Boolean = follow.planFollowed(planLine)
    private fun planReplacesTrack(): Boolean = follow.planReplacesTrack()

    /** Plan (home) or Navigate; see AppMode and docs/requirements.md §7. */
    var mode by mutableStateOf(AppMode.PLAN)
    /**
     * Zoom the map takes when Navigate starts or locate is tapped in Navigate ([AppMode.navStartZoom],
     * [AppMode.locateZoom]); null once taken (then the user's zoom stays).
     */
    var navStartZoom by mutableStateOf<Double?>(null)
    /** A plan with legs the router could not find (drawn dashed): "Navigate anyway?" is open – while that is still so ([straightOpen]). */
    var straightAsk by mutableStateOf(false)
    /** The question still holds: the plan has straight parts now (its data may have come while it was open, Pixel). */
    val straightOpen: Boolean get() = straightAsk && planHasStraightLegs()

    /** The maps' part of the box (some are missing), and the route / track it was looked up for: another one closes it. */
    private var mapsAsk by mutableStateOf(false)
    private var mapsFor: Any? = null
    /**
     * The tap was on a route without straight parts: the service records since then ([RecordingClient.waitForMaps]) and the tour starts
     * by itself once the maps are there ([recheckMaps]). The service has to start with the tap: Android gives no recording to an app
     * that is behind the lock screen.
     */
    var waiting by mutableStateOf(false); private set
    /**
     * The route (or track, activity …) changed while the start waits: the recording goes on and belongs to the tour that starts next,
     * but nothing starts by itself any more. The box stays, so no recording runs unseen; „Los geht's“ starts, „Abbrechen“ drops it.
     */
    private var changed = false
    private var watchJob: Job? = null
    /**
     * What the start's check and box are about: a shown track by itself, a plan by its edits and what it is routed for – not the route
     * object or the points' snap, which a new routing (maps or ways arriving) replaces with the same plan (captain: the box hid, the
     * tap did nothing). An edit taken back with Undo is another plan here: the old tap's box and start do not come back.
     */
    private fun planKey(): Any = shown ?: listOf(plan.edits, activity, sac, planRoute.trails)
    private fun startKey(): Any? = shown ?: startRoute?.let { planKey() }
    /** The running map check before the start: a token of its own per tap, so an answer that never came blocks no later tap. */
    private var mapsChecking: Any? = null
    /** A map check before the start runs: the button says it is busy, a second tap asks again. */
    var startChecking by mutableStateOf(false); private set
    private var checkAt = 0L
    /** The clock of [checkStart] (tests set it). */
    var clock: () -> Long = System::currentTimeMillis
    /** A map check older than this (its own limit is 2 s) has hung: a new tap asks again. */
    private val CHECK_HANG_MS = 4_000L
    /** The box before the start; null = none. */
    val startBox: StartBox? get() {
        val maps = mapsAsk && recState.value == null && mapsFor == startKey()
        return if (straightOpen || maps || waiting) StartBox(straightOpen, maps) else null
    }

    /** „Los geht's“ in the box can be tapped: a changed plan's new route is there (or there is none to wait for). */
    val startBoxGoes: Boolean get() = startKey() != null || waypoints.size < 2

    /**
     * Before a tour starts on a route or a track (owner: „Wenn ich loslaufe, muss ich sicher sein“): straight
     * parts and maps of the whole margin. All fine → the start; else the box. Never holds a tour up: one tap more.
     */
    private fun checkStart() {
        aboutChanged()
        val of: Any? = startKey()
        val line = shown?.points ?: startRoute?.points
        val straight = shown == null && planHasStraightLegs()
        if (of == null || line == null || line.size < 2) { if (straight) straightAsk = true else startNavigation(force = true); return }
        // a tap while the check runs: it is checking (the button's spinner); one that did not answer in time blocks no later tap
        if (mapsChecking != null && clock() - checkAt < CHECK_HANG_MS) { Problems.trace("tour", "Los geht's: the map check still runs"); return }
        Problems.trace("tour", "Los geht's: maps of the route checked first" + if (mapsChecking != null) " (the last check did not answer – asked again)" else "")
        val token = Any()
        mapsChecking = token; startChecking = true; checkAt = clock()
        host.mapsMissing(line, activity, fresh = false) { missing ->
            if (mapsChecking !== token) return@mapsMissing // a newer tap asked again: its answer counts
            mapsChecking = null; startChecking = false
            if (recState.value != null) return@mapsMissing
            if (of != startKey()) { Problems.trace("tour", "Los geht's: the plan changed during the map check – checked again"); checkStart(); return@mapsMissing }
            straightAsk = straight; mapsAsk = missing; mapsFor = of; changed = false
            if (missing || straight) Problems.trace("tour", "Los geht's: box before the start (${if (missing) "maps missing" else ""}${if (missing && straight) ", " else ""}${if (straight) "straight parts" else ""})")
            if (missing) {
                if (!straight && !waiting) { waiting = true; recording.waitForMaps(activity.name, sac) }
                host.loadMissingMaps(line, activity)
                watchMaps()
            }
            if (!straight && !missing) startNavigation(force = true)
        }
    }

    /** Looks every [LOOK_MS] whether the tour can start, while the box is open or the start waits – in front and behind the lock screen. */
    private fun watchMaps() {
        watchJob?.cancel()
        watchJob = scope.launchSafe("tour", "wait for the route's maps") {
            val wait = MapWait()
            while (mapsAsk || waiting) {
                delay(LOOK_MS)
                try {
                    aboutChanged()
                    // a route being worked out (its maps just came) is on its way too; after a change nothing is waited for but the user
                    if (waiting && wait.over(clock(), host.inFront, changed || host.mapsLoading || startKey() == null)) startWithoutMaps() else recheckMaps()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Problems.error("tour", "A look at the route's maps before the start failed; the next one follows", e)
                }
            }
        }
    }

    /**
     * Everything came meanwhile: the box goes and the tour the user tapped for starts (owner: no second tap). A route with straight
     * parts, at the tap or since, has its own question first; Save's name dialog in front is not cut off.
     */
    private fun recheckMaps() {
        val of = mapsFor
        val line = shown?.points ?: startRoute?.points ?: return
        if (host.inFront && save.ask != null) return
        if (waiting && changed) { newRouteLook(of, line); return }
        if (waiting && !mapsAsk && !straightOpen) { startNavigation(force = true); return } // the straight parts were routed: nothing left to ask
        if (startBox?.mapsMissing != true) return
        host.mapsMissing(line, activity, fresh = true) { missing ->
            if (missing || startBox?.mapsMissing != true || mapsFor != of) return@mapsMissing
            if ((shown?.points ?: startRoute?.points) != line) return@mapsMissing // routed again meanwhile: the next look checks the new line
            mapsAsk = false
            when {
                shown == null && planHasStraightLegs() -> straightAsk = true
                waiting -> { Problems.trace("tour", "Los geht's: all maps are here – the tour starts"); startNavigation(force = true) }
                else -> Problems.trace("tour", "Los geht's: all maps are here, the straight parts were routed meanwhile – the route is the user's to check")
            }
        }
    }

    /** The changed route in the box: its missing maps load, its straight parts are said – the start is the user's. */
    private fun newRouteLook(of: Any?, line: List<GeoPoint>) = host.mapsMissing(line, activity, fresh = true) { missing ->
        if (!waiting || !changed || mapsFor != of || (shown?.points ?: startRoute?.points) != line) return@mapsMissing
        if (missing && !mapsAsk) host.loadMissingMaps(line, activity)
        mapsAsk = missing; straightAsk = shown == null && planHasStraightLegs()
    }

    /** The user is away and the maps do not come ([MapWait]), or the app is closed: the tour starts as with the box's own „Los geht's“. */
    private fun startWithoutMaps() {
        val missing = mapsAsk
        Problems.info("tour", "Los geht's: the app is away and the start still waits${if (missing) ", maps of the route are missing" else ""} – the tour starts")
        mapsAsk = false; straightConfirmed()
        if (missing) host.startedWithoutMaps()
    }

    /**
     * „Auf Karten warten“ (Chriss 2026-12-27): the route or track whose maps the user waits for in Plan, and that they are all here. No
     * tour begins by itself then; [mapsComplete] says it and the user starts. Another route, or any start, forgets it.
     */
    private var awaited by mutableStateOf<Any?>(null)
    private var awaitedHere by mutableStateOf(false)
    private var awaitJob: Job? = null

    /** „Karten vollständig“ is to be said: the user waited for them, the route is still the same, no tour runs. */
    val mapsComplete: Boolean get() = awaitedHere && awaited != null && recState.value == null && awaited == planKey()

    /** „Auf Karten warten“ in the box: it closes as with „Zurück zum Plan“, and Plan says when the maps are all here. */
    fun waitForMaps() {
        val of = mapsFor.takeIf { mapsAsk && it == planKey() }
        startCancelled()
        awaited = of ?: return
        awaitedHere = false
        Problems.trace("tour", "Los geht's: the user waits for the maps in Plan")
        awaitJob?.cancel()
        awaitJob = scope.launchSafe("tour", "wait in Plan for the route's maps") {
            while (awaited != null && !awaitedHere) {
                delay(LOOK_MS)
                try {
                    lookForAwaited()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Problems.error("tour", "A look at the maps the user waits for failed; the next one follows", e)
                }
            }
        }
    }

    private fun lookForAwaited() {
        aboutChanged()
        val of = awaited ?: return
        if (!host.inFront) return // nobody to tell; the first look after coming back says it
        val line = shown?.points ?: startRoute?.points ?: return
        host.mapsMissing(line, activity, fresh = true) { missing ->
            // routed again meanwhile: the next look checks the new line
            if (missing || awaited != of || of != planKey() || (shown?.points ?: startRoute?.points) != line) return@mapsMissing
            Problems.trace("tour", "All maps the user waited for are here")
            awaitedHere = true
        }
    }

    /** „Karten vollständig“ answered: „Los geht's“ is the plan sheet's own, „Später“ only closes it. */
    fun mapsCompleteAnswered(go: Boolean) { awaited = null; if (go) startNavigation() }

    /** What the box or the wait in Plan is about, as state: when it changes, [aboutChanged] forgets the tap – going back to the old choice starts nothing. */
    val startAbout: Any? get() = if (mapsAsk || waiting || awaited != null) planKey() else null
    fun aboutChanged() {
        if (awaited != null && awaited != planKey()) awaited = null
        if (!mapsAsk && !waiting || mapsFor == planKey()) return
        mapsAsk = false
        if (waiting) {
            Problems.trace("tour", "Los geht's: the route changed while the start waits – the recording goes on, the start is the user's")
            changed = true; straightAsk = false; mapsFor = planKey()
        }
    }

    /** „Los geht's“ in the box; a changed route is looked at first, as with the plan sheet's button. */
    fun startConfirmed() {
        if (waiting && !startBoxGoes) return
        if (waiting && startBox == StartBox(straight = false, mapsMissing = false)) { checkStart(); return }
        mapsAsk = false; straightConfirmed()
    }

    /** „Zurück zum Plan“, „Abbrechen“: stays in Plan, the loading goes on; what was recorded since the tap goes. */
    fun startCancelled() { mapsAsk = false; straightAsk = false; dropWait() }

    private fun dropWait() { if (waiting) { waiting = false; changed = false; recording.dropWait() } }

    /** The app is closed (swiped away) while the start waits: nobody can answer any more, the tour begins. */
    fun close() { aboutChanged(); if (waiting) startWithoutMaps() }

    private var startJob: Job? = null
    /** The start's reads of the active tour both failed: not known whether an interrupted tour waits ([readBeforeNewTour]). */
    private var activeUnread = false

    /**
     * The start-up work of the view model's big `init`, in its old order: the followed line left over with an empty plan, the
     * mode flip (after the view model's `recalc()` – the plan was routed as "in Plan"), the check for an interrupted tour, the
     * collector of the service's stop by itself, the collector of the service's state.
     */
    fun start() {
        // an empty plan with a followed line left and no tour in the database (Pixel: a blue line without points
        // that nothing could remove): the line goes – never while a tour is recording (the service may come back)
        if (waypoints.isEmpty() && followLine != null && !followIsTrack) scope.launchSafe("app", "start-up work") {
            val active = withContext(io) {
                runCatching { rows.findActiveRecording() != null }
                    .onFailure { Problems.warn("db", "Active tour not checked at start; the followed line stays", it) }.getOrDefault(true)
            }
            if (!active && waypoints.isEmpty() && recState.value == null && followLine != null && !followIsTrack) {
                Problems.trace("plan", "Empty plan, no tour: the followed line left from before is removed")
                clearFollow()
            }
        }
        // Set directly (enter() touches properties declared below); the check after the DB read
        // calls enter() and so also tells a running service which mode we are in.
        if (recording.state.value != null) mode = AppMode.NAVIGATE
        // no new tour until this check has decided (TourController.canStartNew); cleared whatever happens – a stuck
        // flag would refuse every tour for good
        tour.unfinishedPending = true
        scope.launchSafe("app", "start-up work", io) {
            try {
                // a read that fails is "no active tour found" (nothing is invented, nothing written) –
                // the start mode is entered and known all the same; a cancellation is not a failure
                var readFailed = false
                suspend fun readActive(what: String) = try {
                    rows.findActiveRecording().also { readFailed = false }
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive() // our own cancellation propagates; a stray one is a failure like any other (reported without the throwable: Problems drops cancellations)
                    Problems.error("app", "Active tour could not be read $what (stray cancellation); started as if none was found: ${e.message}")
                    readFailed = true; null
                } catch (e: Throwable) {
                    Problems.error("app", "Active tour could not be read $what; started as if none was found", e)
                    readFailed = true; null
                }
                var active = readActive("at start")
                val start = AppMode.onStart(recording.state.value != null, active != null)
                withContext(main) {
                    // the same order as always (enter, then known); a throwing enter is reported and the mode still becomes known
                    try {
                        enter(start)
                    } catch (e: CancellationException) {
                        currentCoroutineContext().ensureActive() // a stray cancellation is a failure like any other
                        Problems.error("app", "Entering the start mode failed (stray cancellation); the start mode is known all the same: ${e.message}")
                    } catch (e: Throwable) {
                        Problems.error("app", "Entering the start mode failed; the start mode is known all the same", e)
                    }
                    map.startModeKnown = true
                }
                // a read that failed once is tried again after the sticky wait, the start hold kept –
                // else a new tour would close the interrupted one as „done“ without its question (RecordingService START)
                val readAgain = active == null && readFailed && recording.state.value == null
                if (readAgain) {
                    delay(stickyWaitMs)
                    if (recording.state.value == null) active = readActive("again after ${stickyWaitMs} ms") // else the service owns its tour
                    if (active != null && recording.state.value == null) withContext(main) {
                        Problems.info("app", "Active tour read on the second try: Navigate and its question")
                        // guarded like the first `enter`: a throw here must not cost the question
                        try {
                            if (mode != AppMode.NAVIGATE) enter(AppMode.NAVIGATE)
                        } catch (e: CancellationException) {
                            currentCoroutineContext().ensureActive()
                            Problems.error("app", "Entering Navigate for the tour read again failed (stray cancellation); its question still comes: ${e.message}")
                        } catch (e: Throwable) {
                            Problems.error("app", "Entering Navigate for the tour read again failed; its question still comes", e)
                        }
                    }
                }
                if (active != null && recording.state.value == null) {
                    if (!readAgain) delay(stickyWaitMs) // the service may be restarting by itself (sticky)
                    if (recording.state.value == null) {
                        // drawn behind the question, so the user sees which tour it is (field bug: empty map)
                        val line = runCatching { tours.loadSegments(active.id).map { seg -> seg.map { GeoPoint(it.lat, it.lon) } } }
                            .onFailure { Problems.warn("db", "Track of the unfinished tour could not be read – not drawn", it) }
                            .getOrDefault(emptyList())
                        withContext(main) { tour.showUnfinished(active, line) }
                    }
                }
                // both reads failed: the next tour start reads once more first ([readBeforeNewTour])
                if (readFailed && recording.state.value == null) withContext(main) { activeUnread = true }
            } finally {
                withContext(NonCancellable + main) { tour.unfinishedPending = false }
            }
        }
        // The service stopped by itself (permission gone, foreground refused, database broken): say why, in the app too.
        scope.launchSafe("app", "start-up work") {
            recording.startFailed.collect { why ->
                // one pass is guarded – a throw is reported and the collector lives for the next failed start
                try {
                    if (why != null) {
                        recording.startFailedSeen()
                        if (waiting) { waiting = false; changed = false; mapsAsk = false; straightAsk = false }
                        // saying the reason fails: reported, and the mode step below still runs (never Navigate with no recording)
                        try {
                            sayError(why, NoticePlace.BACKGROUND)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Problems.error("app", "Saying why the recording could not start failed; the mode step still runs", e)
                        }
                        if (mode == AppMode.NAVIGATE) enter(AppMode.PLAN)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Problems.error("app", "Failed-start pass of the startFailed collector failed; the collector goes on", e)
                }
            }
        }
        // Re-routing (service): follow the line the service navigates now (new route taken / original again).
        scope.launchSafe("app", "start-up work") {
            var saveFailedShown = false
            var recordingSeen: Long? = null
            var syncRetries = 0 // resets of the activity mark in a row (a pass that ends without a throw sets it back to 0)
            recording.state.collect { st ->
                // one pass is guarded – a throw is reported, the next state repeats the work
                try {
                    if (st?.tourId != recordingSeen) {
                        followHistory.clear() // Undo brings back a followed route only within its own tour
                        if (st != null) Problems.trace("tour", "Tour ${st.tourId} recording (plan ${waypoints.size} points, " +
                            (if (followLine != null) "following ${followName ?: "a route"}" else "nothing followed") + ")")
                        else { Problems.trace("tour", "Tour $recordingSeen recording ended"); follow.guidanceEndedByEmptyPlan = false }
                        recordingSeen = st?.tourId
                    }
                    if (st?.saveFailed == true && !saveFailedShown) {
                        sayError(Txt.s(Res.string.msg_track_save_failing), NoticePlace.BACKGROUND)
                        saveFailedShown = true // after the call: a say that throws is tried again with the next state
                    } else if (st?.saveFailed == false) saveFailedShown = false
                    tour.onArrived(st?.arrived == true)
                    val n = st?.nav ?: run { follow.navActivitySeen = null; syncRetries = 0; return@collect }
                    if (n.version != follow.navVersion) { follow.navVersion = n.version; if (followLine != n.line) follow.lineFromService(n) }
                    follow.syncNavActivity(n.session)
                    syncRetries = 0
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Problems.error("app", "State pass of the recording-state collector failed; the collector goes on", e)
                    // syncNavActivity marks the activity as seen BEFORE it switches: a throw in the switch would never be tried
                    // again (same activity in every later state). Forget the mark so the next state repeats it – at most
                    // MAX_SYNC_RETRIES times in a row, so a throw that comes every time does not replan with every service tick.
                    if (syncRetries < MAX_SYNC_RETRIES) { syncRetries++; follow.navActivitySeen = null }
                }
            }
        }
    }

    // ---------------- modes: Plan <-> Navigate ----------------

    /** Switches mode; the recording goes on either way, only off-route checks pause in Plan. */
    fun enter(m: AppMode) {
        val was = mode
        mode = m
        host.clearHints()
        if (save.ask != null) save.cancel() // Save's dialog does not stay open behind another mode
        // the start zoom of Navigate, once per start (owner); the map takes it when it follows
        if (m == AppMode.NAVIGATE && was != AppMode.NAVIGATE) navStartZoom = AppMode.navStartZoom(activity)
        else if (m != AppMode.NAVIGATE) navStartZoom = null
        if (m == AppMode.NAVIGATE) planRun.besideRoute?.stop() // the tour's re-route needs the router
        // every entry into Navigate starts in the setting's orientation and follows (owner)
        if (m == AppMode.NAVIGATE) { host.closeMenusForNavigate(); if (was != AppMode.NAVIGATE) map.navigateEntered() else map.followMe = true }
        else {
            if (was == AppMode.NAVIGATE) map.navigateLeft()
            // walking direction up stays turned and following (until you edit or move the map); north up stops following
            map.followMe = map.headingUp && map.followMe && host.hasGpsFix
        }
        // Plan during a tour: the sheet is one row (tour status + Continue), the map free for holds (owner)
        if (m == AppMode.PLAN && was == AppMode.NAVIGATE) planEdit.planSize = PlanSize.ON_ARRIVAL
        // Navigate → Plan (also the end of a tour): the plan in front, not the position (owner, PlanCamera)
        if (m == AppMode.PLAN && was == AppMode.NAVIGATE && waypoints.isNotEmpty())
            map.showPlanWhole(if (recState.value == null) PlanCamera.Moment.TOUR_END else PlanCamera.Moment.FROM_NAVIGATE)
        if (recState.value != null) recording.navigating(m == AppMode.NAVIGATE)
    }

    /**
     * [recordOnly]: ☰ → "Nur aufzeichnen" (owner, flow map H1): a plain recording whatever the plan holds –
     * nothing is followed, the plan stays as it is.
     */
    fun startNavigation(force: Boolean = false, recordOnly: Boolean = false) {
        if (recState.value != null) { continueNavigation(force); return }
        // an interrupted tour still checked / asked about: its question decides first (TourController.canStartNew) –
        // nothing started, the plan untouched; the question shows or is already there
        if (!tour.canStartNew) { Problems.trace("tour", "Tour start held: an interrupted tour is still checked / asked about"); return }
        if (activeUnread) { activeUnread = false; readBeforeNewTour(force, recordOnly); return }
        awaited = null // a start answers the wait for the maps
        val s = shown
        if (!recordOnly) host.prepareVoice()
        if (!recordOnly && !force) { checkStart(); return }
        // diagnosis (captain): a route shown that the start does not go by – why, for the field log
        if (!recordOnly && s == null && route != null && startRoute == null)
            Problems.warn("tour", "Los geht's: the route shown is not the plan's (${waypoints.size} points): ${host.routeNotThePlansWhy(waypoints.toList()) ?: "reason not known"}")
        // PlanStart: the sheet's button says "Start recording" exactly when nothing is followed here
        when (if (recordOnly) PlanStart.RECORD_ONLY else PlanStart.of(trackPoints = s?.points?.size, hasRoute = startRoute != null, pointCount = waypoints.size)) {
            PlanStart.FOLLOW_TRACK -> { followShown(); s?.points?.takeIf { it.size >= 2 }?.let { host.secureTourCorridor(it, it.last(), activity) }; shown = null }
            PlanStart.NAVIGATE_PLAN -> { followPlanned(); secureTourCorridor(); save.atTourStart() }
            // the button waits for the line; reached anyway: record (a tour is never refused), nothing followed.
            // A shown track without a line closes, like ☰ → Start recording.
            PlanStart.WAIT_FOR_ROUTE, PlanStart.RECORD_ONLY -> { clearFollow(); shown = null }
        }
        planRun.besideRoute?.stop() // the tour's re-route needs the router
        startRecording()
        // Navigate only once the service really records (R-01): a refused foreground service, a missing
        // permission or a broken database must not leave the user in Navigate with nothing being recorded.
        startJob?.cancel()
        startJob = scope.launchSafe("app", "startNavigation") {
            val started = withTimeoutOrNull(startTimeoutMs) { recording.state.filterNotNull().first() } != null
            if (started) enter(AppMode.NAVIGATE)
            else if (errorCard == null) sayError(Txt.s(Res.string.msg_recording_not_started), NoticePlace.MAP)
        }
    }

    /**
     * Both start reads failed (see the start-up work): before a new tour – whose START closes an
     * interrupted one as „done“ (`finishOtherActive`) – the active tour is read once more, the start hold kept. Found → Navigate
     * and its question, no START; none, or the read fails again → the tour starts (a tour is never refused).
     */
    private fun readBeforeNewTour(force: Boolean, recordOnly: Boolean) {
        tour.unfinishedPending = true
        scope.launchSafe("app", "read the active tour before a new tour", io) {
            try {
                val t = try { rows.findActiveRecording() } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    Problems.error("app", "Active tour could not be read before a new tour (stray cancellation); the tour starts: ${e.message}"); null
                } catch (e: Throwable) { Problems.error("app", "Active tour could not be read before a new tour; the tour starts", e); null }
                val line = if (t == null) emptyList() else runCatching { tours.loadSegments(t.id).map { seg -> seg.map { GeoPoint(it.lat, it.lon) } } }
                    .onFailure { Problems.warn("db", "Track of the unfinished tour could not be read – not drawn", it) }.getOrDefault(emptyList())
                withContext(main) {
                    tour.unfinishedPending = false
                    if (t != null && recording.state.value == null) {
                        Problems.info("app", "Active tour found before a new tour: its question instead of the start")
                        try { if (mode != AppMode.NAVIGATE) enter(AppMode.NAVIGATE) } catch (e: CancellationException) {
                            currentCoroutineContext().ensureActive(); Problems.error("app", "Entering Navigate for the tour found failed (stray cancellation): ${e.message}")
                        } catch (e: Throwable) { Problems.error("app", "Entering Navigate for the tour found failed; its question still comes", e) }
                        tour.showUnfinished(t, line)
                    } else startNavigation(force, recordOnly)
                }
            } finally {
                withContext(NonCancellable + main) { tour.unfinishedPending = false }
            }
        }
    }

    /**
     * A tour starts on the plan's route (F-OFF-02 "started route", owner: "new route – even without signal"): map areas
     * and routing parts of its corridor (hike 10 km, bike 20 km either side – OfflineCorridor) still missing – loading
     * cancelled, server failed, waited – are asked for again, quietly (background chip; Wi-Fi-only rule as for the plan).
     * Geometry off the main thread.
     */
    private fun secureTourCorridor() {
        val line = startRoute?.points?.takeIf { it.size >= 2 } ?: return
        val pts = waypoints.toList()
        host.secureTourCorridor(line, pts.lastOrNull(), activity) // a round trip closes at its ①
    }

    private fun planHasStraightLegs(): Boolean =
        (!followIsTrack || planReplacesTrack()) && waypoints.size >= 2 && startRoute?.legs?.any { it.straight || it.direct } == true // a direct line counts (captain: the same question)

    /** The user wants to navigate the plan although parts of it are straight lines. */
    fun straightConfirmed() { straightAsk = false; startNavigation(force = true) }

    /**
     * Back to Navigate while a tour runs (no new recording). The plan's waypoints are **not** changed (owner):
     * when the plan was edited, its route becomes the new navigation session; otherwise the running session (and a
     * new route already taken) stays. Either way the service checks the next fix at once and, when the user is away
     * from the line, asks the same "Take new route / Keep original" question as when leaving the route.
     */
    fun continueNavigation(force: Boolean = false) {
        if ((!followIsTrack || planReplacesTrack()) && waypoints.size >= 2) {
            val planLine = if (planRun.routing) null else route?.points
            // an edited plan with straight legs would become the navigated line: ask first (same as Start)
            if (!force && planLine != null && !planFollowed(planLine) && planHasStraightLegs()) { straightAsk = true; return }
            when {
                planLine != null && !planFollowed(planLine) -> followPlanned(checkNow = true)
                planRun.routing -> { routeEvent(RouteRun.Event.FollowNext) } // follows the plan when the result is there
                else -> checkNow()
            }
        } else checkNow()
        enter(AppMode.NAVIGATE)
    }

    private fun checkNow() {
        if (recState.value != null && followLine != null) recording.checkNow()
    }

    /** The slide switch in Navigate. Recording continues. */
    fun switchToPlan() = enter(AppMode.PLAN)

    /** The service gets its START: the tour follows what [startNavigation] decided. */
    fun startRecording() {
        Problems.trace("tour", "Tour start (${activity.name}, plan ${waypoints.size} points, " +
            (if (followLine != null) "following ${followName ?: "a route"}" else "nothing followed") + ")")
        waiting = false; changed = false; mapsAsk = false
        tour.start(activity.name, sac)
        // no followMe here: in Plan it briefly turned the map with the compass before Navigate took over (owner:
        // the map never turns by itself) – entering Navigate starts the following
    }

    /** Off-route question in Navigate: take the new route the service found. */
    fun takeNewRoute(questionId: Int) = recording.takeRoute(questionId)

    /** "Off route – re-plan?" in Navigate – Yes: take the new route via the stop in question. */
    fun takeViaRoute(questionId: Int) = recording.takeVia(questionId)

    /** Off-route question in Navigate: keep following the original route. */
    fun keepOriginalRoute(questionId: Int) = recording.keepRoute(questionId)

    /** "Route starts 31 km away" (never on the route yet) – Guide me: a route from here via the start and all points. */
    fun leadToStart(questionId: Int) = recording.leadThere(questionId)

    /** "Route starts 31 km away" – Just record: quiet until the route is reached. */
    fun justRecord(questionId: Int) = recording.justRecord(questionId)

    /** "Route starts 630 km away" – Cancel while the way there is searched: back to the same question. */
    fun cancelLead(questionId: Int) = recording.cancelLead(questionId)

    /** "Du stehst mitten auf der Route" – Hier einsteigen: start here, the points before count as passed (owner). */
    fun joinHere(questionId: Int) = recording.joinHere(questionId)

    /** OK on "No way to the route found – recording continues". */
    fun leadFailedOk(questionId: Int) = recording.leadFailedOk(questionId)
}

/** The look at the missing maps before the start. */
private const val LOOK_MS = 2_000L

/** How often in a row a failed activity switch of the state collector is repeated by the next state (then quiet until a pass succeeds). */
internal const val MAX_SYNC_RETRIES = 3
