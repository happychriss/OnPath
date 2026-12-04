package com.onpath.app.cells

import com.onpath.app.debug.Problems
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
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
    private val tileLayers = CellStore.ARCHIVES

    // ------------------------------------------------------------------------------------------- to fill in at integration

    /** [compactAt]: 100 = never compact (the fixtures' region makes every added cell's area dead bytes). */
    private fun store(data: File, append: Boolean, compactAt: Int = 100, free: (File) -> Long = { it.usableSpace }): CellStore =
        CellStore(data, append = { append }, freeSpace = free).also { it.compactAt = compactAt }
    private fun fileOf(g: CellStore.Generation, name: String): File = g.file(name)
    private fun recordOf(g: CellStore.Generation): StoreLayout.Record? = g.record
    /** "append" or "rewrite: <why>" of the last join. */
    private fun lastMode(s: CellStore): String = s.lastJoin!!.mode
    private fun redoAtStart(s: CellStore): Unit = s.redoAtStart()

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

    /** Every POI feature – coordinates and all properties – as text, sorted. */
    private fun poiFeatures(g: CellStore.Generation): List<String> {
        val out = ArrayList<String>()
        val f = File(g.dir, CellStore.POIS)
        if (f.isFile) GeoJsonMerge.forEachFeature(f) { out += it.toString() }
        return out.sorted()
    }

    /** What store.json says of each cell, without the install time (each store joins at its own moment). */
    private fun cellRecords(g: CellStore.Generation) =
        g.cells.map { listOf(it.id, it.version, it.built, it.format, it.bytes, it.addressBytes, it.wayclass, it.sha, it.content) }

    /** The same joins on a rewrite store (switch off): the oracle. */
    private class Ref(val s: CellStore)
    private fun ref(region: Boolean = true): Ref {
        val data = tmp.newFolder()
        if (region) CellFixtures.region(data)
        return Ref(store(data, append = false))
    }

    private fun assertSame(ref: CellStore.Generation, got: CellStore.Generation) {
        assertEquals(ref.cellIds, got.cellIds)
        // the region files and their sizes (the time part is each test folder's own copy)
        assertEquals("region", ref.region.mapValues { it.value.substringBefore(':') }, got.region.mapValues { it.value.substringBefore(':') })
        assertEquals("store.json cells", cellRecords(ref), cellRecords(got))
        assertEquals(tiles(ref) { File(ref.dir, it) }, tiles(got) { fileOf(got, it) })
        assertEquals("POI features", poiFeatures(ref), poiFeatures(got))
    }

    /**
     * What a later version checks before it reuses the store ([CellStore.reusable]): each cell's [CellStore.tileHash]
     * in every layer and its [CellStore.poiHashes] are the rewrite store's.
     */
    private fun assertSameHashes(ref: CellStore.Generation, got: CellStore.Generation, why: String) {
        val cells = ref.cellIds.filter { !it.isPackage }.toSet()
        for (c in cells) for (n in CellStore.LAYERS) {
            val fr = ref.file(n); val fg = fileOf(got, n)
            if (fr.isFile) assertEquals("$why $c $n", CellStore.tileHash(fr, c), CellStore.tileHash(fg, c))
        }
        val pr = File(ref.dir, CellStore.POIS)
        if (pr.isFile) assertEquals("$why POIs", CellStore.poiHashes(pr, cells), CellStore.poiHashes(File(got.dir, CellStore.POIS), cells))
    }

    /**
     * A new process on the same store: the process-wide state goes through the one documented hook
     * ([CellStore.forget]), then the real start-up path ([CellStore.redoAtStart], as MapCells runs it). A join that
     * ended – also by an Error – never leaves a generation hidden.
     */
    private fun restart(s: CellStore): CellStore {
        StoreLayout.Faults.disarm()
        assertNull("an ended join left a generation hidden", StoreLayout.Hidden.hidden(s.storeDir))
        CellStore.forget(s.storeDir)
        return store(s.dataDir, append = true).also { redoAtStart(it) }
    }

    // ------------------------------------------------------------------------------------------- T2 crash at every point

    /**
     * A crash at every write point of a join that appends cell c to a and b: after the restart the right generation is
     * current (before the rename: the old one; from the rename on: the new one), every tile reads as the rewrite store's,
     * the next join works.
     */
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
            // a crash in the middle of the next archive's append: part of its tail is on disk (review 2026-12-04)
            if (point.startsWith("afterAppend:")) tileLayers.getOrNull(point.substringAfter(':').toInt() + 1)?.let { n ->
                recordOf(g1)?.archives?.get(n)?.let { StoreLayout.fileOf(g1.dir, recordOf(g1)!!.data, n).appendBytes(ByteArray(3000) { 7 }) }
            }
            val after = restart(s)
            val cur = after.current()!!
            val committed = points.indexOf(point) > points.indexOf("beforeRename")
            assertEquals(point, if (committed) r2.cellIds else r1.cellIds, cur.cellIds)
            assertSame(if (committed) r2 else r1, cur)
            for (n in tileLayers) recordOf(cur)?.archives?.get(n)?.let { rec ->
                assertArrayEquals("$point $n header on disk", rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
            }
            // not committed: the join of c is done again (as MapCells does with the download still on disk)
            if (!committed) {
                assertSame(r2, after.apply(add = listOf(download(after, c))))
                assertEquals(point, "append", lastMode(after))
            }
            // the next join appends and matches
            val g3 = after.apply(add = listOf(download(after, d)))
            assertEquals(point, "append", lastMode(after))
            assertSame(r.s.apply(add = listOf(download(r.s, d))), g3)
            assertTrue(g3.number > g1.number)
            for ((n, rec) in recordOf(g3)!!.archives) assertEquals("$point $n: no tail left", rec.length, fileOf(g3, n).length())
        }
    }

    /** §9.4: between the rename and the last header, the process still sees the old generation (mapDir, current). */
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
    @Test fun manyReplacedCellsCompact() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true, compactAt = 30); val r = ref()
        s.apply(add = listOf(download(s, a), download(s, b))); r.s.apply(add = listOf(download(r.s, a), download(r.s, b)))
        var compacted = false
        for (v in 2..6) {
            val g = s.apply(add = listOf(download(s, a, "v$v"), download(s, b, "v$v")))
            assertSame(r.s.apply(add = listOf(download(r.s, a, "v$v"), download(r.s, b, "v$v"))), g)
            if (lastMode(s).contains("dead")) compacted = true
        }
        assertTrue("a compaction ran", compacted)
    }

    // ------------------------------------------------------------------------------------------- T1 at store level

    private val e = CellId(545, 361) // outside the region package's 2 × 2 cells
    private val pkg = CellId.packageOf(a)

    private fun pkgDownload(s: CellStore, version: String): CellStore.Download {
        val dir = File(File(s.downloadDir, pkg.id), version)
        return CellStore.Download(CellFixtures.pkg(dir, pkg, version), dir)
    }

    /** [d] as the app downloads it: without the files the installed version already has. */
    private fun withReuse(s: CellStore, d: CellStore.Download): CellStore.Download {
        val r = s.reusable(d.manifest) ?: return d
        r.names.forEach { File(d.dir, it).delete() }
        s.writeManifest(d.dir, d.manifest, r)
        return d.copy(reuse = r)
    }

    private sealed class Op {
        data class Add(val cells: List<Pair<CellId, String>>) : Op()
        data class Partial(val cell: CellId, val version: String, val baseTag: String) : Op()
        data class Remove(val cell: CellId) : Op()
        data class AddPkg(val version: String) : Op()
        object RemovePkg : Op()
    }

    private fun run(s: CellStore, op: Op): CellStore.Generation = when (op) {
        is Op.Add -> s.apply(add = op.cells.map { (c, tag) -> download(s, c, "v-$tag", tag) })
        // a new version that changes only the base layer: the others are left to the installed version
        is Op.Partial -> {
            val old = s.current()!!.cell(op.cell)!!
            // version "v-<tag of the other layers>.<step>": the other layers keep their bytes, base gets new ones
            val oldTag = old.version.removePrefix("v-").substringBefore(".")
            val version = "v-$oldTag.${op.version}"
            val dir = File(File(s.downloadDir, op.cell.id), version)
            val m = CellFixtures.cell(dir, op.cell, version, oldTag, tags = mapOf("base.pmtiles" to op.baseTag))
            s.apply(add = listOf(withReuse(s, CellStore.Download(m, dir))))
        }
        is Op.Remove -> s.apply(remove = setOf(op.cell))
        is Op.AddPkg -> s.apply(add = listOf(pkgDownload(s, op.version)))
        Op.RemovePkg -> s.apply(remove = setOf(pkg))
    }

    private fun randomOp(r: kotlin.random.Random, installed: Set<CellId>, step: Int): Op {
        val pool = listOf(a, b, c, d, e)
        val cells = installed.filter { !it.isPackage }
        return when (r.nextInt(10)) {
            0, 1, 2 -> Op.Add((1..r.nextInt(1, 3)).map { pool[r.nextInt(pool.size)] }.distinct().map { it to "T${r.nextInt(4)}" })
            3, 4 -> if (cells.isEmpty()) Op.Add(listOf(a to "T0")) else cells[r.nextInt(cells.size)].let { c ->
                Op.Partial(c, "p$step", "P${r.nextInt(3)}") }
            5, 6 -> if (cells.size < 2) Op.Add(listOf(b to "T1")) else Op.Remove(cells[r.nextInt(cells.size)])
            7 -> Op.AddPkg("2026-12-0${r.nextInt(1, 4)}")
            8 -> if (pkg in installed) Op.RemovePkg else Op.AddPkg("2026-12-01")
            else -> Op.Add(listOf(pool[r.nextInt(pool.size)] to "T${r.nextInt(4)}"))
        }
    }

    /**
     * T1: random sequences (add, replace, partial new version with reuse, remove a cell, add / remove the package, region
     * present or not) on an append store and on a rewrite store: after every step the same cells, the same tile id →
     * bytes in every archive as MapLibre reads it, the same POIs. Appends and compactions both happen.
     */
    @Test fun anAppendStoreAlwaysEqualsTheRewriteStore() {
        val modes = HashMap<String, Int>()
        for (seed in 1..10) for (withRegion in listOf(true, false)) {
            val r = kotlin.random.Random(seed * 31 + (if (withRegion) 1 else 0))
            val dataA = tmp.newFolder(); val dataR = tmp.newFolder()
            if (withRegion) { CellFixtures.region(dataA); CellFixtures.region(dataR) }
            val app = store(dataA, append = true, compactAt = 30); val ref = store(dataR, append = false)
            for (step in 0 until 14) {
                val op = randomOp(r, app.current()?.cellIds.orEmpty(), step)
                val ga = run(app, op); val gr = run(ref, op)
                val mode = lastMode(app).substringBefore(" (").substringBefore(":").let { if (lastMode(app).contains("dead")) "compaction" else it }
                modes[mode] = (modes[mode] ?: 0) + 1
                try { assertSame(gr, ga) } catch (x: AssertionError) { throw AssertionError("seed $seed region $withRegion step $step $op (${lastMode(app)})", x) }
                assertEquals("seed $seed step $step", gr.cells.map { it.id to it.version }, ga.cells.map { it.id to it.version })
                assertSameHashes(gr, ga, "seed $seed region $withRegion step $step")
                if (ga.record != null) for ((n, a) in ga.record!!.archives) {
                    assertEquals("$n length", a.length, fileOf(ga, n).length())
                    assertArrayEquals("$n header on disk", a.header.bytes(), PmTilesAppend.readHeader(fileOf(ga, n)).bytes())
                    PmTilesAppend.verify(fileOf(ga, n), a.header)
                }
            }
        }
        assertTrue("appends ran: $modes", (modes["append"] ?: 0) > 20)
        assertTrue("compactions ran: $modes", (modes["compaction"] ?: 0) > 0)
    }

    // ------------------------------------------------------------------------------------------- T3 at store level

    /**
     * T3: the map holds generation g1 (its header cached per path, the file opened per read): after three more joins –
     * replace, remove, add – every tile of g1 reads the same bytes through g1's path and header.
     */
    @Test fun theGenerationTheMapUsesKeepsReadingTheSameBytes() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        s.apply(add = listOf(download(s, a), download(s, b)))
        val g1 = s.apply(add = listOf(download(s, c)))
        assertEquals("append", lastMode(s))
        s.confirmLoaded(g1.number)
        val heads = g1.record!!.archives.mapValues { it.value.header }
        val before = heads.mapValues { (n, h) -> readLikeMapLibre(fileOf(g1, n), h) }
        s.apply(add = listOf(download(s, a, "v2", "A2")))
        s.apply(remove = setOf(b))
        s.apply(add = listOf(download(s, d)))
        assertEquals("append", lastMode(s))
        assertTrue("g1 kept while the map uses it", g1.dir.isDirectory)
        for ((n, h) in heads) assertEquals(n, before[n], readLikeMapLibre(fileOf(g1, n), h))
    }

    /**
     * Leaf directories (captain 2026-12-04): an archive large enough that the root points to leaves, appended several
     * times; every header ever written still reads its own tiles (header kept, file opened per read).
     */
    @Test fun leafDirectoriesStayValidUnderOldAndNewHeaders() {
        val r = kotlin.random.Random(7)
        fun tiles(x0: Int): Map<Triple<Int, Int, Int>, ByteArray> {
            val t = HashMap<Triple<Int, Int, Int>, ByteArray>()
            for (x in x0 until x0 + 120) for (y in 5000 until 5150) t[Triple(14, x, y)] = ByteArray(r.nextInt(1, 200)) { r.nextInt().toByte() }
            return t
        }
        val f = File(tmp.root, "big.pmtiles")
        PmTiles.write(tiles(8000), File(tmp.root, "src0.pmtiles"))
        PmTiles.merge(listOf(PmTiles.Input(File(tmp.root, "src0.pmtiles")) { _, _, _ -> true }), f)
        var h = PmTilesAppend.readHeader(f)
        assertTrue("root points to leaves", h.leafLength > 0)
        val seen = ArrayList<Pair<PmTiles.Header, Map<Long, List<Byte>>>>()
        seen += h to readLikeMapLibre(f, h)
        for (k in 1..4) {
            val src = File(tmp.root, "src$k.pmtiles")
            PmTiles.write(tiles(8000 + k * 60), src) // overlaps the earlier tiles: replaced ones become dead bytes
            val res = PmTilesAppend.append(f, f.length(), h, { _, _, _ -> true }, listOf(PmTiles.Input(src) { _, _, _ -> true }))!!
            PmTilesAppend.writeHeader(f, res.header)
            h = res.header
            assertTrue("leaves after append $k", h.leafLength > 0)
            seen += h to readLikeMapLibre(f, h)
            for ((old, tiles) in seen) assertEquals("append $k, header root at ${old.rootOffset}", tiles, readLikeMapLibre(f, old))
        }
    }

    // ------------------------------------------------------------------------------------------- hidden, switch, prune

    /** No join starts while a generation is hidden; after a failed header write the old headers are back before it shows. */
    @Test fun noJoinWhileAGenerationIsHidden() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        val g1 = s.apply(add = listOf(download(s, a)))
        StoreLayout.Hidden.hide(s.storeDir, 99)
        try { s.apply(add = listOf(download(s, b))); fail("a join while a generation is hidden") } catch (x: CellStore.StoreException) {
            assertNotNull(x.message)
        } finally { StoreLayout.Hidden.unhide(s.storeDir, 99) }
        assertEquals(g1.number, s.current()!!.number)
        // a header write fails: when the generation is shown again (unhidden), the old headers are already on disk
        val rec1 = g1.record!!
        var headersAtUnhide: Map<String, ByteArray>? = null
        StoreLayout.Faults.armFailure(StoreLayout.Faults.afterHeaderPoint(2))
        StoreLayout.Faults.observe = { p ->
            if (p == StoreLayout.Faults.afterHeaderPoint(2)) assertNotNull("hidden while the headers are written", StoreLayout.Hidden.hidden(s.storeDir))
        }
        s.apply(add = listOf(download(s, b)))
        StoreLayout.Faults.disarm()
        assertNull(StoreLayout.Hidden.hidden(s.storeDir))
        assertTrue(lastMode(s), lastMode(s).startsWith("rewrite"))
        // g1's files (if still on disk) carry g1's headers again
        for ((n, a0) in rec1.archives) StoreLayout.fileOf(g1.dir, rec1.data, n).takeIf { it.isFile }?.let { f ->
            headersAtUnhide = (headersAtUnhide ?: emptyMap()) + (n to PmTilesAppend.readHeader(f).bytes())
            assertArrayEquals(n, a0.header.bytes(), PmTilesAppend.readHeader(f).bytes())
        }
    }

    /**
     * Captain point 2: switch off → on → off → on. Off reads a layout-2 store through its record and writes layout 1; a
     * data folder goes only when no generation on disk and not the map's names it.
     */
    @Test fun switchOffOnOffKeepsTheDataFolderWhileAGenerationNamesIt() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val r = ref()
        var on = false
        val s = CellStore(data, append = { on }).also { it.compactAt = 100 }
        fun dataFolders() = s.storeDir.list()!!.filter { it.startsWith("data-") }.sorted()
        s.apply(add = listOf(download(s, a))); r.s.apply(add = listOf(download(r.s, a)))
        assertEquals(emptyList<String>(), dataFolders())
        on = true
        val g2 = s.apply(add = listOf(download(s, b))); r.s.apply(add = listOf(download(r.s, b)))
        val g3 = s.apply(add = listOf(download(s, c))); assertSame(r.s.apply(add = listOf(download(r.s, c))), g3)
        assertEquals("append", lastMode(s))
        assertEquals(listOf(g2.record!!.data), dataFolders())
        s.confirmLoaded(g3.number) // the map uses g3 (layout 2)
        on = false
        val g4 = s.apply(add = listOf(download(s, d))); assertSame(r.s.apply(add = listOf(download(r.s, d))), g4)
        assertNull(g4.record)
        assertEquals("the map's generation still names it", listOf(g3.record!!.data), dataFolders())
        s.confirmLoaded(g4.number)
        assertEquals("nobody names it any more", emptyList<String>(), dataFolders())
        on = true
        val g5 = s.apply(add = listOf(download(s, e))); assertSame(r.s.apply(add = listOf(download(r.s, e))), g5)
        assertTrue(lastMode(s), lastMode(s).contains("layout 1"))
        assertTrue("a new data folder, never the old number", g5.record!!.data > g3.record!!.data)
        val g6 = s.apply(remove = setOf(a)); assertSame(r.s.apply(remove = setOf(a)), g6)
        assertEquals("append", lastMode(s))
    }

    /** The style and the checks find a layout-2 generation's archives through [CellStore.archiveFile]. */
    @Test fun archiveFileFollowsTheRecord() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        s.apply(add = listOf(download(s, a)))
        val g = s.apply(add = listOf(download(s, b)))
        val f = CellStore.archiveFile(g.dir, "base.pmtiles")
        assertEquals(fileOf(g, "base.pmtiles").path, f.path)
        assertTrue(f.path, f.path.contains("/${g.dir.name}/../data-"))
        assertEquals(File(g.dir, CellStore.POIS), CellStore.archiveFile(g.dir, CellStore.POIS))
        assertEquals(File(data, "base.pmtiles"), CellStore.archiveFile(data, "base.pmtiles"))
        CellStore.forget(s.storeDir) // not in the cache: read from store.json
        assertEquals(f.path, CellStore.archiveFile(g.dir, "base.pmtiles").path)
    }

    /** A generation whose archive is shorter than it committed is skipped and reported; the one before is current. */
    @Test fun aShortArchiveMakesTheGenerationUnreadable() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        s.apply(add = listOf(download(s, a)))
        val g2 = s.apply(add = listOf(download(s, b)))
        val g3 = s.apply(add = listOf(download(s, c)))
        assertEquals("append", lastMode(s))
        val f = fileOf(g3, "base.pmtiles")
        java.io.RandomAccessFile(f, "rw").use { it.setLength(g3.record!!.archives.getValue("base.pmtiles").length - 1) }
        Problems.clear()
        val after = restart(s)
        assertEquals(g2.number, after.current()!!.number)
        assertTrue(Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
    }

    // ------------------------------------------------------------------------------------------- review 2026-12-04

    /**
     * After the rename a generation is committed (captain 2026-12-04, all three paths – also a repair of today's
     * switch-off path, which threw a failed join although the generation was current): a failure afterwards is
     * reported, apply returns the generation, and a layout-2 generation keeps its data folder.
     */
    @Test fun aFailureAfterTheRenameNeverFailsTheJoin() {
        for (path in listOf("switch off", "layout 2 rewrite", "append")) {
            val data = tmp.newFolder(); CellFixtures.region(data)
            val s = store(data, append = path != "switch off")
            if (path == "append") s.apply(add = listOf(download(s, b)))
            Problems.clear()
            s.afterCommitTest = { throw IllegalStateException("injected after the rename") }
            val g = s.apply(add = listOf(download(s, a)))
            s.afterCommitTest = null
            assertTrue("$path: ${lastMode(s)}", if (path == "append") lastMode(s) == "append" else lastMode(s).startsWith("rewrite"))
            assertEquals(path, g.number, s.current()!!.number)
            assertTrue(path, Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
            g.record?.let { rec -> for (n in rec.archives.keys) assertTrue("$path $n", fileOf(g, n).isFile) }
            CellStore.forget(s.storeDir)
            assertEquals("$path: readable in a new process", g.number, store(data, append = true).current()!!.number)
        }
    }

    /** The check before an append ([appendBlocker]) throws: reported, the join is a rewrite in the same call. */
    @Test fun aThrowingAppendCheckFallsBackToTheRewrite() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        var failFree = false
        val s = store(data, append = true, compactAt = 0) {
            if (failFree) { failFree = false; throw java.io.IOException("injected: free space") }
            it.usableSpace
        }
        val r = ref()
        s.apply(add = listOf(download(s, a), download(s, b))); r.s.apply(add = listOf(download(r.s, a), download(r.s, b)))
        s.apply(add = listOf(download(s, a, "v2", "A2"))); r.s.apply(add = listOf(download(r.s, a, "v2", "A2")))
        Problems.clear()
        failFree = true
        val g = s.apply(add = listOf(download(s, c)))
        assertEquals("rewrite: failure", lastMode(s))
        assertSame(r.s.apply(add = listOf(download(r.s, c))), g)
        assertTrue(Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
    }

    /** The number mark cannot be written: the join fails with the store's plain message, never a raw IOException. */
    @Test fun aNumberMarkThatCannotBeWrittenIsAPlainStoreException() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        File(s.storeDir, StoreLayout.NUMBERS).mkdirs() // a folder where the mark goes: it can be neither read nor written
        try { s.apply(add = listOf(download(s, a))); fail("joined without a number mark") } catch (e: CellStore.StoreException) {
            assertNotNull(e.message)
        }
        assertNull(s.current())
    }

    /** An Error between hiding and showing – a real one, or the simulated crash – never leaves a generation hidden. */
    @Test fun anErrorNeverLeavesAGenerationHidden() {
        for (crash in listOf(false, true)) {
            val data = tmp.newFolder(); CellFixtures.region(data)
            val s = store(data, append = true); val r = ref()
            s.apply(add = listOf(download(s, a))); r.s.apply(add = listOf(download(r.s, a)))
            val g2 = s.apply(add = listOf(download(s, b))); val r2 = r.s.apply(add = listOf(download(r.s, b)))
            val point = StoreLayout.Faults.afterHeaderPoint(1)
            if (crash) StoreLayout.Faults.arm(point) else StoreLayout.Faults.armError(point)
            try { s.apply(add = listOf(download(s, c))); fail("no Error") } catch (e: Error) {
                assertTrue("$crash: ${e.javaClass}", if (crash) e is StoreLayout.CrashForTest else e is StoreLayout.ErrorForTest)
            }
            StoreLayout.Faults.disarm()
            assertNull("crash $crash: still hidden", StoreLayout.Hidden.hidden(s.storeDir))
            if (!crash) {
                // an Error in a process that lives on: as a failed header write – the old generation with its headers
                val cur = s.current()!!
                assertEquals(g2.number, cur.number)
                for ((n, rec) in recordOf(cur)!!.archives) assertArrayEquals(n, rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
                assertSame(r2, cur)
            }
            val after = restart(s)
            val r3 = r.s.apply(add = listOf(download(r.s, c)))
            val g = after.current()!!.takeIf { c in it.cellIds } ?: after.apply(add = listOf(download(after, c)))
            assertSame(r3, g)
            assertSame(r.s.apply(add = listOf(download(r.s, d))), after.apply(add = listOf(download(after, d))))
            assertEquals("append", lastMode(after))
        }
    }

    /** Writing the old headers back fails: the appended bytes stay (a header on disk may still name them). */
    @Test fun noCutWhenTheOldHeadersCannotBeWrittenBack() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        s.apply(add = listOf(download(s, a)))
        val g2 = s.apply(add = listOf(download(s, b)))
        assertEquals("append", lastMode(s))
        val rec2 = recordOf(g2)!!
        s.confirmLoaded(g2.number)
        StoreLayout.Faults.armFailure(StoreLayout.Faults.afterHeaderPoint(1))
        StoreLayout.Faults.failRestore = true
        Problems.clear()
        s.apply(add = listOf(download(s, c)))
        StoreLayout.Faults.disarm()
        assertTrue(lastMode(s), lastMode(s).startsWith("rewrite"))
        val longer = rec2.archives.filter { (n, a0) -> StoreLayout.fileOf(g2.dir, rec2.data, n).length() > a0.length }
        assertTrue("appended bytes kept", longer.isNotEmpty())
        assertTrue(Problems.snapshot().toString(), Problems.snapshot().any { it.area == "cells" && it.message.contains("not cut") })
    }

    /**
     * A new process finds a join cut between rename and headers: until the worker's start-up redo, the newest
     * generation is not shown and a reader (the main thread) writes nothing; a first look while the storage is not
     * ready does not use the redo up (review 2026-12-04, scenarios A and B).
     */
    @Test fun aNewProcessShowsTheOldGenerationUntilTheWorkersRedo() {
        for (unready in listOf(false, true)) {
            val data = tmp.newFolder(); CellFixtures.region(data)
            val s = store(data, append = true)
            val g1 = s.apply(add = listOf(download(s, a)))
            s.apply(add = listOf(download(s, b)))
            StoreLayout.Faults.arm("afterRename")
            try { s.apply(add = listOf(download(s, c))); fail("no crash") } catch (e: StoreLayout.CrashForTest) {
                assertEquals("afterRename", e.point) // expected: the simulated crash
            }
            StoreLayout.Faults.disarm()
            CellStore.forget(s.storeDir) // a new process
            val worker = store(data, append = true)
            if (unready) {
                val away = File(data.parentFile, data.name + ".away")
                assertTrue(data.renameTo(away))
                worker.redoAtStart() // storage not ready: nothing done, nothing used up
                assertTrue(away.renameTo(data))
            }
            val reader = store(data, append = true) // DataFiles: a new instance per call, on the main thread
            val archives = s.storeDir.listFiles()!!.filter { it.name.startsWith("data-") }.flatMap { it.listFiles()!!.toList() }
            val before = archives.associate { it.path to it.readBytes().toList() }
            val shown = reader.current()!!
            assertEquals("unready $unready: the cut generation is not shown", setOf(a, b), shown.cellIds)
            assertEquals(shown.dir, reader.mapDir())
            assertEquals("a reader never writes", before, archives.associate { it.path to it.readBytes().toList() })
            worker.redoAtStart()
            val cur = reader.current()!!
            assertEquals(setOf(a, b, c), cur.cellIds)
            for ((n, rec) in recordOf(cur)!!.archives) assertArrayEquals(n, rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
            assertTrue(cur.number > g1.number)
        }
    }

    /** Layout 1: [CellStore.archiveFile] knows the generation from the listing, it does not read store.json each call. */
    @Test fun archiveFileOfLayoutOneDoesNotReadStoreJsonEachCall() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = false)
        val g = s.apply(add = listOf(download(s, a)))
        assertEquals(g.number, s.current()!!.number) // listed: in the generation cache
        File(g.dir, CellStore.STORE_JSON).writeText("not json – a read would report it")
        Problems.clear()
        repeat(3) { assertEquals(File(g.dir, "base.pmtiles"), CellStore.archiveFile(g.dir, "base.pmtiles")) }
        assertTrue(Problems.snapshot().toString(), Problems.snapshot().none { it.area == "cells" })
        // not listed (after forget): read once, then remembered
        val g2 = s.apply(add = listOf(download(s, b)))
        CellStore.forget(s.storeDir)
        assertEquals(File(g2.dir, "base.pmtiles"), CellStore.archiveFile(g2.dir, "base.pmtiles"))
        File(g2.dir, CellStore.STORE_JSON).writeText("not json")
        Problems.clear()
        repeat(3) { assertEquals(File(g2.dir, "base.pmtiles"), CellStore.archiveFile(g2.dir, "base.pmtiles")) }
        assertTrue(Problems.snapshot().toString(), Problems.snapshot().none { it.area == "cells" })
    }

    // ------------------------------------------------------------------------------------------- redo fails for good

    /**
     * g1 {a} (rewrite → data-000001), g2 {a, b} appended, the join of c cut right after its rename (g3 committed, no
     * header written), then a new process whose header writes fail: the start-up redo of g3 never succeeds.
     */
    private fun unredoableNewest(): Triple<CellStore, CellStore.Generation, CellStore.Generation> {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        val g1 = s.apply(add = listOf(download(s, a)))
        val g2 = s.apply(add = listOf(download(s, b)))
        assertEquals("append", lastMode(s))
        StoreLayout.Faults.arm("afterRename")
        try { s.apply(add = listOf(download(s, c))); fail("no crash") } catch (e: StoreLayout.CrashForTest) {
            assertEquals("afterRename", e.point) // expected: the simulated crash
        }
        StoreLayout.Faults.disarm()
        CellStore.forget(s.storeDir) // a new process …
        StoreLayout.Faults.failRedo = true // … whose header writes fail
        val after = store(data, append = true).also { it.redoAtStart() }
        assertEquals("g3 is not shown while its headers are not back", g2.number, after.current()!!.number)
        assertTrue(File(s.storeDir, "g%06d".format(g2.number + 1)).isDirectory)
        return Triple(after, g1, g2)
    }

    private fun dataFolderBytes(s: CellStore, name: String): Map<String, List<Byte>> =
        File(s.storeDir, name).listFiles()!!.associate { it.name to it.readBytes().toList() }

    /**
     * The start-up redo fails for good (captain 2026-12-04): the next join never appends – it writes in full into a
     * NEW data folder, the unredoable newest generation is set aside, no byte of the shared data folder changes.
     */
    @Test fun aRedoThatFailsForGoodMakesTheNextJoinARewriteIntoANewDataFolder() {
        val (s, _, g2) = unredoableNewest()
        val r = ref()
        r.s.apply(add = listOf(download(r.s, a))); r.s.apply(add = listOf(download(r.s, b)))
        val shared = recordOf(g2)!!.data
        val before = dataFolderBytes(s, shared)
        Problems.clear()
        val g4 = s.apply(add = listOf(download(s, d)))
        assertEquals("rewrite: redo not done", lastMode(s))
        assertTrue("a new data folder", recordOf(g4)!!.data != shared)
        assertTrue(g4.number > g2.number + 1)
        assertSame(r.s.apply(add = listOf(download(r.s, d))), g4)
        assertEquals("not one byte of $shared changed", before, dataFolderBytes(s, shared))
        assertFalse("g3 set aside", File(s.storeDir, "g%06d".format(g2.number + 1)).exists())
        assertTrue(Problems.snapshot().toString(), Problems.snapshot().any { it.area == "cells" && it.level == Problems.Level.ERROR })
        // g3 never comes back, also in a new process whose header writes work again
        assertEquals(g4.number, restart(s).current()!!.number)
    }

    /** The same join cut before its rename: after the restart g2 is current and reads as the rewrite store's. */
    @Test fun aCrashInThatRewriteLeavesThePreviousGenerationReadable() {
        val (s, _, g2) = unredoableNewest()
        val r = ref()
        r.s.apply(add = listOf(download(r.s, a)))
        val r2 = r.s.apply(add = listOf(download(r.s, b)))
        var told = 0
        try {
            s.apply(add = listOf(download(s, d))) { _, _ -> if (++told == 3) throw StoreLayout.CrashForTest("rewrite") }
            fail("no crash")
        } catch (e: StoreLayout.CrashForTest) { assertEquals("rewrite", e.point) } // expected: the simulated crash
        val after = restart(s)
        after.cleanTemp()
        val cur = after.current()!!
        assertEquals(g2.number, cur.number)
        assertSame(r2, cur)
        for ((n, rec) in recordOf(cur)!!.archives) assertArrayEquals(n, rec.header.bytes(), PmTilesAppend.readHeader(fileOf(cur, n)).bytes())
        // the next join works and matches
        assertSame(r.s.apply(add = listOf(download(r.s, d))), after.apply(add = listOf(download(after, d))))
    }

    /** rollback never goes back to – or leaves behind – a generation whose headers could not be written. */
    @Test fun rollbackNeverReturnsToAnUnredoableGeneration() {
        val (s, g1, g2) = unredoableNewest()
        val r = ref()
        val r1 = r.s.apply(add = listOf(download(r.s, a)))
        StoreLayout.Faults.failRedo = false // header writes work again; the map could not load g2
        assertTrue(s.rollback(g2.number))
        assertEquals(g1.number, s.current()!!.number)
        assertFalse("g3 gone with the rollback", File(s.storeDir, "g%06d".format(g2.number + 1)).exists())
        // a new process whose header writes work: still g1, never g3
        val after = restart(s)
        val cur = after.current()!!
        assertEquals(g1.number, cur.number)
        assertSame(r1, cur)
    }

    /** cutTo counts every generation on disk: one hidden from this process keeps its bytes. */
    @Test fun aHiddenGenerationsBytesAreNeverCut() {
        val data = tmp.newFolder(); CellFixtures.region(data)
        val s = store(data, append = true)
        val g1 = s.apply(add = listOf(download(s, a)))
        val g2 = s.apply(add = listOf(download(s, b)))
        val rec2 = recordOf(g2)!!
        // by the data folder's own path: g2's folder goes with the prune after the join
        fun file(n: String) = File(File(s.storeDir, rec2.data), n)
        fun body(n: String, len: Long) = file(n).readBytes().copyOfRange(PmTiles.HEADER_SIZE, len.toInt()).toList()
        val prefix = rec2.archives.mapValues { (n, ar) -> body(n, ar.length) }
        StoreLayout.Hidden.hide(s.storeDir, g2.number)
        try {
            assertEquals(g1.number, s.current()!!.number)
            s.appendJoin(g1, listOf(download(s, c)), emptySet(), System.currentTimeMillis(), { _, _ -> }, System.currentTimeMillis())
        } finally { StoreLayout.Hidden.unhide(s.storeDir, g2.number) }
        for ((n, ar) in rec2.archives) {
            assertTrue(n, file(n).length() >= ar.length)
            assertEquals("$n: g2's bytes", prefix[n], body(n, ar.length))
        }
    }
}
