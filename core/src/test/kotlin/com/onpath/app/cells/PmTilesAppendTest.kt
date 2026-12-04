package com.onpath.app.cells

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import kotlin.random.Random

/**
 * Step 2 of the map JOIN plan (docs/team/items/2026-12-04-map-join-append-spec.md §2, §6, §9): appending to a tile
 * archive gives, tile for tile, what today's full rewrite ([PmTiles.merge], inputs as [CellStore.apply] builds them)
 * gives – the oracle T1 at archive level – and never changes a byte an older header points to (T3).
 */
class PmTilesAppendTest {
    @get:Rule val tmp = TemporaryFolder()

    // ------------------------------------------------------------------------------------------- the small world

    /** Two region packages side by side, cells in both, a region archive over all of it (z0–12). */
    private val p1 = CellId(66, 42, CellId.PACKAGE_Z)
    private val p2 = CellId(67, 42, CellId.PACKAGE_Z)
    private val cells = listOf(CellId(528, 336), CellId(529, 336), CellId(530, 337), CellId(535, 343), CellId(536, 336), CellId(537, 340))
    private val packages = listOf(p1, p2)

    private fun under(c: CellId, maxZ: Int): List<Triple<Int, Int, Int>> = (c.z..maxZ).flatMap { z ->
        val k = z - c.z
        (0 until (1 shl k)).flatMap { dx -> (0 until (1 shl k)).map { dy -> Triple(z, (c.x shl k) + dx, (c.y shl k) + dy) } }
    }

    /** Tile bytes: random, but some tiles of one input share one array (stored once – "ocean" tiles, runs in the store). */
    private fun tiles(keys: List<Triple<Int, Int, Int>>, r: Random, tag: String): Map<Triple<Int, Int, Int>, ByteArray> {
        val shared = "$tag-shared".toByteArray() + ByteArray(r.nextInt(5, 40)) { r.nextInt().toByte() }
        return keys.filter { r.nextInt(10) != 0 } // some tiles missing in every input
            .associateWith { k -> if (r.nextInt(4) == 0) shared else ("$tag-${k}".toByteArray() + ByteArray(r.nextInt(1, 300)) { r.nextInt().toByte() }) }
    }

    private fun regionFile(r: Random): File {
        val keys = ArrayList<Triple<Int, Int, Int>>()
        // z0–6: the ancestors of the two packages; z7–9: under the packages; z10–12: under every cell + a few others
        for (z in 0 until CellId.PACKAGE_Z) { keys += Triple(z, p1.x shr (7 - z), p1.y shr (7 - z)); keys += Triple(z, p2.x shr (7 - z), p2.y shr (7 - z)) }
        for (p in packages) keys += under(p, 9)
        for (c in cells + CellId(531, 338) + CellId(538, 341)) keys += under(c, 12)
        return File(tmp.root, "region.pmtiles").also { PmTiles.write(tiles(keys.distinct(), r, "region"), it) }
    }

    private var fileNo = 0
    private fun cellFile(c: CellId, r: Random): File = File(tmp.root, "in-${fileNo++}-${c.id}.pmtiles").also {
        // a package's file also carries z10 tiles (not its own: ownsTile leaves them out)
        PmTiles.write(tiles(if (c.isPackage) under(c, 10) else under(c, 12), r, "${c.id}-$fileNo"), it)
    }

    // ------------------------------------------------------------------------------------------- the two stores

    /** Today's rule for the region package's tiles (CellStore.apply). */
    private fun regionOwns(ids: Set<CellId>, z: Int, x: Int, y: Int): Boolean {
        if (ids.isEmpty()) return false // no cells: no region joined (apply: region = emptyMap())
        if (ids.any { it.isPackage } && z < CellId.Z) return false
        return CellId.ofTile(z, x, y)?.let { it !in ids } ?: true
    }

    /** One join: the cells of the store after it (cell → its file) and which added cells only reuse their old file. */
    private class Step(val cells: Map<CellId, File>, val reuse: Set<CellId>)

    /** The rewrite store: every step a new file from today's merge, exactly as CellStore.apply builds the inputs. */
    private inner class RewriteStore(val region: File?) {
        var file: File? = null
        var ids: Set<CellId> = emptySet()
        var n = 0
        fun join(before: Map<CellId, File>, s: Step) {
            val added = s.cells.filter { (c, f) -> before[c] != f || c in s.reuse }.keys
            val kept = s.cells.keys - added
            val all = s.cells.keys
            val inputs = ArrayList<PmTiles.Input>()
            if (region != null && all.isNotEmpty()) inputs += PmTiles.Input(region) { z, x, y -> regionOwns(all, z, x, y) }
            file?.takeIf { kept.isNotEmpty() }?.let { f -> inputs += PmTiles.Input(f) { z, x, y -> CellId.ofTile(z, x, y)?.let { it in kept } ?: false } }
            for (c in added) {
                // reuse: the same tiles, taken from the previous store
                val src = if (c in s.reuse) file!! else s.cells.getValue(c)
                inputs += PmTiles.Input(src) { z, x, y -> c.ownsTile(z, x, y) }
            }
            val out = File(tmp.root, "rewrite-${n++}.pmtiles")
            file = if (inputs.isEmpty()) null else PmTiles.merge(inputs, out)?.let { out }
            ids = all
        }
        fun tiles(): Map<Long, List<Byte>> = file?.let { readAll(it, null) } ?: emptyMap()
    }

    /** The append store: one file, appended to; the committed (length, header) kept beside it as store.json would. */
    private inner class AppendStore(val region: File?) {
        var file: File? = null
        var length = 0L
        var header: PmTiles.Header? = null
        var ids: Set<CellId> = emptySet()
        var n = 0
        val dead = ArrayList<Long>()

        fun join(before: Map<CellId, File>, s: Step) {
            val added = s.cells.filter { (c, f) -> before[c] != f || c in s.reuse }.keys
            val reuse = s.reuse
            val kept = s.cells.keys - added
            val stays = kept + reuse
            val old = ids; val all = s.cells.keys
            val f = file; val h = header
            if (f == null || h == null) { compact(before, s); return }
            val keepOld = { z: Int, x: Int, y: Int ->
                val owner = CellId.ofTile(z, x, y)
                (owner != null && owner in stays) || (region != null && regionOwns(old, z, x, y) && regionOwns(all, z, x, y))
            }
            val inputs = ArrayList<PmTiles.Input>()
            if (region != null) inputs += PmTiles.Input(region) { z, x, y -> regionOwns(all, z, x, y) && !regionOwns(old, z, x, y) }
            for (c in added - reuse) inputs += PmTiles.Input(s.cells.getValue(c)) { z, x, y -> c.ownsTile(z, x, y) }
            // a crash left bytes behind the committed length: the next append cuts them
            if (n % 3 == 1) RandomAccessFile(f, "rw").use { it.seek(it.length()); it.write(ByteArray(777) { 0x5a }) }
            val r = PmTilesAppend.append(f, length, h, keepOld, inputs, cutTo = length)
            n++
            ids = all
            if (r == null) { file = null; header = null; length = 0; return }
            PmTilesAppend.writeHeader(f, r.header)
            header = r.header; length = r.length
            assertEquals(f.length(), r.length)
            dead += r.deadBytes
            PmTilesAppend.verify(f, r.header)
            PmTiles.verify(f) // the header on disk is the new one: any reader opens it
        }

        /** The full rewrite (compaction): today's merge into a fresh file, from the append store as the previous one. */
        fun compact(before: Map<CellId, File>, s: Step) {
            val added = s.cells.filter { (c, f) -> before[c] != f || c in s.reuse }.keys
            val kept = s.cells.keys - added
            val all = s.cells.keys
            val inputs = ArrayList<PmTiles.Input>()
            if (region != null && all.isNotEmpty()) inputs += PmTiles.Input(region) { z, x, y -> regionOwns(all, z, x, y) }
            file?.takeIf { kept.isNotEmpty() }?.let { f -> inputs += PmTiles.Input(f) { z, x, y -> CellId.ofTile(z, x, y)?.let { it in kept } ?: false } }
            for (c in added) inputs += PmTiles.Input(if (c in s.reuse) file!! else s.cells.getValue(c)) { z, x, y -> c.ownsTile(z, x, y) }
            val out = File(tmp.root, "data-${n++}.pmtiles")
            val r = if (inputs.isEmpty()) null else PmTiles.merge(inputs, out)
            ids = all
            if (r == null) { file = null; header = null; length = 0; return }
            file = out; length = out.length()
            header = PmTilesAppend.readHeader(out)
        }

        fun tiles(): Map<Long, List<Byte>> = file?.let { readAll(it, header) } ?: emptyMap()
    }

    /** Every tile id → bytes (runs resolved), read with [header] (null = the one on disk). */
    private fun readAll(f: File, header: PmTiles.Header?): Map<Long, List<Byte>> {
        val out = HashMap<Long, List<Byte>>()
        PmTilesAppend.View(f, header ?: PmTilesAppend.readHeader(f)).use { v ->
            for (e in v.entries()) { val b = v.tileBytes(e).toList(); for (id in e.tileId until e.tileId + e.runLength) out[id] = b }
        }
        return out
    }

    /**
     * Reads every tile the way MapLibre Native 13.7.1 does (pmtiles_file_source.cpp, local_file_request.cpp): the
     * header taken once and kept, every directory and tile fetched by (offset, length) from it, the file opened by path
     * for each single read and closed again.
     */
    private fun readLikeMapLibre(f: File, header: PmTiles.Header): Map<Long, List<Byte>> {
        fun fetch(off: Long, len: Long): ByteArray = RandomAccessFile(f.path, "r").use { r ->
            ByteArray(len.toInt()).also { r.seek(off); r.readFully(it) }
        }
        val out = HashMap<Long, List<Byte>>()
        fun walk(off: Long, len: Long, depth: Int) {
            for (e in PmTiles.decodeDirectory(PmTiles.decompress(fetch(off, len), header.internalCompression))) {
                if (e.runLength == 0L) { walk(header.leafOffset + e.offset, e.length, depth + 1); continue }
                val b = fetch(header.dataOffset + e.offset, e.length).toList()
                for (id in e.tileId until e.tileId + e.runLength) out[id] = b
            }
        }
        walk(header.rootOffset, header.rootLength, 0)
        return out
    }

    // ------------------------------------------------------------------------------------------- T1

    /** A random next state of the store: add a cell / package, replace by a new version, reuse, remove. */
    private fun nextStep(cur: Map<CellId, File>, r: Random): Pair<String, Step> {
        val m = LinkedHashMap(cur)
        val absent = (cells + packages).filter { it !in m }
        val present = m.keys.toList()
        val pick = r.nextInt(100)
        return when {
            present.isEmpty() || (pick < 30 && absent.isNotEmpty()) -> {
                // add one or several at once (a batch of areas)
                val k = r.nextInt(1, minOf(3, absent.size) + 1)
                val add = absent.shuffled(r).take(k)
                for (c in add) m[c] = cellFile(c, r)
                "add ${add.joinToString()}" to Step(m, emptySet())
            }
            pick < 45 -> { val c = present.random(r); m[c] = cellFile(c, r); "replace $c" to Step(m, emptySet()) }
            pick < 60 -> { val c = present.random(r); "reuse $c" to Step(m, setOf(c)) }
            pick < 75 && m.keys.any { it.isPackage } -> {
                val c = m.keys.filter { it.isPackage }.random(r); m.remove(c); "remove package $c" to Step(m, emptySet())
            }
            else -> {
                val c = present.random(r); m.remove(c)
                if (r.nextBoolean() && absent.isNotEmpty()) { val a = absent.random(r); m[a] = cellFile(a, r); "remove $c + add $a" to Step(m, emptySet()) }
                else "remove $c" to Step(m, emptySet())
            }
        }
    }

    private fun runOracle(seed: Int, withRegion: Boolean, steps: Int, compactAt: Set<Int> = emptySet()) {
        val r = Random(seed)
        val region = if (withRegion) regionFile(r) else null
        val ref = RewriteStore(region)
        val app = AppendStore(region)
        var cur: Map<CellId, File> = emptyMap()
        for (i in 0 until steps) {
            val (what, s) = nextStep(cur, r)
            ref.join(cur, s)
            if (i in compactAt) app.compact(cur, s) else app.join(cur, s)
            cur = s.cells
            val a = app.tiles(); val b = ref.tiles()
            assertEquals("seed $seed step $i ($what): tile ids", b.keys.sorted(), a.keys.sorted())
            for ((id, bytes) in b) assertEquals("seed $seed step $i ($what): tile $id", bytes, a[id])
        }
    }

    @Test fun appendGivesTheRewritesTilesWithRegion() { for (seed in 1..12) runOracle(seed, withRegion = true, steps = 14) }

    @Test fun appendGivesTheRewritesTilesWithoutRegion() { for (seed in 101..108) runOracle(seed, withRegion = false, steps = 14) }

    @Test fun appendGoesOnAfterACompaction() { for (seed in 201..206) runOracle(seed, withRegion = true, steps = 16, compactAt = setOf(5, 11)) }

    /** The cases the random walk might miss: the last package goes (region z7–9 back), the last cell goes. */
    @Test fun removingTheLastPackageBringsTheRegionBack() {
        val r = Random(9)
        val region = regionFile(r)
        val ref = RewriteStore(region); val app = AppendStore(region)
        val c = cells[0]
        val seq = listOf(
            mapOf(c to cellFile(c, r)),
            mapOf(c to cellFile(c, r), p1 to cellFile(p1, r)),
            mapOf(c to cellFile(c, r)),
            mapOf(c to cellFile(c, r), cells[4] to cellFile(cells[4], r)),
            mapOf(cells[4] to cellFile(cells[4], r)),
        )
        var cur: Map<CellId, File> = emptyMap()
        for ((i, m) in seq.withIndex()) {
            val s = Step(m, emptySet())
            ref.join(cur, s); app.join(cur, s); cur = m
            assertEquals("step $i", ref.tiles(), app.tiles())
        }
        // region z7–9 are in again after the package went
        val z8 = PmTiles.zxyToTileId(8, p1.x shl 1, p1.y shl 1)
        assertTrue(app.tiles().containsKey(z8))
    }

    // ------------------------------------------------------------------------------------------- T3

    /** A reader that took its header before a join (what MapLibre does) reads the same bytes after 1 and 3 more joins. */
    @Test fun anOldHeaderStaysValid() {
        val r = Random(31)
        val region = regionFile(r)
        val app = AppendStore(region)
        var cur: Map<CellId, File> = emptyMap()
        fun join(s: Step) { app.join(cur, s); cur = s.cells }
        join(Step(mapOf(cells[0] to cellFile(cells[0], r), cells[1] to cellFile(cells[1], r)), emptySet()))
        join(Step(cur + (cells[2] to cellFile(cells[2], r)), emptySet()))
        val f = app.file!!
        val h0 = app.header!!
        val before = readAll(f, h0)
        assertEquals(before, readLikeMapLibre(f, h0))
        val open = PmTiles.Reader(f) // holds the file open with the header on disk now (= h0)
        val openBefore = open.entries().associate { it.tileId to open.tileBytes(it).toList() }
        // replace one cell, remove one, add two: bytes of the old view are never touched
        join(Step(cur + (cells[0] to cellFile(cells[0], r)), emptySet()))
        assertEquals(before, readAll(f, h0))
        join(Step(cur - cells[1], emptySet()))
        join(Step(cur + (cells[3] to cellFile(cells[3], r)), emptySet()))
        join(Step(cur + (p1 to cellFile(p1, r)), emptySet()))
        assertEquals(before, readAll(f, h0))
        assertEquals(before, readLikeMapLibre(f, h0))
        assertEquals(openBefore, open.entries().associate { it.tileId to open.tileBytes(it).toList() })
        open.close()
        assertTrue("the append store grew", f.length() > h0.dataOffset + h0.dataLength)
    }

    // ------------------------------------------------------------------------------------------- details

    /** The file is shorter than a length a generation or the map still uses: append throws and writes nothing. */
    @Test fun aFileShorterThanALengthInUseThrows() {
        val r = Random(6)
        val f = File(tmp.root, "s.pmtiles")
        PmTiles.merge(listOf(PmTiles.Input(cellFile(cells[0], r)) { _, _, _ -> true }), f)
        val h = PmTilesAppend.readHeader(f); val l = f.length()
        val add = cellFile(cells[1], r)
        val bytes = f.readBytes()
        try {
            PmTilesAppend.append(f, l, h, { _, _, _ -> true }, listOf(PmTiles.Input(add) { z, x, y -> cells[1].ownsTile(z, x, y) }), cutTo = l + 4096)
            org.junit.Assert.fail("append on a file shorter than cutTo must throw")
        } catch (e: java.io.IOException) {
            assertTrue(e.message!!, e.message!!.contains("needs ${l + 4096}"))
        }
        assertArrayEquals("nothing written", bytes, f.readBytes())
    }

    @Test fun aTailBehindTheCommittedLengthIsCut() {
        val r = Random(5)
        val f = File(tmp.root, "a.pmtiles")
        PmTiles.merge(listOf(PmTiles.Input(cellFile(cells[0], r)) { _, _, _ -> true }), f)
        val h = PmTilesAppend.readHeader(f); val l = f.length()
        RandomAccessFile(f, "rw").use { it.seek(l); it.write(ByteArray(5000) { 7 }) }
        val add = cellFile(cells[1], r)
        val res = PmTilesAppend.append(f, l, h, { _, _, _ -> true }, listOf(PmTiles.Input(add) { z, x, y -> cells[1].ownsTile(z, x, y) }), cutTo = l)!!
        assertEquals(f.length(), res.length)
        // the new tiles start right at the committed length: the junk is gone
        val firstNew = PmTilesAppend.View(f, res.header).use { v -> v.entries().filter { cells[1].ownsTile(PmTiles.tileIdToZxy(it.tileId)) }.minOf { it.offset } }
        assertEquals(l, h.dataOffset + firstNew)
        assertEquals(res.bytesPerInput[0], PmTiles.Reader(add).use { r2 -> r2.entries().map { it.offset to it.length }.distinct().sumOf { it.second } })
    }

    @Test fun replacedTilesCountAsDeadBytes() {
        val r = Random(6)
        val f = File(tmp.root, "a.pmtiles")
        PmTiles.merge(listOf(PmTiles.Input(cellFile(cells[0], r)) { _, _, _ -> true }), f)
        var h = PmTilesAppend.readHeader(f); var l = f.length()
        val a1 = PmTilesAppend.append(f, l, h, { _, _, _ -> true }, listOf(PmTiles.Input(cellFile(cells[1], r)) { z, x, y -> cells[1].ownsTile(z, x, y) }), cutTo = l)!!
        PmTilesAppend.writeHeader(f, a1.header); h = a1.header; l = a1.length
        val c0 = PmTiles.Reader(f).use { rd -> rd.entries().filter { cells[0].ownsTile(PmTiles.tileIdToZxy(it.tileId)) }.map { it.offset to it.length }.distinct().sumOf { it.second } }
        val a2 = PmTilesAppend.append(f, l, h, { z, x, y -> !cells[0].ownsTile(z, x, y) },
            listOf(PmTiles.Input(cellFile(cells[0], r)) { z, x, y -> cells[0].ownsTile(z, x, y) }), cutTo = l)!!
        assertTrue("dead ${a2.deadBytes} ≥ replaced $c0", a2.deadBytes >= c0)
    }

    @Test fun incompatibleInputsThrow() {
        val f = File(tmp.root, "a.pmtiles")
        PmTiles.write(mapOf(Triple(10, 528, 336) to byteArrayOf(1)), f)
        val png = File(tmp.root, "b.pmtiles")
        PmTiles.write(mapOf(Triple(10, 529, 336) to byteArrayOf(2)), png, tileType = 2, tileCompression = 1)
        val h = PmTilesAppend.readHeader(f)
        try {
            PmTilesAppend.append(f, f.length(), h, { _, _, _ -> true }, listOf(PmTiles.Input(png) { _, _, _ -> true }), cutTo = f.length())
            throw AssertionError("no exception")
        } catch (e: PmTiles.IncompatibleException) { /* expected: PNG into an MVT archive */ }
        assertEquals(h.bytes().toList(), PmTilesAppend.readHeader(f).bytes().toList())
    }

    @Test fun tileReadsByHeader() {
        val f = File(tmp.root, "a.pmtiles")
        val b = byteArrayOf(1, 2, 3)
        PmTiles.write(mapOf(Triple(10, 528, 336) to b), f)
        PmTilesAppend.View(f, PmTilesAppend.readHeader(f)).use { assertArrayEquals(b, it.tile(10, 528, 336)) }
    }

    /** Numbers for the report (ONPATH_BENCH=1): +1 cell into ~100 MB, append vs today's merge. */
    @Test fun bench() {
        assumeTrue(System.getenv("ONPATH_BENCH") == "1")
        val r = Random(1)
        val big = File(tmp.root, "big.pmtiles")
        // ~100 MB: 6 cells × (z10–14, 341 tiles) × ~48 KB
        val keys = cells.flatMap { under(it, 14) }
        val blob = ByteArray(48_000) { r.nextInt().toByte() }
        PmTiles.write(keys.associateWith { k -> blob.copyOf().also { it[0] = k.first.toByte(); it[1] = k.second.toByte(); it[2] = k.third.toByte() } }, big)
        val add = File(tmp.root, "add.pmtiles")
        val c = CellId(531, 338)
        PmTiles.write(under(c, 14).associateWith { blob.copyOf().also { b -> b[3] = 1; b[4] = it.second.toByte(); b[5] = it.third.toByte() } }, add)
        val out = File(tmp.root, "out.pmtiles")
        val t0 = System.nanoTime()
        PmTiles.merge(listOf(PmTiles.Input(big) { _, _, _ -> true }, PmTiles.Input(add) { z, x, y -> c.ownsTile(z, x, y) }), out)
        val t1 = System.nanoTime()
        val h = PmTilesAppend.readHeader(big)
        val res = PmTilesAppend.append(big, big.length(), h, { _, _, _ -> true }, listOf(PmTiles.Input(add) { z, x, y -> c.ownsTile(z, x, y) }), cutTo = big.length())!!
        PmTilesAppend.writeHeader(big, res.header)
        val t2 = System.nanoTime()
        println("BENCH store ${out.length() / 1_048_576} MB, +1 cell (${add.length() / 1_048_576} MB): merge ${(t1 - t0) / 1_000_000} ms, append ${(t2 - t1) / 1_000_000} ms")
    }

    private fun CellId.ownsTile(t: Triple<Int, Int, Int>) = ownsTile(t.first, t.second, t.third)
}
