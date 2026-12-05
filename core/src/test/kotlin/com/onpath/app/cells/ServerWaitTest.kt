package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

/**
 * The doorman says why a queued area waits (2026-12-05, map-hosting.md §7f „Why a queued cell waits“): `wait` "hour" /
 * "day" / "off" and, where known, `retry_at`; at "day" / "off" no `eta_s`. The app only reads it and passes it on
 * ([CellState.Queued.wait] → MapLoadUi.serverWait) – nothing shown yet. Old status answers read as before.
 */
class ServerWaitTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun statusWithoutTheNewFieldsReadsAsBefore() {
        val c = CellApi.parseStatus("""{"cells":[{"id":"10-545-361","state":"queued","position":2,"eta_s":520}],"poll_s":15}""").cells[0]
        assertEquals(CellApi.CellStatus("10-545-361", "queued", etaS = 520, position = 2), c)
        assertNull(c.wait); assertNull(c.retryAtMs)
    }

    @Test fun statusWithTheNewFieldsIsReadWithoutError() {
        val a = CellApi.parseStatus("""{"cells":[
            {"id":"10-545-361","state":"queued","position":1,"wait":"day","retry_at":"2026-12-06T09:14:02.000Z"},
            {"id":"10-546-361","state":"queued","position":2,"eta_s":3400,"wait":"hour","retry_at":"2026-12-05T13:00:00.000Z"},
            {"id":"10-547-361","state":"queued","position":3,"wait":"off"},
            {"id":"10-548-361","state":"queued","position":4,"wait":"day","retry_at":"not a time"}],"poll_s":60}""")
        val (day, hour, off, bad) = a.cells
        assertEquals("day", day.wait); assertNull(day.etaS) // no eta_s = no time known (the 0.18.19 parser reads it so too)
        assertEquals(Instant.parse("2026-12-06T09:14:02Z").toEpochMilli(), day.retryAtMs)
        assertEquals("hour", hour.wait); assertEquals(3400, hour.etaS)
        assertEquals(Instant.parse("2026-12-05T13:00:00Z").toEpochMilli(), hour.retryAtMs)
        assertEquals("off", off.wait); assertNull(off.retryAtMs)
        assertEquals("day", bad.wait); assertNull(bad.retryAtMs) // a malformed time is no time
        assertEquals(60, a.pollS)
    }

    private lateinit var server: FakeDoorman
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Before fun setUp() { server = FakeDoorman(tmp.newFolder("server")) }
    @After fun tearDown() { scope.cancel(); server.close() }

    private object Net : NetworkStatus {
        override fun connected() = true
        override fun unmetered() = true
    }

    @Test fun theReasonReachesTheCellState() {
        val a = CellId(543, 361); val b = CellId(544, 361)
        server.publish(a, "v1"); server.publish(b, "v1")
        server.held[a.id] = "day" to "2026-12-06T09:14:02.000Z"
        server.held[b.id] = "off" to null
        val mc = MapCells(CellStore(tmp.newFolder("data")), CellApi(server.url, server.key, "0.8.0", 2000, 2000), Net, scope, "0.8.0",
            pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false).also { it.start() }
        mc.request(listOf(a, b), CellReason.POINT)
        val until = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < until && (mc.state(a) !is CellState.Queued || mc.state(b) !is CellState.Queued)) Thread.sleep(20)
        assertEquals(CellState.Queued(1, null, "day", Instant.parse("2026-12-06T09:14:02Z").toEpochMilli()), mc.state(a))
        assertEquals(CellState.Queued(1, null, "off", null), mc.state(b))
        // the limit lifts: the area is built and comes as before
        server.held.clear()
        val done = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < done && mc.state(a) != CellState.Ready("v1")) Thread.sleep(20)
        assertEquals(CellState.Ready("v1"), mc.state(a))
    }
}
