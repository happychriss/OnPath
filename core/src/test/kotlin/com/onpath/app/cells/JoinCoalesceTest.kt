package com.onpath.app.cells

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Join faster, step 1a (captain 2026-12-04, docs/team/items/2026-12-04-map-join-plan.md §4): [PmTiles.merge] copies
 * tiles that lie one after the other in the same input in one call. The old writer (one call per tile, maxRun 0) is kept
 * as the reference: every file of every generation is byte for byte the same – an area added, replaced, removed, with a
 * region package and with identical tiles stored once. The POIs too (step 1c): the old merge parses every kept POI, the
 * new one passes the previous generation's on as text.
 */
class JoinCoalesceTest {
    @get:Rule val tmp = TemporaryFolder()

    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val c = CellId(543, 362)
    private val pkg = CellId.packageOf(a)

    /** The same joins into a store with the old writer and one with the new; every generation compared file by file. */
    @Test fun theNewWriterWritesTheSameBytesAsTheOld() {
        val old = CellStore(tmp.newFolder("old")).apply { tileRun = 0; fastPois = false }
        val new = CellStore(tmp.newFolder("new"))
        val dl = tmp.newFolder("dl")
        fun cell(id: CellId, v: String, pois: Int = 40) = CellStore.Download(CellFixtures.cell(File(dl, "$id-$v"), id, v, pois = pois), File(dl, "$id-$v"))
        val steps: List<Pair<String, (CellStore) -> Unit>> = listOf(
            "two areas" to { s -> s.apply(listOf(cell(a, "v1"), cell(b, "v1"))) },
            "one more" to { s -> s.apply(listOf(cell(c, "v1"))) },
            "replaced" to { s -> s.apply(listOf(cell(b, "v2"))) },
            "removed" to { s -> s.apply(remove = setOf(a)) },
            "a package" to { s -> s.apply(listOf(CellStore.Download(CellFixtures.pkg(File(dl, "pkg"), pkg, "v1"), File(dl, "pkg")))) },
            "added back" to { s -> s.apply(listOf(cell(a, "v3", pois = 200))) },
        )
        for ((what, step) in steps) {
            step(old); step(new)
            val o = old.current()!!.dir; val n = new.current()!!.dir
            val names = o.list()!!.filter { it.endsWith(".pmtiles") || it.endsWith(".geojson") }.sorted()
            assertEquals(what, names, n.list()!!.filter { it.endsWith(".pmtiles") || it.endsWith(".geojson") }.sorted())
            assertTrue("$what: no tile layer – $names", names.contains("base.pmtiles"))
            for (f in names) assertArrayEquals("$what: $f", File(o, f).readBytes(), File(n, f).readBytes())
        }
    }

    /** Identical tiles of one input (sea, empty land) are stored once and point at the same bytes – also when joined. */
    @Test fun identicalTilesStayStoredOnceAndTheCallsAreFewer() {
        val sea = "sea".toByteArray()
        val tiles = HashMap<Triple<Int, Int, Int>, ByteArray>()
        for (t in CellFixtures.cellTiles(a, 13)) tiles[t] = if ((t.second + t.third) % 3 == 0) sea else CellFixtures.content("x", "base", t.first, t.second, t.third)
        val src = File(tmp.root, "src.pmtiles"); PmTiles.write(tiles, src)
        val other = File(tmp.root, "other.pmtiles"); PmTiles.write(CellFixtures.cellTiles(b, 13).associateWith { "b$it".toByteArray() }, other)
        val inputs = listOf(PmTiles.Input(src) { z, x, _ -> !(z == 12 && x % 2 == 0) }, PmTiles.Input(other) { _, _, _ -> true })
        val o = File(tmp.root, "o.pmtiles"); val n = File(tmp.root, "n.pmtiles")
        val ro = PmTiles.merge(inputs, o, maxRun = 0)!!
        val rn = PmTiles.merge(inputs, n)!!
        assertArrayEquals(o.readBytes(), n.readBytes())
        assertEquals("one call per tile in the old writer", ro.copies, ro.copyCalls)
        assertEquals(ro.copies, rn.copies)
        assertTrue("${rn.copyCalls} calls for ${rn.copies} tiles", rn.copyCalls * 10 < rn.copies)
        PmTiles.verify(n)
    }

    @Test fun aRunNeverPassesItsSizeNorJoinsTwoInputs() {
        val copies = listOf(Triple(0, 0L, 3L), Triple(0, 3L, 3L), Triple(0, 6L, 3L), Triple(1, 9L, 3L), Triple(0, 9L, 3L), Triple(0, 20L, 1L))
        assertEquals(listOf(Triple(0, 0L, 6L), Triple(0, 6L, 3L), Triple(1, 9L, 3L), Triple(0, 9L, 3L), Triple(0, 20L, 1L)), PmTiles.runs(copies, 6))
        assertEquals(copies, PmTiles.runs(copies, 0))
    }
}
