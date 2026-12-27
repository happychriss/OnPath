package com.onpath.app.routing

import com.onpath.app.data.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The joins of a plan routed leg by leg (PLANNER_VERSION 4, owner 2026-11-05): a point tapped beside the road, snapped
 * onto a side way, makes its two legs go in and back the same way. A whole BRouter request cut that there-and-back
 * (its via correction); the Planner does the same at the join – not at a pinned point, not beyond the via correction's
 * reach, and never when the point lies on that side way (owner rule: a point on a way is always visited, core feature C3).
 * Real data: tools/routing/jvm-test/LegsVsWholeTest.kt (old vs new on random plans), SpurStopJvmTest.kt.
 */
class PlannerLegsTest {
    private val lat = 51.48
    /** A point on the road (an east-west line at [lat]) at [lon]. */
    private fun road(lon: Double) = GeoPoint(lat, lon)
    /** [m] metres south of [p] (0.00001° lat ≈ 1.11 m). */
    private fun south(p: GeoPoint, m: Double) = GeoPoint(p.lat - m / 111_195.0, p.lon)

    private val roadWay = WayAttrs("road", "asphalt")
    private val pathWay = WayAttrs("path", "ground")

    private val a = road(7.400)
    private val c = road(7.412)
    private val junction = road(7.406)

    /**
     * A road along [lat] with a vertex every 0.0015° and a side path south from [junction] to [spot] ([pathM] long). The
     * plan point [stop] is matched at [spot]: a leg to it goes along the road to the junction and down the path, a leg
     * from it back up. Numbers from the line: metres, way types and surfaces per span.
     */
    private inner class SideWayEngine(val stop: GeoPoint, pathM: Double) : RoutingEngine {
        val spot = south(junction, pathM)
        val calls = mutableListOf<List<GeoPoint>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            calls += waypoints
            val (p, q) = waypoints
            val line = ArrayList<GeoPoint>()
            fun along(from: GeoPoint, to: GeoPoint) {
                val step = if (to.lon >= from.lon) 0.0015 else -0.0015
                var v = Math.round(from.lon / 0.0015) * 0.0015 + step
                line += from.copy(way = roadWay)
                while ((step > 0 && v < to.lon - 1e-9) || (step < 0 && v > to.lon + 1e-9)) { line += road(v).copy(way = roadWay); v += step }
            }
            when {
                q == stop -> { along(p, junction); line += junction.copy(way = pathWay); line += spot.copy(way = pathWay) }
                p == stop -> { line += spot.copy(way = pathWay); along(junction, q); line += q.copy(way = roadWay) }
                else -> { along(p, q); line += q.copy(way = roadWay) }
            }
            val d = Geo.length(line)
            fun shares(key: (WayAttrs) -> String) = (1 until line.size).groupBy { key(line[it - 1].way!!) }
                .map { (k, v) -> Share(k, v.sumOf { Geo.distance(line[it - 1], line[it]) }) }.sortedByDescending { it.meters }
            val matched = waypoints.map { if (it == stop) spot else it }
            return RouteResult(line, d, 0.0, 0.0, d / 4.0, shares { it.wayType }, shares { it.surface }, matched = matched)
        }
    }

    private fun roadOnly() = Geo.distance(a, c)

    @Test fun aTapBesideTheRoadSnappedOntoASideWayIsTrimmedAtTheJoin() {
        // tapped 35 m beyond the end of a 40 m path: the user meant the road, not the path (as the via correction did)
        val tap = south(junction, 75.0)
        val e = SideWayEngine(tap, 40.0)
        val r = Planner(e).plan(listOf(a, tap, c), Activity.BIKE_TOURING, 2)
        assertEquals(listOf(listOf(a, tap), listOf(tap, c)), e.calls)
        assertFalse("the spike is gone", r.points.any { Geo.distance(it, e.spot) < 1.0 })
        assertEquals(roadOnly(), r.distanceM, 2.0)
        assertEquals(listOf("road"), r.wayTypes.map { it.key })
        assertEquals(roadOnly(), r.wayTypes.sumOf { it.meters }, 2.0)
        assertTrue("the point lies on the line at the junction", Geo.distance(r.snapped[1]!!, junction) < 2.0)
        assertTrue(r.skipped.isEmpty())
        theTurnWhereASideWayWasCutIsTheOneTheRiderMeets()
    }

    /**
     * Meran (Pixel 7, 2026-12-27): the real lines of BRouter round a plan point beside the street. The card and the cue said
     * right at a left turn: the hint of the way back out of the side way (113°) stayed at the junction.
     */
    private fun theTurnWhereASideWayWasCutIsTheOneTheRiderMeets() {
        val fork = GeoPoint(46.674641, 11.151694)
        val side = listOf(46.674655 to 11.151654, 46.674677 to 11.151592, 46.674813 to 11.151215, 46.674927 to 11.150952, 46.675274 to 11.150315)
            .map { GeoPoint(it.first, it.second) }
        val come = listOf(46.673756 to 11.152743, 46.673820 to 11.152700, 46.673874 to 11.152653, 46.673925 to 11.152596, 46.674593 to 11.151784,
            46.674623 to 11.151744).map { GeoPoint(it.first, it.second) }
        val on = listOf(46.674606 to 11.151634, 46.674127 to 11.150812, 46.674054 to 11.150682).map { GeoPoint(it.first, it.second) }
        val tap = GeoPoint(46.674559, 11.149577)
        fun plan(back: JunctionCue?, angle: Float, others: List<JunctionShape.Branch>, onward: List<GeoPoint> = on): PlannedRoute {
            val hint = fork.copy(turn = back, turnAngle = if (back == null) 0f else angle, shape = JunctionShape(angle, 6, 6, others))
            val engine = object : RoutingEngine {
                override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                    val line = if (waypoints.last() == tap) come + fork + side else side.reversed() + hint + onward
                    return RouteResult(line, Geo.length(line), 0.0, 0.0, 60.0, matched = listOf(line.first(), line.last()))
                }
            }
            return Planner(engine).plan(listOf(come.first(), tap, onward.last()), Activity.BIKE_TOURING, 2)
        }
        val ways = listOf(JunctionShape.Branch(0.7f, 6), JunctionShape.Branch(-65.4f, 6))
        val left = plan(JunctionCue.SHARP_RIGHT, 112.9f, ways).points
        assertFalse("the side way is gone", left.any { it == side.last() })
        val met = left.single { it == fork }
        assertEquals(JunctionCue.LEFT, met.turn)
        assertEquals(listOf(com.onpath.app.routing.TurnKind.LEFT), com.onpath.app.navigation.ScreenTurns.of(left, hike = false).map { it.kind })
        val cues = com.onpath.app.navigation.JunctionCues.bike()
        assertEquals(listOf(JunctionCue.LEFT), (0..Geo.length(left).toInt() step 2).mapNotNull { m -> cues.update(left, 1, m.toDouble(), true, 5.5) })
        // the ways as one meets them: the side way straight ahead, the street to the right; the way one came on is none
        assertEquals(2, met.shape!!.others.size)
        assertTrue("${met.shape}", met.shape!!.others.any { kotlin.math.abs(it.angle) < 20 } && met.shape!!.others.any { it.angle in 85f..125f })
        // the street goes straight on past the side way: the way back had a turn there, the rider has none
        val straight = plan(JunctionCue.LEFT, -90f, emptyList(), listOf(GeoPoint(46.674900, 11.151300))).points.single { it == fork }
        assertEquals(null, straight.turn)
        // no hint on the way back (straight over the street): the rider turns there
        assertEquals(JunctionCue.LEFT, plan(null, 0f, ways).points.single { it == fork }.turn)
        // a track that bends a little to the right where a path (the side way) leaves farther right: "slightly right" would name the path
        val track = listOf(46.671034 to 11.201223, 46.670954 to 11.201125, 46.670789 to 11.200972, 46.670757 to 11.200929, 46.670752 to 11.200837,
            46.670768 to 11.200703).map { GeoPoint(it.first, it.second) }
        fun bend(path: Float) = SpurCue.at(track.take(2) + track[2].copy(turn = JunctionCue.RIGHT, turnAngle = path,
            shape = JunctionShape(path, 4, 4, listOf(JunctionShape.Branch(10f, 4)))), track.drop(2))!!.turn
        assertEquals(null, bend(62f))
        assertEquals("the other way leaves to the left", JunctionCue.SLIGHT_RIGHT, bend(-62f))
    }

    @Test fun aStopOnTheSideWayIsVisited() {
        val e = SideWayEngine(south(junction, 40.0), 40.0)
        val r = Planner(e).plan(listOf(a, e.spot, c), Activity.BIKE_TOURING, 2)
        assertTrue("the line goes to the stop", r.points.any { Geo.distance(it, e.spot) < 1.0 })
        assertEquals(roadOnly() + 80.0, r.distanceM, 2.0)
        assertEquals(setOf("road", "path"), r.wayTypes.map { it.key }.toSet())
        assertTrue(r.skipped.isEmpty())
    }

    @Test fun aPinnedPointIsNeverTrimmed() {
        val tap = south(junction, 75.0)
        val e = SideWayEngine(tap, 40.0)
        val r = Planner(e).plan(listOf(a, tap, c), Activity.BIKE_TOURING, 2, pinned = setOf(1))
        assertTrue(r.points.any { Geo.distance(it, e.spot) < 1.0 })
        assertEquals(roadOnly() + 80.0, r.distanceM, 2.0)
    }

    @Test fun aSideWayLongerThanTheViaCorrectionStays() {
        val tap = south(junction, 480.0) // 30+ m beyond the end of a 450 m path: bikes cut at most 400 m
        val e = SideWayEngine(tap, 450.0)
        val r = Planner(e).plan(listOf(a, tap, c), Activity.BIKE_TOURING, 2)
        assertTrue(r.points.any { Geo.distance(it, e.spot) < 1.0 })
    }

    @Test fun onFootOnlyShortSpikesAreTrimmed() {
        // 60 m: cut for a bike (≤ 400 m), kept on foot (≤ 50 m – a hiker's point on a spur is usually a goal)
        val tap = south(junction, 100.0)
        val bike = SideWayEngine(tap, 60.0)
        assertFalse(Planner(bike).plan(listOf(a, tap, c), Activity.BIKE_TOURING, 2).points.any { Geo.distance(it, bike.spot) < 1.0 })
        val hike = SideWayEngine(tap, 60.0)
        assertTrue(Planner(hike).plan(listOf(a, tap, c), Activity.HIKE, 2).points.any { Geo.distance(it, hike.spot) < 1.0 })
        val shortHike = SideWayEngine(south(junction, 75.0), 40.0)
        assertFalse(Planner(shortHike).plan(listOf(a, south(junction, 75.0), c), Activity.HIKE, 2).points
            .any { Geo.distance(it, shortHike.spot) < 1.0 })
    }

    @Test fun legsThatOnlyMeetAreNotTouched() {
        val b = road(7.406)
        val e = SideWayEngine(GeoPoint(0.0, 0.0), 40.0)
        val r = Planner(e).plan(listOf(a, b, c), Activity.BIKE_TOURING, 2)
        assertEquals(roadOnly(), r.distanceM, 2.0)
        assertEquals(b, r.snapped[1])
        assertEquals(2, r.legs.size)
    }
}
