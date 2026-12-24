package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wish's one value with − / + (owner 2026-12-13, tester feedback point 3, variant A): „etwa 2 h“ or „etwa 8 km“,
 * „etwa 400 m“, each „egal“ at first – the steps and the span the search uses are this one rule, for app and planner
 * ([SuggestAbout]).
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
        assertArrayEquals(SuggestAbout.hours(0.5), SuggestAbout.hours(0.1), 1e-9)
        assertArrayEquals(SuggestAbout.hours(8.0), SuggestAbout.hours(30.0), 1e-9)
    }

    /** The length (owner 2026-12-13): the time's rule, a quarter either way – at least 1 km. */
    @Test fun lengthSpanIsAQuarterEitherWayAtLeast1Km() {
        assertArrayEquals(doubleArrayOf(6.0, 10.0), SuggestAbout.km(8.0, Activity.HIKE), 1e-9)
        assertArrayEquals(doubleArrayOf(1.0, 3.0), SuggestAbout.km(2.0, Activity.HIKE), 1e-9)
        assertArrayEquals(doubleArrayOf(2.0, 4.0), SuggestAbout.km(3.0, Activity.HIKE), 1e-9)
        assertArrayEquals(doubleArrayOf(26.25, 43.75), SuggestAbout.km(35.0, Activity.BIKE_TOURING), 1e-9)
        assertArrayEquals(doubleArrayOf(3.75, 6.25), SuggestAbout.km(5.0, Activity.MTB), 1e-9)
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
        assertEquals(SuggestAbout.H_MAX, SuggestAbout.stepHours(SuggestAbout.H_MAX, +1), 1e-9)
        assertEquals(9.0, SuggestAbout.stepKm(8.0, +1, Activity.HIKE), 1e-9)
        assertEquals(7.0, SuggestAbout.stepKm(8.0, -1, Activity.HIKE), 1e-9)
        assertEquals("on wheels 5 km a tap", 40.0, SuggestAbout.stepKm(35.0, +1, Activity.EBIKE), 1e-9)
        for (a in Activity.entries) assertEquals(SuggestAbout.kmMax(a), SuggestAbout.stepKm(SuggestAbout.kmMax(a), +1, a), 1e-9)
        assertEquals(450.0, SuggestAbout.stepAscent(400.0, +1), 1e-9)
        assertEquals(SuggestAbout.UP_MAX, SuggestAbout.stepAscent(SuggestAbout.UP_MAX, +1), 1e-9)
    }

    /**
     * At the least time or length − rests (no way round: „egal“ → − → 1,5 h … ½ h → − → „egal“ → − … would turn in a
     * circle while held); the other one set makes it „egal“. The ascent's − from 50 m is „egal“, then „möglichst eben“.
     */
    @Test fun atTheLeastValueMinusRests() {
        assertEquals(SuggestAbout.H_MIN, SuggestAbout.stepHours(SuggestAbout.H_MIN, -1), 0.0)
        for (a in Activity.entries) assertEquals(SuggestAbout.kmMin(a), SuggestAbout.stepKm(SuggestAbout.kmMin(a), -1, a), 0.0)
        assertEquals(0.0, SuggestAbout.stepAscent(50.0, -1), 0.0)
        assertEquals(50.0, SuggestAbout.stepAscent(100.0, -1), 0.0)
    }

    /**
     * − on „egal“ (owner 2026-12-20: „müsste 1,5 Stunden anzeigen“): one step below what is usual – 1,5 h; on foot 7 km,
     * the bikes 30 km, the mountain bikes 20 km.
     */
    @Test fun minusOnEgalIsOneStepBelowTheUsual() {
        assertEquals(1.5, SuggestAbout.stepHours(0.0, -1), 0.0)
        assertEquals(7.0, SuggestAbout.stepKm(0.0, -1, Activity.HIKE), 0.0)
        for (a in listOf(Activity.BIKE_TOURING, Activity.EBIKE, Activity.BIKE_TREKKING)) assertEquals(a.name, 30.0, SuggestAbout.stepKm(0.0, -1, a), 0.0)
        for (a in listOf(Activity.MTB, Activity.EMTB)) assertEquals(a.name, 20.0, SuggestAbout.stepKm(0.0, -1, a), 0.0)
    }

    /** „möglichst eben“ (owner 2026-12-20, card „Minus ab egal“): − on „egal“ goes there, + from there back to „egal“. */
    @Test fun flatIsBelowEgalOnTheAscent() {
        assertEquals(SuggestAbout.FLAT, SuggestAbout.stepAscent(0.0, -1), 0.0)
        assertEquals("the bottom: − rests", SuggestAbout.FLAT, SuggestAbout.stepAscent(SuggestAbout.FLAT, -1), 0.0)
        assertEquals("one step back", 0.0, SuggestAbout.stepAscent(SuggestAbout.FLAT, +1), 0.0)
        assertEquals(50.0, SuggestAbout.stepAscent(0.0, +1), 0.0)
    }

    /** The first + on „egal“ jumps to what is usual: 2 h, on foot 8 km (owner 2026-12-13); about 2 h at each bike's pace. */
    @Test fun theFirstStepFromEgalIsTheUsualValue() {
        assertEquals(2.0, SuggestAbout.stepHours(0.0, +1), 0.0)
        assertEquals(8.0, SuggestAbout.stepKm(0.0, +1, Activity.HIKE), 0.0)
        for (a in listOf(Activity.BIKE_TOURING, Activity.EBIKE, Activity.BIKE_TREKKING)) assertEquals(a.name, 35.0, SuggestAbout.stepKm(0.0, +1, a), 0.0)
        for (a in listOf(Activity.MTB, Activity.EMTB)) assertEquals(a.name, 25.0, SuggestAbout.stepKm(0.0, +1, a), 0.0)
        assertEquals("the ascent counts up from the bottom", 50.0, SuggestAbout.stepAscent(0.0, +1), 0.0)
    }

    /** Another activity keeps the length while its scale is the same, else the length is that activity's usual one. */
    @Test fun anotherActivityKeepsOrResetsTheLength() {
        assertEquals("egal stays egal", 0.0, SuggestAbout.kmFor(0.0, Activity.HIKE, Activity.MTB), 0.0)
        assertEquals(60.0, SuggestAbout.kmFor(60.0, Activity.BIKE_TOURING, Activity.MTB), 0.0)
        assertEquals(25.0, SuggestAbout.kmFor(12.0, Activity.HIKE, Activity.MTB), 0.0)
        assertEquals(8.0, SuggestAbout.kmFor(60.0, Activity.BIKE_TOURING, Activity.HIKE), 0.0)
    }

    /** A search needs a time or a length (owner: „Länge oder Zeit festlegen“); the ascent may be anything. */
    @Test fun validOnlyWithATimeOrALength() {
        assertFalse(SuggestAbout.valid(0.0, 0.0))
        assertTrue(SuggestAbout.valid(2.0, 0.0))
        assertTrue(SuggestAbout.valid(0.0, 8.0))
    }

    private val settings by lazy { SuggestSettings.parse(java.io.File("../tools/suggest-poc/settings.json").readText()) }
    private fun ask(hours: Double, km: Double, ascent: Double) =
        SuggestAsk.about(51.168, 6.9395, Activity.HIKE, 2, hours = hours, km = km, ascent = ascent, ziel = listOf("wasser"))

    @Test fun theAskCarriesTheSpanToTheMethod() {
        val a = ask(2.0, 0.0, 400.0)
        assertArrayEquals(doubleArrayOf(1.5, 2.5), a.hours!!, 1e-9)
        assertNull(a.km)
        assertArrayEquals(arrayOf<Double?>(300.0, 500.0), a.ascent)
        val w = a.wish(settings)
        assertArrayEquals(doubleArrayOf(1.5, 2.5), w.hours, 1e-9)
        assertNull(w.km)
        assertEquals(500.0, w.ascentHi!!, 0.0)
        assertEquals(500.0, Character(w, settings).upCap, 0.0)
    }

    @Test fun aLengthGoesToTheMethodAsALength() {
        val a = ask(0.0, 8.0, 0.0)
        assertNull("no time", a.hours)
        assertArrayEquals(doubleArrayOf(6.0, 10.0), a.km!!, 1e-9)
        val ch = Character(a.wish(settings), settings)
        assertTrue(ch.byKm)
        assertArrayEquals(doubleArrayOf(6.0, 10.0), ch.range, 1e-9)
        assertEquals(6_000.0, ch.minM, 1e-9); assertEquals(10_000.0, ch.maxM, 1e-9)
    }

    @Test fun egalAscentIsNoFilter() {
        assertNull(ask(2.0, 0.0, 0.0).ascent)
        assertEquals(Double.POSITIVE_INFINITY, Character(ask(2.0, 0.0, 0.0).wish(settings), settings).upCap, 0.0)
    }

    /** „möglichst eben“: at most flat_m_per_km (settings.json) of the longest wished way, the flattest first (Score). */
    @Test fun flatIsAHardLimitByTheLength() {
        val a = ask(0.0, 8.0, SuggestAbout.FLAT)
        assertTrue(a.flat); assertNull(a.ascent)
        val ch = Character(a.wish(settings), settings)
        val perKm = settings["form"]["flat_m_per_km"].d
        assertEquals("8 km ± 2 → at most 10 km × $perKm m", SuggestGeo.pyRound(10.0 * perKm, -1), ch.upCap, 0.0)
        assertEquals(0.0, ch.up[0], 0.0)
        val byTime = Character(ask(2.0, 0.0, SuggestAbout.FLAT).wish(settings), settings)
        assertEquals(SuggestGeo.pyRound(byTime.maxM / 1000.0 * perKm, -1), byTime.upCap, 0.0)
        assertFalse("not „egal“", ask(2.0, 0.0, SuggestAbout.FLAT).wish(settings).anyUp)
    }

    @Test fun neitherTimeNorLengthIsNoQuestion() {
        assertThrows(IllegalArgumentException::class.java) { ask(0.0, 0.0, 400.0) }
    }
}
