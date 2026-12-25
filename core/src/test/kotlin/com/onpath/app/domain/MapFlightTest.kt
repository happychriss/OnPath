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
    }
}
