package com.onpath.app.cells

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Join faster, step 1c (S10 2026-12-04: pois.geojson took 41 of a 51 s join): a store generation's own pois.geojson is
 * passed on as text – the same bytes as parsing every POI with Gson, any shape, any string; a file not as the store
 * writes it is read the slow way instead (same result), and broken JSON still throws (the old store stays).
 */
class GeoJsonOwnFeaturesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val features = listOf(
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[11.40411,47.2692]},"properties":{"id":"n1","name":"Café \"Zum {Löwen}\" [1]","pr":3}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[7.0,51.5,120.5]},"properties":{"name":"back\\slash \\\" ] } ,"}}""",
        """{"type":"Feature","properties":{"name":"properties first"},"geometry":{"type":"Point","coordinates":[8.1,50.1]}}""",
        """{"type":"Feature","geometry":{"type":"LineString","coordinates":[[9.1,48.1],[9.2,48.2]]},"properties":{}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[1e1,4.5E1]},"properties":{"x":"  – ü 😀"}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[12.0,-0.5]},"properties":{"id":"far"}}""",
        // captain's hard cases: "coordinates" in the properties (before and after the geometry), empty properties, no
        // geometry at all (skipped as today), \u escapes and = < > & ' (Gson writes them as they came: not html-safe)
        """{"type":"Feature","properties":{"coordinates":[1.0,2.0]},"geometry":{"type":"Point","coordinates":[8.5,49.5]}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[8.6,49.6]},"properties":{"coordinates":[3.0,4.0]}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[8.7,49.7]},"properties":{}}""",
        """{"type":"Feature","properties":{"name":"no geometry"}}""",
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[8.8,49.8]},"properties":{"name":"a=b <c> & 'd' \u00e9\u0001\t"}}""",
        // numbers as strings: Gson reads them (asDouble) – the text reader leaves this one to Gson
        """{"type":"Feature","geometry":{"type":"Point","coordinates":["8.9","49.9"]},"properties":{}}""",
    )

    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }
    private fun own(fs: List<String>) = file("own.geojson", """{"type":"FeatureCollection","features":[""" + fs.joinToString(",") + "]}\n")

    @Test fun ownFeaturesGiveTheSameFileAsTheParsedOnes() {
        val src = own(features)
        // first through the old merge (Gson's own text), then both readers over that file
        val gson = File(tmp.root, "gson.geojson")
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(src) { _, _ -> true }), gson, fast = false)
        for (keep in listOf<(Double, Double) -> Boolean>({ _, _ -> true }, { lat, _ -> lat > 48.0 }, { _, _ -> false })) {
            val old = File(tmp.root, "old.geojson"); val new = File(tmp.root, "new.geojson")
            val ro = GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(gson, own = true, keep = keep)), old, fast = false)
            val rn = GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(gson, own = true, keep = keep)), new)
            assertArrayEquals(old.readBytes(), new.readBytes())
            assertEquals(ro, rn)
        }
    }

    /** Captain's check 3: Gson's toString gives a file it wrote back char for char – the oracle the fast path relies on. */
    @Test fun gsonWritesItsOwnFileBackCharForChar() {
        val once = File(tmp.root, "once.geojson"); val twice = File(tmp.root, "twice.geojson")
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(own(features)) { _, _ -> true }), once, fast = false)
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(once) { _, _ -> true }), twice, fast = false)
        assertEquals(once.readText(), twice.readText())
    }

    @Test fun featuresOfAnotherShapeAreCountedAndSaidOnce() {
        com.onpath.app.debug.Problems.clear()
        val gson = File(tmp.root, "g.geojson")
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(own(features)) { _, _ -> true }), gson, fast = false)
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(gson, own = true) { _, _ -> true }), File(tmp.root, "x.geojson"))
        val warn = com.onpath.app.debug.Problems.snapshot().filter { it.area == "cells" && it.message.contains("not in the usual point shape") }
        assertEquals(1, warn.size)
        assertTrue(warn.single().message, warn.single().message.startsWith("1 map POIs"))
    }

    @Test fun thePointIsReadFromTheTextOnlyInTheUsualShape() {
        assertEquals(47.2692 to 11.40411, GeoJsonMerge.pointOf(features[0]))
        assertEquals(51.5 to 7.0, GeoJsonMerge.pointOf(features[1]))
        assertEquals("another key order", 50.1 to 8.1, GeoJsonMerge.pointOf(features[2]))
        assertEquals("a line: its first point", 48.1 to 9.1, GeoJsonMerge.pointOf(features[3]))
        assertEquals(45.0 to 10.0, GeoJsonMerge.pointOf(features[4]))
        assertEquals("\"coordinates\" in the properties first", 49.5 to 8.5, GeoJsonMerge.pointOf(features[6]))
        assertEquals("… and after", 49.6 to 8.6, GeoJsonMerge.pointOf(features[7]))
        assertNull("no geometry: Gson says", GeoJsonMerge.pointOf(features[9]))
        assertNull("numbers as strings: Gson says", GeoJsonMerge.pointOf(features[11]))
        assertNull("a key twice", GeoJsonMerge.pointOf("""{"geometry":{"coordinates":[1,2]},"geometry":{"coordinates":[3,4]}}"""))
        assertNull("an escaped key", GeoJsonMerge.pointOf("""{"geo\u006detry":{"coordinates":[1,2]}}"""))
        assertNull("a space", GeoJsonMerge.pointOf("""{"geometry": {"coordinates":[1,2]}}"""))
        assertNull("a cut feature", GeoJsonMerge.pointOf("""{"geometry":{"coordinates":[1,2"""))
        assertEquals(2.0 to 1.0, GeoJsonMerge.pointOf("""{"geometry":{"coordinates":[1,2]}}"""))
    }

    @Test fun anEmptyStoreFileHasNoFeatures() {
        var n = 0
        GeoJsonMerge.forEachOwnFeature(own(emptyList())) { n++ }
        assertEquals(0, n)
    }

    @Test fun aFileNotAsTheStoreWritesItThrows() {
        val whole = """{"type":"FeatureCollection","features":[""" + features.joinToString(",") + "]}\n"
        val bad = listOf(
            "cut off" to whole.dropLast(30),
            "another start" to """{"features":[""" + features[0] + "]}",
            "spaces" to """{"type":"FeatureCollection","features":[ """ + features[0] + "]}",
            "no end" to whole.dropLast(2),
            "after the end" to "$whole{}",
            "a bracket too many" to """{"type":"FeatureCollection","features":[""" + features[0] + "}]}",
        )
        for ((why, text) in bad) {
            try { GeoJsonMerge.forEachOwnFeature(file("bad.geojson", text)) { }; fail("$why: read") }
            catch (e: GeoJsonMerge.NotOwnException) { assertTrue(why, e.message!!.contains("not as the map store writes it")) }
        }
    }

    @Test fun aStoreFileOfAnotherShapeIsReadTheSlowWayWithTheSameResult() {
        val spaced = file("spaced.geojson", "{ \"type\": \"FeatureCollection\", \"features\": [ " + features.joinToString(", ") + " ] }")
        val a = File(tmp.root, "a.geojson"); val b = File(tmp.root, "b.geojson")
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(spaced, own = true) { _, _ -> true }), a)
        GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(spaced) { _, _ -> true }), b, fast = false)
        assertArrayEquals(b.readBytes(), a.readBytes())
        try { GeoJsonMerge.merge(listOf(GeoJsonMerge.Input(file("cut.geojson", own(features).readText().dropLast(30)), own = true) { _, _ -> true }),
            File(tmp.root, "c.geojson")); fail("broken JSON was read") }
        catch (e: Exception) { assertTrue("$e", e !is GeoJsonMerge.NotOwnException) }
    }
}
