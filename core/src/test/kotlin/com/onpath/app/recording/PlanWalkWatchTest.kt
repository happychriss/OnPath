package com.onpath.app.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In Plan during a tour, walking on with the screen off (Chriss 2026-12-03 22:41–22:44, option a, „1 ist gut“): once 150 m
 * from where Plan was entered, one reminder „Du bist unterwegs – zurück zur Navigation?“ – never with the screen on, never
 * back by itself; entering Plan again or going back to Navigate starts a new anchor.
 */
class PlanWalkWatchTest {
    private val north = 0.0009 // ≈ 100 m of latitude

    @Test fun standingStillInPlanNeverReminds() {
        val w = PlanWalkWatch()
        repeat(100) { assertFalse(w.onFix(46.6 + (it % 3) * 0.00005, 11.1, 8.0, screenOff = true)) }
    }

    @Test fun walkingOnWithTheScreenOffRemindsOnce() {
        val w = PlanWalkWatch()
        val reminders = (0..10).count { w.onFix(46.6 + it * north / 2, 11.1, 8.0, screenOff = true) }
        assertEquals(1, reminders)
    }

    @Test fun withTheScreenOnNoReminderTheUserIsLookingAtTheApp() {
        val w = PlanWalkWatch()
        assertEquals(0, (0..10).count { w.onFix(46.6 + it * north / 2, 11.1, 8.0, screenOff = false) })
        // the screen goes off far from the anchor: now it reminds, once
        assertTrue(w.onFix(46.6 + 6 * north, 11.1, 8.0, screenOff = true))
        assertFalse(w.onFix(46.6 + 7 * north, 11.1, 8.0, screenOff = true))
    }

    @Test fun badFixesDoNotCountAndAnewAnchorAfterEnteringPlanAgain() {
        val w = PlanWalkWatch()
        w.onFix(46.6, 11.1, 8.0, screenOff = true)
        assertFalse("a jump with poor accuracy", w.onFix(46.6 + 5 * north, 11.1, 200.0, screenOff = true))
        assertTrue(w.onFix(46.6 + 2 * north, 11.1, 10.0, screenOff = true))
        w.reset() // back to Navigate, or Plan entered again
        assertFalse("new anchor", w.onFix(46.6 + 2 * north, 11.1, 10.0, screenOff = true))
        assertFalse(w.onFix(46.6 + 2.5 * north, 11.1, 10.0, screenOff = true))
        assertTrue(w.onFix(46.6 + 4 * north, 11.1, 10.0, screenOff = true))
    }
}
