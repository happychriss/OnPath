package com.onpath.app.ui.progress

import org.junit.Assert.assertEquals
import org.junit.Test

/** The three faces of waiting ([WaitForm], Chriss 2026-11-29): nothing, the loop, the box – one rule, one place for the limits. */
class WaitFormTest {
    @Test fun theLimitsAreHisNumbers() {
        assertEquals(400L, WaitForm.LOOP_MS)
        assertEquals(5_000L, WaitForm.BOX_MS)
    }

    /** A map the user asked for: up to 1.5 s nothing (a quick map never flashes a box), then the box – no pill before it (Chriss 2026-12-11). */
    @Test fun aMapTheUserAskedForOpensTheBoxAfterOneAndAHalfSecondsWithoutThePill() {
        for (ms in listOf(0L, WaitForm.LOOP_MS, 1_000L, 1_499L)) assertEquals("$ms: the user waits, nothing shows", WaitForm.NOTHING, WaitForm.of(ms, map = true))
        for (ms in listOf(1_500L, 2_000L, WaitForm.BOX_MS - 1, WaitForm.BOX_MS, 60_000L)) assertEquals("$ms", WaitForm.BOX, WaitForm.of(ms, map = true))
        assertEquals("also over a menu", WaitForm.BOX, WaitForm.of(2_000, menu = true, map = true))
        assertEquals("a question goes first", WaitForm.NOTHING, WaitForm.of(2_000, question = true, map = true))
        assertEquals("nobody waits", WaitForm.NOTHING, WaitForm.of(2_000, background = true, map = true))
        assertEquals("a pause is no later: its box after 1 s", WaitForm.BOX, WaitForm.of(WaitForm.PAUSE_MS, paused = true, map = true))
        assertEquals(WaitForm.NOTHING, WaitForm.of(WaitForm.PAUSE_MS - 1, paused = true, map = true))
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

    @Test fun aPauseOpensTheBoxAfterASecond() {
        assertEquals(1_000L, WaitForm.PAUSE_MS)
        assertEquals("the loop first", WaitForm.LOOP, WaitForm.of(999, paused = true))
        assertEquals("offline, Wi-Fi only, the server: said after a second", WaitForm.BOX, WaitForm.of(1_000, paused = true))
        assertEquals("not beside a question", WaitForm.NOTHING, WaitForm.of(2_000, paused = true, question = true))
        assertEquals("not for background work", WaitForm.NOTHING, WaitForm.of(2_000, paused = true, background = true))
    }

    // ---- where the pill stands: a map of 1080 px, y 300..1300, pill 480 × 120

    private fun top(dot: Pair<Float, Float>?, from: Int = 300, to: Int = 1300) = WaitPillPlace.topPx(from, to, 1080, 480, 120, dot, 40)

    @Test fun thePillStandsInTheMiddleOfTheVisibleMap() {
        assertEquals(740, top(null))
        assertEquals("a dot far away moves nothing", 740, top(200f to 320f))
    }

    @Test fun thePillNeverCoversTheOwnPosition() {
        assertEquals("above the dot in the middle, clear of it", 800 - 40 - 120, top(540f to 800f))
        assertEquals("no room above: below the dot", 340 + 40, top(540f to 340f, from = 300, to = 400))
    }
}
