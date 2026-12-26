package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

/**
 * The order of the map areas (owner Chriss 2026-12-09 „Alle Tage, mit Vorrang“): 1. the own position, 2. the open plan – the
 * open day of a trip, 3. the trip's other days in day order from the open one (12, 13 … 33, then 1 … 11), 4. other saved and
 * browser tours. MD-11 stays: every day still loads, only the order changes. Field case Pixel 7 2026-12-09: the own area
 * waited 113 s behind a 146-area join of a 33-day trip.
 */
class MapsLoadOrderTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var data: File

    /** A 33-day trip, one area per day (day n = [days][n - 1]); day 12 is open. */
    private val days = (1..33).map { CellId(500 + it, 361) }
    private val open = 12
    private val own = CellId(400, 300) // the own position: far from the trip
    private val saved = listOf(CellId(600, 361), CellId(601, 361))
    private val browser = listOf(CellId(610, 361), CellId(611, 361))
    /** The rule: open day, the days after it, then those before it. */
    private val tripOrder = days.subList(open - 1, days.size) + days.subList(0, open - 1)
    private val expected = listOf(own) + tripOrder + saved + browser

    @Volatile private var online = false

    @Before fun setUp() {
        server = FakeDoorman(tmp.newFolder("server")); data = tmp.newFolder("data")
        expected.forEach { server.publish(it, "v1") }
        server.buildPolls = 0
    }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun waitFor(what: String, timeoutMs: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) { if (System.currentTimeMillis() > end) fail("timeout waiting for $what – log ${server.log}"); Thread.sleep(20) }
    }
    private fun cells(batchMs: Long = MapCells.BATCH_MS, maxBatchMs: Long = MapCells.MAX_BATCH_MS, ownFirstMinMs: Long = CellLoadOrder.OWN_FIRST_MIN_MS, dir: File = data, packages: Boolean = false, on: CoroutineScope = scope) = MapCells(CellStore(dir),
        CellApi(server.url, server.key, "0.8.0", 2000, 2000),
        object : NetworkStatus { override fun connected() = online; override fun unmetered() = true }, on, "0.8.0",
        pollDelayMs = { 30L }, backgroundPollMs = 30L, batchMs = batchMs, maxBatchMs = maxBatchMs, regionPackages = packages, ownFirstMinMs = ownFirstMinMs)

    /**
     * What the app asks while the worker cannot send (offline, or busy in a long join): the saved and browser tours first
     * (sync at the start), then the trip's day 12 is opened (MultiDaySlice.loadAllMaps → MapDataFlow.loadTourMaps; its plan's
     * corridor is day 12), then the own position.
     */
    private fun askAsTheAppDoes(mc: MapCells) {
        mc.browserTours((saved + browser).toSet(), emptySet())
        mc.request(saved, CellReason.CORRIDOR, ownPoint = false)
        mc.request(browser, CellReason.CORRIDOR, ownPoint = false)
        mc.tourCells = days.toSet()
        mc.request(tripOrder, CellReason.CORRIDOR, ownPoint = false)
        mc.prefer(tripOrder)
        mc.keepCorridor(listOf(days[open - 1])) // the open day is the plan
        mc.request(listOf(own), CellReason.POINT)
    }

    @Test fun theServerIsAskedInTheOrderOfTheRule() {
        val mc = cells()
        mc.start()
        askAsTheAppDoes(mc)
        online = true; mc.networkChanged()
        waitFor("every area asked for") { server.requestCalls.flatten().toSet().containsAll(expected.map { it.id }) }
        val asked = server.requestCalls.flatten().distinct()
        assertEquals("request order: own, day 12 … 33, 1 … 11, then the other tours", expected.map { it.id }, asked)
        waitFor("every area downloaded") { expected.all { c -> server.log.any { it.contains("/cells/${c.path}/manifest") } } }
        val loaded = expected.sortedBy { c -> server.log.indexOfFirst { it.contains("/cells/${c.path}/manifest") } }
        assertEquals("download order", expected, loaded)
        waitFor("all on the phone (MD-11: no day dropped)") { expected.all { mc.state(it) == CellState.Ready("v1") } }
    }

    /**
     * The field case: the own area and the open day are on the map as soon as they are downloaded – they do not wait in a
     * batch for the trip's other days (here still being built on the server; the batch window is a minute).
     */
    @Test fun theOwnAreaAndTheOpenDayAreJoinedWithoutWaitingForTheRest() {
        (tripOrder.drop(1) + saved + browser).forEach { server.held[it.id] = "hour" to null }
        val mc = cells(batchMs = 60_000, maxBatchMs = 60_000)
        mc.start()
        askAsTheAppDoes(mc)
        online = true; mc.networkChanged()
        waitFor("own area and open day on the map", timeoutMs = 15_000) {
            mc.state(own) == CellState.Ready("v1") && mc.state(days[open - 1]) == CellState.Ready("v1")
        }
        assertTrue("the rest still waits on the server", (tripOrder.drop(1) + saved + browser).none { mc.state(it) is CellState.Ready })
        // and the rest still comes (MD-11)
        server.held.clear()
        waitFor("the rest of the trip downloaded", timeoutMs = 20_000) {
            (tripOrder.drop(1) + saved + browser).all { c -> server.log.any { it.contains("/cells/${c.path}/manifest") } }
        }
    }

    /**
     * Owner 2026-12-25 („Ja, so bauen“): the own area is on the map as soon as it is downloaded, its neighbours and region packages
     * come together in one more join – when they take longer than that join. When everything is quick there is one join, as before.
     * The app ending between the two joins loses neither the own area nor what is still to come.
     */
    @Test fun theOwnAreaIsOnTheMapFirstAndItsNeighboursFollowTogether() {
        val near = listOf(CellId(401, 300), CellId(400, 301), CellId(401, 301))
        val all = near + own
        near.forEach { server.publish(it, "v1") }
        val packs = CellId.packagesFor(all).toSet().onEach { server.publishPackage(it, "v1") }
        online = true
        for ((slow, joins) in listOf(true to 2, false to 1)) {
            server.slowMs = if (slow) 30L else 0L
            val dir = tmp.newFolder("near-$slow")
            val mc = cells(ownFirstMinMs = if (slow) 0L else CellLoadOrder.OWN_FIRST_MIN_MS, dir = dir, packages = true)
            val seen = java.util.Collections.synchronizedList(ArrayList<Pair<Set<CellId>, Boolean>>())
            val pace = java.util.Collections.synchronizedList(ArrayList<Int>()) // the joining thread's priority, per join
            scope.launch(Dispatchers.Unconfined) { mc.generation.collect { if (it > 0) pace += Thread.currentThread().priority } }
            scope.launch(Dispatchers.Unconfined) { mc.generation.collect { if (it > 0) seen += mc.installed.value.map { c -> c.id }.toSet() to mc.ownAreaComing() } }
            mc.start()
            assertFalse("nothing asked for", mc.ownAreaComing())
            mc.request(listOf(own), CellReason.POINT)
            assertTrue("routing data gives way to the own area", mc.ownAreaComing())
            mc.request(near, CellReason.NEAR, ownPoint = false)
            waitFor("all on the map") { all.all { mc.state(it) == CellState.Ready("v1") } && mc.packages.value.map { it.id }.toSet().containsAll(packs) }
            assertEquals("slow network $slow: ${seen.toList()}", joins, seen.size)
            assertEquals(if (slow) setOf(own) else all.toSet(), seen.first().first)
            assertTrue("the own area is here: nothing gives way any more", seen.none { it.second })
            assertEquals("the own area joins at full pace, what comes behind it gives way to the map", if (slow) listOf(5, 4) else listOf(5), pace.toList())
        }
        // the app ends between the two joins and starts without a network: the own area is there, the rest comes with the network
        server.slowMs = 200L
        val dir = tmp.newFolder("ended"); val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val before = cells(ownFirstMinMs = 0L, dir = dir, packages = true, on = first)
        before.start()
        before.request(listOf(own), CellReason.POINT); before.request(near, CellReason.NEAR, ownPoint = false)
        waitFor("the first join") { before.state(own) == CellState.Ready("v1") }
        // a dead process writes nothing more: its running download breaks off and its worker is gone before the next start opens the folder
        online = false; server.cutAfter = 0L
        runBlocking { first.coroutineContext.job.cancelAndJoin() }; server.cutAfter = null
        assertEquals("ended between the joins", listOf(own), before.installed.value.map { it.id })
        val after = cells(ownFirstMinMs = 0L, dir = dir, packages = true)
        after.start()
        assertTrue("usable at once, without a network", after.state(own) == CellState.Ready("v1") && after.hasDetailedMap(own.center) && after.mapDir() != null)
        assertTrue("the rest is still wanted", near.all { after.state(it) != CellState.None && after.state(it) !is CellState.Ready })
        server.slowMs = 0L; online = true; after.networkChanged()
        waitFor("the rest after the restart") { all.all { after.state(it) == CellState.Ready("v1") } && after.packages.value.map { it.id }.toSet().containsAll(packs) }
    }
}
