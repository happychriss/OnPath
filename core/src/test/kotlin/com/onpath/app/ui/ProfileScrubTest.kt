package com.onpath.app.ui

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Planner
import com.onpath.app.routing.ProfileData
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The finger on the profile says "↑ … m" up to there (Pixel 7 check 2026-12-05, open point: it summed every up, unfiltered).
 * It counts the plan's climb – BRouter's 10 m filter ([Planner.ELE_FILTER_M]) along the whole line, as the head, the day
 * rows and the planner's marked stretch (WebPace.rangeStats) – so at the end of the line it says the route's own climb.
 */
class ProfileScrubTest {
    /** A 2 km climb of 200 m with ±3 m DEM noise every 20 m. */
    private val line = (0..100).map { k -> GeoPoint(46.6 + k * 0.00018, 11.1, 300.0 + 2.0 * k + if (k % 2 == 0) 3.0 else -3.0) }
    private val d = ProfileData.of(line)!!

    @Test fun atTheEndTheScrubSaysTheRoutesClimb() {
        assertEquals(Planner.climb(line).first, ProfileScrub.ascentTo(d, d.ele.lastIndex), 0.01)
    }

    @Test fun noiseDoesNotAddUp() {
        // the unfiltered sum would be ~500 m here (every zig-zag); the filtered climb is ~200 m
        val up = ProfileScrub.ascentTo(d, d.ele.lastIndex)
        assert(up in 180.0..210.0) { "climb $up" }
    }

    @Test fun halfWayIsTheClimbSoFarAndNeverGoesDown() {
        var last = 0.0
        for (i in d.ele.indices) { val u = ProfileScrub.ascentTo(d, i); assert(u >= last) { "at $i: $u < $last" }; last = u }
        assertEquals(0.0, ProfileScrub.ascentTo(d, 0), 0.0)
    }

    /** Heights missing at the start, in the middle, at the end (crash 2026-12-27): only known heights count, the way keeps its length. */
    @Test fun aPartWithoutHeights() {
        for (gap in listOf(0..29, 40..69, 71..100)) {
            val part = line.mapIndexed { k, p -> if (k in gap) p.copy(ele = null) else p }
            val g = ProfileData.of(part)!!
            assertEquals("$gap: the whole way", d.total, g.total, 1e-6)
            assertEquals("$gap: 71 points with a height", 71, g.dist.size)
            assertEquals("$gap", Planner.climb(part).first, ProfileScrub.ascentTo(g, g.ele.lastIndex), 0.01)
            // 2 m up every 20 m = 10 %, also at the gap's edges
            for (i in g.ele.indices) assert(ProfileScrub.gradeAt(g, i) in 0..20) { "$gap at $i: ${ProfileScrub.gradeAt(g, i)} %" }
        }
    }
}
