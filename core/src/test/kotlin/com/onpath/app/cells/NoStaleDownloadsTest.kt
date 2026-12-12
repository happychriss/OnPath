package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * CORE FEATURE "no stale or unexpected downloads": the corridor regions of a long route planned once must not stay in
 * cells/requests.json and download again after every app start. Corridor requests belong to the current plan; the queue is revalidated at start and right before each download;
 * finished cells are joined in one generation.
 */
class NoStaleDownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val c = CellId(545, 361)
    private val d = CellId(546, 361)

    private class Net(@Volatile var connected: Boolean = true, @Volatile var unmetered: Boolean = true) : NetworkStatus {
        override fun connected() = connected
        override fun unmetered() = unmetered
    }

    @Before fun setUp() { server = FakeDoorman(tmp.newFolder("server")) }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun api() = CellApi(server.url, server.key, "0.8.0", 2000, 2000)

    private fun waitFor(what: String, timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("timeout waiting for $what")
            Thread.sleep(20)
        }
    }

    private fun cells(net: NetworkStatus = Net(), data: File = tmp.newFolder("data"), freshMs: Long = MapCells.FRESH_MS,
                      start: Boolean = true) =
        MapCells(CellStore(data), api(), net, scope, "0.8.0", pollDelayMs = { 30L }, backgroundPollMs = 30L, freshMs = freshMs, regionPackages = false)
            .also { if (start) it.start() }

    private fun queueFile(mc: MapCells) = File(mc.store.root, "requests.json")
    private fun queued(mc: MapCells): Set<String> = queueFile(mc).takeIf { it.isFile }?.let { f ->
        val arr = JSONObject(f.readText()).getJSONArray("cells"); (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
    } ?: emptySet()

    private fun fetched(cell: CellId) = server.log.any { it.contains("/cells/${cell.path}/manifest") || it.contains("/files/cells/f2/${cell.path}/") }

    /** Plan changed (new route, undo): corridor regions the new route does not need are dropped – never downloaded. */
    @Test fun corridorFollowsThePlan() {
        listOf(a, b, c).forEach { server.publish(it, "v1") }; server.buildPolls = 1_000_000
        val mc = cells()
        mc.keepCorridor(listOf(a, b, c))
        assertEquals(listOf(a, b, c), mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false))
        waitFor("building") { mc.state(b) is CellState.Building }
        assertEquals(listOf(b, c), mc.keepCorridor(listOf(a))) // the new route passes only a
        assertEquals(setOf(a.id), queued(mc))
        assertEquals(CellState.None, mc.state(b))
        server.buildPolls = 0
        waitFor("a loaded") { mc.state(a) == CellState.Ready("v1") }
        Thread.sleep(200)
        assertFalse("b never downloaded", fetched(b)); assertFalse("c never downloaded", fetched(c))
        assertEquals(listOf(a), mc.installed.value.map { it.id })
    }

    /**
     * A status round that is out at the server while the plan drops a cell must not bring it back: its answer ("building")
     * counts only for cells still asked for (CI 48207852483: b was Building again after keepCorridor). No clock: the
     * server holds the round's answer until the plan changed; the next round's question says the held one was applied.
     */
    @Test fun aRoundAnsweredAfterThePlanDroppedACellLeavesItDropped() {
        listOf(a, b).forEach { server.publish(it, "v1") }; server.buildPolls = 1_000_000
        val mc = cells()
        mc.keepCorridor(listOf(a, b))
        mc.request(listOf(a, b), CellReason.CORRIDOR, ownPoint = false)
        waitFor("building") { mc.state(b) is CellState.Building }
        val atServer = CountDownLatch(1); val go = CountDownLatch(1); val next = CountDownLatch(1)
        server.onStatus = { if (atServer.count > 0) { atServer.countDown(); go.await(10, TimeUnit.SECONDS) } else next.countDown() }
        assertTrue("a round asks the server", atServer.await(10, TimeUnit.SECONDS))
        assertEquals(listOf(b), mc.keepCorridor(listOf(a)))
        go.countDown()
        assertTrue("the next round came: the held answer was applied", next.await(10, TimeUnit.SECONDS))
        assertEquals(CellState.None, mc.state(b))
        assertEquals(setOf(a.id), queued(mc))
    }

    /** Clear / long-route question / Cancel / not routed: no corridor at all; the user's point stays. */
    @Test fun planWithoutRouteDropsTheWholeCorridorButNotPoints() {
        server.buildPolls = 1_000_000
        val mc = cells(Net(connected = false))
        mc.request(listOf(d), CellReason.POINT)
        mc.request(listOf(a, b), CellReason.CORRIDOR, ownPoint = false)
        mc.request(listOf(b), CellReason.POINT) // b is also the user's point now: it stays
        assertEquals(listOf(a), mc.keepCorridor(emptyList()))
        assertEquals(setOf(b.id, d.id), queued(mc))
    }

    /**
     * A running corridor download stops when the plan no longer needs it (installed cells stay). No clock: [b] is a sentinel –
     * the worker is serial, so once b's first file is asked for, the worker is done with a; from the plan change on, a is never
     * downloaded anew (it was: 400 ms of real waiting, red twice on slow runners 2026-12-06 – the request the worker had sent
     * just before the change landed after the count, see [aRequestAlreadySentWhenThePlanDropsTheCellIsNeitherInstalledNorRepeated]).
     */
    @Test fun runningCorridorDownloadStops() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        server.cutAfter = null
        val mc = cells()
        mc.keepCorridor(listOf(a))
        // slow the download: the server cuts it, the worker retries – meanwhile the plan changes
        server.cutAfter = 10
        mc.request(listOf(a), CellReason.CORRIDOR, ownPoint = false)
        waitFor("downloading") { server.log.any { it.contains("/files/") } }
        mc.keepCorridor(emptyList())
        val n = server.log.size
        server.cutAfter = null
        mc.request(listOf(b), CellReason.POINT)
        waitFor("b loaded") { mc.state(b) == CellState.Ready("v1") }
        val firstB = server.log.indexOfFirst { it.contains("/files/cells/f2/${b.path}/") }
        val aAfter = server.log.withIndex().filter { (i, l) -> i >= n && l.contains("/files/cells/f2/${a.path}/") }
        // the one request the worker may have sent just before the change (its check passed, the server logs it a moment later)
        // is all there may be – nothing once the worker went on to b
        assertTrue("no new download of a after the plan dropped it: $aAfter", aAfter.size <= 1 && aAfter.all { it.index < firstB })
        assertEquals(listOf(b), mc.installed.value.map { it.id })
        assertFalse(a.id in queued(mc))
    }

    /**
     * Why [runningCorridorDownloadStops] was red on slow runners, forced without sleeps: the plan drops a exactly between the
     * worker's last check before a file ([MapCells] `queued(c)` / `stillAllowed`, which asks the network status under
     * „Karten nur im WLAN“) and its HTTP request. The request goes out (it was decided before the change) and lands after the
     * test's count; the app's answer is right – the cut file is not tried again, a is not installed, the queue holds nothing.
     */
    @Test fun aRequestAlreadySentWhenThePlanDropsTheCellIsNeitherInstalledNorRepeated() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val armed = java.util.concurrent.atomic.AtomicBoolean(true)
        val nAtDropBox = java.util.concurrent.atomic.AtomicInteger(-1)
        lateinit var mc: MapCells
        val net = object : NetworkStatus {
            override fun connected() = true
            override fun unmetered(): Boolean {
                // asked from the check right before a file's request (stillAllowed – found on the stack, no count of asks): only
                // there the plan changes
                val fromCheck = Thread.currentThread().stackTrace.any { it.methodName.startsWith("stillAllowed") }
                if (fromCheck && mc.state(a) is CellState.Downloading && armed.compareAndSet(true, false)) { mc.keepCorridor(emptyList()); nAtDropBox.set(server.log.size) }
                return true
            }
        }
        mc = cells(net, start = false)
        mc.wifiOnly = true // the check before each file asks the network status
        mc.start()
        mc.keepCorridor(listOf(a))
        server.cutAfter = 10
        mc.request(listOf(a), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the plan dropped a inside the worker's check") { !armed.get() }
        server.cutAfter = null
        mc.request(listOf(b), CellReason.POINT)
        waitFor("b loaded") { mc.state(b) == CellState.Ready("v1") }
        val aAfter = server.log.drop(nAtDropBox.get()).filter { it.contains("/files/cells/f2/${a.path}/") }
        // exactly the one request decided before the change – what the old 400 ms count saw as „another download“ – and no retry
        assertEquals("the one request already decided, no retry: $aAfter", 1, aAfter.size)
        assertTrue(mc.installed.value.none { it.id == a })
        assertFalse(a.id in queued(mc))
    }

    /**
     * BUG (check-then-act, found 2026-11-20 as the rare runner failure of [runningCorridorDownloadStops]): the worker
     * takes its list of requests, THEN the plan drops the corridor cell, THEN the worker starts the download from its
     * stale list. The progress check ([MapCells] `queued(c)`) fires only every 256 KB, so a small cell was downloaded
     * and installed although the plan no longer needed it. Forced without sleeps: the network status is asked by the
     * worker right after it took its list ([MapCells.allowed]) – there the "plan change" happens.
     */
    @Test fun planDropsTheCellBetweenTheWorkersListAndItsDownload() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val hookArmed = java.util.concurrent.atomic.AtomicBoolean(true)
        val asks = java.util.concurrent.atomic.AtomicInteger()
        lateinit var mc: MapCells
        val net = object : NetworkStatus {
            override fun connected() = true
            override fun unmetered(): Boolean {
                // the worker holds its list with a and is about to download it: only now the plan changes
                // 1st ask: the round that learned "ready" (anyReadyAllowed); 2nd: the next round's list → download
                if (mc.state(a) is CellState.Downloading && asks.incrementAndGet() == 2 && hookArmed.compareAndSet(true, false)) mc.keepCorridor(emptyList())
                return true
            }
        }
        mc = cells(net, start = false)
        mc.start()
        mc.keepCorridor(listOf(a))
        mc.request(listOf(a), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the plan change happened inside the worker's round") { !hookArmed.get() }
        // b is a sentinel: the worker is serial, so b is ready only after its round with a is over
        mc.request(listOf(b), CellReason.POINT)
        waitFor("b loaded") { mc.state(b) == CellState.Ready("v1") }
        assertFalse("a never downloaded", server.log.any { it.contains("/files/cells/f2/${a.path}/") })
        assertEquals(CellState.None, mc.state(a))
        assertEquals(listOf(b), mc.installed.value.map { it.id })
        assertTrue(queued(mc).isEmpty())
    }

    /**
     * München → Hilden on the Pixel 8 (2026-11-29): 16 corridor areas asked for at 19:44:33 were sent to the server only when
     * the 29 before them were down (19:49) – no build started, no size known, the window said „wird vorbereitet“ meanwhile.
     */
    @Test fun newRequestsAreSentBeforeTheNextDownloadNotAfterTheWholeQueue() {
        listOf(a, b, c, d).forEach { server.publish(it, "v1") }; server.buildPolls = 0
        lateinit var mc: MapCells
        val added = java.util.concurrent.atomic.AtomicBoolean(false)
        val net = object : NetworkStatus {
            override fun connected(): Boolean { // the worker's round after the first download began
                if (fetched(a) && added.compareAndSet(false, true)) mc.request(listOf(d), CellReason.CORRIDOR, ownPoint = false)
                return true
            }
            override fun unmetered() = true
        }
        mc = cells(net, start = false)
        mc.start()
        mc.keepCorridor(listOf(a, b, c, d))
        mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
        waitFor("all loaded") { listOf(a, b, c, d).all { mc.state(it) == CellState.Ready("v1") } }
        val asked = server.log.withIndex().filter { it.value == "POST /v1/cells/request" }.getOrNull(1)?.index ?: -1 // the log has no ids
        val last = server.log.indexOfFirst { it.contains("/cells/${c.path}/manifest") }
        assertTrue("asked at $asked, the third download began at $last: ${server.log}", asked in 0 until last)
    }

    /**
     * App start: corridor requests from an old plan wait for the restored plan's route – not sent, not
     * downloaded; dropped when the plan has no route. Point requests older than a day go; fresh ones and refreshes of
     * installed areas stay.
     */
    @Test fun restartRevalidatesTheSavedQueue() {
        listOf(a, b, c, d).forEach { server.publish(it, "v1") }; server.buildPolls = 0
        val data = tmp.newFolder("data")
        val root = File(data, "cells").apply { mkdirs() }
        val now = System.currentTimeMillis()
        fun e(id: CellId, reason: String, at: Long) = JSONObject().put("id", id.id).put("reason", reason).put("own", false).put("at", at).put("mobileOk", false)
        File(root, "requests.json").writeText(JSONObject().put("cells", JSONArray(listOf(
            e(a, "CORRIDOR", now - 3600_000), e(b, "CORRIDOR", now - 3600_000),
            e(c, "POINT", now - 25 * 3600_000L),   // yesterday's point: nobody waits
            e(d, "NEAR", now - 60_000),             // a few minutes ago: still loads
        ))).toString())
        val mc = cells(data = data)
        waitFor("fresh near request loads") { mc.state(d) == CellState.Ready("v1") }
        Thread.sleep(300)
        assertFalse("corridor not sent before the plan says so", server.log.any { it.startsWith("POST") && (it.contains(a.id) || it.contains(b.id)) })
        listOf(a, b, c).forEach { assertFalse("$it not downloaded", fetched(it)) }
        assertFalse(c.id in queued(mc))
        assertEquals(CellState.None, mc.state(a))
        // the restored plan's route passes a only (or has no route → both go)
        assertEquals(listOf(b), mc.keepCorridor(listOf(a)))
        waitFor("a loads for the restored plan") { mc.state(a) == CellState.Ready("v1") }
        assertFalse(fetched(b))
        assertTrue(queued(mc).isEmpty())
    }

    /** Long route, Cancel, restart → nothing loads, the queue is empty. */
    @Test fun longRouteCancelledThenRestartLoadsNothing() {
        listOf(a, b, c).forEach { server.publish(it, "v1") }; server.buildPolls = 1_000_000
        val data = tmp.newFolder("data")
        val first = cells(Net(connected = false), data)
        first.keepCorridor(listOf(a, b, c))
        first.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
        assertEquals(3, queued(first).size)
        // restart: the restored plan is too long → the question → no route → empty corridor
        val second = cells(Net(), data)
        Thread.sleep(200)
        assertFalse(server.log.any { it.startsWith("POST") })
        second.keepCorridor(emptyList())
        assertTrue(queued(second).isEmpty())
        server.buildPolls = 0
        Thread.sleep(300)
        listOf(a, b, c).forEach { assertFalse(fetched(it)) }
    }

    /** Right before each download: a point request that no longer belongs to a point / search / position is dropped. */
    @Test fun pointNoLongerWantedIsNotDownloaded() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.buildPolls = 0
        val mc = cells(freshMs = 0, start = false)
        mc.relevance = object : MapCells.Relevance {
            override fun waiting() = setOf(b)
            override fun stillNear(c: CellId) = false
        }
        mc.start()
        mc.request(listOf(a), CellReason.POINT)
        mc.request(listOf(b), CellReason.NEAR, ownPoint = false)
        waitFor("b, waited for, loads") { mc.state(b) == CellState.Ready("v1") }
        Thread.sleep(200)
        assertFalse(fetched(a))
        assertEquals(CellState.None, mc.state(a))
        assertTrue(queued(mc).isEmpty())
    }

    /** A refresh of an area deleted meanwhile is dropped. */
    @Test fun refreshOfAnAreaNotOnThePhoneIsDropped() {
        server.publish(a, "v1"); server.buildPolls = 0
        val mc = cells()
        mc.request(listOf(a), CellReason.REFRESH, ownPoint = false)
        waitFor("dropped") { queued(mc).isEmpty() }
        Thread.sleep(200)
        assertFalse(fetched(a))
    }

    /** Few generations: several cells finishing together are joined in ONE store generation. */
    @Test fun cellsFinishingTogetherMakeOneGeneration() {
        listOf(a, b, c).forEach { server.publish(it, "v1") }; server.buildPolls = 1
        val mc = cells()
        val gen0 = mc.generation.value
        mc.request(listOf(a, b, c), CellReason.NEAR, ownPoint = false)
        waitFor("all ready") { listOf(a, b, c).all { mc.state(it) == CellState.Ready("v1") } }
        assertEquals(gen0 + 1, mc.generation.value)
        assertEquals(setOf(a, b, c), mc.installed.value.map { it.id }.toSet())
    }

    /** Never while the user drags the map / sheet: the finished cell is joined when the finger leaves. */
    @Test fun noJoinWhileTheUserDrags() {
        server.publish(a, "v1"); server.buildPolls = 0
        val mc = cells()
        val gen0 = mc.generation.value
        mc.userBusy = true
        mc.request(listOf(a), CellReason.POINT)
        waitFor("downloaded") { mc.state(a) == CellState.Installing && !queued(mc).contains(a.id) }
        Thread.sleep(300)
        assertEquals(gen0, mc.generation.value)
        assertEquals(emptyList<CellId>(), mc.missing(listOf(a))) // not asked again meanwhile
        mc.userBusy = false
        waitFor("joined") { mc.state(a) == CellState.Ready("v1") }
        assertEquals(gen0 + 1, mc.generation.value)
    }

    /**
     * Multi-day tours (docs/design/multi-day-tours.md §7, MD-11): the areas of the trip stay asked for when the plan's corridor
     * changes (a single day planned, another route) and load like any others – no Wi-Fi wait of their own since 2026-11-28.
     */
    @Test fun aMultiDayTourKeepsItsAreas() {
        listOf(a, b, c).forEach { server.publish(it, "v1") }
        // held in the build until keepCorridor below ran (a fast runner would load them first – flake 2026-11-19)
        server.buildPolls = 1_000_000
        val mc = cells(Net(unmetered = false))
        mc.tourCells = setOf(a, b)
        mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
        // the plan is now one day that needs none of them: c (the old plan's corridor) goes, the tour's stay
        assertEquals(listOf(c), mc.keepCorridor(emptyList()))
        assertEquals(setOf(a.id, b.id), queued(mc))
        server.buildPolls = 0
        waitFor("the tour's areas loaded on mobile data") { mc.state(a) == CellState.Ready("v1") && mc.state(b) == CellState.Ready("v1") }
    }

    /** Settings → Offline maps: what waits is visible; "Cancel all" drops the queue, installed maps stay. */
    @Test fun waitingIsVisibleAndCancelAllDropsIt() {
        server.publish(a, "v1"); server.publish(b, "v1"); server.publish(c, "v1"); server.buildPolls = 0
        val mc = cells()
        mc.request(listOf(c), CellReason.POINT)
        waitFor("c installed") { mc.state(c) == CellState.Ready("v1") }
        val net = Net(unmetered = false)
        val mc2 = cells(net, mc.store.dataDir)
        mc2.wifiOnly = true
        mc2.request(listOf(a, b), CellReason.NEAR, ownPoint = false)
        waitFor("waiting for wifi") { mc2.state(a) is CellState.WaitingForWifi && mc2.state(b) is CellState.WaitingForWifi }
        val w = mc2.waiting()
        assertEquals(2, w.regions); assertEquals(2000L, w.knownBytes)
        assertEquals(setOf(a, b), mc2.cancelAll().toSet())
        assertEquals(0, mc2.waiting().regions)
        assertTrue(queued(mc2).isEmpty())
        assertEquals(listOf(c), mc2.installed.value.map { it.id })
    }
}
