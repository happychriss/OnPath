package com.onpath.app.routing

import com.onpath.app.routing.TrackReasons.Reason
import com.onpath.app.suggest.NetReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The reason a deviation from a GPX track gets (Chriss 2026-12-27) – from the tags as BRouter hands them out, places 5 m apart. */
class TrackReasonsTest {
    private fun way(tags: String, cost: Float = 1f, against: Float = cost) = NetReader.Under(tags, cost, against, 2.0)
    private fun on(vararg w: NetReader.Under, barrier: String? = null) = NetReader.Place(w.toList(), true, barrier)
    private val nothing = NetReader.Place(emptyList(), false, null)
    private val path = way("highway=cycleway surface=compacted bicycle=designated")

    @Test fun aShortBridgeBeingBuiltIsNamedOnALongStretchOfGoodPath() {
        val bridge = way("highway=construction bridge=yes bicycle=designated construction=cycleway")
        assertEquals(Reason.CONSTRUCTION, TrackReasons.pick(List(300) { on(path) } + List(4) { on(bridge) } + List(300) { on(path) }, bike = true))
    }

    @Test fun aPathGoneFromTheMapIsNoWayAndAnInexactTrackIsNot() {
        assertEquals(Reason.NO_WAY, TrackReasons.pick(List(20) { on(path) } + List(200) { nothing } + List(20) { on(path) }, bike = true))
        assertNull(TrackReasons.pick(List(20) { on(path) } + List(6) { nothing } + List(20) { on(path) }, bike = true)) // 30 m beside the way
    }

    @Test fun debrisOnThePathThatEndsThereMeansBlocked() {
        assertEquals(Reason.BLOCKED, TrackReasons.pick(listOf(on(path, barrier = "barrier=debris")) + List(60) { nothing }, bike = true))
    }

    @Test fun whatIsNotAllowedDependsOnTheActivity() {
        val noBike = way("highway=track surface=asphalt bicycle=no", 5.25f)
        assertEquals(Reason.FORBIDDEN, TrackReasons.pick(List(30) { on(noBike) }, bike = true))
        assertNull(TrackReasons.pick(List(30) { on(noBike) }, bike = false))
        assertEquals(Reason.PRIVATE, TrackReasons.pick(List(30) { on(way("highway=unclassified access=private", 10_000f)) }, bike = true))
        assertNull(TrackReasons.reason("highway=service access=private bicycle=yes", 1.3f, 1.3f, true))
        assertEquals(Reason.HARD, TrackReasons.reason("highway=path sac_scale=demanding_mountain_hiking", 10_000f, 10_000f, true))
    }

    @Test fun aOneWayStreetCountsOnlyAgainstItsDirection() {
        val street = "highway=residential oneway=yes"
        assertEquals(Reason.ONEWAY, TrackReasons.pick(List(40) { on(way(street, 101f, 1.1f)) }, bike = true))
        assertNull(TrackReasons.pick(List(40) { on(way(street, 1.1f, 101f)) }, bike = true))
    }

    @Test fun aWayThatMayBeTakenOrMissingDataGivesNoReason() {
        assertNull(TrackReasons.pick(List(40) { on(way("highway=residential access=private", 10_000f), path) }, bike = true))
        assertNull(TrackReasons.pick(List(40) { null }, bike = true)) // no routing data is not „no way“
    }
}
