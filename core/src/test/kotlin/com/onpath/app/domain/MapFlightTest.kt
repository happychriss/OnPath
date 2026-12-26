package com.onpath.app.domain

import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long the map flies to a place (owner 2026-12-25: Hilden → Hurghada). */
class MapFlightTest {
    private val hilden = GeoPoint(51.17, 6.94)
    private val hurghada = GeoPoint(27.26, 33.81)
    private fun ms(to: GeoPoint, toZoom: Double = 14.0, slow: Boolean = false, animate: Boolean = true) =
        MapFlight.ms(hilden, 14.0, to, toZoom, view = 900.0, base = 700, slow = slow, animate = animate)

    @Test fun aShortWayStaysShortAndAFarOneTakesItsTimeButNotTooLong() {
        assertEquals("the next street", 700, ms(GeoPoint(51.171, 6.941)))
        val cologne = ms(GeoPoint(50.94, 6.96))
        val far = ms(hurghada)
        assertTrue("Cologne $cologne < Hurghada $far", cologne in 701 until far)
        assertTrue("$far", far in 2_000..MapFlight.MAX_MS)
        assertTrue("the other side of the world", ms(GeoPoint(-41.3, 174.8)) <= MapFlight.MAX_MS)
        assertEquals("over the date line is a short way", MapFlight.ms(GeoPoint(0.0, 179.9), 10.0, GeoPoint(0.0, -179.9), 10.0, 900.0, 700),
            MapFlight.ms(GeoPoint(0.0, 0.0), 10.0, GeoPoint(0.0, 0.2), 10.0, 900.0, 700))
        assertEquals("only nearer, same place", 700, ms(hilden, toZoom = 15.0))
        assertEquals("a phone whose map stutters", MapFlight.MAX_SLOW_MS, ms(hurghada, slow = true))
        assertEquals("animations removed in the system", 0, ms(hurghada, animate = false))
        assertTrue("over other areas: the overview alone", FlightLook.overviewOnly(hilden, hurghada))
        assertTrue("Cologne: the detailed map stays", !FlightLook.overviewOnly(hilden, GeoPoint(50.94, 6.96)))
        assertEquals("a map without a size yet", 700, MapFlight.ms(hilden, 14.0, hurghada, 14.0, 0.0, 700))
        theDetailsGoAlsoWhenTheFirstFrameComesTooLate(far)
    }

    /** GitHub runs 51914242546, 51916652237: the first drawn frame came after the arc, the detailed map never went and had no soft return. */
    private fun theDetailsGoAlsoWhenTheFirstFrameComesTooLate(ms: Int) {
        val above = MapFlight.aboveMs(hilden, 14.0, hurghada, 14.0, 900.0, ms, FlightLook.HIDE_BELOW_ZOOM)!!
        assertTrue("out of the details early in the flight: $above of $ms", above in 100..ms / 4)
        assertEquals("already far out", 0, MapFlight.aboveMs(hilden, 9.0, hurghada, 14.0, 900.0, ms, FlightLook.HIDE_BELOW_ZOOM))
        assertEquals("a short way stays near", null, MapFlight.aboveMs(hilden, 14.0, GeoPoint(51.171, 6.941), 14.0, 900.0, 700, FlightLook.HIDE_BELOW_ZOOM))

        val clock = ArrayList<Pair<Int, () -> Unit>>()
        var away = false; var times = 0
        val look = FlightLook.StepBack({ at, run -> clock += at to run }) { away = true; times++ }
        // no frame on the way: the first one shows the map near the goal already
        look.starts(above)
        clock.filter { it.first < ms }.forEach { it.second() }
        look.camera(12.0)
        assertTrue("nothing drawn on the way: the details are away all the same", away)
        look.ends(); away = false // arrived: SoftDetail brings them back
        clock.forEach { it.second() }; look.camera(5.0)
        assertTrue("at the goal they are back and stay", !away && times == 1)

        // frames come: the first one above the zoom, not before, and the clock has nothing left to do
        clock.clear(); look.starts(above); look.camera(11.0)
        assertTrue("still near", !away)
        look.camera(8.0); clock.forEach { it.second() }
        assertTrue("once", away && times == 2)
        // a finger stops the flight, the next one starts: the old clock does not hide the new one's map
        look.ends(); away = false; val old = clock.toList(); look.starts(null); old.forEach { it.second() }
        assertTrue("an older flight's clock", !away)
    }
}
