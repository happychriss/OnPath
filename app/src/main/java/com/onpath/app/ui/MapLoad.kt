package com.onpath.app.ui

import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.common.FloatDialog
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.domain.Countdown
import com.onpath.strings.*
import androidx.compose.runtime.Composable
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.routing.GeoPoint
import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.OneBar
import com.onpath.app.domain.PrepareProgress
import com.onpath.app.domain.StepClock
import com.onpath.app.domain.StepShares
import com.onpath.app.domain.TimeLeft
import com.onpath.app.ui.progress.WaitButton
import com.onpath.app.ui.progress.WaitWindowView

/**
 * One wait for the map of a place, updated about every second (owner „each step measures itself“): the server
 * prepares the regions – its own time left ([PrepareProgress]) –, the bytes download – real bytes of the map and the
 * routing data –, the map is joined in – the bytes of the pieces in ([MapCells.joining]) – and the routing file is
 * rewritten – the bytes written ([RoutingDataLoader.Status.written]). Each step weighs with its learned share
 * ([shares]); the ONE bar follows the measurement and creeps on by time between two ([OneBar]). [StepClock] measures how
 * long each step really ran – what the shares learn from when the wait ends ([durations], only a wait without a pause:
 * [learnable]). When everything is there it shows one last picture at 100 %, then null. Pure (time passed in).
 */
class MapWait(private val shares: StepShares = StepShares.DEFAULT, private val defaultBuildS: Int = DEFAULT_BUILD_S) {
    private val bar = OneBar()
    /** The time left as said: only down, +10 s at first (owner). */
    private val countdown = Countdown()
    private val clock = StepClock()
    private val prep = PrepareProgress(defaultBuildS)
    /** The server builds an area of this wait: the shares by the build's time, taken once ([StepShares.forBuild]). */
    private var buildShares: StepShares? = null
    /** The server builds none of them: the shares by the known times of loading and joining, taken once ([StepShares.forReady]). */
    private var readyShares: StepShares? = null
    /** Routing data of this wait: its size and whether it was seen loading (gone = there). */
    private var routingBytes = 0L
    private var routingSeen = false
    /** Sizes of the areas waited for as said so far (the phone, the download, the server). */
    private val seen = HashMap<CellId, Long>()
    /** The last [LoadSum] this window said. */
    private var wholeSeen: LoadAmount? = null
    /** Download rate (bytes / s), measured over the whole wait. */
    private var rateAt = -1L
    private var rateBytes = 0L
    private var rate: Double? = null
    /** Join pace (share / s) of the pieces reported. */
    private var joinAt = -1L
    private var joinDone = 0.0
    private var joinRate: Double? = null
    private var speedAt = -1L
    private var speedBytes = 0L
    private var lastMs = -1L
    private var last: MapLoadUi? = null
    private var ended = false
    /** What loads beside, and this wait's routing data, for the sum the window says ([LoadAmount]). */
    private val besideSum = BesideSum()

    /**
     * The window for [focus] (the regions waited for, [sizes] = installed sizes), [routing] (null = no routing data
     * waited for, or there), [joining] (what is joined into the map now) at [now] (uptime ms). Everything there: one
     * last picture at 100 %, then null. [known] = the server's size of a region (null = not said yet); [besideLeft] = bytes
     * that load beside the wait on the same line (region packages, routing data not waited for): they cost its time.
     * An area is there only when it is joined – visible (owner's variant A) –; [held]: a tour holds the join
     * ([MapCells.holdUpdates]), downloaded is all there is then.
     */
    fun update(
        focus: Collection<CellId>, states: Map<CellId, CellState>, sizes: Map<CellId, Long>,
        routing: RoutingDataLoader.Status?, joining: MapCells.Joining?, now: Long,
        known: (CellId) -> Long? = { null }, besideLeft: Long = 0L, held: Boolean = false,
        /** Everything that loads beside [focus], the routing data too ([MapBeside.loads]): counted in the sum the window says. */
        beside: List<BesideLoad> = listOf(MapBeside.routing(routing)),
        /** The one sum of all that loads for the user ([LoadSum]): the window says it and its time counts it, instead of its own; null = its own. */
        whole: LoadAmount? = null,
    ): MapLoadUi? {
        if (ended) return null
        // a gap (the screen was off, the window was hidden): the rates start their measuring afresh
        val gapFrom = lastMs.takeIf { it >= 0 && now - it > OneBar.MAX_GAP_MS }
        if (gapFrom != null) { rateAt = -1L; joinAt = -1L; speedAt = -1L }
        lastMs = now
        if (whole != null) wholeSeen = whole
        if (routing != null) { routingSeen = true; routingBytes = maxOf(routingBytes, routing.totalBytes) }
        fun st(c: CellId): CellState = CellCards.areaState(states[c], c in sizes)
        fun ready(s: CellState) = s is CellState.Ready || held && s == CellState.Downloaded
        val open = focus.filter { !ready(st(it)) }
        if (open.isEmpty() && routing == null) {
            ended = true
            // the end: the last picture at 100 % (the window does not linger at 97–99 %), and as much is here
            focus.forEach { c -> (MapLoads.knownBytes(states[c], sizes[c]) ?: known(c))?.let { seen[c] = it } }
            val bytes = focus.sumOf { seen[it] ?: 0L }
            // the whole sum ends with the load: the last picture keeps what it said, never the route's own part of it
            return last?.copy(amount = whole ?: wholeSeen?.let { it.copy(got = it.known) } ?: (LoadAmount(bytes, bytes, focus.count { it !in seen }) + besideSum.next(beside)), kind = MapLoadUi.Kind.FINISHING, percent = bar.next(1.0, 1.0, null, now, finished = true),
                secondsLeft = null, late = false, at = null)
        }
        val map = focus.isNotEmpty()
        fun eta(s: CellState) = (s as? CellState.Queued)?.etaS ?: (s as? CellState.Building)?.etaS
        focus.forEach { c -> (MapLoads.knownBytes(states[c], sizes[c]) ?: known(c))?.let { seen[c] = it } }
        fun size(c: CellId) = seen[c] ?: MapLoads.ESTIMATED_REGION_BYTES
        val sized = focus.all { it in seen }
        val mapBytes = focus.sumOf(::size)
        // the server builds an area (queued / building): the shares by the build's time, once per wait – its estimate against
        // the bytes still to load and join (Kuusamo: the window opened at 40 % with nothing built)
        val joinS = (sizes.filterKeys { it !in seen }.values.sum() + (whole?.known ?: mapBytes)) / joinBytesPerS
        val loadS = (whole?.let { maxOf(it.known, it.about) } ?: (mapBytes + routingBytes + besideLeft)) / lastRate
        val joinOfRest = joinS / (loadS + joinS)
        if (buildShares == null && map) open.map(::st).filter { it is CellState.Queued || it is CellState.Building }.takeIf { it.isNotEmpty() }
            ?.let { b -> buildShares = shares.forBuild(b.maxOf { s -> eta(s) ?: defaultBuildS },
                loadS + joinS, joinOfRest) }
        // nothing built: once the server has answered, the shares are taken too, else its learned ones for now
        if (readyShares == null && map && open.none { st(it).preparing }) readyShares = shares.forReady(joinOfRest)
        val use = buildShares ?: readyShares ?: if (map) shares.forReady() else shares
        // prepare: per region the server's time left (re-anchored with each new estimate), never back; while built, the
        // last area's (the wait's prepare ends with it – areas ready on the server do not fill the build's share)
        val prepFracs = if (!map) listOf(1.0) else focus.map { c ->
            val s = st(c)
            prep.fraction(c.id, s, now) ?: if (s is CellState.Offline || s is CellState.Failed) 0.0 else 1.0
        }
        val prepFrac = if (buildShares != null) prepFracs.min() else prepFracs.average()
        // download: the real bytes of the map and the routing data
        val mapGot = focus.sumOf { c ->
            when (val s = st(c)) {
                is CellState.Downloading -> s.doneBytes.coerceAtMost(size(c))
                CellState.Installing, CellState.Downloaded, is CellState.Ready -> size(c)
                else -> 0L
            }
        }
        val rTotal = if (routingSeen) maxOf(routingBytes, routing?.totalBytes ?: 0L) else 0L
        val rGot = if (routing == null) rTotal else routing.doneBytes.coerceAtMost(rTotal)
        val allBytes = (mapBytes + rTotal).coerceAtLeast(1L)
        val dlFrac = ((mapGot + rGot).toDouble() / allBytes).coerceIn(0.0, 1.0)
        // join: the pieces in of each region (map) and the routing file's bytes written
        val mapJoined = focus.sumOf { c ->
            when (val s = st(c)) {
                is CellState.Ready -> size(c).toDouble()
                CellState.Downloaded -> if (held) size(c).toDouble() else 0.0
                CellState.Installing -> size(c) * (joining?.takeIf { c in it.cells }?.fraction ?: 0.0)
                else -> 0.0
            }
        }
        val rJoined = when {
            routing == null -> rTotal.toDouble()
            routing.writing -> rTotal * routing.written
            else -> 0.0
        }
        val joinFrac = ((mapJoined + rJoined) / allBytes).coerceIn(0.0, 1.0)
        // the steps there are (routing data only: no prepare) with their shares
        val steps = if (map) LoadStep.entries else listOf(LoadStep.DOWNLOAD, LoadStep.JOIN)
        val sum = steps.sumOf { use.of(it) }
        fun share(s: LoadStep) = use.of(s) / sum
        val frac = mapOf(LoadStep.PREPARE to prepFrac, LoadStep.DOWNLOAD to dlFrac, LoadStep.JOIN to joinFrac)
        // the bar's bytes are the line's: of the one sum, when there is one ([whole])
        val barFrac = whole?.let { w -> maxOf(w.known, w.about).takeIf { it > 0 }?.let { frac + (LoadStep.DOWNLOAD to (w.got.toDouble() / it).coerceIn(0.0, 1.0)) } } ?: frac
        // the server has not said yet whether it builds (every open area unanswered): what loads beside (the routing data)
        // counts only once it has – else a build's bar starts where the learned shares put it (Kuusamo, 40 %)
        val unanswered = map && open.isNotEmpty() && open.all { st(it) == CellState.None || st(it) == CellState.Requested }
        val counted = if (unanswered && buildShares == null) barFrac + mapOf(LoadStep.DOWNLOAD to 0.0, LoadStep.JOIN to 0.0) else barFrac
        val many = focus.size > 1
        // several areas: the step that really runs (the batch being joined, else a download, else the server prepares) – an
        // area not asked for yet must not hold the window at „wird vorbereitet“ (owner, München → Hilden)
        val busy = open.map(::st)
        val unprepared = busy.any { it.preparing }
        val step = (if (!many) null else when {
            busy.any { it == CellState.Installing } -> LoadStep.JOIN
            busy.any { it is CellState.Downloading } -> LoadStep.DOWNLOAD
            unprepared -> LoadStep.PREPARE
            else -> null
        }) ?: steps.firstOrNull { frac.getValue(it) < DONE } ?: LoadStep.JOIN
        val done = if (!many) null else setOfNotNull(LoadStep.PREPARE.takeIf { !unprepared },
            LoadStep.DOWNLOAD.takeIf { !unprepared && dlFrac >= DONE })
        // a join that reports nothing (yet) goes on by its known time ([joinS]), never to its end by time alone
        val joinByTime = if (step == LoadStep.JOIN && joinFrac <= 0.0 && !unprepared && counted.getValue(LoadStep.DOWNLOAD) >= DONE) (clock.durations()[LoadStep.JOIN] ?: 0L) / 1000.0 / joinS.coerceAtLeast(1.0) else 0.0
        val raw = steps.sumOf { share(it) * if (it == LoadStep.JOIN) maxOf(counted.getValue(it), joinByTime.coerceAtMost(JOIN_BY_TIME)) else counted.getValue(it) }
        // where the running step's part ends – with what later steps already did (routing data loads while the map is prepared)
        // and without what an earlier one still has to do (a batch is joined while more loads)
        val undone = steps.takeWhile { it != step }.sumOf { share(it) * (1 - counted.getValue(it)) }
        val stepEnd = steps.takeWhile { it != step }.sumOf { share(it) } - undone + share(step) +
            steps.dropWhile { it != step }.drop(1).sumOf { share(it) * counted.getValue(it) }
        // what happens: failed / offline / Wi-Fi first, else the running step
        val openStates = open.map(::st)
        val rp = routing?.phase
        val kind = when {
            (map && openStates.isNotEmpty() && openStates.all { it is CellState.Failed }) || (!map && rp == RoutingDataLoader.Phase.FAILED) ->
                MapLoadUi.Kind.FAILED
            openStates.any { it is CellState.Offline && !it.serverSide } || rp == RoutingDataLoader.Phase.OFFLINE -> MapLoadUi.Kind.OFFLINE
            // the server answered "busy" / its own error: online, it waits for the server – said as such, never "no internet"
            openStates.any { it is CellState.Offline } -> MapLoadUi.Kind.SERVER
            openStates.none { it is CellState.Queued || it is CellState.Building || it == CellState.Requested || it == CellState.None ||
                it is CellState.Downloading || it == CellState.Installing } &&
                (openStates.any { it is CellState.WaitingForWifi } || rp == RoutingDataLoader.Phase.WIFI) &&
                rp != RoutingDataLoader.Phase.LOADING -> MapLoadUi.Kind.WIFI
            step == LoadStep.PREPARE -> MapLoadUi.Kind.PREPARING
            step == LoadStep.JOIN -> MapLoadUi.Kind.FINISHING
            else -> MapLoadUi.Kind.LOADING
        }
        // the server's limit that holds the areas (doorman `wait` + `retry_at`): the longest hold, of it the latest time;
        // "day" / "off" start no build – the window pauses, its bar stands (MapLoadUi.serverHold, owner)
        val (serverWait, retryAtMs) = MapLoadUi.serverWaitOf(openStates.filterIsInstance<CellState.Queued>()
            .mapNotNull { q -> q.wait?.let { it to q.retryAtMs } })
        val running = kind != MapLoadUi.Kind.FAILED && kind != MapLoadUi.Kind.OFFLINE && kind != MapLoadUi.Kind.WIFI && kind != MapLoadUi.Kind.SERVER &&
            !MapLoadUi.holds(serverWait)
        // paused: no step time, and the rates measure afresh afterwards
        if (running) { measureRate(whole?.got ?: (mapGot + rGot), now); measureJoin(joinFrac, now); joining?.let { j -> measureJoinSpeed(j.done, now) } }
        else { rateAt = -1L; joinAt = -1L; speedAt = -1L }
        clock.at(step, now, running)
        // a number only from facts: every size said, every area's build time said by the server
        // the areas the server still builds: with several, said from the first picture, whatever step runs (owner)
        val etaAll = busy.filter { it.preparing }.all { eta(it) != null }
        val inBuild = open.filter { st(it).let { s -> s is CellState.Queued || s is CellState.Building } }
        val buildLeftS = if (!etaAll) null else inBuild.mapNotNull { c -> prep.leftS(c.id, st(c), now) }.maxOrNull()
        val told = when {
            // a whole load's time: every size known and its pace measured – a first guess too low would run out while all goes well
            whole != null && (buildLeftS ?: 0) <= 0 && (!whole.exact || rate == null) -> false
            many && step != LoadStep.PREPARE && unprepared -> etaAll
            step == LoadStep.DOWNLOAD && map && !sized -> false
            step == LoadStep.PREPARE -> etaAll
            else -> true
        }
        // what comes after the running step: the rest of the bytes, then every batch written into the store ([joinS])
        val restBytes = (if (whole == null) allBytes - mapGot - rGot + besideLeft else maxOf(whole.known, whole.about) - whole.got).coerceAtLeast(0L)
        val leftS = rate?.takeIf { it > 0 }?.let { restBytes / it }
        // the step's own time left: the server's estimate, the bytes at the measured rate, the pieces at their pace
        val stepLeftS: Int? = when (step) {
            LoadStep.PREPARE -> focus.mapNotNull { c -> prep.leftS(c.id, st(c), now) }.maxOrNull()
                ?.let { it + ((if (whole == null) allBytes + besideLeft else restBytes) / lastRate + joinS).toInt() }
            LoadStep.DOWNLOAD -> if (!sized) null else leftS?.let { (it + joinS * (1 + (it / BATCH_S).toInt())).toInt() }
            // the pieces at their pace; not reported (yet): the map's size – the store is rewritten with the new areas –
            // at this phone's measured join speed ([joinBytesPerS])
            LoadStep.JOIN -> joinRate?.takeIf { it > 0 }?.let { ((1 - joinFrac) / it).toInt() }
                ?: ((sizes.values.sum() + mapBytes) * (1 - joinFrac) / joinBytesPerS).toInt()
        }?.let { own -> // the route's areas are joined, those beside it still load: the time is for all of it, as the megabytes
            if (whole == null || step != LoadStep.JOIN || restBytes <= 0) own else maxOf(own, leftS?.let { (it + joinS).toInt() } ?: 0) }
        // a batch loads or is joined while areas are still built: the wait lasts at least their build, load and join
        val tailS = if (many && step != LoadStep.PREPARE && unprepared) buildLeftS?.let { b ->
            b + (inBuild.sumOf(::size) / lastRate + joinS).toInt() } else null
        val stepStart = steps.takeWhile { it != step }.sumOf { share(it) } - undone
        // the bar belongs to the loading, not to the window (Boston: hidden, reopened from the pill a minute later –
        // it stood where it had been): the seconds it was not asked go by as if it had been – the measurement moving evenly from
        // where it was to what is measured now, the creep running where it would have stood
        if (gapFrom != null && running) {
            val from = maxOf(gapFrom, now - MAX_CATCH_UP_MS)
            val rawFrom = bar.measured
            var t = from + 1000L
            while (t < now) {
                val r = rawFrom + (raw - rawFrom) * (t - from) / (now - from)
                bar.next(r, stepEnd, stepLeftS?.let { it * 1000L + (now - t) }, t, stepStart = stepStart); t += 1000L
            }
        }
        val pct = bar.next(raw, stepEnd, stepLeftS?.let { it * 1000L }, now, paused = !running, stepStart = stepStart)
        val left = countdown.next(if (running && told) listOfNotNull(TimeLeft.seconds(bar.share, clock.elapsed, stepLeftS), tailS).maxOrNull() else null, now, paused = !running)
            ?.takeIf { running && told }
        val failed = openStates.filterIsInstance<CellState.Failed>()
        // how much it is (owner): only sizes the server named; an area without one counts as the most it can be
        val sizable = focus.filter { st(it) !is CellState.Failed }
        val own = LoadAmount(sizable.sumOf { seen[it] ?: 0L }, mapGot, sizable.count { it !in seen }) + besideSum.next(beside)
        val amount = whole ?: own
        // past its time: „dauert etwas länger…“ – with several areas too (S10: a 38 s join stood at „noch etwa
        // 15 Sekunden“); only from facts ([told]): areas not known yet show no line (8a39c690d, München → Hilden)
        return MapLoadUi(kind, pct, left,
            reason = if (kind == MapLoadUi.Kind.SERVER) openStates.firstNotNullOfOrNull { (it as? CellState.Offline)?.message }
                else if (kind != MapLoadUi.Kind.FAILED) null else if (!map) RoutingLoads.FAILED_TEXT
                else if (failed.any { it.retryable }) Txt.s(Res.string.maps_load_failed_retry) else failed.firstOrNull()?.message,
            retryable = kind == MapLoadUi.Kind.FAILED && (!map || failed.any { it.retryable }),
            // counted as the notification does ([CountedAreas])
            regions = focus.size, amount = amount, routing = routingSeen, regionsDone = CountedAreas.of(focus, states, sizes.keys).first, failed = busy.count { it is CellState.Failed },
            at = step.takeIf { !running }, late = running && told && countdown.expired, done = done,
            building = inBuild.isNotEmpty(), newMap = buildShares != null, buildingAreas = inBuild.size, buildEtaS = buildLeftS,
            serverWait = serverWait, retryAtMs = retryAtMs, unanswered = unanswered,
            retryZoneMin = retryAtMs?.let { java.util.TimeZone.getDefault().getOffset(it) / 60_000 } ?: 0)
            .also { last = it }
    }

    /** How long each step of this wait really ran – what [StepShares.learn] learns from. */
    fun durations(): Map<LoadStep, Long> = clock.durations()

    /** A step ran (the wait was real). */
    val started: Boolean get() = clock.started

    /** The wait ran without a pause or a gap: its times may teach the shares. */
    val learnable: Boolean get() = clock.started && !clock.hadPause

    /** The phone's join speed from the store's reports (bytes written / s), kept for the next join without reports. */
    private fun measureJoinSpeed(done: Long, now: Long) {
        if (speedAt < 0 || done < speedBytes) { speedAt = now; speedBytes = done; return }
        val dt = (now - speedAt) / 1000.0
        if (dt < 2 || done <= speedBytes) return
        joinBytesPerS = (joinBytesPerS * 0.7 + (done - speedBytes) / dt * 0.3).coerceIn(MIN_JOIN_BPS, MAX_JOIN_BPS)
        speedAt = now; speedBytes = done
    }

    private fun measureRate(bytes: Long, now: Long) {
        if (rateAt < 0 || bytes < rateBytes) { rateAt = now; rateBytes = bytes; return }
        val dt = (now - rateAt) / 1000.0
        if (dt < 2) return
        if (bytes > rateBytes) { val r = (bytes - rateBytes) / dt; rate = (rate?.let { it * 0.7 + r * 0.3 } ?: r).also { lastRate = it.coerceIn(MIN_RATE_BPS, MAX_RATE_BPS) } }
        rateAt = now; rateBytes = bytes
    }

    private fun measureJoin(f: Double, now: Long) {
        if (joinAt < 0 || f <= 0.0) { joinAt = now; joinDone = f; return }
        val dt = (now - joinAt) / 1000.0
        if (dt < 1 || f <= joinDone) return
        val r = (f - joinDone) / dt
        joinRate = joinRate?.let { it * 0.7 + r * 0.3 } ?: r
        joinAt = now; joinDone = f
    }

    companion object {
        /** Assumed preparing time when the server gives no estimate. */
        const val DEFAULT_BUILD_S = PrepareProgress.DEFAULT_S
        /** A step is done at this fraction (sums of bytes may miss a few). */
        const val DONE = 0.999
        /** A join without reports fills at most this much of its part by its known time. */
        private const val JOIN_BY_TIME = 0.75
        /** A gap longer than this ([MapWaits.FORGET_MS] at most) catches up only its last part. */
        private const val MAX_CATCH_UP_MS = 30 * 60_000L

        /**
         * This phone's join speed, bytes written per second, measured from the store's reports (start: 20 MB/s – the
         * field's Galaxy S10 wrote 495 MB in about 20 s); bounded. For a join that cannot report: its time from the map's size.
         */
        @Volatile var joinBytesPerS: Double = 20.0 * 1_048_576
        /** The last measured download rate (bytes / s), for a wait that has not downloaded yet; start 1 MB/s. */
        @Volatile var lastRate: Double = 1.0 * 1_048_576
        private const val MIN_RATE_BPS = 0.1 * 1_048_576
        private const val MAX_RATE_BPS = 20.0 * 1_048_576
        /** Finished areas are joined at least this often while more load ([MapCells.MAX_BATCH_MS]). */
        private const val BATCH_S = MapCells.MAX_BATCH_MS / 1000
        /** The server has not got it ready (or was not asked yet). */
        private val CellState.preparing get() = this == CellState.None || this == CellState.Requested || this is CellState.Queued || this is CellState.Building

        private const val MIN_JOIN_BPS = 1.0 * 1_048_576
        private const val MAX_JOIN_BPS = 500.0 * 1_048_576
    }
}

/** Which areas the window still waits for when the plan's route changes (owner). Pure. */
object RouteWaitRule {
    /** Of [waited]: the areas no route asked for (a searched place, a point), and those of the route that [keep] still needs. */
    fun left(waited: Set<CellId>, route: (CellId) -> Boolean, keep: Set<CellId>): Set<CellId> = waited.filterTo(HashSet()) { !route(it) || it in keep }
}

/** What loads beside a wait on the same line and so costs its time (owner: „alles Laufende zählt“). Pure. */
object MapBeside {
    /** Bytes still to come of the region packages of [focus] and of [routing] (routing data the window does not wait for). */
    fun left(focus: Collection<CellId>, state: (CellId) -> CellState, known: (CellId) -> Long?, routing: RoutingDataLoader.Status?): Long =
        CellId.packagesFor(focus).sumOf { p ->
            when (val s = state(p)) {
                is CellState.Downloading -> if (s.totalBytes > 0) s.totalBytes - s.doneBytes else known(p) ?: 0L
                CellState.Requested, is CellState.Queued, is CellState.Building -> known(p) ?: 0L
                else -> 0L
            }.coerceAtLeast(0L)
        } + (routing?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }?.let { it.totalBytes - it.doneBytes } ?: 0L).coerceAtLeast(0L)

    /** The same loads one by one, for the sum the window says ([BesideSum]): the packages of [focus] and the routing data, and the areas [around] it that nobody waits for. */
    fun loads(focus: Collection<CellId>, state: (CellId) -> CellState, known: (CellId) -> Long?, routing: RoutingDataLoader.Status?, around: Collection<CellId> = emptyList()): List<BesideLoad> =
        (around - focus.toSet() + CellId.packagesFor(focus + around)).mapNotNull { p ->
            fun load(got: Long = 0L, total: Long? = known(p), done: Boolean = false) = BesideLoad(p.id, got, total, LoadAmount.PACKAGE_MAX_BYTES, done, pack = p.isPackage, area = !p.isPackage)
            when (val s = state(p)) {
                is CellState.Downloading -> load(s.doneBytes, s.totalBytes.takeIf { it > 0 } ?: known(p))
                CellState.Requested, is CellState.Queued, is CellState.Building, is CellState.WaitingForWifi, is CellState.Offline -> load()
                CellState.Downloaded, CellState.Installing, is CellState.Ready -> load(done = true)
                else -> null
            }
        } + routing(routing)

    /** The routing data as one load; null = nothing of it is missing (any more). */
    fun routing(r: RoutingDataLoader.Status?): BesideLoad = when {
        r == null -> BesideLoad(ROUTING, 0L, null, 0L, done = true)
        r.unsized == 0 -> BesideLoad(ROUTING, r.doneBytes.coerceIn(0L, r.totalBytes), r.totalBytes, 0L)
        else -> BesideLoad(ROUTING, r.doneBytes, null, r.totalBytes + r.unsized * (RoutingTiles.MAX_BYTES - RoutingTiles.ESTIMATED_BYTES))
    }

    /** How much a map for [at] would load – [want], their region packages, the missing routing data – with the sizes known here (the server is asked before: [SizeAsk]). */
    fun amountFor(at: GeoPoint, want: List<CellId>, cells: MapCells, routing: RoutingDataLoader): LoadAmount {
        val packages = CellId.packagesFor(want).filter { p -> cells.installed.value.none { it.id == p } }.map(cells::knownSize)
        return LoadAmount.of(want, cells.states.value, cells::knownSize) +
            LoadAmount(packages.sumOf { it ?: 0L }, unknownRest = packages.count { it == null } * LoadAmount.PACKAGE_MAX_BYTES,
                packages = packages.sumOf { it ?: LoadAmount.PACKAGE_MAX_BYTES }) +
            routing.amount(routingFor(at, want))
    }

    /** The routing data a map for [at] with the areas [want] brings. */
    fun routingFor(at: GeoPoint, want: List<CellId>): List<String> = (RoutingTiles.forPoints(listOf(at)) + RoutingTiles.forCells(want)).distinct()
    private const val ROUTING = "routing"
}

class MapLoadCallbacks(
    val onCancel: () -> Unit = {}, val onRetry: () -> Unit = {}, val onClose: () -> Unit = {},
    /** "Load now over mobile data" while it waits for Wi-Fi (once; the setting stays). */
    val onLoadOnMobile: () -> Unit = {},
    /** „Einstellung ändern“: Settings → Offline maps (the window makes room and comes back). */
    val onSetting: () -> Unit = {},
    /** A new map, the phone's first one, a place's: „Abbrechen“ really stops it. */
    val onStop: () -> Unit = {},
)


/** The window's content (also used by the screenshot tests, which cannot show a Dialog window). */
@Composable
fun MapLoadPanel(ui: MapLoadUi, cb: MapLoadCallbacks) = WaitWindowView(ui.window, mapLoadButtons(ui, cb), onSetting = cb.onSetting)

/** „OK“ – the window goes, nothing stops (a new map, the phone's first one, a place's: + „Abbrechen“, it stops; + "Load now over mobile data" while it waits for Wi-Fi); failed: Close (+ Try again). */
@Composable
internal fun mapLoadButtons(ui: MapLoadUi, cb: MapLoadCallbacks): List<WaitButton> = if (ui.kind == MapLoadUi.Kind.FAILED)
    listOfNotNull(WaitButton(str(Res.string.common_close), main = !ui.retryable, onClick = cb.onClose),
        if (ui.retryable) WaitButton(str(Res.string.common_try_again), onClick = cb.onRetry) else null)
else listOfNotNull(WaitButton(str(Res.string.maps_to_background), onClick = cb.onCancel),
    if (ui.kind == MapLoadUi.Kind.WIFI) WaitButton(MapLoadUi.LOAD_ON_MOBILE, main = false, onClick = cb.onLoadOnMobile) else null,
    if (ui.firstMap || ui.stoppable) WaitButton(str(Res.string.common_cancel), main = false, onClick = cb.onStop) else null)

/** A tap on the world map where there is no detailed map: never a silent download from a tap (owner). */
@Composable
fun LoadAskDialog(regions: Int, amount: LoadAmount, onLoad: () -> Unit, onNotNow: () -> Unit) {
    FloatDialog(str(Res.string.maps_ask_title), listOf(FloatButton(str(Res.string.common_not_now), FloatTone.WAY_OUT, onClick = onNotNow),
        FloatButton(str(Res.string.maps_btn_load), FloatTone.PLAN, onClick = onLoad)), onNotNow, texts = listOf(MapLoads.askText(regions, amount)))
}
