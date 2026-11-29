package com.onpath.app.ui.progress

import org.junit.Assert.assertEquals
import org.junit.Test

/** The three faces of waiting ([WaitForm], Chriss 2026-11-29): nothing, the loop, the box – one rule, one place for the limits. */
class WaitFormTest {
    @Test fun theLimitsAreHisNumbers() {
        assertEquals(400L, WaitForm.LOOP_MS)
        assertEquals(5_000L, WaitForm.BOX_MS)
    }

    @Test fun almostAtOnceShowsNothing() {
        assertEquals(WaitForm.NOTHING, WaitForm.of(0))
        assertEquals(WaitForm.NOTHING, WaitForm.of(399))
    }

    @Test fun aFewSecondsShowTheLoop() {
        assertEquals(WaitForm.LOOP, WaitForm.of(400))
        assertEquals(WaitForm.LOOP, WaitForm.of(3_007)) // the slowest Undo on his Pixel 8
        assertEquals(WaitForm.LOOP, WaitForm.of(4_999))
    }

    @Test fun longerShowsTheBox() {
        assertEquals(WaitForm.BOX, WaitForm.of(5_000))
        assertEquals(WaitForm.BOX, WaitForm.of(64_394))
    }

    @Test fun noLoopOverAMenuTheBoxStillComes() {
        assertEquals(WaitForm.NOTHING, WaitForm.of(2_000, menu = true))
        assertEquals(WaitForm.BOX, WaitForm.of(6_000, menu = true))
    }

    @Test fun nothingBesideAnOpenBoxOrQuestion() {
        assertEquals(WaitForm.NOTHING, WaitForm.of(2_000, question = true))
        assertEquals(WaitForm.NOTHING, WaitForm.of(6_000, question = true))
    }

    @Test fun onlyTheSurroundingsLoadIsNoWaiting() {
        assertEquals(WaitForm.NOTHING, WaitForm.of(2_000, background = true))
        assertEquals(WaitForm.NOTHING, WaitForm.of(60_000, background = true))
    }
}
