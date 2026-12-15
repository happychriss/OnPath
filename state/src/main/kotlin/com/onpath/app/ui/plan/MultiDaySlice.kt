package com.onpath.app.ui.plan

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import com.onpath.app.cells.CellId
import com.onpath.app.cells.TourCorridor
import com.onpath.app.data.Geo
import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.domain.plan.DayFollow
import com.onpath.app.domain.plan.DayPart
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.AnchorProfile
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.SharedPlan
import com.onpath.app.domain.AppMode
import com.onpath.app.ui.DayHeadUi
import com.onpath.app.ui.MultiDayFlow
import com.onpath.app.ui.MultiDayPrefs
import com.onpath.app.ui.TourMapAreas
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.cells.MapCells
import com.onpath.app.ui.routes.ToursStore
import com.onpath.app.ui.routes.PlannedRow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext
import com.onpath.strings.msg_route_save_failed
import com.onpath.strings.multiday_own_tour
import com.onpath.strings.multiday_own_tour_activity
import com.onpath.strings.multiday_own_tour_level
import com.onpath.strings.multiday_own_tour_trails

/**
 * What [MultiDaySlice] asks of the rest of the app (main thread unless it says otherwise). The names differ from the view
 * model's functions on purpose (`ViewModelInitOrderTest` follows every name an `init` can reach).
 */
interface MultiDayHost {
    /** Plan or Navigate. */
    val mode: AppMode
    /** The plan's route (the run's result; null = none yet). */
    val route: PlannedRoute?
    /**
     * The plan points [route] was computed for – the last run's result while no run is going; null = none (routing, a stand-in,
     * an older route still shown). The changed day's own numbers count only for a route of exactly the plan's points ([ownDayLine]).
     */
    val routedFor: List<GeoPoint>?
    /** A tour records (the service has a state). */
    val touring: Boolean
    /** The map areas ([MapCells.tourCells] kept after a restart, [MapCells.unmetered]); the app's lazy, first read where the old code read it. */
    val cells: MapCells
    /** The name of a plan point (stop name: the point's own, the search's); null = none. */
    fun placeNameOf(p: GeoPoint): String?
    /** My routes opens with the day sheet of the multi-day route [id] (a day whose state was lost, MD-2). */
    fun showDays(id: Long)
    /** My routes' list is read again. */
    fun reloadTourList()
    /** The dialog that reports a failed save (until OK). */
    fun showSaveProblem(text: String)
    /** The backup is told that tour [id] changed. */
    fun tourChanged(id: Long)
    /** The browser sync is told. */
    fun syncChanged(why: String)
    /** The map areas along [line] ([MapDataFlow.tourMaps], blocking geometry – off the main thread); null = not worked out (reported). */
    fun tourMaps(line: List<GeoPoint>): TourMapAreas?
    /**
     * MD-11 ([MapDataFlow.loadTourMaps]): the opened [day]'s areas along [dayLine] load in the normal map loading window, the
     * [rest] of the trip along [line] in the background after them – with the usual Wi-Fi / mobile data handling.
     */
    fun loadTourMaps(day: List<CellId>, rest: List<CellId>, dayLine: List<GeoPoint>, line: List<GeoPoint>)
    /**
     * Trip [id] was changed and saved here while its line was the planner's (MultiDay.routePending): route it whole in the
     * background as a trip from the browser is (SyncedRoutingSlice.routeSyncedPlans, giving way – rule 1).
     */
    fun routeWhole(id: Long) = Unit
}

/**
 * Multi-day tours on the phone (docs/design/multi-day-tours.md, MD-0 … MD-11, owner 2026-11-28 „kristallklar“): the browser
 * plans the trip, the phone guides ONE day of it – never the whole plan. The view model's slice: a day picked in My routes' day
 * sheet is worked out along the trip's stored line ([prepareDay]) and, once My routes opened it as the plan, followed
 * ([followDay]) – its maps and those of every other day load at once (MD-11); every change of the day goes into the trip in
 * memory, Save writes the day into the trip while its start and goal stay (MD-3, [overwriteWhole]) – else Save makes a
 * standalone copy (MD-4, [leavesTrip] → SaveState); another day comes from Meine Touren → the trip's day sheet (MD-2; no „‹ Alle Tage“ on the phone, owner 2026-11-28 10:20); the recorded
 * tour remembers the day while its start and goal stay ([followedDay], MD-5). The state itself is [flow] ([MultiDayFlow]: the
 * trip, night marks by value, the followed day – kept in the prefs).
 *
 * Rebuild phase 2 piece 20: moved out of the app as it was; the view model's reads are [host] and the neighbour slices, the
 * tour database is [tours], the prefs are [prefs]. No work in the constructor but what [MultiDayFlow] has always done (it reads
 * its state from the prefs); [start] runs at the place the view model's last `init` called it before.
 */
class MultiDaySlice(
    /** The view model's plan (points, pins, saved link). */
    private val plan: PlanDocument,
    private val planRoute: PlanRouteSlice,
    private val tours: ToursStore,
    private val prefs: MultiDayPrefs,
    private val host: MultiDayHost,
    /** The view model's "saved as" (it also tells the running tour's plan copy). */
    private val setSaved: (String?, Long, List<GeoPoint>?) -> Unit,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val default: CoroutineDispatcher,
) {
    val flow = MultiDayFlow(prefs) { plan.savedId }
    private val activity get() = planRoute.activity
    private val sac get() = planRoute.sac
    private val waypoints get() = plan.points
    private val route get() = host.route
    private fun stopName(p: GeoPoint) = host.placeNameOf(p)

    /** The whole tour's save runs: a second tap on Save makes no second write. */
    private var savingWhole = false

    /** Called once at the view model's start (every property is set by then). */
    fun start() {
        // the plan's saved link and the router's snap reach the night marks (PlanDocument)
        plan.onLinked = flow::linked
        plan.onSnapped = { moves, runProfile -> flow.snapped(moves, runProfile) }
        // the kept multi-day map areas stay asked for after a restart (MapCells.tourCells)
        runCatching {
            host.cells.tourCells = prefs.multiDayMapCells.mapNotNull(CellId::parse).toSet()
        }.onFailure { Problems.warn("cells", "Kept multi-day map areas not restored – a plan change may drop their requests", it) }
        // every change of a followed day's plan goes back into the whole tour (any edit, Undo, the router's snap)
        scope.launchSafe("app", "multiDayWriteBack") {
            // the points and the detour points: "Ganz neu berechnen" (and its Undo) change only the latter
            snapshotFlow { waypoints.toList() to plan.anchorRev }.collect { (pts, _) -> flow.pointsChanged(pts, plan.pinned.toSet(), anchorsOf(pts), ::stopName) }
        }
        // a day of a tour whose followed-day state is gone: never a day saved over the tour; a whole trip kept as the plan: its day sheet
        reloadIfDayLost()
    }

    /** A whole trip kept as the plan by an older version (its overview): the day sheet to pick one day (MD-0 / MD-2). */
    private fun wholeTripAtStart() {
        val t = flow.tour?.takeIf { flow.overview } ?: return
        Problems.warn("plan", "Multi-day tour: the whole trip \"${t.name}\" is the plan (kept by an older version) – its day sheet opens")
        host.showDays(t.id)
    }

    /**
     * Robust first: after a restart the plan belongs to a saved multi-day tour but no followed day is known – its state was
     * unreadable ([MultiDayFlow.dayLost]) or is missing while the plan was opened as other points than the tour's (a day's).
     * A whole trip kept as the plan by an older version opens its day sheet ([wholeTripAtStart]).
     * Otherwise the plan is unlinked from the tour (it stays on the map as an unsaved plan – a Save makes a route of its own, never
     * a day saved over the whole tour) and the tour's day sheet opens to pick the day again (MD-2). Not during a recording
     * (the followed plan stays; Save's "changed elsewhere" check writes a copy then).
     */
    private fun reloadIfDayLost() {
        val id = plan.linkId
        if (flow.following || id < 0 || plan.points.size < 2) return
        val opened = plan.savedPoints?.map { it.lat to it.lon } ?: run { wholeTripAtStart(); return }
        scope.launchSafe("app", "multiDayReload") {
            val t = withContext(io) {
                runCatching { tours.getTour(id) }.onFailure { Problems.warn("db", "Saved route not read at the start – no multi-day check", it) }.getOrNull()
            } ?: return@launchSafe
            if (t.deletedMs != null) return@launchSafe
            if (!reloadsTour(flow.dayLost, flow.following, t.days != null, opened, t.waypoints.map { it.lat to it.lon })) { wholeTripAtStart(); return@launchSafe }
            if (host.touring) {
                Problems.warn("plan", "Multi-day tour: the followed day is unknown after the restart, a tour records – plan kept, Save writes a copy"); return@launchSafe
            }
            if (plan.linkId != id) return@launchSafe // another plan meanwhile
            Problems.warn("plan", "Multi-day tour: the followed day is unknown after the restart – the plan is unlinked from \"${t.name}\" (never a day saved over it), its day sheet opens")
            setSaved(null, -1L, null)
            host.showDays(t.id)
        }
    }

    /** A saved route was opened (the view model's openTour): the multi-day state follows it (a day's stand-in is no trip). */
    fun opened(t: Tour, pts: List<GeoPoint>) = flow.opened(t, pts)

    /** A whole trip is the plan (kept by an older version; no day picked) – the plan run treats its corridor as a tour's. */
    val overview: Boolean get() = flow.overview

    /** The plan's detour points when [pts] still are the plan's points (a collected change can be one step behind). */
    private fun anchorsOf(pts: List<GeoPoint>) = plan.anchorSet.takeIf { pts == waypoints.toList() }

    /** What Save stores as the days of [points] (a whole trip kept as the plan, [overview]); null for a normal plan or a followed day. */
    fun daysFor(points: List<GeoPoint>): MultiDay? = flow.daysFor(points)

    /** My routes (blocking, IO): "Karten fehlen" on a multi-day tour while map areas of its corridor are not on the phone. */
    fun withMaps(t: Tour): Tour = if (t.kind != TourKind.PLANNED || t.days == null || t.deletedMs != null) t
        else t.copy(mapsMissing = runCatching { host.tourMaps(tours.loadSegments(t.id).flatten().map { it.toGeo() })?.missing?.isNotEmpty() }
            .onFailure { Problems.warn("routes", "Maps of the multi-day tour ${t.id} not checked – no tag", it) }.getOrNull())

    // ---- one day of the trip becomes the plan (MD-2) ------------------------------------------------------------------

    /**
     * Day [n] of trip [tour], worked out along its stored [line] ([DayPick] made the same split for the sheet): [standIn] is the
     * day as a route My routes opens (its points with names, pins and detour points, linked to the trip; no days, no uuid – the
     * plan is the day, not the trip), [followDay] then ties it to the trip.
     */
    class DayStart(val tour: Tour, val whole: SharedPlan, val view: MultiDayFlow.DaysView, val part: DayPart,
                   val anchorProfile: AnchorProfile?,
                   /**
                    * What the day's stand-in shows until it is routed (field S10 2026-12-05, rule 2): the day's numbers as the day
                    * sheet shows them – the planner's ([com.onpath.app.plansync.RouteItems.shownFacts]) on a line that is no route
                    * of this phone, the phone's own along a line it routed; none where the day knows none.
                    */
                   val shown: com.onpath.app.routing.StoredLine.Day = com.onpath.app.routing.StoredLine.Day(null)) {
        /** The day's stretch of the trip's line (the stand-in's line until the run routes it; the camera). */
        val dayLine: List<GeoPoint> get() = view.line.subList(part.startLine.coerceIn(0, view.line.lastIndex),
            part.endLine.coerceIn(part.startLine.coerceIn(0, view.line.lastIndex), view.line.lastIndex) + 1)

        val standIn: Tour get() = tour.copy(
            waypoints = part.points.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, part.names[i]) },
            pinned = part.pinned, anchors = part.anchors, days = null, uuid = "", mapsMissing = null)
    }

    /** The trip as a plan (its points, pins, names, days, nights, detour points) with [act]: what its days are worked out for. */
    private fun wholeOf(t: Tour, d: MultiDay, act: com.onpath.app.routing.Activity): SharedPlan {
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        val names = t.waypoints.mapIndexedNotNull { i, w -> w.name?.takeIf { it.isNotBlank() }?.let { i to it } }.toMap()
        val anchors = t.anchors.filterKeys { it in pts.indices }
        return d.into(SharedPlan(pts, act, t.sac, t.pinned.filter { it in pts.indices }.toSet(), names, t.name, anchors = anchors, trails = t.trails))
    }

    /** What a trip's worked-out days depend on: the trip as a plan (with the activity), its stored line, the pace. */
    private data class TripKey(val id: Long, val whole: SharedPlan, val stored: List<GeoPoint>, val factors: com.onpath.app.time.Factors)

    /** The last trip whose days were worked out ([tripDays]); read and written on the background threads. */
    @Volatile private var tripView: Pair<TripKey, MultiDayFlow.DaysView>? = null

    /**
     * The days of trip [t] along its [stored] line for [act] with the pace [f] (blocking: off the main thread) – the day sheet's
     * rows ([com.onpath.app.ui.routes.DayPickSlice.open]) and the stretch every day opening cuts out ([prepareDay]). Worked out
     * once per trip version (field 2026-12-09, Pixel 7: a 33-day trip worked its whole line out again on every tap, 2.7 s): the
     * sheet does it when it opens, a tap on a day reuses it; any change of the trip (points, pins, names, days, nights, detour
     * points, activity, level, trails, line) or of the pace works it out anew. Null = no days / no line, or not worked out (reported).
     */
    fun tripDays(t: Tour, stored: List<GeoPoint>, act: com.onpath.app.routing.Activity, f: com.onpath.app.time.Factors): MultiDayFlow.DaysView? {
        val d = t.days ?: return null
        return tripDays(t, stored, wholeOf(t, d, act), f)
    }

    private fun tripDays(t: Tour, stored: List<GeoPoint>, whole: SharedPlan, f: com.onpath.app.time.Factors): MultiDayFlow.DaysView? {
        val key = TripKey(t.id, whole, stored, f)
        tripView?.let { (k, v) -> if (k == key) return v }
        // a trip not routed yet (its line = its stops): its days at the planner's day ends (field 2026-12-04, S10)
        val line = com.onpath.app.ui.routes.DayPick.daysLine(t, stored)
        if (line.size < 2 || whole.points.size < 2) return null
        val v = flow.compute(whole, line, f, line) ?: return null
        tripView = key to v
        return v
    }

    /**
     * My routes' day sheet: day [n] of [t] along its stored [line] – the trip as a plan (its points, pins, names, days, nights,
     * detour points), its days as the sheet shows them ([tripDays] – worked out once, when the sheet opened), the day's part.
     * Null when it cannot be worked out (reported) – the sheet says so in a line, never the whole trip as the plan (MD-0).
     */
    suspend fun prepareDay(t: Tour, stored: List<GeoPoint>, n: Int): DayStart? {
        fun no(why: String): DayStart? {
            Problems.warn("plan", "Day $n of the multi-day tour \"${t.name}\" not worked out: $why")
            return null
        }
        val d = t.days ?: return no("the route has no days")
        if (stored.size < 2 || t.waypoints.size < 2) return no("${stored.size} line point(s), ${t.waypoints.size} stop(s)")
        val act = planRoute.activityOrNull(t.activity) ?: planRoute.activity
        val f = planRoute.planFactors(act)
        return withContext(default) {
            runCatching {
                val unrouted = com.onpath.app.ui.routes.DayPick.unrouted(t, stored)
                if (unrouted) Problems.info("plan", if (com.onpath.app.ui.routes.DayPick.overviewLine(t))
                    "Multi-day tour \"${t.name}\" as the browser worked it out (its overview line, ${stored.size} points): day $n opened at the planner's day ends, routed as the plan"
                    else "Multi-day tour \"${t.name}\" not routed yet (its line = its ${t.waypoints.size} stops): day $n opened at the planner's day ends, routed as the plan")
                val whole = wholeOf(t, d, act)
                val v = tripDays(t, stored, whole, f) ?: return@runCatching no("its days not worked out along the line (${stored.size} stored points)")
                if (n !in 1..v.days.days.size) return@runCatching no("the trip has ${v.days.days.size} day(s)")
                val raw = DayFollow.part(whole, v.days, v.pointAt, v.line, n, n)
                    ?: return@runCatching no("the day has no stretch of its own on the line (${v.line.size} points for ${whole.points.size} stops)")
                // the day's points as a route opens them (lat / lon only): the plan and the followed day are the same values
                fun flat(p: GeoPoint) = GeoPoint(p.lat, p.lon)
                val part = raw.copy(points = raw.points.map(::flat), startAdded = raw.startAdded?.let(::flat), endAdded = raw.endAdded?.let(::flat))
                // the day sheet's numbers of this day (DayPick.withNumbers): on a line that is no route of this phone the planner's
                // where they still belong to the day, else none; along a routed line its own days
                val numbers = if (unrouted) com.onpath.app.plansync.RouteItems.shownFacts(t)?.takeIf { it.size == v.days.days.size }
                    ?.getOrNull(n - 1)?.let { com.onpath.app.routing.StoredLine.DayNumbers(it) }
                    else v.days.days[n - 1].let { com.onpath.app.routing.StoredLine.DayNumbers(it.distanceM, it.ascentM, it.descentM, it.timeS) }
                DayStart(t, whole, v, part, whole.anchors.takeIf { it.isNotEmpty() }?.let { AnchorProfile.of(act, t.sac) },
                    com.onpath.app.routing.StoredLine.Day(numbers))
            }.onFailure { Problems.warn("plan", "Day $n of the multi-day tour \"${t.name}\" not worked out", it) }.getOrNull()
        }
    }

    /**
     * The day [s] was opened as the plan (My routes' openTour of [DayStart.standIn]): it is followed now – tied to the trip for
     * Save (MD-3 / MD-4) and the recording (MD-5) – and the maps of ALL days of the trip load in the normal map loading window
     * (MD-11, owner 2026-11-28: „sonst übernachte ich auf einer Hütte im Nirvana und mir fehlt der nächste Tag“).
     */
    fun followDay(s: DayStart) {
        val pts = waypoints.toList()
        if (plan.linkId != s.tour.id || pts != s.part.points) {
            Problems.warn("plan", "Day ${s.part.first} of \"${s.tour.name}\" opened, but the plan is another one now – not followed"); return
        }
        flow.follow(s.tour, s.whole, s.view, s.part, s.whole.points, s.anchorProfile)
        loadAllMaps(s)
    }

    /**
     * MD-11 (Chriss 2026-11-29 19:50): the day's areas that are not on the phone load in the window, the rest of the trip in the
     * background – the days after it in their order, then those before it (kept after a restart).
     */
    private fun loadAllMaps(s: DayStart) {
        val line = s.view.line
        scope.launchSafe("app", "multiDayMaps") {
            val m = withContext(default) { host.tourMaps(line) } ?: return@launchSafe
            val dayMaps = withContext(default) { (1..s.view.days.days.size).map { n -> host.tourMaps(DayFollow.part(s.whole, s.view.days, s.view.pointAt, line, n, n)
                ?.let { p -> line.subList(p.startLine.coerceIn(0, line.lastIndex), p.endLine.coerceIn(p.startLine.coerceIn(0, line.lastIndex), line.lastIndex) + 1) }.orEmpty()) } }
            val perDay = dayMaps.map { it?.all.orEmpty() }
            if (perDay.all { it.isNotEmpty() }) { prefs.multiDayTripMaps = TripMaps.encode(s.tour.uuid, perDay); tripKept = s.tour.uuid to perDay }
            // the load order (Chriss 2026-12-09 „Alle Tage, mit Vorrang“): the open day, the days after it, then those before
            // it (TourCorridor.inDayOrder) – built from the days' own areas: the whole line's walk stops at 200 areas, a day's never
            val byDay = if (dayMaps.all { it != null }) TourCorridor.inDayOrder(dayMaps.map { it!!.missing }, s.part.first) else null
            val missing = ((byDay ?: emptyList()) + m.missing).distinct()
            if (missing.isEmpty()) return@launchSafe
            val (day, after) = withContext(default) {
                val end = s.part.endLine.coerceIn(0, line.lastIndex)
                host.tourMaps(s.dayLine)?.missing.orEmpty() to (if (byDay != null) emptyList() else host.tourMaps(line.subList(end, line.size))?.missing.orEmpty())
            }
            val rest = (after + missing).distinct() - day.toSet()
            Problems.info("cells", "Multi-day tour: day ${s.part.first} opened – ${day.size} area(s) waited for, ${rest.size} in the background (≈ ${m.bytes / 1_000_000} MB)" +
                if (byDay == null) "; a day's areas unknown – the rest in line order" else "")
            host.loadTourMaps(day, rest, s.dayLine, line)
            prefs.multiDayMapCells = prefs.multiDayMapCells + missing.map { it.id }
        }
    }

    /** The followed trip's map areas per day ([TripMaps], kept for a restart); null = no day of a trip is the plan, or not known. */
    val tripDays: List<List<CellId>>? get() = tripKept?.takeIf { flow.following && it.first == flow.day?.tour?.uuid }?.second
    private var tripKept by mutableStateOf(TripMaps.decode(prefs.multiDayTripMaps))
    /** The label top right for the trip ([TripMaps.of]); null = the route's own (MapScreen fills it now and then). */
    var tripMaps by mutableStateOf<TripMaps.Ui?>(null)

    /** A route that is no day of a trip was computed: the kept trip's other days stop loading (Chriss 2026-11-29, A). */
    fun otherRoute() {
        if (flow.following || prefs.multiDayMapCells.isEmpty()) return
        Problems.info("cells", "Another route is the plan: the trip's ${prefs.multiDayMapCells.size} map area(s) are no longer asked for")
        prefs.multiDayMapCells = emptySet()
        runCatching { host.cells.tourCells = emptySet() }.onFailure { Problems.warn("cells", "The trip's map areas stay asked for", it) }
    }

    fun dayLabel(): String? = flow.dayLabel()

    /**
     * The plan is one day of a saved multi-day route whose start and goal stayed ([MultiDayFlow.DayContext.endsKept]; MD-5,
     * owner 2026-11-28: points added / moved / deleted in between keep it, a moved start or goal drops it): its uuid and the
     * day – the recorded tour keeps them. A copy of the route ("Speichern als Kopie", a re-import, MD-4's own tour) gets a new
     * uuid: its days start unridden – on purpose.
     */
    fun followedDay(): Pair<String, Int>? = flow.day?.takeIf { flow.following && leaveReason() == null }
        ?.let { it.tour.uuid to it.part.first }

    /** Why a followed day no longer belongs to its trip ([leaveReason]). */
    enum class Leave { ENDS, ACTIVITY, LEVEL, TRAILS }

    /**
     * Why the followed day leaves its trip: its start or goal moved (MD-4, [Leave.ENDS] – said first when more changed), or the
     * plan's activity ([Leave.ACTIVITY]) or, hiking, its T level ([Leave.LEVEL]) is not the trip's (MD-12, owner's decision card
     * 2026-11-28 09:37: the phone never changes the whole trip's activity). Null = it still belongs to the trip (or no day).
     */
    fun leaveReason(): Leave? {
        val c = flow.day?.takeIf { flow.following } ?: return null
        return when {
            !c.endsKept(waypoints.toList()) -> Leave.ENDS
            activity != c.whole.activity -> Leave.ACTIVITY
            activity == com.onpath.app.routing.Activity.HIKE && sac != c.whole.sac -> Leave.LEVEL
            // „Markierten Wegen folgen“ like the T level (Chriss 2026-12-02 21:55: another level is a new route, the day its own tour)
            planRoute.trails != (c.whole.trails ?: planRoute.deviceTrails) -> Leave.TRAILS
            else -> null
        }
    }

    /**
     * A day is followed and leaves its trip ([leaveReason]): Save makes a standalone copy, the trip stays as it was – points,
     * activity, T level; the plan sheet says so before ([dayHeadUi]) and SaveState when it saves ([leavesTripNote]).
     */
    fun leavesTrip(): Boolean = leaveReason() != null

    /** The line that says why ([leaveReason]); null when the day still belongs to its trip. */
    fun leavesTripNote(): String? = when (leaveReason()) {
        Leave.ENDS -> com.onpath.strings.Txt.s(com.onpath.strings.Res.string.multiday_own_tour)
        Leave.ACTIVITY -> com.onpath.strings.Txt.s(com.onpath.strings.Res.string.multiday_own_tour_activity)
        Leave.LEVEL -> com.onpath.strings.Txt.s(com.onpath.strings.Res.string.multiday_own_tour_level)
        // Chriss 2026-12-02 22:15 („genau“): the level is changed for the whole trip in the planner
        Leave.TRAILS -> com.onpath.strings.Txt.s(com.onpath.strings.Res.string.multiday_own_tour_trails)
        null -> null
    }


    // ---- saving the whole tour while a day is the plan (#14) ------------------------------------------------------

    /**
     * ☰ Speichern / the tour start's save while a day is followed (MD-3: its start and goal stayed – SaveState asks
     * [leavesTrip] first and saves a standalone copy otherwise, MD-4): the whole tour with the day's change is written over
     * the saved tour (its line = the stored line with the day's new line spliced in), with its days, and synced like any
     * saved route (MD-8). False when no day is followed – the view model saves as always.
     */
    fun overwriteWhole(name: String, then: (() -> Unit)?): Boolean {
        val pts = waypoints.toList()
        flow.pointsChanged(pts, plan.pinned.toSet(), anchorsOf(pts), ::stopName) // the newest names and pins in too
        val c = flow.day?.takeIf { flow.following } ?: return false
        if (MultiDay.of(c.whole) == null) return false
        if (savingWhole) return true
        savingWhole = true
        // the trip's own profile (MD-12): Save over the trip only runs while the day's is the trip's ([leavesTrip]) – the phone
        // never changes the whole trip's activity or T level, and the trip's detour points stay as they are
        val act = c.whole.activity; val level = c.whole.sac; val f = planRoute.planFactors(act)
        // the day's line only from a route of exactly these points – never the route from before an edit still being calculated
        // (flow 6, 2026-12-05: the stored line ran through a deleted point); else its points, as without a route
        val routedDay = route?.takeIf { host.routedFor == pts }?.points?.takeIf { it.size >= 2 }
        val dayLine = routedDay ?: pts
        // its own numbers only from a computed route of exactly these points (rule 2, captain's review 2026-12-05)
        val ownLine = ownDayLine(route, host.routedFor, pts)
        if (routedDay != null && ownLine == null) Problems.info("plan", "Multi-day tour saved with day ${c.part.first} not fully routed for its points – that day has no numbers")
        scope.launchSafe("app", "saveWholeTour") {
            try {
                var pendingRoute = false
                var w = c.whole
                var pinned: Pair<SharedPlan, DayPart>? = null
                val ok = withContext(io) {
                    runCatching {
                        val storedTour = runCatching { tours.getTour(c.tour.id) }
                            .onFailure { Problems.warn("db", "The multi-day tour not read before saving – its grey day ends stay grey", it) }.getOrNull()
                        fun codeOf(p: SharedPlan): String? = storedTour?.let { base ->
                            com.onpath.app.plansync.RouteItems.planOf(base.copy(activity = act.name, sac = level,
                                waypoints = com.onpath.app.gpx.PlanGpx.stops(p.points) { p.names[it] }, pinned = p.pinned, anchors = p.anchors,
                                trails = p.trails ?: base.trails, days = MultiDay.of(p)))
                        }
                        // the day changed (its key – captain 2026-12-05): only then its two grey ends turn blue (owner 09:45); an Undo
                        // back to the day as opened, a rename or a point name leave them grey
                        val k = c.part.first - 1
                        DayFollow.pinIfChanged(storedTour?.let(com.onpath.app.plansync.RouteItems::planOf), codeOf(c.whole), c.whole, c.part)
                            ?.let { pinned = it; w = it.first }
                        val days = MultiDay.of(w) ?: error("the trip lost its days")
                        val stops = com.onpath.app.gpx.PlanGpx.stops(w.points) { w.names[it] }
                        val whole = wholeLine(c.tour.id, w.points, c.startAt, c.endAt, dayLine, act, f, c.wholeOpened?.size ?: c.whole.points.size, c.tour.days.overviewLine)
                        var (line, n, kept) = whole
                        // a browser trip (captain 2026-12-05, decision 7): every day whose key stayed keeps its numbers and its piece
                        // of the overview line; the changed day loses only its own and shows the phone's numbers of its routed day
                        // (never synced). No day left with numbers: the one fallback – routed whole in the background
                        val carried = kept?.days?.let { kd ->
                            codeOf(w)?.let(com.onpath.app.routing.PlanCode::dayKeys)?.let { keys ->
                                com.onpath.app.plansync.RouteItems.carryFacts(kd, keys, k, ownLine?.let { dayFacts(it, act, f) })?.let { (facts, own) ->
                                    days.copy(facts = facts, dayKeys = keys, ownDays = own, overviewLine = true)
                                }
                            }
                        }
                        val stored = when {
                            carried != null -> {
                                val fs = carried.facts.orEmpty()
                                n = if (fs.isNotEmpty() && fs.all { it != null }) fs.filterNotNull().let { l ->
                                    doubleArrayOf(l.sumOf { it.distanceM.toDouble() }, l.sumOf { it.ascentM.toDouble() }, l.sumOf { it.descentM.toDouble() }, l.sumOf { it.timeS.toDouble() })
                                } else DoubleArray(4)
                                carried
                            }
                            kept != null -> {
                                Problems.info("plan", "Multi-day tour changed on the phone: no day keeps the browser's numbers – routed whole in the background, no numbers until then")
                                line = w.points.map { TrackPoint.of(it) }; n = DoubleArray(4)
                                pendingRoute = true
                                days.copy(routePending = true)
                            }
                            else -> if (whole.pending) { pendingRoute = true; days.copy(routePending = true) } else days
                        }
                        tours.replacePlanned(c.tour.id, PlannedRow(act.name, level, n[0], n[1], n[2], n[3], listOf(line), stops, w.pinned, null, stored,
                            w.anchors, w.trails))
                            .also { if (it && name != c.tour.name) tours.rename(c.tour.id, name) }
                    }.onFailure { Problems.error("db", "Saving the multi-day tour with the day's change failed", it) }
                }
                if (ok.getOrNull() != true) {
                    host.showSaveProblem(com.onpath.strings.Txt.s(com.onpath.strings.Res.string.msg_route_save_failed)); return@launchSafe
                }
                Problems.trace("plan", "Multi-day tour saved with the change of day ${c.part.first} (${w.points.size} points)")
                host.tourChanged(c.tour.id); host.syncChanged("multi-day tour saved")
                if (pendingRoute) host.routeWhole(c.tour.id)
                flow.wholeSaved(w.points, dayLine, name, pinned)
                setSaved(name, c.tour.id, pts)
                host.reloadTourList(); then?.invoke()
            } finally { savingWhole = false }
        }
        return true
    }

    /**
     * The line of the changed day whose numbers are the phone's own (rule 2, captain's review 2026-12-05): [r] only when it was
     * computed for exactly the plan's points [pts] ([routedFor]), is fully routed and has no straight leg (as the plan sheet's
     * numbers, PlanUi.numbers) and is no stand-in; else null – the day has none. Pure.
     */
    internal fun ownDayLine(r: PlannedRoute?, routedFor: List<GeoPoint>?, pts: List<GeoPoint>): List<GeoPoint>? =
        r?.takeIf { routedFor != null && routedFor == pts && it.numbersKnown && !it.dayStandIn && it.legs.isNotEmpty() &&
            it.legs.none { l -> l.straight } && it.notWorkedOut.isEmpty() }?.points?.takeIf { it.size >= 2 }

    /** The phone's own numbers of its routed day [line] (shown for the changed day, never synced). */
    private fun dayFacts(line: List<GeoPoint>, act: com.onpath.app.routing.Activity, f: com.onpath.app.time.Factors): com.onpath.app.routing.DayFacts? = try {
        val (up, down) = Geo.routeClimbAlong(line.map { it.ele }, com.onpath.app.routing.Planner.ELE_FILTER_M)
        val time = com.onpath.app.time.TimeEstimate.planSeconds(line, act, f)
        com.onpath.app.routing.DayFacts(Geo.length(line).toInt(), (up.lastOrNull() ?: 0.0).toInt(), (down.lastOrNull() ?: 0.0).toInt(), time.toInt())
    } catch (e: Exception) {
        Problems.warn("plan", "The changed day's numbers not worked out – shown without numbers", e); null
    }

    /**
     * Blocking (IO): the tour's stored line with the day's [dayLine] in place, and distance, ascent, descent, time. A trip not
     * routed yet (its stored line = its [openedStops] stops, DayPick.unrouted) stays so: its line = its points again and its
     * numbers as they were – never a day's route spliced into straight legs, never the day sheet's stand-in line (captain
     * 2026-12-04); the trip is routed as a whole when the routing data is there (SyncedRoutingSlice). A trip whose stored line
     * is the planner's overview line (DayPick.overviewLine, night decision 2026-12-04) gets the day's route spliced into it – the
     * maps of all days stay asked for and kept (MD-11) – but its numbers stay as they were (an overview line has no heights; the
     * planner's numbers are its days'), and [Whole.kept] says to keep it marked as an overview line.
     */
    private fun wholeLine(tourId: Long, points: List<GeoPoint>, startAt: GeoPoint, endAt: GeoPoint, dayLine: List<GeoPoint>,
                          act: com.onpath.app.routing.Activity, f: com.onpath.app.time.Factors, openedStops: Int, overviewOpened: Boolean): Whole {
        val stored = runCatching { tours.loadSegments(tourId).flatten().map { it.toGeo() } }
            .onFailure { Problems.warn("db", "The multi-day tour's line not read – saved with its points as the line", it) }.getOrNull()
        // read only for a trip opened with the overview line (its mark and numbers as stored now)
        val overview = stored?.takeIf { overviewOpened && it.size >= 2 }?.let {
            runCatching { tours.getTour(tourId) }.onFailure { e -> Problems.warn("db", "The multi-day tour not read – its line taken as a route", e) }.getOrNull()
        }?.takeIf { com.onpath.app.ui.routes.DayPick.overviewLine(it) }
        if (overview != null && stored != null) {
            Problems.info("plan", "Multi-day tour saved with the browser's overview line: the day's route spliced in, its numbers as they were (${points.size} points)")
            val line = DayFollow.spliceAt(stored, startAt, endAt, dayLine)
            return Whole(line.map { TrackPoint.of(it) }, doubleArrayOf(overview.distanceM, overview.ascentM, overview.descentM, overview.durationS), overview)
        }
        if (stored != null && stored.isNotEmpty() && stored.size <= openedStops) {
            // two states only (captain 2026-12-05): numbers (the browser's or routed here) or being routed – never the old values
            Problems.info("plan", "Multi-day tour saved while not routed yet: its points stay its line (${points.size} points), no numbers – routed whole in the background")
            return Whole(points.map { TrackPoint.of(it) }, DoubleArray(4), pending = true)
        }
        val line = if (stored.isNullOrEmpty()) points else DayFollow.spliceAt(stored, startAt, endAt, dayLine)
        val (up, down) = Geo.routeClimbAlong(line.map { it.ele }, com.onpath.app.routing.Planner.ELE_FILTER_M)
        val time = runCatching { com.onpath.app.time.TimeEstimate.planSeconds(line, act, f) }
            .onFailure { Problems.warn("plan", "Day time not worked out – shown as 0", it) }.getOrDefault(0.0)
        return Whole(line.map { TrackPoint.of(it) }, doubleArrayOf(Geo.length(line), up.lastOrNull() ?: 0.0, down.lastOrNull() ?: 0.0, time))
    }

    /** What [wholeLine] gives: the line, distance / ascent / descent / time, and the stored days of an overview line to keep marked (else null). */
    private data class Whole(val line: List<TrackPoint>, val numbers: DoubleArray, val kept: Tour? = null,
                             /** The trip stays its points, without numbers: it waits to be routed (MultiDay.routePending). */
                             val pending: Boolean = false)

    // ---- what the screens show -------------------------------------------------------------------------------------

    /**
     * The followed day's head line in the plan sheet: „Tag 4 von 6“ and, when the day leaves its trip, the line saying why
     * before saving (MD-4 / MD-12); null when no day is followed.
     */
    fun dayHeadUi(): DayHeadUi? = flow.dayLabel()?.let { DayHeadUi(it, leavesTrip(), leavesTripNote()) }

    companion object {
        /**
         * The plan must not stay linked to the stored multi-day tour ([reloadIfDayLost]): it belongs to a saved route with days
         * ([storedHasDays]), no day is followed, and either the followed day's state was lost ([dayLost]) or the plan was
         * opened as other points ([opened]) than the tour's ([stored]) – a day's, whose state is missing. The tour's own
         * points moved onto their ways by the router ([SAME_POINT_M]) are still the tour's. Pure – MultiDayFlowTest.
         */
        fun reloadsTour(dayLost: Boolean, following: Boolean, storedHasDays: Boolean, opened: List<Pair<Double, Double>>,
                        stored: List<Pair<Double, Double>>): Boolean = storedHasDays && !following && (dayLost ||
            opened.size != stored.size || opened.indices.any { i ->
                Geo.distance(GeoPoint(opened[i].first, opened[i].second), GeoPoint(stored[i].first, stored[i].second)) > SAME_POINT_M
            })

        /** The router's snap moves a plan point at most about this far (a free point onto its way). */
        const val SAME_POINT_M = 100.0
    }
}
