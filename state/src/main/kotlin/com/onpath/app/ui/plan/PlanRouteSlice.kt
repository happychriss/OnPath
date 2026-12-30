package com.onpath.app.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.AppSettings
import com.onpath.app.data.LegFiles
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.PlanStatus
import com.onpath.app.domain.RouteSpot
import com.onpath.app.domain.RouteWarnings
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.domain.plan.RunCause
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.RouteItems
import com.onpath.app.rides.RideChoice
import com.onpath.app.rides.RideView
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.LegCache
import com.onpath.app.routing.MarkedTrails
import com.onpath.app.routing.PlanResult
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.routing.RouteSummary
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.WayChoice
import com.onpath.app.routing.withTrails
import com.onpath.app.time.BreakDetector
import com.onpath.app.time.Factors
import com.onpath.app.time.PlanTimesStore
import com.onpath.app.time.RouteTimes
import com.onpath.app.time.TimeBreakdown
import com.onpath.app.time.TimeEstimate
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.TimeDetailsUi
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher

/**
 * The routing engine and where it comes from, as [PlanRouteSlice] asks for it. The app implements
 * it over `EngineProvider` / `RoutingFingerprint` / the routing data store (all Android-bound); tests pass a fake router.
 */
interface RouterPort {
    /** A new engine (the real offline router, or the straight-line stand-in when that cannot start: [isRealRouter] says which). */
    fun create(): RoutingEngine
    /** True when the engine [create] made last is the real offline router. */
    val isRealRouter: Boolean
    /** The routing fingerprint (BRouter, profiles, PLANNER_VERSION); may throw. */
    fun fingerprint(): String
    /** [fingerprint] for legs routed with the marked-trails level [trails] (a plan's own). */
    fun fingerprint(trails: Int): String = fingerprint()
    /** The folder of the stored legs ([LegFiles]). */
    val legsDir: File
    /** A tour runs or waits to be continued (LegFiles; asked rarely, on a routing thread). */
    fun tourOpen(): Boolean = false
    /** The version of one routing data part (a stored leg counts only with the same one). */
    fun partVersion(part: Rd5Parts.Part): String
}

/** The stored model times, as [PlanRouteSlice] reads and writes them (blocking, may throw; the app implements it over the time stores + TourDb). */
interface TimesStore {
    /** The stored points of tour [id]. */
    fun loadSegments(id: Long): List<List<TrackPoint>>
    /** The time groups stored with saved planned route [id] for [distanceM]; null = none. */
    fun planGroups(id: Long, distanceM: Double): DoubleArray?
    fun putPlanGroups(id: Long, distanceM: Double, groups: DoubleArray)
    /** The service's live summary of finished tour [id]; null = none stored. */
    fun tourTimes(id: Long): TourTimes?
}

/** What the slice remembers of the user's choice across app starts (the app: [com.onpath.app.data.Prefs]). */
interface PlanRoutePrefs {
    var activity: Activity
    var sac: Int
    /** The open plan's marked-trails level; null = not known (a plan from before: the device's). */
    var planTrails: Int?
        get() = null
        set(_) {}
    /** The T level the open plan was routed with ([sac] is the user's own choice, for new plans); null = not known. */
    var planSac: Int?
        get() = null
        set(_) {}
    /** A plan with points is stored: the next start brings it back. */
    val hasPlan: Boolean get() = false
}

/** What [PlanRouteSlice] reads of / asks from the rest of the app (main thread). */
interface PlanRouteHost {
    val settings: AppSettings
    /** The plan's route (the run's result; null = none yet); [PlanRouteSlice.retime] sets a re-timed one. */
    var route: PlannedRoute?
    /** The route is being calculated. */
    val routing: Boolean
    /** The question "Plan it anyway?" is open: its estimated duration, else null. */
    val longRouteAsk: Double?
    val mode: AppMode
    /** A tour is being recorded. */
    val touring: Boolean
    /** Plan the points again (the run). */
    fun recalc()
    /** Feeds one event to the route run (its effects are not used by the slice). */
    fun routeEvent(e: RouteRun.Event)
    fun refreshTours()
    /** "Activity set to … from the file" is over once the activity / T level changes again. */
    fun clearShownNote()
    /** The map shows all [points] and stops following. */
    fun showWhole(points: List<GeoPoint>)
}

/** The four single routing threads; the slice's owner closes them ([PlanRouteSlice.close]). Each does one thing at a time. */
class RoutingThreads(
    /** The plan run (nobody else's work queues behind it). */
    val routing: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
    /**
     * Routing nobody waits for at the screen (browser plans after a pairing, "Plan a route from it"): its own thread, so
     * the user's own plan never queues behind ten of them (review routing H1). BRouter itself runs one search at a time
     * (BRouterEngine.LOCK), so a plan edit waits at most for one search of this work, not all of it.
     */
    val background: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
    /**
     * The activity check's one row request (Navigate → activity icon): its own thread, so a plan edit never queues behind
     * it (field bug: six 15 s checks on [routing] held the plan up to ~90 s). BRouter's LOCK still
     * runs one search at a time; a new tap or closing the sheet terminates the check's search.
     */
    val check: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
    /**
     * A hold beside the plan measured on the paths (HoldPaths, owner „Always real paths“): its own thread, so
     * the measure never queues behind a plan run or background work (BRouter's LOCK still runs one search at a time – a
     * running plan run makes the measure wait, at most its time limit, then the straight lines decide).
     */
    val hold: ExecutorCoroutineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher(),
) {
    fun close() {
        routing.close()
        background.close()
        check.close()
        hold.close()
    }
}

/**
 * The plan's route, first half (the run itself – `recalc`, `perform`, long / slow / cancel,
 * routing data arrived – is in [PlanRunSlice] and the view model): the routing engine with its leg cache and threads, the
 * activity / T level the route is planned for, the model time estimate, and the route warnings. Constructed with the
 * view model (no work: nothing runs before the first call).
 */
class PlanRouteSlice(
    private val prefs: PlanRoutePrefs,
    private val router: RouterPort,
    private val times: TimesStore,
    private val host: PlanRouteHost,
    val threads: RoutingThreads = RoutingThreads(),
) {
    // ---------------- activity ----------------

    // Every app start begins with the last chosen activity and hiking level (owner; fresh install Hike T2) – except a plan
    // that comes back: it keeps the level it was routed with (Chriss' rule "no surprise": an opened T2 tour was routed
    // again as T3 after a restart). Opening a tour never changes the user's own level.
    var activity by mutableStateOf(prefs.activity)
    private var sacNow by mutableStateOf((if (prefs.hasPlan) prefs.planSac else null) ?: prefs.sac)
    var sac: Int
        get() = sacNow
        set(v) { sacNow = v; prefs.planSac = v }
    init { if (prefs.planSac != sacNow) prefs.planSac = sacNow } // a start without a plan: the level of an earlier one goes

    /**
     * „Markierten Wegen folgen“ of the open plan ([com.onpath.app.routing.MarkedTrails]; owner: it belongs to the plan,
     * like [activity] and [sac]): every request of the plan and its legs use it; a plan without one uses the device's.
     */
    val trails: Int get() = planTrails ?: deviceTrails

    /** „Fähren meiden“ of the open plan (owner: per plan, off by default) – part of its routing value [trails]. */
    val avoidsFerries: Boolean get() = MarkedTrails.avoidsFerries(trails)

    /** „Fähren meiden“ switched for the open plan: its own routing value, the route again (another value, other legs). */
    fun setAvoidFerries(on: Boolean) = setRouting(MarkedTrails.withFerriesAvoided(trails, on))

    /** „Wegwahl“ of the open plan ([WayChoice]; owner: per plan, off by default) – part of its routing value [trails]. */
    val asphalt: Int get() = WayChoice.asphalt(trails)
    val moreNature: Boolean get() = WayChoice.nature(trails)
    fun chooseAsphalt(level: Int) = setRouting(WayChoice.withAsphalt(trails, level))
    fun chooseNature(on: Boolean) = setRouting(WayChoice.withNature(trails, on))

    private fun setRouting(value: Int) {
        if (value == trails) return
        planTrails = value
        host.recalc()
    }

    /** The level the open plan brought along; null = none (a new plan, an old one): the device's setting. */
    @Volatile var planTrails: Int? = prefs.planTrails?.takeIf(MarkedTrails::isValid)
        set(v) { field = v; prefs.planTrails = v }

    /** What started the routing run: Cancel takes back only that ([RunCause]). */
    val runCauses = RunCause()

    /** The levels of plans that left the map in this run, newest last: Undo brings a plan back with its own ([planStepped]). */
    private val leftTrails = LinkedHashMap<List<GeoPoint>, Int?>()

    /** A new plan takes the place of [before] (Neu planen, a track's plan): it has no level of its own, the device's counts. */
    fun newPlan(before: List<GeoPoint>) {
        rememberTrails(before)
        planTrails = null
    }

    /** Undo / Redo went from [before] to [now]: another plan comes back with the level it had. */
    fun planStepped(before: List<GeoPoint>, now: List<GeoPoint>) {
        if (now.isEmpty()) { if (before.isNotEmpty()) newPlan(before); return }
        if (now !in leftTrails) return
        val back = leftTrails[now]
        rememberTrails(before)
        planTrails = back
    }

    private fun rememberTrails(points: List<GeoPoint>) {
        if (points.isEmpty()) return
        leftTrails.remove(points); leftTrails[points] = planTrails
        while (leftTrails.size > 8) leftTrails.remove(leftTrails.keys.first())
    }

    /**
     * The activity chosen in the picker: the route is planned again; Cancel while it is calculated puts the previous
     * activity back. [userChange] false: taken over from elsewhere (the service switched, the switch sheet) – Cancel
     * then only stops.
     */
    fun selectActivity(a: Activity, userChange: Boolean = true) {
        noteActivityChange(own = userChange)
        if (userChange) runCauses.activity(activityCause()) else runCauses.other()
        activity = a; prefs.activity = a; host.recalc()
        host.clearShownNote()
    }

    /** A stored activity name; null for none or an unknown / old one (expected: the caller falls back). */
    fun activityOrNull(name: String?): Activity? = com.onpath.app.debug.enumOrNull<Activity>(name, "app")

    /** Cause of an activity / T level change; a change still being calculated keeps the activity from before it. */
    private fun activityCause(): PlanStatus.Cause =
        runCauses.activityChange(PlanStatus.Cause.ActivityChange(activity, sac), previousStillOpen = host.routing || host.longRouteAsk != null)

    /** T level from the activity picker (Hike): remembered, the route is planned again at once. */
    fun selectSac(level: Int) {
        val l = level.coerceIn(1, 5)
        if (l == sac) return
        if (activity == Activity.HIKE) { noteActivityChange(own = true); runCauses.activity(activityCause()) }
        sac = l; prefs.sac = l; if (activity == Activity.HIKE) host.recalc()
        host.clearShownNote()
    }

    // ---------------- engine, leg cache ----------------

    @Volatile var engine: RoutingEngine? = null

    /**
     * Called (on the routing thread) right before the leg cache is cleared for a new engine: the idle settling (§8.15) stops
     * there – it routed on the old data. The cache's own epoch still catches a leg that is written in the gap.
     */
    @Volatile var beforeClear: (() -> Unit)? = null

    /**
     * The routing data changed (new or removed parts, an invalid engine): the engine goes and with it the trust in what is
     * routed on it right now – the settling stops and the cache's epoch moves on at once; the cache itself is cleared with the
     * next engine ([routingEngine]). Any thread.
     */
    fun dropEngine() { engine = null; beforeClear?.invoke(); legCache.newData() }

    /** A tour is being recorded (the idle settling does not run then). */
    val touring: Boolean get() = host.touring

    /** The router (on the routing thread); only a real one is kept, so a failed start is retried next time. */
    @Synchronized // two routing threads ([RoutingThreads.background]): one engine
    fun routingEngine(): RoutingEngine =
        routerEngine().withTrails(trails)

    /** [routingEngine] for a plan of another level than the open one (a synced route, a tour's plan); null = the device's. */
    fun routingEngine(level: Int?): RoutingEngine = routerEngine().withTrails(level ?: deviceTrails)

    /** „Markierten Wegen folgen“ in Settings: the level of a plan without its own. */
    val deviceTrails: Int get() = MarkedTrails.of(host.settings.markedTrails)

    /** What decides the open plan's line besides its points ([PlanDocument.profile]): activity, T level (hiking), marked-trails level. */
    fun profile(): String = "${activity.name}|${if (activity == com.onpath.app.routing.Activity.HIKE) sac else 0}|$trails"

    @Synchronized
    private fun routerEngine(): RoutingEngine =
        engine ?: router.create().also {
            // a new engine = new routing data (or a failed start): the legs of the old one are routed again
            if (router.isRealRouter) { engine = it; beforeClear?.invoke(); legs.clear() }
        }

    /**
     * Legs of earlier plan runs (owner, docs/design/long-bike-routes.md): an edit routes only the legs it
     * changed; the plan, the tour's follow line and browser plans share it. Cleared with the engine ([routingEngine]).
     */
    private val legs = LegCache(store = LegFiles(
        router.legsDir, fingerprint = ::legFingerprint,
        partVersion = { router.partVersion(it) }, tourOpen = router::tourOpen))

    /** [legs] of the open plan's level; another plan's: [legCacheOf]. */
    val legCache: LegCache get() = legs.withTrails(trails)
    fun legCacheOf(level: Int?): LegCache = legs.withTrails(level ?: deviceTrails)

    /**
     * The routing fingerprint (BRouter, profiles, PLANNER_VERSION) the phone routes with – stored legs ([legCache]'s
     * store, data/LegFiles) count only with the same one. Read on a routing thread at the first leg.
     */
    private fun legFingerprint(level: Int): String? =
        try { router.fingerprint(level) } catch (e: Exception) { // the router caches it per „Markierte Wege“ level
            Problems.warn("routing", "Routing fingerprint not computed – stored legs are routed again", e); null
        }

    /**
     * „Markierten Wegen folgen“ changed (Settings → Plan): the legs in memory were routed with the old level – they go
     * (stored legs carry the fingerprint, which holds the level), and the plan routes again with the new one.
     */
    fun markedTrailsChanged() {
        // as ever, the setting counts for the open plan too; the plan's „Fähren meiden“ and „Wegwahl“ stay
        val own = MarkedTrails.withLevelOf(trails, deviceTrails)
        planTrails = own.takeIf { it != MarkedTrails.level(own) }
        beforeClear?.invoke(); legs.clear()
        host.recalc()
    }

    // ---------------- time estimate (docs/design/time-estimate.md) ----------------

    /** Model times of saved planned routes, by tour id: (factors, stored distance) they were computed for → seconds. */
    val plannedTimes = java.util.concurrent.ConcurrentHashMap<Long, Pair<Pair<Factors, Double>, Double>>()

    /** The pace setting for planning with [a] (learning per tour only: nothing from earlier tours). */
    fun planFactors(a: Activity = activity): Factors =
        TimeEstimate.planFactors(a, host.settings)

    /** What makes the route's times – activity, T level, pace, marked trails: a change lets a multi-day tour's days follow its limits. */
    fun dayProfile(): String = "$activity|$sac|${planFactors()}|$trails"

    /** Route sheet ⋯ → Time details (debug view of the estimate); null = closed. */
    var timeDetails by mutableStateOf<TimeDetailsUi?>(null)

    /** [technical]: Settings → Diagnostics → Developer tools (formulas, tables); else the plain lines of sheet ⋯. */
    fun openTimeDetails(technical: Boolean = false) {
        val r = host.route ?: return
        val pace = TimeEstimate.pace(activity, host.settings)
        timeDetails = TimeDetailsUi(
            TimeBreakdown.of(r.points, activity, planFactors()),
            pace.label, pace.factor, technical,
        )
    }

    /**
     * The plan's time from OnPath's own model (time/RouteTimes), not the router's: the same number as the route list
     * and Navigate "to go" at the start. Moving time, rounded for display.
     */
    fun withModelTime(r: PlannedRoute, a: Activity, f: Factors): PlannedRoute =
        PlanResult.withModelTime(r, a, f)

    /**
     * The level of the plan sheet's difficulty badge for [r] ([com.onpath.app.routing.RouteSummary.rating] – the same call
     * as RouteBreakdown), stored with a saved route ([Tour.difficulty], owner: for sorting by difficulty later).
     * Only here, while the line still has its way details; null without a line or when it cannot be computed.
     */
    fun difficultyOf(r: PlannedRoute?, a: Activity): String? = r?.let {
        runCatching { RouteSummary.rating(a, it.distanceM, it.ascentM, it.points).level.name }
            .onFailure { e -> Problems.warn("plan", "Difficulty of a saved route not computed; stored as not known", e) }
            .getOrNull()
    }

    /** Times of a finished tour: the service's live summary, else recomputed from the stored points. */
    fun tourTimes(t: Tour): TourTimes? = try {
        val rides = t.rides // rides taken out (vehicle detection): moving time / breaks of what is left, not the service's live summary
        if (rides != null && rides.choice != RideChoice.AS_RECORDED)
            TourTimes.of(t.durationS, BreakDetector.breaksIn(
                RideView.keptSegments(times.loadSegments(t.id), rides)))
        else times.tourTimes(t.id)
            ?: TourTimes.of(t.durationS, BreakDetector.breaksIn(times.loadSegments(t.id)))
    } catch (e: Exception) {
        Problems.warn("time", "Times of a finished tour could not be computed; shown without", e)
        null
    }

    /** Pace or learned factors changed: new times for the plan and the route list (the route itself stays). */
    fun retime() {
        // a trip day's stand-in keeps the day's numbers, or none (field S10, rule 2) – never a time along its line
        host.route?.takeUnless { it.dayStandIn }?.let { host.route = withModelTime(it, activity, planFactors()) }
        host.refreshTours()
    }

    /** A planned route was saved as [id]: keep its model time per group (with way attributes) for the route list. */
    fun storePlanTimes(id: Long, r: PlannedRoute?, a: Activity) {
        if (r == null || r.points.size < 2) return
        try { times.putPlanGroups(id, r.distanceM, RouteTimes.of(r.points, a).groupTotals()) } catch (e: Exception) {
            Problems.warn("time", "Plan times not stored for a saved route; list time falls back to the stored points", e)
        }
    }

    /**
     * Planned routes and imported tracks without timestamps show the model time with the current pace (recomputed, the
     * stored time is ignored: one time model); recorded tours and timed imports as stored.
     */
    fun withModelTime(t: Tour): Tour {
        if (t.kind != TourKind.PLANNED && t.kind != TourKind.IMPORTED) return t
        // numbers not known yet (stored 0): no model time from a stand-in line (stops / thinned overview) – stays 0 = unknown
        if (t.numbersUnknown) return t
        // a trip as the browser worked it out (captain): its time is the sum of the planner's day times (DayFacts.timeS,
        // stored by PlanContent.numbers) – never a model time over the thinned overview line, until the phone routes it itself
        if (RouteItems.shownFacts(t) != null) return t
        val a = activityOrNull(t.activity) ?: Activity.HIKE
        val f = planFactors(a)
        val key = f to t.distanceM // an overwritten route has a new distance
        plannedTimes[t.id]?.takeIf { it.first == key }?.let { return t.copy(durationS = it.second) }
        if (t.kind == TourKind.IMPORTED) return try {
            val s = TimeEstimate.importedSeconds(times.loadSegments(t.id), a, f)
            plannedTimes[t.id] = key to s
            t.copy(durationS = s)
        } catch (e: Exception) {
            Problems.warn("time", "Model time of an imported track could not be computed; stored time shown", e)
            t
        }
        // stored at save with the way attributes; the stored points alone have none
        times.planGroups(t.id, t.distanceM)?.let { g ->
            val s = PlanTimesStore.seconds(g, f)
            plannedTimes[t.id] = key to s
            return t.copy(durationS = s)
        }
        return try {
            val pts = times.loadSegments(t.id).flatten().map { it.toGeo() }
            if (pts.size < 2) t else {
                val s = TimeEstimate.planSeconds(pts, a, f)
                plannedTimes[t.id] = key to s
                t.copy(durationS = s)
            }
        } catch (e: Exception) {
            Problems.warn("time", "Model time of a planned route could not be computed; stored time shown", e)
            t
        }
    }

    // ---------------- route warnings ----------------

    /**
     * "Route changed for gravel bike – please check": the activity / T level changed and the new route differs
     * noticeably ([RouteWarnings.changedNoticeably]). Stays until the amber line is tapped or the plan changes – never
     * dismissed by time.
     */
    var routeChangedNotice by mutableStateOf<String?>(null)
    /** The route before the activity / T level change whose result is still pending (null = none). */
    var activityBefore: PlannedRoute? = null
    /** The list of spots (tap on the amber line) is open. */
    var spotsOpen by mutableStateOf(false)
    /** The piece of route of the spot tapped in that list, drawn amber on the map; null = none. */
    var spotLine by mutableStateOf<List<GeoPoint>?>(null)
    var spotsMemo: Pair<Triple<List<GeoPoint>, Activity, Int>, List<RouteSpot>>? = null

    /**
     * An activity / T level change: the route before it is kept for the comparison ("New route for … – check it") –
     * not for the user's [own] choice in Plan with no tour running (owner: they changed it themselves).
     */
    fun noteActivityChange(own: Boolean) {
        routeChangedNotice = null
        if (!RouteWarnings.saysChanged(own, inPlan = host.mode == AppMode.PLAN, touring = host.touring)) {
            activityBefore = null; host.routeEvent(RouteRun.Event.CompareActivity(false)); return
        }
        if (activityBefore == null) activityBefore = host.route?.takeIf { !host.routing }
        host.routeEvent(RouteRun.Event.CompareActivity(activityBefore != null))
    }

    /** A plan edit (points changed): the "route changed" notice and its pending comparison go. */
    fun planChanged() {
        routeChangedNotice = null; activityBefore = null; host.routeEvent(RouteRun.Event.CompareActivity(false))
    }

    /** Spots worth knowing on the current route ([RouteWarnings.detect]); none while it is being calculated. */
    val routeSpots: List<RouteSpot>
        get() {
            val r = host.route?.takeIf { !host.routing } ?: return emptyList()
            val key = Triple(r.points, activity, sac)
            spotsMemo?.let { (k, v) -> if (k.first === key.first && k.second == key.second && k.third == key.third) return v }
            val v = try { RouteWarnings.detect(r.points, activity, sac) } catch (e: Exception) {
                Problems.warn("routing", "Route warnings could not be worked out; none shown", e); emptyList()
            }
            spotsMemo = key to v
            return v
        }

    /** The amber line of the plan sheet: spots on the way only (pushing, steps, above T, steep). */
    fun warningLineText(): String? = RouteWarnings.text(routeSpots, sac)

    /** How many hints the amber line sums up: the ⚠ count of the rolled-up sheet. */
    fun warningCount(): Int = RouteWarnings.count(routeSpots)

    /**
     * Grey INFO line "New route for … – check it": after an activity / T level change during a tour or from elsewhere
     * ([RouteWarnings.saysChanged]), or "Plan recalculated with newer map data – …".
     */
    fun routeChangedLineText(): String? = routeChangedNotice

    /** Tap on the "New route for …" line: it goes, the map shows the whole route. */
    fun tapRouteChangedLine() {
        routeChangedNotice = null
        val r = host.route ?: return
        host.showWhole(r.points)
    }

    /** Tap on the amber line: the notice goes; the list of spots opens (none: the map shows the whole route). */
    fun tapWarningLine() {
        routeChangedNotice = null
        if (routeSpots.isNotEmpty()) { spotsOpen = true; return }
        val r = host.route ?: return
        host.showWhole(r.points)
    }

    fun closeSpots() { spotsOpen = false }

    /** The view model's end: the routing threads stop with it. */
    fun close() = threads.close()
}
