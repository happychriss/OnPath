package com.onpath.app.suggest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * „möglichst eben“ (owner 2026-12-20): relative to the way – at most flat_m_per_km on average – and no stretch of
 * flat_window_m steeper than flat_grade, up or down (one steep ramp hides in an average).
 */
class SuggestFlatTest {
    private val S by lazy { SuggestSettings.parse(java.io.File("../tools/suggest-poc/settings.json").readText()) }

    /** Heights every 50 m along a way. */
    private fun way(vararg ele: Double) = DoubleArray(ele.size) { it * 50.0 } to ele

    @Test fun theSteepestStretchIsMeasuredOverTheWindow() {
        val (at, ele) = way(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(0.0, Generate.steepestGrade(at, ele, 200.0), 1e-9)
        // 20 m up over 200 m = 10 %
        val (at2, ele2) = way(0.0, 0.0, 5.0, 10.0, 15.0, 20.0, 20.0, 20.0)
        assertEquals(0.10, Generate.steepestGrade(at2, ele2, 200.0), 1e-9)
        // down counts as much as up
        val (at3, ele3) = way(20.0, 15.0, 10.0, 5.0, 0.0, 0.0)
        assertEquals(0.10, Generate.steepestGrade(at3, ele3, 200.0), 1e-9)
    }

    @Test fun aSingleJumpInTheHeightsIsSpreadOverTheWindow() {
        // one 6 m step between two points 50 m apart (coarse height data) is 3 % over 200 m, not 12 %
        val (at, ele) = way(0.0, 0.0, 0.0, 6.0, 6.0, 6.0, 6.0, 6.0)
        assertEquals(0.03, Generate.steepestGrade(at, ele, 200.0), 1e-9)
    }

    @Test fun unknownHeightsAndShortWaysCountNothing() {
        val (at, ele) = way(0.0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0.0)
        assertEquals(0.0, Generate.steepestGrade(at, ele, 200.0), 1e-9)
        val (at2, ele2) = way(0.0, 30.0)
        assertEquals("shorter than the window: the whole way", 0.6, Generate.steepestGrade(at2, ele2, 200.0), 1e-9)
    }

    @Test fun aFlatWishLimitsAverageAndSteepestStretch() {
        val w = Wish.of(S, 6.9, 51.1, "hike", 2, km = doubleArrayOf(6.0, 10.0), flat = true)
        val ch = Character(w, S)
        val perKm = S["form"]["flat_m_per_km"].d
        assertEquals(SuggestGeo.pyRound(10.0 * perKm, -1), ch.upCap, 0.0)
        assertEquals(S["form"]["flat_grade"].d, ch.gradeCap, 0.0)
        val ok = Candidate(IntArray(0), IntArray(0), 8_000.0, 40.0, 2.0, 0.0, 0.0, 0).also { it.steepest = 0.03 }
        val ramp = Candidate(IntArray(0), IntArray(0), 8_000.0, 40.0, 2.0, 0.0, 0.0, 0).also { it.steepest = 0.09 }
        val hilly = Candidate(IntArray(0), IntArray(0), 8_000.0, 250.0, 2.0, 0.0, 0.0, 0).also { it.steepest = 0.03 }
        assertTrue(ch.fits(ok))
        assertFalse("one steep ramp", ch.fits(ramp))
        assertFalse("too much ascent for the length", ch.fits(hilly))
    }

    @Test fun otherWishesKeepAbsoluteMetresAndNoGradeLimit() {
        // owner 2026-12-20: „die anderen Höhenmeter-Angaben sind … absolut richtig“
        val ch = Character(Wish.of(S, 6.9, 51.1, "hike", 2, km = doubleArrayOf(6.0, 10.0), ascent = arrayOf(300.0, 500.0)), S)
        assertEquals(500.0, ch.upCap, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, ch.gradeCap, 0.0)
        val steep = Candidate(IntArray(0), IntArray(0), 8_000.0, 400.0, 2.0, 0.0, 0.0, 0).also { it.steepest = 0.2 }
        assertTrue(ch.fits(steep))
    }

    @Test fun aFlatWishRanksTheFlatterHigher() {
        val ch = Character(Wish.of(S, 6.9, 51.1, "hike", 2, km = doubleArrayOf(6.0, 10.0), flat = true), S)
        assertTrue(Score.heightPart(ch, 10.0) > Score.heightPart(ch, 80.0))
        val any = Character(Wish.of(S, 6.9, 51.1, "hike", 2, km = doubleArrayOf(6.0, 10.0), anyUp = true), S)
        assertEquals("egal: every ascent equally fine", Score.heightPart(any, 10.0), Score.heightPart(any, 80.0), 0.0)
    }
}
