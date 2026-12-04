package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tag 10, the day numbers (captain 2026-12-04 „route not ready“, night decision): derived, never content; they belong to
 * the points, days, nights, ends, activity, level and trails they were worked out for.
 */
class PlanCodeDayFactsTest {
    private val pts = listOf(GeoPoint(47.0, 11.0), GeoPoint(47.1, 11.1), GeoPoint(47.2, 11.2), GeoPoint(47.3, 11.3))
    private val ends = listOf(OpenEnd(0, 47.05432, 11.05123), OpenEnd(2, 47.25, 11.25))
    private val facts = listOf(DayFacts(61_234, 812, 640, 14_400), null, DayFacts(48_000, 120, 900, 10_800), DayFacts(1, 0, 0, 60))
    private val plan = SharedPlan(pts, Activity.BIKE_TOURING, days = 4, nights = mapOf(1 to NightMark.OVERNIGHT),
        trails = MarkedTrails.MORE, openEnds = ends, title = "MV", dayFacts = facts)

    @Test fun theNumbersSurviveTheRoundTripAndTheCodeIsStable() {
        val got = PlanCode.decode(PlanCode.encode(plan))!!
        assertEquals(facts, got.dayFacts)
        assertEquals("the same code again (no sync ping-pong)", PlanCode.encode(plan), PlanCode.encode(got))
    }

    @Test fun anOlderAppReadsTheNewCodeAsBefore() {
        val old = PlanCode.decode(PlanCode.encode(plan), knownTags = 9)!!
        assertNull(old.dayFacts)
        assertEquals(plan.copy(dayFacts = null), old)
    }

    @Test fun aNewAppReadsAnOldCodeWithoutNumbers() {
        assertNull(PlanCode.decode(PlanCode.encode(plan.copy(dayFacts = null)))!!.dayFacts)
    }

    @Test fun onlyAMultiDayTourWithOneEntryPerDayCarriesThem() {
        val bare = plan.copy(dayFacts = null)
        assertEquals(PlanCode.encode(bare), PlanCode.encode(plan.copy(dayFacts = facts.take(3))))
        val normal = SharedPlan(pts, Activity.HIKE)
        assertEquals(PlanCode.encode(normal), PlanCode.encode(normal.copy(dayFacts = facts)))
    }

    @Test fun withoutDerivedIsTheCodeWithoutNumbers() {
        val bare = PlanCode.encode(plan.copy(dayFacts = null))
        assertNotEquals(bare, PlanCode.encode(plan))
        assertEquals(bare, PlanCode.withoutDerived(PlanCode.encode(plan)))
        assertEquals(bare, PlanCode.withoutDerived(bare))
        assertEquals("not a code: as it is", "x!", PlanCode.withoutDerived("x!"))
    }

    @Test fun theKeyIgnoresNamesTitleAndDescriptionButNotTheLineOrTheDays() {
        val k = PlanCode.contentKey(PlanCode.encode(plan))
        assertEquals(k, PlanCode.contentKey(PlanCode.encode(plan.copy(title = "Other", names = mapOf(1 to "Hof"), description = "x", dayFacts = null))))
        for (other in listOf(
            plan.copy(points = pts.take(3) + GeoPoint(47.31, 11.3)),
            plan.copy(activity = Activity.MTB), plan.copy(sac = 3), plan.copy(trails = MarkedTrails.LESS),
            plan.copy(days = 5, dayFacts = null), plan.copy(nights = emptyMap()), plan.copy(openEnds = ends.take(1)),
        )) assertNotEquals(other.toString(), k, PlanCode.contentKey(PlanCode.encode(other)))
    }

    /** The key in parts: a reader can say WHAT changed (captain 2026-12-04, for the diagnostics export). */
    @Test fun theKeyNamesThePartsThatChanged() {
        val k = PlanCode.contentKey(PlanCode.encode(plan))!!
        fun change(o: SharedPlan) = PlanCode.contentKey(PlanCode.encode(o))!!.changed(k)
        assertEquals("points", change(plan.copy(points = pts.take(3) + GeoPoint(47.31, 11.3), openEnds = ends)))
        assertEquals("profile", change(plan.copy(activity = Activity.MTB)))
        assertEquals("profile", change(plan.copy(trails = MarkedTrails.LESS)))
        assertEquals("days", change(plan.copy(nights = emptyMap())))
        assertEquals("days", change(plan.copy(openEnds = ends.take(1))))
        assertEquals("", change(plan.copy(title = "x", dayFacts = null)))
        assertEquals("the whole code", k.changed(null))
    }

    /** The phone writes its plans itself, without numbers: the stored version's pass on while the line and days stay. */
    @Test fun carryDerivedPassesTheNumbersOnOnlyForTheSameLineAndDays() {
        val withNumbers = PlanCode.encode(plan)
        val renamed = PlanCode.encode(plan.copy(title = "Renamed on the phone", dayFacts = null))
        assertEquals(facts, PlanCode.decode(PlanCode.carryDerived(renamed, withNumbers))!!.dayFacts)
        val moved = PlanCode.encode(plan.copy(points = pts.take(3) + GeoPoint(47.31, 11.3), dayFacts = null))
        assertEquals("a moved point: the numbers are gone (rule 2)", moved, PlanCode.carryDerived(moved, withNumbers))
        val otherActivity = PlanCode.encode(plan.copy(activity = Activity.EBIKE, dayFacts = null))
        assertEquals(otherActivity, PlanCode.carryDerived(otherActivity, withNumbers))
        val ownNumbers = PlanCode.encode(plan.copy(dayFacts = facts.reversed()))
        assertEquals("a code with numbers of its own keeps them", ownNumbers, PlanCode.carryDerived(ownNumbers, withNumbers))
        assertEquals(renamed, PlanCode.carryDerived(renamed, null))
    }

    /** A reader whose plan differs from the one the numbers were written for drops them (a hand-made mismatch). */
    @Test fun numbersOfAnotherPlanAreDropped() {
        val a = PlanCode.encode(plan)
        val b = PlanCode.encode(plan.copy(points = pts.take(3) + GeoPoint(47.31, 11.3), dayFacts = null))
        // b's bytes + a's tag 10 field: the key in it is a's
        val glued = glue(b, tagField(a))
        assertNull(PlanCode.decode(glued)!!.dayFacts)
        assertEquals("the plan itself still reads", PlanCode.decode(b)!!.points, PlanCode.decode(glued)!!.points)
    }

    @Test fun damagedNumbersLeaveThePlan() {
        val bare = PlanCode.encode(plan.copy(dayFacts = null))
        // tag 10 with a wrong format, cut off, and with a bad flag
        for (payload in listOf(byteArrayOf(2), byteArrayOf(1), byteArrayOf(1, 0, 4, 7))) {
            val got = PlanCode.decode(glue(bare, byteArrayOf(10, payload.size.toByte()) + payload))!!
            assertNull(got.dayFacts)
            assertEquals(4, got.days)
        }
    }

    private fun tagField(code: String): ByteArray {
        val all = b64(code); val bare = b64(PlanCode.withoutDerived(code))
        return all.copyOfRange(bare.size, all.size)
    }

    private fun glue(code: String, field: ByteArray) = enc(b64(code) + field)

    private fun b64(s: String): ByteArray = java.util.Base64.getUrlDecoder().decode(s)
    private fun enc(b: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}
