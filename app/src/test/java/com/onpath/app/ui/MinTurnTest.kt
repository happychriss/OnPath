package com.onpath.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ⟳ ring of the browser row turns at least one full turn after a tap, even when the pass ends sooner. */
class MinTurnTest {
    @Test fun aPassFasterThanOneTurnStillShowsOneTurn() {
        val t = MinTurn()
        assertFalse("idle", t.shows(busy = false, nowMs = 0))
        assertTrue(t.shows(busy = true, nowMs = 1_000))
        assertTrue("the pass ended after 50 ms: still turning", t.shows(busy = false, nowMs = 1_050))
        assertEquals(550L, t.leftMs(1_050))
        assertTrue(t.shows(busy = false, nowMs = 1_599))
        assertFalse("one turn done", t.shows(busy = false, nowMs = 1_600))
        assertEquals(0L, t.leftMs(1_600))
    }

    @Test fun aLongPassTurnsAsLongAsItRunsAndStopsWithIt() {
        val t = MinTurn()
        assertTrue(t.shows(busy = true, nowMs = 0))
        assertTrue(t.shows(busy = true, nowMs = 2_000))
        assertFalse(t.shows(busy = false, nowMs = 2_001))
    }

    @Test fun theNextTapStartsItsOwnTurn() {
        val t = MinTurn()
        t.shows(true, 0); t.shows(false, 700)
        assertTrue(t.shows(true, 5_000))
        assertTrue(t.shows(false, 5_010))
        assertFalse(t.shows(false, 5_600))
    }
}
