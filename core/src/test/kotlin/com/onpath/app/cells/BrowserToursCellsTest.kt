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

/**
 * Browser tours' areas in [MapCells] (owner + captain 2026-12-06): a plan's corridor does not drop them, and those of a large
 * tour not tapped wait for Wi-Fi even when the setting allows mobile data – then load on Wi-Fi. A local fake doorman, no real server.
 */
class BrowserToursCellsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = CellId(543, 361); private val b = CellId(544, 361); private val c = CellId(545, 361); private val d = CellId(546, 361)
    private lateinit var data: File

    @Before fun setUp() {
        server = FakeDoorman(tmp.newFolder("server")); data = tmp.newFolder("data")
        listOf(a, b, c, d).forEach { server.publish(it, "v1") }; server.buildPolls = 0
    }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) { if (System.currentTimeMillis() > end) fail("timeout waiting for $what"); Thread.sleep(20) }
    }
    private fun cells(online: () -> Boolean = { true }, unmetered: () -> Boolean = { true }) = MapCells(CellStore(data), CellApi(server.url, server.key, "0.8.0", 2000, 2000),
        object : NetworkStatus { override fun connected() = online(); override fun unmetered() = unmetered() }, scope, "0.8.0",
        pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false)

    @Test fun aPlansCorridorDoesNotDropTheBrowserToursAreas() {
        val mc = cells()
        mc.start()
        mc.browserTours(setOf(b, c), emptySet())
        mc.request(listOf(b, c), CellReason.CORRIDOR, ownPoint = false)
        mc.keepCorridor(listOf(a)) // a plan elsewhere is routed
        waitFor("the browser tour's areas") { listOf(b, c).all { mc.state(it) == CellState.Ready("v1") } }
    }

    @Test fun aLargeToursAreasWaitForWifiThoughTheSettingAllowsMobileData_untilTapped() {
        var wifi = false
        val mc = cells { wifi }
        mc.wifiOnly = false
        mc.start()
        mc.browserTours(setOf(a, b, c), wifiOnly = setOf(a, c))
        mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
        waitFor("the small one on mobile data") { mc.state(b) == CellState.Ready("v1") }
        waitFor("the large tours' wait for Wi-Fi") { listOf(a, c).all { mc.state(it) is CellState.WaitingForWifi } }
        assertTrue(server.log.none { it.contains("/cells/${a.path}/manifest") || it.contains("/cells/${c.path}/manifest") })
        mc.browserTours(setOf(a, b, c), wifiOnly = setOf(c)) // „Karten laden“ tapped
        waitFor("the tapped tour's on mobile data") { mc.state(a) == CellState.Ready("v1") }
        assertTrue(mc.state(c) is CellState.WaitingForWifi)
        wifi = true
        mc.networkChanged()
        waitFor("loaded on Wi-Fi") { mc.state(c) == CellState.Ready("v1") }
    }

    /**
     * „Abbrechen“ at a searched place (captain): the place's own area stops; the one a browser tour needs too loads on, as the
     * tour's – and the one of the own position, and of a tour that waits for its maps to start. Before, all of the window's areas went.
     */
    @Test fun abbrechenAtAPlaceLetsABrowserToursAreaLoadOn() {
        var online = false
        val mc = cells(online = { online }) { true }
        mc.start()
        mc.request(listOf(a), CellReason.POINT, ownPoint = true)
        mc.request(listOf(b, c), CellReason.NEAR, ownPoint = false)
        mc.request(listOf(d), CellReason.POINT, ownPoint = true)
        mc.browserTours(setOf(b), emptySet()) // the tour came after the search: its area is asked for already
        mc.keepCorridor(listOf(d)) // „Los geht's“ on a track: the start waits for this one
        assertEquals(setOf(b, c, d), mc.cancelPlace(setOf(a, b, c, d), here = { it == c }))
        assertEquals(CellState.None, mc.state(a))
        online = true
        mc.networkChanged()
        waitFor("the browser tour's, the own position's and the waiting start's area") { listOf(b, c, d).all { mc.state(it) == CellState.Ready("v1") } }
        assertEquals("the place's stays stopped", CellState.None, mc.state(a))
    }

    /** „Abbrechen“ at a plan's new map (Chriss 2026-12-27): the whole corridor stops, a browser tour's area loads on. */
    @Test fun abbrechenAtAPlansNewMapStopsTheCorridor() {
        var online = false
        val mc = cells(online = { online }) { true }
        mc.start()
        mc.request(listOf(a, b, c, d), CellReason.CORRIDOR, ownPoint = false)
        mc.browserTours(setOf(b), emptySet())
        mc.keepCorridor(listOf(a, b, c, d))
        assertEquals(setOf(a, c, d), mc.cancelPlan(setOf(a)))
        online = true
        mc.networkChanged()
        waitFor("the browser tour's area") { mc.state(b) == CellState.Ready("v1") }
        for (x in listOf(a, c, d)) assertEquals("$x stays stopped", CellState.None, mc.state(x))
    }
}
