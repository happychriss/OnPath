package com.onpath.app.domain.tour

import com.onpath.app.domain.tour.BatteryWarnings.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The battery that will not last to the destination (Chriss 2026-12-30, R-10): warned from the start of a tour, at most twice.
 * Akku sparen (Chriss 2026-11-28 10:38, „A und die Frage“; item 2026-11-28-battery-critical): the use per hour from the
 * battery's 1 % steps, the level at the goal from the time still to go; asked when the goal is reached with
 * less than 10 % – measured only after 30 min and a drop of 3 %, never while charging.
 */
class BatteryEstimateTest {
    private val min = 60_000L

    private fun BatteryWarnings.step(level: Int?, toGoMin: Int?, use: Double? = null, saving: Boolean = false, arrived: Boolean = false, charging: Boolean = false) =
        update(level, charging, use, toGoMin?.let { it * 60.0 }, saving, arrived)
    private fun BatteryWarnings.at(level: Int?, toGoMin: Int?, use: Double? = null, saving: Boolean = false, arrived: Boolean = false) =
        step(level, toGoMin, use, saving, arrived).opened

    /** A tour from 0 ms: the level [start], then one step down every [everyMin] minutes, [steps] times. */
    private fun walk(start: Int, everyMin: Long, steps: Int, firstAfterMin: Long = everyMin): BatteryEstimate {
        val e = BatteryEstimate()
        e.level(0L, start, charging = false)
        for (i in 0 until steps) e.level((firstAfterMin + i * everyMin) * min, start - 1 - i, charging = false)
        return e
    }

    @Test fun usePerHourComesFromTheStepsNotFromTheStart() {
        // 1 % every 6 min = 10 %/h; the first step after 2 min (the start sat just above a step) must not count
        val e = walk(60, everyMin = 6, steps = 6, firstAfterMin = 2)
        assertEquals(10.0, e.usePerHour()!!, 0.01)
    }

    /** Before it is measured: Chriss' tour – a nearly empty battery, a quarter of an hour to go, four minutes on the way. */
    @Test fun beforeThirtyMinutesOrThreePercentAnAssumedUseWarnsOnlyALowBattery() {
        assertNull("3 % but only 18 min", walk(60, everyMin = 6, steps = 3).usePerHour())
        val slow = walk(60, everyMin = 20, steps = 2) // 40 min, 2 % only
        assertNull("40 min but only 2 %", slow.usePerHour())
        assertTrue(walk(60, everyMin = 10, steps = 3).usePerHour() != null) // 30 min, 3 %

        assertEquals("a short tour warns at its start", Stage.LOW, BatteryWarnings().at(8, 15))
        assertEquals("13 % minus 3.75 %", Stage.FORECAST, BatteryWarnings().at(13, 15))
        assertNull("14 % minus 3.75 % is enough", BatteryWarnings().at(14, 15))
        assertEquals("low is said also while the time to go is not known", Stage.LOW, BatteryWarnings().at(10, null))
        assertNull("a full battery on a long day", BatteryWarnings().at(100, 10 * 60))
        assertNull("above 30 % only the measured use counts", BatteryWarnings().at(31, 5 * 60))
        assertEquals(Stage.FORECAST, BatteryWarnings().at(30, 90))
        assertNull("the measured use replaces the assumed one", BatteryWarnings().at(25, 90, use = 5.0))
    }

    @Test fun asksWhenTheGoalIsReachedWithLessThanTenPercentAtMostTwicePerTour() {
        val e = walk(40, everyMin = 6, steps = 6) // 34 %, 10 %/h
        fun asks(toGoS: Double?) = BatteryEstimate.belowAtGoal(e.level, e.usePerHour(), toGoS)
        assertTrue("9 % at the goal", asks(2.5 * 3600))
        assertFalse("14 % at the goal: enough", asks(2.0 * 3600))
        assertFalse("no time to go known", asks(null))

        // the whole tour: ahead, answered, once more at 10 %, answered, never again
        val w = BatteryWarnings()
        assertEquals(Stage.FORECAST, w.at(28, 120))
        assertNull("opens once", w.at(27, 118))
        assertNull(w.at(27, 10)); assertEquals("stays until answered", Stage.FORECAST, w.open)
        w.answer(); assertNull(w.open)
        for (l in 26 downTo 11) assertNull("$l %", w.at(l, 90))
        assertEquals(Stage.LOW, w.at(10, 60))
        w.answer()
        for (l in 9 downTo 1) assertNull("$l %", w.at(l, 30))
        // not answered: the open question becomes the low one
        val open = BatteryWarnings().apply { at(20, 120) }
        assertEquals(Stage.LOW, open.at(10, 60)); assertEquals(Stage.LOW, open.open)
        // a restart mid-tour does not ask again (R-07)
        assertNull(BatteryWarnings(BatteryWarnings.State(Stage.FORECAST)).at(20, 120))
        assertEquals(Stage.LOW, BatteryWarnings(BatteryWarnings.State(Stage.FORECAST)).at(10, 60))
        assertNull(BatteryWarnings(BatteryWarnings.State(Stage.LOW)).at(8, 60))
    }

    @Test fun chargingSavingAndArrivalEndTheQuestion() {
        val e = walk(40, everyMin = 6, steps = 6)
        e.level(40 * min, 34, charging = true)
        assertNull("charging: no estimate", e.usePerHour()); assertNull(e.level)
        e.level(41 * min, 35, charging = false)
        assertNull("after charging the count starts again", e.usePerHour())

        assertEquals("charging does not warn", BatteryWarnings.Step(), BatteryWarnings().step(null, 60, charging = true))
        assertNull("at the destination", BatteryWarnings().at(5, 0, arrived = true))
        assertNull("the user saves already: not said ahead", BatteryWarnings().at(25, 120, saving = true))
        assertEquals("10 % is said in any case", BatteryWarnings.Step(Stage.LOW), BatteryWarnings().step(10, 60, saving = true))

        // it saves by itself with the warning (Chriss 2026-12-30: „warnen und automatisch GPS runter“)
        val w = BatteryWarnings()
        assertEquals(BatteryWarnings.Step(Stage.FORECAST, save = true), w.step(25, 120))
        assertEquals("on once, the box stays", BatteryWarnings.Step(), w.step(25, 120, saving = true)); assertEquals(Stage.FORECAST, w.open)
        assertEquals("charging takes it back and ends the warning", BatteryWarnings.Step(save = false), w.step(null, 120, saving = true, charging = true)); assertNull(w.open)
        assertEquals(BatteryWarnings.Step(), w.step(null, 120, charging = true))
        assertEquals("unplugged, still tight: on again, nothing said", BatteryWarnings.Step(save = true), w.step(26, 120))
        // switched off by hand, twice does no harm: it stays off on this tour, the low warning is still said – also after a restart
        w.switched(false); val once = w.state; w.switched(false); assertEquals(once, w.state)
        assertEquals(BatteryWarnings.Step(), w.step(20, 120))
        val restarted = BatteryWarnings(BatteryWarnings.State.decode(w.state.encode(7), 7))
        assertEquals(BatteryWarnings.Step(Stage.LOW), restarted.step(10, 60))
        assertEquals("another tour starts fresh", BatteryWarnings.State(), BatteryWarnings.State.decode(w.state.encode(7), 8))
        // charged up well: nothing comes back; switched on by hand: charging leaves it alone
        val full = BatteryWarnings().apply { step(25, 120); step(null, 120, saving = true, charging = true) }
        assertEquals(BatteryWarnings.Step(), full.step(90, 120))
        val own = BatteryWarnings().apply { step(25, 120); switched(true) }
        assertEquals(BatteryWarnings.Step(), own.step(null, 120, saving = true, charging = true))
    }

    @Test fun aLevelGoingUpWithoutChargingStartsOverToo() {
        val e = walk(40, everyMin = 6, steps = 6)
        e.level(40 * min, 36, charging = false) // a jump up (calibration, a power bank the phone did not report)
        assertNull(e.usePerHour())
    }

    @Test fun theUseIsTheRateBetweenTheFirstAndTheLastStep() {
        val e = BatteryEstimate()
        e.level(0, 80, false)
        e.level(5 * min, 79, false)   // first step
        e.level(20 * min, 78, false)
        e.level(50 * min, 77, false)  // last step: 2 % in 45 min after the first step …
        e.level(55 * min, 77, false)  // … a reading without a step changes nothing
        // 30 min since the start and 3 % since the start: 2 % / 0.75 h
        assertEquals(2.0 / 0.75, e.usePerHour()!!, 0.01)
    }
}
