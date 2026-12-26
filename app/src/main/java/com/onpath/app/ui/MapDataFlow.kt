package com.onpath.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.cells.label
import com.onpath.app.data.AppSettings
import com.onpath.app.data.DataFiles
import com.onpath.app.data.RoutingDataNotice
import com.onpath.app.data.TourDb
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.OfflineReady
import com.onpath.app.recording.LocationTracker
import com.onpath.app.recording.RecState
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Map cells and routing data on the phone (docs/design/map-cells.md) (owner):
 * the triggers (a point, the position, a route, a tap, a search, a tour start), the map card,
 * the loading modal, the background strip, Settings → Offline maps and the routing data loader. What it reads and changes
 * of the plan and the screens comes through [Host] (the ViewModel's own properties – no copies). The ViewModel keeps the
 * plan's answer to arriving routing data (routingDataArrived, gated), the freshness check of the route's routing data,
 * the very-long-plan deferral of new points and the demo.
 */
class MapDataFlow(
    private val app: Application,
    private val db: TourDb,
    private val scope: CoroutineScope,
    private val cellsOf: () -> com.onpath.app.cells.MapCells,
    private val host: Host,
) {
    /** The plan and the screens as map cells / routing data see them (the ViewModel's own properties). */
    interface Host {
        val mode: AppMode; /** „Los geht's“ was tapped, the tour starts when its maps are here: nothing on the map stops them. */ val startWaits: Boolean
        val recState: StateFlow<RecState?>
        val waypoints: List<GeoPoint>
        val route: PlannedRoute?
        val tracker: LocationTracker
        val settings: AppSettings
        val missing: List<DataFiles.Check>
        val startModeKnown: Boolean
        val searchMark: com.onpath.app.search.Place?
        /** The plan's activity – the corridor's width ([com.onpath.app.routing.OfflineCorridor]). */
        val activity: com.onpath.app.routing.Activity
        var routeError: String?
        var dataBusy: String?
        fun initialCamera(): Triple<Double, Double, Double>
        /** A point's name for the loading chip (route point name, else the Points list's nearby name). */
        fun placeName(at: GeoPoint): String?
        suspend fun offlineIndex(): com.onpath.app.search.PlaceIndex
        /** Routing data changed on the phone: the next route uses a new engine. */
        fun invalidateEngine()
        /** Main thread: routing data arrived – the plan follows (the ViewModel's routingDataArrived). */
        fun routingDataArrived(names: List<String>)
        /** Main thread: missing routing data does not come now (no network, failed): a plan waiting for it takes what there is. */
        fun routingDataStopped()
        fun say(text: String, kind: NoticeKind, place: NoticePlace)
    }

    internal val cells get() = cellsOf()
    private val mode get() = host.mode
    private val recState get() = host.recState
    private val waypoints get() = host.waypoints
    private val route get() = host.route
    private val tracker get() = host.tracker
    private val settings get() = host.settings
    private val startModeKnown get() = host.startModeKnown
    private val searchMark get() = host.searchMark
    private var routeError: String?
        get() = host.routeError
        set(v) { host.routeError = v }
    private var dataBusy: String?
        get() = host.dataBusy
        set(v) { host.dataBusy = v }
    private fun sayInfo(text: String, place: NoticePlace) = host.say(text, NoticeKind.INFO, place)
    private fun sayError(text: String, place: NoticePlace) = host.say(text, NoticeKind.ERROR, place)

    /** The app is on screen (Android allows starting the map loading service only then). */
    private var appVisible = true

    /** The app is on screen again: cells load in the foreground; in Plan the next usable fix checks the own area (T3). */
    fun onReturn(inPlan: Boolean) {
        appVisible = true
        cells.setForeground(true)
        if (inPlan) t3Pending = true
    }

    /** The app left the screen (map areas on their way go on through MapLoadService). */
    fun onLeave() { appVisible = false; cells.setForeground(false) }

    /** Called once from the ViewModel's last init (every property of both is initialised by then). */
    fun start() {
        // map areas start loading → MapLoadService keeps it going with the screen off / app left (owner)
        scope.launch {
            var wasLoading = false
            cells.states.collect { st ->
                val loading = st.values.any(com.onpath.app.cells.MapLoadService::loading)
                if (loading && !wasLoading && appVisible) com.onpath.app.cells.MapLoadService.ensure(app)
                wasLoading = loading
            }
        }
        // map cells (map-cells.md): Wi-Fi setting, cells still loading from the last run on the card, T3 on fixes
        cells.wifiOnly = settings.mapsWifiOnly
        // asked right before each download (owner): does a point request still belong to the user?
        cells.relevance = object : com.onpath.app.cells.MapCells.Relevance {
            override fun waiting(): Set<com.onpath.app.cells.CellId> =
                loadModalFor + background.areas + (cellJob?.takeIf { it.why == com.onpath.app.cells.CellWhy.TAPPED }?.cells ?: emptyList())
            override fun stillNear(c: com.onpath.app.cells.CellId): Boolean {
                if (recState.value != null || mode == AppMode.NAVIGATE) return true // on tour: the map ahead (T5)
                val pts = waypoints.toList() + listOfNotNull(searchMark?.let { GeoPoint(it.lat, it.lon) },
                    tracker.location.value?.let { GeoPoint(it.latitude, it.longitude) })
                return com.onpath.app.cells.CellTriggers.nearAny(c, pts)
            }
        }.also { ownRelevance = it }
        safeCells("start") {
            val inst = cells.installed.value.map { it.id }.toSet()
            val loading = cells.states.value.filter { (c, s) -> c !in inst && s != com.onpath.app.cells.CellState.None &&
                s !is com.onpath.app.cells.CellState.Ready && s !is com.onpath.app.cells.CellState.Failed }.keys.sorted()
            if (loading.isNotEmpty() && cells.downloadsAvailable) { cellJob = com.onpath.app.cells.CellJob(loading, null, com.onpath.app.cells.CellWhy.PLANNED); background.hide(loading) }
        }
        scope.launch { tracker.location.filterNotNull().collect { cellsForFix(it) } }
        // a tour runs (Navigate): newer map versions wait – the map never switches under the user's feet
        scope.launch { androidx.compose.runtime.snapshotFlow { mode }.collect { cells.holdUpdates = it == AppMode.NAVIGATE } }
    }

    /** The ViewModel is cleared: its listener and its relevance go (a newer screen may have set its own already). */
    fun stop() {
        com.onpath.app.data.AppRouting.unlisten(routingListener)
        ownRelevance?.let { cells.releaseRelevance(it) }
    }

    /** This flow's [com.onpath.app.cells.MapCells.relevance] – [stop] removes only its own (two screens can exist at start). */
    private var ownRelevance: com.onpath.app.cells.MapCells.Relevance? = null

    /** Settings → Offline maps → "Clean up": what would be removed, shown until Remove / Cancel; null = no question. */
    var cleanupPreview by mutableStateOf<CleanupPreview?>(null)
    /** Settings → Offline maps: routing bytes per region for (regions, routing data version) – see [offlineMapsUi]. */
    private var routingBytesCache: Pair<Pair<List<com.onpath.app.cells.CellId>, Int>, Map<com.onpath.app.cells.CellId, Long>>? = null

    /** The loading modal waits for the map / routing data of the user's area. */
    val loadModalOpen: Boolean get() = loadModalFor.isNotEmpty() || routingModal

    /** Routing data is loading now (the plan's notice says "loading" rather than "not yet"). */
    val routingLoading: Boolean get() = routingData.loading; val routingComing: Boolean get() = routingData.coming // coming: loading, or online with nothing open (W1)

    /**
     * Can the route [line] be ridden without a network ("Ohne Netz ✓ / ⟳ / ⚠" in the plan's pill, owner,
     * [OfflineReady]): the map regions along it and the corridor's routing parts on the phone, loading, or missing.
     * Blocking (file checks) – call off the main thread. Null for no route or when it cannot tell (reported).
     */
    fun offlineReady(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity?): OfflineReady.Result? =
        RouteOffline.of(cells, routingData, line, activity).also { lastOffline = Triple(line, activity, it) }
    /** The last answer and what it was for (Plan asks every 3–20 s for its route). */
    @Volatile internal var lastOffline: Triple<List<GeoPoint>, com.onpath.app.routing.Activity?, OfflineReady.Result?>? = null; private set
    fun knownOffline(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity) = lastOffline?.takeIf { it.first === line && it.second == activity }?.third
    /** Before a tour starts ([com.onpath.app.ui.tour.TourSession]): is a map or way of [line]'s margin missing? Never asked in a build that cannot load maps. */
    fun mapsMissing(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity, fresh: Boolean, done: (Boolean) -> Unit) =
        if (!cells.downloadsAvailable) done(false) else RouteOffline.missing(scope,
            if (fresh) null else knownOffline(line, activity), { offlineReady(line, activity) }, done)
    /** The box before the start: what is missing of the margin is asked for like a computed route's. */
    fun loadMissingMaps(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity) {
        routeComputed(line, null, line.lastOrNull(), activity)
        safeRouting("track") { routingForLine(com.onpath.app.data.RoutingTiles.forLine(line, activity)) }
    }

    /** A large route's question is open (from 300 MB, owner): Laden = all of its corridor, Später = nothing now. */
    var routeAsk by mutableStateOf<com.onpath.app.cells.CellTriggers.RouteAsk?>(null); private set
    fun answerRouteAsk(load: Boolean) = safeCells("route") {
        val dest = routeAsk?.line?.lastOrNull()
        showCellJob(cellTriggers.answerRouteAsk(load).tagged(LoadTag(LoadWhy.ROUTE, dest))); routeAsk = cellTriggers.routeAsk
    }

    /** What of [line]'s maps only the user can bring now ([com.onpath.app.cells.CellTriggers.routeLoad]), in bytes; null = nothing. */
    suspend fun routeLoad(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity): Long? = withContext(Dispatchers.Default) {
        try { cellTriggers.routeLoad(line, activity) } catch (e: Exception) {
            Problems.warn("cells", "Missing maps of the route unknown; no button to load them", e); null
        }
    }
    /** „Karten laden“ in the box before the start: all of the route's missing maps, also after an earlier „Später“. */
    fun loadRoute(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity) {
        Problems.trace("cells", "Maps of the route: the user loads them from the start's box")
        safeCells("route") { cellTriggers.allowRoute(line, activity) }
        loadMissingMaps(line, activity)
    }
    /** The box before the start, waiting for Wi-Fi: what waits loads over mobile data, once. */
    fun loadRouteOnMobile() {
        background.onMobile()
        safeRouting("mobile") { if (routingData.status?.phase == com.onpath.app.data.RoutingDataLoader.Phase.WIFI) routingData.loadOnMobileOnce() }
    }
    /** The question the user opened with the sign: Navigate shows only this one, never one that came by itself. */
    var tappedAsk by mutableStateOf<com.onpath.app.cells.CellTriggers.RouteAsk?>(null); private set
    /** „Offline: unvollständig“ tapped: the question to load, else [nothing] (it loads, or there is nothing to ask for). [still]: the route is the same. */
    fun askRoute(line: List<GeoPoint>, activity: com.onpath.app.routing.Activity, still: () -> Boolean, nothing: () -> Unit) {
        scope.launch {
            val open = routeLoad(line, activity) != null
            if (!still()) return@launch
            if (open) safeCells("route") { tappedAsk = cellTriggers.askRoute(line, activity); routeAsk = cellTriggers.routeAsk }
            // only ways are missing: a load of theirs that stopped goes on
            else safeRouting("sign") { routingData.retry(force = true) }
            if (!open || routeAsk == null) nothing()
        }
    }

    /**
     * T4: the plan's route was computed for [activity] – its corridor's map regions (named after [dest] in the loading
     * chip; [corridor] from [postRoute], else computed here for [activity]).
     */
    fun routeComputed(line: List<GeoPoint>, corridor: List<com.onpath.app.cells.CellId>?, dest: GeoPoint?, activity: com.onpath.app.routing.Activity?) =
        safeCells("route") { leaveRoute(corridor.orEmpty().toSet() + cells.tourCells); showCellJob(cellTriggers.routeComputed(line, corridor, activity, ask = cells.tourCells.isEmpty()).tagged(LoadTag(LoadWhy.ROUTE, dest))); routeAsk = cellTriggers.routeAsk }

    /** A searched / shared place flown to in Plan: without a detailed map there its regions and routing data load in the modal. */
    fun placeSearched(at: GeoPoint, name: String) {
        safeCells("search") { showPlaceJob(cellTriggers.pointSet(at, com.onpath.app.cells.CellWhy.SEARCHED).tagged(LoadTag(LoadWhy.POINT, at, name))) }
        routingFor(listOf(at), wait = true, place = true)
    }

    /** The user drags the map (true) / the map came to rest (false): new map areas are not joined meanwhile. */
    fun userBusy(on: Boolean) = safeCells("gesture") { cells.userBusy = on; if (on) background.touched(android.os.SystemClock.uptimeMillis()) }

    /**
     * A tour starts on the plan's route [line] (F-OFF-02 "started route", owner: "new route – even without signal"): map
     * areas and routing parts of its corridor ([com.onpath.app.routing.OfflineCorridor] for [activity]: 10 km either
     * side on foot, 20 km by bike) still missing – loading cancelled, server failed, waited – are asked for again,
     * quietly (background chip; Wi-Fi-only rule as for the plan). Geometry off the main thread.
     */
    fun secureTourCorridor(line: List<GeoPoint>, dest: GeoPoint?, activity: com.onpath.app.routing.Activity?) {
        scope.launch {
            val pre = withContext(Dispatchers.Default) {
                runCatching { cellTriggers.corridorOf(line, activity) to com.onpath.app.data.RoutingTiles.forLine(line, activity) }
            }
            val (corridor, keys) = pre.getOrElse {
                Problems.error("cells", "Corridor of the started tour unknown; nothing more loads for it", it); return@launch
            }
            safeCells("tour") {
                val asked = cellTriggers.tourStarted(line, corridor, activity)
                tagLoads(asked, LoadTag(LoadWhy.ROUTE, dest)); routeAsk = null
                if (asked.isNotEmpty()) Problems.info("cells", "Tour started: ${asked.size} map area(s) of its corridor were missing; loading them")
            }
            routingForLine(keys)
        }
    }

    /** The map style loaded from [dir]: when it is a cell store generation, older generations can go (R-16). [onMapIdle]: it is drawn – the wait window stays at 100 until then ([MapReadyHold], owner: no white). */
    fun onMapStyleLoaded(dir: java.io.File?) {
        com.onpath.app.cells.CellStore.generationOf(dir).also { readyHold.styled(it ?: cells.generation.value) }?.let { gen -> scope.launch(Dispatchers.IO) { cells.confirmLoaded(gen) } }
    }
    fun onMapIdle() = readyHold.idle(); private val readyHold = MapReadyHold()

    /** The map could not load from [dir]: if that is a cell store generation, go back to the previous one. */
    fun rollbackMapCells(dir: java.io.File?): Boolean {
        val gen = com.onpath.app.cells.CellStore.generationOf(dir) ?: return false
        return cells.rollback(gen)
    }

    // ---------------- map cell triggers + card (map-cells.md: the map comes where you plan or where you are) ----

    internal val cellTriggers by lazy { com.onpath.app.cells.CellTriggers(cells, answers = com.onpath.app.cells.StoredRouteAnswers(com.onpath.app.data.SharedPrefsStore(app.getSharedPreferences(com.onpath.app.cells.StoredRouteAnswers.FILE, android.content.Context.MODE_PRIVATE)))) }
    /** Cells the open map card is about (T1/T3/T4); null = no card. Closed only by the user (OK / Not now / ×). */
    var cellJob by mutableStateOf<com.onpath.app.cells.CellJob?>(null)
        private set
    /** The card's mobile-data question was answered "Only on Wi-Fi" (for this card). */
    private var mobileDeclined by mutableStateOf(false)
    /** T3 waits for a usable fix after app start / return in Plan. */
    private var t3Pending by mutableStateOf(true)

    /** "Detailed map for here?" – asked in a question box when the app opens where there is no detailed map. */
    data class HereAsk(val at: GeoPoint, val accuracyM: Float?, val own: com.onpath.app.cells.CellId, val regions: Int, val amount: LoadAmount,
                       /** The server must build it first (a few minutes); false = status unknown. */
                       val mustBuild: Boolean = false)
    var hereAsk by mutableStateOf<HereAsk?>(null)
        private set
    /** Areas the user said "Not now" to (this app run): not asked again until a point is set there. */
    private val hereDeclined = HashSet<com.onpath.app.cells.CellId>()

    /**
     * The answer to [hereAsk]: Load = the map for here in the background (no big loading window – the user only opened
     * the app); Not now = this area is not asked again in this run (setting a point there loads it as always).
     */
    fun answerHereAsk(load: Boolean) {
        val a = hereAsk ?: return
        hereAsk = null
        Problems.trace("cells", "Map for here: " + if (load) "load" else "not now")
        if (!load) { hereDeclined += a.own; return }
        loadHere(a.at, a.accuracyM)
    }

    /** The map for here in the background (no loading window – the user only opened the app). */
    private fun loadHere(at: GeoPoint, accuracyM: Float?) {
        placeLoad.here = at; safeCells("position") { showCellJob(cellTriggers.appOpened(at, accuracyM)?.copy(own = null)?.tagged(LoadTag(LoadWhy.POINT))) }
        routingFor(listOf(at), wait = false)
    }
    /** The first-start card ("Allow location to get the detailed map …") was hidden with × (this app run). */
    private var firstStartHidden by mutableStateOf(false)
    /** "Map downloads not available in this build" was shown in this app run (once is enough). */
    private var notAvailableShown = false

    /** The card for the current cell states (MapScreen collects [com.onpath.app.cells.MapCells.states] / installed). */
    fun cellCardUi(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>,
                   installed: List<com.onpath.app.cells.CellStore.InstalledCell>): CellCardUi? =
        builtCard(states, installed)
            // the user waited in the modal for their area: when all is there it simply goes – no "done" message
            ?.takeIf { !(it is CellCardUi.Done && jobWaited) }
            ?: CellCards.firstStart(cellJob, cells.downloadsAvailable,
                noDetailedMap = installed.isEmpty() && host.missing.any { !it.name.startsWith("segments") },
                waitingForPosition = t3Pending && mode == AppMode.PLAN, hidden = firstStartHidden || firstMapStopped,
                permission = tracker.hasPermission())

    private fun builtCard(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>,
                          installed: List<com.onpath.app.cells.CellStore.InstalledCell>): CellCardUi? =
        CellCards.build(cellJob, states, installed.associate { it.id to it.totalBytes }, cells.downloadsAvailable,
            settings.mapsWifiOnly, mobileDeclined)

    private fun showPlaceJob(j: com.onpath.app.cells.CellJob?) { placeLoad.asked(j); showCellJob(j, place = true) }
    private fun showCellJob(j: com.onpath.app.cells.CellJob?, place: Boolean = false) {
        j ?: return; firstMapWhy.asked(j.why)
        if (j.cells.isEmpty()) return // only a route's margin: quiet (the background chip shows it), no card
        val waits = MapLoadWait.waits(j, viewWithoutDetail) // never the map for here
        routingForCells(j.cells, wait = waits, place = place) // routing data comes with the map
        if (!cells.downloadsAvailable) {
            if (notAvailableShown) return
            notAvailableShown = true; cellJob = j; return
        }
        val done = builtCard(cells.states.value, cells.installed.value) is CellCardUi.Done
        val open = cellJob
        cellJob = com.onpath.app.cells.CellTriggers.merge(open, j, done)
        if (open == null || done) { mobileDeclined = false; jobWaited = false }
        // the user waits for this map (a point / search / tap without detailed map, or a route while the visible map has
        // none – never the map for here, MapLoadWait): the modal shows (again), over all regions asked for so far
        if (waits) {
            jobWaited = true
            if (loadModalFor.isEmpty()) mapWaits.drop()
            loadModalFor = loadModalFor + ownFirst.asked(j) { it in cells.installedAmong(listOf(it)) }
        }
    }

    // ---------------- the modal while the user waits for the map of their area ----------------

    /** Regions the modal waits for; empty = no modal (closed with Cancel / Close, or all there). */
    private var loadModalFor by mutableStateOf<Set<com.onpath.app.cells.CellId>>(emptySet())
    /** The open card's job was waited for in the modal: when it is all there it simply goes – no "Map ready" card. */
    private var jobWaited by mutableStateOf(false)
    /** The window's waits, one per job ([MapWaits]: the ONE bar, the steps, the measured step times, the handover to B). */
    private val mapWaits = MapWaits({ progressMemory.shares }, learn = { d ->
        progressMemory.shares = progressMemory.shares.learn(d)
        Problems.trace("cells", "Wait window done: " + d.entries.joinToString { (s, ms) -> "${s.name.lowercase()} $ms ms" } +
            " → shares ${progressMemory.shares.encode()}")
    })
    /** The window waits for the first map of the user's area ([FirstMapCard.waits]): Abbrechen hides it ([firstMapHidden]). */
    private var firstMapWait by mutableStateOf(false); private var firstMapHidden by mutableStateOf(emptySet<com.onpath.app.cells.CellId>()); var firstMapStopped by mutableStateOf(com.onpath.app.data.Prefs(app).firstMapStopped); private set
    private val firstMapWhy = FirstMapReason({ cells.noMapYet() }, com.onpath.app.data.Prefs(app)) { firstMapStopped = it }
    /** The learned shares of time of the wait window's steps – also the sign's and the notification's ([ProgressMemory]). */
    val progressMemory: com.onpath.app.data.ProgressMemory by lazy { com.onpath.app.data.progressMemoryOf(app) }
    /**
     * A large part of the visible map has no detailed map (MapScreen, any zoom) – a route computed now is waited for; the
     * first-map card ([FirstMapCard]) shows while it holds. Compose state: the card follows it. */
    val firstMapJob get() = cellJob?.takeIf { j -> !firstMapHidden.containsAll(j.cells) || j.cells.any { cells.state(it) is com.onpath.app.cells.CellState.Offline } }
    var viewWithoutDetail by mutableStateOf(false)

    /**
     * What the wait window shows now ([now]: uptime ms; called about every second): in Plan, while some of the regions the
     * user waits for are not there yet – or the first map of their area ([FirstMapCard.waits]: the first-map card's
     * content is this window, owner) –, with the routing data waited for in the same window. Null = no window
     * (and the wait is over when everything is there: the learned shares take its step times, [StepShares.learn]).
     */
    fun mapLoadUi(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>, now: Long): MapLoadUi? {
        if (mode != AppMode.PLAN) { firstMapWait = false; BackgroundAction.counted.window(emptySet()); leaveRoute(emptySet()); return mapWaits.tick(null, now) { null } }
        val sizes = cells.installed.value.associate { it.id to it.totalBytes }
        val job = cellJob; val why = firstMapWhy.of(job)
        val first = loadModalFor.isEmpty() && !routingModal && job != null &&
            FirstMapCard.waits(job, states, sizes, viewWithoutDetail, cells.downloadsAvailable, firstMapHidden, why)
        firstMapWait = first; ownFirst.firstMap(job?.takeIf { first }) { it in sizes }; ownFirst.follow()
        val around = ownFirst.around
        val focus = if (first) setOf(job!!.cells.first()) else if (cells.downloadsAvailable) loadModalFor.filter { it in sizes || cells.state(it) != com.onpath.app.cells.CellState.None } else emptyList()
        // routing data in the same window: its bytes in the loading step, its rewrite in the join step
        val r = if (routingModal) routingData.status.also { if (it == null) routingModal = false } else null
        // one wait per job: the first map's job, or what the modal waits for; none = the window is away (the wait kept)
        val key: Any? = when {
            first -> "first" to job!!.cells.toSet()
            loadModalFor.isNotEmpty() || routingModal || r != null -> "modal"
            else -> null
        }
        val here = first || job?.why == com.onpath.app.cells.CellWhy.HERE
        val many = key == "modal" && multiDayModal
        val ui = mapWaits.tick(key, now) { w -> w.update(focus, states, sizes, r, cells.joining.value, now, cells::knownSize, if (ownFirst.waiting) 0L else MapBeside.left(focus, cells::state, cells::knownSize, if (r == null) routingData.status else null), beside = MapBeside.loads(focus, cells::state, cells::knownSize, routingData.status, around)) }
            ?.copy(here = here, firstMap = first && why && !host.startWaits, stoppable = key == "modal" && !many && MapLoadWait.stoppable(job, waypoints.isNotEmpty(), recState.value != null || host.startWaits), asked = focus.isNotEmpty(), multiDay = many, mobile = !cells.unmetered(), route = focus.count { loadTags[it]?.why == LoadWhy.ROUTE } * 2 > focus.size).also { BackgroundAction.counted.window(if (it == null) emptySet() else focus.toSet()) }
        if (ui == null && key == "modal") { loadModalFor = emptySet(); multiDayModal = false; ownFirst.done(); placeLoad.kept() } // everything waited for is there
        return readyHold.next(ui, now, cells.generation.value)
    }

    /** Modal (failed) → Close: the modal goes; the card shows the failure with Retry. */
    fun hideLoadModal() { placeLoad.kept(); loadModalFor = emptySet(); routingModal = false; multiDayModal = false; mapWaits.drop(); readyHold.drop(); ownFirst.clear() }
    private fun leaveRoute(keep: Set<com.onpath.app.cells.CellId>) { if (loadModalFor.isNotEmpty()) { loadModalFor = RouteWaitRule.left(loadModalFor, { loadTags[it]?.why == LoadWhy.ROUTE }, keep); if (loadModalFor.isEmpty()) { multiDayModal = false; mapWaits.drop() } } }
    /* a trip's other days load behind the window ([loadTourMaps], MD-11) */ private var multiDayModal by mutableStateOf(false); val background = MapBackgroundState(cellsOf, { routingData }, { progressMemory.shares }, { loadTags[it]?.why == LoadWhy.ROUTE }, { cellJob?.why == com.onpath.app.cells.CellWhy.HERE }) // sent to the background (F-PLAN-33)
    private val ownFirst = OwnFirstWait(background); private val placeLoad = PlaceLoad(cellsOf) { routingData } // a searched or tapped place's own load

    // ---------------- routing data (loaded by the app itself, also on a fresh install) ----------------

    /** Loads missing routing data tiles from our server (mobile data too unless "Maps only on Wi-Fi"). */
    val routingData: com.onpath.app.data.RoutingDataLoader by lazy {
        com.onpath.app.data.AppRouting.listen(routingListener)
        com.onpath.app.data.AppRouting.get(app)
    }
    /** The shared loader's events (also parts the recording service loaded on a tour) → the UI. */
    private val routingListener = object : com.onpath.app.data.AppRouting.Listener {
        override fun installed(names: List<String>) { scope.launch(Dispatchers.Main) { host.routingDataArrived(names) } }
        override fun changed() { scope.launch(Dispatchers.Main) { routingDataChanged() } }
    }
    /** The loading modal waits for routing data too (point set, first start, search). */
    private var routingModal by mutableStateOf(false)
    /** Settings → "Download routing data" tapped: its progress shows in the data line. */
    private var manualRouting: String? = null

    /** No route is planned and no tour runs: routing data may come after the first map of the own area (owner 2026-12-25). */
    private val noRouteWaits: Boolean get() = mode == AppMode.PLAN && recState.value == null && waypoints.size < 2

    /** Routing data for [points] (a point, a position, a route): missing tiles load; [wait] = in the modal. */
    private fun routingFor(points: List<GeoPoint>, wait: Boolean, ways: List<Pair<GeoPoint, GeoPoint>> = emptyList(), place: Boolean = false) = safeRouting("trigger") {
        val miss = routingData.ensure((com.onpath.app.data.RoutingTiles.forPoints(points) +
            ways.flatMap { (a, b) -> com.onpath.app.data.RoutingTiles.forLine(listOf(a, b), 0.0) }).distinct(), afterMap = noRouteWaits && ways.isEmpty(), place = place)
        if (wait && miss.isNotEmpty() && !routingData.waitsForMap && routingData.status != null && mode == AppMode.PLAN) routingModal = true
    }

    /**
     * Multi-day tours (docs/design/multi-day-tours.md, stage 0: a 10 km corridor, ALL its cells – never capped at
     * CORRIDOR_MAX_CELLS): the map areas along [line] that are not on the phone, and about how many bytes they are (the
     * server's sizes where known – [com.onpath.app.cells.TourCorridor]). Blocking geometry: call it off the main thread.
     * Null when it cannot be worked out (reported).
     */
    fun tourMaps(line: List<GeoPoint>): TourMapAreas? = try {
        val m = com.onpath.app.cells.TourCorridor.of(line, cells::cellsAlong, cells::notOnPhone, cells::knownSize)
        TourMapAreas(m.all, m.missing, m.bytes)
    } catch (e: Exception) {
        Problems.warn("cells", "Map areas of a multi-day tour unknown – nothing asked, nothing loaded", e); null
    }

    /**
     * The map areas of a multi-day trip along [line] load with their routing data (MD-11: a day was opened; owner): the
     * window waits for the [day]'s, the [rest] follows in the background without a sign over the map. The areas asked for.
     */
    fun loadTourMaps(day: List<com.onpath.app.cells.CellId>, rest: List<com.onpath.app.cells.CellId>, dayLine: List<GeoPoint>, line: List<GeoPoint>): List<com.onpath.app.cells.CellId> { var asked = emptyList<com.onpath.app.cells.CellId>()
        safeCells("multi-day") {
            cells.tourCells = cells.tourCells + day + rest
            asked = cells.request(day + rest, com.onpath.app.cells.CellReason.CORRIDOR, ownPoint = false)
            cells.prefer(day + rest)
            tagLoads(day + rest, LoadTag(LoadWhy.ROUTE, line.lastOrNull()))
            if (day.isNotEmpty() && mode == AppMode.PLAN) { // the normal window (its Wi-Fi / mobile data handling as always)
                if (loadModalFor.isEmpty()) mapWaits.drop()
                loadModalFor = loadModalFor + day
                multiDayModal = rest.isNotEmpty()
            }
            Problems.info("cells", "Multi-day tour: ${day.size} area(s) of the day, ${rest.size} behind it, ${asked.size} newly asked for")
        }
        scope.launch { val keys = com.onpath.app.data.CorridorKeys.offMain(listOf(dayLine, line), com.onpath.app.cells.TourCorridor.CORRIDOR_M) ?: return@launch; safeRouting("multi-day") { keys.forEach { routingData.ensure(it) } } } // the walk off the main thread (S10 2026-12-04: 675 ms), the day's parts first
        return asked
    }

    /** Routing data in the corridor of a route (the map's own T4 trigger covers the regions). Never in the modal. */
    fun routingForLine(keys: List<String>) = safeRouting("route") {
        routingData.keepCorridor(keys) // parts of an older route's corridor go
        routingData.ensure(keys, corridor = true)
    }

    /** What a computed route needs for its corridor ([RoutePost]); blocking, off the main thread. */
    fun postRoute(r: com.onpath.app.routing.PlannedRoute, pts: List<GeoPoint>, activity: com.onpath.app.routing.Activity?): RoutePost =
        RoutePost.of(r, pts, activity, routingData) { cellTriggers.corridorOf(r.points, activity) }

    /**
     * The plan's route settled without a corridor ([line] null: cleared, long-route question, Cancel, not routed, routing
     * failed): corridor map regions and routing parts of older routes are dropped, nothing new loads. A computed route does this through T4 ([routingForLine], CellTriggers.routeComputed).
     */
    fun corridorFollowsPlan(line: List<GeoPoint>?, activity: com.onpath.app.routing.Activity? = null) {
        safeCells("corridor") { if (line == null) leaveRoute(emptySet()); cellTriggers.planRoute(line, activity); routeAsk = null }
        safeRouting("corridor") {
            routingData.keepCorridor(if (line == null || line.size < 2) emptyList() else com.onpath.app.data.RoutingTiles.forLine(line, activity))
        }
    }

    /** Routing data under these map regions (a region load is a trigger too). */
    private fun routingForCells(c: Collection<com.onpath.app.cells.CellId>, wait: Boolean, place: Boolean) = safeRouting("regions") {
        val miss = routingData.ensure(com.onpath.app.data.RoutingTiles.forCells(c), afterMap = noRouteWaits, place = place)
        if (wait && miss.isNotEmpty() && !routingData.waitsForMap && routingData.status != null && mode == AppMode.PLAN) routingModal = true
    }

    /** Routing data triggers never break planning. */
    private inline fun safeRouting(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Problems.error("routing", "Routing data download ($what) failed; planning goes on", e) }
    }

    /** Main thread: progress / phase changed – the plan's notice follows (loading ↔ not yet). */
    private fun routingDataChanged() {
        val s = routingData.status
        if (s != null && s.phase != com.onpath.app.data.RoutingDataLoader.Phase.LOADING) host.routingDataStopped()
        if (RoutingDataNotice.isNotice(routeError)) routeError = RoutingDataNotice.text(routingData.coming)
        val name = manualRouting ?: return
        when {
            s == null || name !in s.names -> {
                manualRouting = null; dataBusy = null
                if (routingData.exists(name)) sayInfo(Txt.s(Res.string.msg_routing_data_ready), NoticePlace.SETTINGS)
                else sayError(Txt.s(Res.string.msg_routing_data_stopped), NoticePlace.SETTINGS)
            }
            s.phase == com.onpath.app.data.RoutingDataLoader.Phase.LOADING -> {
                // real bytes of a known size only (captain / VISION: facts, never an estimated percent) –
                // „12 von 40 MB“; the size not known yet: „wird vorbereitet“
                dataBusy = com.onpath.app.ui.progress.BesideCount.bytes(s.doneBytes, s.totalBytes, s.writing)
                    ?: Txt.s(Res.string.maps_notif_preparing)
            }
            else -> {
                manualRouting = null; dataBusy = null
                sayError(Txt.s(if (s.phase == com.onpath.app.data.RoutingDataLoader.Phase.OFFLINE) Res.string.msg_routing_data_offline
                    else Res.string.msg_routing_data_stopped), NoticePlace.SETTINGS)
            }
        }
    }

    /**
     * The window's „OK“: only the window goes. Map areas, a trip's other days and routing data load on, the
     * found place and the points stay; another place may show it again.
     */
    fun cancelLoadModal() {
        Problems.trace("cells", "Loading window hidden, ${loadModalFor.size} region(s)${if (routingModal) " + routing data" else ""} load on")
        // the first map of the area too ([firstMapWait]): the same areas do not open it again
        if (firstMapWait) firstMapWhy.closed(); background.hide(loadModalFor + (if (firstMapWait) cellJob?.cells.orEmpty() else emptyList())); ownFirst.hidden(); background.takeOver(mapWaits); firstMapHidden = firstMapHidden + cellJob?.cells.orEmpty(); firstMapWait = false
        hideLoadModal()
    }

    /** A tap on the world map where there is no detailed map: "Load the map for this area? N regions · ≈ X MB". */
    data class LoadAsk(val at: GeoPoint, val regions: Int, val amount: LoadAmount)
    var loadAsk by mutableStateOf<LoadAsk?>(null); private set

    /** Short tap on the map (nothing else under the finger): asks before loading – never a silent download from a tap. */
    fun mapTapped(p: GeoPoint) {
        if (mode != AppMode.PLAN || !cells.downloadsAvailable) return
        safeCells("tap") {
            val want = cellTriggers.preview(p)
            if (want.isNotEmpty()) loadAsk = LoadAsk(p, want.size, MapBeside.amountFor(p, want, cells, routingData))
        }
    }

    /** The tap question answered: Load → the regions load (modal), Not now → nothing. */
    fun answerLoadAsk(load: Boolean) { val a = loadAsk ?: return; loadAsk = null; if (load) loadArea(a.at) }
    /** The overview pill tapped (owner, 2b): loads at once; the loading window says the size, Abbrechen stops it. */
    fun loadArea(p: GeoPoint) {
        if (mode == AppMode.PLAN && cells.downloadsAvailable) safeCells("tap") { showPlaceJob(cellTriggers.pointSet(p, com.onpath.app.cells.CellWhy.TAPPED).tagged(LoadTag(LoadWhy.POINT, p))) }
    }

    /**
     * T1: the user set these points (hold → Start here / Go here, a stop, a moved point). A very long plan's points come
     * only after its question was answered (the ViewModel's cellsForNewPoints).
     */
    fun pointsSet(before: List<GeoPoint>, after: List<GeoPoint>) {
        val fresh = com.onpath.app.cells.CellTriggers.newPoints(before, after)
        // with the way to the new point: else the first route could only go round what is missing (or find none)
        val ways = after.zipWithNext().filter { (a, b) -> a in fresh || b in fresh }
        if (fresh.isNotEmpty()) routingFor(if (after.size == 2) after else fresh, wait = fresh.size <= 3, ways = if (fresh.size <= 3) ways else emptyList())
        if (fresh.size > 3) return // a whole route loaded / restored: T4 covers its corridor
        for (p in fresh) safeCells("point") {
            val j = cellTriggers.pointSet(p)
            // a point set there answers "map for here?" and lifts an earlier "Not now" for those areas
            j?.cells?.let { c -> hereDeclined.removeAll(c.toSet()); if (hereAsk?.own in c) hereAsk = null }
            showCellJob(j.tagged(LoadTag(LoadWhy.POINT, p)))
        }
    }

    /**
     * Strip → "Load now over mobile data" (owner): the waiting cells of this card load now, once – the
     * "Maps only on Wi-Fi" setting stays.
     */
    fun cellCardMobileYes() {
        val job = cellJob ?: return
        val waiting = cells.waitingForMobileApproval().map { it.first }.filter { it in job.cells }
        Problems.trace("cells", "Load now over mobile data: ${waiting.size} waiting region(s) of the card")
        safeCells("mobile") { cells.approveMobile(waiting) }
    }

    /**
     * Loading modal → "Load now over mobile data" (owner): what the modal waits for (map regions and
     * routing data) loads once over mobile data; the setting stays.
     */
    fun loadModalOnMobile() {
        val waiting = cells.waitingForMobileApproval().map { it.first }.filter { it in loadModalFor }
        Problems.trace("cells", "Load now over mobile data: ${waiting.size} waiting region(s) of the loading modal" +
            if (routingModal) " + routing data" else "")
        if (waiting.isNotEmpty()) safeCells("mobile") { cells.approveMobile(waiting) }
        if (routingModal) safeRouting("mobile") { routingData.loadOnMobileOnce() }
    }

    /** Card → "Only on Wi-Fi": the question goes, the card says the areas wait for Wi-Fi. */
    fun cellCardWifiOnly() { mobileDeclined = true }

    /** Card → "Retry": ask again for the cells that failed. */
    fun cellCardRetry() {
        safeRouting("retry") { routingData.retry(force = true) }
        val job = cellJob ?: return
        val failed = job.cells.filter { cells.state(it) is com.onpath.app.cells.CellState.Failed }
        val own = failed.filter { it == job.own }
        if (jobWaited) loadModalFor = loadModalFor + failed
        safeCells("retry") {
            if (own.isNotEmpty()) cells.request(own, com.onpath.app.cells.CellReason.POINT)
            val rest = failed - own.toSet()
            if (rest.isNotEmpty()) cells.request(rest, com.onpath.app.cells.CellReason.NEAR, ownPoint = false)
        }
    }

    /** Card → OK / Not now / ×: the card goes; cells still loading go on (Settings → Offline maps shows them). */
    fun closeCellCard() { if (cellJob == null) firstStartHidden = true; cellJob = null; mobileDeclined = false }

    /** „Abbrechen“ (owner 2026-12-25): the [first] map really stops, its routing data and after a restart too; a place's only what its window alone asked for. */
    fun stopMap(first: Boolean) { if (first) stopFirstMap() else { safeCells("cancel") { placeLoad.stop() }; closeCellCard() }; hideLoadModal() }
    private fun stopFirstMap() { firstMapWhy.stop(); placeLoad.here = null; if (waypoints.isEmpty()) safeRouting("cancel") { routingData.cancel() }; cancelCellLoading() }
    /** Overlay → Cancel: stop loading the areas of this job (installed ones stay; setting a point there asks again). */
    fun cancelCellLoading() {
        val job = cellJob ?: return; Problems.trace("cells", "Loading of ${job.cells.size} region(s) stopped by the user")
        safeCells("cancel") { cells.cancel(if (job.why == com.onpath.app.cells.CellWhy.UPDATE) job.cells else FirstMapReason.dropped(job, cells.installed.value.mapTo(HashSet()) { it.id }, cells.states.value.keys)) }
        closeCellCard()
    }

    /** Offline maps → "Clear all" is not offered while a tour runs (its map must not change under the user's feet). */
    val mapsLocked: Boolean get() = recState.value != null || mode == AppMode.NAVIGATE

    /**
     * Settings → Offline maps → "Clear all" (owner): every downloaded
     * map area and every waiting request goes, the world overview stays; the area of the position (T3) and the next
     * point set load again as on a new install. Not during a tour.
     */
    fun clearAllMaps() = removeAreas("clear all") {
        if (mapsLocked) { Problems.info("cells", "Clear all refused: a tour runs"); return@removeAreas }
        val bytes = offlineBytes(cells.installed.value.map { it.id })
        val all = cells.clearAll()
        if (all.isNotEmpty()) removeRoutingParts(all, emptyList())
        cleanupPreview = null
        closeCellCard(); t3Pending = true; firstMapWhy.asked()
        // the user confirmed it on the Offline maps page: the result is a plain line there, nothing on the map (owner)
        offlineResult = OfflineResult.removed(all.size, bytes, afterTour = false)
    }

    /**
     * Settings → Offline maps → "Clear all" / "Clean up" remove: a failure keeps a persistent message (the line on the
     * page is only for success).
     */
    private inline fun removeAreas(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) {
            Problems.error("cells", "Offline maps: $what failed", e)
            offlineResult = null
            sayError(Txt.s(Res.string.msg_maps_remove_failed), NoticePlace.SETTINGS)
        }
    }

    /** Bytes of [ids] on the phone (map + routing data), as Offline maps lists them. */
    private fun offlineBytes(ids: List<com.onpath.app.cells.CellId>): Long {
        val routing = routingBytesCache?.second.orEmpty()
        val set = ids.toSet()
        return cells.installed.value.filter { it.id in set }.sumOf { it.totalBytes + (routing[it.id] ?: 0L) }
    }

    /** Offline maps: what the last Clean up / Clear all removed ("37 areas removed · 450 MB freed"); until the page is left. */
    var offlineResult by mutableStateOf<String?>(null)

    /** Settings → Offline maps → "Clean up": what would go, shown before anything is removed ([confirmCleanup]). */
    fun prepareCleanup() {
        val installed = cells.installed.value
        val removing = cells.removing()
        val planLine = route?.points?.takeIf { it.size >= 2 } ?: waypoints.toList()
        val planActivity = host.activity
        val rec = recState.value
        val tour = rec?.track.orEmpty()
        val followed = rec?.nav?.line.orEmpty()
        val pos = tracker.location.value?.let { GeoPoint(it.latitude, it.longitude) }
        val routingBytes = routingBytesCache?.second.orEmpty()
        scope.launch {
            val preview = try {
                withContext(Dispatchers.IO) {
                    // each saved route keeps the corridor of its own activity (unknown / unreadable → the largest)
                    val savedWithActivity = db.listTours().filter { it.kind != com.onpath.app.data.TourKind.RECORDED }
                        .map { t -> db.loadSegments(t.id).flatten().map { GeoPoint(it.lat, it.lon) } to
                            com.onpath.app.debug.enumOrNull<com.onpath.app.routing.Activity>(t.activity, "cells") }
                        .filter { it.first.isNotEmpty() }
                    val saved = savedWithActivity.map { it.first }
                    // the running tour keeps the largest corridor (tourActivity unknown): robust, never less than it loaded
                    val inputs = com.onpath.app.cells.MapCleanup.Inputs(planLine, saved, tour, followed, pos,
                        planActivity = planActivity, savedActivities = savedWithActivity.map { it.second })
                    val sizes = installed.filter { it.id !in removing }.map { it.id to it.totalBytes + (routingBytes[it.id] ?: 0L) }
                    val plan = com.onpath.app.cells.MapCleanup.plan(sizes, inputs)
                    CleanupPreview(plan.remove, plan.removeBytes, buildList {
                        if (planLine.isNotEmpty()) add(Txt.s(Res.string.msg_cleanup_keeps_plan))
                        if (saved.isNotEmpty()) add(Txt.s(Res.string.msg_cleanup_keeps_saved))
                        if (rec != null) add(Txt.s(Res.string.msg_cleanup_keeps_tour))
                        if (pos != null) add(Txt.s(Res.string.msg_cleanup_keeps_position))
                    })
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                Problems.error("cells", "Clean up could not work out which map areas are needed; nothing removed", e)
                sayError(Txt.s(Res.string.msg_cleanup_not_possible), NoticePlace.SETTINGS)
                return@launch
            }
            Problems.trace("cells", "Clean up preview: ${preview.remove.size} region(s) could go (${preview.bytes / 1_048_576} MB); keeps " +
                preview.keeps.joinToString().ifEmpty { "nothing in use" })
            cleanupPreview = preview
        }
    }

    /** "Clean up" → Remove: the areas of [cleanupPreview] go (after the tour if one runs); routing data they alone need too. */
    fun confirmCleanup() {
        val p = cleanupPreview ?: return
        cleanupPreview = null
        if (p.remove.isEmpty()) return
        removeAreas("clean up") {
            val kept = cells.installed.value.map { it.id }.filter { it !in p.remove }
            cells.delete(p.remove, "Clean up in Settings")
            removeRoutingParts(p.remove, kept)
            offlineResult = OfflineResult.removed(p.remove.size, p.bytes, afterTour = mapsLocked)
        }
    }

    /** Areas with the detailed map (installed cells, region package) for the style's overview cover. */
    fun detailedAreas(): List<DoubleArray> = cells.detailedAreas()

    /** Boxes of the installed region packages (z7–9, map-cells.md): the style's region view there. */
    fun packageAreas(): List<DoubleArray> = cells.packageAreas()

    /** The wait window is on screen: the quiet map pill and the overview pill stay away (one notice, owner). */
    var loadWindowShown by mutableStateOf(false); var hereChecking by mutableStateOf(false); private set // the server is asked for the map here: it loads or a question follows

    /** A large part of the visible box has no detailed map ([OverviewHintRule], any zoom): its areas; null = no. */
    fun overviewOnly(south: Double, west: Double, north: Double, east: Double) = OverviewHintRule.without(south, west, north, east, cells::hasDetailedMap)

    /** Every fix: T3 (first usable fix after start / return in Plan). */
    private fun cellsForFix(loc: android.location.Location) {
        val p = GeoPoint(loc.latitude, loc.longitude)
        val acc = if (loc.hasAccuracy()) loc.accuracy else null
        val onTour = recState.value != null || mode == AppMode.NAVIGATE
        if (t3Pending && startModeKnown && !onTour && (acc == null || acc <= cellTriggers.hereLimitM())) {
            t3Pending = false
            // owner (e.g. in a car): opening the app loads the map for here silently only when the server
            // has it ready (seconds) or it is the phone's first; when it must be built first (minutes) the question box asks.
            safeCells("position") {
                val want = cellTriggers.preview(p, com.onpath.app.cells.CellWhy.HERE)
                val own = want.firstOrNull()
                if (own == null) { hereAsk = null; if (!firstMapStopped) placeLoad.here = p; return@safeCells } // there, or asked for already
                if (!cells.downloadsAvailable || own in hereDeclined || firstMapStopped) return@safeCells
                scope.launch {
                    val built = try { hereChecking = true; withContext(Dispatchers.IO) { cells.builtOnServer(want) } } finally { hereChecking = false }
                    if (cellTriggers.hereUnasked(want, built)) {
                        Problems.trace("cells", "Map for here comes unasked (${want.size} area(s), ${built?.size ?: "?"} ready on the server)")
                        loadHere(p, acc)
                    } else {
                        hereAsk = HereAsk(p, acc, own, want.size, MapBeside.amountFor(p, want, cells, routingData),
                            mustBuild = built != null)
                        Problems.trace("cells", "Asking whether to load the map for here (${want.size} area(s), " +
                            (if (built == null) "server status unknown" else "${want.size - built.size} to be built") + ")")
                    }
                }
            }
        }
        // T5 (on tour, near the edge of the map) runs in the recording service – also with the screen off
    }

    /**
     * After a route was computed in Plan (owner: "at the moment I plan, I want a recent map"; nothing is updated while
     * the app is idle): newer versions of the installed map areas along it (quiet; the map is veiled for
     * the seconds a ready one loads). Newer routing data: the ViewModel's checkRoutingData.
     */
    fun freshenAlong(line: List<GeoPoint>, corridor: List<com.onpath.app.cells.CellId>?, activity: com.onpath.app.routing.Activity?) {
        safeCells("fresh") {
            val asked = cellTriggers.freshenAlong(line, corridor, activity)
            tagLoads(asked, LoadTag(LoadWhy.REFRESH))
            if (asked.isNotEmpty()) Problems.info("cells", "Checking ${asked.size} map area(s) along the route for a newer version")
        }
    }

    // ---------------- background downloads: visible and stoppable (owner) ----------------

    private val bgProgress = BackgroundProgress()
    /** Plan: a message box, the quiet pill or the download chip is on screen (hints below the search bar move down). */
    var backgroundStripShown by mutableStateOf(false); var topBoxShown by mutableStateOf(false) // a message box / notice pill stands there (not only the sign)
    /** Bottom of that box / pill / chip below the status bar in dp (measured); hints go below it. */
    var backgroundStripBottomDp by mutableStateOf(0)

    /**
     * What loads in the background now (map regions, routing data the user does not wait for in the modal); null =
     * nothing, or the loading modal is open. Called about every second by the strip / chip.
     */
    fun backgroundDownloadUi(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>): BackgroundDownloadUi? =
        // the wait window shows these loads (form A); the sign comes when it goes
        if (loadModalFor.isNotEmpty() || routingModal || firstMapWait) null else try {
        // newer versions of installed areas: told in the sign's details (no second indicator on the map)
        val installed = cells.installed.value.map { it.id }.toSet()
        val shares = progressMemory.shares
        val cellItems = BackgroundProgress.cellItems(states, cells.tourCells, installed, shares, cells.joining.value,
            BackgroundAction.prepare, android.os.SystemClock.uptimeMillis(), cells::knownSize)
        val r = routingData.status?.takeIf { it.phase == com.onpath.app.data.RoutingDataLoader.Phase.LOADING }
        val items = cellItems + listOfNotNull(r?.let { BackgroundProgress.routingItem(it, shares) })
        val newer = states.count { (c, s) ->
            c in installed && BackgroundProgress.loading(s) && s != com.onpath.app.cells.CellState.Requested
        }
        val eta = (MapUpdates.of(states, installed) as? MapUpdateUi.Preparing)?.minutes
        val groups = loadGroups(states, cellItems, installed, r)
        bgProgress.update(items, cellItems.size, r?.names?.size ?: 0, newer, eta, groups, fate = BackgroundProgress.fate(states, installed, cells.tourCells))?.let { val (done, all) = BackgroundAction.areas(states, installed, cells.holdUpdates, r != null); it.copy(areasDone = done, areasTotal = all, amount = BackgroundAction.amount(states, installed, cells.holdUpdates, cells::knownSize, r, if (all > 0) emptySet() else cells.tourCells)) } // the window's and the notification's count
    } catch (e: Exception) {
        Problems.warn("cells", "Background download status unknown; strip hidden", e); null
    }

    // ---- names of what loads (owner: "Bad Waldsee · 34 %" chip; map areas only have grid ids) ----

    /** Why each map area was asked for, set where the app asks (point, search, route, newer map); main thread only. */
    private val loadTags = HashMap<com.onpath.app.cells.CellId, LoadTag>()
    /** Larger towns of the world overview (read once off the main thread; null = not read yet). */
    @Volatile private var overviewTowns: List<com.onpath.app.map.OverviewTowns.Town>? = null
    private var overviewTownsAsked = false
    /** Nearest town per area ("" = none near). */
    private val townOfCell = HashMap<com.onpath.app.cells.CellId, String>()

    /** Remembers why [cells] load; a more important reason (route > point > newer) is kept. */
    private fun tagLoads(cells: Collection<com.onpath.app.cells.CellId>, tag: LoadTag) {
        val t = tag.copy(sinceMs = android.os.SystemClock.uptimeMillis())
        for (c in cells) { val old = loadTags[c]; if (old == null || t.why.ordinal <= old.why.ordinal) loadTags[c] = t }
    }

    private fun com.onpath.app.cells.CellJob?.tagged(tag: LoadTag): com.onpath.app.cells.CellJob? = also { j -> j?.let { tagLoads(it.cells + it.margin, tag) } }

    /** The overview town nearest to [c]'s centre; null while the towns are read or none is near. */
    private fun townNear(c: com.onpath.app.cells.CellId): String? {
        val towns = overviewTowns
        if (towns == null) {
            if (!overviewTownsAsked) {
                overviewTownsAsked = true
                scope.launch(Dispatchers.IO) {
                    overviewTowns = try { com.onpath.app.map.OverviewTowns.load(app) } catch (e: Exception) {
                        Problems.warn("cells", "Town names of the world overview not readable; loading areas named \"map area\"", e); emptyList()
                    }
                }
            }
            return null
        }
        return townOfCell.getOrPut(c) { com.onpath.app.map.OverviewTowns.nearest(towns, c.center)?.name.orEmpty() }.ifEmpty { null }
    }

    /** What loads, by name: the reason the app knows ([loadTags]), else the nearest overview town. */
    private fun loadGroups(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>, items: List<com.onpath.app.domain.ActionPercent.Item>,
                           installed: Set<com.onpath.app.cells.CellId>, paths: com.onpath.app.data.RoutingDataLoader.Status?): List<LoadGroup> {
        val bytes = items.associate { it.key to it.weight }
        val now = android.os.SystemClock.uptimeMillis()
        // reasons of areas no longer loading go (a moment of grace: a fresh request may not show as loading yet)
        loadTags.entries.removeAll { (c, t) -> !(states[c]?.let(BackgroundProgress::loading) ?: false) && now - t.sinceMs > 10_000 }
        val job = cellJob?.takeIf { it.own != null }
        val touring = recState.value != null
        val entries = states.filter { (c, s) -> "cell:${c.id}" in bytes && BackgroundProgress.loading(s) }.map { (c, s) ->
            val tag = loadTags[c]
            val why = tag?.why ?: when { c in installed -> LoadWhy.REFRESH; touring -> LoadWhy.AHEAD; else -> null }
            val name = tag?.name ?: tag?.at?.let { host.placeName(it) }
            LoadEntry(why, name, townNear(c), waiting = job != null && c in job.cells, bytes = bytes["cell:${c.id}"] ?: 0L,
                phase = LoadNames.phaseOf(s))
        }
        return LoadNames.groups(entries + listOfNotNull(paths?.let { LoadEntry(null, paths = true, bytes = it.totalBytes) }))
    }

    /** Settings → Offline maps / the strip's details → "Cancel all": every waiting download goes; installed maps stay. */
    fun cancelAllDownloads() {
        safeCells("cancel all") { cells.cancelAll() }
        safeRouting("cancel all") { routingData.cancel() }
        loadModalFor = emptySet(); routingModal = false; multiDayModal = false; background.clear(); placeLoad.kept(); placeLoad.here = null
        cellJob = null
    }

    /** Map cell triggers never break planning: a failure is logged, planning goes on. */
    private inline fun safeCells(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Problems.error("cells", "Map download trigger ($what) failed; planning goes on", e) }
    }

    // ---------------- Settings → Offline maps ----------------

    /** Place names of installed cells ("Meran", "near Lana") from the offline index; filled by [loadAreaNames]. */
    var areaNames by mutableStateOf<Map<com.onpath.app.cells.CellId, String>>(emptyMap())
        private set

    /** Settings opened: name the installed areas (offline index, built once; coordinates until then / without). */
    fun loadAreaNames() {
        val todo = cells.installed.value.map { it.id }.filter { it !in areaNames }
        if (todo.isEmpty()) return
        scope.launch {
            val index = try { host.offlineIndex() } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) { Problems.info("cells", "No place index for map area names; coordinates shown", e); return@launch }
            val names = withContext(Dispatchers.IO) {
                todo.associateWith { c ->
                    com.onpath.app.search.RouteNamer.label(c.center, com.onpath.app.search.RouteNamer.placesNear(index, listOf(c.center)))
                }.filterValues { it != null }.mapValues { it.value!! }
            }
            areaNames = areaNames + names
        }
    }

    fun offlineMapsUi(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>,
                      installed: List<com.onpath.app.cells.CellStore.InstalledCell>): OfflineMapsUi {
        val fmt = SimpleDateFormat(Txt.s(Res.string.msg_date_pattern_area), Locale.getDefault())
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        val sorted = installed.sortedBy { areaNames[it.id] ?: it.id.id }
        // the map of a region includes its routing data (owner); a part shared by regions counts once.
        // Computed once per change of the regions or the routing data – not on every progress tick
        val key = sorted.map { it.id } to routingData.store.version
        val routingBytes = routingBytesCache?.takeIf { it.first == key }?.second ?: try {
            com.onpath.app.data.RoutingTiles.bytesPerCell(sorted.map { it.id }) { k ->
                com.onpath.app.routing.Rd5Parts.Part.parse(k)?.let { routingData.store.sizeOnPhone(it) } ?: 0L
            }.also { routingBytesCache = key to it }
        } catch (e: Exception) {
            Problems.warn("routing", "Routing data sizes for Offline maps not readable; map sizes only", e); emptyMap()
        }
        val removing = try { cells.removing() } catch (e: Exception) { Problems.warn("cells", "Areas being removed unknown", e); emptySet() }
        val areas = sorted.map { c ->
            val built = c.built?.take(10)?.let { b -> runCatching { iso.parse(b) }.getOrNull() } // expected: an unreadable build date (older format) just shows no date
            val st = states[c.id]
            OfflineArea(c.id.id, areaNames[c.id] ?: coordName(c.id), c.totalBytes + (routingBytes[c.id] ?: 0L),
                fmt.format(built ?: Date(c.installedAt)),
                if (c.id in removing) Txt.s(Res.string.msg_area_removed_after_tour) else st?.takeIf { it !is com.onpath.app.cells.CellState.Ready && it != com.onpath.app.cells.CellState.None }
                    // the same three texts everywhere (owner): wird vorbereitet · lädt · fast fertig – the number is the sign's
                    ?.let { if (BackgroundProgress.loading(it) && it != com.onpath.app.cells.CellState.Requested) LoadNames.phaseOf(it).text else it.label() })
        }
        val ids = installed.map { it.id }.toSet()
        val loading = states.count { (c, s) -> c !in ids && s !is com.onpath.app.cells.CellState.Failed && s != com.onpath.app.cells.CellState.None }
        // what still waits to download – visible and stoppable (owner)
        val w = try { cells.waiting() } catch (e: Exception) { Problems.warn("cells", "Waiting downloads unknown", e); null }
        val r = try { routingData.status } catch (e: Exception) { Problems.warn("routing", "Routing downloads unknown", e); null }
        val waiting = WaitingDownloads(w?.regions ?: 0, r?.names?.size ?: 0,
            (w?.knownBytes ?: 0L) + (w?.unknownSize ?: 0) * BackgroundProgress.ESTIMATE_BYTES + (r?.let { it.totalBytes - it.doneBytes } ?: 0L))
        return OfflineMapsUi(cells.downloadsAvailable, areas, settings.mapsWifiOnly, loading, waiting.takeIf { it.any },
            cleanup = cleanupPreview, result = offlineResult, clearAllBlocked = if (mapsLocked) Txt.s(Res.string.msg_clear_all_blocked) else null)
    }

    private fun coordName(c: com.onpath.app.cells.CellId): String = c.center.let {
        "%.2f° %s, %.2f° %s".format(Locale.ROOT, kotlin.math.abs(it.lat), if (it.lat >= 0) "N" else "S",
            kotlin.math.abs(it.lon), if (it.lon >= 0) "E" else "W")
    }

    /** Settings → "Update maps now": ask for newer versions of every installed area. */
    fun updateMapsNow() = safeCells("update") {
        val all = cells.installed.value.map { it.id }
        val asked = cells.request(all, com.onpath.app.cells.CellReason.REFRESH, ownPoint = false)
        // the page's own result line (like a removal), not a message
        offlineResult = if (asked.isEmpty()) Txt.s(Res.string.msg_maps_already_checking)
            else Txt.p(Res.plurals.msg_maps_checking, asked.size, asked.size)
    }

    fun deleteMapArea(id: String) {
        val c = com.onpath.app.cells.CellId.parse(id) ?: return
        val kept = cells.installed.value.map { it.id }.filter { it != c }
        safeCells("delete") { cells.delete(listOf(c), "deleted in Settings: ${areaNames[c] ?: c.id}") }
        removeRoutingParts(listOf(c), kept)
    }

    /**
     * Routing parts under deleted regions that no remaining region needs go too (owner: routing data is part
     * of a region's map). Parts loaded for a point or a route outside every region stay. Background, never during a tour.
     */
    private fun removeRoutingParts(deleted: List<com.onpath.app.cells.CellId>, kept: List<com.onpath.app.cells.CellId>) {
        if (recState.value != null) return // the tour's router may need them; they go with the next delete
        scope.launch(Dispatchers.IO) {
            safeRouting("delete") {
                val parts = com.onpath.app.data.RoutingTiles.unneeded(deleted, kept).mapNotNull { com.onpath.app.routing.Rd5Parts.Part.parse(it) }
                val freed = routingData.store.remove(parts)
                if (freed > 0) {
                    Problems.info("routing", "Routing data of deleted map areas removed (${freed / 1_048_576} MB, ${parts.joinToString()})")
                    withContext(Dispatchers.Main) { host.invalidateEngine() }
                }
            }
        }
    }
    /**
     * Settings → Diagnostics → "Download routing data": the 1° parts at the map centre from our server (normally they
     * come by themselves with the map – owner: no separate "routing data" for the user).
     */
    fun downloadRoutingData() {
        if (dataBusy != null) return
        val (lat, lon, _) = host.initialCamera()
        val keys = com.onpath.app.data.RoutingTiles.forPoints(listOf(GeoPoint(lat, lon)))
        val miss = try { routingData.missing(keys) } catch (e: Exception) {
            Problems.warn("routing", "Routing data check failed", e); keys
        }
        if (miss.isEmpty()) { sayInfo(Txt.s(Res.string.msg_routing_data_present), NoticePlace.SETTINGS); return }
        // the same loader as the automatic download (one writer per file); an explicit tap loads on mobile data too
        manualRouting = miss.first()
        dataBusy = Txt.s(Res.string.msg_routing_data_busy)
        safeRouting("manual") { routingData.ensure(miss, ignoreWifiOnly = true) }
    }
}
