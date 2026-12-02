package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The other days of a trip load in the background by themselves: after the service's 45 minutes, after the app was ended (captain 2026-11-29). */
class TripMapsGoOnTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = CellId(543, 361); private val b = CellId(544, 361); private val c = CellId(545, 361)
    private lateinit var data: File

    @Before fun setUp() {
        server = FakeDoorman(tmp.newFolder("server")); data = tmp.newFolder("data")
        listOf(a, b, c).forEach { server.publish(it, "v1") }; server.buildPolls = 0
    }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) { if (System.currentTimeMillis() > end) fail("timeout waiting for $what"); Thread.sleep(20) }
    }
    private fun cells(unmetered: () -> Boolean = { true }) = MapCells(CellStore(data), CellApi(server.url, server.key, "0.8.0", 2000, 2000),
        object : NetworkStatus { override fun connected() = true; override fun unmetered() = unmetered() }, scope, "0.8.0",
        pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false)
    private fun manifest(x: CellId) = server.log.indexOfFirst { it.contains("/cells/${x.path}/manifest") }

    @Test fun theOpenedDayGoesFirstThenTheRestInItsOrder() {
        server.buildPolls = 1_000_000
        val mc = cells()
        mc.tourCells = setOf(a, b, c)
        mc.start()
        mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
        waitFor("building") { listOf(a, b, c).all { mc.state(it) is CellState.Building } }
        mc.prefer(listOf(c, b)) // another day was opened
        server.buildPolls = 0
        waitFor("all there") { listOf(a, b, c).all { mc.state(it) == CellState.Ready("v1") } }
        assertTrue("${server.log}", manifest(c) < manifest(b) && manifest(b) < manifest(a))
    }

    @Test fun afterTheServicesTimeTheyGoOnWithTheNextLookAtTheApp() {
        server.buildPolls = 1_000_000
        val mc = cells()
        mc.tourCells = setOf(a, b)
        mc.start()
        mc.request(listOf(a, b), CellReason.CORRIDOR, ownPoint = false)
        waitFor("building") { mc.state(b) is CellState.Building }
        mc.setForeground(false); mc.loadInBackground = false // the service's 45 minutes are over
        Thread.sleep(300)
        server.buildPolls = 0
        val n = server.log.size
        Thread.sleep(400)
        assertTrue("nothing is asked while neither the app nor the service runs", server.log.size - n <= 1)
        mc.setForeground(true)
        waitFor("goes on by itself") { listOf(a, b).all { mc.state(it) == CellState.Ready("v1") } }
    }

    @Test fun theAppEndedInBetweenTheyGoOnAtTheNextStart() {
        server.buildPolls = 1_000_000
        val first = cells()
        first.tourCells = setOf(a, b)
        first.start()
        first.request(listOf(a, b), CellReason.CORRIDOR, ownPoint = false)
        waitFor("building") { first.state(b) is CellState.Building }
        // the app ended: its worker is really gone (a cancelled one goes on for a moment, and two in one folder disturb each other – red 8 of 60, 2026-11-30)
        val old = scope.coroutineContext[kotlinx.coroutines.Job]!!
        kotlinx.coroutines.runBlocking { old.cancel(); old.children.forEach { it.join() } }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        server.buildPolls = 0
        val next = cells()
        next.tourCells = setOf(a, b) // MultiDaySlice.start, from the kept ids
        next.start()
        next.keepCorridor(emptyList()) // no plan open: the trip's areas stay asked for
        waitFor("loaded after the restart") { listOf(a, b).all { next.state(it) == CellState.Ready("v1") } }
        assertEquals(setOf(a, b), next.installed.value.map { it.id }.toSet())
    }

    @Test fun waitingForWifiTheyGoOnWhenItIsThere() {
        var wifi = false
        val mc = cells { wifi }
        mc.wifiOnly = true
        mc.tourCells = setOf(a)
        mc.start()
        mc.request(listOf(a), CellReason.CORRIDOR, ownPoint = false)
        waitFor("waits for Wi-Fi") { mc.state(a) is CellState.WaitingForWifi }
        wifi = true
        mc.networkChanged()
        waitFor("loaded on Wi-Fi") { mc.state(a) == CellState.Ready("v1") }
    }

    /**
     * Pixel 7, 2026-11-30 09:14: a plan elsewhere was open, then a day of a trip – the other days' areas were asked for and
     * dropped 18 ms later ("no longer on the plan's route": the older plan's corridor), „Tag 1 bis 4 Karten geladen“ stood still.
     */
    @Test fun anOlderPlansCorridorDoesNotDropTheTripsOtherDays() {
        val mc = cells()
        mc.start()
        mc.keepCorridor(listOf(a)) // the plan open before
        mc.tourCells = setOf(b, c)
        mc.request(listOf(b, c), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the trip's areas") { listOf(b, c).all { mc.state(it) == CellState.Ready("v1") } }
    }

    /** The opposite: an area neither of the plan nor of the trip still goes. */
    @Test fun anAreaOfNeitherIsStillDropped() {
        val mc = cells()
        mc.start()
        mc.keepCorridor(listOf(a))
        mc.tourCells = setOf(b)
        mc.request(listOf(b, c), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the trip's area") { mc.state(b) == CellState.Ready("v1") }
        assertEquals(CellState.None, mc.state(c))
    }
}
