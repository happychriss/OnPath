package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CellStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val a = CellId(543, 361)
    private val b = CellId(544, 361)

    private fun download(store: CellStore, c: CellId, version: String, tag: String = "$c@$version"): CellStore.Download {
        val dir = File(File(store.downloadDir, c.id), version)
        return CellStore.Download(CellFixtures.cell(dir, c, version, tag), dir)
    }

    private fun tileOf(dir: File, layer: String, z: Int, x: Int, y: Int): String? =
        PmTiles.Reader(File(dir, layer)).use { r -> r.tile(z, x, y)?.let { String(it) } }

    private fun poiNames(dir: File): List<String> {
        val out = ArrayList<String>()
        GeoJsonMerge.forEachFeature(File(dir, "pois.geojson")) { out += it.asJsonObject["properties"].asJsonObject["name"].asString }
        return out.sorted()
    }

    @Test fun theSuggestFileIsKeptPerCellBesideTheStore() {
        // schema-9 cells bring suggest.bin (tour suggestions); the store keeps it as suggest/<cell>.bin, deletes it with the cell
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val d = download(store, a, "2026-11-17-s9")
        File(d.dir, CellStore.SUGGEST).writeText("suggest of a")
        val m = d.manifest.copy(files = d.manifest.files + CellManifest.File(CellStore.SUGGEST, 12, "0".repeat(64), "x"))
        store.apply(add = listOf(CellStore.Download(m, d.dir)))
        assertEquals("suggest of a", store.suggestFile(a).readText())
        store.apply(add = listOf(download(store, b, "2026-10-19"))) // a cell without one: nothing there
        assertFalse(store.suggestFile(b).exists())
        assertEquals("suggest of a", store.suggestFile(a).readText())
        store.remove(setOf(a))
        assertFalse(store.suggestFile(a).exists())
    }

    @Test fun addReplaceDelete() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        assertNull(store.mapDir())

        val g1 = store.apply(add = listOf(download(store, a, "2026-10-19")))
        assertEquals(1, g1.number)
        assertEquals(g1.dir, store.mapDir())
        assertEquals(listOf(a), store.installed().map { it.id })
        assertEquals("$a@2026-10-19:base.pmtiles:12/${a.x * 4 + 3}/${a.y * 4}", tileOf(g1.dir, "base.pmtiles", 12, a.x * 4 + 3, a.y * 4))
        PmTiles.Reader(File(g1.dir, "terrain.pmtiles")).use { assertEquals(4, it.header.tileType); assertEquals(1, it.header.tileCompression) }
        assertEquals(3, poiNames(g1.dir).size)
        assertTrue(File(data, "addresses/${a.id}.sqlite").isFile)
        assertTrue(store.installed().single().bytes.getValue("base.pmtiles") > 0)

        // neighbour: both cells in one generation, the previous one kept until the map confirms
        val g2 = store.apply(add = listOf(download(store, b, "2026-10-19")))
        assertEquals(setOf(a, b), g2.cellIds)
        assertEquals(21L * 2, PmTiles.verify(File(g2.dir, "base.pmtiles")))
        assertNotNull(tileOf(g2.dir, "overlays.pmtiles", 10, a.x, a.y)); assertNotNull(tileOf(g2.dir, "overlays.pmtiles", 10, b.x, b.y))
        assertEquals(6, poiNames(g2.dir).size)
        assertTrue(g1.dir.isDirectory)
        store.confirmLoaded(g2.number)
        assertFalse(g1.dir.exists())

        // replace a with a new version: a's tiles new, b's untouched
        val g3 = store.apply(add = listOf(download(store, a, "2026-11-19")))
        assertEquals("2026-11-19", g3.cell(a)!!.version)
        assertEquals("$a@2026-11-19:base.pmtiles:10/${a.x}/${a.y}", tileOf(g3.dir, "base.pmtiles", 10, a.x, a.y))
        assertEquals("$b@2026-10-19:base.pmtiles:10/${b.x}/${b.y}", tileOf(g3.dir, "base.pmtiles", 10, b.x, b.y))
        assertEquals(6, poiNames(g3.dir).size)
        assertEquals(3, poiNames(g3.dir).count { it.startsWith("$a@2026-11-19") })
        assertEquals("2026-10-19", g3.cell(b)!!.version)
        assertTrue(g3.cell(b)!!.bytes.getValue("base.pmtiles") > 0) // sizes carried over

        // delete a
        val g4 = store.remove(setOf(a))
        assertEquals(setOf(b), g4.cellIds)
        assertNull(tileOf(g4.dir, "base.pmtiles", 10, a.x, a.y))
        assertFalse(File(data, "addresses/${a.id}.sqlite").exists())
        assertTrue(File(data, "addresses/${b.id}.sqlite").isFile)

        // delete the last cell: no store any more → the data folder is used
        store.remove(setOf(b))
        assertNull(store.mapDir())
        assertTrue(store.installed().isEmpty())
    }

    @Test fun brokenInputKeepsThePreviousGeneration() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        val d = download(store, b, "v1")
        val base = File(d.dir, "base.pmtiles")
        base.writeBytes(base.readBytes().copyOf(200)) // damaged after verification (disk error)
        try { store.apply(add = listOf(d)); fail("expected StoreException") } catch (e: CellStore.StoreException) {
            assertTrue(e.message!!, e.message!!.contains("previous map is kept"))
        }
        assertEquals(g1.number, store.current()!!.number)
        assertEquals(setOf(a), store.current()!!.cellIds)
        assertTrue(store.storeDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    /** A crash while writing leaves a .tmp generation: it is never used and cleaned up. */
    @Test fun crashLeftoversAreIgnored() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        val half = File(store.storeDir, "g000002.tmp").apply { mkdirs() }
        File(half, "base.pmtiles").writeText("half written")
        assertEquals(g1.number, store.current()!!.number) // tmp is not a generation
        // a renamed generation without (or with broken) store.json is skipped too
        File(store.storeDir, "g000003").mkdirs()
        assertEquals(g1.number, store.current()!!.number)
        store.cleanTemp()
        assertFalse(half.exists())
        // the next change gets a fresh number and works
        val g = store.apply(add = listOf(download(store, b, "v1")))
        assertEquals(setOf(a, b), g.cellIds)
    }

    /**
     * Robust first (backlog „Map store: store.json is written without fsync and not atomically“; emulator 2026-12-02: „g000020
     * unreadable“, an EMPTY store.json – JSON „End of input at character 0“): the generation's store.json reaches the disk
     * (temp file, fsync, rename – [com.onpath.app.data.AtomicFiles]) BEFORE its folder is renamed into a generation, so a cut
     * write never leaves a renamed generation with an empty store.json. A plain `writeText` has no fsync: after a power loss
     * or a killed emulator the renamed folder can hold a zero-length file. (A source pin: a power cut cannot be made here.)
     */
    @Test fun storeJsonIsOnDiskBeforeTheGenerationIsRenamed() {
        val src = File("../core/src/main/kotlin/com/onpath/app/cells/CellStore.kt").readText()
        val write = src.indexOf("AtomicFiles.writeText(File(tmp, STORE_JSON)")
        val rename = src.indexOf("tmp.renameTo(final)")
        assertTrue("store.json goes through AtomicFiles (temp + fsync + rename)", write >= 0)
        assertTrue("…before the folder becomes a generation", write < rename)
        assertFalse("no plain writeText of store.json", src.contains("File(tmp, STORE_JSON).writeText("))
        // the steps after the rename live in StoreCommit.kt (each guarded on its own, captain 2026-12-04)
        assertTrue("the finish runs after the rename", src.indexOf("finishCommit(gen,") > rename)
        assertTrue("the folders are synced after the rename", File("../core/src/main/kotlin/com/onpath/app/cells/StoreCommit.kt").readText()
            .contains("AtomicFiles.syncDir(gen.dir); AtomicFiles.syncDir(storeDir)"))
        // and the store still works: a generation is written and read back
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        assertTrue(File(g.dir, CellStore.STORE_JSON).length() > 0)
        assertEquals(g.number, CellStore(data).current()!!.number)
        assertTrue("no temp file left", g.dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    /**
     * Half-written (.tmp) and set-aside (.bad) folders are not generations (a reader must not raise a false "unreadable"
     * ERROR while another install writes one) – but they still count for numbering.
     */
    @Test fun halfWrittenGenerationIsNotReadAndRaisesNoError() {
        com.onpath.app.debug.Problems.clear()
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        File(store.storeDir, "g000005.tmp").apply { mkdirs(); File(this, "store.json").writeText("{half") }
        File(store.storeDir, "g000006.bad").mkdirs()
        assertEquals(g1.number, store.current()!!.number)
        assertTrue(com.onpath.app.debug.Problems.snapshot().none { it.area == "cells" && it.message.contains("unreadable") })
        // numbering stays above the leftovers
        val g = store.apply(add = listOf(download(store, b, "v1")))
        assertTrue("new generation ${g.number} above the leftovers", g.number > 6)
    }

    /**
     * Field (Galaxy S10, 0.17.3): the map read the store on the main thread while the worker's clean-up deleted an old
     * generation – the reader listed g000013, then its store.json was gone → a false "unreadable" ERROR (red notice).
     * A generation that vanishes between listing and reading is expected: no ERROR, the newest readable one wins.
     */
    @Test fun generationDeletedWhileReadingRaisesNoError() {
        com.onpath.app.debug.Problems.clear()
        val data = tmp.newFolder("data")
        val writer = CellStore(data)
        writer.apply(add = listOf(download(writer, a, "v1")))
        val g2 = writer.apply(add = listOf(download(writer, b, "v1")))
        val g3 = writer.apply(add = listOf(download(writer, a, "v2")))
        assertTrue(g2.dir.isDirectory)
        var once = true
        // another instance (DataFiles.mapDir builds its own) lists g2 + g3, then the writer's clean-up removes g2
        val reader = CellStore(data).apply { afterList = { if (once) { once = false; writer.confirmLoaded(g3.number) } } }
        CellStore.forget(reader.storeDir)
        val cur = reader.current()
        assertFalse("clean-up ran between listing and reading", once)
        assertFalse(g2.dir.exists())
        assertEquals(g3.number, cur!!.number)
        assertEquals(g3.dir, reader.mapDir())
        assertTrue(com.onpath.app.debug.Problems.snapshot().none { it.area == "cells" && it.level >= com.onpath.app.debug.Problems.Level.WARN })
    }

    /** A generation folder that is there but broken stays an ERROR (once per run, not at every read); the older one is used. */
    @Test fun brokenGenerationStillReportsAnError() {
        com.onpath.app.debug.Problems.clear()
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        File(store.storeDir, "g000002").apply { mkdirs(); File(this, "store.json").writeText("{broken") }
        assertEquals(g1.number, store.current()!!.number)
        assertEquals(g1.number, CellStore(data).current()!!.number)
        val errors = com.onpath.app.debug.Problems.snapshot().filter { it.area == "cells" && it.level == com.onpath.app.debug.Problems.Level.ERROR }
        assertEquals(1, errors.size)
        assertTrue(errors.single().message, errors.single().message.contains("g000002 unreadable"))
    }

    /**
     * The current generation is kept in memory (the map asks for it on the main thread): a new generation, a removal
     * and a rollback followed by a new generation are all seen by every instance at once. A number never comes back while the
     * app runs, not even with a wiped store: MapLibre keeps an archive's index by its path, another file under the same path
     * is read at the old file's offsets („unknown pbf field type“).
     */
    @Test fun cachedGenerationFollowsEveryChange() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        assertEquals(g1.number, CellStore(data).current()!!.number)
        val g2 = store.apply(add = listOf(download(store, b, "v1")))
        assertEquals(setOf(a, b), CellStore(data).current()!!.cellIds)
        assertTrue(store.rollback(g2.number))
        assertEquals(g1.number, CellStore(data).current()!!.number)
        val again = store.apply(add = listOf(download(store, b, "v2")))
        assertTrue("${again.number} after ${g2.number}", again.number > g2.number)
        assertEquals("v2", CellStore(data).current()!!.cell(b)!!.version)
        // a generation removed behind the store's back (not by this process) is noticed too
        again.dir.deleteRecursively()
        assertEquals(g1.number, CellStore(data).current()!!.number)
        store.root.deleteRecursively()
        assertTrue("after a wipe", CellStore(data).let { it.apply(add = listOf(download(it, a, "v1"))) }.number > again.number)
    }

    @Test fun lowStorageChangesNothing() {
        val data = tmp.newFolder("data")
        var free = Long.MAX_VALUE
        val store = CellStore(data) { free }
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        free = 10L * 1024 * 1024
        try { store.apply(add = listOf(download(store, b, "v1"))); fail() } catch (e: CellStore.StoreException) {
            assertTrue(e.message!!, e.message!!.startsWith("Not enough space"))
        }
        assertEquals(g1.number, store.current()!!.number)
        assertTrue(store.storeDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    /** A broken layer of an imported package is left out: before, every join failed on it and no area ever arrived (2026-12-14). */
    @Test fun aBrokenRegionLayerNeverStopsTheAreas() {
        val data = tmp.newFolder("data")
        CellFixtures.region(data)
        File(data, "terrain.pmtiles").writeText("half a download")
        File(data, "contours.pmtiles").let { f -> f.writeBytes(f.readBytes().copyOf(f.length().toInt() / 2)) }
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        assertEquals(listOf(a), store.installed().map { it.id })
        assertEquals("$a@v1:terrain.pmtiles:11/${a.x * 2}/${a.y * 2}", tileOf(g.dir, "terrain.pmtiles", 11, a.x * 2, a.y * 2))
        assertEquals("region:base.pmtiles:11/${a.x * 2}/${a.y * 2 + 2}", tileOf(g.dir, "base.pmtiles", 11, a.x * 2, a.y * 2 + 2))
        assertFalse("not joined again and again", store.regionChanged())
    }

    /** Cells override a format-2 region package where both exist; the package fills the rest and z < 10. */
    @Test fun regionPackageAndCellsJoin() {
        val data = tmp.newFolder("data")
        CellFixtures.region(data)
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        val c = CellId(543, 362) // region-only cell
        assertEquals("$a@v1:base.pmtiles:11/${a.x * 2}/${a.y * 2}", tileOf(g.dir, "base.pmtiles", 11, a.x * 2, a.y * 2))
        assertEquals("region:base.pmtiles:11/${c.x * 2}/${c.y * 2}", tileOf(g.dir, "base.pmtiles", 11, c.x * 2, c.y * 2))
        assertEquals("region:base.pmtiles:9/${a.x / 2}/${a.y / 2}", tileOf(g.dir, "base.pmtiles", 9, a.x / 2, a.y / 2))
        // the cell's z12 tiles exist, region has none there
        assertNotNull(tileOf(g.dir, "base.pmtiles", 12, a.x * 4, a.y * 4))
        // POIs: the region's POI inside cell a is replaced by the cell's three
        val names = poiNames(g.dir)
        assertEquals(3 + 3, names.size)
        assertEquals(3, names.count { it.startsWith("region") })
        // vector_layers of region and cell united
        PmTiles.Reader(File(g.dir, "base.pmtiles")).use { r ->
            val ids = org.json.JSONObject(r.metadata()).getJSONArray("vector_layers").let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).getString("id") } }
            assertEquals(setOf("r-base", "base"), ids.toSet())
        }
        assertFalse(store.regionChanged())
        // a new region package import → regionChanged → re-joined
        Thread.sleep(1100)
        CellFixtures.region(data, tag = "region2")
        assertTrue(store.regionChanged())
        val g2 = store.apply()
        assertEquals("region2:base.pmtiles:11/${c.x * 2}/${c.y * 2}", tileOf(g2.dir, "base.pmtiles", 11, c.x * 2, c.y * 2))
        assertEquals("$a@v1:base.pmtiles:11/${a.x * 2}/${a.y * 2}", tileOf(g2.dir, "base.pmtiles", 11, a.x * 2, a.y * 2))
    }

    /** A format-1 package (no overlays.pmtiles) is not joined: once cells exist, the map shows cells only. */
    @Test fun formatOnePackageIsNotJoined() {
        val data = tmp.newFolder("data")
        CellFixtures.region(data)
        File(data, "overlays.pmtiles").delete()
        File(data, "routes.geojson").writeText("{}")
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        assertTrue(g.region.isEmpty())
        assertNull(tileOf(g.dir, "base.pmtiles", 9, a.x / 2, a.y / 2))
    }

    @Test fun rollbackGoesToThePreviousGeneration() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        val g2 = store.apply(add = listOf(download(store, b, "v1")))
        assertTrue(store.rollback(g2.number))
        assertEquals(g1.number, store.current()!!.number)
        assertFalse(store.rollback(g1.number)) // nothing older to go back to
    }

    /** The map style, POI tap and search read the generation folder; its number is known from the path. */
    @Test fun generationFolderIsTheMapFolder() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        assertEquals(g.number, CellStore.generationOf(g.dir))
        assertNull(CellStore.generationOf(data))
        assertNull(CellStore.generationOf(File(store.storeDir, "g000009.tmp")))
        assertEquals(2, com.onpath.app.data.DataFiles.formatOf { File(g.dir, it).isFile })
        val index = com.onpath.app.search.OfflineIndex.load(g.dir, tmp.newFolder("cache"))
        assertEquals(3, index.entries.count { it.place.name?.startsWith("$a@v1") == true })
    }

    @Test fun pendingDownloadsAreFound() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        download(store, a, "v1")
        File(File(store.downloadDir, b.id), "v1.part").mkdirs() // unfinished: not a pending download
        assertEquals(listOf(a), store.pendingDownloads().map { it.manifest.cell })
    }

    private fun pkgDownload(store: CellStore, p: CellId, version: String): CellStore.Download {
        val dir = File(File(store.downloadDir, p.id), version)
        return CellStore.Download(CellFixtures.pkg(dir, p, version), dir)
    }

    /**
     * Region packages (map-cells.md) join the store like cells: a package owns z7-9 under its tile (base, overlays,
     * relief), cells own z10+; with a package installed the region package's z<10 tiles go (the map draws z7-9 from the
     * detailed sources then). A store with only packages is not a map folder; packages leave like cells.
     */
    @Test fun regionPackagesJoinWithCells() {
        val data = tmp.newFolder("data")
        CellFixtures.region(data)
        val store = CellStore(data)
        val p = CellId.packageOf(a) // 7-67-45
        val g1 = store.apply(add = listOf(pkgDownload(store, p, "p1")))
        assertNull("only packages: not a map folder", store.mapDir())
        val g2 = store.apply(add = listOf(download(store, a, "v1")))
        assertEquals(g2.dir, store.mapDir())
        assertEquals(setOf(a, p), g2.cellIds)
        // z7-9 from the package, z10+ from the cell, z10+ elsewhere from the region package
        assertEquals("$p@p1:base.pmtiles:9/${a.x shr 1}/${a.y shr 1}", tileOf(g2.dir, "base.pmtiles", 9, a.x shr 1, a.y shr 1))
        assertEquals("$p@p1:base.pmtiles:7/${p.x}/${p.y}", tileOf(g2.dir, "base.pmtiles", 7, p.x, p.y))
        assertEquals("$a@v1:base.pmtiles:10/${a.x}/${a.y}", tileOf(g2.dir, "base.pmtiles", 10, a.x, a.y))
        assertEquals("region:base.pmtiles:10/${b.x}/${b.y}", tileOf(g2.dir, "base.pmtiles", 10, b.x, b.y))
        // the region package's own z8-9 tiles are left out while a package is installed (also outside the package)
        assertFalse(tileOf(g2.dir, "base.pmtiles", 9, b.x shr 1, b.y shr 1).orEmpty().startsWith("region"))
        PmTiles.Reader(File(g2.dir, "base.pmtiles")).use { assertEquals(7, it.header.minZoom) }
        PmTiles.Reader(File(g2.dir, "hillshade.pmtiles")).use { r ->
            assertEquals(4, r.header.tileType); assertEquals(7, r.header.minZoom); assertEquals(9, r.header.maxZoom)
        }
        assertTrue(g2.cell(p)!!.bytes.getValue("hillshade.pmtiles") > 0)
        assertEquals(3, poiNames(g2.dir).count { it.startsWith("$a@v1") }) // packages carry no POIs
        assertTrue(g1.number < g2.number)

        // a new package version replaces only its tiles; the cell stays
        val g3 = store.apply(add = listOf(pkgDownload(store, p, "p2")))
        assertEquals("$p@p2:overlays.pmtiles:8/${a.x shr 2}/${a.y shr 2}", tileOf(g3.dir, "overlays.pmtiles", 8, a.x shr 2, a.y shr 2))
        assertEquals("$a@v1:base.pmtiles:10/${a.x}/${a.y}", tileOf(g3.dir, "base.pmtiles", 10, a.x, a.y))

        // the package goes: its tiles go, the region package's z<10 tiles come back
        val g4 = store.remove(setOf(p))
        assertEquals(setOf(a), g4.cellIds)
        assertFalse(File(g4.dir, "hillshade.pmtiles").exists())
        assertEquals("region:base.pmtiles:9/${a.x shr 1}/${a.y shr 1}", tileOf(g4.dir, "base.pmtiles", 9, a.x shr 1, a.y shr 1))
    }

    // ------------------------------------------------------------------------------------------- POI tiles

    /** POI names in the generation's POI tiles at z14 (every kind is there). */
    private fun poiTileNames(dir: File): List<String> =
        MvtTestDecoder.featuresByZoom(File(dir, PoiTiles.FILE))[14].orEmpty().map { it.props.getValue("name") as String }.sorted()

    @Test fun poiTilesFollowTheCells() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        assertEquals(3, poiTileNames(g1.dir).size)
        assertEquals(poiNames(g1.dir), poiTileNames(g1.dir))
        assertTrue(store.installed().single().bytes.getValue(PoiTiles.FILE) > 0)
        assertFalse(store.needsPoiTiles())
        val g2 = store.apply(add = listOf(download(store, b, "v1")))
        assertEquals(6, poiTileNames(g2.dir).size)
        assertEquals(poiNames(g2.dir), poiTileNames(g2.dir))
        // replace a: only a's POIs change
        val g3 = store.apply(add = listOf(download(store, a, "v2")))
        assertEquals(poiNames(g3.dir), poiTileNames(g3.dir))
        assertEquals(3, poiTileNames(g3.dir).count { it.startsWith("$a@v2") })
        // delete b: its tiles go
        val g4 = store.remove(setOf(b))
        assertEquals(listOf("$a@v2 0", "$a@v2 1", "$a@v2 2"), poiTileNames(g4.dir))
        PmTiles.Reader(File(g4.dir, PoiTiles.FILE)).use { r ->
            r.entries().forEach { e -> PmTiles.tileIdToZxy(e.tileId).let { (z, x, y) -> assertEquals(a, CellId.ofTile(z, x, y)) } }
        }
        assertTrue(g4.dir.listFiles()!!.none { it.name.startsWith(".poi") })
    }

    @Test fun regionPoisOutsideTheCellsGoIntoTheTiles() {
        val data = tmp.newFolder("data")
        CellFixtures.region(data)
        val store = CellStore(data)
        val g = store.apply(add = listOf(download(store, a, "v1")))
        val names = poiTileNames(g.dir)
        assertEquals(poiNames(g.dir), names)
        assertEquals(3, names.count { it.startsWith("region") })
    }

    /** A store written by an app before POI tiles: [CellStore.needsPoiTiles] → one rewrite brings them (MapCells.recover). */
    @Test fun olderStoreGetsPoiTilesOnce() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        store.apply(add = listOf(download(store, a, "v1"), download(store, b, "v1")))
        val old = store.current()!!
        File(old.dir, PoiTiles.FILE).delete()
        assertTrue(store.needsPoiTiles())
        val g = store.apply()
        assertEquals(old.number + 1, g.number)
        assertEquals(setOf(a, b), g.cellIds)
        assertEquals(6, poiTileNames(g.dir).size)
        assertEquals(poiNames(g.dir), poiTileNames(g.dir))
        assertFalse(store.needsPoiTiles())
    }

    /**
     * POI tiles of an older [PoiTiles.VERSION] (before the density limit, [PoiDensity]) are written again once, and a
     * kept cell's old tiles are never copied into a new generation – they are encoded again from its GeoJSON.
     */
    @Test fun olderPoiTilesVersionIsWrittenAgain() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        store.apply(add = listOf(download(store, a, "v1")))
        val old = store.current()!!
        assertEquals(PoiTiles.VERSION, old.poiTilesVersion)
        assertFalse(store.needsPoiTiles())
        // as an app before the version was kept wrote it: no "poiTilesVersion", tiles missing a POI
        val json = File(old.dir, CellStore.STORE_JSON)
        json.writeText(org.json.JSONObject(json.readText()).apply { remove("poiTilesVersion") }.toString())
        val one = File(tmp.root, "one.geojson").apply {
            writeText("""{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":""" +
                """[${a.center.lon},${a.center.lat}]},"properties":{"kind":"cafe","name":"old tiles"}}]}""")
        }
        PoiTiles.build(listOf(PoiTiles.Input(one) { _, _ -> true }), File(old.dir, PoiTiles.FILE), File(tmp.root, "w"))
        assertEquals(listOf("old tiles"), poiTileNames(old.dir))
        CellStore.forget(store.storeDir)
        assertEquals(1, store.current()!!.poiTilesVersion)
        assertTrue(store.needsPoiTiles())
        val g = store.apply(add = listOf(download(store, b, "v1")))
        assertEquals(PoiTiles.VERSION, g.poiTilesVersion)
        assertEquals(poiNames(g.dir), poiTileNames(g.dir))
        assertFalse(store.needsPoiTiles())
    }

    /**
     * POI tiles that cannot be built never cost the map: the generation is written with the GeoJSON (the style falls
     * back to it), not retried at every start, and the next change builds them from the GeoJSON again.
     */
    @Test fun brokenPoiTilesLeaveTheMap() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "v1")))
        File(g1.dir, PoiTiles.FILE).writeText("not a pmtiles archive")
        val g2 = store.apply(add = listOf(download(store, b, "v1")))
        assertEquals(setOf(a, b), g2.cellIds)
        assertTrue(g2.poiTilesFailed)
        assertFalse(File(g2.dir, PoiTiles.FILE).exists())
        assertEquals(6, poiNames(g2.dir).size)
        assertTrue(g2.dir.listFiles()!!.none { it.name.startsWith(".poi") })
        assertFalse(store.needsPoiTiles())
        val g3 = store.apply(add = listOf(download(store, a, "v2")))
        assertFalse(g3.poiTilesFailed)
        assertEquals(poiNames(g3.dir), poiTileNames(g3.dir))
    }

    /**
     * Repair of today's path (captain 2026-12-04): after the rename the generation is committed – a failure in what
     * follows (addresses, suggest files, clean-up, trace) is reported and never makes the join fail.
     */
    @Test fun aFailureAfterTheRenameNeverFailsTheJoin() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, a, "2026-10-19")))
        com.onpath.app.debug.Problems.clear()
        store.commitStep = { throw IllegalStateException("injected after the rename: $it") }
        val g2 = store.apply(add = listOf(download(store, b, "2026-10-19")))
        store.commitStep = null
        assertEquals(g1.number + 1, g2.number)
        assertEquals(g2.dir, store.mapDir())
        assertEquals(listOf(a, b), store.installed().map { it.id }.sorted())
        assertTrue(File(g2.dir, CellStore.STORE_JSON).isFile)
        assertTrue(com.onpath.app.debug.Problems.snapshot().any {
            it.area == "cells" && it.level >= com.onpath.app.debug.Problems.Level.WARN && it.message.contains(g2.dir.name)
        })
        // the next join works on top of it
        val g3 = store.apply(remove = setOf(a))
        assertEquals(listOf(b), store.installed().map { it.id })
        assertEquals(g3.dir, store.mapDir())
    }

    /**
     * Each step after the rename is guarded on its own (captain 2026-12-04): the first added area's addresses fail – the
     * second area still gets its addresses and its suggest file, and the clean-up of older generations still runs.
     */
    @Test fun aFailedStepAfterTheRenameNeverSkipsTheOthers() {
        val data = tmp.newFolder("data")
        val store = CellStore(data)
        val g1 = store.apply(add = listOf(download(store, CellId(540, 361), "v1")))
        store.confirmLoaded(g1.number)
        val g2 = store.apply(add = listOf(download(store, CellId(541, 361), "v1")))
        store.confirmLoaded(g2.number) // g1 is no longer kept: the next join's clean-up removes it
        com.onpath.app.debug.Problems.clear()
        val first = download(store, a, "v1")
        val second = download(store, b, "v1")
        File(second.dir, CellStore.SUGGEST).writeText("suggest of b")
        val m = second.manifest.copy(files = second.manifest.files + CellManifest.File(CellStore.SUGGEST, 12, "0".repeat(64), "x"))
        val steps = ArrayList<String>()
        store.commitStep = { steps += it; if (it.contains("addresses of map area $a")) throw IllegalStateException("injected: $it") }
        val g3 = store.apply(add = listOf(first, CellStore.Download(m, second.dir)))
        store.commitStep = null
        assertEquals(g3.dir, store.mapDir())
        assertFalse(File(data, "addresses/${a.id}.sqlite").exists())
        assertTrue("the second area's addresses", File(data, "addresses/${b.id}.sqlite").isFile)
        assertEquals("suggest of b", store.suggestFile(b).readText())
        assertTrue("clean-up ran: $steps", steps.any { it.contains("clean-up") })
        assertFalse("g1 pruned", g1.dir.exists())
        assertTrue(com.onpath.app.debug.Problems.snapshot().any {
            it.area == "cells" && it.message.contains("addresses of map area $a") && it.message.contains(g3.dir.name)
        })
    }
}
