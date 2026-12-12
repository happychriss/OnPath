package com.onpath.app.plansync

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review routing M5: a browser route is stored only as a real route – never as straight legs with ascent 0. */
class SyncedRoutingTest {
    private val a = GeoPoint(46.0, 11.0); private val b = GeoPoint(46.1, 11.1)
    private fun route(straight: Boolean, error: String? = null) =
        PlannedRoute(listOf(PlannedLeg(listOf(a, b), straight)), 12_000.0, 0.0, 0.0, 3_000.0, error)

    @Test fun onlyARealRouteIsStored() {
        assertTrue(SyncedRouting.storable(route(straight = false)))
        assertFalse("no routing data there: straight legs", SyncedRouting.storable(route(straight = true, error = "No detailed map here yet.")))
        assertFalse(SyncedRouting.storable(route(straight = true)))
        assertFalse(SyncedRouting.storable(route(straight = false, error = "x")))
    }

    // ---------------- field 2026-12-09 (Pixel 7): "route nordeutschland", one route without days, 2 936 km ----------------

    /** Hamburg → Hannover → Kassel → Frankfurt: ~380 km straight in three legs, each well under the phone's 300 km. */
    private val north = listOf(GeoPoint(53.55, 9.99), GeoPoint(52.37, 9.73), GeoPoint(51.31, 9.49), GeoPoint(50.11, 8.68))
    /** Hamburg → Lüneburg → Uelzen: ~80 km. */
    private val short = listOf(GeoPoint(53.55, 9.99), GeoPoint(53.25, 10.41), GeoPoint(52.96, 10.56))

    private fun tour(pts: List<GeoPoint>, distanceM: Double = 0.0, days: com.onpath.app.data.MultiDay? = null,
                     kind: com.onpath.app.data.TourKind = com.onpath.app.data.TourKind.PLANNED) =
        com.onpath.app.data.Tour(1, kind, "route nordeutschland", 0L, "BIKE_TOURING", 0, distanceM, 0.0, 0.0, 0.0, "done",
            pts.map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, null) }, uuid = "u", days = days)

    @Test fun theLengthIsTheSumOfTheStraightLinesBetweenThePoints() {
        val km = SyncedRouting.straightKm(north)
        assertTrue("$km km", km in 350.0..420.0)
        assertTrue(SyncedRouting.straightKm(short) in 60.0..100.0)
        assertTrue(SyncedRouting.straightKm(north.take(1)) == 0.0)
    }

    /** Captain 2026-12-09 (variant A): over the phone's 300 km and without days → routed only when opened, never in the background. */
    @Test fun aRouteWithoutDaysOverThePhonesCapIsRoutedOnlyWhenOpened() {
        assertTrue(SyncedRouting.routedWhenOpened(tour(north)))
        assertFalse("under 300 km: routed in the background as before", SyncedRouting.routedWhenOpened(tour(short)))
        assertFalse("a trip with days keeps its own rules", SyncedRouting.routedWhenOpened(tour(north, days = com.onpath.app.data.MultiDay(3))))
        assertFalse("a done tour is no plan", SyncedRouting.routedWhenOpened(tour(north, kind = com.onpath.app.data.TourKind.RECORDED)))
    }

    /** My routes' card: „Wird beim Öffnen berechnet“ only while it is not routed yet (stored 0 m, its points as the line). */
    @Test fun itsCardSaysCalculatedWhenOpenedOnlyWhileItIsNotRoutedYet() {
        assertTrue(SyncedRouting.waitsForOpen(tour(north)))
        assertFalse("routed on the phone and saved: its numbers", SyncedRouting.waitsForOpen(tour(north, distanceM = 412_000.0)))
        assertFalse(SyncedRouting.waitsForOpen(tour(short)))
    }

    // "the app routes them again when the data arrives": SyncedRoutingFlowTest (:state) – stored only when storable, routed once when the data comes
}
