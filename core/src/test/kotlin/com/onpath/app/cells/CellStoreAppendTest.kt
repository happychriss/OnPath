package com.onpath.app.cells

import com.onpath.app.debug.Problems
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * The store's append path (docs/team/items/2026-12-04-map-join-append-spec.md §3–§6, §9), T2 and T4–T7. Drafted
 * before the path exists: the calls it needs go through the helpers at the top, which throw until the integration
 * fills them in. Enabling these tests IS the integration's spec – every one compares with the rewrite store
 * (the developer switch off = today's path) tile for tile.
 *
 * Expected API: `CellStore(dataDir, freeSpace, append = { switch })`; `Generation.file(name)`; `Generation.record`
 * (the [StoreLayout.Record], null for layout 1); `CellStore.lastJoin` (mode "append" / "rewrite" + why);
 * `CellStore.redoAtStart()` (before anything reads the store).
 */
class CellStoreAppendTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun setUp() { Problems.clear(); StoreLayout.Faults.disarm() }
    @After fun tearDown() = StoreLayout.Faults.disarm()

    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val c = CellId(543, 362)
    private val d = CellId(544, 362)
    private val tileLayers = CellStore.LAYERS + PoiTiles.FILE

    // ------------------------------------------------------------------------------------------- to fill in at integration

    private fun store(data: File, append: Boolean, free: (File) -> Long = { it.usableSpace }): CellStore =
        TODO("CellStore(data, free, append = { append })")
    private fun fileOf(g: CellStore.Generation, name: String): File = TODO("g.file(name)")
    private fun recordOf(g: CellStore.Generation): StoreLayout.Record? = TODO("g.record")
    /** "append" or "rewrite: <why>" of the last join. */
    private fun lastMode(s: CellStore): String = TODO("s.lastJoin.mode")
    private fun redoAtStart(s: CellStore): Unit = TODO("s.redoAtStart()")

    // ------------------------------------------------------------------------------------------- helpers

    private fun download(s: CellStore, cell: CellId, version: String = "v1", tag: String = "$cell@$version"): CellStore.Download {
        val dir = File(File(s.downloadDir, cell.id), version)
        return CellStore.Download(CellFixtures.cell(dir, cell, version, tag), dir)
    }

    /** Every tile of every layer as MapLibre reads it after a restart: header from the file, file opened per read. */
    private fun tiles(g: CellStore.Generation, fileOf: (String) -> File): Map<String, Map<Long, List<Byte>>> =
        tileLayers.associateWith { n ->
            val f = fileOf(n)
            if (!f.isFile) emptyMap() else readLikeMapLibre(f, PmTilesAppend.readHeader(f))
        }

    private fun readLikeMapLibre(f: File, header: PmTiles.Header): Map<Long, List<Byte>> {
        fun fetch(off: Long, len: Long): ByteArray = RandomAccessFile(f.path, "r").use { r ->
            ByteArray(len.toInt()).also { r.seek(off); r.readFully(it) }
        }
        val out = HashMap<Long, List<Byte>>()
        fun walk(off: Long, len: Long) {
            for (e in PmTiles.decodeDirectory(PmTiles.decompress(fetch(off, len), header.internalCompression))) {
                if (e.runLength == 0L) { walk(header.leafOffset + e.offset, e.length); continue }
                val b = fetch(header.dataOffset + e.offset, e.length).toList()
                for (id in e.tileId until e.tileId + e.runLength) out[id] = b
            }
        }
        walk(header.rootOffset, header.rootLength)
        return out
    }

    private fun poiNames(g: CellStore.Generation): List<String> {
        val out = ArrayList<String>()
        GeoJsonMerge.forEachFeature(File(g.dir, CellStore.POIS)) { out += it.asJsonObject["properties"].asJsonObject["name"].asString }
        return out.sorted()
    }

    /** The same joins on a rewrite store (switch off): the oracle. */
    private class Ref(val s: CellStore)
    private fun ref(region: Boolean = true): Ref {
        val data = tmp.newFolder()
        if (region) CellFixtures.region(data)
        return Ref(store(data, append = false))
    }

    private fun assertSame(ref: CellStore.Generation, got: CellStore.Generation) {
        assertEquals(ref.cellIds, got.cellIds)
        assertEquals(tiles(ref) { File(ref.dir, it) }, tiles(got) { fileOf(got, it) })
        assertEquals(poiNames(ref), poiNames(got))
    }

    private fun restart(s: CellStore): CellStore {
        StoreLayout.Faults.disarm()
        StoreLayout.Hidden.hidden(s.storeDir)?.let { StoreLayout.Hidden.unhide(s.storeDir, it) } // the process died
        CellStore.forget(s.storeDir)
        return store(s.dataDir, append = true).also { redoAtStart(it) }
    }

    // ------------------------------------------------------------------------------------------- T2 crash at every point

    /**
     * A crash at every write point of a join that appends cell c to a and b: after the restart the right generation is
     * current (before the rename: the old one; from the rename on: the new one), every tile reads as the rewrite store's,
     * the next join works.
     */
    @Ignore("until the apply path is in – step 1 branch")
    @Test fun aCrashAtEveryPointLeavesAReadableStore() {
        val points = StoreLayout.Faults.points(tileLayers.size)
        for (point in points) {
            val data = tmp.newFolder(); CellFixtures.region(data)
            val s = store(data, append = true)
            val r = ref()
            val g1 = s.apply(add = listOf(download(s, a), download(s, b)))
            val r1 = r.s.apply(add = listOf(download(r.s, a), download(r.s, b)))
            assertTrue(lastMode(s), lastMode(s).startsWith("rewrite")) // the first join writes data-000001
            StoreLayout.Faults.arm(point)
            try { s.apply(add = listOf(download(s, c))); fail("$point: no crash") } catch (e: StoreLayout.CrashForTest) {
                assertEquals(point, e.point)
            }
            val r2 = r.s.apply(add = listOf(download(r.s, c)))
            val after = restart(s)
            val cur = after.current()!!
            val committed = points.indexOf(point) > points.indexOf("beforeRename")
            assertEquals(point, if (committed) r2.cellIds else r1.cellIds, cur.cellIds)
            assertSame(if (committed) r2 else r1, cur)
            for (n in tileLayers) recordOf(cur)?.archives?.get(n)?.let { rec ->
                assertArrayEquals("$point $n header on disk", rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
            }
            // the next join appends and matches
            val g3 = after.apply(add = listOf(download(after, d)))
            assertEquals(point, "append", lastMode(after))
            assertSame(r.s.apply(add = listOf(download(r.s, d))), g3)
            assertTrue(g3.number > g1.number)
        }
    }

    /** §9.4: between the rename and the last header, the process still sees the old generation (mapDir, current). */
    @Ignore("until the apply path is in – step 1 branch")
    @Test fun betweenRenameAndHeadersTheOldGenerationIsShown() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        val g1 = s.apply(add = listOf(download(s, a)))
        val seen = HashMap<String, Int?>()
        val other = store(data, append = true) // DataFiles makes a new CellStore per call
        StoreLayout.Faults.observe = { p ->
            seen[p] = other.current()?.number
            if (p != "afterHeader:${tileLayers.size - 1}") assertEquals(p, g1.dir, other.mapDir())
        }
        val g2 = s.apply(add = listOf(download(s, b)))
        StoreLayout.Faults.disarm()
        assertEquals(g1.number, seen["afterRename"])
        for (k in 0 until tileLayers.size - 1) assertEquals(g1.number, seen["afterHeader:$k"])
        assertEquals(g2.number, other.current()!!.number)
        assertNull(StoreLayout.Hidden.hidden(s.storeDir))
    }

    /** Writing a header fails (not a crash): the new generation is set aside, the old headers are back, the join is a rewrite. */
    @Ignore("until the apply path is in – step 1 branch")
    @Test fun aFailedHeaderSetsTheGenerationAsideAndRewrites() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true); val r = ref()
        s.apply(add = listOf(download(s, a))); r.s.apply(add = listOf(download(r.s, a)))
        StoreLayout.Faults.armFailure(StoreLayout.Faults.afterHeaderPoint(1))
        val g2 = s.apply(add = listOf(download(s, b)))
        assertTrue(lastMode(s), lastMode(s).startsWith("rewrite"))
        assertSame(r.s.apply(add = listOf(download(r.s, b))), g2)
        assertTrue(Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
        assertTrue(s.storeDir.list()!!.none { it.endsWith(".bad") })
    }

    // ------------------------------------------------------------------------------------------- T4 rollback

    @Ignore("until the apply path is in – step 1 branch")
    @Test fun rollbackPutsTheOldHeadersBackAndTheNumberIsNeverGivenAgain() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true); val r = ref()
        val g1 = s.apply(add = listOf(download(s, a))); val r1 = r.s.apply(add = listOf(download(r.s, a)))
        val g2 = s.apply(add = listOf(download(s, b)))
        assertEquals("append", lastMode(s))
        assertTrue(s.rollback(g2.number))
        val cur = s.current()!!
        assertEquals(g1.number, cur.number)
        assertSame(r1, cur)
        for (n in tileLayers) recordOf(cur)?.archives?.get(n)?.let { rec ->
            assertArrayEquals(n, rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
        }
        val g3 = s.apply(add = listOf(download(s, c)))
        assertTrue("never ${g2.number} again", g3.number > g2.number)
        assertEquals("append", lastMode(s))
        assertSame(r.s.apply(add = listOf(download(r.s, c))), g3)
        // the bad generation's tail was cut: the archive is no longer than g3 committed
        for (n in tileLayers) recordOf(g3)?.archives?.get(n)?.let { rec -> assertEquals(n, rec.length, fileOf(g3, n).length()) }
    }

    // ------------------------------------------------------------------------------------------- T5 layout 1 → 2, switch off

    @Ignore("until the apply path is in – step 1 branch")
    @Test fun layoutOneGoesToTwoOnceAndTheSwitchOffStillReadsLayoutTwo() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val r = ref()
        val off = store(data, append = false)
        val g1 = off.apply(add = listOf(download(off, a))); r.s.apply(add = listOf(download(r.s, a)))
        assertNull("today's path writes layout 1", recordOf(g1))
        assertTrue(File(g1.dir, "base.pmtiles").isFile)
        val on = store(data, append = true)
        val g2 = on.apply(add = listOf(download(on, b)))
        assertTrue(lastMode(on), lastMode(on).startsWith("rewrite") && lastMode(on).contains("layout 1"))
        assertEquals(StoreLayout.dataName(1), recordOf(g2)!!.data)
        assertSame(r.s.apply(add = listOf(download(r.s, b))), g2)
        val g3 = on.apply(add = listOf(download(on, c)))
        assertEquals("append", lastMode(on))
        assertSame(r.s.apply(add = listOf(download(r.s, c))), g3)
        // switch off again: a layout-2 store is read right, and the join is today's rewrite (layout 1 again)
        CellStore.forget(off.storeDir)
        assertSame(r.s.current()!!, off.current()!!)
        val g4 = off.apply(add = listOf(download(off, d)))
        assertTrue(lastMode(off), lastMode(off).startsWith("rewrite"))
        assertNull(recordOf(g4))
        assertSame(r.s.apply(add = listOf(download(r.s, d))), g4)
        // removing works on both
        assertSame(r.s.apply(remove = setOf(b)), off.apply(remove = setOf(b)))
    }

    // ------------------------------------------------------------------------------------------- T6 space

    @Ignore("until the apply path is in – step 1 branch")
    @Test fun anAppendNeedsRoomForTheAddedCellsOnly() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        var free = Long.MAX_VALUE
        val s = store(data, append = true) { free }
        s.apply(add = listOf(download(s, a), download(s, b), download(s, c)))
        val dl = download(s, d)
        val added = dl.dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val storeSize = s.storeDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        free = added * 3 + CellStore.MARGIN // far below the store's size + the inputs, which the rewrite asks for
        assertTrue(free < storeSize + added + CellStore.MARGIN)
        s.apply(add = listOf(dl))
        assertEquals("append", lastMode(s))
        // the rewrite with the same room refuses, with today's message
        val off = store(data, append = false) { free }
        try { off.apply(add = listOf(download(off, CellId(545, 361)))); fail("rewrite must need room for the whole store") }
        catch (e: CellStore.StoreException) { assertNotNull(e.message) }
    }

    // ------------------------------------------------------------------------------------------- T7 fallback

    /** Any failure in the append path: reported, the appended tail cut, the join done again as a rewrite in the same call. */
    @Ignore("until the apply path is in – step 1 branch")
    @Test fun aFailureInTheAppendPathFallsBackToTheRewrite() {
        for (point in StoreLayout.Faults.points(tileLayers.size).filter { it.startsWith("afterAppend") || it == "beforeRename" }) {
            val data = tmp.newFolder(); CellFixtures.region(data)
            val s = store(data, append = true); val r = ref()
            val g1 = s.apply(add = listOf(download(s, a))); r.s.apply(add = listOf(download(r.s, a)))
            val committed = recordOf(g1)!!.archives.mapValues { it.value.length }
            Problems.clear()
            StoreLayout.Faults.armFailure(point)
            val g2 = s.apply(add = listOf(download(s, b)))
            assertTrue("$point: ${lastMode(s)}", lastMode(s).startsWith("rewrite"))
            assertSame(r.s.apply(add = listOf(download(r.s, b))), g2)
            assertTrue(point, Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
            // the old data folder's archives are back at g1's lengths (tail cut) – or gone with g1 after the prune
            for ((n, len) in committed) {
                val f = StoreLayout.fileOf(g1.dir, recordOf(g1)!!.data, n)
                if (f.isFile) assertEquals("$point $n", len, f.length())
            }
            assertTrue(point, recordOf(g2)!!.data != recordOf(g1)!!.data) // the rewrite goes to a new data folder
        }
    }

    /** §5: dead bytes over 30 % → the join compacts into a new data folder (and there is room). */
    @Ignore("until the apply path is in – step 1 branch")
    @Test fun manyReplacedCellsCompact() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true); val r = ref()
        s.apply(add = listOf(download(s, a), download(s, b))); r.s.apply(add = listOf(download(r.s, a), download(r.s, b)))
        var compacted = false
        for (v in 2..6) {
            val g = s.apply(add = listOf(download(s, a, "v$v"), download(s, b, "v$v")))
            assertSame(r.s.apply(add = listOf(download(r.s, a, "v$v"), download(r.s, b, "v$v"))), g)
            if (lastMode(s).contains("dead")) compacted = true
        }
        assertTrue("a compaction ran", compacted)
    }
}
