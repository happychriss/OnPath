package com.onpath.app.cells

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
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

/**
 * The one-time rebuild of the POI tiles after an app update ([PoiTiles.VERSION]; captain 2026-11-29): it holds up neither
 * the start, a download nor a tour, the old map stays until the new one is complete, and a rebuild that was cut off
 * (app killed, empty battery) starts again from the beginning.
 */
class PoiTilesRebuildTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: FakeDoorman
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private lateinit var data: File
    /** Runs when a generation is written (the store asks for the free space first). */
    @Volatile private var onWrite: () -> Unit = {}

    @Before fun setUp() { server = FakeDoorman(tmp.newFolder("server")); data = tmp.newFolder("data"); server.buildPolls = 0 }
    @After fun tearDown() { scope.cancel(); server.close() }

    private fun waitFor(what: String, now: () -> Any? = { null }, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!cond()) { if (System.currentTimeMillis() > end) fail("timeout waiting for $what (now: ${now()})"); Thread.sleep(20) }
    }

    /** The new generation is shown, written exactly once: waited for as "at least", so a generation polled past is never
     *  missed, then checked as "exactly" – a second write fails with its number instead of a timeout. */
    private fun waitRebuilt(what: String, mc: MapCells, old: Int) {
        waitFor(what, { "generation ${mc.generation.value}, old $old, ${mc.state(a)}" }) { mc.generation.value >= old + 1 }
        assertEquals("$what: written once", old + 1, mc.generation.value)
    }

    @Volatile private var free: Long? = null
    private fun cells() = MapCells(CellStore(data, freeSpace = { onWrite(); free ?: it.usableSpace }), CellApi(server.url, server.key, "0.8.0", 2000, 2000),
        object : NetworkStatus { override fun connected() = true; override fun unmetered() = true }, scope, "0.8.0",
        batchMs = 50L, pollDelayMs = { 30L }, backgroundPollMs = 30L, regionPackages = false)

    /** a on the phone, its tiles as an older app wrote them ([version]); [edit] changes that generation's files. */
    private fun oldStore(version: Int = PoiTiles.VERSION - 1, edit: (File) -> Unit = {}): Int {
        server.publish(a, "v1"); server.publish(b, "v1")
        val mc = cells().also { it.start() }
        mc.request(listOf(a), CellReason.POINT)
        waitFor("a loaded", { mc.state(a) }) { mc.state(a) == CellState.Ready("v1") }
        stopApp()
        val cur = mc.store.current()!!
        val json = File(cur.dir, CellStore.STORE_JSON)
        json.writeText(JSONObject(json.readText()).put("poiTilesVersion", version).toString())
        edit(cur.dir)
        CellStore.forget(mc.store.storeDir)
        return cur.number
    }

    /**
     * The app is killed: its worker is stopped AND waited for. cancel() alone left a pass in flight that could still check
     * the store and rewrite it after the test edited it – the next app then met a newer generation (red once on a busy
     * laptop in notDuringATour).
     */
    private fun stopApp() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    private fun needs() = CellStore(data).also { CellStore.forget(it.storeDir) }.needsPoiTiles()

    /** The zooms at which the current POI tiles hold the lift [name]. */
    private fun liftZooms(name: String = "Vellau"): Set<Int> = PmTiles.Reader(File(CellStore(data).current()!!.dir, PoiTiles.FILE)).use { r ->
        r.entries().filter { name in String(PmTiles.decompress(r.tileBytes(it), r.header.tileCompression), Charsets.UTF_8) }
            .map { PmTiles.tileIdToZxy(it.tileId).first }.toSet()
    }

    /** Also the step to version 6 (Chriss 2026-12-29): tiles of version 5 are written again once and have the lifts by their kind. */
    @Test fun theOldMapIsThereWhileTheNewIsWrittenThenTheNewOne() {
        // the installed places have lifts; the tiles on the phone do not know them at any zoom
        val old = oldStore(version = 5) { dir ->
            val f = File(dir, CellStore.POIS)
            val json = JSONObject(f.readText())
            // "Vellau" is from an older map: no kind of lift
            for ((name, liftKind, summer) in listOf(Triple("Vellau", null, null), Triple("Seilbahn", "cable_car", null), Triple("Skigondel", "gondola", 0),
                Triple("Sessellift", "chair", null), Triple("Sommersessel", "chair", 1), Triple("Schlepplift", "drag", null)))
                json.getJSONArray("features").put(JSONObject(json.getJSONArray("features").get(0).toString()).apply {
                    getJSONObject("properties").put("id", name).put("kind", "lift").put("name", name).put("lift_kind", liftKind).put("lift_summer", summer)
                })
            f.writeText(json.toString())
        }
        assertEquals(emptySet<Int>(), liftZooms())
        var seen: Int? = null; var oldThere = false
        lateinit var mc: MapCells
        onWrite = { if (seen == null) { seen = mc.generation.value; oldThere = File(mc.store.storeDir, "g%06d".format(old)).isDirectory } }
        mc = cells() // assigned before the worker runs: its write asks for mc (red on GitHub 2026-11-30: start() first, the worker was faster)
        mc.start()
        waitRebuilt("rebuilt", mc, old)
        assertEquals("the map shown while it is written", old, seen)
        assertTrue(oldThere)
        assertFalse(needs())
        assertEquals(CellState.Ready("v1"), mc.state(a))
        assertEquals("a lift of an older map from z13", setOf(13, 14), liftZooms())
        assertEquals("a cable car from z12", setOf(12, 13, 14), liftZooms("Seilbahn"))
        assertEquals("a chair lift from z13", setOf(13, 14), liftZooms("Sessellift"))
        assertEquals("OSM says: not in summer", setOf(13, 14), liftZooms("Skigondel"))
        assertEquals("OSM says: in summer", setOf(12, 13, 14), liftZooms("Sommersessel"))
        assertEquals("a drag lift has no sign", emptySet<Int>(), liftZooms("Schlepplift"))
        // the next start writes nothing
        stopApp()
        var writes = 0
        onWrite = { writes++ }
        val next = cells().also { it.start() }
        Thread.sleep(500)
        assertEquals(0, writes)
        assertEquals(old + 1, next.generation.value)
    }

    @Test fun aDownloadGoesFirst() {
        val old = oldStore()
        var downloadedFirst: Boolean? = null
        onWrite = { if (downloadedFirst == null) downloadedFirst = server.log.any { it.contains("/files/cells/f2/${b.path}/") } }
        val mc = cells()
        mc.request(listOf(b), CellReason.POINT)
        mc.start()
        waitFor("b loaded") { mc.state(b) == CellState.Ready("v1") }
        assertEquals("the user's download is not held up by the rebuild", true, downloadedFirst)
        // the join itself keeps the older tiles of the others (nobody waits for them), the rebuild follows on its own, once
        waitFor("the join, then the rebuild", { mc.generation.value }) { mc.generation.value >= old + 2 }
        Thread.sleep(300)
        assertEquals("rebuilt once after the join", old + 2, mc.generation.value)
        assertFalse(needs())
        assertEquals(setOf(a, b), mc.store.current()!!.cellIds)
    }

    /** Chriss' phone with many areas: the rebuild takes minutes – an area asked for meanwhile does not wait for its end. */
    @Test fun anAreaAskedForMeanwhileEndsTheRebuildAndGoesFirst() {
        val old = oldStore()
        lateinit var mc: MapCells
        var first = true
        val shown = java.util.Collections.synchronizedList(ArrayList<Pair<Int, Int>>()) // per later write: the current generation's number, its tiles' version
        onWrite = {
            if (first) { first = false; mc.request(listOf(b), CellReason.POINT) }
            else mc.store.current()!!.let { shown += it.number to it.poiTilesVersion }
        }
        mc = cells()
        mc.start()
        waitFor("b loaded") { mc.state(b) == CellState.Ready("v1") }
        waitFor("the rebuild after it", { mc.generation.value }) { !needs() }
        waitFor("shown", { mc.generation.value }) { mc.generation.value >= old + 2 }
        Thread.sleep(300)
        assertEquals("the join, then one rebuild", old + 2, mc.generation.value)
        assertEquals("the stopped rebuild left the old map for the join", old to PoiTiles.VERSION - 1, shown.first())
        assertEquals("the join kept the older tiles", old + 1 to PoiTiles.VERSION - 1, shown.last())
        assertEquals(setOf(a, b), mc.store.current()!!.cellIds)
        assertTrue(File(mc.store.storeDir.path).list().orEmpty().none { it.endsWith(".tmp") })
    }

    @Test fun notDuringATour() {
        val old = oldStore()
        val mc = cells()
        mc.holdUpdates = true
        mc.start()
        Thread.sleep(500)
        assertEquals(old, mc.generation.value)
        assertTrue(needs())
        mc.holdUpdates = false
        waitRebuilt("rebuilt after the tour", mc, old)
    }

    @Test fun aTourThatStartsMeanwhileKeepsItsMap() {
        val old = oldStore()
        val mc = cells()
        onWrite = { mc.holdUpdates = true }
        mc.start()
        waitFor("written") { !needs() }
        Thread.sleep(300)
        assertEquals("the map does not switch under the user's feet", old, mc.generation.value)
        onWrite = {}
        mc.holdUpdates = false
        waitRebuilt("shown after the tour", mc, old)
    }

    @Test fun cutOffItStartsAgainFromTheBeginning() {
        val old = oldStore()
        val store = File(File(data, "cells"), "store")
        // the app was killed half-way: the half generation and its work files are left
        val half = File(store, "g%06d.tmp".format(old + 1)).apply { File(this, ".poi-work").mkdirs() }
        File(half, PoiTiles.FILE).writeText("half a file"); File(half, "base.pmtiles").writeText("half a file")
        assertEquals("the old map stays the current one", old, CellStore(data).current()!!.number)
        val mc = cells().also { it.start() }
        waitRebuilt("rebuilt", mc, old)
        assertFalse(needs())
        assertFalse(half.exists())
        PmTiles.verify(File(CellStore(data).current()!!.dir, PoiTiles.FILE))
    }

    @Test fun aFailedRebuildLeavesTheMapAndIsNotTriedInALoop() {
        val old = oldStore()
        var tries = 0
        onWrite = { tries++; throw IllegalStateException("disk") }
        val mc = cells().also { it.start() }
        waitFor("tried") { tries > 0 }
        Thread.sleep(300)
        val first = tries
        Thread.sleep(500)
        assertEquals("not again in this run", first, tries)
        assertEquals(old, mc.generation.value)
        onWrite = {}
        stopApp()
        val next = cells().also { it.start() }
        waitRebuilt("rebuilt at the next start", next, old)
    }

    /** Captain 2026-11-29: the rebuild needs room for a second store – too little: the old map stays, nothing half written, said, tried again. */
    @Test fun tooLittleSpaceKeepsTheOldMapSaysSoAndTriesAgainAtTheNextStart() {
        val old = oldStore()
        com.onpath.app.debug.Problems.init(tmp.newFolder("problems")); com.onpath.app.debug.Problems.clear()
        free = 1_000_000L
        val mc = cells().also { it.start() }
        waitFor("tried and said") { com.onpath.app.debug.Problems.snapshot().any { it.area == "cells" && it.message.contains("could not get POI tiles now") } }
        assertEquals("the old map", old, mc.generation.value)
        assertEquals(CellState.Ready("v1"), mc.state(a))
        val store = File(File(data, "cells"), "store")
        assertTrue("nothing half written: ${store.list()?.toList()}", store.list().orEmpty().none { it.endsWith(".tmp") })
        PmTiles.verify(File(CellStore(data).current()!!.dir, PoiTiles.FILE))
        // the app goes on: another area is refused for the same reason, the old map still there – and with room again at the next start
        stopApp()
        free = null
        val next = cells().also { it.start() }
        waitRebuilt("rebuilt at the next start", next, old)
        assertFalse(needs())
    }
}
