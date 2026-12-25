package com.onpath.app.ui.sync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.cells.BrowserToursLoad
import com.onpath.app.cells.BrowserToursMaps
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellSource
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.TourCorridor
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.plansync.RouteItems
import com.onpath.app.routing.Activity
import com.onpath.app.ui.routes.ToursStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/**
 * Browser tours load their maps by themselves (owner + captain):
 *  - step 1, the count: their corridor areas into the event log ([BrowserToursMaps]) once after the first sync pass of this app
 *    start and after every pass that changed tours;
 *  - step 2, the queue: after those passes – and whenever something it waits for may have changed ([recheck]: a later pass, a
 *    new map generation, a tour routed on the phone) – every browser tour whose corridor lacks detail areas asks for them,
 *    quietly (CORRIDOR, never the own point), by the rules of [BrowserToursLoad]: the day's areas, „Karten nur im WLAN“, a
 *    large tour only on Wi-Fi unless tapped ([load]), 2 GB stay free. The areas it asked for are kept beside the plan's
 *    corridor ([CellSource.browserTours]);
 *  - [maps]: each browser tour's ✓ / ⟳ / ⚠ for My routes.
 * Runs on [io], one run at a time – a call while one runs runs once more after it. Calls on the main thread.
 */
class ToursMapCount(
    private val tours: ToursStore,
    /** The map areas (MapCells); null = not ready – nothing counted, nothing asked. */
    private val cells: () -> CellSource?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** The setting „Karten nur im WLAN“ and the network now; null = not known (nothing loads by itself). */
    private val net: () -> BrowserToursLoad.Net? = { BrowserToursLoad.Net(wifiOnly = false, unmetered = true) },
    /** Free bytes where the maps are stored; null = not known (no reserve check). */
    private val freeBytes: () -> Long? = { null },
    /** The day's count of areas asked for, kept over a restart. */
    private val dayCount: BrowserToursLoad.DayCount = BrowserToursLoad.MemoryDayCount(),
    /** Today as "2026-12-06" (the phone's local day). */
    private val today: () -> String = { java.time.LocalDate.now().toString() },
) {
    private var counted = false
    private var job: Job? = null
    private var again = false
    private var countAgain = false
    /** Tours the user tapped „Karten laden“ for in this run of the app: they load on any allowed network, not held by the day. */
    private val tapped = HashSet<Long>()
    /** Areas asked for again once in this run (a request restored at start waits until something says it is still wanted). */
    private val confirmed = HashSet<CellId>()
    /** Something waits (Wi-Fi, the next day, space, a tour still being routed): a later pass looks again. */
    @Volatile private var waiting = false

    /** Each browser tour's maps (by tour id) – My routes' corner sign and red line; a tour not in it shows none. */
    var maps by mutableStateOf<Map<Long, BrowserToursLoad.TourMaps>>(emptyMap())
        private set

    /** A sync pass ended ([SyncDriver.onReport], main thread): the first one and every one that changed tours count and load; any later one loads what waits. */
    fun afterPass(toursChanged: Boolean) {
        if (counted && !toursChanged) { if (waiting) run(count = false); return }
        counted = true
        run(count = true)
    }

    /** Something a waiting tour waits for may have changed (a map generation, a tour routed here): look again. */
    fun recheck() { if (counted) run(count = false) }

    /** The network as the last run or change saw it ([networkChanged]). */
    @Volatile private var lastNet: BrowserToursLoad.Net? = null

    /**
     * The network changed (MapCells' network signal – the app passes it on, no timer of its own): when it opened what a waiting
     * tour may wait for ([BrowserToursLoad.opened]: Wi-Fi came, „nur WLAN“ went off), look again at once – no sync pass needed.
     */
    fun networkChanged() {
        val now = try { net() } catch (e: Exception) { Problems.warn("cells", "Network unknown – browser tours' maps wait", e); null } ?: return
        val was = lastNet; lastNet = now
        if (counted && waiting && BrowserToursLoad.opened(was, now)) {
            Problems.trace("cells", "Browser tours' queue: network opened (Wi-Fi ${now.unmetered}, nur WLAN ${now.wifiOnly}) – looks again")
            run(count = false)
        }
    }

    /** The user's „Karten laden“ in [tourId]'s box: now, on any network the setting allows (rule 3), not held by the day. */
    fun load(tourId: Long) {
        tapped += tourId
        Problems.trace("cells", "Browser tours' queue: tour $tourId – „Karten laden“ tapped, loads now")
        counted = true
        run(count = false)
    }

    private fun run(count: Boolean) {
        if (count) countAgain = true
        if (job?.isActive == true) { again = true; return }
        job = scope.launchSafe("cells", "Browser tours' maps") {
            do {
                again = false
                val withCount = countAgain; countAgain = false
                val taps = tapped.toSet()
                val shown = kotlinx.coroutines.withContext(io) { runNow(withCount, taps) }
                if (shown != null) maps = shown
            } while (again)
        }
    }

    /** The browser tours on the phone: planned routes in the shared list (synced, not in the bin, no "Zuletzt" draft). */
    private fun browserTour(t: Tour) = t.kind == TourKind.PLANNED && RouteItems.synced(t) && t.deletedMs == null && !t.draft && t.uuid.isNotEmpty()

    /** One run (off the main thread): the count if [withCount], then the queue. Null = nothing known (no change to [maps]). */
    private fun runNow(withCount: Boolean, taps: Set<Long>): Map<Long, BrowserToursLoad.TourMaps>? {
        val c = cells() ?: return null
        val list = try { tours.listTours().filter(::browserTour) } catch (e: Exception) {
            Problems.warn("cells", "Browser tours not read – their maps not counted or loaded now", e); return null
        }
        val lines = list.mapNotNull { t ->
            val line = try { tours.loadSegments(t.id).flatten().map { it.toGeo() } } catch (e: Exception) {
                Problems.warn("cells", "Line of browser tour ${t.id} not read – its maps left out now", e); return@mapNotNull null
            }
            BrowserToursMaps.TourLine(t.id, line, Activity.entries.firstOrNull { it.name == t.activity }, t.days != null,
                stopsOnly = line.size <= t.waypoints.size)
        }
        if (withCount) {
            val count = BrowserToursMaps.count(lines, c)
            Problems.trace("cells", BrowserToursMaps.summary(count))
            BrowserToursMaps.details(count).forEach { Problems.trace("cells", it) }
        }
        return queue(lines, c, taps)
    }

    /**
     * The queue: tour after tour as listed (the newest first), an area shared by two tours asked for once. A tour only as its
     * stops (not routed here yet) asks along its stops – its routed corridor follows when it is routed ([recheck]).
     */
    private fun queue(lines: List<BrowserToursMaps.TourLine>, c: CellSource, taps: Set<Long>): Map<Long, BrowserToursLoad.TourMaps> {
        val net = try { net() } catch (e: Exception) { Problems.warn("cells", "Network unknown – browser tours' maps wait", e); null }
        if (net != null) lastNet = net
        var free = try { freeBytes() } catch (e: Exception) { Problems.warn("cells", "Free storage unknown – no 2 GB check now", e); null }
        val day = today()
        val keep = LinkedHashSet<CellId>(); val wifi = LinkedHashSet<CellId>()
        val askedNow = HashSet<CellId>()
        val states = LinkedHashMap<Long, BrowserToursLoad.TourMaps>()
        var waits = false
        for (t in lines) {
            val areas = BrowserToursMaps.corridorOf(t, c)
            val inst = c.installedAmong(areas).toSet()
            val notOnPhone = areas.filter { it !in inst && !c.hasDetailedMap(it.center) }
            val tap = t.id in taps
            val tourBytes = bytesOf(notOnPhone, c)
            keep += notOnPhone
            // a large tour not tapped: its areas load only on Wi-Fi – also those asked for in an earlier run (rule 3)
            if (!tap && tourBytes >= CellTriggers.ASK_BYTES) wifi += notOnPhone
            c.browserTours(keep.toSet(), wifi.toSet()) // before any request: a plan's keepCorridor must not drop them meanwhile
            val notAsked = c.missing(notOnPhone).filter { it !in askedNow }
            // asked for already (an earlier run): once again, so a request restored at the app start counts as wanted
            (notOnPhone - notAsked.toSet() - askedNow).filter { confirmed.add(it) }.takeIf { it.isNotEmpty() }
                ?.let { c.request(it, CellReason.CORRIDOR, ownPoint = false) }
            var wait: BrowserToursLoad.Wait? = null
            if (notAsked.isNotEmpty() && c.downloadsAvailable) {
                val go = if (net == null) BrowserToursLoad.Go(emptyList(), BrowserToursLoad.Wait.WIFI)
                    else BrowserToursLoad.decide(notAsked, tourBytes, { bytesOf(it, c) }, tap, net, free, BrowserToursLoad.leftToday(dayCount.stored, day))
                wait = go.wait
                if (go.load.isNotEmpty()) {
                    val added = c.request(go.load, CellReason.CORRIDOR, ownPoint = false)
                    askedNow += go.load; confirmed += go.load
                    dayCount.stored = BrowserToursLoad.add(dayCount.stored, day, added.size)
                    free = free?.minus(bytesOf(go.load, c))
                    Problems.trace("cells", "Browser tours' queue: tour ${t.id}${if (tap) " (tapped)" else ""} asked for ${added.size} of ${notAsked.size} missing area(s)" +
                        (go.wait?.let { " – the rest waits (${it.name.lowercase()})" } ?: ""))
                } else Problems.trace("cells", "Browser tours' queue: tour ${t.id}${if (tap) " (tapped)" else ""} waits with ${notAsked.size} missing area(s) (${go.wait?.name?.lowercase()})")
            }
            if (wait != null || t.stopsOnly) waits = true
            val stillNotAsked = c.missing(notOnPhone).count { it !in askedNow }
            BrowserToursLoad.stateOf(areas.size, notOnPhone.size, stillNotAsked, wait)?.let { states[t.id] = if (it.offline == BrowserToursLoad.Offline.MISSING) it.copy(bytes = tourBytes) else it }
        }
        c.browserTours(keep.toSet(), wifi.toSet())
        waiting = waits
        return states
    }

    private fun bytesOf(areas: Collection<CellId>, c: CellSource): Long =
        areas.sumOf { c.knownSize(it)?.takeIf { s -> s > 0 } ?: TourCorridor.CELL_BYTES }
}
