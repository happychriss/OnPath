package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import com.onpath.app.routing.JunctionShape
import com.onpath.app.routing.JunctionShape.Branch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The crossing announcement (captain 2026-12-09, Developer tools → „Kreuzungen ansagen“, default off): bike "Kreuzung
 * überqueren, dann noch X weiter" only at a road at least as important as the own, never within 100 m of a turn said;
 * on foot "Geradeaus" at a lone side branch, at least 300 m after the last sentence; voice only.
 */
class CrossingCuesTest {
    /** Residential (6) straight across a tertiary road (22). */
    private val bigCrossing = JunctionShape(2f, 6, 6, listOf(Branch(-90f, 22), Branch(88f, 22)))

    /** A straight line north, a point every 10 m; [shapes] = ways at those metres (no turn = BRouter's "continue"), [turns] = turns. */
    private fun line(lengthM: Int, shapes: Map<Int, JunctionShape> = emptyMap(), turns: Map<Int, JunctionCue> = emptyMap()): List<GeoPoint> =
        (0..lengthM step 10).map { m ->
            GeoPoint(46.0 + m * 0.0000089932, 11.0, turn = turns[m],
                shape = shapes[m] ?: turns[m]?.let { JunctionShape(if (it == JunctionCue.LEFT) -90f else 90f, 6, 6, listOf(Branch(0f, 6))) })
        }

    private fun ride(l: List<GeoPoint>, bike: Boolean, speed: Double, on: Boolean = true): List<Pair<Int, Phrase>> {
        val g = VoiceGuide()
        var t = 0L
        return (0..(l.size - 1) * 10 step 5).mapNotNull { m ->
            t += (5_000 / speed).toLong()
            g.update(VoiceGuide.Input(t, l, 1, m.toDouble(), onRoute = true, speedMps = speed, bike = bike, crossings = on))?.let { m to it }
        }
    }

    @Test fun crossingOnlyAtARoadAtLeastAsImportantAsTheOwn() {
        assertTrue(CrossingCues.crossing(bigCrossing))
        // an equal street: yes; a smaller one, a footway, a driveway: no
        assertTrue(CrossingCues.crossing(JunctionShape(0f, 6, 6, listOf(Branch(-90f, 6), Branch(90f, 6)))))
        assertFalse(CrossingCues.crossing(JunctionShape(0f, 22, 22, listOf(Branch(-90f, 6), Branch(90f, 6)))))
        assertFalse(CrossingCues.crossing(JunctionShape(0f, 4, 4, listOf(Branch(-90f, 4), Branch(90f, 4)))))
        // the road only to one side (a T): no; a oneway road (its other arm against us, left out by BRouter) with a way on the other side: yes
        assertFalse(CrossingCues.crossing(JunctionShape(0f, 6, 6, listOf(Branch(90f, 22)))))
        assertTrue(CrossingCues.crossing(JunctionShape(0f, 6, 6, listOf(Branch(90f, 22), Branch(-90f, 6)))))
        // not straight on: a turn, not a crossing
        assertFalse(CrossingCues.crossing(JunctionShape(60f, 6, 6, listOf(Branch(-90f, 22), Branch(150f, 22)))))
    }

    @Test fun bikeSaysTheCrossingWithTheDistanceToTheNextTurn() {
        val l = line(4000, shapes = mapOf(1000 to bigCrossing), turns = mapOf(3000 to JunctionCue.LEFT))
        val said = ride(l, bike = true, speed = 6.0).filter { it.second is Phrase.Crossing }
        assertEquals(1, said.size)
        val c = said.single().second as Phrase.Crossing
        assertEquals(2000.0, c.thenM, 1.0)
        assertEquals(1000.0, c.atM!!, 1.0)
        // said before it, ~8 s ahead
        assertTrue("said at ${said.single().first}", said.single().first in 930..990)
        // no vibration: the junction cues know only the turn
        val cues = JunctionCues().apply { bike = true }
        assertNull((0..2500 step 5).firstNotNullOfOrNull { cues.update(l, 1, it.toDouble(), true, 6.0) })
    }

    @Test fun offByDefault() {
        val l = line(4000, shapes = mapOf(1000 to bigCrossing), turns = mapOf(3000 to JunctionCue.LEFT))
        assertTrue(ride(l, bike = true, speed = 6.0, on = false).none { it.second is Phrase.Crossing })
        assertTrue(ride(line(2000, shapes = mapOf(1000 to bigCrossing)), bike = true, speed = 6.0).none { it.second is Phrase.StraightOn })
    }

    @Test fun quietWithin100mOfATurnSaid() {
        // 80 m before a left and 80 m after a right: nothing; 150 m after it: said
        val l = line(3000, shapes = mapOf(920 to bigCrossing, 1580 to bigCrossing, 1650 to bigCrossing),
            turns = mapOf(1000 to JunctionCue.LEFT, 1500 to JunctionCue.RIGHT))
        val at = ride(l, bike = true, speed = 6.0).mapNotNull { (it.second as? Phrase.Crossing)?.atM?.let { Math.round(it).toInt() } }
        assertEquals(listOf(1650), at)
    }

    @Test fun onFootStraightOnAtALoneBranchAfter300m() {
        val branch = JunctionShape(3f, 4, 4, listOf(Branch(70f, 4)))
        // 1000 m: lone; 1100 m: 100 m after the one said; 1600/1630: two junctions close – not lone; 2000 m: said
        val l = line(2600, shapes = mapOf(1000 to branch, 1100 to branch, 1600 to branch, 1630 to branch, 2000 to branch))
        val said = ride(l, bike = false, speed = 1.3).filter { it.second is Phrase.StraightOn }
        assertEquals(listOf(1000, 2000), said.map { (it.second as Phrase.StraightOn).atM!!.let { Math.round(it).toInt() } })
        // heard before the branch
        assertTrue(said.all { it.first in ((it.second as Phrase.StraightOn).atM!!.let { Math.round(it).toInt() } - 20)..(it.second as Phrase.StraightOn).atM!!.let { Math.round(it).toInt() } })
    }

    @Test fun onFootNotWithin300mOfTheLastSentence() {
        val branch = JunctionShape(-5f, 4, 4, listOf(Branch(-80f, 4)))
        // the start sentence is said at 0 m: a branch at 200 m is too close to it
        val l = line(1500, shapes = mapOf(200 to branch, 700 to branch))
        val at = ride(l, bike = false, speed = 1.3).mapNotNull { (it.second as? Phrase.StraightOn)?.atM?.let { Math.round(it).toInt() } }
        assertEquals(listOf(700), at)
    }

    @Test fun brouterContinueHintKeepsItsWaysWithoutATurn() {
        val pts = MutableList(5) { GeoPoint(46.0 + it * 0.0001, 11.0) }
        // { index, cmd C = 1, angle, exit, goodAngle, inPrio, outPrio, n, (angle, prio, wrongWay, cost) × n }
        JunctionCue.apply(pts, arrayOf(doubleArrayOf(2.0, 1.0, 2.0, 0.0, 2.0, 6.0, 6.0, 2.0, -90.0, 22.0, 0.0, 1.0, 88.0, 22.0, 0.0, 1.0)))
        assertNull(pts[2].turn)
        assertTrue(CrossingCues.crossing(pts[2].shape!!))
    }

    /**
     * Chriss 2026-12-10 (Hilden, a divided road): BRouter's hint where the route goes straight across a carriageway that
     * is a oneway – its arm with the traffic on one side, the same road's arm against us on the other (row from the real
     * route: 17°, own 24, arms −96° class 26 against us, 82° class 26). That is a crossing. A T-junction whose side street
     * is a oneway shows that one arm and nothing on the other side: no crossing (captain: texts state facts).
     */
    @Test fun aDividedRoadIsACrossingATeeWithAOnewaySideStreetIsNot() {
        val divided = MutableList(30) { GeoPoint(46.0 + it * 0.0001, 11.0) }
        JunctionCue.apply(divided, arrayOf(doubleArrayOf(22.0, 1.0, 16.98, 0.0, 16.98, 24.0, 24.0, 2.0,
            -96.08, 26.0, 1.0, 103.95, 82.27, 26.0, 0.0, 3.95)))
        assertTrue("the divided road: a crossing", CrossingCues.crossing(divided[22].shape!!))
        // the arm against us is no way one could take: the bike's cue rule never sees it
        assertEquals(listOf(Branch(82.27f, 26)), divided[22].shape!!.others)
        val tee = MutableList(30) { GeoPoint(46.0 + it * 0.0001, 11.0) }
        // a oneway side street to the right with us; nothing to the left
        JunctionCue.apply(tee, arrayOf(doubleArrayOf(22.0, 1.0, 2.0, 0.0, 2.0, 24.0, 24.0, 1.0, 85.0, 26.0, 0.0, 3.95)))
        assertFalse("a T with a oneway side street: no crossing", CrossingCues.crossing(tee[22].shape!!))
        // the side street against us (only its wrong-way arm there): no crossing either
        val teeAgainst = MutableList(30) { GeoPoint(46.0 + it * 0.0001, 11.0) }
        JunctionCue.apply(teeAgainst, arrayOf(doubleArrayOf(22.0, 1.0, 2.0, 0.0, 2.0, 24.0, 24.0, 1.0, -88.0, 26.0, 1.0, 103.95)))
        assertFalse(teeAgainst[22].shape?.let { CrossingCues.crossing(it) } ?: false)
        // kept through the stored form (navigation session, the phone's leg store)
        val shape = divided[22].shape!!
        val back = JunctionShape.decode(shape.encode())!!
        assertEquals(shape.encode(), back.encode())
        assertTrue(CrossingCues.crossing(back))
    }

    @Test fun sentences() {
        val saved = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Kreuzung überqueren, dann noch 2 Kilometer weiter.", VoiceText.of(Phrase.Crossing(2140.0)))
            assertEquals("Kreuzung überqueren, dann noch 300 Meter weiter.", VoiceText.of(Phrase.Crossing(320.0)))
            assertEquals("Geradeaus.", VoiceText.of(Phrase.StraightOn()))
        } finally { java.util.Locale.setDefault(java.util.Locale.US) }
        try {
            assertEquals("Cross the junction, then 2 kilometers on.", VoiceText.of(Phrase.Crossing(2140.0)))
            assertEquals("Straight on.", VoiceText.of(Phrase.StraightOn()))
        } finally { java.util.Locale.setDefault(saved) }
    }
}
