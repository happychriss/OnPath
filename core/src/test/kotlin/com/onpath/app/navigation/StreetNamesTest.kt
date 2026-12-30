package com.onpath.app.navigation

import com.onpath.app.cells.PmTiles
import com.onpath.app.testkit.MapTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.math.cos

/**
 * Street names for the voice (captain 2026-12-09, debug switch „Straßennamen ansagen“): which name of the base map's
 * "transportation_name" layer is said – the one on the sign, never a route's name – and which
 * line is the way the route turns onto.
 */
class StreetNamesTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------------------------------------------------------------------------------------------- which name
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
     * The voice says what stands on the sign: a name in the app's language only when it is one part of the local name (South
     * Tyrol), else the local name – its FIRST part when there are several (captain, 2026-12-26).
     */
    @Test fun theNameOnTheSignIsSaid() {
        assertEquals("Laurinstraße", StreetNames.pick(mapOf("class" to "minor", "name" to "Laurinstraße", "name_de" to "Laurinstraße"), "de"))
        assertEquals("Galgenberger Weg", StreetNames.pick(mapOf("class" to "service", "name" to "Galgenberger Weg"), "de"))
        // path / track / cycleway names come with the new cells (trim_base.sh keeps them at z14)
        assertEquals("Am Rotkamp", StreetNames.pick(mapOf("class" to "path", "subclass" to "cycleway", "name" to "Am Rotkamp"), "de"))
        assertEquals("Laurinstraße", StreetNames.pick(mapOf("class" to "track", "name" to "Laurinstraße"), "en"))
        // two languages on one sign
        val bozen = mapOf("class" to "minor", "name" to "Laurinstraße - Via Laurino", "name:de" to "Laurinstraße", "name:it" to "Via Laurino")
        assertEquals("Laurinstraße", StreetNames.pick(bozen, "de"))
        assertEquals("Laurinstraße", StreetNames.pick(bozen, "en"))     // no English part: the sign's first part
        assertEquals("Laurinstraße", StreetNames.pick(bozen + ("name:en" to "Laurin Street"), "en")) // not on the sign
        // Italian first on the sign: an English app says the Italian part, a German one its own
        val italianFirst = mapOf("class" to "minor", "name" to "Via Laurino - Laurinstraße", "name:de" to "Laurinstraße", "name:it" to "Via Laurino")
        assertEquals("Via Laurino", StreetNames.pick(italianFirst, "en"))
        assertEquals("Laurinstraße", StreetNames.pick(italianFirst, "de"))
        assertEquals("Bolzano", StreetNames.pick(mapOf("class" to "minor", "name" to "Bolzano / Bozen", "name:de" to "Bozen"), "en"))
        // a named trail: the voice reads the base map, never the names our own layers draw (extract_overlays.py)
        assertEquals("Algunder Waalweg", StreetNames.pick(mapOf("class" to "path", "name" to "Algunder Waalweg - Sentiero della roggia di Lagundo",
            "name:de" to "Algunder Waalweg", "name_de" to "Algunder Waalweg"), "de"))
        // Brno: the German name in the map stands on no sign
        assertEquals("Chorvatská", StreetNames.pick(mapOf("class" to "minor", "name" to "Chorvatská", "name:de" to "Kroatische Straße", "name_de" to "Kroatische Straße"), "de"))
        // Cyrillic: the local name in Latin letters, so the voice can read it
        assertEquals("ulitsa Lenina", StreetNames.pick(mapOf("class" to "minor", "name" to "улица Ленина", "name:nonlatin" to "улица Ленина",
            "name:latin" to "ulitsa Lenina", "name_de" to "улица Ленина"), "de"))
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
        val tile = MapTile.at(z, lat0, lon0, StreetNames.LAYER).apply {
            line(mapOf("class" to "minor", "name" to "Laurinstraße - Via Laurino", "name:de" to "Laurinstraße"),
                lat0 to lon0 - east(150.0), lat0 to lon0 + east(150.0))
            line(mapOf("class" to "path", "name" to "Neanderlandsteig", "route_1_name" to "Neanderlandsteig"),
                lat0 - north(150.0) to lon0, lat0 + north(150.0) to lon0)
        }
        val f = tmp.newFile("base.pmtiles")
        PmTiles.write(mapOf(tile.id to PmTiles.gzip(tile.bytes())), f)
        val names = TileStreetNames({ f }, { "de" })
        assertEquals("Laurinstraße", names.nameAt(lat0, lon0 + east(20.0), 90.0))
        assertNull("a route's name", names.nameAt(lat0 + north(20.0), lon0, 0.0))
        assertNull("off the tiles", names.nameAt(lat0 + 1.0, lon0, 90.0))
        // no base map (yet): nothing, no crash
        assertNull(TileStreetNames({ null }, { "de" }).nameAt(lat0, lon0, 90.0))
        assertNull(TileStreetNames({ java.io.File(tmp.root, "missing.pmtiles") }, { "de" }).nameAt(lat0, lon0, 90.0))
    }
}
