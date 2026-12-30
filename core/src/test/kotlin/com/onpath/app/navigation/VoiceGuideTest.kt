package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import com.onpath.app.routing.JunctionShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/design/voice-guidance.md: few, clear sentences – when the voice speaks and what (owner 2026-10-31). */
class VoiceGuideTest {
    /** A straight line north, a point every 10 m, junctions at the given metres (a clear T-junction each). */
    private fun line(lengthM: Int, junctions: Map<Int, JunctionCue>, shape: JunctionShape? = null): List<GeoPoint> =
        (0..lengthM step 10).map { m -> GeoPoint(46.0 + m * 0.0000089932, 11.0, turn = junctions[m], shape = junctions[m]?.let { shape }) }

    /** Ride / walk the line in 5 m steps at [speed]; one fix per second of travel; returns (metre, phrase). */
    private fun ride(g: VoiceGuide, l: List<GeoPoint>, bike: Boolean, speed: Double, from: Int = 0, to: Int = (l.size - 1) * 10,
                     input: (Int, VoiceGuide.Input) -> VoiceGuide.Input = { _, i -> i }): List<Pair<Int, Phrase>> {
        var t = 0L
        return (from..to step 5).mapNotNull { m ->
            t += (5_000 / speed).toLong()
            val i = VoiceGuide.Input(t, l, 1, m.toDouble(), onRoute = true, speedMps = speed, bike = bike)
            g.update(input(m, i))?.let { m to it }
        }
    }

    private val startless: (List<Pair<Int, Phrase>>) -> List<Pair<Int, Phrase>> = { it.filter { p -> p.second !is Phrase.Start } }

    @Test fun startSentenceOnceWithDistanceTimeAndDestination() {
        val l = line(3000, emptyMap())
        val stops = listOf(NavStop(l.first(), 0.0, "Meran"), NavStop(l.last(), 3000.0, "Lana"))
        val said = ride(VoiceGuide(), l, bike = true, speed = 5.0) { _, i -> i.copy(stops = stops, toGoS = 900.0) }
        // the line's length comes from the geometry (3000 m ± a few mm) – the speech rounds it anyway
        val start = said.map { it.second }.single() as Phrase.Start
        assertEquals(3000.0, start.distanceM, 0.5)
        assertEquals(Phrase.Start(start.distanceM, 900.0, "Lana"), start)
    }

    /**
     * Bike in two stages (owner 2026-11-01, Rosellen replay; Organic Maps / OsmAnd): "In 150 Metern links." ~25 s ahead
     * (100…400 m), then "Gleich links." ~8 s ahead (35…150 m) – both by the speed ridden.
     */
    @Test fun bikeTwoStagesByTheSpeed() {
        val l = line(2000, mapOf(500 to JunctionCue.LEFT, 1500 to JunctionCue.RIGHT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0))
        assertEquals(4, said.size)
        // 25 s × 6 m/s = 150 m before, with the distance
        assertEquals(350, said[0].first)
        assertEquals(150.0, (said[0].second as Phrase.Junction).inM, 0.5)
        assertEquals(Turn.LEFT, (said[0].second as Phrase.Junction).turn)
        // the turn word heard 6 s × 6 m/s = 36 m before, + the speech start (0.5 s), "Gleich" (0.4 s) and half a fix
        // interval (0.5 s) ridden meanwhile = 44 m: said at 460 m, no number ("Gleich links.")
        assertEquals(460, said[1].first)
        assertEquals(0.0, (said[1].second as Phrase.Junction).inM, 0.0)
        // faster: earlier
        val fast = startless(ride(VoiceGuide(), l, bike = true, speed = 12.0))
        assertEquals(listOf(200, 415), fast.take(2).map { it.first })
        val veryFast = startless(ride(VoiceGuide(), l, bike = true, speed = 20.0))
        // (the early one waits for the 10 s after the start sentence: 200 m at 72 km/h; the voice plans with at most
        // 14 m/s – a GPS speed spike is no reason to say a turn far too early)
        assertEquals(listOf(200, 400), veryFast.take(2).map { it.first })
    }

    /** A junction that comes into view too late for the early sentence gets only "Gleich …". */
    @Test fun bikeAJunctionRightAfterAnotherGetsOnlyTheSecondStage() {
        val l = line(2000, mapOf(500 to JunctionCue.LEFT, 590 to JunctionCue.RIGHT))
        val j = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)).map { it.second as Phrase.Junction }
        // the right 90 m on: named with the left ("Gleich links, danach rechts.") and its own "now" once the left is
        // ridden (owner 2026-11-07, never swallowed) – no early sentence for it
        assertEquals(listOf(Turn.LEFT, Turn.LEFT, Turn.RIGHT), j.map { it.turn })
        assertEquals(Turn.RIGHT, j[1].then)
        assertEquals(0.0, j[2].inM, 0.0)
    }

    /**
     * Owner 2026-11-06 (demo ride Düsseldorf → Grimlinghausen): bear right, 70 m later left, 60 m later right. "Gleich rechts
     * halten, danach links" – and then "In 100 Metern rechts" while the left was still 55 m ahead: it sounded as if the
     * left was skipped. A turn is announced only once the one before it is ridden.
     */
    @Test fun aTurnIsAnnouncedOnlyAfterThePreviousOneIsRidden() {
        val l = line(3200, mapOf(2730 to JunctionCue.RIGHT, 2800 to JunctionCue.LEFT, 2860 to JunctionCue.RIGHT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 5.0))
        // the right turn at 2860 (the one at 2730 is said before 2730)
        val right = said.filter { (m, p) -> m > 2730 && p is Phrase.Junction && p.turn == Turn.RIGHT }
        assertTrue("$said", right.isNotEmpty())
        assertTrue("the right turn announced before the left was ridden: $said", right.all { it.first >= 2800 })
    }

    /** Rosellen replay: the second turn 80 m after the first must not be lost in the pause between sentences. */
    @Test fun bikeAJunctionJustAheadIsSaidDuringThePause() {
        val l = line(2000, mapOf(500 to JunctionCue.SHARP_RIGHT, 620 to JunctionCue.LEFT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)).map { it.second as Phrase.Junction }
        assertTrue("$said", said.any { it.turn == Turn.LEFT || it.then == Turn.LEFT })
    }

    /**
     * Field bug (owner 2026-11-06, Fragenregister donald-20261106-51: "hier biegen wir links ab, aber das Navi sagt
     * nichts"): a round trip ridden a second time – the same line from its start again – says its turns again.
     */
    @Test fun aRoundTripRiddenTwiceSaysItsTurnsAgain() {
        val l = line(2000, mapOf(500 to JunctionCue.LEFT, 1500 to JunctionCue.RIGHT))
        for (bike in listOf(false, true)) {
            val speed = if (bike) 6.0 else 1.4
            val g = VoiceGuide()
            val lap1 = startless(ride(g, l, bike = bike, speed = speed)).map { (it.second as Phrase.Junction).turn }
            val lap2 = startless(ride(g, l, bike = bike, speed = speed) { _, i -> i.copy(nowMs = i.nowMs + 10_000_000L) })
                .map { (it.second as Phrase.Junction).turn }
            assertTrue("bike=$bike lap 1: $lap1", lap1.containsAll(listOf(Turn.LEFT, Turn.RIGHT)))
            assertEquals("bike=$bike lap 2", lap1, lap2)
        }
    }

    /** Owner 2026-11-01: on foot "Gleich links." about 10 m before, no distance ("50 m kann man nicht abschätzen"). */
    @Test fun onFoot_shortlyBeforeWithoutADistance() {
        val l = line(1000, mapOf(500 to JunctionCue.LEFT))
        val said = startless(ride(VoiceGuide(), l, bike = false, speed = 1.4))
        assertEquals(490, said.single().first) // 8 s × 1.4 = 11 m → the fix at 490
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals("Gleich links.", VoiceText.of(said.single().second))
        } finally { java.util.Locale.setDefault(saved) }
    }

    @Test fun onlyWhereWeVibrate_notWhereTheRouteFollowsTheWay() {
        // the street bends right, a smaller way goes on straight: CueRule says no – the voice says nothing
        val along = JunctionShape(30f, 20, 20, listOf(JunctionShape.Branch(-5f, 6)))
        val l = line(1000, mapOf(500 to JunctionCue.SLIGHT_RIGHT), along)
        assertEquals(emptyList<Pair<Int, Phrase>>(), startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)))
    }

    @Test fun twoCloseTurnsInOneSentence() {
        val l = line(2000, mapOf(500 to JunctionCue.LEFT, 540 to JunctionCue.RIGHT))
        val j = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)).map { it.second as Phrase.Junction }.first { it.inM == 0.0 }
        assertEquals(Turn.LEFT, j.turn)
        assertEquals(Turn.RIGHT, j.then)
    }

    @Test fun aLongQuietStretchAfterwardsIsSaid() {
        val l = line(5000, mapOf(500 to JunctionCue.RIGHT, 4000 to JunctionCue.LEFT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)).map { it.second as Phrase.Junction }
        // with the second stage ("Gleich rechts, dann 3,5 km geradeaus")
        assertEquals(3500.0, said[1].straightM!!, 1.0)
        assertNull("1000 m to the end: under 2 km on the bike", said[3].straightM)
    }

    @Test fun theKindOfWayWhenItChanges() {
        // off the road onto a small way, no way types on the line (bike classes: 22 road → 4 track / path / footway alike):
        // "Weg" – never "Feldweg" from the class alone (owner 2026-11-01, Hilden: park paths and crossings were "Feldweg")
        val offRoad = JunctionShape(-85f, 22, 4, listOf(JunctionShape.Branch(0f, 22)))
        val l = line(1000, mapOf(500 to JunctionCue.LEFT), offRoad)
        val j = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0)).last().second as Phrase.Junction
        assertEquals(WayKind.WAY, j.onto)
        // street to street: nothing about the way
        val streets = JunctionShape(-85f, 6, 6, listOf(JunctionShape.Branch(0f, 6)))
        val k = startless(ride(VoiceGuide(), line(1000, mapOf(500 to JunctionCue.LEFT), streets), bike = true, speed = 6.0)).last().second
        assertNull((k as Phrase.Junction).onto)
    }

    /** The way types of the line (BRouterWayStats) name the way – read 20 m after the junction, past a crossing. */
    @Test fun theKindOfWayFromTheWayTypes() {
        fun typed(before: String, after: String, crossingM: Int = 0) = line(1000, mapOf(500 to JunctionCue.LEFT),
            JunctionShape(-85f, 6, 4, listOf(JunctionShape.Branch(0f, 6)))).mapIndexed { i, p ->
            val m = i * 10
            val type = when { m < 500 -> before; m < 500 + crossingM -> "footway"; else -> after }
            p.copy(way = com.onpath.app.routing.WayAttrs(type, "asphalt"))
        }
        fun onto(l: List<GeoPoint>, bike: Boolean = true) =
            (startless(ride(VoiceGuide(), l, bike = bike, speed = 6.0)).last().second as Phrase.Junction).onto
        assertEquals(WayKind.TRACK, onto(typed("quiet_road", "track")))
        assertEquals(WayKind.WAY, onto(typed("quiet_road", "footway")))
        assertEquals(WayKind.CYCLEWAY, onto(typed("quiet_road", "cycleway")))
        assertEquals("a path on the bike is a Weg", WayKind.WAY, onto(typed("quiet_road", "path")))
        assertEquals("on foot a Pfad", WayKind.PATH, onto(typed("quiet_road", "path"), bike = false))
        // a 10 m crossing (footway) before the park's cycle path: the cycle path is the way turned onto
        assertEquals(WayKind.CYCLEWAY, onto(typed("quiet_road", "cycleway", crossingM = 10)))
        // the same kind on both sides: nothing about the way
        assertNull(onto(typed("footway", "footway")))
        assertNull("steps: no word", onto(typed("quiet_road", "steps")))
    }

    @Test fun neverTwoSentencesWithin10Seconds_aJunctionWaitsAndKeepsItsDistance() {
        // the start sentence comes at 0 m; a junction 60 m ahead would be due at once – it comes after the gap
        val l = line(1000, mapOf(60 to JunctionCue.LEFT, 800 to JunctionCue.RIGHT))
        val said = ride(VoiceGuide(), l, bike = false, speed = 1.4)
        assertTrue(said[0].second is Phrase.Start)
        val j = said[1]
        assertTrue("junction after ≥ 10 s of walking (≥ 14 m): ${j.first}", j.first >= 15)
        assertTrue((j.second as Phrase.Junction).inM < 50)
    }

    @Test fun tooLateIsLeftToTheVibration() {
        val g = VoiceGuide()
        val l = line(1000, mapOf(500 to JunctionCue.LEFT))
        // matched for the first time 8 m before the junction
        val i = VoiceGuide.Input(0, l, 1, 492.0, onRoute = true, speedMps = 6.0, bike = true)
        g.update(i) // start sentence
        assertNull(g.update(i.copy(nowMs = 20_000, alongM = 493.0)))
    }

    @Test fun offRouteOnce_thenBackOnTheRoute() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(base) is Phrase.Start)
        assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true)))
        assertNull(g.update(base.copy(nowMs = 20_000, onRoute = false, offRoute = true)))
        // "back on the route" only when the question was open for a while (a flapping fix says nothing twice)
        assertEquals(Phrase.BackOnRoute(), g.update(base.copy(nowMs = 70_000)))
    }

    /** Owner 2026-11-21: side and metres of that moment; no heading or no distance = the plain sentence, never a wrong one. */
    @Test fun offRouteSaysSideAndMetres_andRepeatsTheNumbersOfThatMoment() {
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, line(3000, emptyMap()), 1, 100.0, onRoute = true, speedMps = 1.4, bike = false)
        g.update(base)
        // walking east, the route 40 m to the south (bearing 180) = on the right
        assertEquals(Phrase.OffRoute(RouteSide.RIGHT, 40.0), g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true,
            routeHeadingDeg = 90.0, routeM = 40.0, routeBearingDeg = 180.0)))
        g.update(base.copy(nowMs = 30_000, onRoute = false, offRoute = true))
        // asked again: the numbers of now, the route is behind
        assertEquals(Phrase.OffRoute(RouteSide.BEHIND, 85.0), g.questionAgain(45_000, quiet = false, headingDeg = 90.0, routeM = 85.0, routeBearingDeg = 270.0))
        // asked again without a heading: plain
        assertEquals(Phrase.OffRoute(), g.questionAgain(90_000, quiet = false, headingDeg = null, routeM = 85.0, routeBearingDeg = 270.0))
    }

    @Test fun offRouteWithoutHeadingOrDistanceStaysPlain() {
        val base = VoiceGuide.Input(0, line(3000, emptyMap()), 1, 100.0, onRoute = true, speedMps = 1.4, bike = false)
        for ((h, m, b) in listOf(Triple(null, 40.0, 180.0), Triple(90.0, null, 180.0), Triple(90.0, 40.0, null))) {
            val g = VoiceGuide(); g.update(base)
            assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true,
                routeHeadingDeg = h, routeM = m, routeBearingDeg = b)))
        }
    }

    /**
     * Two steps, both said (owner 2026-11-07): the opening says "Abseits der Route. Bitte aufs Handy schauen."; when the
     * question asks again (where the phone would vibrate: the first reminder, a way found after none, asked again after
     * Keep) it is said again – with the voice on nothing vibrates, so it was silent. Never on the route (no episode),
     * never twice within the gap, never while quiet; back on the route as before.
     */
    @Test fun theQuestionAskingAgainIsSaid() {
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, line(3000, emptyMap()), 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        assertNull("no question open: nothing", g.questionAgain(1_000, quiet = false))
        assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true)))
        assertNull("the opening was just said", g.questionAgain(3_000, quiet = false))
        assertNull(g.update(base.copy(nowMs = 30_000, onRoute = false, offRoute = true)))
        assertNull("standing still: quiet", g.questionAgain(40_000, quiet = true))
        assertEquals(Phrase.OffRoute(), g.questionAgain(45_000, quiet = false))
        assertNull(g.update(base.copy(nowMs = 50_000, onRoute = false, offRoute = true)))
        assertEquals(Phrase.BackOnRoute(), g.update(base.copy(nowMs = 70_000)))
        assertNull("back on the route: nothing", g.questionAgain(90_000, quiet = false))
    }

    /**
     * Field log owner 2026-11-07 13:42–13:45 (tour 221, on foot, voice on): four off-route questions in 2½ minutes, each
     * answered with "Neue Route" (lines v7, v8, v9, v10) – but "Abseits der Route. Bitte aufs Handy schauen." only at
     * 13:42:43 and 13:45:08: the 2-minute guard against flapping fixes silenced the 2nd and 3rd question, and with the
     * voice on nothing vibrates. A question answered with a new route is no flapping: the next one is said.
     */
    @Test fun aQuestionAfterATakenNewRouteIsSaidAgain() {
        val g = VoiceGuide()
        val v1 = line(3000, emptyMap())
        val base = VoiceGuide.Input(0, v1, 1, 100.0, onRoute = true, speedMps = 1.3, bike = false)
        g.update(base)
        assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 160_000, onRoute = false, offRoute = true)))
        // "Neue Route" taken 3 s later: the new line, the question closed
        val v2 = VoiceGuide.Input(163_000, line(2900, emptyMap()), 2, 0.0, onRoute = true, speedMps = 1.3, bike = false, rerouted = true)
        assertNull(g.update(v2))
        assertTrue(g.update(v2.copy(nowMs = 175_000, alongM = 10.0)) is Phrase.NewRoute)
        // off the new line 24 s after it was taken: said again (was: silent until 2 minutes after the first)
        assertEquals(Phrase.OffRoute(), g.update(v2.copy(nowMs = 187_000, alongM = null, onRoute = false, offRoute = true)))
        // flapping (back by itself, off again at once) stays said once
        g.update(v2.copy(nowMs = 190_000, alongM = 12.0))
        assertNull(g.update(v2.copy(nowMs = 200_000, alongM = null, onRoute = false, offRoute = true)))
    }

    @Test fun aTakenNewRouteSaysSoWithItsFirstJunction() {
        val g = VoiceGuide()
        val old = line(3000, emptyMap())
        val new = line(3000, mapOf(150 to JunctionCue.RIGHT))
        val base = VoiceGuide.Input(0, old, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true))
        val p = g.update(VoiceGuide.Input(30_000, new, 2, 20.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true))
        assertTrue("$p", p is Phrase.NewRoute)
        assertEquals(Turn.RIGHT, (p as Phrase.NewRoute).next?.turn)
    }

    /** Pixel 2026-11-01: the line was re-routed 5 s after the tour start – "Neue Route." came before "Los geht's.". */
    @Test fun aNewRouteBeforeTheStartSentenceIsNotSaid() {
        val g = VoiceGuide()
        val first = line(3000, emptyMap())
        val second = line(2800, emptyMap())
        // tour started, position not on the line yet (no start sentence)
        assertNull(g.update(VoiceGuide.Input(0, first, 1, null, onRoute = false, speedMps = null, bike = true)))
        val p = g.update(VoiceGuide.Input(5_000, second, 2, 0.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true))
        assertTrue("$p", p is Phrase.Start)
        assertNull(g.update(VoiceGuide.Input(20_000, second, 2, 50.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true)))
    }

    /** Rosellen replay (owner 2026-11-01): after deleting a point the whole plan is followed again – its visited stops are no news. */
    @Test fun anotherListOfStopsSaysNoStopReached() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val all = listOf(NavStop(l[0], 0.0), NavStop(l[50], 500.0), NavStop(l[100], 1000.0), NavStop(l[200], 2000.0), NavStop(l.last(), 3000.0))
        val ahead = listOf(NavStop(l[120], 0.0), NavStop(l[200], 800.0), NavStop(l.last(), 1800.0))
        val base = VoiceGuide.Input(0, l, 1, 1200.0, onRoute = true, speedMps = 5.0, bike = true, stops = ahead, visited = emptySet())
        g.update(base)
        val said = (1..5).mapNotNull { s -> g.update(base.copy(nowMs = s * 20_000L, stops = all, visited = setOf(0, 1, 2))) }
        assertTrue("$said", said.none { it is Phrase.StopReached })
    }

    /** Rosellen replay (owner 2026-11-01): following the points ahead after an edit – the map's numbers, not 1, 2, 3. */
    @Test fun stopNumbersAreTheMapsAfterAnEdit() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val stops = listOf(NavStop(l[0], 0.0), NavStop(l[100], 1000.0), NavStop(l.last(), 3000.0))
        val base = VoiceGuide.Input(0, l, 1, 10.0, onRoute = true, speedMps = 5.0, bike = true, stops = stops, visited = setOf(0),
            firstNumber = 6)
        g.update(base)
        val p = g.update(base.copy(nowMs = 300_000, alongM = 1000.0, visited = setOf(0, 1)))
        assertEquals(7, (p as Phrase.StopReached).number)
        // the first point ahead after the edit is a stop too, not the start (Chriss 2026-12-27: stop 2 reached, nothing said)
        val first = VoiceGuide()
        first.update(base.copy(visited = emptySet(), firstNumber = 2))
        val f = first.update(base.copy(nowMs = 300_000, alongM = 20.0, visited = setOf(0), firstNumber = 2))
        assertEquals(2, (f as? Phrase.StopReached)?.number)
        val by = VoiceGuide()
        by.update(base.copy(visited = emptySet(), firstNumber = 2))
        val b = by.update(base.copy(nowMs = 300_000, alongM = 20.0, visited = emptySet(), passedBy = setOf(0), firstNumber = 2))
        assertEquals(2, (b as? Phrase.StopPassedBy)?.number)
    }

    /**
     * A stop the line never reaches, gone by at the nearest place on the way (`NavSession.passedBy`): said once, never
     * "reached" (Chriss 2026-12-07: a point is never left unreached without a word) – with its name or the map's number.
     */
    @Test fun aStopPassedByIsSaidNotReached() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val stops = listOf(NavStop(l[0], 0.0), NavStop(l[100], 1000.0, "Taser Alm"), NavStop(l[200], 2000.0), NavStop(l.last(), 3000.0))
        val base = VoiceGuide.Input(0, l, 1, 10.0, onRoute = true, speedMps = 5.0, bike = true, stops = stops, visited = setOf(0))
        g.update(base)
        val said = listOfNotNull(
            g.update(base.copy(nowMs = 300_000, alongM = 1010.0, passedBy = setOf(1))),
            g.update(base.copy(nowMs = 320_000, alongM = 1110.0, passedBy = setOf(1))),
            g.update(base.copy(nowMs = 600_000, alongM = 2010.0, passedBy = setOf(1, 2))))
        assertEquals(listOf(Phrase.StopPassedBy("Taser Alm", 2), Phrase.StopPassedBy(null, 3)), said)
    }

    /** A stop left out on purpose ("Neue Route ohne Stopp 7") is never "reached" (owner 2026-11-01). */
    @Test fun aSkippedStopIsNotReached() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val stops = listOf(NavStop(l[0], 0.0), NavStop(l[100], 1000.0), NavStop(l.last(), 3000.0))
        val base = VoiceGuide.Input(0, l, 1, 10.0, onRoute = true, speedMps = 5.0, bike = true, stops = stops, visited = setOf(0))
        g.update(base)
        val said = (1..5).mapNotNull { s -> g.update(base.copy(nowMs = s * 20_000L, alongM = 600.0, visited = setOf(0, 1), skipped = setOf(1))) }
        assertTrue("$said", said.none { it is Phrase.StopReached })
    }

    @Test fun stopReachedWithTheNextStop_notTheStartNorTheDestination() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val stops = listOf(NavStop(l[0], 0.0), NavStop(l[100], 1000.0, "Gasthof Hochmuth"), NavStop(l[200], 2000.0, "Algund"),
            NavStop(l.last(), 3000.0, "Lana"))
        val base = VoiceGuide.Input(0, l, 1, 10.0, onRoute = true, speedMps = 5.0, bike = true, stops = stops, visited = setOf(0))
        g.update(base)
        val p = g.update(base.copy(nowMs = 300_000, alongM = 1000.0, visited = setOf(0, 1)))
        assertEquals(Phrase.StopReached("Gasthof Hochmuth", 2, "Algund", 1000.0), p)
        assertNull("the destination is the arrival event", g.update(base.copy(nowMs = 900_000, alongM = 3000.0, visited = setOf(0, 1, 2, 3)))
            ?.takeIf { it is Phrase.StopReached && it.number == 4 })
    }

    /** Owner 2026-11-01: on the way, 2–3 min without GPS → said once; a short gap says nothing ("otherwise it nags"). */
    @Test fun noGpsOnceAfterTwoAndAHalfMinutes_quietWhilePaused() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        assertNull(g.update(base.copy(nowMs = 20_000, gpsLost = true)))
        assertNull("a minute is no news", g.update(base.copy(nowMs = 80_000, gpsLost = true)))
        assertEquals(Phrase.NoGps, g.update(base.copy(nowMs = 20_000 + VoiceGuide.GPS_LOST_MS + 1_000, gpsLost = true)))
        assertNull(g.update(base.copy(nowMs = 300_000, gpsLost = true)))
        assertNull(g.update(base.copy(nowMs = 600_000, gpsLost = true, paused = true)))
    }

    @Test fun eventsAreSaidAtOnce() {
        val g = VoiceGuide()
        val l = line(3000, emptyMap())
        g.update(VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true))
        assertEquals(Phrase.Arrived, g.event(Phrase.Arrived, 1_000))
    }

    @Test fun budget_aRideWithManyJunctionsIsAboutOneSentenceEachPlusStart() {
        val turns = (1..40).associate { it * 1000 to if (it % 2 == 0) JunctionCue.LEFT else JunctionCue.RIGHT }
        val said = ride(VoiceGuide(), line(41_000, turns), bike = true, speed = 6.0)
        // the start + two stages per junction on the bike ("In 150 Metern rechts." · "Gleich rechts.")
        assertEquals(81, said.size)
    }

    /** Pixel 2026-11-01: "Los geht's" 3–4× in the first 3 km – the process died, the service came back with a fresh guide. */
    @Test fun theStartSentenceIsNotSaidAgainWhenTheServiceContinuesTheTour() {
        val l = line(3000, emptyMap())
        val before = VoiceGuide()
        assertTrue(before.update(VoiceGuide.Input(0, l, 1, 0.0, onRoute = true, speedMps = 5.0, bike = true)) is Phrase.Start)
        // sticky restart: same tour, same line, a new guide with the tour's voice memory
        val after = VoiceGuide().apply { continueTour(before.memory()) }
        val said = (1..120).mapNotNull { s ->
            after.update(VoiceGuide.Input(s * 1000L, l, 1, 10.0 + s * 5, onRoute = true, speedMps = 5.0, bike = true))
        }
        assertTrue("$said", said.none { it is Phrase.Start })
    }

    /** The process died before the route was ever reached: the restarted guide still says the start sentence once. */
    @Test fun aRestartBeforeTheStartSentenceStillSaysItOnce() {
        val l = line(3000, emptyMap())
        val before = VoiceGuide()
        assertNull(before.update(VoiceGuide.Input(0, l, 1, null, onRoute = false, speedMps = null, bike = true)))
        val after = VoiceGuide().apply { continueTour(before.memory()) }
        val said = (1..60).mapNotNull { s ->
            after.update(VoiceGuide.Input(s * 1000L, l, 1, 10.0 + s * 5, onRoute = true, speedMps = 5.0, bike = true))
        }
        assertEquals(1, said.count { it is Phrase.Start })
    }

    /** A second tour in the same service instance starts afresh (the guide was never reset between tours). */
    @Test fun aNewTourSaysItsStartSentence() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        assertTrue(g.update(VoiceGuide.Input(0, l, 1, 0.0, onRoute = true, speedMps = 5.0, bike = true)) is Phrase.Start)
        g.newTour()
        assertTrue(g.update(VoiceGuide.Input(60_000, l, 1, 0.0, onRoute = true, speedMps = 5.0, bike = true)) is Phrase.Start)
    }

    /**
     * Indoors before the start there is no "No GPS signal"; a poor fix that comes and goes says it once (owner 2026-11-01,
     * a restaurant: "einmal und dann erst wieder, wenn es einige Zeit gehabt hat und wir wieder gelaufen sind").
     */
    @Test fun noGpsOnlyAfterTheStart_onceWhileTheFixComesAndGoes() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val off = VoiceGuide.Input(0, l, 1, null, onRoute = false, speedMps = null, bike = true, gpsLost = true)
        assertNull(g.update(off))
        assertNull("not before the start", g.update(off.copy(nowMs = 60_000)))
        val on = VoiceGuide.Input(70_000, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(on) is Phrase.Start)
        val said = mutableListOf<Pair<Long, Phrase>>()
        // lost 160 s, one good fix, lost 160 s … for 20 minutes
        var t = 80_000L
        while (t < 80_000L + 20 * 60_000L) {
            for (k in 0 until 160) g.update(on.copy(nowMs = t + k * 1000L, gpsLost = true))?.let { said += (t + k * 1000L) to it }
            g.update(on.copy(nowMs = t + 161_000L))?.let { said += (t + 161_000L) to it }
            t += 162_000L
        }
        val noGps = said.filter { it.second == Phrase.NoGps }.map { it.first }
        assertEquals("$noGps", 1, noGps.size)
    }

    /** Said again only after the GPS was good for 2 min while walking – and 10 min after the last time. */
    @Test fun noGpsAgainOnlyAfterGoodGpsWhileWalking() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val on = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 1.4, bike = false)
        assertTrue(g.update(on) is Phrase.Start)
        fun lost(from: Long) = (0..170).mapNotNull { k -> g.update(on.copy(nowMs = from + k * 1000L, gpsLost = true)) }
        assertEquals(listOf(Phrase.NoGps), lost(20_000))
        // 3 min good GPS but standing (a restaurant table by the window): not re-armed
        (0..180).forEach { k -> g.update(on.copy(nowMs = 200_000L + k * 1000L, quiet = true)) }
        assertEquals(emptyList<Phrase>(), lost(800_000))
        // 3 min good GPS while walking: re-armed – said again (more than 10 min after the first)
        (0..180).forEach { k -> g.update(on.copy(nowMs = 1_000_000L + k * 1000L)) }
        assertEquals(listOf(Phrase.NoGps), lost(1_200_000))
    }

    /** Owner 2026-11-01: a new route that starts behind the user says so – "Neue Route. Bitte umdrehen." */
    @Test fun aNewRouteBehindSaysTurnRound() {
        val l = line(1000, mapOf(300 to JunctionCue.LEFT))
        val g = VoiceGuide()
        assertTrue(g.update(VoiceGuide.Input(0, l, 1, 0.0, onRoute = true, speedMps = 1.4, bike = false)) is Phrase.Start)
        val back = line(800, mapOf(40 to JunctionCue.RIGHT))
        val said = g.update(VoiceGuide.Input(20_000, back, 2, 0.0, onRoute = true, speedMps = 1.4, bike = false, rerouted = true, turnRound = true))
        assertEquals(Phrase.NewRoute(null, turnRound = true), said)
    }

    /** Rosellen replay (owner 2026-11-01): the first re-route came before the start; the next ones were never said. */
    @Test fun everyNewRouteIsSaid() {
        val g = VoiceGuide()
        val first = line(3000, emptyMap())
        assertNull(g.update(VoiceGuide.Input(0, first, 1, null, onRoute = false, speedMps = null, bike = true)))
        val second = line(2800, emptyMap())
        assertTrue(g.update(VoiceGuide.Input(5_000, second, 2, 0.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true)) is Phrase.Start)
        val third = line(2900, mapOf(40 to JunctionCue.RIGHT))
        val said = g.update(VoiceGuide.Input(60_000, third, 3, 0.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true, turnRound = true))
        assertEquals(Phrase.NewRoute(null, turnRound = true), said)
        val fourth = line(2700, emptyMap())
        assertTrue(g.update(VoiceGuide.Input(120_000, fourth, 4, 0.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true)) is Phrase.NewRoute)
    }

    /** Rosellen replay (owner 2026-11-01): back on the route 25 s after "Abseits der Route." – said. */
    @Test fun backOnTheRouteSoonAfterIsSaid() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(base) is Phrase.Start)
        assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 30_000, onRoute = false, offRoute = true)))
        assertEquals(Phrase.BackOnRoute(), g.update(base.copy(nowMs = 55_000, alongM = 400.0)))
    }

    /** Jumping fixes open and close the question again and again: "off the route" at most every 2 min, no "back on". */
    @Test fun aFlappingOffRouteQuestionIsSaidAtMostEvery2Minutes() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(base) is Phrase.Start)
        val said = mutableListOf<Phrase>()
        var t = 15_000L
        repeat(8) { // open 10 s, closed 10 s → 160 s
            g.update(base.copy(nowMs = t, onRoute = false, offRoute = true))?.let { said += it }
            g.update(base.copy(nowMs = t + 10_000))?.let { said += it }
            t += 20_000
        }
        assertEquals("$said", 2, said.count { it is Phrase.OffRoute })
        assertTrue("$said", said.none { it is Phrase.BackOnRoute })
    }

    /** "Ziel erreicht" once: a second arrival question after "Not yet" within 5 min says nothing. */
    @Test fun arrivedAtMostOnceIn5Minutes() {
        val g = VoiceGuide()
        assertEquals(Phrase.Arrived, g.event(Phrase.Arrived, 1_000))
        assertNull(g.event(Phrase.Arrived, 120_000))
        assertEquals(Phrase.Arrived, g.event(Phrase.Arrived, 400_000))
        // a restart keeps it
        val after = VoiceGuide().apply { continueTour(g.memory()) }
        assertNull(after.event(Phrase.Arrived, 420_000))
    }

    /** Owner 2026-11-01: in a restaurant, phone in the pocket – no "No GPS signal", no "off the route" while standing still. */
    @Test fun standingStillSaysNothing() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(base) is Phrase.Start)
        val sitting = (1..60).mapNotNull { k -> g.update(base.copy(nowMs = 20_000L + k * 10_000L, gpsLost = true, quiet = true)) } +
            listOfNotNull(g.update(base.copy(nowMs = 700_000, onRoute = false, offRoute = true, quiet = true)))
        assertTrue("$sitting", sitting.isEmpty())
        // walking again, GPS lost in a forest: said
        val walking = (1..160).mapNotNull { k -> g.update(base.copy(nowMs = 800_000L + k * 1_000L, gpsLost = true)) }
        assertEquals(listOf(Phrase.NoGps), walking)
    }

    /** Review recording L1: a plan edited while off route builds a new line – no false "back on the route". */
    @Test fun aNewLineFromTheAppIsNoBackOnRoute() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        assertEquals(Phrase.OffRoute(), g.update(base.copy(nowMs = 20_000, onRoute = false, offRoute = true)))
        g.lineFromApp()
        val said = (1..20).mapNotNull { g.update(base.copy(nowMs = 100_000L + it * 1000, version = 2)) }
        assertTrue("$said", said.none { it is Phrase.BackOnRoute })
    }

    /** Owner 2026-11-06: the plan changed during the tour, the new line ridden – "Weiter geht's" with its length, once. */
    @Test fun aChangedPlanDuringTheTourSaysCarryOnOnce() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        val first = (0..5).mapNotNull { g.update(base.copy(nowMs = it * 1000L)) }
        assertTrue("$first", first.any { it is Phrase.Start && !it.carryOn })
        g.lineFromApp()
        val l2 = line(2000, emptyMap())
        val after = (1..30).mapNotNull { g.update(base.copy(nowMs = 60_000L + it * 1000L, line = l2, version = 2, alongM = 50.0 + it * 5)) }
        val carry = after.filterIsInstance<Phrase.Start>()
        assertEquals("$after", 1, carry.size)
        assertTrue(carry.single().carryOn)
        assertEquals(1950.0, carry.single().distanceM, 10.0)
    }

    /** Before the start sentence a line from the app is the start, not "Weiter geht's". */
    @Test fun aLineFromTheAppBeforeTheStartIsTheStart() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        g.lineFromApp()
        val said = (0..5).mapNotNull { g.update(VoiceGuide.Input(it * 1000L, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)) }
        assertEquals("$said", listOf(false), said.filterIsInstance<Phrase.Start>().map { it.carryOn })
    }

    /** Owner 2026-11-01: on the way, short GPS gaps (a bridge, a few trees) never say anything. */
    @Test fun shortGapsOnTheWaySayNothing() {
        val l = line(3000, emptyMap())
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        val said = mutableListOf<Phrase>()
        var t = 20_000L
        repeat(20) { // 90 s lost, a fix, again – half an hour of patchy GPS
            for (k in 0 until 90) g.update(base.copy(nowMs = t + k * 1000L, gpsLost = true))?.let { said += it }
            g.update(base.copy(nowMs = t + 91_000L))?.let { said += it }
            t += 92_000L
        }
        assertTrue("$said", said.none { it == Phrase.NoGps })
    }

    /**
     * Field bug (owner 2026-11-07, Hilden bike plan: "warum keine Ansage, ich bin auf einer anderen Straße"): right by
     * 82.5° from a quiet street (class 6) onto a road (class 24), 19 m along it, left by 88.2° onto a footway (class 4).
     * One sentence for both – and the "onto" belongs to the left: the right turn goes onto the road, not "auf den Weg".
     */
    @Test fun anOffsetAlongAStreetIsSaidAsTwoTurns() {
        val pts = ArrayList<GeoPoint>()
        var lat = 51.1690; var lon = 6.9250
        fun leg(deg: Double, m: Int, type: String) {
            val r = Math.toRadians(deg)
            repeat(m) {
                pts[pts.size - 1] = pts.last().copy(way = com.onpath.app.routing.WayAttrs(type, "asphalt"))
                lat += kotlin.math.cos(r) / 111_320.0
                lon += kotlin.math.sin(r) / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))
                pts += GeoPoint(lat, lon)
            }
        }
        fun hint(cue: JunctionCue, angle: Float, shape: JunctionShape) {
            pts[pts.size - 1] = pts.last().copy(turn = cue, turnAngle = angle, shape = shape)
        }
        pts += GeoPoint(lat, lon)
        leg(55.0, 400, "quiet_road")
        hint(JunctionCue.RIGHT, 82.5f, JunctionShape(79f, 6, 24, listOf(JunctionShape.Branch(-103f, 24))))
        leg(137.5, 19, "road")
        hint(JunctionCue.LEFT, -88.2f, JunctionShape(-88f, 24, 4, listOf(JunctionShape.Branch(1f, 24), JunctionShape.Branch(84f, 4))))
        leg(55.0, 300, "footway")
        val g = VoiceGuide()
        var t = 0L
        val said = (0..127).mapNotNull { k -> t += 1000; g.update(VoiceGuide.Input(t, pts, 1, k * 5.5, true, 5.5, true)) }
            .filterIsInstance<Phrase.Junction>()
        val now = said.first { it.inM == 0.0 }
        assertEquals(Turn.RIGHT, now.turn)
        // and the left, 19 m on, its own "now" once the right is ridden (owner 2026-11-07: never swallowed)
        assertTrue("$said", said.any { it.inM == 0.0 && it.turn == Turn.LEFT && it.onto == WayKind.WAY })
        assertEquals(Turn.LEFT, now.then)
        assertNull("the right turn goes onto the road – not \"auf den Weg\"", now.onto)
        assertEquals("the left goes onto the footway", WayKind.WAY, now.thenOnto)
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals("Gleich rechts, danach gleich links.", VoiceText.of(now))
        } finally { java.util.Locale.setDefault(saved) }
        // the early sentence names the right only
        assertTrue("$said", said.any { it.inM > 0 && it.turn == Turn.RIGHT && it.onto == null })
    }

    /**
     * Possible field bug (owner 2026-11-07, 3rd demo run on the same line from 3 m: the right at 238 m never said): a
     * simulation restarted from the start of the same line – after runs that ended part-way, with a few unmatched fixes
     * between – says its turns again.
     */
    @Test fun aSimulationRestartedOnTheSameLineSaysItsTurnsAgain() {
        val l = line(800, mapOf(240 to JunctionCue.RIGHT, 530 to JunctionCue.LEFT))
        val g = VoiceGuide()
        var t = 0L
        val speed = 7.5
        fun run(from: Double, to: Double): List<Phrase.Junction> {
            val out = ArrayList<Phrase.Junction>()
            var m = from
            while (m <= to) {
                t += 1000
                g.update(VoiceGuide.Input(t, l, 1, m, onRoute = true, speedMps = speed, bike = true))?.let { if (it is Phrase.Junction) out += it }
                m += speed
            }
            // the demo ends: two fixes elsewhere (not matched)
            repeat(2) { t += 1000; g.update(VoiceGuide.Input(t, l, 1, null, onRoute = false, speedMps = 0.0, bike = true)) }
            return out
        }
        run(0.0, 105.0)   // run 1 ends before the right
        run(0.0, 50.0)    // run 2: from the start, 7 s
        val third = run(3.0, 800.0)
        assertTrue("$third", third.any { it.inM == 0.0 && it.turn == Turn.RIGHT })
        assertTrue("$third", third.any { it.inM == 0.0 && it.turn == Turn.LEFT })
        // a run that got past the right before the restart: said again too
        run(0.0, 300.0)
        val again = run(0.0, 800.0)
        assertTrue("$again", again.any { it.inM == 0.0 && it.turn == Turn.RIGHT })
    }

    // ---- a due "now" is never swallowed (owner field ride 2026-11-07, tour 217; docs/design/voice-guidance.md) ----

    private fun nows(said: List<Pair<Int, Phrase>>, turn: Turn) =
        said.filter { (_, p) -> p is Phrase.Junction && p.inM == 0.0 && p.turn == turn }.map { it.first }

    /**
     * Tour 217, 12:32:19 "Gleich links, danach gleich rechts." – the right 50 m on was never said again, and 12:29:58
     * "Gleich rechts, danach gleich leicht rechts." – the bear right 93 m on neither: a turn said as "danach" gets its
     * own "now" once the one before it is ridden – also one only 20 m on.
     */
    @Test fun aTurnSaidAsDanachGetsItsOwnNow() {
        for ((second, speed) in listOf(550 to 4.1, 590 to 6.0, 530 to 5.0)) {
            val l = line(2000, mapOf(500 to JunctionCue.LEFT, second to JunctionCue.RIGHT))
            val said = startless(ride(VoiceGuide(), l, bike = true, speed = speed))
            val first = said.firstOrNull { (_, p) -> p is Phrase.Junction && p.inM == 0.0 && p.turn == Turn.LEFT }?.second as? Phrase.Junction
                ?: throw AssertionError("right at $second: no now for the left – $said")
            assertEquals("right at $second named with the left", Turn.RIGHT, first.then)
            val right = nows(said, Turn.RIGHT)
            assertEquals("right at $second: its own now after the left is ridden – $said", 1, right.size)
            assertTrue("right at $second said after the left (${right[0]} m)", right[0] >= 500)
            assertTrue("right at $second said before reaching it (${right[0]} m)", right[0] < second)
        }
    }

    /**
     * Tour 217, 12:30:29 "Stopp 2 erreicht. Weiter nach …" came 8 s before a sharp left; "Gleich scharf links" waited the
     * 3 s pause (12:30:32) and cut the stop sentence: the turn goes first, the stop sentence after it – both said.
     */
    @Test fun aTurnDueGoesBeforeAWaitingSentence_andThatOneIsStillSaid() {
        val l = line(1200, mapOf(390 to JunctionCue.SHARP_LEFT))
        val stops = listOf(NavStop(l[0], 0.0), NavStop(l[35], 350.0, "Stopp"), NavStop(l.last(), 1200.0))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 4.1) { m, i ->
            i.copy(stops = stops, visited = if (m >= 352) setOf(0, 1) else setOf(0)) })
        val turn = said.indexOfFirst { (_, p) -> p is Phrase.Junction && p.inM == 0.0 }
        val stop = said.indexOfFirst { (_, p) -> p is Phrase.StopReached }
        assertTrue("$said", turn >= 0 && stop >= 0)
        assertTrue("the turn's now ≥ 30 m before it (said at ${said[turn].first} m): $said", 390 - said[turn].first >= 30)
        assertTrue("the turn before the stop sentence: $said", turn < stop)
    }

    /** A turn due 2 s after "Neue Route." is said at once (the speaker cuts what is being said) – no 3 s pause. */
    @Test fun aTurnDueRightAfterAnotherSentenceIsNotHeld() {
        val g = VoiceGuide()
        g.update(VoiceGuide.Input(0, line(3000, emptyMap()), 1, 100.0, onRoute = true, speedMps = 5.0, bike = true))
        val l = line(1000, mapOf(50 to JunctionCue.LEFT))
        val base = VoiceGuide.Input(60_000, l, 2, 5.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true)
        assertEquals(Phrase.NewRoute(null), g.update(base))
        assertNull(g.update(base.copy(nowMs = 61_000, alongM = 10.0)))
        val p = g.update(base.copy(nowMs = 62_000, alongM = 15.0))
        assertTrue("$p", p is Phrase.Junction && p.inM == 0.0 && p.turn == Turn.LEFT)
    }

    /** A single fix jumping right up to the turn neither says it nor uses it up: the next fixes say it in time. */
    @Test fun aGpsJumpCloseToTheTurnDoesNotSwallowIt() {
        val l = line(1000, mapOf(500 to JunctionCue.LEFT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 6.0, from = 300) { m, i -> if (m == 455) i.copy(alongM = 496.0) else i })
        val left = nows(said, Turn.LEFT)
        assertEquals("$said", 1, left.size)
        assertTrue("$said", 500 - left[0] in 30..50)
    }

    /** No fix for 20 s (a tunnel), the first one again 11 m before the turn: still said – 3 m before it is passed. */
    @Test fun aFixGapEndingJustBeforeTheTurnStillSaysIt_butNotWhenItIsPassed() {
        val l = line(1000, mapOf(500 to JunctionCue.RIGHT))
        for ((resume, expect) in listOf(489 to true, 497 to false)) {
            val g = VoiceGuide()
            val base = VoiceGuide.Input(0, l, 1, 300.0, onRoute = true, speedMps = 4.0, bike = true)
            g.update(base)
            assertNull(g.update(base.copy(nowMs = 30_000, alongM = 380.0)))
            val p = g.update(base.copy(nowMs = 52_000, alongM = resume.toDouble()))
            assertEquals("resumed $resume m: $p", expect, p is Phrase.Junction && p.turn == Turn.RIGHT)
        }
    }

    /**
     * Tour 217, 12:31:06 "Gleich rechts auf die Straße." 37 m before the road, then 55 s waiting there: when riding on the
     * turn is said once more.
     */
    @Test fun aNowSaidBeforeAStopIsSaidAgainWhenRidingOn() {
        val l = line(1000, mapOf(500 to JunctionCue.RIGHT))
        val g = VoiceGuide()
        val base = VoiceGuide.Input(0, l, 1, 300.0, onRoute = true, speedMps = 4.0, bike = true)
        g.update(base)
        val first = (0..10).mapNotNull { s -> g.update(base.copy(nowMs = 20_000L + s * 1000, alongM = 455.0 + s * 1.0))?.let { s to it } }
        assertEquals("$first", 1, first.count { (_, p) -> p is Phrase.Junction && p.inM == 0.0 })
        // standing 466 m … 50 s
        val standing = (1..50).mapNotNull { s -> g.update(base.copy(nowMs = 31_000L + s * 1000, alongM = 466.0, speedMps = 0.0, quiet = s > 10)) }
        assertTrue("nothing while standing: $standing", standing.isEmpty())
        val on = (1..5).mapNotNull { s -> g.update(base.copy(nowMs = 81_000L + s * 1000, alongM = 466.0 + s * 3, speedMps = 3.0)) }
        assertEquals("said once more when riding on: $on", 1, on.count { it is Phrase.Junction && (it as Phrase.Junction).turn == Turn.RIGHT })
    }

    /** A GPS speed spike (40 m/s on one fix) made the "now" come 100 m early: it is said once more at the right time. */
    @Test fun aSpeedSpikeDoesNotUseUpTheNow() {
        val l = line(1000, mapOf(500 to JunctionCue.LEFT))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 5.0, from = 300) { m, i -> if (m == 400) i.copy(speedMps = 40.0) else i })
        val left = nows(said, Turn.LEFT)
        assertTrue("a now 25–45 m before the turn: $said", left.any { 500 - it in 25..45 })
    }

    // ---- long straight stretches (Chriss 2026-12-07): "Zuerst … geradeaus" – no reminder on the way ----

    /** The start names a long first stretch; nothing is said again on the way (Chriss: no regular reminder). */
    @Test fun theStartNamesTheFirstStraight_andNothingOnTheWay() {
        val bike = ride(VoiceGuide(), line(10_000, mapOf(9_000 to JunctionCue.RIGHT)), bike = true, speed = 6.0)
        assertEquals(9_000.0, (bike.first().second as Phrase.Start).straightM!!, 1.0)
        assertTrue("$bike", bike.none { it.first in 1..8_500 })
        val hike = ride(VoiceGuide(), line(4_000, mapOf(3_800 to JunctionCue.LEFT)), bike = false, speed = 1.4)
        assertEquals(3_800.0, (hike.first().second as Phrase.Start).straightM!!, 1.0)
        assertTrue("$hike", hike.none { it.first in 1..3_700 })
    }

    /** No turn ahead before the goal: the start sentence's distance says it all – no "Zuerst". A short stretch: none. */
    @Test fun noFirstStraightWithoutATurnOrOnAShortStretch() {
        assertNull((ride(VoiceGuide(), line(5_000, emptyMap()), bike = true, speed = 6.0).first().second as Phrase.Start).straightM)
        assertNull((ride(VoiceGuide(), line(3_000, mapOf(1_500 to JunctionCue.LEFT)), bike = true, speed = 6.0)
            .first().second as Phrase.Start).straightM)
    }

    /** A new route far from its first turn: "Neue Route. Zuerst 4 Kilometer geradeaus." */
    @Test fun aNewRouteSaysItsFirstStraight() {
        val g = VoiceGuide()
        assertTrue(g.update(VoiceGuide.Input(0, line(3_000, emptyMap()), 1, 0.0, onRoute = true, speedMps = 5.0, bike = true)) is Phrase.Start)
        val second = line(6_000, mapOf(4_000 to JunctionCue.RIGHT))
        val said = g.update(VoiceGuide.Input(60_000, second, 2, 0.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true))
        val p = said as Phrase.NewRoute
        assertNull(p.next)
        assertEquals(4_000.0, p.straightM!!, 1.0)
    }

    /** Back on the route far from the next turn: "Wieder auf der Route. Zuerst 2 Kilometer geradeaus." */
    @Test fun backOnTheRouteSaysTheStraight() {
        val g = VoiceGuide()
        val l = line(5_000, mapOf(2_600 to JunctionCue.LEFT))
        val base = VoiceGuide.Input(0, l, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        assertTrue(g.update(base) is Phrase.Start)
        assertTrue(g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true)) is Phrase.OffRoute)
        val back = g.update(base.copy(nowMs = 70_000, alongM = 400.0)) as Phrase.BackOnRoute
        assertEquals(2_200.0, back.straightM!!, 1.0)
    }

    /**
     * Chriss 2026-12-10 (demo ride): the line rides 20 m past a junction to a stop at the end of a spur, turns back and
     * only then turns right. "In 100 Metern rechts" came before the turning back – the way it named lay on his left. A
     * turning back ahead holds the turn behind it like a turn ahead does: first "Stopp … Bitte umdrehen.", then the right.
     */
    @Test fun aTurnBehindATurningBackWaitsForIt() {
        val m = 0.0000089932
        val north = (0..400 step 10).map { GeoPoint(46.0 + it * m, 11.0) }
        val back = listOf(GeoPoint(46.0 + 390 * m, 11.0), GeoPoint(46.0 + 380 * m, 11.0, turn = JunctionCue.RIGHT))
        val west = (10..300 step 10).map { GeoPoint(46.0 + 380 * m, 11.0 - it * m * 1.4386) }
        val l = north + back + west
        val stops = listOf(NavStop(l.first(), 0.0), NavStop(north.last(), 400.0, null), NavStop(l.last(), 720.0))
        val said = startless(ride(VoiceGuide(), l, bike = true, speed = 5.0, to = 700) { at, i ->
            i.copy(stops = stops, visited = if (at >= 400) setOf(0, 1) else setOf(0))
        })
        val before = said.filter { it.first < 400 }.map { it.second }
        assertTrue("nothing about the right before the turning back: $before", before.none { it is Phrase.Junction })
        val reached = said.first { it.second is Phrase.StopReached }
        assertTrue("the stop says turn round: $reached", (reached.second as Phrase.StopReached).turnRound)
        val right = said.firstOrNull { (it.second as? Phrase.Junction)?.turn == Turn.RIGHT }
        assertTrue("the right is said after the turning back: $said", right != null && right.first >= 400)
        aTurnTooCloseBehindATurningBackHasItsNow()
    }

    /**
     * Chriss 2026-12-10: the turn right after the turning back is named with the stop ("Bitte umdrehen, dann gleich
     * rechts.") – within the "danach" reach as every other "then"; farther away it stays "Bitte umdrehen." alone.
     */
    @Test fun theStopNamesTheTurnRightAfterTheTurningBack() {
        fun reached(backM: Int): Phrase.StopReached {
            val m = 0.0000089932
            val north = (0..400 step 10).map { GeoPoint(46.0 + it * m, 11.0) }
            val back = (390 downTo 400 - backM step 10).map { GeoPoint(46.0 + it * m, 11.0, turn = if (it == 400 - backM) JunctionCue.RIGHT else null) }
            val west = (10..300 step 10).map { GeoPoint(46.0 + (400 - backM) * m, 11.0 - it * m * 1.4386) }
            val l = north + back + west
            val stops = listOf(NavStop(l.first(), 0.0), NavStop(north.last(), 400.0, null), NavStop(l.last(), 400.0 + backM + 300))
            val said = ride(VoiceGuide(), l, bike = true, speed = 5.0, to = 400 + backM + 200) { at, i ->
                i.copy(stops = stops, visited = if (at >= 400) setOf(0, 1) else setOf(0))
            }
            return said.first { it.second is Phrase.StopReached }.second as Phrase.StopReached
        }
        val near = reached(20)
        assertTrue(near.turnRound)
        assertEquals(Turn.RIGHT, near.then?.turn)
        val far = reached(250)
        assertTrue(far.turnRound)
        assertNull("250 m on: no \"dann gleich\"", far.then)
        turnRoundIsSaidBeforeTheTurnBehindIt()
    }

    /** A right [backM] m behind the turning back at 400 m, a phone's delays, one fix a second; [heading] = the way ridden at a place. */
    private fun shortSpur(backM: Int, v: Double, reachedAt: Double? = null, heading: (Double) -> Double? = { if (it < 400) 0.0 else if (it < 400 + backM) 180.0 else 270.0 }): List<Pair<Double, Phrase>> {
        val m = 0.0000089932
        val l = (0..400 step 5).map { GeoPoint(46.0 + it * m, 11.0) } +
            (395 downTo 400 - backM step 5).map { GeoPoint(46.0 + it * m, 11.0, turn = if (it == 400 - backM) JunctionCue.RIGHT else null) } +
            (5..300 step 5).map { GeoPoint(46.0 + (400 - backM) * m, 11.0 - it * m * 1.4396) }
        val stops = if (reachedAt == null) emptyList() else listOf(NavStop(l.first(), 0.0), NavStop(l[80], 400.0, null), NavStop(l.last(), 700.0 + backM))
        val g = VoiceGuide()
        return (0..(600 / v).toInt()).mapNotNull { s ->
            val at = (v * (s - 0.8)).coerceAtLeast(0.0)
            val i = VoiceGuide.Input(s * 1000L, l, 1, at, onRoute = true, speedMps = v, bike = true, stops = stops, headingDeg = heading(at),
                visited = if (reachedAt != null && at >= reachedAt) setOf(0, 1) else setOf(0), fixAgeMs = 800, speechStartMs = 800)
            g.update(i)?.let { v * s to it }
        }.filter { it.second !is Phrase.Start }
    }

    /**
     * `VoiceTimingTest` "Hilden plan" at 15 km/h: the right 11 m behind the turning back had no "now" – no time is left after
     * it, so it is heard at the turning back, at least 2 s before the turn.
     */
    private fun aTurnTooCloseBehindATurningBackHasItsNow() {
        val v = 15 / 3.6
        val now = shortSpur(10, v).last { it.second is Phrase.Junction }
        assertEquals(0.0, (now.second as Phrase.Junction).inM, 0.0)
        assertTrue("$now", now.first > 380 && now.first + v * (0.8 + 0.4 + 2.0) <= 410)
    }

    /** "Bitte umdrehen" came 20–60 m after the turning back, behind the right: it goes first, and only who has turned hears none. */
    private fun turnRoundIsSaidBeforeTheTurnBehindIt() {
        val said = shortSpur(20, 12 / 3.6, reachedAt = 390.0).map { it.second }
        val stop = said[0] as? Phrase.StopReached
        assertTrue("first the stop: $said", stop != null && stop.turnRound && stop.then?.turn == Turn.RIGHT)
        assertEquals(Turn.RIGHT, (said[1] as Phrase.Junction).turn)
        // the stop counted only behind the turning back: the right is said, then "Stopp erreicht." alone
        val late = shortSpur(20, 15 / 3.6, reachedAt = 406.0).map { it.second }
        assertEquals(Turn.RIGHT, (late.first() as Phrase.Junction).turn)
        fun reached(said: List<Phrase>) = said.filterIsInstance<Phrase.StopReached>().single()
        assertTrue("$late", reached(late).let { !it.turnRound && it.then == null })
        // riding on instead of turning round (or no heading known): always told
        for (h in listOf(0.0, 30.0, null)) assertTrue("heading $h", reached(shortSpur(20, 15 / 3.6, reachedAt = 406.0) { h }.map { it.second }).turnRound)
        standingAtTheStopTheHeadingIsNoise()
    }

    /** Standing at the stop: the place jumps to and fro over the turning back, the heading any way – "Bitte umdrehen" stays whole. */
    private fun standingAtTheStopTheHeadingIsNoise() {
        val m = 0.0000089932
        val l = (0..400 step 5).map { GeoPoint(46.0 + it * m, 11.0) } +
            (395 downTo 320 step 5).map { GeoPoint(46.0 + it * m, 11.0, turn = if (it == 320) JunctionCue.RIGHT else null) } +
            (5..300 step 5).map { GeoPoint(46.0 + 320 * m, 11.0 - it * m * 1.4396) }
        val stops = listOf(NavStop(l.first(), 0.0), NavStop(l[80], 400.0, null), NavStop(l.last(), 780.0))
        for (seed in 1..20) for (speed in listOf(0.3, null)) {
            val r = kotlin.random.Random(seed)
            val g = VoiceGuide()
            // rides up to the stop, then stands there
            val said = (0..60).mapNotNull { s ->
                val stands = s >= 40
                g.update(VoiceGuide.Input(s * 1000L, l, 1, if (stands) r.nextDouble(398.0, 415.0) else 200.0 + s * 5, onRoute = true,
                    speedMps = if (stands) speed else 5.0, bike = true, stops = stops, visited = if (s >= 42) setOf(0, 1) else setOf(0),
                    headingDeg = if (stands) r.nextDouble(0.0, 360.0) else 0.0))
            }
            val stop = said.filterIsInstance<Phrase.StopReached>().single()
            assertTrue("seed $seed, speed $speed: $said", stop.turnRound && stop.then?.turn == Turn.RIGHT)
        }
    }
}
