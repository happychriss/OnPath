package com.onpath.app.navigation

import com.onpath.app.recording.TourRun
import com.onpath.app.routing.ArrivalGate
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner field ride 2026-11-07 (bike, tour 217, events + GPS points from the Pixel): "Jetzt abbiegen" came too late, a due
 * turn must never be swallowed, and the arrival should say where the goal is. The "now" is timed by when its turn word is
 * *heard* – the fix's age, one fix a second, the speech engine's start and the word before it counted
 * (`docs/design/voice-guidance.md`).
 */
class VoiceNowTest {
    private val north = 0.0000089932 // degrees of latitude per metre

    /** A straight line north, a point every 10 m, junctions at the given metres. */
    private fun line(lengthM: Int, junctions: Map<Int, JunctionCue> = emptyMap()): List<GeoPoint> =
        (0..lengthM step 10).map { m -> GeoPoint(46.0 + m * north, 11.0, turn = junctions[m]) }

    private fun at(m: Double, eastM: Double = 0.0) = GeoPoint(46.0 + m * north, 11.0 + eastM / (111_320.0 * Math.cos(Math.toRadians(46.0))))

    /**
     * Ride at [speed] for real: one fix a second, [fixAgeMs] old when it comes; returns, per "now" sentence, the seconds
     * before the turn at which its turn word is heard ([speechMs] start + "Gleich").
     */
    private fun heardBefore(l: List<GeoPoint>, speed: Double, fixAgeMs: Long, speechMs: Long): List<Pair<Double, Double>> {
        val g = VoiceGuide()
        val out = ArrayList<Pair<Double, Double>>()
        var t = 0.0
        val end = (l.size - 1) * 10.0
        while (speed * (t - fixAgeMs / 1000.0) < end) {
            val fix = (speed * (t - fixAgeMs / 1000.0)).coerceAtLeast(0.0)
            val p = g.update(VoiceGuide.Input((t * 1000).toLong(), l, 1, fix, onRoute = true, speedMps = speed, bike = true,
                fixAgeMs = fixAgeMs, speechStartMs = speechMs))
            if (p is Phrase.Junction && p.inM == 0.0) {
                val heardAt = t + speechMs / 1000.0 + VoiceGuide.NOW_WORD_S
                out += p.atM!! to (p.atM!! / speed - heardAt)
            }
            t += 1.0
        }
        return out
    }

    /**
     * Tour 217 (15 km/h): "Gleich …" was triggered 5.1–6.2 s and heard ~4–5 s before the turn – meant 8 s, but measured
     * from a fix ~1 s old with one fix a second and the speech start not counted. Now the turn word is heard ~6 s before
     * at every speed, also with a slow fix and a slow voice (the first sentence after a pause: 0.9 s on the Pixel).
     */
    @Test fun theNowIsHeardAboutSixSecondsBeforeTheTurn_theDelaysCounted() {
        val l = line(3000, mapOf(700 to JunctionCue.LEFT, 1500 to JunctionCue.RIGHT, 2400 to JunctionCue.LEFT))
        for (kmh in listOf(12.0, 15.0, 20.0, 25.0, 30.0)) for ((age, speech) in listOf(0L to 200L, 1000L to 900L, 1500L to 1500L)) {
            val heard = heardBefore(l, kmh / 3.6, age, speech)
            assertEquals("$kmh km/h age $age speech $speech: $heard", 3, heard.size)
            // (slow, the minimum distance rules: 30 m at 12 km/h are 9 s)
            val most = maxOf(8.5, VoiceGuide.BIKE_NOW_MIN_M / (kmh / 3.6) + 1.5)
            for ((m, s) in heard) assertTrue("$kmh km/h age $age speech $speech: the turn at $m heard ${"%.1f".format(s)} s before",
                s in 5.0..most)
        }
    }

    /** Slow (pushing, 7 km/h): at least [VoiceGuide.BIKE_NOW_MIN_M] before – one can still picture "Gleich". */
    @Test fun slowTheNowKeepsItsMinimumDistance() {
        val l = line(1500, mapOf(700 to JunctionCue.LEFT))
        val heard = heardBefore(l, 2.0, 1000, 600)
        assertEquals(1, heard.size)
        assertTrue("$heard", heard[0].second * 2.0 >= VoiceGuide.BIKE_NOW_MIN_M - 0.5)
    }

    /** What the service does on each fix: the arrival check, then – not arrived – the voice's step. */
    private class Way(val l: List<GeoPoint>, val bike: Boolean, val speed: Double, goal: GeoPoint) {
        val run = TourRun().apply { arrivalGate.restoreAway(true) }
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 600.0, onRoute = true, speedMps = speed, bike = bike, headingDeg = 0.0,
            stops = listOf(NavStop(l.first(), 0.0), NavStop(goal, 700.0, "Olive")))
        val said = ArrayList<Pair<Double, Phrase>>()
        var arrivedAt: Double? = null
        init { g.update(base) }

        fun fix(m: Double, t: Long, here: GeoPoint) {
            val i = base.copy(nowMs = t, alongM = m, here = here)
            if (arrivedAt == null && run.arrivesAt(here, NavState(l, 1, null, null, null, 0.0, shownAlongM = m), !bike, 5.0, 0, t)) arrive(i)
            if (arrivedAt == null) g.update(i)?.let { said += m to it }
        }
        fun arrive(i: VoiceGuide.Input) { arrivedAt = i.alongM; g.arrive(i)?.let { said += i.alongM!! to it } }
    }
    private fun Phrase.arrival() = this == Phrase.Arrived || this is Phrase.ArrivedSide

    /**
     * Tour 217, 12:32:29 (bike): "Ziel erreicht." 31 m before the goal and 9 s before the line's last right turn, which was
     * never said. Owner 2026-12-30 (on foot): 49 m before it, the last left never said. The arrival comes within 15 m, on
     * foot and on the bike, and the turn before it is said first – also one right at the goal.
     */
    @Test fun arrivedOnlyThere_theLastTurnIsSaidFirst() {
        for ((bike, speed) in listOf(true to 4.1, false to 1.3)) for (turnM in listOf(660, 690)) for (endM in listOf(700.0, 692.0)) {
            val l = line(700, mapOf(turnM to JunctionCue.RIGHT)).filter { (it.lat - 46.0) / north < endM - 0.5 } + at(endM)
            val w = Way(l, bike, speed, at(endM, 8.0))
            var m = 600.0; var t = 30_000L
            while (m < endM && w.arrivedAt == null) { m += speed; t += 1000; w.fix(minOf(m, endM), t, at(minOf(m, endM))) }
            val what = "bike $bike, turn at $turnM of $endM: ${w.said}"
            val turn = w.said.indexOfFirst { (_, p) -> p is Phrase.Junction && p.turn == Turn.RIGHT && (!bike || p.inM == 0.0) }
            val arrived = w.said.indexOfFirst { (_, p) -> p.arrival() }
            assertTrue(what, turn >= 0 && arrived > turn)
            assertTrue(what, endM - w.said[arrived].first <= 15.0)
        }
    }

    /**
     * Field S10 2026-11-07: fixes stopping 20–40 m before the goal (a GPS gap, the phone put away) must not keep the
     * arrival back: the service's clock asks after [ArrivalGate.WAIT_MS], and the sentence comes with it, from the last position.
     */
    @Test fun onTheBikeArrivedComesWithoutAnotherFix() {
        for (lastM in listOf(660.0, 670.0, 680.0)) { // 40, 30, 20 m before the goal
            val w = Way(line(700), bike = true, speed = 5.0, goal = at(700.0, 10.0))
            w.fix(lastM, 30_000, at(lastM))
            assertNull("$lastM: waits – not there yet", w.arrivedAt)
            assertTrue(!w.run.arrivalGate.tick(31_000))
            assertTrue("$lastM: asked without a fix", w.run.arrivalGate.tick(30_000 + ArrivalGate.WAIT_MS))
            w.arrive(w.base.copy(nowMs = 30_000 + ArrivalGate.WAIT_MS, alongM = lastM, here = at(lastM)))
            assertTrue("$lastM: said at once: ${w.said}", w.said.last().second.arrival())
        }
    }

    /** Fixes going on but never "there" (a goal in a yard): after the wait, not before – standing at a red light is no arrival. */
    @Test fun onTheBikeTheClockSaysTheArrivalAfterTheWaitAlsoWithFixes() {
        val w = Way(line(700), bike = true, speed = 4.0, goal = at(700.0))
        for (s in 0L until ArrivalGate.WAIT_MS / 1000) w.fix(660.0, 30_000 + s * 1000, at(660.0))
        assertNull(w.arrivedAt)
        w.fix(660.0, 30_000 + ArrivalGate.WAIT_MS, at(660.0))
        assertEquals(Phrase.Arrived, w.said.last().second)
    }

    /** The end of a demo ride (▶ Sim): it stands exactly at the line's end and goes on sending that fix – said there. */
    @Test fun aDemoRideEndingAtTheLineEndSaysTheArrival() {
        val w = Way(line(700), bike = true, speed = 6.0, goal = at(700.0))
        w.fix(655.0, 30_000, at(655.0))
        assertNull(w.arrivedAt)
        w.fix(700.0, 37_000, at(700.0))
        assertEquals(Phrase.Arrived, w.said.last().second)
    }

    /** "Ziel erreicht." once, on foot and on the bike: nothing more for 5 minutes. */
    @Test fun arrivedIsSaidOnce() {
        for (bike in listOf(true, false)) VoiceGuide().run {
            val base = VoiceGuide.Input(0, line(700), 1, 600.0, onRoute = true, speedMps = 1.3, bike = bike)
            update(base)
            assertEquals(Phrase.Arrived, arrive(base.copy(nowMs = 30_000, alongM = 690.0)))
            assertNull(update(base.copy(nowMs = 31_000, alongM = 694.0)))
            assertNull(arrive(base.copy(nowMs = 32_000, alongM = 695.0)))
        }
    }

    /** Owner 2026-11-07: "Das Ziel ist rechts von dir" – from the heading ridden, only when moving; straight on: plain. */
    @Test fun arrivedSaysWhereTheGoalIs() {
        val l = line(700)
        fun arrivedWith(goal: GeoPoint, heading: Double?): Phrase? {
            val g = VoiceGuide()
            val stops = listOf(NavStop(l.first(), 0.0), NavStop(goal, 700.0))
            val base = VoiceGuide.Input(0, l, 1, 600.0, onRoute = true, speedMps = 4.0, bike = true, stops = stops)
            g.update(base)
            return g.arrive(base.copy(nowMs = 30_000, alongM = 690.0, here = at(690.0), headingDeg = heading))
        }
        assertEquals(Phrase.ArrivedSide(GoalSide.RIGHT), arrivedWith(at(690.0, 12.0), 0.0))
        assertEquals(Phrase.ArrivedSide(GoalSide.HALF_LEFT), arrivedWith(at(700.0, -8.0), 0.0))
        assertEquals(Phrase.Arrived, arrivedWith(at(702.0, 1.0), 0.0))
        assertEquals("standing: no heading, no side", Phrase.Arrived, arrivedWith(at(690.0, 12.0), null))
        assertEquals("riding the other way: behind", Phrase.ArrivedSide(GoalSide.BEHIND), arrivedWith(at(702.0), 180.0))
    }

    /** "Ziel in 50 Metern, schräg rechts." after the last turn, once – only when the goal lies off to a side. */
    @Test fun theGoalAheadOffToASideIsSaidOnce() {
        val l = line(1000, mapOf(300 to JunctionCue.LEFT))
        for ((east, expect) in listOf(40.0 to GoalSide.HALF_RIGHT, 0.0 to null)) {
            val stops = listOf(NavStop(l.first(), 0.0), NavStop(at(1000.0, east), 1000.0))
            val g = VoiceGuide()
            val said = ArrayList<Pair<Int, Phrase>>()
            for (m in 0..990 step 5) {
                g.update(VoiceGuide.Input(m * 200L, l, 1, m.toDouble(), onRoute = true, speedMps = 5.0, bike = true, stops = stops,
                    here = at(m.toDouble()), headingDeg = 0.0))?.let { said += m to it }
            }
            val goal = said.filter { it.second is Phrase.GoalAhead }
            if (expect == null) assertTrue("straight on: no approach sentence – $said", goal.isEmpty())
            else {
                assertEquals("$said", 1, goal.size)
                val p = goal[0].second as Phrase.GoalAhead
                assertEquals(expect, p.side)
                assertTrue("said ~12 s ahead (${goal[0].first} m)", 1000 - goal[0].first in 40..70)
            }
        }
    }
}
