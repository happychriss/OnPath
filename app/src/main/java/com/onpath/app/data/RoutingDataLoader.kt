package com.onpath.app.data

import com.onpath.app.cells.CellId
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import com.onpath.app.routing.Rd5Parts
import java.io.File

/**
 * Which BRouter routing data a place needs, as 1° parts of the 5° rd5 files (owner: ~10 MB per part instead of
 * ~200 MB per file; docs/design/map-data-size.md). Keys are [Rd5Parts.Part.key]
 * ("E10_N45.rd5:E11_N46"). Pure, unit-tested.
 */
object RoutingTiles {
    /** Size of a part when its tile's index has not been read yet (parts are 1–19 MB, median 8). */
    const val ESTIMATED_BYTES = 10L * 1_048_576
    /** No part is larger (1–19 MB): what a part of unknown size is at most ([com.onpath.app.ui.LoadAmount]). */
    const val MAX_BYTES = 20L * 1_048_576

    /** Parts within [marginM] of each point (a point set, the position, a search result) – not the line between. */
    fun forPoints(points: List<GeoPoint>, marginM: Double = Rd5Parts.POINT_MARGIN_M): List<String> =
        points.flatMap { Rd5Parts.forPoint(it, marginM) }.distinct().map { it.key }

    /**
     * Parts in the corridor around a line (a computed route, or the straight legs between planned points): as wide as
     * [activity] needs ([OfflineCorridor], hike 10 km, bike 20 km; null = not known → the largest).
     */
    fun forLine(points: List<GeoPoint>, activity: Activity?): List<String> = forLine(points, OfflineCorridor.marginM(activity))

    /** Parts within [marginM] of a line. */
    fun forLine(points: List<GeoPoint>, marginM: Double): List<String> =
        Rd5Parts.forCorridor(points, marginM).map { it.key }

    /** Parts under these map regions: routing data comes with the map. */
    fun forCells(cells: Collection<CellId>): List<String> = cells.flatMap { c ->
        val b = c.bbox // west, south, east, north
        Rd5Parts.forBox(b[1], b[0], b[3], b[2])
    }.distinct().map { it.key }

    /** Of [names], those not on the phone ([exists]). */
    fun missing(names: Collection<String>, exists: (String) -> Boolean): List<String> = names.filter { !exists(it) }.distinct()

    /**
     * Routing parts no longer needed when the regions [deleted] go and [kept] stay: parts under a deleted region and
     * under no kept one (parts loaded for a point or a route outside every region stay).
     */
    fun unneeded(deleted: Collection<CellId>, kept: Collection<CellId>): List<String> = forCells(deleted) - forCells(kept).toSet()

    /**
     * Routing bytes per region for Settings → Offline maps: each part on the phone counted once, for the first region
     * (in [cells] order) that lies on it – shared parts are not counted twice (approximate on purpose).
     */
    fun bytesPerCell(cells: List<CellId>, sizeOnPhone: (String) -> Long): Map<CellId, Long> {
        val seen = HashSet<String>()
        return cells.associateWith { c -> forCells(listOf(c)).filter { seen.add(it) }.sumOf(sizeOnPhone) }
    }
}

/**
 * Loads missing routing data from our server by itself (owner): when a map area is loaded or a route is
 * planned where it is missing. On mobile data too, unless "Maps only on Wi-Fi" is set. The unit is a 1° part
 * ([RoutingTiles] keys, [Rd5PartStore]: HTTP range, resume, atomic rewrite, no mixed versions); a plain 5° file name
 * ("E10_N45.rd5") means the whole file. Failures go to Problems and are tried again
 * when the network changes ([retry]) or the next time the part is needed. One 5° file at a time; the real sizes are read
 * from the server's index before the first part loads, so the modal can say "about X MB". The wanted parts of one 5° file
 * load together and are written into its rd5 once. The plan's notice text is [RoutingDataNotice] (pure, shared with the web).
 *
 * [launch] runs a block in the background (tests: at once); [onInstalled] gets the keys that arrived (the plan is
 * computed again), [onChange] every status change (progress, offline …). Thread-safe.
 */
class RoutingDataLoader(
    private val segmentsDir: File,
    private val network: NetworkStatus,
    private val wifiOnly: () -> Boolean,
    private val launch: (() -> Unit) -> Unit,
    private val onInstalled: (List<String>) -> Unit = {},
    private val onChange: () -> Unit = {},
    /** The phone's routing data by part (one per folder; also used for the 35-day refresh and region deletes). */
    val store: Rd5PartStore = Rd5PartStore(segmentsDir),
    /** Loads one batch: one key, or several parts of the same 5° file (one rd5 rewrite for all, [nextBatch]). */
    private val download: (names: List<String>, dir: File, onProgress: (Long, Long) -> Unit, cancelled: () -> Boolean) -> Unit =
        { n, d, p, c -> fetch(store, n, d, p, c) },
    /** Size of [name] on the server (network; null = unknown). Asked once per key before loading. */
    private val remoteSize: (String) -> Long? = { n -> Rd5Parts.Part.parse(n)?.let { store.remoteSize(it) } },
    /**
     * The storage of [segmentsDir] (not readable for about a minute after a phone restart – every part
     * then looks missing). Until it is ready nothing is downloaded; then the parts found on the phone are reported
     * installed ([onInstalled], the plan is computed again) and only the really missing ones load.
     */
    private val storage: StorageGate = StorageGate.ALWAYS,
    /** The first map of the user's own area is on its way ([com.onpath.app.cells.MapCells.ownAreaComing]): parts asked for [ensure] afterMap wait for it. */
    private val mapFirst: () -> Boolean = { false },
) {
    enum class Phase { LOADING, OFFLINE, WIFI, FAILED }

    /** What is loading: [names] still missing, bytes over all of them (unknown sizes estimated). */
    data class Status(
        val names: List<String>, val phase: Phase, val doneBytes: Long, val totalBytes: Long, val bytesPerSecond: Double?,
        /**
         * The running batch is downloaded and is written into its routing file now (a big file: up to minutes) – the
         * wait window's join step ("fast fertig").
         */
        val writing: Boolean = false,
        /** While [writing]: how far the rewrite is, 0..1 (the bytes written – [Rd5PartStore.writing]); 0 = not reported yet. */
        val written: Double = 0.0,
        /** Of [names]: size not known yet – [totalBytes] holds [RoutingTiles.ESTIMATED_BYTES] for each. */
        val unsized: Int = 0,
    ) {
        /** The real bytes downloaded, 0..100. */
        val percent: Int get() = if (totalBytes <= 0) 0 else (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)
        val secondsLeft: Int? get() = bytesPerSecond?.takeIf { it > 0 }?.let { ((totalBytes - doneBytes) / it).toInt() }
    }

    private val lock = Any()
    private val wanted = LinkedHashSet<String>()
    /** Of [wanted]: asked for only by the plan's route corridor ([ensure] with corridor = true). */
    private val corridorOnly = HashSet<String>()
    /** Of [wanted]: may wait for the own area's map ([mapFirst]) – no route needs them now. Counted and shown as loading meanwhile. */
    private val afterMap = HashSet<String>()
    /** Of [wanted]: asked for only by a searched or tapped place's window ([ensure] with place = true) – its „Abbrechen“ stops these alone ([cancelPlace]). */
    private val placeOnly = HashSet<String>()
    private val sizes = HashMap<String, Long>()
    private val done = HashMap<String, Long>()
    private var phase: Phase? = null
    private var running = false
    /** Settings → "Download routing data" (an explicit tap) loads on mobile data even with "Maps only on Wi-Fi". */
    @Volatile private var wifiOverride = false
    private var failedAt = 0L
    @Volatile private var cancelled = false
    private var rateAt = 0L
    private var rateBytes = 0L
    private var rate: Double? = null
    /** The running batch has all its bytes and is written into its file ([Status.writing]); guarded by [lock]. */
    private var writing = false

    /** [name] is on the phone: a part key (in the local rd5), or a whole 5° file name. */
    fun exists(name: String): Boolean = Rd5Parts.Part.parse(name)?.let { store.has(it) }
        ?: File(segmentsDir, name).let { it.isFile && it.length() > 0 }

    /** Missing tiles among [names]. */
    fun missing(names: Collection<String>): List<String> = RoutingTiles.missing(names, ::exists)

    /** Null = nothing wanted (all there, or stopped with Cancel). */
    val status: Status? get() = synchronized(lock) {
        val p = phase ?: return null
        val open = wanted.toList()
        if (open.isEmpty()) return null
        val w = writing && p == Phase.LOADING
        val written = if (!w) 0.0 else store.writing?.let { (d, t) -> if (t > 0) (d.toDouble() / t).coerceIn(0.0, 1.0) else 0.0 } ?: 0.0
        Status(open, p, open.sumOf { done[it] ?: partSize(it) }, open.sumOf { sizeOf(it) }, rate, writing = w, written = written, unsized = open.count { knownSize(it) == null })
    }

    val loading: Boolean get() = status?.phase == Phase.LOADING

    /** The missing parts come without the user doing anything ([RoutingDataNotice]: „lädt“ / „sobald du online bist“). */
    val coming: Boolean get() = status?.let { it.phase == Phase.LOADING } ?: network.connected()

    /** Bytes already here of a broken download (resumed, so they count as done). */
    private fun partSize(name: String): Long = Rd5Parts.Part.parse(name)?.let { store.stagedBytes(it) }
        ?: File(segmentsDir, ".$name.part").let { if (it.isFile) it.length() else 0L }

    /** Size for the modal: told by the download, else the server's index (read before loading), else an estimate. */
    private fun sizeOf(name: String): Long = knownSize(name) ?: RoutingTiles.ESTIMATED_BYTES
    private fun knownSize(name: String): Long? = sizes[name] ?: Rd5Parts.Part.parse(name)?.let { store.knownSize(it) }

    /**
     * Before a question: the sizes of the missing ones of [names] from the server's index (200 bytes per 5° file), nothing is loaded.
     * Offline, or no answer: they stay unknown ([amount] says the most they can be). Blocking: call off the main thread.
     */
    fun askSizes(names: Collection<String>) {
        if (!network.connected()) return
        readSizes(synchronized(lock) { missing(names).filter { knownSize(it) == null } }, giveUp = true)
    }

    /** How much the missing ones of [names] are, as far as known here (a question before the load; the server's sizes: [askSizes]). */
    fun amount(names: Collection<String>): com.onpath.app.ui.LoadAmount {
        val miss = missing(names)
        val s = synchronized(lock) { miss.map(::knownSize) }
        return com.onpath.app.ui.LoadAmount(s.sumOf { it ?: 0L }, unknownRest = s.count { it == null } * RoutingTiles.MAX_BYTES)
    }

    /** [name] as one load of its own (the sign's sum, [com.onpath.app.ui.SignAmount]); null = missing and not loading now. */
    fun load(name: String): com.onpath.app.ui.BesideLoad? {
        val here = exists(name)
        return synchronized(lock) {
            val size = knownSize(name)
            if (here) com.onpath.app.ui.BesideLoad(name, size ?: 0L, size, 0L, done = true)
            else if (phase != Phase.LOADING || name !in wanted) null
            else com.onpath.app.ui.BesideLoad(name, partSize(name).coerceAtMost(size ?: Long.MAX_VALUE), size, RoutingTiles.MAX_BYTES)
        }
    }

    /** Background: real sizes of the wanted keys from the server's index (one small request per 5° file). */
    private fun readSizes() {
        if (readSizes(synchronized(lock) { wanted.filter { it !in sizes } })) onChange()
    }

    /** Sizes of [unknown] from the server; [giveUp] = the first one without an answer ends it (somebody waits). True = asked for some. */
    private fun readSizes(unknown: List<String>, giveUp: Boolean = false): Boolean {
        for (n in unknown) {
            val size = try { remoteSize(n) } catch (e: Exception) {
                Problems.info("routing", "Size of routing data $n not known yet (${e.message}); estimated", e); null
            }
            if (size != null) synchronized(lock) { sizes[n] = size } else if (giveUp) return true
        }
        return unknown.isNotEmpty()
    }

    /** [names] that wait for the own area's map now ([lock] held). */
    private fun held(names: Collection<String>): Set<String> =
        if (names.none { it in afterMap } || !mapFirst()) emptySet() else names.filterTo(HashSet()) { it in afterMap }

    /** Everything still wanted waits for the own area's map: the wait window need not wait for it. */
    val waitsForMap: Boolean get() = synchronized(lock) { wanted.isNotEmpty() && held(wanted).size == wanted.size }

    /** The map areas' states changed: the own area is here (or does not come now) – the parts that waited for it load. Cheap, any thread. */
    fun mapChanged() {
        val go = synchronized(lock) { !running && phase == Phase.LOADING && wanted.any { it in afterMap } && held(wanted).size < wanted.size }
        if (go) start()
    }

    /**
     * Loads the missing tiles of [names] (already loading ones are not asked twice). Returns the missing ones.
     * [afterMap]: no route needs them now – they give way to the first map of the user's own area ([mapFirst]).
     */
    fun ensure(names: Collection<String>, ignoreWifiOnly: Boolean = false, corridor: Boolean = false, afterMap: Boolean = false, place: Boolean = false): List<String> {
        if (ignoreWifiOnly) wifiOverride = true
        val miss = missing(names)
        if (miss.isEmpty()) return miss
        val start = synchronized(lock) {
            // [corridor]: wanted only for the plan's route corridor – dropped when the plan changes ([keepCorridor]);
            // asked for by a point / region as well: kept
            if (corridor) miss.filter { it !in wanted }.forEach { corridorOnly += it } else corridorOnly -= miss.toSet()
            val added = miss.filter { wanted.add(it) }
            if (place) placeOnly += added else placeOnly -= miss.toSet()
            if (afterMap) this.afterMap += added else this.afterMap -= miss.toSet()
            if (added.isNotEmpty()) Problems.info("routing", "Routing data missing for ${added.joinToString()}; loading it")
            !running || phase != Phase.LOADING
        }
        if (start) start()
        return miss
    }

    /**
     * The plan's route corridor changed: parts wanted only for an older corridor and not in
     * [keep] are dropped – a running download of one stops (its partial file stays for resuming). Returns them.
     */
    fun keepCorridor(keep: Collection<String>): List<String> {
        val k = keep.toSet()
        val drop = synchronized(lock) {
            val d = corridorOnly.filter { it !in k && it in wanted }
            corridorOnly.removeAll { it !in k }
            dropWanted(d)
            d
        }
        if (drop.isNotEmpty()) {
            Problems.trace("routing", "Dropped ${drop.size} corridor routing parts – plan changed: ${drop.joinToString()}")
            onChange()
        }
        return drop
    }

    /** Drops [names] from the queue; a running download of one stops, its partial file stays ([lock] held). */
    private fun dropWanted(names: List<String>) {
        wanted.removeAll(names.toSet()); names.forEach { done.remove(it) }
        if (wanted.isEmpty() && !running) phase = null
    }

    /** „Abbrechen“ at a place: the parts only its window asked for go, but those in [keep]. Returns them. */
    fun cancelPlace(keep: Collection<String>): List<String> {
        val k = keep.toSet()
        val drop = synchronized(lock) { placeOnly.filter { it !in k && it in wanted }.also { dropWanted(it); placeOnly.clear() } }
        if (drop.isNotEmpty()) {
            Problems.info("routing", "Routing data for the place stopped by the user (partial file kept): ${drop.joinToString()}")
            onChange()
        }
        return drop
    }

    /** The place's window went without „Abbrechen“: its parts load on, a later „Abbrechen“ elsewhere does not touch them. */
    fun placeKept() = synchronized(lock) { placeOnly.clear() }

    /**
     * "Load now over mobile data" while "Maps only on Wi-Fi" holds the download (owner): the tiles wanted
     * now load once over mobile data; the setting stays (the override ends when the queue is empty or cancelled).
     */
    fun loadOnMobileOnce() {
        wifiOverride = true
        retry(force = true)
    }

    /** Network back / "Try again": continue the wanted tiles. */
    fun retry(force: Boolean = false, now: Long = System.currentTimeMillis()) {
        // a failure (server, storage) is tried again on a network change at most every RETRY_AFTER_FAIL_MS –
        // a flapping connection must not hammer the server; "Try again" ([force]) at once
        val go = synchronized(lock) {
            wanted.isNotEmpty() && !running && (force || phase != Phase.FAILED || now - failedAt >= RETRY_AFTER_FAIL_MS)
        }
        if (go) start()
    }

    companion object {
        const val RETRY_AFTER_FAIL_MS = 60_000L

        /** Default download: part keys via the part store (all at once), a whole 5° file via [SegmentDownloader]. */
        fun fetch(store: Rd5PartStore, names: List<String>, dir: File, progress: (Long, Long) -> Unit, cancelled: () -> Boolean) {
            val parts = names.mapNotNull { Rd5Parts.Part.parse(it) }
            if (parts.isNotEmpty()) store.download(parts, progress, cancelled)
            names.filter { Rd5Parts.Part.parse(it) == null }.forEach { SegmentDownloader.download(it, dir, progress, cancelled) }
        }
    }

    /** Cancel: stop the download (the partial file stays for resuming); asked again when a tile is needed again. */
    fun cancel() {
        synchronized(lock) {
            if (wanted.isEmpty()) return
            cancelled = true; wanted.clear(); corridorOnly.clear(); placeOnly.clear(); afterMap.clear(); phase = null; wifiOverride = false
        }
        Problems.info("routing", "Routing data download stopped by the user (partial file kept)")
        onChange()
    }

    /**
     * „Karten nur im WLAN“ holds the routing data now (F-OFF-03): no Wi-Fi, not loaded anyway by the user. Asked when a run starts,
     * before every batch and within a batch (its cancel signal – flow 7, captain: the Wi-Fi may go while it runs).
     */
    private fun wifiHolds(): Boolean = wifiOnly() && !wifiOverride && !network.unmetered()

    private fun start() {
        if (!storage.ready()) { waitForStorage(); return }
        val ph = when {
            !network.connected() -> Phase.OFFLINE
            wifiHolds() -> Phase.WIFI
            else -> Phase.LOADING
        }
        val go = synchronized(lock) {
            phase = ph
            if (ph == Phase.LOADING) cancelled = false
            if (ph == Phase.LOADING && !running) { running = true; true } else false
        }
        onChange()
        if (go) launch { runQueue() }
    }

    @Volatile private var waitingForStorage = false

    private fun waitForStorage() {
        synchronized(lock) { if (waitingForStorage) return; waitingForStorage = true }
        Problems.info("routing", "Routing data waits for the storage (not ready yet); nothing is downloaded meanwhile")
        storage.whenReady { storageReady() }
    }

    /** The storage is readable now: parts that were only unreadable are reported, the really missing ones load. */
    private fun storageReady() {
        synchronized(lock) { waitingForStorage = false }
        val here = synchronized(lock) { wanted.toList() }.filter { exists(it) }
        if (here.isNotEmpty()) {
            synchronized(lock) { wanted.removeAll(here.toSet()); corridorOnly.removeAll(here.toSet()); if (wanted.isEmpty()) phase = null }
            Problems.info("routing", "Storage ready: routing data ${here.joinToString()} was on the phone (not loaded again)")
            onChange()
            onInstalled(here)
        }
        retry(force = true)
    }

    /**
     * The next download: the first wanted key and, when it is a part, every other wanted part of the same 5° file –
     * the local rd5 is rewritten once for all of them instead of once per part (20 parts one by one wrote 1.8 GB for
     * 157 MB downloaded).
     */
    private fun nextBatch(): List<String>? = synchronized(lock) {
        if (cancelled) return null
        val open = held(wanted).let { h -> wanted.filter { it !in h } }
        val first = open.firstOrNull() ?: return null
        val tile = Rd5Parts.Part.parse(first)?.tile ?: return listOf(first)
        open.filter { Rd5Parts.Part.parse(it)?.tile == tile }
    }

    private fun runQueue() {
        val got = mutableListOf<String>()
        try {
            readSizes()
            while (true) {
                val all = nextBatch() ?: break
                if (wifiHolds()) { pausedForWifi(all.joinToString()); break } // the Wi-Fi went: no further batch over mobile data
                val here = all.filter { exists(it) }
                if (here.isNotEmpty()) { synchronized(lock) { wanted.removeAll(here.toSet()) }; got += here }
                val batch = all - here.toSet()
                if (batch.isEmpty()) continue
                val name = batch.joinToString()
                try {
                    synchronized(lock) { rateAt = System.currentTimeMillis(); rateBytes = batch.sumOf { partSize(it) }; rate = null; writing = false }
                    val why = if (synchronized(lock) { batch.all { it in corridorOnly } }) "corridor" else "point"
                    val t0 = System.currentTimeMillis()
                    Problems.trace("routing", "Routing download start: $name ($why), ${batch.sumOf { sizeOf(it) } / 1_048_576} MB" +
                        (if (network.unmetered()) "" else " on mobile data"))
                    // dropped meanwhile ([keepCorridor]) or Cancel: stops at once (the partial file stays)
                    download(batch, segmentsDir, { d, t -> progress(batch, d, t) }, { cancelled || synchronized(lock) { batch.any { it !in wanted } } || wifiHolds() })
                    synchronized(lock) { writing = false; wanted.removeAll(batch.toSet()); batch.forEach { done.remove(it); corridorOnly.remove(it) } }
                    Problems.info("routing", "Routing data $name installed in ${segmentsDir.absolutePath}")
                    Problems.trace("routing", "Routing download finished: $name ($why) in ${System.currentTimeMillis() - t0} ms")
                    got += batch
                    onChange()
                } catch (e: SegmentDownloader.Cancelled) {
                    if (wifiHolds()) pausedForWifi(name, e)
                    break // expected: the user stopped it (cancel() already cleared the queue) – or the Wi-Fi went (above)
                } catch (e: Rd5PartStore.Cancelled) {
                    if (wifiHolds()) pausedForWifi(name, e)
                    break // expected: the user stopped it (cancel() already cleared the queue) – or the Wi-Fi went (above)
                } catch (e: Exception) {
                    val offline = !network.connected()
                    synchronized(lock) { failedAt = System.currentTimeMillis(); if (wanted.isNotEmpty()) phase = if (offline) Phase.OFFLINE else Phase.FAILED }
                    if (offline) Problems.info("routing", "Routing data $name: download paused, offline (partial file kept)", e)
                    else Problems.warn("routing", "Routing data $name could not be downloaded (partial file kept; tried again later)", e)
                    break
                }
            }
        } finally {
            // asked again while a cancelled run was ending: go on
            val again = synchronized(lock) {
                running = false; writing = false
                afterMap.retainAll(wanted)
                if (wanted.isEmpty()) { phase = null; wifiOverride = false }
                phase == Phase.LOADING && !cancelled && held(wanted).size < wanted.size // what waits for the map: [mapChanged]
            }
            onChange()
            if (got.isNotEmpty()) onInstalled(got)
            if (again) start()
        }
    }

    /** The Wi-Fi went while routing data loaded (recovers: the partial file stays, the network callback's [retry] goes on). */
    private fun pausedForWifi(name: String, e: Exception? = null) {
        synchronized(lock) { if (wanted.isNotEmpty()) phase = Phase.WIFI }
        Problems.info("routing", "Routing data download paused: no Wi-Fi („Karten nur im WLAN“) – $name waits for Wi-Fi, partial file kept", e)
    }

    /** [d] of [t] bytes over the whole [batch]: counted on its first key (the others 0) – the sum is what the modal shows. */
    private fun progress(batch: List<String>, d: Long, t: Long) {
        synchronized(lock) {
            batch.forEachIndexed { i, n -> done[n] = if (i == 0) d else 0L }
            if (t > 0 && batch.size == 1) sizes[batch[0]] = t
            writing = t > 0 && d >= t // every byte is here: the file is written next (no progress events until it is done)
            val now = System.currentTimeMillis()
            val dt = (now - rateAt) / 1000.0
            if (dt >= 2 && d > rateBytes) rate = (d - rateBytes) / dt
        }
        onChange()
    }
}
