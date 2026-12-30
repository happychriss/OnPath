package com.onpath.app.cells

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.*
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Network as the download rules see it (Android: [AndroidNetworkStatus]). */
interface NetworkStatus {
    fun connected(): Boolean
    /** Wi-Fi / Ethernet / unmetered: downloads without asking. */
    fun unmetered(): Boolean
}

/**
 * The app side of map cells (docs/design/map-cells.md): requests cells from the doorman, polls their status
 * while the app is in the foreground, downloads ready cells (`.part` + Range resume + sha256), joins them into the
 * [CellStore] and tells the map to reload ([generation]). Requests are kept in `cells/requests.json` and continue on the next app
 * start. Polling runs in the foreground, and in the background only while a tour ([tourInBackground]) or MapLoadService ([loadInBackground]) runs.
 *
 * Mobile data rule (owner): everything loads on mobile data by default; Settings → "Maps only on Wi-Fi"
 * ([wifiOnly]) makes cells wait as [CellState.WaitingForWifi] (or until [approveMobile]). Newer versions of installed
 * cells are not downloaded while [holdUpdates] (a tour runs).
 *
 * Thread model: one worker coroutine in [scope] does all network and disk work; public calls only change the queue
 * and wake it. Never throws to the caller; every failure becomes a plain [CellState] and a Problems entry.
 *
 * Region packages (z7 [CellId]s, map-cells.md) ride along quietly: whenever cells are installed or asked for, the
 * packages under them (and across a package edge next to them) are asked for with [CellReason.PACKAGE]
 * ([ensurePackages]), sent and polled in calls of their own (a server without packages cannot break the cells' calls),
 * downloaded after the cells and joined into the same store generations. They are never in [states] / [installed] (the
 * card, the modal and Settings show the regions the user asked for); [packages] lists them, [packageAreas] gives the
 * style their boxes.
 */
class MapCells(
    val store: CellStore,
    /** null when the build has no map server key: requests then fail with a plain reason. */
    private val api: CellApi?,
    private val network: NetworkStatus,
    private val scope: CoroutineScope,
    /** Version of this app ("0.8.0"), for the manifest's min_app. */
    private val appVersion: String,
    /** Seconds the server asks to wait → milliseconds to wait (tests shorten it). */
    private val pollDelayMs: (Int) -> Long = { it * 1000L },
    /** Polling while the app is not on screen and a tour runs (tests shorten it). */
    private val backgroundPollMs: Long = BACKGROUND_POLL_MS,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Few store generations (a long route must not write dozens): cells finished within this window are joined into
     * the map in ONE generation – while other cells are still being built or downloaded, the worker waits up to this
     * long after the last finished one (at most [maxBatchMs] after the first).
     */
    private val batchMs: Long = BATCH_MS,
    private val maxBatchMs: Long = MAX_BATCH_MS,
    /** A point request younger than this is never dropped (the trigger just asked; the card may not show it yet). */
    private val freshMs: Long = FRESH_MS,
    /** Ask for region packages with the cells (map-cells.md); off in tests about the cells alone. */
    private val regionPackages: Boolean = true,
    /**
     * Hash of the routing profiles this app routes with ([com.onpath.app.routing.RouterClassHash]); installed cells
     * whose router classes come from other profiles are reported and refreshed ([RouterClassCheck]). Null = no check.
     */
    routerClassHash: (() -> String?)? = null,
    /**
     * The storage of the data folder (field: not readable for about a minute after a phone restart). Until it
     * is ready the store is not read, nothing is joined, removed or downloaded and requests wait in memory ([closed]).
     */
    private val storage: com.onpath.app.data.StorageGate = com.onpath.app.data.StorageGate.ALWAYS,
    /** The user's own new area is joined before its neighbours only when those need at least this much longer ([CellLoadOrder.ownFirst]). */
    private val ownFirstMinMs: Long = CellLoadOrder.OWN_FIRST_MIN_MS,
    /** „Karten im WLAN aktuell halten“ is on and the battery allows it ([NewerMaps]); null = newer maps never come by themselves. */
    newerWanted: (() -> Boolean)? = null, newerStartMs: Long = NewerMaps.START_DELAY_MS,
) : CellSource {
    private val routerClasses = routerClassHash?.let { RouterClassCheck(it) }
    private val newer = NewerMaps(this, api, newerWanted, now, newerStartMs, ::downloadAndInstall)

    // ------------------------------------------------------------------------------------------- public state

    private val _states = MutableStateFlow<Map<CellId, CellState>>(emptyMap())
    /** State of every cell the app knows (installed, asked for, failed). Cells not in the map are [CellState.None]. */
    val states: StateFlow<Map<CellId, CellState>> = _states

    private val _installed = MutableStateFlow<List<CellStore.InstalledCell>>(emptyList())
    /** Installed cells (id, version, size). */
    val installed: StateFlow<List<CellStore.InstalledCell>> = _installed

    /** States of region packages (kept apart from [states]: the UI's card / modal never show them). */
    private val _packageStates = MutableStateFlow<Map<CellId, CellState>>(emptyMap())

    private val _packages = MutableStateFlow<List<CellStore.InstalledCell>>(emptyList())
    /** Installed region packages (map-cells.md) – diagnostics; the map style gets their boxes ([packageAreas]). */
    val packages: StateFlow<List<CellStore.InstalledCell>> = _packages

    /**
     * The areas being joined into the map now ([CellState.Installing]) and how far: the bytes of the pieces in / of all
     * ([CellStore.apply]'s progress, owner). Null while nothing is written (an area waits for the others of
     * its batch, or no join runs). The UI reads it as the join step's own progress.
     */
    data class Joining(val cells: Set<CellId>, val done: Long, val total: Long) {
        val fraction: Double get() = if (total <= 0) 0.0 else (done.toDouble() / total).coerceIn(0.0, 1.0)
    }
    private val _joining = MutableStateFlow<Joining?>(null)
    val joining: StateFlow<Joining?> = _joining

    private val _generation = MutableStateFlow(0)
    /** Store generation; changes when the map files changed → reload the map style (and the search index). */
    val generation: StateFlow<Int> = _generation

    /** Settings → "Wi-Fi only" (F-OFF-03): no cell on mobile data, not even the own one. */
    @Volatile var wifiOnly: Boolean = false
        set(v) { field = v; wake() }

    /** Multi-day tours (docs/design/multi-day-tours.md): the corridor cells of the opened trips – kept beside the current plan's corridor ([keepCorridor]). */
    @Volatile var tourCells: Set<CellId> = emptySet()
        set(v) { field = v; wake() }

    internal val browser = BrowserTourCells { wake() }; override fun browserTours(keep: Set<CellId>, wifiOnly: Set<CellId>) = browser.set(keep, wifiOnly) // [BrowserToursLoad]
    /** Wi-Fi / Ethernet / unmetered now (a multi-day tour's map question says whether it waits for Wi-Fi). */
    fun connected(): Boolean = network.connected(); fun unmetered(): Boolean = try { network.unmetered() } catch (e: Exception) {
        Problems.warn("cells", "Network kind unknown – taken as mobile data", e); false
    }

    /** Of [cells]: those that are neither installed nor covered by the region package (a multi-day tour's "maps missing"). */
    fun notOnPhone(cells: List<CellId>): List<CellId> {
        val inst = _installed.value.map { it.id }.toSet()
        return cells.filter { it !in inst && !hasDetailedMap(it.center) }
    }

    /** True while a tour runs (Navigate / recording service): an area that is not on the phone yet is joined as soon as it is loaded
     *  (Chriss 2026-12-27); newer versions of areas that are there, and removals, wait until this goes false ([waitsForTour]). */
    @Volatile var holdUpdates: Boolean = false
        set(v) {
            val was = field; field = v
            if (was && !v) { scope.launch { work.withLock { joinHeld() } }; wake() }
        }

    /** [c] shows already: its newer version brings nothing on the way and rewrites the whole store – after the tour. */
    private fun waitsForTour(c: CellId) = holdUpdates && (if (c.isPackage) _packages.value else _installed.value).any { it.id == c }

    /** The recording service runs a tour: requests are sent and polled also while the app is not on screen (T5 in the background) – at most every [BACKGROUND_POLL_MS]. */
    @Volatile var tourInBackground: Boolean = false
        set(v) { field = v; if (v) wake() }

    /** MapLoadService runs: areas being loaded keep going with the screen off / app in the background. */
    @Volatile var loadInBackground: Boolean = false
        set(v) { field = v; if (v) wake() }

    /** The user drags the map or the sheet: finished cells are not joined now (a generation switch reloads the style), only when this goes false. */
    @Volatile var userBusy: Boolean = false
        set(v) { val was = field; field = v; if (was && !v) wake() }

    /**
     * What the app knows about the user right now, asked right before each download (owner: never a stale or unexpected
     * download). Null (no screen, e.g. only the recording service runs): point requests stay valid.
     */
    interface Relevance {
        /** Cells the user waits for right now (the load modal / the open map card) – always valid. */
        fun waiting(): Set<CellId>
        /** A POINT / NEAR request for [c] still belongs to a planned point, the search mark, the position or a tour. */
        fun stillNear(c: CellId): Boolean
    }
    @Volatile var relevance: Relevance? = null

    /** A screen's state is gone: [r] is removed only when it is still the current one (two screens can overlap at start: the older one, cleared last). */
    @Synchronized fun releaseRelevance(r: Relevance) { if (relevance === r) relevance = null }

    fun state(id: CellId): CellState = (if (id.isPackage) _packageStates.value[id] else _states.value[id]) ?: CellState.None

    /** False when this build has no map server key: the UI says "Map downloads not available in this build". */
    override val downloadsAvailable: Boolean get() = api != null

    /** Folder the map, POI tap and search read from (the store), or null = the data folder. */
    fun mapDir(): File? = store.mapDir()

    // ------------------------------------------------------------------------------------------- cells for places

    /** Own cell + close neighbours within [radiusM] (T1/T3, Q1). Own cell first. */
    override fun cellsAround(p: GeoPoint, radiusM: Double): List<CellId> = CellId.near(p, radiusM)
    /** Corridor cells of a route (T4, F-OFF-02). */
    override fun cellsAlong(line: List<GeoPoint>, corridorM: Double): List<CellId> = CellId.alongLine(line, corridorM)

    /** True when the detailed map covers [p]: an installed cell, or the region package in the data folder. */
    override fun hasDetailedMap(p: GeoPoint): Boolean {
        val c = CellId.at(p) ?: return false
        if (_installed.value.any { it.id == c }) return true
        return region.covers(p)
    }

    /**
     * Areas with the detailed map as [west, south, east, north] boxes: every installed cell and the region package
     * (the style hides the overview there from zoom 10, map/Overview.kt). Never throws.
     */
    fun detailedAreas(): List<DoubleArray> = try {
        _installed.value.map { it.id.bbox } + listOfNotNull(regionBounds())
    } catch (e: Exception) {
        Problems.warn("cells", "Detailed map areas unknown; the overview may show through at the edges", e); emptyList()
    }

    /**
     * Boxes [west, south, east, north] of the installed region packages: there the style draws z7–9 from the detailed
     * map and hides the overview (map/Overview.kt). Never throws.
     */
    fun packageAreas(): List<DoubleArray> = _packages.value.map { it.id.bbox }

    /** Of [cells]: those installed on the phone (after-routing check for newer versions). */
    override fun installedAmong(cells: List<CellId>): List<CellId> = _installed.value.map { it.id }.toSet().let { inst -> cells.filter { it in inst } }

    /** No detailed map area on the phone yet: its first map may come on an approximate position ([CellTriggers.hereLimitM]). */
    override fun noMapYet(): Boolean = _installed.value.none { !it.id.isPackage } && regionBounds() == null

    /** Of [cells]: those neither installed nor already asked for (what a trigger should request). */
    override fun missing(cells: List<CellId>): List<CellId> {
        // storage not ready: nothing is known to be missing (no offer, no request for areas that may be on the phone)
        if (closed) return emptyList()
        val inst = _installed.value.map { it.id }.toSet()
        return cells.filter { it !in inst && !queued(it) && !isFinished(it) }
    }

    // ------------------------------------------------------------------------------------------- actions

    /**
     * Which of [cells] the map server has built already (owner: opening the app loads the map for here silently when
     * it is ready on the server, and asks only when it must be built first). Only reads the status –
     * starts no build. Null when it cannot tell (no key, offline, server error). Blocking: call off the main thread.
     */
    fun builtOnServer(cells: List<CellId>): Set<CellId>? {
        val a = api ?: return null
        if (cells.isEmpty()) return emptySet()
        if (!network.connected()) return null
        return try {
            val answer = cells.chunked(MAX_PER_CALL).flatMap { part -> a.status(part.map { it.id }).cells }.associateBy { it.id }
            for (c in cells) answer[c.id]?.size?.takeIf { it > 0 }?.let { sizes[c] = it } // the question says how much it loads
            cells.filter { answer[it.id]?.state == "ready" }.toSet()
        } catch (e: Exception) {
            Problems.info("cells", "Map server status not available; asking the user instead", e); null
        }
    }

    /**
     * Asks for [cells]. Already installed (except for [CellReason.REFRESH]) or already queued cells are skipped.
     * [ownPoint]: the mobile-data rule's "own cell" (loads on mobile data without asking). Returns the cells added.
     */
    /** Waiting [cells] load next, in their order (the opened day of a trip, then the days after it). */
    fun prefer(cells: List<CellId>) = synchronized(queue) {
        val t = (queue.values.minOfOrNull { it.at } ?: now()) - cells.size
        cells.forEachIndexed { i, c -> queue[c]?.let { queue[c] = it.copy(at = t + i) } }; saveQueue()
    }

    override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> {
        // storage not ready: the request waits in memory and is asked again once the store is read ([start])
        synchronized(held) { if (closed) { held += Held(cells, reason, ownPoint); return emptyList() } }
        val inst = _installed.value.map { it.id }.toSet()
        val added = ArrayList<CellId>()
        var upgraded = false
        synchronized(queue) {
            for (c in cells.distinct()) {
                if (c in queue) {
                    val p = queue[c]!!; if (reason == CellReason.NEWER) continue
                    // asked again (a point there, the corridor of the current plan): it belongs to what asked now – a
                    // corridor request asked for by a point is no longer dropped with the corridor
                    val q = p.copy(ownPoint = p.ownPoint || ownPoint, confirmed = true,
                        reason = if (p.reason == CellReason.NEWER || p.reason == CellReason.CORRIDOR && (reason == CellReason.POINT || reason == CellReason.NEAR)) reason else p.reason)
                    // a waiting entry that may load now (the position reached a tour area that waited for Wi-Fi) must
                    // wake the worker – it sleeps up to IDLE_MS when nothing was allowed (found, flaky test)
                    if (q != p) upgraded = true
                    queue[c] = q
                    continue
                }
                if (if (c in inst) reason != CellReason.REFRESH && reason != CellReason.UPDATE && reason != CellReason.NEWER else reason == CellReason.NEWER) continue
                if (isFinished(c) && reason != CellReason.REFRESH && reason != CellReason.UPDATE) continue
                sent -= c // before the worker can see it: cleared later, a round in between sent it twice
                queue[c] = Pending(c, reason, ownPoint, now(), approvedMobile = false)
                added += c
            }
            saveQueue()
            // the state together with the queue entry (lock order queue → states, as in loadQueue): a worker round
            // dropping the request at once ([prune]) never leaves it "requested" for ever.
            // An UPDATE replaces an installed (outdated) cell: show it as loading, not as ready.
            if (added.isNotEmpty()) update { m ->
                added.forEach { if (reason != CellReason.NEWER && m[it] !is CellState.Ready || reason == CellReason.UPDATE) m[it] = CellState.Requested }
            }
        }
        // the region view around them (quiet, small): the packages these cells need
        if (reason != CellReason.PACKAGE && reason != CellReason.NEWER) ensurePackages(cells)
        if (added.isNotEmpty()) {
            Problems.trace("cells", "Requested ${added.size} region(s) (${reason.name.lowercase()}): ${added.joinToString { it.id }}")
            wake()
        } else if (upgraded) wake()
        return added
    }

    /**
     * Asks for the region packages (map-cells.md) that [extra] cells and every installed or asked-for cell need
     * ([CellId.packagesFor]) and that are neither installed nor asked for; an installed package older than
     * [PACKAGE_CHECK_MS] is asked for again (the server answers "ready" with the same version when nothing is newer).
     * Returns the packages added; one failed in this run waits for the next start. Called at start and per request; never throws.
     */
    fun ensurePackages(extra: Collection<CellId> = emptyList()): List<CellId> = if (!regionPackages || packagesRefused) emptyList() else try {
        val have = _packages.value.associateBy { it.id }
        val cells = (extra.filter { !it.isPackage } + _installed.value.map { it.id } +
            synchronized(queue) { queue.keys.filter { !it.isPackage } }).toSet()
        val t = now()
        val want = CellId.packagesFor(cells).filter { p -> have[p]?.let { t - it.installedAt > PACKAGE_CHECK_MS } ?: true }
        val added = ArrayList<CellId>()
        synchronized(queue) {
            for (p in want) if (p !in queue && !isFinished(p) && state(p) !is CellState.Failed) {
                sent -= p // before the worker can see it, as in [request]
                queue[p] = Pending(p, CellReason.PACKAGE, ownPoint = false, at = t, approvedMobile = false)
                added += p
            }
            if (added.isNotEmpty()) {
                saveQueue()
                // with the queue entry, as in [request]
                update { m -> added.forEach { if (m[it] !is CellState.Ready) m[it] = CellState.Requested } }
            }
        }
        if (added.isNotEmpty()) {
            Problems.trace("cells", "Requested ${added.size} region package(s): ${added.joinToString { it.id }}")
            wake()
        }
        added
    } catch (e: Exception) {
        Problems.warn("cells", "Region packages not requested; the region view stays the world overview there", e)
        emptyList()
    }

    /** The user said yes to mobile data for these cells (the card's question). */
    fun approveMobile(cells: Collection<CellId>) {
        synchronized(queue) { cells.forEach { c -> queue[c]?.let { queue[c] = it.copy(approvedMobile = true) } }; saveQueue() }
        wake()
    }

    /** Cells waiting only for Wi-Fi / the user's yes, with their size (for "3 more cells, 85 MB – now or on Wi-Fi?"). */
    fun waitingForMobileApproval(): List<Pair<CellId, Long?>> =
        _states.value.mapNotNull { (c, s) -> (s as? CellState.WaitingForWifi)?.let { c to it.bytes } }

    /**
     * T4 belongs to the current plan (a long route planned once must not keep downloading after every app start):
     * [keep] = the corridor of the current plan's route, empty when the plan has no route (cleared, long-route question,
     * Cancel, not routed, routing failed). Corridor requests outside it are dropped (a running download stops; installed
     * cells stay); those inside belong to the plan again (after a restart they wait for this). Returns the dropped cells.
     */
    override fun keepCorridor(keep: Collection<CellId>): List<CellId> {
        val plan = keep.toSet() + tourCells; val k = plan + browser.keep; val drop = ArrayList<CellId>() // a multi-day tour's maps (§7) and the browser tours' stay asked for
        synchronized(queue) { planCorridor = plan; planOwn = keep.toSet() // under the lock: a worker round ([prune]) never drops this change's cells before it
            for (p in queue.values.toList()) if (p.reason == CellReason.CORRIDOR) {
                if (p.id in k) { if (!p.confirmed) queue[p.id] = p.copy(confirmed = true) } else { queue.remove(p.id); drop += p.id }
            }
            saveQueue()
        }
        if (drop.isNotEmpty()) {
            update { m -> drop.forEach { c -> if (m[c] !is CellState.Ready) m.remove(c) } }
            Problems.trace("cells", "Dropped ${drop.size} corridor regions – plan changed: ${drop.joinToString { it.id }}")
        }
        if (k.isNotEmpty()) wake()
        return drop
    }

    /** What still waits to download (Settings → Offline maps): regions in the queue, bytes as far as the server told. */
    data class Waiting(val regions: Int, val knownBytes: Long, val unknownSize: Int)

    /** Size of [c] as the server told it, null = not known yet. */
    override fun knownSize(c: CellId): Long? = sizes[c]

    fun waiting(): Waiting {
        val ids = synchronized(queue) { queue.keys.filter { !it.isPackage } }
        val s = ids.map { c -> sizes[c] ?: (state(c) as? CellState.WaitingForWifi)?.bytes }
        return Waiting(ids.size, s.filterNotNull().sum(), s.count { it == null })
    }

    /** Settings → Offline maps → "Cancel all": the whole queue goes (installed maps stay). Returns the dropped cells. */
    fun cancelAll(): List<CellId> {
        val all = synchronized(queue) { queue.keys.toList() }
        if (all.isEmpty()) return all
        cancel(all)
        Problems.trace("cells", "Dropped ${all.size} region request(s) – Cancel all in Settings: ${all.joinToString { it.id }}")
        return all
    }

    /** Drops cells from the queue (the user closed the card / does not want them). Installed cells stay. */
    fun cancel(cells: Collection<CellId>) {
        synchronized(held) { if (closed) { held.removeAll { h -> h.cells.all { it in cells } }; return } }
        synchronized(queue) { cells.forEach { queue.remove(it) }; saveQueue() }
        update { m -> cells.forEach { c -> if (m[c] !is CellState.Ready) m.remove(c) } }
    }

    /**
     * Deletes installed cells (tiles, POIs, addresses) – Settings → Offline maps (one area, "Clean up", "Clear all").
     * Their requests go at once; the files leave the map through the normal store generation path on the worker
     * ([removeIfDue]): batched (several calls in one generation), never while the user drags the map or [holdUpdates] (a tour runs).
     */
    fun delete(cells: Collection<CellId>, why: String = "deleted in Settings") {
        if (cells.isEmpty()) return
        if (closed) { Problems.info("cells", "Removing ${cells.size} region(s) refused: storage not ready yet ($why)"); return }
        // region packages no remaining cell needs go with them (Settings never lists packages)
        @Suppress("NAME_SHADOWING")
        val cells = cells + orphanPackages(cells.toSet())
        cancel(cells)
        synchronized(finished) { cells.forEach { finished.remove(it) } }
        synchronized(toRemove) { toRemove += cells }
        Problems.trace("cells", "Removing ${cells.size} region(s) – $why: ${cells.joinToString { it.id }}" +
            (if (holdUpdates) " (after the tour)" else ""))
        wake()
    }

    /**
     * Settings → Offline maps → "Clear all": every request goes and every downloaded area is removed
     * (the world overview in the APK stays); areas load again when needed. Returns the removed areas.
     */
    fun clearAll(): List<CellId> {
        if (closed) { Problems.info("cells", "Clear all refused: storage not ready yet"); return emptyList() }
        val all = _installed.value.map { it.id }
        cancel(synchronized(queue) { queue.keys.toList() } + _states.value.keys)
        delete(all, "Clear all in Settings")
        if (all.isEmpty()) Problems.trace("cells", "Clear all in Settings: no downloaded areas")
        return all
    }

    /** Installed packages that no installed cell outside [removed] needs any more. */
    private fun orphanPackages(removed: Set<CellId>): List<CellId> {
        val keep = CellId.packagesFor(_installed.value.map { it.id }.filter { it !in removed }).toSet()
        return _packages.value.map { it.id }.filter { it !in keep && it !in removed }
    }

    /** Installed areas waiting to be removed ([delete]) – Settings shows "removed after the tour". */
    fun removing(): Set<CellId> = synchronized(toRemove) { toRemove.toSet() }

    /** Connectivity changed (Wi-Fi came back …): check at once instead of waiting for the next round; [networkChanges] passes it on (browser tours' queue). */
    val networkChanges = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST); fun networkChanged() { wake(); networkChanges.tryEmit(Unit) }

    /** The app came to the foreground (true) or left it (false). Polling runs in the foreground, on a tour, or while MapLoadService runs. */
    fun setForeground(on: Boolean) {
        foreground = on
        // nobody drags a map that is not on screen: a gesture whose "camera idle" never came (app left while the camera
        // moved) must not hold back joins / removals until the app is opened again
        if (!on && userBusy) { userBusy = false; wake() }
        if (on) wake()
    }

    /** The style loaded generation [number] fine: the previous generation can go (R-16). */
    fun confirmLoaded(number: Int) = store.confirmLoaded(number)

    /** The style could not load generation [number]: go back to the previous one. True = reload the style. */
    fun rollback(number: Int): Boolean = store.rollback(number).also { if (it) refreshInstalled() }

    /** Remembers that the user planned / navigated in these cells (T6: refresh only cells used in 6 months). */
    override fun markUsed(cells: Collection<CellId>) {
        val inst = _installed.value.map { it.id }.toSet()
        val used = cells.filter { it in inst }
        if (used.isEmpty()) return
        synchronized(usage) { used.forEach { usage[it] = now() }; saveUsage() }
    }

    /** Installed cells of an older content schema than this app's style needs ([CellApi.CELL_SCHEMA]). */
    override fun outdated(): List<CellId> =
        _installed.value.filter { CellApi.schemaOf(it.version) < CellApi.CELL_SCHEMA }.map { it.id }

    /**
     * Starts the worker: finishes downloads a crash interrupted, re-joins the region package if it changed, loads the
     * saved queue. Call once (app start); safe to call again.
     */
    fun start() {
        if (worker?.isActive == true) return
        if (!storage.ready()) {
            synchronized(held) { if (closed) return; closed = true }
            Problems.info("cells", "Map store waits for the storage (not ready yet); nothing is loaded or removed meanwhile")
            storage.whenReady { start() }
            return
        }
        loadQueue(); loadUsage()
        refreshInstalled()
        // the store is read: requests made while the storage was not ready are asked now (installed ones are skipped)
        val waited = synchronized(held) { val w = held.toList(); held.clear(); closed = false; w }
        if (waited.isNotEmpty()) {
            Problems.info("cells", "Map store read after the storage became ready (${_installed.value.size} areas); " +
                "${waited.size} request(s) asked now")
            waited.forEach { request(it.cells, it.reason, it.ownPoint) }
        }
        ensurePackages()
        worker = scope.launch {
            work.withLock { recover() }
            checkRouterClasses()
            loop()
        }
    }

    /** The region package in the data folder changed (import): join it again with the cells. */
    fun regionChanged() {
        if (closed) return // read with the store once the storage is ready ([recover])
        scope.launch {
            work.withLock {
                try {
                    if (store.regionChanged()) publish(store.apply())
                } catch (e: Exception) { Problems.error("cells", "New map package could not be joined with the downloaded areas", e) }
            }
        }
    }

    // ------------------------------------------------------------------------------------------- internals

    /**
     * [confirmed] false: a CORRIDOR request restored at start – it waits (not sent, not downloaded) until the restored
     * plan's route says it still needs it ([keepCorridor]).
     */
    internal data class Pending(val id: CellId, val reason: CellReason, val ownPoint: Boolean, val at: Long,
                               val approvedMobile: Boolean, val confirmed: Boolean = true)

    /** The server refused package calls (not a connection problem): no more package requests in this run. */
    @Volatile private var packagesRefused = false

    /** Corridor of the current plan's route as last told ([keepCorridor]); null = not told in this run. */
    @Volatile internal var planCorridor: Set<CellId>? = null
    @Volatile private var planOwn: Set<CellId> = emptySet() // the open plan's own corridor (keepCorridor's keep, without the trip)
    private fun rank(p: Pending, w: Set<CellId>) = CellLoadOrder.rank(p.id, p.reason, p.ownPoint, w, planOwn, tourCells) // [CellLoadOrder]
    private fun waitedFor(): Set<CellId> = try { relevance?.waiting() ?: emptySet() } catch (e: Exception) {
        Problems.warn("cells", "Map areas waited for unknown; the load order goes without them", e); emptySet() }
    private fun loadOrder(): Comparator<Pending> = waitedFor().let { w -> compareBy<Pending> { rank(it, w) }.thenByDescending { it.ownPoint }.thenBy { it.reason.ordinal }.thenBy { it.at } }
    private val urgentDone = HashSet<CellId>() // downloaded areas of rank 0 / 1 in [finished] ([joinIfDue])
    /** Sizes the server told (status answers, manifests) – "about X MB" in Settings, download traces. */
    private val sizes = java.util.concurrent.ConcurrentHashMap<CellId, Long>()
    /** Downloaded and verified, waiting to be joined with others in one generation ([joinIfDue]). */
    private val finished = LinkedHashMap<CellId, CellStore.Download>()
    /** Installed areas to remove in the next generation ([delete], [removeIfDue]). */
    private val toRemove = LinkedHashSet<CellId>()
    private val ownDone = HashSet<CellId>() // of [urgentDone]: the area of the user's own point, not on the map yet ([ownFirst])
    private var loadBps: Double? = null; private var joinBps = CellLoadOrder.JOIN_BPS; private var restAfterOwn = false // measured at the last download / join; worker only
    private var firstFinishedAt = 0L
    private var lastFinishedAt = 0L

    /**
     * The first map of the user's own point is on its way to the phone now (asked for or downloading, not being built, not waiting):
     * what can come after it waits ([com.onpath.app.data.RoutingDataLoader]). Changes show in [states].
     */
    fun ownAreaComing(): Boolean {
        if (api == null || holdUpdates || !network.connected()) return false
        val inst = _installed.value.map { it.id }.toSet()
        return synchronized(queue) { queue.values.toList() }.any { p -> ownPoint(p) && p.confirmed && p.id !in inst && allowed(p) &&
            state(p.id).let { it == CellState.Requested || it is CellState.Downloading } }
    }
    private fun ownPoint(p: Pending) = p.ownPoint && p.reason == CellReason.POINT

    private fun isFinished(c: CellId) = synchronized(finished) { c in finished }

    /** A request made while the storage was not ready ([closed]). */
    private data class Held(val cells: List<CellId>, val reason: CellReason, val ownPoint: Boolean)
    private val held = ArrayList<Held>()
    /** [start] found the storage not ready: the store is not read yet, requests wait in [held]. */
    @Volatile private var closed = false

    internal val queue = LinkedHashMap<CellId, Pending>()
    private val usage = HashMap<CellId, Long>()
    /** Cells whose request was sent in this run (a request is sent once per run, then only status is polled). */
    private val sent = java.util.Collections.synchronizedSet(HashSet<CellId>())
    /**
     * Installed cells the server is rebuilding right now ("ready" + updating, e.g. for a new map style): polled at the
     * server's pace like cells being built, not after [IDLE_MS].
     */
    internal val updatingOnServer = java.util.Collections.synchronizedSet(HashSet<CellId>())
    private val wakeup = Channel<Unit>(Channel.CONFLATED)
    private val work = Mutex()
    private var worker: Job? = null
    @Volatile private var foreground = true
    @Volatile private var poiTilesChecked = false; private var heldGeneration: CellStore.Generation? = null; private var backoff = 0; private var askedAheadAt = -30_000L // the last failed [askAhead]; worker only
    /** Cells whose download was damaged once in this run (second time → failed). */
    private val damaged = HashSet<CellId>()
    /** Areas whose next download takes nothing from the installed version (a reuse failed, [applyDownloads]); worker only. */
    private val noReuse = HashSet<CellId>()
    /** Why each area downloaded in this run was asked for (a download that cannot be joined is asked again the same way). */
    private val askedAs = java.util.concurrent.ConcurrentHashMap<CellId, CellReason>()

    private val queueFile get() = File(store.root, "requests.json")
    private val usageFile get() = File(store.root, "usage.json")

    private fun wake() { wakeup.trySend(Unit) }

    /** Changes cell and package states together; packages land in [_packageStates], cells in [_states]. */
    private fun update(block: (MutableMap<CellId, CellState>) -> Unit) {
        synchronized(_states) {
            val before = _states.value + _packageStates.value; val m = before.toMutableMap(); block(m); buildTimes.trace(before, m, now())
            val (pk, cs) = m.entries.partition { it.key.isPackage }
            _states.value = cs.associate { it.key to it.value }
            _packageStates.value = pk.associate { it.key to it.value }
        }
    }
    private val buildTimes = BuildTimes() // the server's first estimate against the real build time (captain)
    private fun set(c: CellId, s: CellState) = update { it[c] = s }; private fun setAsked(c: CellId, s: CellState) = synchronized(queue) { if (c in queue) set(c, s) } // a round's answer: only while still asked (else a dropped cell came back)

    /**
     * Installed list → generation → states, in this order: whoever sees a cell "ready" also sees the map generation that
     * contains it.
     */
    private fun refreshInstalled(gen: Int? = null) {
        val inst = store.installed()
        _installed.value = inst.filter { !it.id.isPackage }
        _packages.value = inst.filter { it.id.isPackage }
        _generation.value = gen ?: store.current()?.number ?: 0
        update { m ->
            m.entries.removeAll { (c, s) -> s is CellState.Ready && inst.none { it.id == c } }
            inst.forEach { if ((it.id !in queue && !(holdUpdates && m[it.id] == CellState.Downloaded)) || m[it.id] == null) m[it.id] = CellState.Ready(it.version) } // Downloaded: its update waits for the end of the tour
        }
    }

    private fun publish(gen: CellStore.Generation) {
        heldGeneration = null // an older one never comes after this one
        refreshInstalled(gen.number)
        checkRouterClasses()
    }

    /**
     * Installed cells whose router classes come from other routing profiles than this app's ([RouterClassCheck]): asked
     * for again quietly ([CellReason.REFRESH] – Wi-Fi rule, held during a tour, the map stays until a newer build is
     * there). Never blocks the map or routing; a failure only goes to the problem log.
     */
    private fun checkRouterClasses() {
        val check = routerClasses ?: return
        try {
            val ask = check.check(_installed.value, downloadsAvailable).filter { askedAs[it] != CellReason.NEWER } // came by itself: asks for no build
            if (ask.isNotEmpty()) request(ask, CellReason.REFRESH, ownPoint = false)
        } catch (e: Exception) {
            Problems.warn("cells", "Router class check of the map regions failed; maps kept as they are", e)
        }
    }

    private fun recover() {
        try {
            store.cleanTemp()
            val cur = store.current()
            val pending = store.pendingDownloads()
            val toJoin = pending.filter { d -> cur?.cell(d.manifest.cell)?.version != d.manifest.version }
            pending.filter { it !in toJoin }.forEach { store.deleteDownloads(it.manifest.cell) }
            val joined = applyOrDropNewer(toJoin)
            if (joined != null) {
                publish(joined.first)
                joined.second.forEach { store.deleteDownloads(it.manifest.cell); dequeue(it.manifest.cell) }
            } else if (store.regionChanged()) publish(store.apply())
        } catch (e: Exception) {
            Problems.error("cells", "Downloaded map areas could not be joined after a restart; they load again", e)
        }
    }

    /**
     * A store with no or older POI tiles ([PoiTiles.VERSION]) is rewritten once, behind the map – when nothing loads and no tour runs; the
     * old map stays until the new one is complete, a tour that starts meanwhile keeps it ([joinHeld]), an area asked for goes first.
     */
    private fun poiTilesIfDue(): Long? {
        fun loading() = synchronized(finished) { finished.isNotEmpty() } || synchronized(queue) { queue.keys.any { loads(it) } }
        if (poiTilesChecked || holdUpdates || loading()) return null
        if (userBusy) return BUSY_RECHECK_MS else poiTilesChecked = true
        try { if (store.needsPoiTiles()) {
            Problems.info("cells", "Map store rewritten with POI tiles (once after the app update)")
            CellLoadOrder.behindTheMap(true) { store.apply(stop = ::loading).let { if (holdUpdates) heldGeneration = it else publish(it) } }
        } } catch (e: PoiTilesJoin.Stopped) { poiTilesChecked = false } catch (e: Exception) { Problems.warn("cells", "Map store could not get POI tiles now (POIs drawn the old way); tried again at the next start", e) }
        return null
    }
    private fun loads(c: CellId) = loading(state(c))

    /** An area loads that somebody waits for: the app's MapLoadService keeps that going. A newer map that comes by itself ([NewerMaps]) is none. */
    fun loadingForUser(): Boolean = _states.value.any { (c, s) -> loading(s) && (synchronized(queue) { queue[c] }?.reason ?: askedAs[c]) != CellReason.NEWER }

    /** Joins the cells downloaded during a tour ([CellState.Downloaded]) – called when [holdUpdates] goes false. */
    private fun joinHeld() {
        try {
            heldGeneration?.let(::publish) // rewritten while the tour ran ([poiTilesIfDue])
            val cur = store.current()
            val pending = store.pendingDownloads()
            val toJoin = pending.filter { d -> cur?.cell(d.manifest.cell)?.version != d.manifest.version }
            pending.filter { it !in toJoin }.forEach { store.deleteDownloads(it.manifest.cell) }
            if (toJoin.isEmpty()) return
            val (gen, joined) = applyOrDropNewer(toJoin) ?: return
            publish(gen)
            synchronized(finished) { joined.forEach { finished.remove(it.manifest.cell) } }
            joined.forEach { store.deleteDownloads(it.manifest.cell); set(it.manifest.cell, CellState.Ready(it.manifest.version)) }
            Problems.info("cells", "Map cells downloaded during the tour joined: ${joined.joinToString { it.manifest.cell.id }}")
        } catch (e: Exception) {
            Problems.error("cells", "Map areas downloaded during the tour could not be joined; they load again", e)
        }
    }

    /**
     * [CellStore.apply] for finished downloads. A download that left files to the installed version, and that version
     * is not there any more as it needs it, or that lacks a map layer ([CellStore.ReuseException] – nothing was written,
     * the map is as before), is deleted, reported and – still installed – asked for again, then in full ([noReuse]): as
     * the update it was ([askedAs]), else as a refresh. One that is not installed is dropped (the next point / route
     * there asks again); the others are joined.
     * Returns the new generation and the downloads in it, null when none is left. Other failures throw as before.
     */
    private fun applyDownloads(add: List<CellStore.Download>): Pair<CellStore.Generation, List<CellStore.Download>>? {
        var rest = add
        while (rest.isNotEmpty()) {
            val joiningNow = rest.map { it.manifest.cell }.toSet()
            try {
                return store.apply(add = rest) { d, t -> _joining.value = Joining(joiningNow, d, t) } to rest
            } catch (e: CellStore.ReuseException) {
                val bad = rest.filter { it.manifest.cell in e.cells }
                if (bad.isEmpty()) throw e
                rest = rest - bad.toSet()
                val ids = bad.map { it.manifest.cell }
                Problems.warn("cells", "Map area(s) ${ids.joinToString { it.id }}: the download is not complete with the installed map " +
                    "(a kept file no longer fits or a layer is missing); not joined, loading in full", e)
                val inst = store.current()
                ids.forEach { c ->
                    store.deleteDownloads(c)
                    synchronized(finished) { finished.remove(c) }
                    noReuse += c
                    val old = inst?.cell(c)
                    if (old != null) set(c, CellState.Ready(old.version)) else update { it.remove(c) }
                }
                val again = ids.filter { inst?.cell(it) != null }
                val (quiet, asked) = again.partition { askedAs[it] == CellReason.NEWER }; val (updates, others) = asked.partition { askedAs[it] == CellReason.UPDATE }
                if (updates.isNotEmpty()) request(updates, CellReason.UPDATE, ownPoint = true) // the user's Update: as [outdated] cells are asked
                if (others.isNotEmpty()) request(others, CellReason.REFRESH, ownPoint = false); if (quiet.isNotEmpty()) request(quiet, CellReason.NEWER, ownPoint = false)
            } finally {
                _joining.value = null
            }
        }
        return null
    }

    /**
     * [applyDownloads]; when it fails, the newer versions that came by themselves ([NewerMaps]; after a restart every one of an
     * installed area) go: their downloads are deleted, the installed maps stay and show as ready, nothing more of them loads until
     * the next day's check. The rest is joined without them. Fails as [applyDownloads] when there was none.
     */
    private fun applyOrDropNewer(add: List<CellStore.Download>): Pair<CellStore.Generation, List<CellStore.Download>>? = try {
        applyDownloads(add)
    } catch (e: PoiTilesJoin.Stopped) { throw e } catch (e: kotlin.coroutines.cancellation.CancellationException) { throw e } catch (e: Exception) { // stopped is not failed: nothing goes
        val inst = store.current()
        val newer = add.map { it.manifest.cell }.filter { inst?.cell(it) != null && (askedAs[it] ?: CellReason.NEWER) == CellReason.NEWER }.toSet()
        if (newer.isEmpty()) throw e
        Problems.warn("cells", "Newer maps ${newer.joinToString { it.id }} could not be joined; deleted, the maps on the phone stay", e)
        newer.forEach { store.deleteDownloads(it) }
        synchronized(finished) { newer.forEach { finished.remove(it) } }
        dropNewer()
        update { m -> newer.forEach { c -> inst?.cell(c)?.let { m[c] = CellState.Ready(it.version) } } }
        add.filter { it.manifest.cell !in newer && it.dir.isDirectory }.takeIf { it.isNotEmpty() }?.let(::applyDownloads)
    }

    /** No more newer maps by themselves now; the next day's check finds them again. Their begun downloads go, the installed maps stay. */
    private fun dropNewer() {
        val ids = synchronized(queue) { // one lock: an area the user asks for meanwhile is not dropped with them
            showNewer(false)
            queue.values.filter { it.reason == CellReason.NEWER }.map { it.id }.also(::cancel)
        }
        ids.forEach { store.deleteDownloads(it) }
    }

    /**
     * Copies the installed version's [f] (addresses, suggest file – [CellStore.installedFile]) to [dest] in the download
     * folder when it is the same file: only a copy with the manifest's size and sha256 counts. False = download it
     * (not the same file, changed on the phone, or the copy failed – reported).
     */
    private fun copyInstalled(c: CellId, f: CellManifest.File, dest: File): Boolean {
        val src = store.installedFile(c, f) ?: return false
        val tmp = File(dest.path + ".reuse") // never the ".part" a download resumes from
        try {
            dest.parentFile?.mkdirs()
            src.copyTo(tmp, overwrite = true)
            if (tmp.length() == f.size && com.onpath.app.net.HttpDownload.sha256Of(tmp) == f.sha256) {
                if (!tmp.renameTo(dest)) throw java.io.IOException("could not save ${f.name}")
                return true
            }
            Problems.warn("cells", "Map area $c: ${f.name} on the phone is not what was installed; downloaded again")
        } catch (e: Exception) {
            Problems.warn("cells", "Map area $c: ${f.name} on the phone could not be reused; downloaded again", e)
        }
        tmp.delete()
        return false
    }

    private fun queued(c: CellId): Boolean = synchronized(queue) { c in queue }

    /** The user cancelled a cell while it downloaded ([cancel]). */
    private class Cancelled : RuntimeException("cancelled by the user")

    private fun dequeue(c: CellId) { synchronized(queue) { queue.remove(c); saveQueue() } }

    private suspend fun loop() {
        while (true) {
            val waitMs = try { work.withLock { step() } } catch (e: Exception) {
                Problems.error("cells", "Map download worker failed; retrying", e); 60_000L
            }
            withTimeoutOrNull(waitMs) { wakeup.receive() }
        }
    }

    /**
     * One round: drop requests no longer valid, join finished cells when due, send requests, poll status, download one
     * ready cell. Returns how long to wait before the next.
     */
    private fun step(): Long {
        prune()
        val removeWait = removeIfDue()
        val joinWait = joinIfDue()
        val w = stepQueue()
        return listOfNotNull(w, joinWait, removeWait, poiTilesIfDue(), newer.step()).min()
    }

    /**
     * Applies the areas waiting in [toRemove] in one generation – not while [userBusy] (rechecked soon), not while
     * [holdUpdates] (the setter wakes the worker after the tour). Null = nothing to do now.
     */
    private fun removeIfDue(): Long? {
        val ids = synchronized(toRemove) { toRemove.toSet() }
        if (ids.isEmpty() || holdUpdates) return null
        if (userBusy) return BUSY_RECHECK_MS
        try {
            val gen = store.apply(remove = ids)
            ids.forEach { store.deleteDownloads(it) }
            synchronized(toRemove) { toRemove.removeAll(ids) }
            publish(gen)
            update { m -> ids.forEach { m.remove(it) } }
            Problems.trace("cells", "Removed ${ids.size} region(s) from the map in one update (generation ${gen.number}): " +
                ids.joinToString { it.id })
        } catch (e: Exception) {
            synchronized(toRemove) { toRemove.removeAll(ids) }
            Problems.error("cells", "Map areas could not be deleted", e)
        }
        return null
    }

    /**
     * Why [p] is no longer wanted (null = still wanted) – checked right before each round of sending and downloading
     * ([Relevance]).
     */
    private fun whyInvalid(p: Pending, rel: Relevance?, inst: Set<CellId>, t: Long): String? = when (p.reason) {
        CellReason.CORRIDOR -> if (p.id !in tourCells && p.id !in browser.keep && planCorridor?.let { p.id !in it } == true) "no longer on the plan's route" else null
        CellReason.POINT, CellReason.NEAR ->
            if (rel != null && t - p.at >= freshMs && !rel.stillNear(p.id)) "no longer near a planned point, the search or the position" else null
        CellReason.REFRESH, CellReason.UPDATE, CellReason.NEWER -> if (p.id !in inst) "area no longer on the phone" else null
        // small and for the whole region: kept while an installed or asked-for cell needs it (a cancelled long
        // route's packages go with its corridor)
        CellReason.PACKAGE -> if (p.id !in packagesNeeded(inst)) "no region on the phone or asked for needs it" else null
    }

    /** Packages the installed cells ([inst]), the cells in the queue and the downloaded ones waiting to be joined need. */
    private fun packagesNeeded(inst: Set<CellId>): Set<CellId> =
        CellId.packagesFor(inst.filter { !it.isPackage } + synchronized(queue) { queue.keys.filter { !it.isPackage } } +
            synchronized(finished) { finished.keys.filter { !it.isPackage } }).toSet()

    /** Drops requests no longer wanted ([whyInvalid]); the user's waited-for cells always stay. */
    private fun prune() {
        val pend = synchronized(queue) { queue.values.filter { it.confirmed } }
        if (pend.isEmpty()) return
        val rel = relevance
        val (waiting, near) = try {
            (rel?.waiting() ?: emptySet()) to rel
        } catch (e: Exception) {
            Problems.warn("cells", "Map request check failed; requests kept", e); return
        }
        val inst = _installed.value.map { it.id }.toSet()
        val t = now()
        val drop = pend.mapNotNull { p ->
            if (p.id in waiting) null else try { whyInvalid(p, near, inst, t)?.let { p to it } } catch (e: Exception) {
                Problems.warn("cells", "Map request check for ${p.id} failed; kept", e); null
            }
        }.toMutableList()
        if (drop.isEmpty()) return
        synchronized(queue) {
            drop.retainAll { (p, _) -> queue[p.id] == p } // only what was looked at: not asked again / dropped meanwhile
            drop.forEach { queue.remove(it.first.id) }; saveQueue()
            // under the queue lock like [request]: queue entry and state change together
            update { m -> drop.forEach { (p, _) -> if (m[p.id] !is CellState.Ready) m.remove(p.id) } }
        }
        drop.groupBy { it.second }.forEach { (why, list) ->
            Problems.trace("cells", "Dropped ${list.size} region request(s) before download – $why: " +
                list.joinToString { "${it.first.id} (${it.first.reason.name.lowercase()})" })
        }
    }

    /**
     * Finished downloads are joined into the map together: when nothing more is about to download and either nothing is still being
     * built or [batchMs] passed since the last one finished (at most [maxBatchMs] after the first), never while [userBusy]. Region
     * packages ready on the server (or not asked yet, briefly) are waited for too: every generation rewrites the whole store
     * (map-cells.md). The one exception: the user's own new area goes first when the rest takes longer than a join ([ownFirst]). Null = nothing waits to be joined; else ms until it should be checked again.
     */
    private fun joinIfDue(): Long? {
        // a tour started meanwhile: newer versions stay on disk and are joined after the tour ([joinHeld])
        val (later, done) = synchronized(finished) { finished.values.toList() }.partition { waitsForTour(it.manifest.cell) }
        synchronized(finished) { later.forEach { finished.remove(it.manifest.cell) } }
        later.forEach { set(it.manifest.cell, CellState.Downloaded) }
        if (done.isEmpty()) return null
        val quietOnly = done.all { askedAs[it.manifest.cell] == CellReason.NEWER }; if (quietOnly && done.size < NewerMaps.BATCH && newer.coming()) return null
        val t = now()
        val all = synchronized(queue) { queue.values.filter { it.confirmed } }
        // region packages build for minutes at refresh priority: finished cells never wait for one being built …
        val pend = all.filter { !it.id.isPackage }
        // … but one ready on the server (~2 MB, a second) joins this generation instead of rewriting the whole store
        // alone right after it (field, Galaxy S10 0.17.3: +4 cells, then +1 package – 20 s and 495 MB each)
        val more = all.any { p -> state(p.id) is CellState.Downloading && allowed(p) }
        val quiet = t - lastFinishedAt
        // a package not asked yet: this round's [stepQueue] asks (one call) – only when it asks now, and only briefly
        // (a failing call must not hold the join or repeat in a tight loop)
        val asking = quiet < ASK_WAIT_MS && (foreground || tourInBackground || loadInBackground) && network.connected() &&
            all.any { it.id.isPackage && state(it.id) == CellState.Requested }
        val building = pend.any { p -> state(p.id).let { s -> s is CellState.Queued || s is CellState.Building || s == CellState.Requested } }
        // the load order ([CellLoadOrder]): urgent areas join at once; a join of only others waits while one is on its way
        val w = waitedFor(); val urgent = synchronized(finished) { urgentDone.retainAll(finished.keys); urgentDone.isNotEmpty() }
        val urgentComing = all.any { p -> (p.id.isPackage || rank(p, w) <= 1) && state(p.id) is CellState.Downloading && allowed(p) }
        val urgentOnWay = !urgent && all.any { p -> !p.id.isPackage && rank(p, w) <= 1 && allowed(p) && CellLoadOrder.onWay(state(p.id)) }
        val holdLeft = CellLoadOrder.URGENT_HOLD_BATCHES * maxBatchMs - (t - firstFinishedAt)
        if (urgentOnWay && holdLeft > 0) return if (more) 0L else minOf(batchMs, holdLeft).coerceAtLeast(1L)
        val first = ownFirst(done, all, w, t); val due = first || (urgent && !urgentComing && !asking) || t - firstFinishedAt >= maxBatchMs || (!more && !asking && (!building || quiet >= batchMs))
        if (!due) return if (more) 0L else if (asking) ASK_RECHECK_MS else (batchMs - quiet).coerceAtLeast(1L)
        if (userBusy) return BUSY_RECHECK_MS
        CellLoadOrder.behindTheMap(quietOnly || holdUpdates || restAfterOwn && !first && synchronized(finished) { ownDone.isEmpty() }) { join(done) }; restAfterOwn = first
        return null
    }

    /** The own area is downloaded and what comes with it ([all], urgent or a package, ready on the server) needs longer than one more join ([CellLoadOrder.ownFirst]). */
    private fun ownFirst(done: List<CellStore.Download>, all: List<Pending>, w: Set<CellId>, t: Long): Boolean {
        if (synchronized(finished) { ownDone.retainAll(finished.keys); ownDone.isEmpty() }) return false
        val rest = all.filter { p -> (p.id.isPackage || rank(p, w) <= 1) && allowed(p) }.sumOf { p ->
            (state(p.id) as? CellState.Downloading)?.let { ((sizes[p.id] ?: 0L) - it.doneBytes).coerceAtLeast(0L) } ?: 0L }
        val store = (_installed.value + _packages.value).sumOf { it.totalBytes } + done.sumOf { it.manifest.totalSize }
        return CellLoadOrder.ownFirst(rest, loadBps, store, joinBps, ownFirstMinMs).also {
            if (it && !userBusy) Problems.trace("cells", "Own area first: ${mbOf(rest)} more to load, joined together after it (${t - firstFinishedAt} ms waited)") }
    }

    private fun join(done: List<CellStore.Download>) {
        val ids = done.map { it.manifest.cell }
        val from = now()
        try {
            ids.forEach { set(it, CellState.Installing) }
            val (gen, joined) = applyOrDropNewer(done) ?: return
            val inIt = joined.map { it.manifest.cell }
            inIt.forEach { store.deleteDownloads(it) }
            synchronized(finished) { inIt.forEach { finished.remove(it) } }
            publish(gen)
            joined.forEach { set(it.manifest.cell, CellState.Ready(it.manifest.version)) }
            CellLoadOrder.bps(gen.cells.sumOf { it.totalBytes }, now() - from)?.let { joinBps = it }
            Problems.trace("cells", "Joined ${inIt.size} region(s) into the map in one update (generation ${gen.number}): ${inIt.joinToString { it.id }}")
            ensurePackages() // a package dropped meanwhile (e.g. during a tour) is asked for again
        } catch (e: Exception) {
            synchronized(finished) { ids.forEach { finished.remove(it) } }
            Problems.error("cells", "Map areas ${ids.joinToString { it.id }} could not be joined into the map", e)
            ids.forEach { set(it, CellState.Failed((e as? CellStore.StoreException)?.message ?: Txt.s(Res.string.maps_err_not_saved))) }
        }
    }

    /** The newer maps count as loading (like a refresh) only while they may load; else the installed map is simply there. */
    internal fun showNewer(on: Boolean) = synchronized(queue) {
        val ids = queue.values.filter { it.reason == CellReason.NEWER && (state(it.id) is CellState.Downloading) != on }.map { it.id }
        if (ids.isNotEmpty()) update { m -> ids.forEach { c -> m[c] = if (on) READY_ON_SERVER else installedState(c) ?: CellState.None } }
    }
    private fun installedState(c: CellId): CellState? = _installed.value.firstOrNull { it.id == c }?.let { CellState.Ready(it.version) }
    private fun stepQueue(): Long {
        val pending = synchronized(queue) { queue.values.filter { it.confirmed && it.reason != CellReason.NEWER } } // those: [NewerMaps], never sent to the doorman
        if (pending.isEmpty()) return IDLE_MS
        if (api == null) {
            pending.forEach { set(it.id, CellState.Failed(Txt.s(Res.string.maps_err_app_version), retryable = false)) }
            return IDLE_MS
        }
        if (!network.connected()) {
            pending.forEach { setAsked(it.id, CellState.Offline(Txt.s(Res.string.maps_err_no_connection))) }
            return 60_000L
        }
        try {
            // 1. ready cells we may download: own point first
            val ready = pending.filter { state(it.id).let { s -> s is CellState.WaitingForWifi || s is CellState.Downloading || s == READY_ON_SERVER } }
            val next = ready.filter { allowed(it) }.sortedWith(loadOrder()).firstOrNull()
            if (next != null) { askAhead(api, pending.filter { it.id !in sent && !it.id.isPackage }); downloadAndInstall(next); backoff = 0; return 0 }
            if (!foreground && !tourInBackground && !loadInBackground) return IDLE_MS
            // 2. send requests not sent in this run (grouped by reason), else poll status – region packages in calls of
            // their own: a failure there (e.g. a server without packages) never holds up the cells
            val (pkgPending, cellPending) = pending.partition { it.id.isPackage }
            val cellAnswer = if (cellPending.isEmpty()) null else exchange(api, cellPending)
            val pkgAnswer = if (pkgPending.isEmpty()) null else try { exchange(api, pkgPending) } catch (e: CellApi.ApiException) {
                packagesFailed(e, pkgPending); null
            }
            backoff = 0
            val answer = listOfNotNull(cellAnswer, pkgAnswer).reduceOrNull { a, b -> merge(a, b) }
                ?: return if (cellPending.isEmpty()) PACKAGE_RETRY_MS else IDLE_MS
            apply(answer, pending)
            val anyReadyAllowed = pending.any { state(it.id) == READY_ON_SERVER && allowed(it) }
            if (anyReadyAllowed) return 0
            val stillBuilding = pending.any { it.id in updatingOnServer ||
                state(it.id).let { s -> s is CellState.Queued || s is CellState.Building || s is CellState.Requested } }
            return if (!stillBuilding) IDLE_MS
                else if (foreground || loadInBackground) pollDelayMs(answer.pollS) else maxOf(pollDelayMs(answer.pollS), backgroundPollMs)
        } catch (e: CellApi.ApiException) {
            return failed(e, pending)
        }
    }

    /** Areas asked for meanwhile are sent before the next download (builds start, sizes known); failed: not again for 30 s. */
    private fun askAhead(api: CellApi, new: List<Pending>) {
        if (new.isEmpty() || now() - askedAheadAt < 30_000L || (!foreground && !tourInBackground && !loadInBackground)) return
        try { apply(exchange(api, new), new) } catch (e: CellApi.ApiException) { askedAheadAt = now(); Problems.info("cells", "Not asked ahead", e) }
    }
    /** Sends the requests of [pending] not sent in this run (grouped by reason), else polls their status. */
    private fun exchange(api: CellApi, pending: List<Pending>): CellApi.StatusAnswer {
        val unsent = pending.filter { it.id !in sent }.sortedWith(loadOrder()) // [CellLoadOrder]: the server builds what it is asked first, first
        return if (unsent.isNotEmpty()) {
            var last: CellApi.StatusAnswer? = null
            for ((reason, list) in unsent.groupBy { it.reason }) for (chunk in list.chunked(MAX_PER_CALL)) {
                last = merge(last, api.request(chunk.map { it.id.id }, reason.api))
                sent += chunk.map { it.id }
            }
            last!!
        } else pending.chunked(MAX_PER_CALL).map { api.status(it.map { p -> p.id.id }) }.reduce { a, b -> merge(a, b) }
    }

    /**
     * The package calls failed: offline / server busy → they wait like cells (asked again next round); any other answer
     * (a server that does not know packages, a refusal) → dropped quietly until the next app start ([ensurePackages]).
     */
    private fun packagesFailed(e: CellApi.ApiException, pkgs: List<Pending>) {
        when (e.failure) {
            CellApi.Failure.OFFLINE, CellApi.Failure.UNREACHABLE, CellApi.Failure.SERVER, CellApi.Failure.BUSY ->
                pkgs.forEach { setAsked(it.id, CellState.Offline(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_unreachable)), serverSide = e.answered)) }
            else -> {
                Problems.info("cells", "Region packages not available from the map server (${e.failure}); asked again at the next start", e)
                packagesRefused = true // else every join of this run asks again and is refused again
                synchronized(queue) { pkgs.forEach { queue.remove(it.id) }; saveQueue() }
                pkgs.forEach { set(it.id, CellState.Failed(Txt.s(Res.string.maps_err_region_view), retryable = true)) }
            }
        }
    }

    private fun merge(a: CellApi.StatusAnswer?, b: CellApi.StatusAnswer) =
        if (a == null) b else CellApi.StatusAnswer(a.cells + b.cells, minOf(a.pollS, b.pollS))

    /** Server answer → states. */
    private fun apply(answer: CellApi.StatusAnswer, pending: List<Pending>) {
        val inst = _installed.value.associateBy { it.id }
        for (s in answer.cells) {
            val c = CellId.parse(s.id) ?: continue
            val p = pending.firstOrNull { it.id == c } ?: continue
            if (!queued(c)) continue // cancelled while the server answered (modal → Cancel): no state for it any more
            s.size?.let { sizes[c] = it }
            if (s.state != "ready" || !s.updating) updatingOnServer -= c
            when (s.state) {
                "ready" -> {
                    val mine = inst[c]
                    val have = mine?.version
                    if (mine != null && p.reason == CellReason.REFRESH && CellApi.isDevVersion(have) &&
                        now() - mine.installedAt < DEV_KEEP_MS) {
                        // pushed by tools/dev/push_cell.sh: a refresh (also the restored plan's route at every start)
                        // does not replace it for a day – deleting the area does
                        updatingOnServer -= c
                        dequeue(c); set(c, CellState.Ready(mine.version))
                        Problems.info("cells", "Map cell $c is a developer build (${mine.version}); kept, the server version is not loaded")
                    } else if (have != null && (s.version == null || s.version == have) && s.updating) {
                        // a newer version is being built: keep asking at the server's pace (state stays "ready")
                        updatingOnServer += c
                        setAsked(c, CellState.Ready(have))
                    } else if (have != null && (s.version == null || s.version == have)) {
                        // nothing newer (refresh) – done
                        dequeue(c); set(c, CellState.Ready(have))
                    } else if (allowed(p)) setAsked(c, READY_ON_SERVER)
                    else setAsked(c, CellState.WaitingForWifi(s.size))
                }
                "queued" -> setAsked(c, CellState.Queued(s.position, s.etaS, s.wait, s.retryAtMs))
                "building" -> setAsked(c, CellState.Building(s.step ?: "starting", s.progress ?: 0.0, s.etaS))
                "failed" -> {
                    val msg = Txt.s(Res.string.maps_err_area_failed)
                    if (c.isPackage) Problems.info("cells", "Region package $c failed on the server: ${s.reason}")
                    else Problems.warn("cells", "Map cell $c failed on the server: ${s.reason}")
                    setAsked(c, CellState.Failed(msg))
                    // dropped from the queue: the next trigger asks again (server retries up to 3×) – a package at the next start
                    synchronized(queue) { queue.remove(c) }
                }
                else -> { sent -= c; setAsked(c, CellState.Requested) } // "none": server forgot it → request again
            }
        }
        synchronized(queue) { saveQueue() }
    }

    /** Mobile data rule: mobile data by default; "Maps only on Wi-Fi" waits unless the user said yes. */
    // a multi-day tour's maps load like any others since MD-11 (no Wi-Fi wait of their own)
    private fun allowed(p: Pending): Boolean = if (p.reason == CellReason.NEWER) newer.mayLoad() else network.unmetered() || p.approvedMobile || (!wifiOnly && !browserWifi(p)); private fun stillAllowed(c: CellId, p: Pending) = synchronized(queue) { queue[c] ?: p }.let { q -> if (q.reason == CellReason.NEWER) newer.mayLoad() else WifiRule.allows(wifiOnly || browserWifi(q), q.approvedMobile, ::unmetered) }; private fun browserWifi(p: Pending) = browser.heldToWifi(p.id, p.reason, planCorridor, tourCells) // while it loads ([WifiRule]); a large browser tour's area waits for Wi-Fi

    private fun failed(e: CellApi.ApiException, pending: List<Pending>): Long {
        val delays = longArrayOf(60_000, 120_000, 300_000, 600_000)
        val wait = maxOf((e.retryAfterS ?: 0) * 1000L, delays[minOf(backoff, delays.size - 1)])
        backoff++
        when (e.failure) {
            CellApi.Failure.REFUSED -> {
                Problems.error("cells", "Map server refused the app key", e)
                pending.forEach { setAsked(it.id, CellState.Failed(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_refused)), retryable = false)) }
                return IDLE_MS
            }
            CellApi.Failure.OFFLINE, CellApi.Failure.UNREACHABLE, CellApi.Failure.SERVER, CellApi.Failure.BUSY -> {
                Problems.info("cells", "Map server not reachable (${e.failure}); retrying", e)
                pending.forEach { if (state(it.id) !is CellState.Downloading) setAsked(it.id, CellState.Offline(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_unreachable)), serverSide = e.answered)) }
            }
            else -> {
                Problems.warn("cells", "Map server answer not usable; retrying", e)
                pending.forEach { setAsked(it.id, CellState.Offline(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_unreachable)))) }
            }
        }
        return wait
    }

    private fun downloadAndInstall(p: Pending) {
        val api = api ?: return
        val c = p.id; fun end(s: CellState) = set(c, (if (p.reason == CellReason.NEWER) installedState(c) else null) ?: s) // quiet: the installed map is simply there
        try {
            val m = api.manifest(c)
            if (m.cell != c) throw IllegalStateException("manifest is for ${m.cell}")
            if (m.format != CellApi.FORMAT) { end(CellState.Failed(Txt.s(Res.string.maps_err_other_version), false)); dequeue(c); return }
            val minApp = m.minApp
            if (minApp != null && com.onpath.app.update.AppVersions.isNewer(minApp, appVersion)) {
                end(CellState.Failed(Txt.s(Res.string.maps_err_needs_app, minApp), false)); dequeue(c); return
            }
            store.current()?.cell(c)?.takeIf { it.version == m.version || p.reason == CellReason.NEWER && !NewerMaps.isNewer(m.version, it.version) }?.let { dequeue(c); set(c, CellState.Ready(it.version)); return }
            // a new version of an installed area: what the manifest names with the installed version's sha256 is not
            // loaded again. Tile layers and POIs stay in the map store and are taken from there when the version is
            // joined (checked against the hash kept at install, [CellStore.reusable]); the address and suggest files are
            // copied below. Nothing installed / installed before the hashes were kept / a damaged file → downloaded.
            val part = store.partDir(m)
            fun have(f: CellManifest.File) = File(part, f.name).let { it.isFile && it.length() == f.size && com.onpath.app.net.HttpDownload.sha256Of(it) == f.sha256 }
            val kept = (if (c in noReuse) null else store.reusable(m))?.let { r ->
                // a file an earlier try downloaded completely is used as it is; a begun one is not needed any more
                val here = m.files.filter { it.name in r.names && have(it) }.map { it.name }.toSet()
                (r.names - here).forEach { n -> File(part, n).delete(); File(part, "$n.part").delete() }
                r.copy(names = r.names - here).takeIf { it.names.isNotEmpty() }
            }
            var reusedFiles = 0
            var reusedBytes = 0L
            m.files.filter { kept != null && it.name in kept.names }.forEach { reusedFiles++; reusedBytes += it.size }
            if (p.reason == CellReason.NEWER && !store.roomForNewer(m, reusedBytes, synchronized(finished) { finished.values.toList() })) {
                Problems.info("cells", "Newer maps on Wi-Fi: not enough free space to load and join them; the maps on the phone stay, checked again tomorrow")
                dropNewer(); return
            }
            val free = store.root.apply { mkdirs() }.usableSpace
            val need = m.totalSize * 2 - reusedBytes + CellStore.MARGIN // download + its tiles in the new store generation
            if (free in 0 until need) {
                end(CellState.Failed(Txt.s(Res.string.maps_err_space_needs, need / 1_048_576)))
                Problems.warn("cells", "Not enough space for map cell $c (${need / 1_048_576} MB needed)")
                dequeue(c); return
            }
            part.mkdirs()
            // first the copies from the phone, so that the size shown and the progress are what really loads
            val skip = HashSet<String>(kept?.names.orEmpty())
            if (c !in noReuse) for (f in m.files) {
                if (f.name in skip || have(f)) continue
                if (copyInstalled(c, f, File(part, f.name))) { skip += f.name; reusedFiles++; reusedBytes += f.size }
            }
            val total = m.totalSize - reusedBytes
            sizes[c] = total
            Problems.trace("cells", "Download start: $c (${p.reason.name.lowercase()}${if (p.ownPoint) ", own" else ""}), ${mbOf(total)}" +
                (if (reusedFiles > 0) " (reused $reusedFiles files, ${mbOf(reusedBytes)})" else "") +
                (if (network.unmetered()) "" else " on mobile data"))
            var before = 0L; val from = now()
            set(c, CellState.Downloading(0, total))
            for (f in m.files.filter { it.name !in skip }) {
                if (!queued(c)) throw Cancelled() else if (!stillAllowed(c, p)) throw WifiRule.NoWifi() // dropped since the worker took its list / the Wi-Fi went: no file (the check below fires only every 256 KB)
                val dest = File(part, f.name)
                if (!have(f)) {
                    dest.delete()
                    val tmp = File(part, f.name + ".part")
                    val base = before
                    api.download(f, tmp) { done ->
                        if (!queued(c)) throw Cancelled() else if (!stillAllowed(c, p)) throw WifiRule.NoWifi() // modal → Cancel / the Wi-Fi went: stop now (the part file stays)
                        set(c, CellState.Downloading(base + done, total))
                    }
                    if (!tmp.renameTo(dest)) throw java.io.IOException("could not save ${f.name}")
                }
                before += f.size
            }
            // the manifest makes the folder complete: with what it leaves to the installed version in the same file, synced
            if (queued(c)) store.writeManifest(part, m, kept) else throw Cancelled() // dropped during the last file: not installed
            askedAs[c] = p.reason
            val complete = store.completeDir(m)
            complete.deleteRecursively()
            if (!part.renameTo(complete)) throw java.io.IOException("could not finish the download folder")
            noReuse -= c
            if (waitsForTour(c)) {
                // the download stays complete on disk and is joined after the tour ([joinHeld])
                dequeue(c); damaged -= c
                set(c, CellState.Downloaded)
                Problems.info("cells", "Newer map cell $c downloaded during a tour; shown after the tour")
                return
            }
            // joined with others finishing soon in one generation ([joinIfDue])
            dequeue(c); damaged -= c
            set(c, CellState.Installing)
            val t = now()
            val urgent = !c.isPackage && rank(p, waitedFor()) <= 1; synchronized(finished) { if (finished.isEmpty()) firstFinishedAt = t; finished[c] = CellStore.Download(m, complete, kept); if (urgent) urgentDone += c; if (ownPoint(p) && store.current()?.cell(c) == null) ownDone += c }
            CellLoadOrder.bps(before, t - from)?.let { loadBps = it }
            lastFinishedAt = t
            Problems.trace("cells", "Download finished: $c (${p.reason.name.lowercase()}), ${mbOf(total)}" +
                if (reusedFiles > 0) " (reused $reusedFiles files, ${mbOf(reusedBytes)})" else "")
        } catch (e: WifiRule.NoWifi) { if (p.reason == CellReason.NEWER) Problems.trace("cells", "Newer map $c paused (tour, battery, no Wi-Fi or another area first), part files kept") else Problems.info("cells", "Map cell $c download paused: no Wi-Fi („Karten nur im WLAN“) – waits for Wi-Fi, part files kept", e); end(CellState.WaitingForWifi(sizes[c])) } catch (e: Cancelled) { // recovers: resumed (Range) on Wi-Fi | expected: no longer wanted – a trace
            Problems.trace("cells", "Download stopped: $c (${p.reason.name.lowercase()}) – no longer wanted")
            update { it.remove(c) } // packages too (update keeps both maps)
        } catch (e: CellApi.ChecksumException) {
            if (c in damaged) {
                Problems.warn("cells", "Map cell $c damaged twice while downloading", e)
                end(CellState.Failed(Txt.s(Res.string.maps_err_damaged))); dequeue(c)
            } else { damaged += c; Problems.info("cells", "Map cell $c download damaged; loading again", e); set(c, READY_ON_SERVER) }
        } catch (e: CellApi.ApiException) {
            if (e.failure == CellApi.Failure.NOT_READY) { sent -= c; end(CellState.Requested); if (p.reason == CellReason.NEWER) dequeue(c); return }
            end(CellState.Offline(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_stopped)), serverSide = e.answered))
            Problems.info("cells", "Map cell $c download stopped (${e.failure})", e)
            throw e
        } catch (e: CellStore.StoreException) {
            Problems.error("cells", "Map cell $c could not be joined into the map", e)
            end(CellState.Failed(com.onpath.app.debug.UserText.of(e, Txt.s(Res.string.maps_err_not_saved)))); dequeue(c)
        } catch (e: Exception) {
            Problems.error("cells", "Map cell $c download failed", e)
            end(CellState.Failed(Txt.s(Res.string.maps_err_failed))); dequeue(c)
        }
    }

    // ------------------------------------------------------------------------------------------- persistence

    internal fun saveQueue() = writeCellsFile(queueFile.path, JSONObject().put("cells", JSONArray(queue.values.map { p ->
        JSONObject().put("id", p.id.id).put("reason", p.reason.name).put("own", p.ownPoint).put("at", p.at).put("mobileOk", p.approvedMobile)
    })).toString())

    private fun loadQueue() = synchronized(queue) {
        try {
            if (!queueFile.isFile) return@synchronized
            val a = JSONObject(queueFile.readText()).optJSONArray("cells") ?: JSONArray()
            val t = now()
            val stale = ArrayList<CellId>()
            var unreadable = 0
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val c = CellId.parse(o.optString("id"))
                if (c == null) { unreadable++; continue }
                // an unknown reason (other app version) is waited for like a nearby cell – warned once
                val r = com.onpath.app.debug.enumOr(o.optString("reason").ifEmpty { null }, CellReason.NEAR, "cells")
                val at = o.optLong("at")
                // revalidated at start: a point request from yesterday – nobody waits for it;
                // a corridor waits until the restored plan's route says it still needs it ([keepCorridor])
                if ((r == CellReason.POINT || r == CellReason.NEAR) && t - at > STALE_MS) { stale += c; continue }
                queue[c] = Pending(c, r, o.optBoolean("own"), at, o.optBoolean("mobileOk"), confirmed = r != CellReason.CORRIDOR)
            }
            if (unreadable > 0) Problems.warn("cells", "Map queue: $unreadable unreadable entr${if (unreadable == 1) "y" else "ies"} dropped")
            if (stale.isNotEmpty()) {
                saveQueue()
                Problems.trace("cells", "Dropped ${stale.size} old point region request(s) at start: ${stale.joinToString { it.id }}")
            }
            val held = queue.values.count { !it.confirmed }
            if (held > 0) Problems.trace("cells", "$held corridor region request(s) wait for the restored plan's route")
            update { m -> queue.values.filter { it.confirmed && it.reason != CellReason.NEWER }.forEach { m[it.id] = CellState.Requested } }
        } catch (e: Exception) { Problems.warn("cells", "Saved map requests unreadable; asked again when needed", e) }
    }

    private fun saveUsage() = writeCellsFile(usageFile.path, JSONObject(usage.mapKeys { it.key.id } as Map<*, *>).toString())

    private fun loadUsage() = synchronized(usage) {
        try {
            if (!usageFile.isFile) return@synchronized
            val o = JSONObject(usageFile.readText())
            o.keys().forEach { k -> CellId.parse(k)?.let { usage[it] = o.getLong(k) } }
        } catch (e: Exception) { Problems.warn("cells", "Map area usage list unreadable; refresh dates restart", e) }
    }

    private fun mbOf(bytes: Long) = "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_048_576.0)

    private val region = RegionBounds(store.dataDir); private fun regionBounds(): DoubleArray? = region.get() // [west, south, east, north] of the region package

    companion object {
        /** States that mean "still on its way to the phone". */
        fun loading(s: CellState) = s is CellState.Requested || s is CellState.Queued || s is CellState.Building ||
            s is CellState.Downloading || s is CellState.Installing

        /** Ready on the server, download allowed – internal marker state (shown as 0 % downloading). */
        private val READY_ON_SERVER = CellState.Downloading(0, 0)
        private const val IDLE_MS = 15 * 60_000L
        /** Polling the build status while the app is not on screen (tour in the background). */
        const val BACKGROUND_POLL_MS = 30_000L
        private const val MAX_PER_CALL = 40
        /** Finished cells wait this long for more before they are joined in one generation. */
        const val BATCH_MS = 10_000L
        const val MAX_BATCH_MS = 60_000L
        const val FRESH_MS = 5_000L
        /** A developer build of a cell ([CellApi.isDevVersion]) is not replaced by a refresh for this long. */
        const val DEV_KEEP_MS = 24L * 3600 * 1000
        private const val BUSY_RECHECK_MS = 1_000L
        /** A finished cell waits at most this long for the status of region packages not asked yet ([joinIfDue]). */
        private const val ASK_WAIT_MS = 5_000L
        private const val ASK_RECHECK_MS = 300L
        /** Package calls failed while no cell waits: asked again after this. */
        private const val PACKAGE_RETRY_MS = 5 * 60_000L
        /** An installed region package is asked for again (newer version?) when it is older than this. */
        const val PACKAGE_CHECK_MS = 30L * 24 * 3600 * 1000
        /** A point / near request older than this is dropped at app start (nobody waits for it any more). */
        const val STALE_MS = 24L * 3600 * 1000
    }
}
