package com.onpath.app.navigation

import com.onpath.app.cells.PmTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Street names for the voice (captain 2026-12-09, debug switch „Straßennamen ansagen“): which name of the base map's
 * "transportation_name" layer is said – never a route's name, a bilingual name only in the app's language – and which
 * line is the way the route turns onto.
 */
class StreetNamesTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------------------------------------------------------------------------------------------- which name
    @Test fun aStreetNameIsSaid() {
        assertEquals("Laurinstraße", StreetNames.pick(mapOf("class" to "minor", "name" to "Laurinstraße", "name_de" to "Laurinstraße"), "de"))
        assertEquals("Galgenberger Weg", StreetNames.pick(mapOf("class" to "service", "name" to "Galgenberger Weg"), "de"))
        // path / track / cycleway names come with the new cells (trim_base.sh keeps them at z14)
        assertEquals("Am Rotkamp", StreetNames.pick(mapOf("class" to "path", "subclass" to "cycleway", "name" to "Am Rotkamp"), "de"))
        assertEquals("Laurinstraße", StreetNames.pick(mapOf("class" to "track", "name" to "Laurinstraße"), "en"))
    }

    /** Never a route's name (captain): the way's name equal to a route relation's on it ("Neuss Rundweg A6"). */
    @Test fun neverARouteName() {
        assertNull(StreetNames.pick(mapOf("class" to "path", "name" to "Neanderlandsteig", "route_1_name" to "Neanderlandsteig"), "de"))
        assertNull(StreetNames.pick(mapOf("class" to "track", "name" to "Rheinradweg", "route_2_name" to "Fernradweg", "route_3_name" to "rheinradweg"), "de"))
        // a street with a route on it keeps its own name
        assertEquals("Galgenberger Weg", StreetNames.pick(mapOf("class" to "service", "name" to "Galgenberger Weg",
            "route_1_name" to "Neuss Rundweg A6", "route_1_ref" to "A6"), "de"))
        // a road known only by its number: nothing ("ref" is never said)
        assertNull(StreetNames.pick(mapOf("class" to "tertiary", "ref" to "K 20"), "de"))
    }

    /**
     * Bilingual names (South Tyrol): only the part in the app's language (`name:<lang>`), never both. Without that part
     * the FIRST part as it stands on the sign (captain 2026-12-09) – not the map's name:de.
     */
    @Test fun bilingualOnlyThePartInTheAppLanguage() {
        val bozen = mapOf("class" to "minor", "name" to "Laurinstraße - Via Laurino", "name:de" to "Laurinstraße", "name:it" to "Via Laurino")
        assertEquals("Laurinstraße", StreetNames.pick(bozen, "de"))
        assertEquals("Laurinstraße", StreetNames.pick(bozen, "en"))     // no English part: the sign's first part
        assertEquals("Laurin Street", StreetNames.pick(bozen + ("name:en" to "Laurin Street"), "en"))
        // Italian first on the sign: an English app says the Italian part, a German one its own
        val italianFirst = mapOf("class" to "minor", "name" to "Via Laurino - Laurinstraße", "name:de" to "Laurinstraße", "name:it" to "Via Laurino")
        assertEquals("Via Laurino", StreetNames.pick(italianFirst, "en"))
        assertEquals("Laurinstraße", StreetNames.pick(italianFirst, "de"))
        assertEquals("Bolzano", StreetNames.pick(mapOf("class" to "minor", "name" to "Bolzano / Bozen", "name:de" to "Bozen"), "en"))
        // bilingual without the parts: the first part of the name itself
        assertEquals("Laurinstraße", StreetNames.pick(mapOf("class" to "minor", "name" to "Laurinstraße - Via Laurino"), "de"))
        assertEquals("Bozen", StreetNames.pick(mapOf("class" to "minor", "name" to "Bozen - Bolzano"), "en"))
        assertEquals("Bahnhofstraße", StreetNames.pick(mapOf("class" to "minor", "name" to "Bahnhofstraße / Via Stazione"), "de"))
        // a hyphen inside a name is no second language
        assertEquals("Neuss-Hafen-Straße", StreetNames.pick(mapOf("class" to "minor", "name" to "Neuss-Hafen-Straße"), "de"))
    }

    /** Motorway exits, ferries, railways, construction: never a way to turn onto by name. */
    @Test fun onlyWaysOneTurnsOnto() {
        assertNull(StreetNames.pick(mapOf("class" to "motorway", "subclass" to "junction", "name" to "Neuss-Hafen"), "de"))
        assertNull(StreetNames.pick(mapOf("class" to "ferry", "name" to "Rheinfähre Zons-Urdenbach"), "de"))
        assertNull(StreetNames.pick(mapOf("class" to "minor_construction", "name" to "Werner-Böttcher-Straße"), "de"))
        assertNull(StreetNames.pick(mapOf("class" to "rail", "name" to "S-Bahn"), "de"))
    }

    // ------------------------------------------------------------------------------------------- which line
    private val lat0 = 51.1690; private val lon0 = 6.9250
    private fun north(m: Double) = m / 111_320.0
    private fun east(m: Double) = m / (111_320.0 * cos(Math.toRadians(lat0)))
    /** A straight line through (dx, dy) metres from the origin, [len] long, heading [deg]. */
    private fun line(name: String, dx: Double, dy: Double, deg: Double, len: Double = 200.0): StreetNames.Line {
        val r = Math.toRadians(deg)
        val n = 11
        val lat = DoubleArray(n) { i -> lat0 + north(dy + (i - n / 2) * len / (n - 1) * cos(r)) }
        val lon = DoubleArray(n) { i -> lon0 + east(dx + (i - n / 2) * len / (n - 1) * kotlin.math.sin(r)) }
        return StreetNames.Line(name, lat, lon)
    }

    @Test fun theLineAlongTheWayIsTaken() {
        val lines = listOf(line("Laurinstraße", 0.0, 0.0, 90.0), line("Hauptstraße", 0.0, 0.0, 0.0))
        // riding east (or west) on the origin: the east-west line, whatever the drawing direction
        assertEquals("Laurinstraße", StreetNames.best(lines, lat0, lon0, 90.0))
        assertEquals("Laurinstraße", StreetNames.best(lines, lat0, lon0, 265.0))
        assertEquals("Hauptstraße", StreetNames.best(lines, lat0, lon0, 2.0))
        // 45° to both: neither
        assertNull(StreetNames.best(lines, lat0, lon0, 45.0))
    }

    /** Hilden (captain 2026-12-10): the cycleway beside Berliner Straße (its line 4 m away) and a path line named Heubesstraße. */
    @Test fun hildenCycleway() {
        assertEquals("Berliner Straße", StreetNames.best(listOf(line("Berliner Straße", 0.0, 4.0, 90.0)), lat0, lon0, 90.0))
        assertEquals("Heubesstraße", StreetNames.pick(mapOf("class" to "path", "subclass" to "footway", "name" to "Heubesstraße"), "de"))
    }

    @Test fun aLineBesideTheWayIsNotItsName() {
        // a parallel street 25 m away (the route is on an unnamed path): no name
        assertNull(StreetNames.best(listOf(line("Laurinstraße", 0.0, 25.0, 90.0)), lat0, lon0, 90.0))
        // a cycleway beside the road (5 m): the road's name is what one says
        assertEquals("Laurinstraße", StreetNames.best(listOf(line("Laurinstraße", 0.0, 5.0, 90.0)), lat0, lon0, 90.0))
        // two parallel names as close: not sure – nothing
        assertNull(StreetNames.best(listOf(line("Laurinstraße", 0.0, 3.0, 90.0), line("Rosengartenstraße", 0.0, -3.0, 90.0)), lat0, lon0, 90.0))
        assertNull(StreetNames.best(emptyList(), lat0, lon0, 90.0))
    }

    // ------------------------------------------------------------------------- from a real tile file on disk
    @Test fun readsTheNameFromTheBaseMapTiles() {
        val z = 14
        val (tx, ty) = tileOf(lat0, lon0, z)
        val tile = Mvt(z, tx, ty).apply {
            line(mapOf("class" to "minor", "name" to "Laurinstraße - Via Laurino", "name:de" to "Laurinstraße"),
                lat0 to lon0 - east(150.0), lat0 to lon0 + east(150.0))
            line(mapOf("class" to "path", "name" to "Neanderlandsteig", "route_1_name" to "Neanderlandsteig"),
                lat0 - north(150.0) to lon0, lat0 + north(150.0) to lon0)
        }.bytes()
        val f = tmp.newFile("base.pmtiles")
        PmTiles.write(mapOf(Triple(z, tx, ty) to PmTiles.gzip(tile)), f)
        val names = TileStreetNames({ f }, { "de" })
        assertEquals("Laurinstraße", names.nameAt(lat0, lon0 + east(20.0), 90.0))
        assertNull("a route's name", names.nameAt(lat0 + north(20.0), lon0, 0.0))
        assertNull("off the tiles", names.nameAt(lat0 + 1.0, lon0, 90.0))
        // no base map (yet): nothing, no crash
        assertNull(TileStreetNames({ null }, { "de" }).nameAt(lat0, lon0, 90.0))
        assertNull(TileStreetNames({ java.io.File(tmp.root, "missing.pmtiles") }, { "de" }).nameAt(lat0, lon0, 90.0))
    }

    private fun tileOf(lat: Double, lon: Double, z: Int): Pair<Int, Int> {
        val n = 1 shl z
        val x = floor((lon + 180) / 360 * n).toInt()
        val y = floor((1 - ln(tan(Math.toRadians(lat)) + 1 / cos(Math.toRadians(lat))) / PI) / 2 * n).toInt()
        return x to y
    }

    /** A hand-encoded MVT tile with one layer "transportation_name" of lines with string tags. */
    private class Mvt(val z: Int, val x: Int, val y: Int) {
        private val keys = ArrayList<String>(); private val values = ArrayList<String>()
        private val feats = ArrayList<ByteArray>()
        fun line(tags: Map<String, String>, vararg pts: Pair<Double, Double>) {
            val t = ArrayList<Int>()
            for ((k, v) in tags) {
                t += keys.indexOf(k).takeIf { it >= 0 } ?: keys.size.also { keys += k }
                t += values.indexOf(v).takeIf { it >= 0 } ?: values.size.also { values += v }
            }
            val g = ArrayList<Int>()
            var cx = 0; var cy = 0
            pts.forEachIndexed { i, (lat, lon) ->
                val n = (1 shl z).toDouble()
                val px = Math.round(((lon + 180) / 360 * n - x) * 4096).toInt()
                val py = Math.round(((1 - ln(tan(Math.toRadians(lat)) + 1 / cos(Math.toRadians(lat))) / PI) / 2 * n - y) * 4096).toInt()
                if (i == 0) g += (1 or (1 shl 3)) else if (i == 1) g += (2 or ((pts.size - 1) shl 3))
                g += zz(px - cx); g += zz(py - cy); cx = px; cy = py
            }
            feats += W().apply { packed(2, t.toIntArray()); uint(3, 2); packed(4, g.toIntArray()) }.o.toByteArray()
        }
        fun bytes(): ByteArray {
            val l = W()
            l.str(1, "transportation_name")
            feats.forEach { l.bytes(2, it) }
            keys.forEach { l.str(3, it) }
            values.forEach { v -> l.bytes(4, W().apply { str(1, v) }.o.toByteArray()) }
            l.uint(5, 4096); l.uint(15, 2)
            // another layer first: it is skipped
            val other = W().apply { str(1, "water"); uint(5, 4096); uint(15, 2) }
            return W().apply { bytes(3, other.o.toByteArray()); bytes(3, l.o.toByteArray()) }.o.toByteArray()
        }
        private fun zz(n: Int) = (n shl 1) xor (n shr 31)
    }

    private class W {
        val o = ByteArrayOutputStream()
        fun varint(v: Long) { var x = v; while (x >= 0x80) { o.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; o.write(x.toInt()) }
        fun key(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())
        fun bytes(field: Int, b: ByteArray) { key(field, 2); varint(b.size.toLong()); o.write(b) }
        fun str(field: Int, s: String) = bytes(field, s.toByteArray())
        fun packed(field: Int, v: IntArray) { val w = W(); v.forEach { w.varint(it.toLong() and 0xffffffffL) }; bytes(field, w.o.toByteArray()) }
        fun uint(field: Int, v: Long) { key(field, 0); varint(v) }
    }
}
