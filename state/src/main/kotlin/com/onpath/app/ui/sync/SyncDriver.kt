package com.onpath.app.ui.sync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.debug.launchSafe
import com.onpath.app.plansync.SyncMark
import com.onpath.app.plansync.BrowserLink
import com.onpath.app.plansync.SyncPoll
import com.onpath.app.plansync.SyncReport
import com.onpath.app.plansync.SyncState
import com.onpath.app.sync.SyncRound
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive

/** The browser sync as its driver sees it ([PlanSync] in the app, a fake in tests). */
interface SyncEngine {
    val state: StateFlow<SyncState>
    /** Routes from the browser not opened yet, by uuid. */
    val marks: StateFlow<Map<String, SyncMark>>
    /** Reads the stored marks into [marks] (blocking, never throws). */
    fun loadMarks()
    /** The mark of [uuid] goes (blocking). */
    fun markSeen(uuid: String)
    fun start()
    /** The server asked for quiet: its back-off wins over every trigger. */
    fun quiet(): Boolean
    /** A pass runs or waits. */
    fun busy(): Boolean
    fun request(why: String, manual: Boolean = false)
    /** A tour started: the browser hears it once (hello field 15), nothing else syncs by itself until it ended. */
    fun tourStarted()
    /** The poll's pass; false = one runs or waits already. */
    fun poll(why: String): Boolean
}

/** What [SyncDriver] reads of the app's screens and hands back to the view model when a pass ended. */
interface SyncHost {
    /** (the app is on screen, a screen where routes matter is shown – [SyncPoll.routesScreen]), as it changes. */
    val screen: Flow<Pair<Boolean, Boolean>>
    /** What is shown, for the pass on open ([SyncPoll.shown]), as it changes. */
    val shown: Flow<SyncPoll.Shown>
    /** The pairing was ended in the browser: said in Settings. */
    fun ended()
    /** Zuhause / favourites came from the browser: read them again (the place menu and the empty search show them). */
    fun placesChanged()
    /** Routes came or changed: My routes read again, the open plan's saved route followed, [toRoute] routed. */
    fun toursChanged(toRoute: List<Long>)
    /** A plan from the browser was routed with newer routing data than the phone's: get these tiles now. */
    fun newerData(tiles: List<String>)
    /** A pass ended (after the above): [toursChanged] = it brought routes (the browser tours' map count, [ToursMapCount]). */
    fun passEnded(toursChanged: Boolean) = Unit
}

/**
 * When the browser sync runs and what follows a pass (the pairing half is [com.onpath.app.ui.PairingFlow]):
 * the triggers while the app is open – a tour ended, about every 15 s on My routes / Browser sync and every 30 s on the other screens, right away when one
 * of them opens ([start]; the rules are [SyncPoll]) –, the quick passes after a pairing ([awaitFirst]), pull to refresh with its spinner ([pull], [pulling]), the
 * "New / Changed" marks ([marks], [markSeen]) and a pass's report handed on ([onReport]): the list, kept places,
 * routing of the plans that came. Android-free: [PlanSync] sits behind [SyncEngine], the clock and the waiting come
 * from outside, so the triggers are testable on the JVM (SyncDriverTest).
 */
class SyncDriver(
    private val engine: SyncEngine,
    private val host: SyncHost,
    /** A tour records, as it changes – and right now ([isRecording]). */
    private val recording: Flow<Boolean>,
    private val isRecording: () -> Boolean,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** Milliseconds that only go forward (SystemClock.elapsedRealtime). */
    private val clock: () -> Long,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val poll: SyncPoll = SyncPoll(),
) {
    /** Routes from the browser not opened yet (My routes → Planned: a "New" / "Changed" tag – RouteTag); read once at start. */
    val marks: StateFlow<Map<String, SyncMark>> get() = engine.marks

    /** Opened (load as plan / open the track): the route's "New from / Changed in the browser" mark goes. */
    fun markSeen(uuid: String) {
        if (uuid.isEmpty() || uuid !in marks.value) return
        scope.launchSafe("app", "syncMarkSeen", io) { engine.markSeen(uuid) }
    }

    /** The server asked for quiet: the ⟳ is grey ([com.onpath.app.plansync.SyncPoll.pullStarts] would ask nothing). */
    fun quiet(): Boolean = engine.quiet()

    /** Pull to refresh in My routes → Planned runs: the spinner shows until its pass reports ([onReport]). */
    var pulling by mutableStateOf(false)
        private set
    private var pullTimeout: Job? = null

    /**
     * My routes → Planned pulled down or the browser row's ⟳ tapped (owner 2026-11-13, Chriss 2026-12-06; only offered
     * when paired): a pass now, the spinner until it ends. During a tour the half pass (send + fetch, the tours after the
     * tour). While the server asked for quiet nothing is asked and the spinner stops at once ([SyncPoll.pullStarts]).
     */
    fun pull() {
        if (!SyncPoll.pullStarts(engine.state.value.paired, quiet = engine.quiet())) return
        pulling = true
        poll.requested(clock())
        engine.request("pulled", manual = true)
        // never a spinner that stays: a pass that hangs in the network ends by itself, this is only the net under it
        pullTimeout?.cancel()
        pullTimeout = scope.launchSafe("app", "pullSync timeout") { sleep(PULL_SPIN_MAX_MS); pulling = false }
    }

    /** Just paired ([awaitFirst]): the pull's spinner runs until the browser's first tours are here. */
    private var awaiting = false
        set(v) { field = v; awaitingTours = v }
    private var emptyPasses = 0
    /** Just paired and the browser's tours not here yet: the browser row says „Geplante Touren werden geladen …“ beside the ring (captain 2026-12-03, variant B). */
    var awaitingTours by mutableStateOf(false)
        private set

    /** The passes after a pairing ([awaitFirst]); runs on after the ring ended. */
    private var following: Job? = null
    /** Tours came while [following]; passes since then that brought none; the last one that did was a full batch (more comes). */
    private var toursCame = false
    private var stillPasses = 0
    private var moreToCome = false

    /**
     * Just paired, wherever the app landed – Meine Touren (Chriss 2026-11-30 21:15) or the Plan map, where the poll is slower
     * (his first install 2026-12-13): a pass every [FIRST_MS], because the browser sends its tours a moment after it saw the
     * phone; after [PULL_SPIN_MAX_MS] only every [FIRST_SLOW_MS] (a pairing costs at most 18 passes here). They go on until tours came and nothing follows them ([STILL_PASSES]), at most [FOLLOW_MAX_MS] – the
     * browser's hello does not say how many it has. The ring and its line end earlier: with the first tours, when the browser
     * is there and has nothing ([FIRST_EMPTY_PASSES]), when a pass does not reach the server, and after [PULL_SPIN_MAX_MS].
     */
    fun awaitFirst() {
        // during a tour the browser's tours come after it: no spinner that waits for them
        if (isRecording() || !SyncPoll.pullStarts(engine.state.value.paired, quiet = engine.quiet())) return
        pulling = true; awaiting = true; emptyPasses = 0
        toursCame = false; stillPasses = 0; moreToCome = false
        pullTimeout?.cancel()
        following?.cancel()
        following = scope.launchSafe("app", "first tours") {
            var gone = 0L
            while (gone < FOLLOW_MAX_MS) {
                val step = if (gone < PULL_SPIN_MAX_MS) FIRST_MS else FIRST_SLOW_MS
                sleep(step); gone += step
                if (isRecording() || !engine.state.value.paired) break
                if (awaiting && gone >= PULL_SPIN_MAX_MS) endWait()
                if (gone < FOLLOW_MAX_MS && !engine.quiet() && engine.poll("first tours")) poll.requested(clock())
            }
            if (awaiting) endWait()
        }
    }

    private fun endWait() { awaiting = false; pulling = false; pullTimeout?.cancel() }

    private fun awaited(r: SyncReport) {
        val seen = engine.state.value.browser == BrowserLink.CONNECTED
        when {
            r.result?.toursChanged == true || r.ended || SyncPoll.ok(r) == false || !engine.state.value.paired -> endWait()
            SyncPoll.ok(r) == true && seen && ++emptyPasses >= FIRST_EMPTY_PASSES -> endWait()
        }
    }

    /** A pass ended while [following]: over when the pairing is, or when tours came and nothing follows them. */
    private fun followed(r: SyncReport) {
        if (r.result?.toursChanged == true) {
            toursCame = true; stillPasses = 0
            moreToCome = ((r.result?.outcome as? SyncRound.Outcome.Done)?.pulled ?: 0) >= SyncRound.WRITES_PER_ROUND / 2
        } else if (SyncPoll.ok(r) == true && toursCame && !moreToCome) stillPasses++
        if (r.ended || stillPasses >= STILL_PASSES) following?.cancel()
    }

    /** The sync starts and its triggers watch (once, when the view model is made). */
    fun start() {
        scope.launchSafe("app", "start-up work", io) { engine.loadMarks() } // marks.txt → marks (small file, never throws)
        engine.start()
        // a tour ended: what waited for it comes now
        scope.launchSafe("app", "start-up work") {
            var was = isRecording()
            recording.collect { now -> if (was && !now) engine.request("tour ended"); was = now }
        }
        // on screen, paired, no tour: a pass about every 15 s on My routes / Browser sync, every 30 s elsewhere (SyncPoll.everyMs)
        scope.launchSafe("app", "start-up work") {
            combine(host.screen, recording, engine.state) { (visible, routesScreen), rec, st ->
                SyncPoll.everyMs(visible, st.paired, recording = rec, routesScreen)
            }.distinctUntilChanged().collectLatest { every ->
                if (every <= 0) return@collectLatest
                while (isActive) {
                    val wait = poll.waitMs(clock(), every)
                    when {
                        wait > 0 -> sleep(wait)
                        engine.poll("poll") -> poll.requested(clock())
                        else -> sleep(SyncPoll.BUSY_RECHECK_MS) // a pass runs or waits
                    }
                }
            }
        }
        // My routes / its Planned tab / Settings → Browser sync opened: pull right away (owner 2026-10-30), debounced
        scope.launchSafe("app", "start-up work") {
            var before = SyncPoll.Shown.OTHER
            host.shown.collect { now ->
                val why = SyncPoll.opened(before, now)
                before = now
                val t = clock()
                if (why != null && poll.openDue(t, engine.state.value.paired, recording = isRecording(), busy = engine.busy())) {
                    poll.requested(t)
                    engine.request(why)
                }
            }
        }
    }

    /** A sync pass ended (main thread): the poll counts from here, the spinner stops, what came is handed to the view model. */
    fun onReport(r: SyncReport) {
        val res = r.result
        poll.passEnded(clock(), SyncPoll.ok(r))
        if (following?.isActive == true) followed(r)
        if (awaiting) awaited(r)
        else if (r.manual) { pulling = false; pullTimeout?.cancel() } // pull to refresh: its pass ended (or was skipped)
        if (r.ended) host.ended()
        // Pair during a tour: only the handshake ran – Browser sync / ☰ show "Routes sync after the tour" (State.afterTour)
        // Zuhause / favourites from the browser: read them again (the place menu and the empty search show them)
        if (res?.placesChanged == true) host.placesChanged()
        if (res?.toursChanged == true) host.toursChanged(res.toRoute)
        // a plan from the browser was routed with newer routing data than the phone's: get it now, not after 35 days
        res?.newerData?.takeIf { it.isNotEmpty() }?.let { host.newerData(it) }
        host.passEnded(res?.toursChanged == true)
    }

    companion object {
        /** The longest the pull-to-refresh spinner shows without a report. */
        const val PULL_SPIN_MAX_MS = 30_000L
        /** The longest the quick passes after a pairing go on ([awaitFirst]) – as long as the browser follows the phone's (sync.ts STALL_MS). */
        const val FOLLOW_MAX_MS = 120_000L
        /** So many good passes in a row without a tour after some came: the browser has sent all. */
        const val STILL_PASSES = 2
        /** Between two passes while the first tours are awaited. */
        const val FIRST_MS = 3_000L
        /** … once the ring has ended (Chriss 2026-12-13: never a flood of requests). */
        const val FIRST_SLOW_MS = 10_000L
        /** So many good passes without a tour, the browser there: it has none. */
        const val FIRST_EMPTY_PASSES = 4
    }
}
