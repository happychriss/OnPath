package com.onpath.app.routing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalGateTest {
    private val dest = GeoPoint(46.67, 11.20)
    private fun at(lon: Double) = GeoPoint(46.67, lon) // 0.001° ≈ 76 m

    @Test fun roundTripDoesNotArriveAtTheStart() {
        val g = ArrivalGate()
        assertFalse(g.onFix(at(11.2001), dest, remainingAlongM = 5.0, accuracyM = 8.0)) // standing at the start = end
        assertFalse(g.onFix(at(11.2003), dest, remainingAlongM = 5.0, accuracyM = 8.0))
    }

    @Test fun asksOnceAfterHavingBeenAway() {
        val g = ArrivalGate()
        assertFalse(g.onFix(at(11.21), dest, remainingAlongM = 3000.0, accuracyM = 8.0)) // 760 m away
        assertFalse("near, not there: 23 m", g.onFix(at(11.2003), dest, remainingAlongM = 20.0, accuracyM = 8.0))
        assertTrue(g.onFix(at(11.2001), dest, remainingAlongM = 10.0, accuracyM = 8.0))
        assertFalse(g.onFix(at(11.2001), dest, remainingAlongM = 8.0, accuracyM = 8.0)) // not again while here
        assertFalse("nor by the clock", g.tick(10 * ArrivalGate.WAIT_MS))
    }

    @Test fun asksAgainAfterLeavingAndReturning() {
        val g = ArrivalGate()
        g.onFix(at(11.21), dest, 3000.0, 8.0)
        assertTrue(g.onFix(at(11.2001), dest, 10.0, 8.0))
        assertFalse(g.onFix(at(11.21), dest, 3000.0, 8.0)) // declined, walked on
        assertTrue(g.onFix(at(11.2001), dest, 10.0, 8.0))
    }

    @Test fun poorFixesNeverTrigger() {
        val g = ArrivalGate()
        g.onFix(at(11.21), dest, 3000.0, 8.0)
        assertFalse(g.onFix(at(11.2001), dest, 10.0, accuracyM = 120.0))
        assertFalse("and start no wait", g.tick(ArrivalGate.WAIT_MS))
        assertTrue(g.onFix(at(11.2001), dest, 10.0, accuracyM = 12.0))
    }

    @Test fun tooMuchRouteLeftIsNotArrival() {
        val g = ArrivalGate()
        g.onFix(at(11.21), dest, 3000.0, 8.0)
        assertFalse(g.onFix(at(11.2003), dest, remainingAlongM = 400.0, accuracyM = 8.0)) // path passes the hut
    }

    /** Owner 2026-11-01: never by being near the goal alone. */
    @Test fun notWhilePointsAreOpenOrTheProgressIsNotAtTheEnd() {
        val g = ArrivalGate()
        g.onFix(at(11.21), dest, 3000.0, 8.0)
        assertFalse("tour 62: 54 m and a turn left", g.onFix(at(11.2003), dest, remainingAlongM = 54.0, accuracyM = 8.0))
        assertFalse("a point in the loop not reached", g.onFix(at(11.2003), dest, remainingAlongM = 20.0, accuracyM = 8.0, openStops = 1))
        assertFalse("no progress known", g.onFix(at(11.2003), dest, remainingAlongM = null, accuracyM = 8.0))
        assertFalse("49 m before the goal (owner 2026-12-30)", g.onFix(at(11.2 + 49 / 76_000.0), dest, remainingAlongM = 49.0, accuracyM = 8.0))
        // the line's last turn 2 m before its end: told first, "there" only once it is done
        assertFalse("the last turn still ahead", g.onFix(at(11.2001), dest, remainingAlongM = 10.0, accuracyM = 8.0, lastTurnToEndM = 2.0))
        assertTrue(g.onFix(at(11.20007), dest, remainingAlongM = 6.0, accuracyM = 8.0, lastTurnToEndM = 2.0))
    }

    @Test fun resetForgetsEverything() {
        val g = ArrivalGate()
        g.onFix(at(11.21), dest, 3000.0, 8.0)
        g.reset()
        assertFalse(g.onFix(at(11.2001), dest, 10.0, 8.0))
    }

    /**
     * Field S10 2026-11-07 20:37 (0.17.3, bike, ▶ Sim): the plan edited ~75 m before the goal gave a new followed line;
     * the gate started over and forgot that the rider had been away – and as he never got 150 m from the goal again,
     * no "Arrived", no "Ziel erreicht", no end sheet. A new line keeps "been away"; it is asked again for it.
     */
    @Test fun aNewLineCloseToTheGoalStillArrives() {
        val g = ArrivalGate()
        assertFalse(g.onFix(at(11.21), dest, remainingAlongM = 3000.0, accuracyM = 5.0)) // riding, 760 m away
        assertFalse(g.onFix(at(11.2026), dest, remainingAlongM = 200.0, accuracyM = 5.0)) // 200 m to go
        g.newLine() // the plan edited 75 m before the goal: position → the points ahead
        assertFalse(g.onFix(at(11.2010), dest, remainingAlongM = 75.0, accuracyM = 5.0))
        assertFalse(g.onFix(at(11.2004), dest, remainingAlongM = 30.0, accuracyM = 5.0))
        assertTrue("arrives on the new line", g.onFix(at(11.2001), dest, remainingAlongM = 10.0, accuracyM = 5.0))
        assertTrue(g.away)
    }

    /** A new line after an arrival asks again for it (its own goal); never before the rider was away at all. */
    @Test fun aNewLineAsksAgainButNeverBeforeHavingBeenAway() {
        val g = ArrivalGate()
        assertFalse(g.onFix(at(11.2001), dest, 10.0, 5.0))
        g.newLine()
        assertFalse("the tour began here (a round trip, a stale fix)", g.onFix(at(11.2001), dest, 10.0, 5.0))
        g.onFix(at(11.21), dest, 3000.0, 5.0)
        assertTrue(g.onFix(at(11.2001), dest, 10.0, 5.0))
        g.newLine()
        assertTrue("the new line's own question", g.onFix(at(11.2001), dest, 10.0, 5.0))
    }

    /**
     * Fixes stopping 20–40 m before the goal (GPS gone in the hut, the phone put away): the clock asks after
     * [ArrivalGate.WAIT_MS]. The same with fixes going on there (a terrace beside the way); a pause or Plan starts the wait over.
     */
    @Test fun fixesStoppingShortOfTheGoalArriveOnTheLastOne() {
        for (m in listOf(40.0, 30.0, 20.0)) {
            val g = ArrivalGate()
            g.onFix(at(11.21), dest, 3000.0, 5.0)
            assertFalse(g.onFix(at(11.2000 + 90 / 76_000.0), dest, remainingAlongM = 90.0, accuracyM = 5.0))
            val there = at(11.2000 + m / 76_000.0)
            assertFalse("$m m before the goal", g.onFix(there, dest, remainingAlongM = m, accuracyM = 5.0, nowMs = 100_000))
            assertFalse(g.tick(100_000 + ArrivalGate.WAIT_MS - 1_000))
            assertTrue("$m m before the goal, no fix any more", g.tick(100_000 + ArrivalGate.WAIT_MS))
            assertFalse("once", g.tick(100_000 + 2 * ArrivalGate.WAIT_MS))
            g.newLine()
            assertFalse(g.onFix(there, dest, m, 5.0, nowMs = 300_000))
            assertFalse(g.onFix(there, dest, m, 5.0, nowMs = 330_000))
            assertTrue("$m m before the goal, fixes going on", g.onFix(there, dest, m, 5.0, nowMs = 300_000 + ArrivalGate.WAIT_MS))
            g.newLine()
            g.onFix(there, dest, m, 5.0, nowMs = 500_000)
            g.hold()
            assertFalse("nothing at once after a pause", g.tick(900_000) || g.onFix(there, dest, m, 5.0, nowMs = 900_000))
            assertTrue(g.tick(900_000 + ArrivalGate.WAIT_MS))
        }
    }

    /** A service restart during the tour: "been away" comes back from the trip file. */
    @Test fun beenAwayIsRestoredAfterARestart() {
        val g = ArrivalGate()
        g.restoreAway(true)
        assertTrue(g.onFix(at(11.2001), dest, 10.0, 5.0))
        val h = ArrivalGate()
        h.restoreAway(false)
        assertFalse(h.onFix(at(11.2001), dest, 10.0, 5.0))
    }
}
