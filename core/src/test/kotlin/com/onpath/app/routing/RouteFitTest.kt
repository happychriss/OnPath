package com.onpath.app.routing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The whole route on the map (Chriss 2026-12-13: position in Hilden, the route far away – „dann will man die Route sehen,
 * nicht seinen Standort und die Route“): my position belongs to the picture only near the route.
 */
class RouteFitTest {
    // a route near Meran, about 5.5 km × 3.8 km
    private val route = listOf(GeoPoint(46.65, 11.10), GeoPoint(46.70, 11.12), GeoPoint(46.68, 11.15))

    @Test fun myPositionFarFromTheRouteStaysOut() {
        assertFalse("Hilden", RouteFit.nearRoute(route, GeoPoint(51.17, 6.93)))
    }

    @Test fun myPositionInsideTheRoutesFrameOrUpToTwoKilometresBesideItBelongsToIt() {
        assertTrue("in its frame, off the line", RouteFit.nearRoute(route, GeoPoint(46.66, 11.14)))
        // 2 km north = 0.01799°; east at 46.7° = 0.02622°
        assertTrue("1.9 km north", RouteFit.nearRoute(route, GeoPoint(46.7171, 11.12)))
        assertFalse("2.1 km north", RouteFit.nearRoute(route, GeoPoint(46.7189, 11.12)))
        assertTrue("1.9 km south", RouteFit.nearRoute(route, GeoPoint(46.6329, 11.12)))
        assertFalse("2.1 km south", RouteFit.nearRoute(route, GeoPoint(46.6311, 11.12)))
        assertTrue("1.9 km east", RouteFit.nearRoute(route, GeoPoint(46.68, 11.1749)))
        assertFalse("2.1 km east", RouteFit.nearRoute(route, GeoPoint(46.68, 11.1776)))
        assertTrue("1.9 km west", RouteFit.nearRoute(route, GeoPoint(46.68, 11.0751)))
        assertFalse("2.1 km west", RouteFit.nearRoute(route, GeoPoint(46.68, 11.0724)))
    }

    @Test fun withoutARouteThereIsNothingToBeNearTo() {
        assertFalse(RouteFit.nearRoute(emptyList(), GeoPoint(46.66, 11.14)))
    }
}
