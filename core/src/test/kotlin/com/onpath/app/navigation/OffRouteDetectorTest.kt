package com.onpath.app.navigation

import com.onpath.app.navigation.OffRouteDetector.State
import com.onpath.app.navigation.Trace.fix
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.walk
import com.onpath.app.routing.JunctionCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class OffRouteDetectorTest {

    private fun detector(l: List<com.onpath.app.routing.GeoPoint>) = OffRouteDetector(40.0).apply { setLine(NavLine(l)) }

    private fun run(d: OffRouteDetector, fixes: List<OffRouteDetector.Fix>) = fixes.map { d.onFix(it) }

    /** Route east 1 km, then north 1 km. */
    private val corner = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 1000.0)

    @Test fun onRouteNeverOff() {
        val d = detector(corner)
        val s = run(d, walk(0.0 to 3.0, 1000.0 to 3.0, 1003.0 to 1000.0))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertEquals(2000.0, d.progressM, 15.0)
        // an offset in the street (field 2026-12-30): north 160 m, left, 30 m on right again, north. The position lies beside
        // the street: the progress stays on it until the corner and does not leap onto the cross piece, which comes nearer.
        val jog = line(0.0 to 0.0, 0.0 to 160.0, -30.0 to 160.0, -30.0 to 300.0)
        for (off in listOf(8.0, 15.0, 20.0)) {
            val j = OffRouteDetector(25.0).apply { setLine(NavLine(jog)) }
            for (f in walk(-off to 0.0, -off to 158.0)) {
                val s = j.onFix(f)
                val y = (f.lat - Trace.pt(0.0, 0.0).lat) * 110_540.0
                if (y in 5.0..155.0) assertEquals("$off m beside, $y m on", y, s.progressM, 2.0)
            }
            // turning in: over the cross piece to the end
            run(j, walk(-off to 160.0, -off - 30.0 to 160.0, -off - 30.0 to 300.0, t0Ms = 200_000))
            assertEquals(State.ON_ROUTE, j.state); assertEquals(330.0, j.progressM, 3.0)
            // a real short cut straight over: the street behind the offset counts as soon as it is walked on
            val c = OffRouteDetector(25.0).apply { setLine(NavLine(jog)) }
            run(c, walk(-off to 0.0, -off to 185.0)); assertEquals("$off", 215.0, c.progressM, 3.0)
        }
        // on the parallel street all along: no left there is named any more
        val p = OffRouteDetector(25.0).apply { setLine(NavLine(jog)) }
        run(p, walk(-29.0 to 0.0, -29.0 to 165.0)); assertEquals(195.0, p.progressM, 3.0)
        // turns in a chain (sharp left, right, left, left within 25 m), 10 m beside: at the third corner the progress has kept
        // up, "left" is still said in time – held back on the way in, it would be a corner behind
        val chain = listOf(-60.0 to 4.0, 48.0 to -3.0, 44.0 to 5.0, 50.0 to 6.0, 55.0 to 11.0, 57.0 to 23.0, 54.0 to 100.0)
        val cues = listOf(null, JunctionCue.LEFT, JunctionCue.RIGHT, JunctionCue.LEFT, JunctionCue.LEFT, null, null)
        val chainLine = chain.mapIndexed { i, (x, y) -> Trace.pt(x, y).copy(turn = cues[i]) }
        val k = OffRouteDetector(25.0).apply { setLine(NavLine(chainLine)) }
        run(k, walk(*chain.take(4).map { (x, y) -> x - 10.0 to y }.toTypedArray()))
        assertEquals("chain of turns", 117.0, k.progressM, 4.0)
        // out to a stop beside the way and back, 10 m beside: the progress goes on to the end, it does not run back along the
        // way out (the line has the stop twice, where the legs meet)
        val stop = listOf(0.0 to 60.0, 0.0 to 0.0, -20.0 to 0.0, -40.0 to -20.0, -20.0 to 0.0, 0.0 to 0.0, 0.0 to 60.0)
        val b = OffRouteDetector(25.0).apply { setLine(NavLine((stop.take(4) + stop.drop(3)).map { (x, y) -> Trace.pt(x, y) })) }
        run(b, walk(*stop.map { (x, y) -> x + 10.0 to y + 2.0 }.toTypedArray()))
        assertEquals("back from a stop", 217.0, b.progressM, 4.0)
    }

    @Test fun missedTurnConfirmedAfterTimeAndDistance() {
        val d = detector(corner)
        val fixes = walk(0.0 to 0.0, 1000.0 to 0.0, 1300.0 to 0.0)
        val s = run(d, fixes)
        val i = s.indexOfFirst { it.confirmedNow }
        assertTrue("confirmed", i > 0)
        // the off distance (40 m + 8 m margin) is passed ~48 m after the corner, then 15 s more
        val x = (i - 1000 / 1.3) * 1.3
        assertTrue("confirmed at ~${x.toInt()} m past the turn", x in 60.0..100.0)
        assertEquals(State.OFF_ROUTE, d.state)
        // progress stays at the corner (where the user left the route)
        assertEquals(1000.0, d.progressM, 50.0)
        assertEquals(1, s.count { it.confirmedNow })
    }

    @Test fun shortcutRejoinsAhead() {
        // U-shaped route: east, north, west. The user cuts straight north across the U's opening… then meets the route.
        val u = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 600.0, 0.0 to 600.0)
        val d = detector(u)
        val s = run(d, walk(0.0 to 0.0, 300.0 to 0.0, 600.0 to 300.0, 600.0 to 600.0, 300.0 to 600.0))
        assertTrue(s.any { it.confirmedNow })
        assertTrue(s.any { it.rejoinedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertTrue("progress ${d.progressM} beyond the cut part", d.progressM > 1900)
    }

    @Test fun gpsJumpIsIgnored() {
        val d = detector(corner)
        val fixes = walk(0.0 to 2.0, 400.0 to 2.0).toMutableList()
        // one wild fix 90 m off in the middle, then normal again
        val k = 150
        fixes[k] = fix(195.0, 90.0, fixes[k].timeMs, acc = 25.0)
        val s = run(d, fixes)
        assertTrue(s.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
    }

    @Test fun tunnelGapNoAlarm() {
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 200.0 to 0.0))
        // leaves a little (GPS drifts in a canyon) then GPS lost
        run(d, (0 until 5).map { fix(205.0 + it, 70.0, 160_000L + it * 1000) })
        assertEquals(State.LEAVING, d.state)
        d.gpsLost()
        assertEquals(State.NO_GPS, d.state)
        // 60 s later back on the line further on
        val s = run(d, walk(300.0 to 0.0, 400.0 to 0.0, t0Ms = 230_000))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertEquals(400.0, d.progressM, 10.0)
    }

    @Test fun standingStillWithDriftNoAlarm() {
        // standing 45 m off the line with ±15 m drift for 5 minutes (photo break under trees)
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 300.0 to 0.0))
        val drift = (0 until 300).map { t ->
            val a = t * 0.7; val r = 15.0 * ((t * 37) % 10) / 10.0
            fix(300.0 + r * cos(a), 45.0 + r * sin(a), 300_000L + t * 1000, acc = 12.0)
        }
        val s = run(d, drift)
        assertTrue(s.none { it.confirmedNow })
    }

    @Test fun badAccuracyDriftNoAlarm() {
        // standing on the line, accuracy 25 m, drift up to 50 m away: margin + moving check keep quiet
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 300.0 to 0.0))
        val drift = (0 until 300).map { t -> fix(300.0 + 10 * sin(t * 0.3), 50.0 * ((t % 7) / 6.0), 300_000L + t * 1000, acc = 25.0) }
        assertTrue(run(d, drift).none { it.confirmedNow })
    }

    @Test fun walkingBackALittleStaysOnRoute() {
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 500.0))
        assertEquals(1500.0, d.progressM, 10.0)
        // back 150 m (looking for a lost cap): progress goes back with you, no warning
        val s = run(d, walk(1000.0 to 500.0, 1000.0 to 350.0, t0Ms = 2_000_000))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertEquals(1350.0, d.shownAlongM!!, 10.0)
    }

    @Test fun walkingBackMoreThan200mIsOffRoute() {
        // owner rule: ~200 m backwards = the normal off-route warning; the position stays known (time grows)
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 500.0))
        val s = run(d, walk(1000.0 to 500.0, 1000.0 to 0.0, 600.0 to 0.0, t0Ms = 2_000_000))
        assertEquals(1, s.count { it.confirmedNow })
        val at = s.indexOfFirst { it.confirmedNow }
        assertEquals(1300.0, s[at].progressM, 25.0)
        assertTrue(d.backward)
        assertEquals(600.0, d.shownAlongM!!, 15.0)
        assertEquals(1500.0, d.leftAtM, 15.0) // re-routing looks ahead of where the user turned
        // turning round again: back on the route after walking forwards a little
        val back = run(d, walk(600.0 to 0.0, 700.0 to 0.0, t0Ms = 3_000_000))
        assertTrue(back.any { it.rejoinedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertFalse(d.backward)
    }

    @Test fun earlyTurnOnOutAndBackJumpsToTheWayBack() {
        // out 1.5 km and back on a path 8 m beside it; the user turns after 600 m: the way back is the part running
        // their way – far ahead along the line, but no warning
        val ob = line(0.0 to 0.0, 1500.0 to 0.0, 1500.0 to 8.0, 0.0 to 8.0)
        val d = detector(ob)
        run(d, walk(0.0 to 0.0, 600.0 to 0.0))
        val s = run(d, walk(600.0 to 0.0, 600.0 to 8.0, 300.0 to 8.0, t0Ms = 1_000_000))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(1500.0 + 8 + 1200.0, d.progressM, 20.0)
    }

    @Test fun shortSpurDoesNotJumpToTheEnd() {
        // a round trip whose start and end share a 50 m spur (walked out and back): the end of the line is no shortcut
        val l = line(0.0 to 0.0, 50.0 to 0.0, 0.0 to 0.0, -500.0 to 0.0, -500.0 to 500.0, 0.0 to 500.0, 0.0 to 0.0, 50.0 to 0.0, 0.0 to 0.0)
        val d = detector(l)
        run(d, walk(0.0 to 0.0, 50.0 to 0.0, 0.0 to 0.0, -300.0 to 0.0))
        assertEquals(400.0, d.progressM, 20.0)
        assertEquals(State.ON_ROUTE, d.state)
    }

    @Test fun hairpinsAreNotWalkingBackwards() {
        // zig-zag path up a slope: legs 10 m apart, turning every 100 m
        val zz = line(0.0 to 0.0, 100.0 to 0.0, 100.0 to 10.0, 0.0 to 10.0, 0.0 to 20.0, 100.0 to 20.0, 100.0 to 30.0, 0.0 to 30.0, 0.0 to 40.0, 100.0 to 40.0)
        val d = detector(zz)
        val s = run(d, walk(0.0 to 0.0, 100.0 to 0.0, 100.0 to 10.0, 0.0 to 10.0, 0.0 to 20.0, 100.0 to 20.0, 100.0 to 30.0, 0.0 to 30.0, 0.0 to 40.0, 100.0 to 40.0))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(zz.let { NavLine(it).lengthM }, d.progressM, 15.0)
    }

    @Test fun midRouteStartTakesThePartRunningYourWay() {
        // started on the way back of an out-and-back: the first fix takes the earliest part, corrected once moving
        val ob = line(0.0 to 0.0, 1500.0 to 0.0, 1500.0 to 8.0, 0.0 to 8.0)
        val d = detector(ob)
        val s = run(d, walk(1000.0 to 8.0, 700.0 to 8.0))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(1508.0 + 800.0, d.progressM, 20.0)
    }

    @Test fun roundTripStartsAtTheStartNotTheEnd() {
        val loop = line(0.0 to 0.0, 800.0 to 0.0, 800.0 to 800.0, 0.0 to 800.0, 0.0 to 0.0)
        val d = detector(loop)
        run(d, walk(0.0 to 0.0, 20.0 to 0.0))
        assertEquals(20.0, d.progressM, 10.0)
        // … and at the end it is at the end (window follows the progress)
        run(d, walk(20.0 to 0.0, 800.0 to 0.0, 800.0 to 800.0, 0.0 to 800.0, 0.0 to 10.0, t0Ms = 100_000))
        assertEquals(3190.0, d.progressM, 15.0)
    }

    @Test fun outAndBackKeepsTheLegYouAreOn() {
        // out east 1.5 km and back on a path 8 m beside it
        val ob = line(0.0 to 0.0, 1500.0 to 0.0, 1500.0 to 8.0, 0.0 to 8.0)
        val d = detector(ob)
        run(d, walk(0.0 to 0.0, 1200.0 to 0.0))
        assertEquals(1200.0, d.progressM, 10.0)
        run(d, walk(1200.0 to 0.0, 1500.0 to 0.0, 1500.0 to 8.0, 1200.0 to 8.0, t0Ms = 1_000_000))
        assertEquals(1808.0, d.progressM, 15.0)
        assertEquals(State.ON_ROUTE, d.state)
    }

    @Test fun rejoinNeedsThreeFixesInARow() {
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 300.0 to 0.0, 300.0 to 200.0))
        assertEquals(State.OFF_ROUTE, d.state)
        // two fixes on the line, then away again: still off
        run(d, listOf(fix(320.0, 2.0, 900_000), fix(322.0, 2.0, 901_000), fix(330.0, 120.0, 902_000)))
        assertEquals(State.OFF_ROUTE, d.state)
        val s = run(d, listOf(fix(340.0, 2.0, 910_000), fix(342.0, 2.0, 911_000), fix(344.0, 2.0, 912_000)))
        assertTrue(s.last().rejoinedNow)
        assertEquals(State.ON_ROUTE, d.state)
    }

    @Test fun gpsLostKeepsConfirmedState() {
        val d = detector(corner)
        run(d, walk(0.0 to 0.0, 300.0 to 0.0, 300.0 to 200.0))
        assertEquals(State.OFF_ROUTE, d.state)
        d.gpsLost()
        assertEquals(State.OFF_ROUTE, d.state)
    }

    @Test fun forceCheckWhenStartingAwayFromTheRoute() {
        // been on the route this tour (restart, NavSession.reached): away from it = off route at once
        val d = OffRouteDetector(40.0).apply { setLine(NavLine(corner), reached = true) }
        assertTrue(d.forceCheck(fix(500.0, 300.0, 0)))
        assertEquals(State.OFF_ROUTE, d.state)
        val d2 = detector(corner)
        assertFalse(d2.forceCheck(fix(500.0, 10.0, 0)))
        assertEquals(500.0, d2.progressM, 10.0)
        assertTrue(d2.reached)
    }

    /** Owner 2026-10-31: never on the route yet – away from it is not "off route", and the progress stays at the start. */
    @Test fun neverReachedIsNeverOffRouteAndKeepsTheStart() {
        val d = detector(corner)
        assertFalse(d.forceCheck(fix(500.0, 300.0, 0)))
        assertEquals(State.NO_GPS, d.state)
        val s = run(d, (0 until 60).map { fix(1_000.0 + 30_000.0 + (if (it % 2 == 0) 0.0 else 40.0), 1_000.0, it * 1000L) })
        assertTrue(s.none { it.confirmedNow })
        assertFalse(d.reached)
        assertEquals(0.0, d.progressM, 0.0)
        assertEquals(0.0, d.leftAtM, 0.0)
        // first on the line in the middle: from there on as always
        run(d, walk(1_000.0 to 300.0, 1_000.0 to 500.0, t0Ms = 100_000))
        assertTrue(d.reached)
        assertEquals(1_500.0, d.progressM, 15.0)
    }

    /** Bug 02: a reached line, the user stands still 60 km away – LEAVING forever must not show progress on the line. */
    @Test fun bug02StandingStillFarFromAReachedLineIsNotOnIt() {
        val d = OffRouteDetector(40.0)
        d.setLine(NavLine(line(0.0 to 0.0, 2_700.0 to 0.0)), null, reached = true)
        (0 until 60).forEach { i -> d.onFix(fix(-60_000.0, 0.0, i * 1000L)) }
        assertTrue("state ${d.state}, shown ${d.shownAlongM}", d.shownAlongM == null)
    }

    /** Owner 2026-11-01: on foot off the route from 25 m (+ accuracy), the bike keeps the setting (40 m). */
    @Test fun onFootTheOffRouteDistanceIsSmaller() {
        assertEquals(25.0, OffRouteDetector.offRouteFor(40.0, hike = true), 0.0)
        assertEquals(20.0, OffRouteDetector.offRouteFor(20.0, hike = true), 0.0)
        assertEquals(40.0, OffRouteDetector.offRouteFor(40.0, hike = false), 0.0)
    }

    /**
     * Bike, replay of the Rosellen ride (owner 2026-11-01): the route turns north at the corner, the rider goes straight
     * on at 18 km/h. Direction + speed say "leaving" ~20 m past the corner – no more turns of the old route – and it is
     * confirmed within ~50 m, not after 40 m + margin and 15 s (~120 m).
     */
    @Test fun bikeRidingAwayIsLeavingAtOnce() {
        val d = OffRouteDetector(40.0).apply { headingRule = true; setLine(NavLine(corner)) }
        val s = run(d, walk(0.0 to 0.0, 1000.0 to 0.0, 1300.0 to 0.0, speed = 5.0))
        val leaving = s.indexOfFirst { it.distanceM != null && it.state == State.LEAVING }
        val past = (leaving - 1000 / 5.0) * 5.0
        assertTrue("leaving at ~${past.toInt()} m past the corner", past in 10.0..40.0)
        val i = s.indexOfFirst { it.confirmedNow }
        val x = (i - 1000 / 5.0) * 5.0
        assertTrue("confirmed at ~${x.toInt()} m past the corner", x in 25.0..70.0)
        // the rule off (on foot): as before, much later
        val f = OffRouteDetector(40.0).apply { setLine(NavLine(corner)) }
        val y = (run(f, walk(0.0 to 0.0, 1000.0 to 0.0, 1300.0 to 0.0, speed = 5.0)).indexOfFirst { it.confirmedNow } - 200) * 5.0
        assertTrue("without the rule at ~${y.toInt()} m", y > 100.0)
    }

    /** Bike on a cycleway 25 m beside the route, parallel: the distance does not grow – never leaving. */
    @Test fun bikeOnAParallelWayStaysOnTheRoute() {
        val d = OffRouteDetector(40.0).apply { headingRule = true; setLine(NavLine(corner)) }
        val s = run(d, walk(0.0 to 0.0, 100.0 to 25.0, 900.0 to 25.0, speed = 5.0))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
    }

    /**
     * Field bug (owner 2026-11-07, cycling: "Sie sind von der Route weg" was said, but nothing on the phone): the bike
     * takes a fork ~35° off the route onto a way 22–35 m beside it. Direction and speed confirm "off route" at ~20 m –
     * but "back on the route" was within half the off distance ((40 + accuracy) / 2 ≈ 22 m; 75 m setting: ~40 m), so
     * three fixes later the rider, still on the other way, counted as back: the question box lived 3 s, the voice had
     * spoken. Back on the route needs to be clearly nearer than where the leaving was told ([OffRouteDetector.EARLY_REJOIN_M]).
     */
    @Test fun bikeLeftByDirectionIsNotBackAtTheSameDistance() {
        for (setting in listOf(40.0, 75.0)) for (acc in listOf(5.0, 10.0)) for (off in listOf(22.0, 28.0, 35.0)) {
            val d = OffRouteDetector(setting).apply { headingRule = true; setLine(NavLine(corner)) }
            val s = run(d, walk(0.0 to 0.0, 300.0 to 0.0, 300.0 + off * 1.4 to -off, 900.0 to -off, speed = 6.0, acc = acc))
            val c = s.indexOfFirst { it.confirmedNow }
            if (c < 0) continue // not told by direction (a wide setting, a small offset): the plain rule, never confirmed here
            assertTrue("setting $setting, ±$acc, $off m: rejoined on the other way ${s.drop(c).firstOrNull { it.rejoinedNow }?.distanceM}",
                s.drop(c).none { it.rejoinedNow })
            assertEquals("setting $setting, ±$acc, $off m", State.OFF_ROUTE, d.state)
        }
        // the 40 m setting: told at 22 m – the case of the field
        val d = OffRouteDetector(40.0).apply { headingRule = true; setLine(NavLine(corner)) }
        assertTrue(run(d, walk(0.0 to 0.0, 300.0 to 0.0, 330.8 to -22.0, 900.0 to -22.0, speed = 6.0, acc = 5.0)).any { it.confirmedNow })
        // riding back onto the route: back on it as before
        val back = run(d, walk(900.0 to -22.0, 930.0 to 0.0, 1000.0 to 0.0, 1000.0 to 100.0, speed = 6.0, acc = 5.0, t0Ms = 1_000_000))
        assertTrue(back.any { it.rejoinedNow })
        assertEquals(State.ON_ROUTE, d.state)
    }

    /** Bike standing / pushing slowly away (below 9 km/h): the old rule. */
    @Test fun bikeSlowIsTheOldRule() {
        val d = OffRouteDetector(40.0).apply { headingRule = true; setLine(NavLine(corner)) }
        val s = run(d, walk(0.0 to 0.0, 1000.0 to 0.0, 1040.0 to 0.0, speed = 1.3))
        assertTrue(s.none { it.state == State.LEAVING })
    }

    /**
     * Field bug (owner 2026-11-06, Fragenregister donald-20261106-51): a round trip whose first and last 100 m are the
     * same street, ridden twice. At the end of the first lap the progress is on the way back to the start; riding out
     * again the old code took the second lap's way out for the first lap's way back walked *backwards* (the start lies
     * far behind the window) – "80 m Geradeaus", silence, then "off route". The second lap counts from the start.
     */
    private val stemLoop = line(0.0 to 0.0, 100.0 to 0.0, 600.0 to 0.0, 600.0 to 500.0, 100.0 to 500.0, 100.0 to 0.0, 0.0 to 0.0)

    @Test fun roundTripRiddenTwiceCountsTheSecondLapFromTheStart() {
        for (bike in listOf(false, true)) {
            val d = OffRouteDetector(40.0).apply { headingRule = bike; setLine(NavLine(stemLoop)) }
            val speed = if (bike) 5.0 else 1.3
            val lap1 = run(d, walk(0.0 to 0.0, 100.0 to 0.0, 600.0 to 0.0, 600.0 to 500.0, 100.0 to 500.0, 100.0 to 0.0, 0.0 to 0.0, speed = speed))
            assertTrue(lap1.none { it.confirmedNow })
            assertEquals(2200.0, d.progressM, 15.0)
            // the second lap: out along the same street again, on into the loop
            val lap2 = run(d, walk(0.0 to 0.0, 100.0 to 0.0, 400.0 to 0.0, speed = speed, t0Ms = 10_000_000))
            assertTrue("bike=$bike: no off-route warning on the second lap", lap2.none { it.confirmedNow })
            assertEquals("bike=$bike", State.ON_ROUTE, d.state)
            assertEquals("bike=$bike: progress of the second lap", 400.0, d.shownAlongM!!, 20.0)
            assertFalse(d.backward)
            // the second lap goes on as the first: to the end again
            run(d, walk(400.0 to 0.0, 600.0 to 0.0, 600.0 to 500.0, 100.0 to 500.0, 100.0 to 0.0, 0.0 to 0.0, speed = speed, t0Ms = 20_000_000))
            assertEquals("bike=$bike", 2200.0, d.progressM, 15.0)
        }
    }

    /** The same on a plain loop (no shared street): riding on past the start is the second lap, not "off route". */
    @Test fun plainLoopRiddenTwiceCountsTheSecondLapFromTheStart() {
        val loop = line(0.0 to 0.0, 800.0 to 0.0, 800.0 to 800.0, 0.0 to 800.0, 0.0 to 0.0)
        val d = detector(loop)
        run(d, walk(0.0 to 0.0, 800.0 to 0.0, 800.0 to 800.0, 0.0 to 800.0, 0.0 to 0.0))
        assertEquals(3200.0, d.progressM, 15.0)
        val lap2 = run(d, walk(0.0 to 0.0, 300.0 to 0.0, t0Ms = 10_000_000))
        assertTrue(lap2.none { it.confirmedNow })
        assertEquals(State.ON_ROUTE, d.state)
        assertEquals(300.0, d.shownAlongM!!, 20.0)
    }

    /** The end of the first lap: turning round on the shared street for a few metres (a lost glove) is no second lap. */
    @Test fun aFewStepsBackAtTheEndOfARoundTripAreNoSecondLap() {
        val d = detector(stemLoop)
        run(d, walk(0.0 to 0.0, 100.0 to 0.0, 600.0 to 0.0, 600.0 to 500.0, 100.0 to 500.0, 100.0 to 0.0, 50.0 to 0.0))
        assertEquals(2150.0, d.progressM, 15.0)
        run(d, walk(50.0 to 0.0, 80.0 to 0.0, 0.0 to 0.0, t0Ms = 10_000_000))
        assertEquals(State.ON_ROUTE, d.state)
        assertEquals(2200.0, d.progressM, 15.0)
    }

    /** On the first lap the way back along the shared street is the way back – never the start of the line. */
    @Test fun theFirstLapsWayBackStaysTheWayBack() {
        val d = detector(stemLoop)
        val s = run(d, walk(0.0 to 0.0, 100.0 to 0.0, 600.0 to 0.0, 600.0 to 500.0, 100.0 to 500.0, 100.0 to 0.0, 20.0 to 0.0))
        assertTrue(s.none { it.confirmedNow })
        assertEquals(2180.0, d.progressM, 15.0)
    }

    // --- C5 bug 2026-11-25: silent jump to a later leg on a loop whose legs run ~100 m apart ---
    /** Out 1 km east, 100 m north, 1 km back west (legs 100 m apart). */
    private val narrowLoop = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 100.0, 0.0 to 100.0)

    @Test fun loopLegsOnly100mApartCrossingOverIsNotASilentJump() {
        val d = detector(narrowLoop)
        run(d, walk(0.0 to 0.0, 500.0 to 0.0))
        // the rider cuts across to the return leg (a real short cut) and walks on there
        val s = run(d, walk(500.0 to 0.0, 500.0 to 100.0, 300.0 to 100.0, t0Ms = 1_000_000))
        assertTrue("the short cut is told (confirmed off route), not silent; progress ${d.progressM}", s.any { it.confirmedNow })
    }

    /** A fast ride with sparse fixes (23 m/s ≈ 82 km/h downhill, one fix every 7 s – under the 8 s that count as GPS lost) moves the
     *  progress 160 m per fix on a straight route: a continuation, never "another leg" (the skip check scales with time). */
    @Test fun aFastRideWithSparseFixesStaysOnRoute() {
        val d = detector(line(0.0 to 0.0, 3000.0 to 0.0))
        run(d, walk(0.0 to 0.0, 200.0 to 0.0, speed = 20.0))
        val fixes = (1..12).map { k -> fix(200.0 + k * 160.0, 0.0, tMs = 10_000L + k * 7_000L) }
        val s = run(d, fixes)
        assertTrue("never leaving on a straight fast ride: ${s.map { it.state }}", s.all { it.state == State.ON_ROUTE })
        assertTrue("progress follows the ride: ${d.progressM}", (d.progressM ?: 0.0) > 2_000.0)
    }
}
