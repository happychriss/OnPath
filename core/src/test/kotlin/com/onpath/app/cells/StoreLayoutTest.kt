package com.onpath.app.cells

import com.onpath.app.debug.Problems
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * The building blocks of store layout 2 (docs/team/items/2026-12-04-map-join-append-spec.md §1, §4, §5, §9):
 * the store.json record, the path through the generation folder, the number mark, the hidden generation, the tail
 * length, the start-up redo, dead bytes and the crash points.
 */
class StoreLayoutTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun setUp() { Problems.clear(); StoreLayout.Faults.disarm() }
    @After fun tearDown() = StoreLayout.Faults.disarm()

    private val c0 = CellId(543, 361)
    private val c1 = CellId(544, 361)

    private fun cellTiles(c: CellId, tag: String): Map<Triple<Int, Int, Int>, ByteArray> {
        val out = HashMap<Triple<Int, Int, Int>, ByteArray>()
        for (z in 10..12) {
            val s = z - 10
            for (dx in 0 until (1 shl s)) for (dy in 0 until (1 shl s))
                out[Triple(z, (c.x shl s) + dx, (c.y shl s) + dy)] = "$tag:$z/$dx/$dy".padEnd(2000, '.').toByteArray()
        }
        return out
    }

    private fun cellFile(c: CellId, tag: String): File =
        File(tmp.root, "in-$tag-${c.id}.pmtiles").also { PmTiles.write(cellTiles(c, tag), it) }

    /** Reads like MapLibre: header kept, file opened by path for every read. */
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

    /** A store with one data folder and two generations: g1 (cell 0), g2 (cell 0 + cell 1, appended). */
    private class TwoGens(val store: File, val g1: File, val g2: File, val r1: StoreLayout.Record, val r2: StoreLayout.Record)

    private fun twoGens(): TwoGens {
        val store = tmp.newFolder("store")
        val data = File(store, "data-000001").apply { mkdirs() }
        val f = File(data, "base.pmtiles")
        PmTiles.merge(listOf(PmTiles.Input(cellFile(c0, "A")) { _, _, _ -> true }), f)
        val h1 = PmTilesAppend.readHeader(f)
        val r1 = StoreLayout.Record("data-000001", mapOf("base.pmtiles" to StoreLayout.Archive(f.length(), h1)))
        val res = PmTilesAppend.append(f, f.length(), h1, { _, _, _ -> true },
            listOf(PmTiles.Input(cellFile(c1, "B")) { z, x, y -> c1.ownsTile(z, x, y) }))!!
        PmTilesAppend.writeHeader(f, res.header)
        val r2 = StoreLayout.Record("data-000001", mapOf("base.pmtiles" to StoreLayout.Archive(res.length, res.header)))
        val g1 = File(store, "g000001").apply { mkdirs() }
        val g2 = File(store, "g000002").apply { mkdirs() }
        return TwoGens(store, g1, g2, r1, r2)
    }

    // ------------------------------------------------------------------------------------------- 1 record

    @Test fun theRecordGoesThroughStoreJsonAndBack() {
        val t = twoGens()
        val o = StoreLayout.toJson(t.r2, JSONObject().put("generation", 2))
        assertEquals(2, o.getInt("layout"))
        assertEquals("data-000001", o.getString("data"))
        val back = StoreLayout.fromJson(JSONObject(o.toString()))!!
        assertEquals(t.r2.data, back.data)
        assertEquals(t.r2.archives.keys, back.archives.keys)
        val a = back.archives.getValue("base.pmtiles")
        assertEquals(t.r2.archives.getValue("base.pmtiles").length, a.length)
        assertArrayEquals(t.r2.archives.getValue("base.pmtiles").header.bytes(), a.header.bytes())
        assertEquals(StoreLayout.hex(a.header.bytes()), o.getJSONObject("archives").getJSONObject("base.pmtiles").getString("header"))
    }

    @Test fun aLayoutOneStoreJsonHasNoRecord() {
        assertNull(StoreLayout.fromJson(JSONObject().put("generation", 7).put("format", 2)))
        assertNull(StoreLayout.fromJson(JSONObject().put("layout", 1)))
    }

    @Test fun aBrokenLayoutTwoRecordThrows() {
        for (o in listOf(JSONObject().put("layout", 2),
            JSONObject().put("layout", 2).put("data", "data-000001").put("archives", JSONObject().put("base.pmtiles", JSONObject().put("length", 9).put("header", "00"))),
            JSONObject().put("layout", 2).put("data", "../x").put("archives", JSONObject()))) {
            try { StoreLayout.fromJson(o); fail("must throw: $o") } catch (e: Exception) { /* expected: the generation is unreadable */ }
        }
    }

    // ------------------------------------------------------------------------------------------- 2 path

    @Test fun theArchiveIsAddressedThroughTheGenerationFolder() {
        val t = twoGens()
        val a = StoreLayout.fileOf(t.g1, "data-000001", "base.pmtiles")
        val b = StoreLayout.fileOf(t.g2, "data-000001", "base.pmtiles")
        assertTrue(a.path, a.path.endsWith("g000001/../data-000001/base.pmtiles"))
        assertTrue(b.path, b.path.endsWith("g000002/../data-000001/base.pmtiles"))
        assertTrue("two URL strings", a.path != b.path)
        assertTrue(a.isFile); assertArrayEquals(a.readBytes(), b.readBytes())
        assertEquals(File(t.store, "data-000001/base.pmtiles").length(), a.length())
    }

    // ------------------------------------------------------------------------------------------- 3 numbers

    @Test fun numbersOnlyGoUp() {
        val store = tmp.newFolder("store")
        val n = StoreLayout.Numbers(store)
        assertEquals(1, n.next(StoreLayout.Kind.G, onDisk = 0))
        assertEquals(2, n.next(StoreLayout.Kind.G, onDisk = 1))
        assertEquals(8, n.next(StoreLayout.Kind.G, onDisk = 7))
        // g000008 set aside (rollback) and deleted: on disk the highest is 7 again – 8 is never given again
        assertEquals(9, n.next(StoreLayout.Kind.G, onDisk = 7))
        assertEquals(1, n.next(StoreLayout.Kind.DATA, onDisk = 0))
        assertEquals(2, n.next(StoreLayout.Kind.DATA, onDisk = 0))
        // read again (another instance, a new process)
        val again = StoreLayout.Numbers(store)
        assertEquals(10, again.next(StoreLayout.Kind.G, onDisk = 2))
        assertEquals(3, again.next(StoreLayout.Kind.DATA, onDisk = 0))
        assertTrue(File(store, StoreLayout.NUMBERS).isFile)
        assertEquals(emptyList<String>(), Problems.snapshot().map { it.message })
    }

    @Test fun anUnreadableMarkCountsFromTheDiskAndIsReported() {
        val store = tmp.newFolder("store")
        File(store, StoreLayout.NUMBERS).writeText("{ broken")
        assertEquals(13, StoreLayout.Numbers(store).next(StoreLayout.Kind.G, onDisk = 12))
        assertTrue(Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.WARN })
        assertEquals(14, StoreLayout.Numbers(store).next(StoreLayout.Kind.G, onDisk = 0))
    }

    // ------------------------------------------------------------------------------------------- 4 hidden

    @Test fun aHiddenGenerationIsSeenByEveryInstanceOnTheFolder() {
        val store = tmp.newFolder("store")
        val sameFolder = File(store.path + "/.")
        assertNull(StoreLayout.Hidden.hidden(store))
        StoreLayout.Hidden.hide(store, 9)
        assertEquals(9, StoreLayout.Hidden.hidden(File(store.path)))
        assertEquals(9, StoreLayout.Hidden.hidden(sameFolder.absoluteFile.normalize()))
        assertNull(StoreLayout.Hidden.hidden(tmp.newFolder("other")))
        StoreLayout.Hidden.unhide(store, 8) // another number: stays hidden
        assertEquals(9, StoreLayout.Hidden.hidden(store))
        StoreLayout.Hidden.unhide(store, 9)
        assertNull(StoreLayout.Hidden.hidden(store))
    }

    // ------------------------------------------------------------------------------------------- 5 tail length

    @Test fun theTailIsNeverCutBelowALengthInUse() {
        val h = PmTiles.Header(127, 1, 128, 1, 129, 0, 129, 1, 1, 1, 1, false, 2, 2, 1, 10, 12, 0, 0, 0, 0, 10, 0, 0)
        fun rec(data: String, base: Long, terrain: Long?) = StoreLayout.Record(data,
            buildMap { put("base.pmtiles", StoreLayout.Archive(base, h)); terrain?.let { put("terrain.pmtiles", StoreLayout.Archive(it, h)) } })
        val gens = listOf(rec("data-000001", 100, 50), rec("data-000001", 300, null), rec("data-000002", 9999, 9999))
        assertEquals(mapOf("base.pmtiles" to 300L, "terrain.pmtiles" to 50L), StoreLayout.inUseLength("data-000001", gens, null))
        // the map still shows a generation that was rolled back from (longer than every one on disk)
        assertEquals(mapOf("base.pmtiles" to 400L, "terrain.pmtiles" to 50L),
            StoreLayout.inUseLength("data-000001", gens, rec("data-000001", 400, 20)))
        // in use, but on another data folder: does not count
        assertEquals(mapOf("base.pmtiles" to 300L, "terrain.pmtiles" to 50L),
            StoreLayout.inUseLength("data-000001", gens, rec("data-000002", 5000, 5000)))
    }

    // ------------------------------------------------------------------------------------------- 6 redo

    @Test fun redoPutsTheCurrentGenerationsHeadersBack() {
        val t = twoGens()
        val f = StoreLayout.fileOf(t.g1, t.r1.data, "base.pmtiles")
        val older = readLikeMapLibre(f, t.r1.archives.getValue("base.pmtiles").header)
        // the newer generation's header is on disk (g2 set aside after its headers were written): redo g1
        val r = StoreLayout.redo(t.g1, t.r1)
        assertTrue(r.readable)
        assertEquals(listOf("base.pmtiles"), r.rewritten)
        assertArrayEquals(t.r1.archives.getValue("base.pmtiles").header.bytes(), PmTilesAppend.readHeader(f).bytes())
        // a fresh reader (MapLibre after a restart) reads exactly the older generation
        assertEquals(older, readLikeMapLibre(f, PmTilesAppend.readHeader(f)))
        assertTrue(older.keys.all { id -> PmTiles.tileIdToZxy(id).let { (z, x, y) -> c0.ownsTile(z, x, y) } })
        PmTilesAppend.verify(f, PmTilesAppend.readHeader(f))
        // idempotent
        assertEquals(emptyList<String>(), StoreLayout.redo(t.g1, t.r1).rewritten)
        // and back to g2
        assertEquals(listOf("base.pmtiles"), StoreLayout.restoreHeaders(t.g2, t.r2).rewritten)
        assertEquals(readLikeMapLibre(f, t.r2.archives.getValue("base.pmtiles").header), readLikeMapLibre(f, PmTilesAppend.readHeader(f)))
    }

    @Test fun aShortOrMissingArchiveMakesTheGenerationUnreadableAndNothingIsWritten() {
        val t = twoGens()
        val f = StoreLayout.fileOf(t.g2, t.r2.data, "base.pmtiles")
        PmTilesAppend.writeHeader(f, t.r1.archives.getValue("base.pmtiles").header)
        val before = f.readBytes()
        RandomAccessFile(f, "rw").use { it.setLength(t.r2.archives.getValue("base.pmtiles").length - 1) }
        val cut = f.readBytes()
        val r = StoreLayout.redo(t.g2, t.r2)
        assertFalse(r.readable)
        assertTrue(r.problem!!, r.problem!!.contains("base.pmtiles"))
        assertArrayEquals("no header written into a short file", cut, f.readBytes())
        assertTrue(Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
        assertTrue(before.size > cut.size)
        // missing
        val withMissing = StoreLayout.Record(t.r1.data, t.r1.archives + ("terrain.pmtiles" to t.r1.archives.getValue("base.pmtiles")))
        assertFalse(StoreLayout.redo(t.g1, withMissing).readable)
    }

    // ------------------------------------------------------------------------------------------- 7 dead bytes

    @Test fun deadBytesAreWhatTheDirectoryDoesNotPointTo() {
        val f = File(tmp.root, "d.pmtiles")
        PmTiles.merge(listOf(PmTiles.Input(cellFile(c0, "A")) { _, _, _ -> true }), f)
        val h0 = PmTilesAppend.readHeader(f)
        // a fresh archive (today's merge: head + directories before the data section): nothing dead
        assertEquals(0L, StoreLayout.deadBytes(f, h0))
        val tileBytes = f.length() - h0.dataOffset
        // replace the cell: every old tile is dead now
        val res = PmTilesAppend.append(f, f.length(), h0, { _, _, _ -> false },
            listOf(PmTiles.Input(cellFile(c0, "A2")) { z, x, y -> c0.ownsTile(z, x, y) }))!!
        val dead = StoreLayout.deadBytes(f, res.header)
        assertTrue("dead $dead ≥ old tiles $tileBytes", dead >= tileBytes)
        assertEquals(res.deadBytes, dead)
        assertTrue(StoreLayout.needsCompaction(dead, f.length()))
        assertFalse(StoreLayout.needsCompaction(30, 100))
        assertTrue(StoreLayout.needsCompaction(31, 100))
        assertFalse(StoreLayout.needsCompaction(0, 0))
    }

    // ------------------------------------------------------------------------------------------- 8 crash points

    @Test fun anArmedPointCrashesOnceAndTheRestRunThrough() {
        StoreLayout.Faults.afterAppend(0); StoreLayout.Faults.beforeRename(); StoreLayout.Faults.afterRename(); StoreLayout.Faults.afterHeader(3)
        StoreLayout.Faults.arm(StoreLayout.Faults.afterHeaderPoint(2))
        StoreLayout.Faults.afterHeader(1)
        try { StoreLayout.Faults.afterHeader(2); fail("armed point must crash") } catch (e: StoreLayout.CrashForTest) {
            assertEquals("afterHeader:2", e.point)
        }
        StoreLayout.Faults.afterHeader(2) // fired once
        // a crash is not an Exception: the store's catch-all (fallback to the rewrite) must not swallow it
        assertFalse(Exception::class.java.isAssignableFrom(StoreLayout.CrashForTest::class.java))
        StoreLayout.Faults.arm("beforeRename")
        try { StoreLayout.Faults.beforeRename(); fail() } catch (e: StoreLayout.CrashForTest) { assertEquals("beforeRename", e.point) }
        StoreLayout.Faults.armFailure("afterRename")
        try { StoreLayout.Faults.afterRename(); fail() } catch (e: java.io.IOException) { assertTrue(e.message!!.contains("afterRename")) }
        StoreLayout.Faults.afterRename()
        val seen = ArrayList<String>()
        StoreLayout.Faults.observe = { seen += it }
        StoreLayout.Faults.beforeRename(); StoreLayout.Faults.afterHeader(0)
        assertEquals(listOf("beforeRename", "afterHeader:0"), seen)
        StoreLayout.Faults.disarm()
        assertEquals(listOf("afterAppend:0", "afterAppend:1", "beforeRename", "afterRename", "afterHeader:0", "afterHeader:1"),
            StoreLayout.Faults.points(archives = 2))
    }
}
