package com.onpath.app.map

import com.onpath.app.cells.PmTiles
import com.onpath.app.routing.GeoPoint
import com.onpath.app.testkit.MapTile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Towns of the world overview name loading map areas when the app knows no better name ("near Ravensburg"). */
class OverviewTownsTest {

    private val locale = Locale.getDefault()
    @After fun back() = Locale.setDefault(locale)

    private fun town(cls: String, name: String, de: String?, rank: Int) =
        mapOf<String, Any>("class" to cls, "name" to name, "rank" to rank) + (de?.let { mapOf("name:de" to it) } ?: emptyMap())

    /** Lake Constance and Bozen at z5; z4 (lower zoom) must be ignored. */
    private fun archive(): ByteArray {
        val t = MapTile.at(5, 47.78, 9.61, "place").apply {
            point(town("city", "Ravensburg", "Ravensburg", 9), 47.78, 9.61)
            point(town("city", "Chur", null, 9), 46.85, 9.53)
            point(town("country", "Switzerland", "Schweiz", 1), 46.80, 8.2)
            point(town("city", "Munich", "München", 3), 48.13, 11.2)
            point(town("city", "Milano", null, 3) + mapOf("name:latin" to "Milano", "name_de" to "Mailand", "name_en" to "Milan"), 45.46, 9.19)
            point(town("city", "Buffer", "Buffer", 9), 48.0, -0.2) // a neighbour's town in the buffer: not counted here
        }
        val low = MapTile.at(4, 47.78, 9.61, "place").apply { point(town("city", "LowZoom", "LowZoom", 1), 47.0, 9.0) }
        val f = File.createTempFile("overview", ".pmtiles")
        try {
            PmTiles.write(listOf(t, low).associate { it.id to PmTiles.gzip(it.bytes()) }, f)
            return f.readBytes()
        } finally { f.delete() }
    }

    /** The local name („Milano“); a town the overview has none for: the app's language. */
    @Test fun theNearestTownNamesAnAreaInTheAppsLanguage() {
        for ((lang, munich) in listOf(Locale.GERMANY to "München", Locale.US to "Munich")) {
            Locale.setDefault(lang)
            val towns = OverviewTowns.parse(archive())
            assertEquals(setOf("Ravensburg", "Chur", munich, "Milano"), towns.map { it.name }.toSet())
            assertEquals("Ravensburg", OverviewTowns.nearest(towns, GeoPoint(47.92, 9.75))?.name) // Bad Waldsee
            assertEquals("Chur", OverviewTowns.nearest(towns, GeoPoint(46.80, 9.60))?.name)
            assertNull(OverviewTowns.nearest(towns, GeoPoint(40.0, 0.0))) // nothing near: no name
            assertNull(OverviewTowns.nearest(emptyList(), GeoPoint(47.0, 9.0)))
        }
    }

    /** The real overview of the last debug build, when there is one on this machine (map data is not in git). */
    @Test fun realOverviewNamesSouthTyrol() {
        val f = File("build/intermediates/assets/debug/mergeDebugAssets/overview/base.pmtiles")
        if (!f.isFile) return
        Locale.setDefault(Locale.GERMANY)
        val towns = OverviewTowns.parse(f.readBytes())
        assertTrue("${towns.size}", towns.size > 1000)
        assertEquals("Bozen", OverviewTowns.nearest(towns, GeoPoint(46.55, 11.30))?.name)
    }
}
