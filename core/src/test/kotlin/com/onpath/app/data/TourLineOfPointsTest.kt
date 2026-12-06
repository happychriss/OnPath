package com.onpath.app.data

import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner rule (Chriss 2026-12-06): straight lines never silently count as a route. A saved plan whose stored line is only its
 * own points (straight legs between the waypoints – saved on the phone without routing data) has a distance stored (7.8 km),
 * yet it is not routed: dotted, no numbers, like a plan synced before the phone routed it. A routed line is never flagged.
 */
class TourLineOfPointsTest {
    private val wps = listOf(GeoPoint(46.670, 11.160), GeoPoint(46.640, 11.150), GeoPoint(46.610, 11.140))

    private fun plan(lineOfPoints: Boolean, m: Double = 7_800.0, kind: TourKind = TourKind.PLANNED, days: MultiDay? = null) =
        Tour(1, kind, "Meran → Lana", createdMs = 1L, activity = "BIKE", sac = 0, distanceM = m, ascentM = 40.0, descentM = 60.0,
            durationS = 1_800.0, state = "done", waypoints = wps.map { GpxWaypoint(it.lat, it.lon, null) }, days = days,
            lineOfPoints = lineOfPoints)

    @Test fun aLineOfStraightLegsBetweenItsPointsIsTheOwnPoints() {
        // one segment through the points, and one segment per leg (the junction point twice)
        assertTrue(Tour.isOwnPoints(listOf(wps), wps))
        assertTrue(Tour.isOwnPoints(listOf(wps.subList(0, 2), wps.subList(1, 3)), wps))
        // only some of the points (a leg left out) is still nothing but straight legs
        assertTrue(Tour.isOwnPoints(listOf(listOf(wps[0], wps[2])), wps))
    }

    @Test fun aRoutedLineIsNeverTheOwnPoints() {
        // more points than waypoints: the router's nodes between them
        val routed = listOf(wps[0], GeoPoint(46.661, 11.158), GeoPoint(46.652, 11.149), wps[1], GeoPoint(46.625, 11.147), wps[2])
        assertFalse(Tour.isOwnPoints(listOf(routed), wps))
        // as few points as waypoints, but snapped onto the way (a very short leg on one straight way)
        val snapped = wps.map { GeoPoint(it.lat + 0.0002, it.lon - 0.0001) }
        assertFalse(Tour.isOwnPoints(listOf(snapped), wps))
        // no line, a single point, no waypoints: nothing to say
        assertFalse(Tour.isOwnPoints(emptyList(), wps))
        assertFalse(Tour.isOwnPoints(listOf(listOf(wps[0])), wps))
        assertFalse(Tour.isOwnPoints(listOf(wps), emptyList()))
    }

    @Test fun aPlanSavedAsStraightLegsIsUnroutedWithoutNumbersThoughItHasADistance() {
        val straight = plan(lineOfPoints = true)
        assertTrue("dotted", straight.lineUnrouted)
        assertTrue("no numbers", straight.numbersUnknown)
        val routed = plan(lineOfPoints = false)
        assertFalse("routed: solid", routed.lineUnrouted)
        assertFalse("routed: numbers", routed.numbersUnknown)
        // a recording or an imported track is what it is – never „not routed“
        assertFalse(plan(lineOfPoints = true, kind = TourKind.RECORDED).lineUnrouted)
        assertFalse(plan(lineOfPoints = true, kind = TourKind.IMPORTED).numbersUnknown)
        // a browser trip with the planner's overview line keeps it solid
        assertFalse(plan(lineOfPoints = true, days = MultiDay(2, dayKeys = listOf(1L, 2L), overviewLine = true)).lineUnrouted)
    }

    /** As the phone reads its rows (TourDb's SQL, in [JdbcTours]): a straight-leg plan comes out unrouted, a routed one not. */
    @Test fun aStoredPlanOfStraightLegsReadsAsUnroutedARoutedOneNot() {
        JdbcTours().use { db ->
            val stops = wps.map { GpxWaypoint(it.lat, it.lon, null) }
            fun tp(p: GeoPoint) = TrackPoint(p.lat, p.lon, null)
            val straight = db.insertTour(TourKind.PLANNED, "straight", "BIKE", 0, listOf(wps.map(::tp)), stops, distance = 7_800.0)
            val legs = db.insertTour(TourKind.PLANNED, "legs", "BIKE", 0, listOf(wps.subList(0, 2).map(::tp), wps.subList(1, 3).map(::tp)), stops, distance = 7_800.0)
            val routedLine = listOf(wps[0], GeoPoint(46.661, 11.158), GeoPoint(46.652, 11.149), wps[1], GeoPoint(46.625, 11.147), wps[2])
            val routed = db.insertTour(TourKind.PLANNED, "routed", "BIKE", 0, listOf(routedLine.map(::tp)), stops, distance = 8_400.0)
            val recorded = db.insertTour(TourKind.RECORDED, "rec", "BIKE", 0, listOf(wps.map(::tp)), stops, distance = 7_800.0)
            assertTrue(db.getTour(straight)!!.lineUnrouted)
            assertTrue(db.getTour(legs)!!.numbersUnknown)
            assertFalse(db.getTour(routed)!!.lineUnrouted)
            assertFalse(db.getTour(recorded)!!.lineUnrouted)
            assertTrue(db.listTours().single { it.id == straight }.lineOfPoints)
        }
    }
}
