package com.onpath.app.routing

import com.onpath.app.debug.Problems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Tag 11, the day numbers per day (captain 2026-12-05 „the day is the unit“): derived, never content; each day's entry
 * belongs to that day's key ([PlanCode.dayKeys]) – a day whose places changed loses only its own. Tag 10 (bound to the
 * whole trip, 2026-12-04) is neither written nor read.
 */
class PlanCodeDayFactsTest {
    private val pts = listOf(GeoPoint(47.0, 11.0), GeoPoint(47.1, 11.1), GeoPoint(47.2, 11.2), GeoPoint(47.3, 11.3))
    private val ends = listOf(OpenEnd(0, 47.05432, 11.05123), OpenEnd(2, 47.25, 11.25))
    private val facts = listOf(DayFacts(61_234, 812, 640, 14_400), null, DayFacts(48_000, 120, 900, 10_800), DayFacts(1, 0, 0, 60))
    // days: 1 = p0 → end 1, 2 = end 1 → p1 (blue), 3 = p1 → p2 → end 2, 4 = end 2 → p3
    private val plan = SharedPlan(pts, Activity.BIKE_TOURING, days = 4, nights = mapOf(1 to NightMark.OVERNIGHT),
        trails = MarkedTrails.MORE, openEnds = ends, title = "MV", dayFacts = facts)
    /** Day 3 changed: its inner point moved. */
    private val day3Moved = plan.copy(points = pts.take(2) + GeoPoint(47.21, 11.2) + pts[3], dayFacts = null)

    @Before fun clean() = Problems.clear()

    private fun warnings() = Problems.snapshot().filter { it.level >= Problems.Level.WARN }

    @Test fun theNumbersSurviveTheRoundTripAndTheCodeIsStable() {
        val got = PlanCode.decode(PlanCode.encode(plan))!!
        assertEquals(facts, got.dayFacts)
        assertEquals("the same code again (no sync ping-pong)", PlanCode.encode(plan), PlanCode.encode(got))
    }

    /** An app that knows tags up to 9 or 10 (0.18.19, the deployed planner) skips tag 11 silently. */
    @Test fun anOlderAppReadsTheNewCodeAsBeforeWithoutAWarning() {
        for (known in listOf(9, 10)) {
            val old = PlanCode.decode(PlanCode.encode(plan), knownTags = known)!!
            assertNull(old.dayFacts)
            assertEquals(plan.copy(dayFacts = null), old)
        }
        assertEquals("no WARN for the new tag", emptyList<Problems.Entry>(), warnings())
    }

    /** Tag 10 (2026-12-04): neither read nor written any more – an old code just loses its numbers, silently. */
    @Test fun tagTenIsSkippedSilentlyAndStripped() {
        val bare = PlanCode.encode(plan.copy(dayFacts = null))
        val withTen = glue(bare, byteArrayOf(10, 3, 1, 0, 0))
        val got = PlanCode.decode(withTen)!!
        assertNull(got.dayFacts)
        assertEquals(plan.copy(dayFacts = null), got)
        assertEquals("never written again", bare, PlanCode.encode(got))
        assertEquals(bare, PlanCode.withoutDerived(withTen))
        assertEquals(emptyList<Problems.Entry>(), warnings())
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

    /** A rename, a point name, a description: every day keeps its numbers. */
    @Test fun carryDerivedPassesEveryDayOnWhenOnlyNamesChanged() {
        val withNumbers = PlanCode.encode(plan)
        val renamed = PlanCode.encode(plan.copy(title = "Renamed on the phone", names = mapOf(2 to "Hof"), description = "x", dayFacts = null))
        assertEquals(facts, PlanCode.decode(PlanCode.carryDerived(renamed, withNumbers))!!.dayFacts)
        assertEquals(renamed, PlanCode.carryDerived(renamed, null))
        val ownNumbers = PlanCode.encode(plan.copy(dayFacts = facts.reversed()))
        assertEquals("a code with numbers of its own keeps them", ownNumbers, PlanCode.carryDerived(ownNumbers, withNumbers))
    }

    /** Neighbours keep their key and their entries; the changed day loses only its own (flag 0). */
    @Test fun carryDerivedPassesTheNumbersOnDayByDay() {
        val got = PlanCode.decode(PlanCode.carryDerived(PlanCode.encode(day3Moved), PlanCode.encode(plan)))!!
        assertEquals(listOf(facts[0], null, null, facts[3]), got.dayFacts)
        val otherActivity = PlanCode.encode(plan.copy(activity = Activity.EBIKE, dayFacts = null))
        assertEquals("every day changed: nothing to pass on", otherActivity, PlanCode.carryDerived(otherActivity, PlanCode.encode(plan)))
    }

    /** grey → blue (the write-back, owner 09:45): the end of day 3 turned into a plan point with a night mark – N equal, tag 9 − 1 here. */
    @Test fun aGreyEndTurnedBlueKeepsEveryDaysNumbers() {
        val blue = plan.copy(points = pts.take(3) + GeoPoint(ends[1].lat, ends[1].lon) + pts[3],
            nights = mapOf(1 to NightMark.OVERNIGHT, 3 to NightMark.OVERNIGHT), openEnds = ends.take(1), dayFacts = null)
        assertEquals(PlanCode.dayKeys(PlanCode.encode(plan)), PlanCode.dayKeys(PlanCode.encode(blue)))
        assertEquals(facts, PlanCode.decode(PlanCode.carryDerived(PlanCode.encode(blue), PlanCode.encode(plan)))!!.dayFacts)
    }

    /** Numbers written for another plan: only the days that are the same places take theirs. */
    @Test fun numbersOfAnotherPlanCountOnlyForTheSameDays() {
        val a = PlanCode.encode(plan)
        val b = PlanCode.encode(day3Moved)
        val glued = glue(b, tagField(a))
        assertEquals(listOf(facts[0], null, null, facts[3]), PlanCode.decode(glued)!!.dayFacts)
        val otherProfile = PlanCode.encode(plan.copy(activity = Activity.MTB, dayFacts = null))
        assertNull(PlanCode.decode(glue(otherProfile, tagField(a)))!!.dayFacts)
        assertEquals("the plan itself still reads", PlanCode.decode(b)!!.points, PlanCode.decode(glued)!!.points)
    }

    @Test fun damagedNumbersLeaveThePlan() {
        val bare = PlanCode.encode(plan.copy(dayFacts = null))
        // tag 11 with a wrong format, cut off, too many entries, and with a bad flag
        for (payload in listOf(byteArrayOf(2), byteArrayOf(1), byteArrayOf(1, 100), byteArrayOf(1, 1, 5, 7))) {
            val got = PlanCode.decode(glue(bare, byteArrayOf(11, payload.size.toByte()) + payload))!!
            assertNull(got.dayFacts)
            assertEquals(4, got.days)
        }
    }

    /** The exact bytes of tag 11 (for the planner's writer): format, count, then key + flag (+ 4 numbers) per day. */
    @Test fun theLayoutOfTagEleven() {
        val keys = PlanCode.dayKeys(PlanCode.encode(plan))!!
        val field = tagField(PlanCode.encode(plan))
        val expected = java.io.ByteArrayOutputStream().apply {
            fun v(x: Long) { var y = x; while (y >= 0x80) { write(((y and 0x7f) or 0x80).toInt()); y = y ushr 7 }; write(y.toInt()) }
            val body = java.io.ByteArrayOutputStream()
            fun bv(x: Long) { var y = x; while (y >= 0x80) { body.write(((y and 0x7f) or 0x80).toInt()); y = y ushr 7 }; body.write(y.toInt()) }
            bv(1); bv(4)
            for ((k, f) in keys.zip(facts)) {
                bv(k)
                if (f == null) bv(0) else { bv(1); bv(f.distanceM.toLong()); bv(f.ascentM.toLong()); bv(f.descentM.toLong()); bv(f.timeS.toLong()) }
            }
            v(11); v(body.size().toLong()); write(body.toByteArray())
        }.toByteArray()
        assertEquals(expected.toList(), field.toList())
    }

    private fun tagField(code: String): ByteArray {
        val all = b64(code); val bare = b64(PlanCode.withoutDerived(code))
        return all.copyOfRange(bare.size, all.size)
    }

    private fun glue(code: String, field: ByteArray) = enc(b64(code) + field)

    private fun b64(s: String): ByteArray = java.util.Base64.getUrlDecoder().decode(s)
    private fun enc(b: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)

    /**
     * Captain's review 2026-12-05: writer and reader take the same number of days. A trip of more than [PlanCode.MAX_DAYS] days (a
     * night at every stop) was written with its numbers and its overview line, and the reader dropped them whole; now neither is
     * written (said), and numbers for another day count are said as the overview line's are.
     */
    @Test fun writerAndReaderTakeTheSameNumberOfDaysAndAMismatchIsSaid() {
        val many = (0 until 103).map { GeoPoint(47.0 + it * 0.01, 11.0) }
        val long = SharedPlan(many, Activity.BIKE_TOURING, days = PlanCode.MAX_DAYS, nights = (1..101).associateWith { NightMark.OVERNIGHT },
            dayFacts = List(102) { DayFacts(10_000, 10, 10, 2_400) })
        val code = PlanCode.encode(long)
        assertEquals(102, PlanCode.dayKeys(code)!!.size)
        assertNull(PlanCode.decode(code)!!.dayFacts)
        val pieces = many.zipWithNext().map { (a, b) -> listOf(listOf(a, b)) }
        assertNull("no overview line the reader would drop", com.onpath.app.sync.PlanOverview.makeDays(code, pieces))
        val w = warnings().map { it.message }
        assertEquals("nothing written that the reader drops", emptyList<String>(), w.filter { it.contains("ignored") })
        assertEquals(w.toString(), 2, w.count { it.contains("at most ${PlanCode.MAX_DAYS}") })
        Problems.clear()
        PlanCode.encode(plan.copy(dayFacts = facts.take(3)))
        assertEquals(1, warnings().count { it.message.contains("Day numbers not written: 3 for a plan of 4 day(s)") })
    }
}
