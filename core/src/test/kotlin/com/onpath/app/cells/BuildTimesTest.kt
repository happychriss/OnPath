package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The server's first estimate against the real build time (captain 2026-12-04: 525 s said, 390 s taken). */
class BuildTimesTest {
    private val c = CellId(552, 354)

    @Test fun firstEstimateAndRealTimeOnceTheBuildEnds() {
        val b = BuildTimes()
        assertNull(b.seen(c, CellState.Queued(2, null), 0))
        assertNull(b.seen(c, CellState.Queued(1, 525), 10_000)) // the first estimate the server gave
        assertNull(b.seen(c, CellState.Building("base", 0.5, 200), 200_000))
        assertEquals("build $c: first estimate 525 s, took 390 s", b.seen(c, CellState.Downloading(0, 1), 390_000))
        assertNull("said once", b.seen(c, CellState.Ready("v1"), 400_000))
    }

    @Test fun noEstimateAndAFailedBuild() {
        val b = BuildTimes()
        b.seen(c, CellState.Building("base", 0.1, null), 0)
        assertEquals("build $c: first estimate none, took 60 s", b.seen(c, CellState.Installing, 60_000))
        b.seen(c, CellState.Queued(1, 100), 0)
        assertNull("a failed build: no line", b.seen(c, CellState.Failed("x"), 5_000))
    }
}
