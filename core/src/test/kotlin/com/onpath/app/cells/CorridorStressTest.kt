package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** SCRATCH (never on main): corridorFollowsThePlan's plan change 300× under CPU load, to show the race. */
class CorridorStressTest {
    @get:Rule val tmp = TemporaryFolder()
    private val a = CellId(543, 361); private val b = CellId(544, 361); private val c = CellId(545, 361)
    private class Net : NetworkStatus { override fun connected() = true; override fun unmetered() = true }

    @Test fun planChangeUnderLoad() {
        val spin = java.util.concurrent.atomic.AtomicBoolean(true)
        val load = (1..6).map { Thread { var x = 0L; while (spin.get()) x += System.nanoTime() % 7 }.apply { isDaemon = true; start() } }
        val bad = ArrayList<String>()
        try {
            repeat(300) { i ->
                val server = FakeDoorman(tmp.newFolder("s$i")); val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                try {
                    listOf(a, b, c).forEach { server.publish(it, "v1") }; server.buildPolls = 1_000_000
                    val mc = MapCells(CellStore(tmp.newFolder("d$i")), CellApi(server.url, server.key, "0.8.0", 2000, 2000), Net(), scope, "0.8.0",
                        pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false).also { it.start() }
                    mc.keepCorridor(listOf(a, b, c))
                    mc.request(listOf(a, b, c), CellReason.CORRIDOR, ownPoint = false)
                    val end = System.currentTimeMillis() + 15_000
                    while (mc.state(b) !is CellState.Building) { if (System.currentTimeMillis() > end) fail("no building"); Thread.sleep(5) }
                    val d = mc.keepCorridor(listOf(a)); val sb = mc.state(b)
                    if (d != listOf(b, c) || sb != CellState.None) bad += "#$i dropped=$d b=$sb"
                } finally { scope.cancel(); server.close() }
            }
        } finally { spin.set(false); load.forEach { it.join() } }
        assertEquals("races in 300: $bad", 0, bad.size)
    }
}
