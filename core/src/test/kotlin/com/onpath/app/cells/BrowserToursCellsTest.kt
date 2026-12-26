package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Browser tours' areas in [MapCells] (owner + captain 2026-12-06): a plan's corridor does not drop them, and those of a large
 * tour not tapped wait for Wi-Fi even when the setting allows mobile data – then load on Wi-Fi. A local fake doorman, no real server.
 */
class BrowserToursCellsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

    @Test fun aPlansCorridorDoesNotDropTheBrowserToursAreas() {
        val mc = cells()
        mc.start()
        mc.browserTours(setOf(b, c), emptySet())
        mc.request(listOf(b, c), CellReason.CORRIDOR, ownPoint = false)
        mc.keepCorridor(listOf(a)) // a plan elsewhere is routed
        waitFor("the browser tour's areas") { listOf(b, c).all { mc.state(it) == CellState.Ready("v1") } }
    }

    @Test fun aLargeToursAreasWaitForWifiThoughTheSettingAllowsMobileData() {
        var wifi = false
        val mc = cells { wifi }
        mc.wifiOnly = false
        mc.start()
        mc.browserTours(setOf(a, b), wifiOnly = setOf(a))
        mc.request(listOf(a, b), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the small one on mobile data") { mc.state(b) == CellState.Ready("v1") }
        waitFor("the large tour's waits for Wi-Fi") { mc.state(a) is CellState.WaitingForWifi }
        assertTrue(server.log.none { it.contains("/cells/${a.path}/manifest") })
        wifi = true
        mc.networkChanged()
        waitFor("loaded on Wi-Fi") { mc.state(a) == CellState.Ready("v1") }
    }

    @Test fun tappedNoLongerHeldToWifi() {
        val mc = cells { false }
        mc.start()
        mc.browserTours(setOf(a), wifiOnly = setOf(a))
        mc.request(listOf(a), CellReason.CORRIDOR, ownPoint = false)
        waitFor("waits for Wi-Fi") { mc.state(a) is CellState.WaitingForWifi }
        mc.browserTours(setOf(a), wifiOnly = emptySet()) // „Karten laden“ tapped
        waitFor("loads on mobile data") { mc.state(a) == CellState.Ready("v1") }
    }
}
