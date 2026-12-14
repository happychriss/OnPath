package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DataImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z -> entries.forEach { (n, c) -> z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    @Test fun targetPaths() {
        assertEquals("base.pmtiles", DataImporter.targetPath("onpath-data/base.pmtiles"))
        assertEquals("segments/E10_N45.rd5", DataImporter.targetPath("onpath-data/segments/E10_N45.rd5"))
        assertEquals("segments/E10_N45.rd5", DataImporter.targetPath("E10_N45.rd5"))
        assertEquals("pois.geojson", DataImporter.targetPath("x/y/pois.geojson"))
        assertEquals("addresses.sqlite", DataImporter.targetPath("onpath-data/addresses.sqlite"))
        assertEquals("addresses/10-543-361.sqlite", DataImporter.targetPath("onpath-data/addresses/10-543-361.sqlite"))
        assertEquals(null, DataImporter.targetPath("onpath-data/other.sqlite"))
        assertEquals("styles/onpath-high-contrast.json", DataImporter.targetPath("onpath-high-contrast.json"))
        assertEquals("styles/mine.json", DataImporter.targetPath("onpath-data/styles/mine.json"))
        assertNull(DataImporter.targetPath("../evil.pmtiles"))
        assertNull(DataImporter.targetPath("onpath-data/readme.txt"))
        assertNull(DataImporter.targetPath("random.json"))
        assertNull(DataImporter.targetPath("__MACOSX/._base.pmtiles"))
    }

    /** Plan 0.18.11 [donald] 9: a tiny zip that unpacks to 120 MB streams through in small chunks – no memory blow-up, no leftovers. */
    @Test fun aHugeCompressedEntryIsStreamedAndLeavesNoTempFile() {
        val dir = tmp.newFolder("bomb")
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("onpath-data/pois.geojson"))
            val chunk = ByteArray(1 shl 20)
            repeat(120) { z.write(chunk) }
            z.closeEntry()
        }
        assertTrue("the zip itself is small", bos.size() < 1_000_000)
        val r = DataImporter.import(ByteArrayInputStream(bos.toByteArray()), "bomb.zip", dir)
        assertEquals(listOf("pois.geojson"), r.imported)
        assertEquals(120L * (1 shl 20), File(dir, "pois.geojson").length())
        assertEquals(listOf("pois.geojson"), dir.list()!!.toList()) // no ".importing" temp left
    }

    @Test fun importsZipIntoDataDir() {
        val dir = tmp.newFolder("onpath")
        val r = DataImporter.import(ByteArrayInputStream(zip(
            "onpath-data/pois.geojson" to "tiles",
            "onpath-data/segments/E10_N45.rd5" to "rd5",
            "onpath-data/notes.txt" to "skip me",
        )), "onpath-data-southtyrol.zip", dir)
        assertEquals(listOf("pois.geojson", "segments/E10_N45.rd5"), r.imported)
        assertEquals(listOf("notes.txt"), r.skipped)
        assertEquals("tiles", File(dir, "pois.geojson").readText())
        assertEquals("rd5", File(dir, "segments/E10_N45.rd5").readText())
        assertFalse(dir.walk().any { it.name.endsWith(".importing") })
    }

    /** A broken map file (half a download) never takes the place of the good one (2026-12-14). */
    @Test fun aBrokenMapFileKeepsTheOldOne() {
        val dir = tmp.newFolder("onpath"); val f = File(dir, "terrain.pmtiles")
        com.onpath.app.cells.PmTiles.write(mapOf(Triple(0, 0, 0) to ByteArray(5_000) { it.toByte() }), f)
        val good = f.readBytes()
        for (bad in listOf("no map at all".toByteArray(), good.copyOf(good.size / 2))) {
            try { DataImporter.import(ByteArrayInputStream(bad), "terrain.pmtiles", dir); fail() } catch (e: java.io.IOException) { /* expected: ImportExport says „maybe damaged“ */ }
            assertTrue(good.contentEquals(f.readBytes()))
        }
        assertEquals(listOf("terrain.pmtiles"), dir.list()!!.toList())
        assertEquals(listOf("terrain.pmtiles"), DataImporter.import(ByteArrayInputStream(good), "terrain.pmtiles", dir).imported)
    }

    @Test fun replacesExistingFile() {
        val dir = tmp.newFolder("onpath")
        File(dir, "pois.geojson").writeText("old")
        DataImporter.import(ByteArrayInputStream("new".toByteArray()), "pois.geojson", dir)
        assertEquals("new", File(dir, "pois.geojson").readText())
    }

    @Test fun rejectsUnknownSingleFile() {
        val dir = tmp.newFolder("onpath")
        try {
            DataImporter.import(ByteArrayInputStream("x".toByteArray()), "holiday.jpg", dir); fail()
        } catch (e: DataImporter.ImportException) {
            assertTrue(e.message!!.contains("not OnPath map data"))
        }
    }

    @Test fun zipWithoutMapDataFails() {
        val dir = tmp.newFolder("onpath")
        try {
            DataImporter.import(ByteArrayInputStream(zip("a.txt" to "x")), "a.zip", dir); fail()
        } catch (e: DataImporter.ImportException) { /* expected */ }
    }

    @Test fun brokenStreamKeepsOldFile() {
        val dir = tmp.newFolder("onpath")
        File(dir, "base.pmtiles").writeText("good")
        val failing = object : java.io.InputStream() {
            var n = 0
            override fun read(): Int = if (n++ < 10) 'x'.code else throw java.io.IOException("cut")
            override fun read(b: ByteArray, off: Int, len: Int): Int = if (n++ < 1) { b[off] = 1; 1 } else throw java.io.IOException("cut")
        }
        try { DataImporter.import(failing, "base.pmtiles", dir); fail() } catch (e: java.io.IOException) { /* expected */ }
        assertEquals("good", File(dir, "base.pmtiles").readText())
        assertFalse(dir.walk().any { it.name.endsWith(".importing") })
    }

    @Test fun routingTileNames() {
        assertEquals("E10_N45.rd5", SegmentDownloader.tileName(46.5, 11.35))
        assertEquals("E5_N45.rd5", SegmentDownloader.tileName(47.5, 9.9))
        assertEquals("W5_N50.rd5", SegmentDownloader.tileName(51.5, -0.1))
        assertEquals("E10_N50.rd5", SegmentDownloader.tileName(52.5, 13.4))
    }
}
