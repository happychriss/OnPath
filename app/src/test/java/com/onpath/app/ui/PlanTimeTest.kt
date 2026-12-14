package com.onpath.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The plan sheet's time at a large font (captain 2026-12-13: „4 h 35 min“ was cut): the short form, never cut. */
class PlanTimeTest {
    @Test fun theLongFormWhereItFits() = assertEquals("4 h 35 min", PlanTime.pick(4 * 3600 + 35 * 60.0, 130f, 130f))
    @Test fun theShortFormWhereItDoesNot() = assertEquals("4:35 h", PlanTime.pick(4 * 3600 + 35 * 60.0, 131f, 130f))
    @Test fun underAnHourBothAreTheSame() = assertEquals("25 min", PlanTime.pick(25 * 60.0, 200f, 130f))
    /** The short form says the same rounded time as the long one. */
    @Test fun bothRoundAlike() {
        val s = 4 * 3600 + 33 * 60 + 50.0
        val long = PlanTime.pick(s, 1f, 130f); val short = PlanTime.pick(s, 200f, 130f)
        assertEquals(long.filter { it.isDigit() }, short.filter { it.isDigit() })
    }
}
