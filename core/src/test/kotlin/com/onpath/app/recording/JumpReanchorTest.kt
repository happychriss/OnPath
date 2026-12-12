package com.onpath.app.recording

import com.onpath.app.data.Geo
import com.onpath.app.rides.Recorded
import com.onpath.app.rides.TraceBuilder
import com.onpath.app.rides.record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One wrong far position taken as the last point (the first fix of a tour, or the first after a GPS gap – nothing to
 * compare it with), then the real ones (captain 2026-12-12, found with the suite's test GPS on 2026-12-11: 18 272 km
 * off, 0 m recorded for the whole tour). Every real fix was faster than 35 m/s from the wrong point and dropped: 50 km
 * off = 24 minutes without a track, navigation or arrival. Now [JumpRun] starts a new piece once the dropped ones agree.
 */
class JumpReanchorTest {
    private fun far(r: Recorded, b: TraceBuilder) = r.points.count { Geo.distance(it.lat, it.lon, b.lat, b.lon) > 20_000 }

    @Test fun aWrongFirstFixCostsSecondsNotTheTour() {
        val b = TraceBuilder()
        b.fix(offsetM = 50_000.0, offsetDeg = 40.0)
        b.walk(10.0)
        val r = record(b.fixes)
        val walk = r.segments.last()
        assertTrue("the walk is recorded, not only its last part: ${walk.size} points", walk.size > 150)
        assertTrue("from its first seconds on", walk.first().timeMs!! - b.fixes.first().t <= 10_000)
        assertEquals("the wrong point, then the walk", 2, r.segments.size)
        assertEquals("no distance over the jump", 750.0, r.distanceM, 60.0)
        assertEquals(1, far(r, b))
    }

    @Test fun aWrongFixAfterALongGapCostsSecondsNotTheTour() {
        val b = TraceBuilder().walk(5.0)
        val before = record(b.fixes)
        b.t += 10 * 60_000L
        b.fix(offsetM = 50_000.0, offsetDeg = 200.0)
        b.walk(5.0)
        val r = record(b.fixes)
        assertEquals("before, the wrong point, after", 3, r.segments.size)
        assertEquals(before.points, r.segments.first())
        assertTrue("the second walk: ${r.segments.last().size} points", r.segments.last().size > 75)
        assertEquals("no distance over the jumps", 750.0, r.distanceM, 60.0)
    }

    /** What the jump rule is for stays: a few wrong fixes in a row never become points. */
    @Test fun aShortJumpStaysOut() {
        for (n in 1..JUMPS_OUT) {
            val b = TraceBuilder().walk(3.0)
            repeat(n) { b.t += 1000; b.fix(offsetM = 2_000.0, offsetDeg = 90.0) }
            b.walk(3.0)
            val r = record(b.fixes)
            assertEquals("$n wrong fixes: one piece", 1, r.segments.size)
            assertTrue("no point at the jump", r.points.zipWithNext().all { (p, q) -> Geo.distance(p.lat, p.lon, q.lat, q.lon) < 100 })
        }
    }

    /** Fixes that leap about do not agree with each other: none of them is the new place. */
    @Test fun scatteredJumpsNeverBecomeAPlace() {
        val b = TraceBuilder().walk(3.0)
        repeat(30) { i -> b.t += 1000; b.fix(offsetM = 3_000.0 + 400 * (i % 3), offsetDeg = i * 70.0) }
        b.walk(3.0)
        assertEquals(1, record(b.fixes).segments.size)
    }

    private companion object { const val JUMPS_OUT = 4 }
}
