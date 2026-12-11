package com.onpath.app.ui

import com.onpath.app.cells.CellApi
import com.onpath.app.cells.CellFixtures
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellStore
import com.onpath.app.cells.CellWhy
import com.onpath.app.cells.FakeDoorman
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.cells.PmTiles
import com.onpath.app.net.HttpDownload
import com.onpath.app.testkit.FlakyLink
import com.onpath.app.testkit.ProblemsRule
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The network goes away in the middle of a map-area download, as the user sees it (hard cases,
 * docs/team/items/2026-11-24-hard-case-test-coverage.md #5; C6 / C13). The real download path: [MapCells] with its
 * worker, [CellApi] and [HttpDownload] over a real socket to [FakeDoorman]; between them a [FlakyLink] the test breaks
 * mid-file (cut, then refused) or lets go silent. What the user is told is the card the map shows ([CellCards] from
 * the cell states). The phone's own network callback is [Net] + [MapCells.networkChanged], as AppCells wires it.
 *
 * Not proven here: the screen itself, the notification of MapLoadService, the background sign (app: BackgroundDownloads).
 */
class MapAreaNetworkLostFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val doorman by lazy { FakeDoorman(tmp.newFolder("server"), buildPolls = 0) }
    private val link by lazy { FlakyLink(doorman.url.substringAfterLast(':').substringBefore('/').toInt()) }
    private val net = Net()
    /** Installed first: the map the user already has. */
    private val home = CellId(543, 361)
    /** The area the user asks for while the network goes. */
    private val area = CellId(544, 361)

    private class Net(@Volatile var connected: Boolean = true) : NetworkStatus {
        override fun connected() = connected
        override fun unmetered() = true
    }

    @After fun tearDown() { scope.cancel(); link.close(); doorman.close() }

    /** The cells under test, for the state a timeout prints. */
    @Volatile private var under: MapCells? = null

    private fun cells(readTimeoutMs: Int) = MapCells(CellStore(tmp.newFolder("data")),
        CellApi("http://127.0.0.1:${link.port}/v1", doorman.key, "0.8.0", 2000, readTimeoutMs), net, scope, "0.8.0",
        pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false).also { under = it; it.start() }

    /** Waits for [cond] (polled, never a fixed pause); on timeout says what it saw: states, network, link, files, logs. */
    private fun waitFor(what: String, timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) fail("timeout waiting for $what\n${situation()}")
            Thread.sleep(10)
        }
    }

    /** What the test sees now – printed by every timeout and every failed check on the stop. */
    private fun situation(): String {
        val mc = under ?: return "no MapCells yet"
        val files = mc.store.downloadDir.walk().filter { it.isFile }.map { "${it.relativeTo(mc.store.downloadDir)} ${it.length()} B" }.toList()
        return listOf(
            "area ${area.id}: ${mc.state(area)}", "home ${home.id}: ${mc.state(home)}",
            "installed: ${mc.installed.value.map { "${it.id}@${it.version}" }} generation ${mc.generation.value}",
            "network connected=${net.connected}, link up=${link.isUp}, cuts=${link.cuts.get()}",
            "download files: $files",
            "states seen (back, state): $seen",
            "server log: ${doorman.log.toList().takeLast(12)}",
            "problem log (cells): ${com.onpath.app.debug.Problems.snapshot().filter { it.area == "cells" }.map { "${it.level} ${it.message} ×${it.count}: ${it.detail?.lineSequence()?.firstOrNull()}" }}",
        ).joinToString("\n  ", prefix = "  ")
    }

    /** The card the map shows for the area the user asked for. */
    private fun card(mc: MapCells) = CellCards.build(CellJob(listOf(area), area, CellWhy.TAPPED), mc.states.value,
        mc.installed.value.associate { it.id to it.totalBytes }, available = true, wifiOnly = false, mobileDeclined = false)

    /** Every state the area had, with whether the network was back by then. */
    private val seen = CopyOnWriteArrayList<Pair<Boolean, CellState?>>()
    @Volatile private var back = false
    private fun watch(mc: MapCells) {
        scope.launch { mc.states.collect { seen += back to it[area] } }
        scope.launch { mc.installed.collect { l -> if (l.any { it.id == area }) seen += back to CellState.Ready("installed") } }
    }

    private fun fileLines(c: CellId, name: String) = doorman.log.filter { it.startsWith("GET /v1/files/cells/f2/${c.path}/") && it.contains("/$name") }

    /** The tile of [c] at z10 in the map the user sees, as the server built it. */
    private fun assertTileOnTheMap(mc: MapCells, c: CellId, version: String) {
        PmTiles.Reader(File(mc.mapDir()!!, "terrain.pmtiles")).use { r ->
            assertArrayEquals("$c on the map", CellFixtures.content("$c@$version", "terrain.pmtiles", 10, c.x, c.y), r.tile(10, c.x, c.y))
        }
    }

    private fun leftovers(mc: MapCells) = mc.store.root.walk().filter { it.name.endsWith(".part") }.map { it.path }.toList()

    @Test fun cutMidFileThenNoNetworkThenBack_theOldMapStaysAndTheAreaResumes() {
        doorman.publish(home, "v1")
        val m = doorman.publish(area, "v1")
        val mc = cells(readTimeoutMs = 10_000)
        mc.request(listOf(home), CellReason.POINT)
        waitFor("the map the user has") { mc.state(home) == CellState.Ready("v1") }
        val gen = mc.generation.value
        watch(mc)

        // the user asks for the area; the link breaks in the middle of its 4th file (terrain) and is gone after it
        val terrain = m.files.first { it.name == "terrain.pmtiles" }
        val firstThree = m.files.takeWhile { it.name != "terrain.pmtiles" }.sumOf { it.size }
        val total = m.totalSize
        link.hold = CountDownLatch(1)
        link.breakNext(FlakyLink.Cut.HALF) { it.contains("/${area.path}/v1/terrain.pmtiles") }
        mc.request(listOf(area), CellReason.POINT)
        assertTrue("the cut came", link.halfSent.await(15, TimeUnit.SECONDS))

        // progress shows while the bytes stop coming: three files in, the card counts them
        waitFor("progress of the three files") { (mc.state(area) as? CellState.Downloading)?.doneBytes == firstThree }
        val working = card(mc) as CellCardUi.Working
        assertEquals(Txt.s(Res.string.maps_card_downloading, 1, 1, 1), working.title) // a few KB here: at least 1 MB is shown
        assertEquals(firstThree.toFloat() / total, working.progress!!, 0.001f)
        link.hold!!.countDown() // the connection drops

        // told plainly, at once. How the cut stream ends depends on timing: an IOException ("broke") or a clean end short
        // of its length (HttpDownload.Incomplete: "stopped at 50 %") – both UNREACHABLE, both plain (red on GitHub
        // 2026-11-25 with the second while the first came locally)
        waitFor("told") { mc.state(area) is CellState.Offline }
        // the texts from the string files, not copied here: an English rewording ("50 %" → "50%", fix/en-review-golive
        // 439f3a4f8) turned the „stopped at“ way red – only on the runs whose cut ended that way (unit.yml 48840745357)
        val broke = Txt.s(Res.string.maps_err_broke)
        val stoppedAtHalf = Txt.s(Res.string.maps_err_stopped_at, 50) // FlakyLink sends half of the body
        val unreachable = Txt.s(Res.string.maps_err_unreachable)
        // the stop is said at once, exactly once, with its cause – in the problem log. MapCells sets the state first and writes
        // the log line right after it (MapCells.download, ApiException), so the line is waited for, not read in that gap
        // (red on GitHub on ee5142d14 – a busy runner read the log between the two)
        fun stops() = com.onpath.app.debug.Problems.snapshot().filter { it.area == "cells" && it.message == "Map cell ${area.id} download stopped (UNREACHABLE)" }
        waitFor("the stop in the problem log") { stops().isNotEmpty() }
        val stop = stops()
        assertEquals("$stop\n${situation()}", 1, stop.size)
        assertEquals("$stop\n${situation()}", 1, stop.single().count)
        assertTrue("$stop\n${situation()}", listOf(broke, stoppedAtHalf).any { stop.single().detail?.contains(it) == true })
        // the card at this moment: a plain „not reachable“ kind of text, never „downloading“, never done. The worker may already have
        // asked the server once more (a wake waiting in its channel – MapCells reconnects at once, captain 2026-12-05) and been
        // refused (the link is down): then „not reachable“ – true too (unit.yml 47578607466 read it; locally the first text comes)
        val stopped = card(mc) as CellCardUi.Offline
        assertTrue("${stopped.title}\n${situation()}", stopped.title in setOf(broke, stoppedAtHalf, unreachable))
        // what is on the phone: the three files whole, half of terrain as a part to resume from, nothing installed
        val part = File(File(mc.store.downloadDir, area.id), "v1.part")
        val half = File(part, "terrain.pmtiles.part")
        assertEquals(terrain.size / 2 + 0L, half.length()) // FlakyLink sends half of the body
        assertEquals(listOf("base.pmtiles", "contours.pmtiles", "overlays.pmtiles"),
            part.listFiles()!!.filter { it.isFile && !it.name.endsWith(".part") }.map { it.name }.sorted())
        assertFalse(File(File(mc.store.downloadDir, area.id), "v1").exists()) // never a complete folder from a part

        // the phone still says "connected" (the radio has not noticed): the next try is refused – told again, no hang
        mc.networkChanged()
        waitFor("refused told") { (mc.state(area) as? CellState.Offline)?.message == unreachable }
        assertEquals(unreachable, card(mc)!!.title)

        // then the network is gone: one plain line
        net.connected = false; mc.networkChanged()
        waitFor("no connection") { (mc.state(area) as? CellState.Offline)?.message == Txt.s(Res.string.maps_err_no_connection) }
        assertEquals(CellCards.OFFLINE_TITLE, card(mc)!!.title)

        // all that time the map the user had works and is the only one: same generation, the area nowhere
        assertEquals(CellState.Ready("v1"), mc.state(home))
        assertEquals(listOf(home), mc.installed.value.map { it.id })
        assertEquals(gen, mc.generation.value)
        assertEquals(setOf(home), mc.store.current()!!.cellIds)
        assertTileOnTheMap(mc, home, "v1")
        assertTrue("nothing of the area shown as ready while broken: $seen", seen.none { (b, s) -> !b && (s is CellState.Ready || s == CellState.Installing) })

        // the network comes back
        back = true
        link.up(); net.connected = true; mc.networkChanged()
        waitFor("the area ready") { mc.state(area) == CellState.Ready("v1") }

        // resumed where it stopped: terrain from its half (Range), the three whole files not loaded again
        assertEquals(listOf("GET /v1/files/cells/f2/${area.path}/v1/terrain.pmtiles Range:bytes=${terrain.size / 2}-"),
            fileLines(area, "terrain.pmtiles").drop(1))
        for (f in listOf("base.pmtiles", "overlays.pmtiles", "contours.pmtiles")) assertEquals(f, 1, fileLines(area, f).size)
        // complete and verified, in one new map generation, the old area unchanged beside it
        assertEquals(setOf(home, area), mc.installed.value.map { it.id }.toSet())
        assertEquals(gen + 1, mc.generation.value)
        assertTileOnTheMap(mc, area, "v1")
        assertTileOnTheMap(mc, home, "v1")
        assertTrue(card(mc) is CellCardUi.Done)
        // nothing stale left: no download folder, no part, no request
        assertFalse(File(mc.store.downloadDir, area.id).exists())
        assertEquals(emptyList<String>(), leftovers(mc))
        assertFalse(File(mc.store.root, "requests.json").readText().contains(area.id))

        // the problem log: the stop and the refused retry as INFO, nothing worse; start twice, finished once
        val said = problems.said("cells")
        assertTrue(said.toString(), "Map cell ${area.id} download stopped (UNREACHABLE)" in said)
        assertTrue(said.toString(), "Map server not reachable (UNREACHABLE); retrying" in said)
        assertTrue(problems.said("cells", com.onpath.app.debug.Problems.Level.WARN).toString(), problems.none("cells"))
        val trace = problems.traced("cells")
        assertEquals(trace.toString(), 2, trace.count { it.startsWith("Download start: ${area.id}") })
        assertEquals(trace.toString(), 1, trace.count { it.startsWith("Download finished: ${area.id}") })
    }

    /**
     * The link goes silent in the middle of a newer version of the installed area (no reset, no answer – a phone in a
     * dead spot): the client gives up after its read timeout (here 2 s; 30 s on the phone, CellApi) and the user is told –
     * the card never shows "downloading" forever. The old version stays on the map until the new one is complete.
     */
    @Test fun aSilentLinkIsToldNotAHang_theOldVersionStaysUntilTheNewIsComplete() {
        doorman.publish(home, "v1")
        val mc = cells(readTimeoutMs = 2_000)
        mc.request(listOf(home), CellReason.POINT)
        waitFor("v1 on the map") { mc.state(home) == CellState.Ready("v1") }
        val gen = mc.generation.value

        doorman.publish(home, "v2")
        link.hold = CountDownLatch(1) // never let go: silent until the client gives up
        link.breakNext(FlakyLink.Cut.HALF, thenDown = false, stays = true) { it.contains("/${home.path}/v2/base.pmtiles") }
        mc.request(listOf(home), CellReason.REFRESH, ownPoint = false)
        assertTrue(link.halfSent.await(15, TimeUnit.SECONDS))
        val silentAt = System.currentTimeMillis()
        // a wake-up left over from the request itself (red on GitHub and in a gate by timing, 2026-11-29): the first try is
        // followed by a second one at once – the link is still silent then, and the user is told after that
        mc.networkChanged()

        // told after the read timeout, not left "downloading"; the installed version untouched meanwhile
        waitFor("told", 10_000) { mc.state(home) is CellState.Offline && link.cuts.get() >= 2 }
        val waited = System.currentTimeMillis() - silentAt
        assertTrue("gave up after ${waited} ms", waited in 1_500..8_000)
        assertEquals(Txt.s(Res.string.maps_err_unreachable), (mc.state(home) as CellState.Offline).message)
        assertEquals("v1", mc.installed.value.single().version)
        assertEquals(gen, mc.generation.value)
        assertTileOnTheMap(mc, home, "v1")
        link.heal(); link.hold!!.countDown()

        // the network is fine again: the next try (the phone's network callback) finishes v2 from where it stopped
        mc.networkChanged()
        waitFor("v2") { mc.state(home) == CellState.Ready("v2") }
        assertTrue(fileLines(home, "base.pmtiles").last().contains("Range:bytes="))
        assertEquals("v2", mc.installed.value.single().version)
        assertEquals(gen + 1, mc.generation.value)
        assertTileOnTheMap(mc, home, "v2")
        assertEquals(emptyList<String>(), leftovers(mc))
        assertFalse(File(mc.store.downloadDir, home.id).exists())
        assertTrue(problems.said("cells").toString(), "Map cell ${home.id} download stopped (UNREACHABLE)" in problems.said("cells"))
        assertTrue(problems.none("cells"))
    }
}
