package com.onpath.app.ui.sync

import com.onpath.app.plansync.SyncMark
import com.onpath.app.plansync.SyncPoll
import com.onpath.app.sync.SyncRound
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import com.onpath.app.plansync.SyncState
import com.onpath.app.plansync.SyncReport
import com.onpath.app.plansync.SyncPassResult

/**
 * When the browser sync runs while the app is open ([SyncDriver], cleanup piece 4): the triggers the view model wired
 * in its init block, now as behaviour – on the test thread (an unconfined scope), with a clock and a "sleep" the test
 * moves ([wake]). The rules themselves (intervals, debounce) are SyncPollTest's.
 */
class SyncDriverTest {
    @get:Rule val composeState = OwnComposeSnapshot()
    @get:Rule val problems = ProblemsRule()

    private class FakeEngine : SyncEngine {
        override val state = MutableStateFlow(SyncState(paired = true))
        override val marks = MutableStateFlow<Map<String, SyncMark>>(emptyMap())
        val asked = ArrayList<String>()
        val seen = ArrayList<String>()
        var started = 0; var marksLoaded = 0
        var quietNow = false; var busyNow = false
        override fun loadMarks() { marksLoaded++ }
        override fun markSeen(uuid: String) { seen += uuid }
        override fun start() { started++ }
        override fun quiet() = quietNow
        override fun busy() = busyNow
        override fun request(why: String, manual: Boolean) { asked += if (manual) "$why (manual)" else why }
        override fun poll(why: String): Boolean = if (busyNow) false else { asked += why; true }
    }

    private class FakeHost : SyncHost {
        /** Not on screen yet while the view model is made. */
        override val screen = MutableStateFlow(false to false)
        override val shown = MutableStateFlow(SyncPoll.Shown.OTHER)
        val log = ArrayList<String>()
        override fun ended() { log += "ended" }
        override fun placesChanged() { log += "places" }
        override fun toursChanged(toRoute: List<Long>) { log += "tours $toRoute" }
        override fun newerData(tiles: List<String>) { log += "data $tiles" }
        /** My routes opens on a tab / closes, as the view model's screens say it. */
        fun show(s: SyncPoll.Shown) {
            shown.value = s
            screen.value = true to (s != SyncPoll.Shown.OTHER)
        }
    }

    private val engine = FakeEngine()
    private val host = FakeHost()
    private val recording = MutableStateFlow(false)
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    @After fun end() = scope.cancel()

    private var now = 1_000_000L
    /** Who waits, for how long (ms). */
    private val sleepers = ArrayList<Pair<Long, CompletableDeferred<Unit>>>()
    private suspend fun sleep(ms: Long) {
        val d = ms to CompletableDeferred<Unit>()
        sleepers += d
        try { d.second.await() } finally { sleepers -= d }
    }
    private val waits: List<Long> get() = sleepers.map { it.first }
    /** The time the oldest sleeper waits for passes; returns it. */
    private fun wake(): Long {
        val (ms, d) = sleepers.first()
        now += ms
        d.complete(Unit)
        return ms
    }

    private val driver = SyncDriver(engine, host, recording, { recording.value }, scope, Dispatchers.Unconfined, clock = { now }, sleep = ::sleep)

    private fun done(manual: Boolean = false) =
        SyncReport(manual, SyncPassResult(SyncRound.Outcome.Done(pulled = 0, pushed = 0, unreadable = 0)))

    private fun brought() = SyncReport(false, SyncPassResult(SyncRound.Outcome.Done(pulled = 1, pushed = 0, unreadable = 0), toursChanged = true))

    // ---------------- paired from Meine Touren (Chriss 2026-11-30) ----------------

    /** Page open, a later pass brings a tour: the list is read again at once, nobody leaves or pulls. */
    @Test fun aTourThatComesWhileMeineTourenIsOpenIsInTheListAtOnce() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        driver.onReport(done())
        assertTrue("nothing came", host.log.isEmpty())
        wake()
        driver.onReport(brought())
        assertEquals(listOf("tours []"), host.log)
    }

    /** Paired: the spinner runs until the first tours come – the pairing's own pass (it finds nothing yet) does not end it. */
    @Test fun afterPairingTheSpinnerWaitsForTheFirstToursAndAsksEveryFewSeconds() {
        driver.awaitFirst()
        assertTrue(driver.pulling)
        driver.onReport(done(manual = true)) // the pairing's own pass
        assertTrue("the browser has not sent its tours yet", driver.pulling)
        assertEquals(SyncDriver.FIRST_MS, wake())
        assertEquals(listOf("first tours"), engine.asked)
        driver.onReport(brought())
        assertFalse("they are here", driver.pulling)
        assertEquals(listOf("tours []"), host.log)
    }

    /** Variant B (captain 2026-12-03): while the ring waits for the browser's tours the row says „Geplante Touren werden geladen …“ – never „abgeglichen“ beside a ring. */
    @Test fun whileTheRingWaitsForToursTheRowSaysTheyAreComing() {
        assertFalse(driver.awaitingTours)
        driver.awaitFirst()
        assertTrue(driver.awaitingTours)
        driver.onReport(done(manual = true))
        assertTrue("still on their way", driver.awaitingTours && driver.pulling)
        wake()
        driver.onReport(brought())
        assertFalse("here: the ring and the line end together", driver.awaitingTours || driver.pulling)
    }

    /** The browser has no tours: the spinner does not run on for the whole time. */
    @Test fun aBrowserWithoutToursEndsTheWait() {
        engine.state.value = SyncState(paired = true, browser = com.onpath.app.plansync.BrowserLink.CONNECTED)
        driver.awaitFirst()
        repeat(SyncDriver.FIRST_EMPTY_PASSES) { assertTrue(driver.pulling); driver.onReport(done()) }
        assertFalse(driver.pulling)
    }

    /** Not seen yet, its empty passes say nothing; the net under it ends the wait. */
    @Test fun whileTheBrowserIsNotSeenOnlyTheTimeEndsTheWait() {
        engine.state.value = SyncState(paired = true, browser = com.onpath.app.plansync.BrowserLink.WAITING)
        driver.awaitFirst()
        repeat(20) { driver.onReport(done()) }
        assertTrue(driver.pulling)
        var t = 0L
        while (driver.pulling && t < 2 * SyncDriver.PULL_SPIN_MAX_MS) t += wake()
        assertFalse(driver.pulling)
        assertTrue("at most the pull's time", t <= SyncDriver.PULL_SPIN_MAX_MS)
    }

    /** Offline, or a tour records: no spinner that promises something. */
    @Test fun offlineOrDuringATourNothingWaits() {
        driver.awaitFirst()
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Offline)))
        assertFalse(driver.pulling)
        recording.value = true
        driver.awaitFirst()
        assertFalse(driver.pulling)
    }

    // ---------------- just paired: quick passes wherever the app landed (Chriss' first install 2026-12-13) ----------------

    /** Passes asked for while [ms] go by; each ends as [report] says. */
    private fun follow(ms: Long, report: () -> SyncReport): Int {
        val before = engine.asked.size
        var t = 0L
        while (t < ms && waits.isNotEmpty()) {
            val n = engine.asked.size
            t += wake()
            if (engine.asked.size > n) driver.onReport(report())
        }
        return engine.asked.size - before
    }

    /** Landed on the Plan map (a link, the scanner without Meine Touren), where the poll is slow: the browser's tour still comes. */
    @Test fun pairedOnThePlanMapTheBrowsersTourComesWithinSeconds() {
        driver.awaitFirst()
        driver.onReport(done(manual = true)) // the pairing's own pass: the browser has not seen the phone yet
        assertEquals("a pass every few seconds", 2, follow(2 * SyncDriver.FIRST_MS) { done() })
        wake(); driver.onReport(brought())
        assertEquals(listOf("tours []"), host.log)
        follow(60_000) { done() }
        assertTrue("here and nothing more comes: only the Plan map's own poll goes on", waits.isEmpty())
    }

    /** The browser asks its user first, or is slow: the ring ends after its time, the passes go on – two minutes at most. */
    @Test fun aLateBrowserIsStillFollowedAfterTheRingEnded() {
        engine.state.value = SyncState(paired = true, browser = com.onpath.app.plansync.BrowserLink.CONNECTED)
        driver.awaitFirst()
        follow(SyncDriver.PULL_SPIN_MAX_MS) { done() }
        assertFalse("no ring that promises tours for two minutes", driver.pulling || driver.awaitingTours)
        assertEquals("still asking, slower", 3, follow(3 * SyncDriver.FIRST_SLOW_MS) { done() })
        follow(10 * SyncDriver.FOLLOW_MAX_MS) { done() }
        assertTrue("never without end", waits.isEmpty())
        assertEquals("the most one pairing ever asks for (Chriss 2026-12-13: no flood of requests)", 18, engine.asked.size)
    }

    /** One pass without network ends the ring, not the following. */
    @Test fun aPassWithoutNetworkDoesNotEndTheFollowing() {
        driver.awaitFirst()
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Offline)))
        assertFalse(driver.pulling)
        wake()
        assertEquals(listOf("first tours"), engine.asked)
    }

    /** A browser with many tours sends them in batches a minute apart: a full batch is not the end. */
    @Test fun afterAFullBatchTheNextOneIsAwaited() {
        driver.awaitFirst()
        wake()
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Done(pulled = SyncRound.WRITES_PER_ROUND - 1, pushed = 0, unreadable = 0), toursChanged = true)))
        follow(SyncRound.NEXT_BATCH_MS) { done() }
        assertTrue("the second batch is still awaited", waits.isNotEmpty())
    }

    /** Unpaired, or a tour starts: the passes stop; while the server asks for quiet none is asked for. */
    @Test fun unpairedATourOrAQuietServerStopsTheFollowing() {
        driver.awaitFirst()
        engine.quietNow = true
        wake()
        assertTrue("quiet", engine.asked.isEmpty())
        engine.quietNow = false
        recording.value = true
        wake()
        assertTrue("a tour records", engine.asked.isEmpty() && waits.isEmpty())
        recording.value = false
        driver.awaitFirst()
        engine.state.value = SyncState(paired = false)
        wake()
        assertTrue("unpaired", engine.asked.isEmpty() && waits.isEmpty())
    }

    // ---------------- triggers ----------------

    @Test fun atStartTheSyncStarts() {
        driver.start()
        assertEquals(1, engine.started); assertEquals(1, engine.marksLoaded)
        assertTrue("not on screen yet: nothing is asked", engine.asked.isEmpty() && waits.isEmpty())
    }

    /** Chriss 2026-12-13: a tour saved in the browser comes while the app shows the Plan map – every 30 s, not only with Meine Touren. */
    @Test fun onThePlanMapItPollsEvery30Seconds() {
        driver.start()
        driver.onReport(done()) // the pass at the start
        host.show(SyncPoll.Shown.OTHER)
        assertEquals(listOf(SyncPoll.OTHER_MS), waits)
        wake()
        assertEquals(listOf("poll"), engine.asked)
        driver.onReport(brought())
        assertEquals(listOf("tours []"), host.log)
        assertEquals(listOf(SyncPoll.OTHER_MS), waits)
        host.screen.value = false to false
        assertTrue("the app left: nothing", waits.isEmpty())
        host.show(SyncPoll.Shown.OTHER)
        recording.value = true
        assertTrue("a tour records: nothing", waits.isEmpty())
    }

    /** Owner 2026-10-30 / 2026-11-13: a pass right away when My routes opens, then about every 15 s while it is shown. */
    @Test fun myRoutesOpenedPullsAtOnceAndThenPollsEvery15Seconds() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        assertEquals(listOf("my routes opened"), engine.asked)
        assertEquals("the poll counts from that pass", listOf(SyncPoll.BASE_MS), waits)
        wake()
        assertEquals(listOf("my routes opened", "poll"), engine.asked)
        assertEquals(listOf(SyncPoll.BASE_MS), waits)
        wake()
        assertEquals(3, engine.asked.size)
    }

    @Test fun leavingMyRoutesSlowsThePoll() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_DONE)
        assertEquals(1, waits.size)
        host.show(SyncPoll.Shown.OTHER)
        assertEquals("the Plan map's pace from the last pass on", listOf(SyncPoll.OTHER_MS), waits)
        assertEquals(listOf("my routes opened"), engine.asked)
    }

    @Test fun theAppInTheBackgroundPollsNothing() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        host.screen.value = false to true // My routes still open, the app left
        assertTrue(waits.isEmpty())
    }

    /** One pass at a time: the poll looks again a little later while one runs or waits. */
    @Test fun aPollWhileAPassRunsLooksAgainLater() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        engine.busyNow = true
        wake()
        assertEquals(listOf("my routes opened"), engine.asked)
        assertEquals(listOf(SyncPoll.BUSY_RECHECK_MS), waits)
        engine.busyNow = false
        wake()
        assertEquals(listOf("my routes opened", "poll"), engine.asked)
    }

    /** A pass that did not reach the server doubles the interval; one that did resets it. */
    @Test fun aFailedPassBacksOffAndAGoodOneResets() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        driver.onReport(SyncReport(manual = false, result = null, error = true))
        wake() // the 15 s it slept already: not due yet, 30 s count from the failed pass
        assertEquals(listOf("my routes opened"), engine.asked)
        assertEquals(listOf(SyncPoll.BASE_MS), waits)
        wake()
        assertEquals(listOf("my routes opened", "poll"), engine.asked)
        assertEquals(listOf(2 * SyncPoll.BASE_MS), waits)
        driver.onReport(done())
        wake()
        assertEquals(listOf(SyncPoll.BASE_MS), waits)
    }

    /**
     * Chriss 2026-12-13 („wenn ich meine Touren öffne, dann checkt das Handy immer“): a tour runs (or is paused – it still
     * records), My routes is opened → a pass at once and then every 15 s while it stays open; back to the map → nothing more.
     */
    @Test fun duringATourMyRoutesPullsAtOnceAndEvery15SecondsAndNothingElseDoes() {
        recording.value = true
        driver.start()
        host.show(SyncPoll.Shown.OTHER)
        assertTrue("navigating: no poll, nothing waits for one", engine.asked.isEmpty() && waits.isEmpty())
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        assertEquals(listOf("my routes opened"), engine.asked)
        driver.onReport(done())
        assertEquals(SyncPoll.BASE_MS, wake())
        assertEquals(listOf("my routes opened", "poll"), engine.asked)
        host.show(SyncPoll.Shown.OTHER)
        assertTrue("My routes closed: nothing more during the tour", waits.isEmpty())
    }

    /** On the way only the ⟳ / pull and My routes ask (Chriss 2026-12-06, 2026-12-13); what waited comes when the tour ends. */
    @Test fun duringATourTheManualSyncIsAskedAndItsEndAsksOnce() {
        recording.value = true
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        engine.asked.clear()
        driver.pull()
        assertTrue("the ⟳ during a tour: the spinner until its pass ends", driver.pulling)
        assertEquals(listOf("pulled (manual)"), engine.asked)
        driver.onReport(SyncReport(true, null))
        assertFalse(driver.pulling)
        engine.asked.clear()
        recording.value = false
        assertEquals("tour ended", engine.asked.first())
        assertEquals("…and the poll takes up while My routes is shown", 1, waits.size)
    }

    /** A tour spent on the other screens, nothing synced and nothing known to wait: its end asks all the same (captain 2026-12-13). */
    @Test fun aTourWithoutAnySyncStillAsksAtItsEnd() {
        recording.value = true
        driver.start()
        host.show(SyncPoll.Shown.OTHER)
        assertTrue(engine.asked.isEmpty())
        assertFalse(engine.state.value.afterTour)
        recording.value = false
        assertEquals("tour ended", engine.asked.first())
    }

    @Test fun unpairedNothingIsAsked() {
        engine.state.value = SyncState(paired = false)
        driver.start()
        host.show(SyncPoll.Shown.SYNC_PAGE)
        driver.pull()
        assertTrue(engine.asked.isEmpty()); assertTrue(waits.isEmpty()); assertFalse(driver.pulling)
        // paired now (the code was scanned on this page): the poll starts
        engine.state.value = SyncState(paired = true)
        assertEquals(listOf("poll"), engine.asked)
    }

    /** The pass on open is debounced: the tab chosen right after opening asks for no second one; later it does. */
    @Test fun openingTwiceInARowAsksOnce() {
        driver.start()
        host.show(SyncPoll.Shown.ROUTES_DONE)
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        assertEquals(listOf("my routes opened"), engine.asked)
        host.show(SyncPoll.Shown.ROUTES_DONE)
        now += SyncPoll.OPEN_DEBOUNCE_MS
        host.show(SyncPoll.Shown.ROUTES_PLANNED)
        assertEquals(listOf("my routes opened", "planned tab"), engine.asked)
        engine.busyNow = true
        now += SyncPoll.OPEN_DEBOUNCE_MS
        host.show(SyncPoll.Shown.SYNC_PAGE)
        assertEquals("a pass runs already: none asked on top", 2, engine.asked.size)
    }

    // ---------------- pull to refresh ----------------

    @Test fun pullAsksForAPassAndSpinsUntilItsReport() {
        driver.start()
        driver.pull()
        assertTrue(driver.pulling)
        assertEquals(listOf("pulled (manual)"), engine.asked)
        driver.onReport(done(manual = false)) // another pass ended meanwhile: not this one's
        assertTrue(driver.pulling)
        driver.onReport(done(manual = true))
        assertFalse(driver.pulling)
        assertTrue("its net is gone too", waits.isEmpty())
    }

    /** Never a spinner that stays: a pass that hangs in the network ends it after [SyncDriver.PULL_SPIN_MAX_MS]. */
    @Test fun thePullSpinnerEndsByItselfWhenNoReportComes() {
        driver.start()
        driver.pull()
        driver.pull() // pulled again while it spins: one net
        assertEquals(listOf(SyncDriver.PULL_SPIN_MAX_MS), waits)
        wake()
        assertFalse(driver.pulling)
    }

    @Test fun whileTheServerAskedForQuietAPullAsksNothing() {
        driver.start()
        engine.quietNow = true
        driver.pull()
        assertFalse(driver.pulling); assertTrue(engine.asked.isEmpty())
    }

    // ---------------- a pass's report ----------------

    @Test fun whatAPassBroughtIsHandedToTheViewModel() {
        driver.onReport(done())
        assertTrue("nothing came: nothing read again", host.log.isEmpty())
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Done(2, 0, 0), toRoute = listOf(7L, 9L),
            toursChanged = true, newerData = listOf("E10_N45"), placesChanged = true)))
        assertEquals(listOf("places", "tours [7, 9]", "data [E10_N45]"), host.log)
    }

    /** Zuhause / favourites from the browser alone: the kept places are read again, My routes is not. */
    @Test fun keptPlacesFromTheBrowserAreReadAgainWithoutTheList() {
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Done(1, 0, 0), placesChanged = true)))
        assertEquals(listOf("places"), host.log)
    }

    @Test fun thePairingEndedInTheBrowserIsSaid() {
        driver.onReport(SyncReport(manual = false, result = null, ended = true))
        assertEquals(listOf("ended"), host.log)
    }

    // ---------------- marks ----------------

    @Test fun openingAMarkedRouteTakesItsMarkAndOnlyThen() {
        engine.marks.value = mapOf("u-1" to SyncMark.NEW)
        driver.markSeen("")
        driver.markSeen("u-2")
        assertTrue(engine.seen.isEmpty())
        driver.markSeen("u-1")
        assertEquals(listOf("u-1"), engine.seen)
        assertEquals(engine.marks.value, driver.marks.value)
    }
}
