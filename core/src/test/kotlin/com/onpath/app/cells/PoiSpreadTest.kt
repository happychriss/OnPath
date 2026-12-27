package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** [PoiSpread]: signs close together are all shown where little stands around, and a town stays as it was. The planner's check has the same cases. */
class PoiSpreadTest {
    private val lat = 46.62; private val lon = 11.10 // above Lana

    /** A POI [east] / [south] metres from the place. */
    private fun at(kind: String, east: Double, south: Double, pr: Long = 0, dz: Int = 0, merged: Boolean = false, detail: Boolean = false): PoiSpread.Point? {
        val m = 1 / (40_075_016.686 * 0.68684) // one metre in the unit square at this latitude
        return PoiSpread.sign(PoiDensity.Point(PoiTiles.mercX(lon) + east * m, PoiTiles.mercY(lat) + south * m, kind, true, pr), dz, merged, detail)
    }

    private fun shiftsAt(z: Int, vararg p: PoiSpread.Point?) = PoiSpread.shifts(p.map { it!! })[z - PoiSpread.MIN_ZOOM]

    @Test fun liftAndInnAloneStandSideBySideAndTheLiftStaysOnItsPlace() {
        val pair = arrayOf(at("restaurant", 30.0, 5.0), at("lift", 0.0, 0.0))
        assertEquals(mapOf(0 to PoiSpread.Shift(31, 0)), shiftsAt(13, *pair))
        assertEquals(mapOf(0 to PoiSpread.Shift(26, 0)), shiftsAt(14, *pair))
        assertEquals(mapOf(0 to PoiSpread.Shift(17, 0)), shiftsAt(15, *pair))
        assertEquals("far enough apart by themselves", emptyMap<Int, PoiSpread.Shift>(), shiftsAt(16, *pair))
    }

    @Test fun twoPlacesOnOneSpotAlsoPart() {
        val s = shiftsAt(13, at("spring", 0.0, 0.0), at("hut", 0.0, 0.0))
        assertEquals("only the spring moves", setOf(0), s.keys)
        assertTrue(abs(s.getValue(0).x) >= 28)
    }

    @Test fun aTownStaysAsItWas() {
        // 6 x 6 places 60 m apart: many signs touch
        val town = (0 until 36).map { at("restaurant", (it % 6) * 60.0, (it / 6) * 60.0, pr = it.toLong()) }.toTypedArray()
        for (z in 13..16) assertTrue("z$z", shiftsAt(z, *town).isEmpty())
        // a pair with four others near it, none of them touching
        val busy = arrayOf(at("lift", 0.0, 0.0), at("cafe", 20.0, 0.0), at("cafe", 400.0, 0.0), at("cafe", -400.0, 0.0), at("cafe", 0.0, 400.0), at("cafe", 0.0, -400.0))
        assertTrue(shiftsAt(13, *busy).isEmpty())
        assertEquals("one fewer: quiet", setOf(1), shiftsAt(13, *busy.copyOf(5)).keys)
    }

    @Test fun aSignNeverMovesOntoAnother() {
        // the inn would go right, where the viewpoint stands
        assertTrue(shiftsAt(13, at("lift", 0.0, 0.0), at("restaurant", 30.0, 0.0), at("viewpoint", 290.0, 0.0)).isEmpty())
    }

    @Test fun onlySignsDrawnAtTheZoomCount() {
        assertEquals("parking is hidden by default", null, at("parking", 0.0, 0.0))
        assertTrue("drawn from 17", shiftsAt(13, at("lift", 0.0, 0.0), at("cafe", 10.0, 0.0, dz = 17)).isEmpty())
        val stops = arrayOf(at("lift", 0.0, 0.0), at("bus", 10.0, 0.0, merged = true), at("bus", 12.0, 0.0, detail = true))
        assertEquals(setOf(1), shiftsAt(13, *stops).keys)
        assertEquals(setOf(2), shiftsAt(16, *stops).keys)
    }

    @Test fun theFingerFindsTheSignWhereItIsDrawn() {
        val props = mapOf("x14" to 20, "y14" to -10)
        assertEquals(17.0, PoiSpread.onScreen(14.0, props::get).first, 1e-9)
        assertEquals(-8.85, PoiSpread.onScreen(14.5, props::get).second, 1e-9)
        assertEquals(0.0 to 0.0, PoiSpread.onScreen(13.9, props::get))
        assertEquals(0.0 to 0.0, PoiSpread.onScreen(17.0, props::get))
    }
}
