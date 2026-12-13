package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The wish's one value with − / + (owner 2026-12-13, tester feedback point 3, variant A): „etwa 2 h“, „etwa 400 m“ – the
 * span the search uses around it is this one rule, for app and planner ([SuggestAbout]).
 */
class SuggestAboutTest {
    @Test fun timeSpanIsAQuarterEitherWayAtLeastAQuarterHour() {
        assertArrayEquals(doubleArrayOf(1.5, 2.5), SuggestAbout.hours(2.0), 1e-9)
        assertArrayEquals(doubleArrayOf(3.0, 5.0), SuggestAbout.hours(4.0), 1e-9)
        assertArrayEquals(doubleArrayOf(0.75, 1.25), SuggestAbout.hours(1.0), 1e-9)
        assertArrayEquals(doubleArrayOf(0.25, 0.75), SuggestAbout.hours(0.5), 1e-9)
        assertArrayEquals(doubleArrayOf(6.0, 10.0), SuggestAbout.hours(8.0), 1e-9)
    }

    @Test fun timeOutsideTheScaleIsKeptInside() {
        assertArrayEquals(SuggestAbout.hours(0.5), SuggestAbout.hours(0.0), 1e-9)
        assertArrayEquals(SuggestAbout.hours(8.0), SuggestAbout.hours(30.0), 1e-9)
    }

    @Test fun ascentSpanIsAQuarterEitherWayAtLeast50m() {
        assertArrayEquals(arrayOf<Double?>(300.0, 500.0), SuggestAbout.ascent(400.0))
        assertArrayEquals(arrayOf<Double?>(0.0, 100.0), SuggestAbout.ascent(50.0))
        assertArrayEquals(arrayOf<Double?>(100.0, 200.0), SuggestAbout.ascent(150.0))
        assertArrayEquals(arrayOf<Double?>(600.0, 1000.0), SuggestAbout.ascent(800.0))
        assertArrayEquals(arrayOf<Double?>(1130.0, 1880.0), SuggestAbout.ascent(1500.0)) // ±375, to whole 10 m
    }

    @Test fun ascentAtTheBottomIsEgal() {
        assertNull(SuggestAbout.ascent(0.0))
        assertNull(SuggestAbout.ascent(null))
        assertNull(SuggestAbout.ascent(-50.0))
    }

    @Test fun stepsMoveByTheirStepAndStopAtTheScale() {
        assertEquals(2.5, SuggestAbout.stepHours(2.0, +1), 1e-9)
        assertEquals(1.5, SuggestAbout.stepHours(2.0, -1), 1e-9)
        assertEquals(SuggestAbout.H_MIN, SuggestAbout.stepHours(SuggestAbout.H_MIN, -1), 1e-9)
        assertEquals(SuggestAbout.H_MAX, SuggestAbout.stepHours(SuggestAbout.H_MAX, +1), 1e-9)
        assertEquals(450.0, SuggestAbout.stepAscent(400.0, +1), 1e-9)
        assertEquals(0.0, SuggestAbout.stepAscent(50.0, -1), 1e-9) // „egal“
        assertEquals(0.0, SuggestAbout.stepAscent(0.0, -1), 1e-9)
        assertEquals(50.0, SuggestAbout.stepAscent(0.0, +1), 1e-9)
        assertEquals(SuggestAbout.UP_MAX, SuggestAbout.stepAscent(SuggestAbout.UP_MAX, +1), 1e-9)
    }

    @Test fun theAskCarriesTheSpanToTheMethod() {
        val a = SuggestAsk.about(51.168, 6.9395, Activity.HIKE, 2, hours = 2.0, ascent = 400.0, ziel = listOf("wasser"))
        assertArrayEquals(doubleArrayOf(1.5, 2.5), a.hours, 1e-9)
        assertArrayEquals(arrayOf<Double?>(300.0, 500.0), a.ascent)
        val settings = SuggestSettings.parse(java.io.File("../tools/suggest-poc/settings.json").readText())
        val w = a.wish(settings)
        assertArrayEquals(doubleArrayOf(1.5, 2.5), w.hours, 1e-9)
        assertEquals(500.0, w.ascentHi!!, 0.0)
        assertNull("„egal“: no ascent range", SuggestAsk.about(51.168, 6.9395, Activity.HIKE, 2, 2.0, 0.0).ascent)
    }

    @Test fun preSetFromTheActivity() {
        assertEquals(2.0, SuggestAbout.HOURS_START, 0.0)
        assertEquals(400.0, SuggestAbout.ascentStart(Activity.HIKE), 0.0)
        assertEquals(800.0, SuggestAbout.ascentStart(Activity.MTB), 0.0)
        assertEquals(800.0, SuggestAbout.ascentStart(Activity.EMTB), 0.0)
        assertEquals(600.0, SuggestAbout.ascentStart(Activity.BIKE_TREKKING), 0.0)
        assertEquals(600.0, SuggestAbout.ascentStart(Activity.EBIKE), 0.0)
    }
}
