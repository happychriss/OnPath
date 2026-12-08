package com.onpath.web

import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayEnd
import com.onpath.app.routing.DayEndKind
import com.onpath.app.routing.DayRowText
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The planner's multi-day tour calls (WebDays.kt, multi-day tours stages 2 + 3): the page's tour text round trip, the
 * plan code carries it, the rules that need no routed line, a pasted hotel link.
 */
class WebDaysTest {
    private val pts = "46.600000,11.200000;46.650000,11.200000;46.700000,11.200000;46.750000,11.200000"
    private val tour = "d\t4\nl\t360\t1200\nn\t1\tO\nn\t2\tH\tGasthof Krone\tVia Roma 3\\t1\thttps://www.booking.com/hotel/it/krone.html\nt\tTwo\\nlines"

    @Test fun theTourTextRoundTripsThroughThePlanCode() {
        val code = WebDays.planCode(pts, "BIKE_TOURING", 2, "", "2\tGasthof Krone", "München – Venedig", tour)
        val back = PlanCode.decode(code)!!
        assertEquals(4, back.days)
        assertEquals(360, back.limits.maxTimeMin); assertEquals(1200, back.limits.maxAscentM)
        assertEquals(false, back.nights[1]!!.isHotel)
        assertEquals("Gasthof Krone", back.nights[2]!!.hotel!!.name)
        assertTrue(back.nights[2]!!.hotel!!.address!!.startsWith("Via Roma 3"))
        assertTrue(back.nights[2]!!.hotel!!.link!!.contains("booking.com"))
        assertEquals("Two\nlines", back.description)
        val json = Engine.planParse("p=$code")
        assertTrue(json, json.contains("\"tour\":{\"days\":4,\"limits\":{\"timeMin\":360,\"ascentM\":1200}"))
        assertTrue(json, json.contains("\"2\":{\"hotel\":{\"name\":\"Gasthof Krone\""))
        // a normal plan: no tour
        assertTrue(Engine.planParse("p=" + WebDays.planCode(pts, "HIKE", 2, "", "", "", "")).contains("\"tour\":null,"))
    }

    /**
     * Captain 2026-12-05 (live: „Gesamte Reise 33,5 km“ over „Gesamt 33,4 km“, M4 „236 km“ / „236,3 km“): the head and the
     * total row say the same – both the sum of the days along the line, never BRouter's own length beside it; the app's
     * one format (Format.distance).
     */
    @Test fun theHeadAndTheTotalRowSayTheSameNumbers() {
        // German for this test only – the language is global in the engine: the next tests (in any order) read English again
        val locale = java.util.Locale.getDefault(); val lang = com.onpath.strings.Txt.language()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        com.onpath.strings.Txt.setLanguage("de")
        try {
            for (km in listOf(33.47, 236.3)) {
                val n = 40
                val line = (0..n).map { k -> GeoPoint(46.6 + k * km / n / 111.2, 11.2, 300.0 + (k % 3) * 7) }
                val l = DayLine.of(line, Activity.BIKE_TOURING)
                val days = listOf(com.onpath.app.routing.TourDay(1, 0.0, l.distM[n / 3], l.distM[n / 3], l.upM[n / 3], l.downM[n / 3], l.timeS[n / 3], null, emptySet()),
                    com.onpath.app.routing.TourDay(2, l.distM[n / 3], l.distM[n], l.distM[n] - l.distM[n / 3], l.upM[n] - l.upM[n / 3], l.downM[n] - l.downM[n / 3], l.timeS[n] - l.timeS[n / 3], null, emptySet()))
                val total = com.onpath.app.routing.DayTable.total(days)
                val whole = WebDays.wholeTrip(l, days)
                assertTrue("$whole / ${total.km}", whole.startsWith(total.km + " · "))
                assertTrue("$whole / ${total.up}", whole.contains(total.up.replace("↑ ", "↑ ")))
                // the time too: the sum of the shown days, as the total row (PlannedNumbers.trip) – it adds up
                assertTrue("$whole / ${total.time}", whole.contains(" · " + total.time))
                assertEquals(if (km > 100) "${Math.round(l.distM[n] / 1000)} km" else com.onpath.app.data.Format.distance(l.distM[n]), total.km)
            }
        } finally {
            java.util.Locale.setDefault(locale); com.onpath.strings.Txt.setLanguage(lang)
        }
    }

    @Test fun brokenTourLinesAreLeftOut() {
        val t = WebDays.parseTour("d\tx\nn\tq\tO\nzz\nl\t-5\t300")
        assertNull(t.days); assertTrue(t.nights.isEmpty()); assertNull(t.limits.maxTimeMin); assertEquals(300, t.limits.maxAscentM)
    }

    @Test fun rulesWithoutALine() {
        val start = WebDays.rule("start", pts, "BIKE_TOURING", 2, "", "", "", 3, 0.0, 0.0, "")
        assertTrue(start, start.contains("\"tour\":{\"days\":3"))
        val t3 = "d\t3\nn\t1\tO\nn\t2\tO"
        // − with no grey proposal left: not possible (R5)
        assertEquals("null", WebDays.rule("setDays", pts, "BIKE_TOURING", 2, "", "", t3, 2, 0.0, 0.0, ""))
        assertTrue(WebDays.rule("setDays", pts, "BIKE_TOURING", 2, "", "", t3, 5, 0.0, 0.0, "").contains("\"days\":5"))
        val removed = WebDays.rule("removeNight", pts, "BIKE_TOURING", 2, "", "", t3, 1, 0.0, 0.0, "")
        assertTrue(removed, removed.contains("\"nights\":{\"2\":{\"hotel\":null}}"))
        // R6: a point put in before the marks – they follow their points
        val after = "46.600000,11.200000;46.620000,11.210000;46.650000,11.200000;46.700000,11.200000;46.750000,11.200000"
        val moved = WebDays.rule("afterEdit", pts, "BIKE_TOURING", 2, "", "", t3, 0, 0.0, 0.0, after)
        assertTrue(moved, moved.contains("\"nights\":{\"2\":{\"hotel\":null},\"3\":{\"hotel\":null}}"))
        // nothing routed: the rules that need the line say "null"
        assertEquals("null", WebDays.rule("addNight", "46.1,11.1;46.2,11.1", "HIKE", 2, "", "", t3, 0, 46.15, 11.1, ""))
        // a plan point's „Übernachtung hier“: never the start, the finish or a point with a mark; else needs the line
        for (n in listOf(0, 3, 1, 2)) assertEquals("null", WebDays.rule("addNightAt", pts, "BIKE_TOURING", 2, "", "", t3, n, 0.0, 0.0, ""))
        assertEquals("{\"routed\":false}", WebDays.view("46.1,11.1;46.2,11.1", "HIKE", 2, "", "", t3))
    }

    /**
     * „Als Übernachtung“ for a found place / POI (owner 2026-11-26 22:56, replacing „Hotel für diese Tour“): the place goes
     * in where a stop fits and becomes a night (the shared PlanDays.nightAtPlace) – a lodging with its hotel (green bed),
     * else a blue moon; N stays while a grey proposal goes, else N + 1. No routed line needed.
     */
    @Test fun aPlaceBecomesANightWhereItIsPutIn() {
        fun rule(tour: String, stop: Int, lat: Double, lon: Double, text: String) =
            WebDays.rule("placeNight", pts, "BIKE_TOURING", 2, "", "", tour, stop, lat, lon, text)
        val hotel = "Gasthof Linde\tDorfstr. 1\t\tguest_house"
        val inn = "Aussichtspunkt\t\t\tviewpoint"
        // near a grey proposal (3 days, no night yet): a hotel between ① and ② – the grey one goes, N stays
        val near = rule("d\t3", 1, 46.625, 11.21, hotel)
        assertTrue(near, near.contains("\"points\":[[46.600000,11.200000],[46.625000,11.210000],[46.650000,11.200000]"))
        assertTrue(near, near.contains("\"pinned\":[1]") && near.contains("\"1\":\"Gasthof Linde\""))
        assertTrue(near, near.contains("\"tour\":{\"days\":3") && near.contains("\"nights\":{\"1\":{\"hotel\":{\"name\":\"Gasthof Linde\""))
        assertTrue(near, near.contains("\"dayAdded\":false") && near.contains("\"index\":1"))
        // not a lodging: a blue moon (no hotel)
        val moon = rule("d\t3", 1, 46.625, 11.21, inn)
        assertTrue(moon, moon.contains("\"nights\":{\"1\":{\"hotel\":null}}") && moon.contains("\"days\":3"))
        assertTrue(moon, moon.contains("\"pinned\":[1]") && moon.contains("\"1\":\"Aussichtspunkt\""))
        // between two nights (no grey left): the later night follows its point, N + 1
        val t3 = "d\t3\nn\t1\tO\nn\t2\tO"
        val between = rule(t3, 2, 46.675, 11.21, hotel)
        assertTrue(between, between.contains("\"days\":4") && between.contains("\"dayAdded\":true"))
        assertTrue(between, between.contains("\"nights\":{\"1\":{\"hotel\":null},\"2\":{\"hotel\":{\"name\":\"Gasthof Linde\"") && between.contains("\"3\":{\"hotel\":null}"))
        // before the first night and after the last one
        val before = rule(t3, 1, 46.62, 11.21, inn)
        assertTrue(before, before.contains("\"nights\":{\"1\":{\"hotel\":null},\"2\":{\"hotel\":null},\"3\":{\"hotel\":null}}"))
        val after = rule(t3, 3, 46.73, 11.21, hotel)
        assertTrue(after, after.contains("\"points\":[[46.600000,11.200000],[46.650000,11.200000],[46.700000,11.200000],[46.730000,11.210000],[46.750000,11.200000]]"))
        assertTrue(after, after.contains("\"3\":{\"hotel\":{\"name\":\"Gasthof Linde\"") && after.contains("\"index\":3"))
        // the place IS a night already: nothing changes (its own menu has „Hotel hinterlegen“ / „Übernachtung entfernen“)
        assertEquals("null", rule(t3, 2, 46.65, 11.2, hotel))
        // a plan point there without a mark takes the night
        val onPoint = rule("d\t3", 2, 46.65, 11.2, hotel)
        assertTrue(onPoint, onPoint.contains("\"points\":[[46.600000,11.200000],[46.650000,11.200000],[46.700000,11.200000],[46.750000,11.200000]]") && onPoint.contains("\"index\":1"))
        assertEquals("null", rule(t3, 2, 46.65, 11.2, inn))
        assertEquals("null", rule("d\t3\nn\t1\tH\tKrone\t\t", 2, 46.65, 11.2, hotel))
        assertEquals("null", rule(t3, 1, 46.6, 11.2, hotel))
        assertEquals("null", rule(t3, 0, 46.55, 11.2, hotel))
        assertEquals("null", rule(t3, 4, 46.8, 11.2, hotel))
    }

    /**
     * The day rows' grey „von – nach“ (owner 2026-11-21, variant A): raw names only, both ends or no line. A grey
     * proposal with no place near it is unknown – it never borrows the finish's name (a first draft did).
     */
    @Test fun theDayRowsPlacesAreRawNamesAndOnlyWhenBothEndsAreKnown() {
        val g = { la: Double -> GeoPoint(la, 11.2) }
        val plan = SharedPlan(listOf(g(46.6), g(46.65), g(46.7), g(46.75)), Activity.HIKE, 2, emptySet(),
            mapOf(0 to "Lermoos", 3 to "Biberwier"), null, 4, com.onpath.app.routing.DayLimits.NONE,
            mapOf(1 to NightMark(Hotel("Gasthof Krone", null, null)), 2 to NightMark.OVERNIGHT), null)
        val hotel = DayEnd(DayEndKind.HOTEL, 5000.0, 10, g(46.65), 1)
        val blue = DayEnd(DayEndKind.OVERNIGHT, 10000.0, 20, g(46.7), 2)
        val grey = DayEnd(DayEndKind.PROPOSAL, 12000.0, 25, GeoPoint(46.72, 11.2), null)
        val near = { q: GeoPoint -> if (q.lat == 46.7) "Ehrwald" else null }
        val rows = WebDays.rowPlaces(plan, listOf(hotel, blue, grey, null), plan.points.first(), plan.points.last(), near)
        assertEquals(DayRowText.places("Lermoos", "Gasthof Krone", false, true), rows[0])
        assertEquals("a point with no name of its own: the place near it", DayRowText.places("Gasthof Krone", "Ehrwald", true, false), rows[1])
        assertNull("a grey proposal with no place: unknown, no second line (not the finish's name)", rows[2])
        assertNull(rows[3])
        // no names anywhere: no line, never „Start“ / „Ziel“ or a km position
        val bare = WebDays.rowPlaces(plan.copy(names = emptyMap(), nights = emptyMap()), listOf(blue, null), plan.points.first(), plan.points.last()) { null }
        assertEquals(listOf(null, null), bare)
        // a blank name falls through to the next source
        val blank = WebDays.rowPlaces(plan.copy(names = mapOf(0 to "  ", 3 to "Biberwier")), listOf(null), plan.points.first(), plan.points.last()) { "Garmisch" }
        assertEquals(DayRowText.places("Garmisch", "Biberwier"), blank[0])
        // a hotel at the day's only known end (owner 2026-11-21): „ab Gasthof Krone“, as the app's isHotel
        val fromHotel = WebDays.rowPlaces(plan, listOf(hotel, grey, null), plan.points.first(), plan.points.last()) { null }
        assertEquals(DayRowText.places("Gasthof Krone", null, true, false), fromHotel[1])
        assertTrue("„ab …“ is a line, not nothing", fromHotel[1] != null && fromHotel[1]!!.contains("Gasthof Krone"))
    }

    @Test fun aPastedHotelLink() {
        val g = WebDays.hotelText("Gasthof Krone\nhttps://www.google.com/maps/place/Gasthof+Krone/@47.0281,11.4962,17z")
        assertTrue(g, g.contains("\"lat\":47.0281") && g.contains("\"lon\":11.4962") && g.contains("\"name\":\"Gasthof Krone\""))
        val b = WebDays.hotelText("https://www.booking.com/hotel/it/gasthof-krone-matrei.de.html?aid=1")
        assertTrue(b, b.contains("\"lat\":null") && b.contains("\"search\":\"Gasthof Krone Matrei\"") && b.contains("booking.com"))
        val a = WebDays.hotelText("Via Roma 3, 39012 Meran")
        assertTrue(a, a.contains("\"search\":\"Via Roma 3, 39012 Meran\""))
        assertEquals("null", WebDays.hotelText("   "))
    }

    /**
     * The owner's Rhine tour (2026-11-20: a grey moon between Heidelberg and the next blue one, „eigentlich sollte der
     * jetzt ja weg sein“): 4 days and two nights set leave one grey proposal – the shared rule (R1: N stays, a grey one
     * goes) spreads it into the longest stretch, here between the two blue moons. Only "−" (R5) takes it away, so the
     * planner says on every day end which day of how many ends there.
     */
    @Test fun aGreyBetweenTwoSetNightsIsTheDayCountsLeftoverNight() {
        // a straight 190 km northwards, 3 min per km: start (km 0), Heidelberg (30), Mainz (120), Koblenz (190)
        val pts = (0..190).map { GeoPoint(49.2 + it * 0.009, 8.6) }
        val line = DayLine(pts, DoubleArray(191) { it * 1000.0 }, DoubleArray(191), DoubleArray(191), DoubleArray(191) { it * 180.0 })
        val at = intArrayOf(0, 30, 120, 190)
        val plan = PlanDays.start(SharedPlan(at.map { pts[it] }, Activity.BIKE_TOURING), 4)
        fun greys(p: SharedPlan) = PlanDays.of(line, at, p.days!!, p.limits, p.nights).proposals
        assertEquals(3, greys(plan).size)
        val heidelberg = PlanDays.addNight(plan, pts, at, 30).plan
        val mainz = PlanDays.addNight(heidelberg, pts, at, 120)
        assertFalse(mainz.dayAdded)
        assertEquals(4, mainz.plan.days)
        val left = greys(mainz.plan)
        assertEquals("N − 1 − 2 nights = one grey left", 1, left.size)
        assertTrue("in the longest stretch, Heidelberg – Mainz: ${left[0].lineIndex}", left[0].lineIndex in 31..119)
        val ends = PlanDays.of(line, at, 4, mainz.plan.limits, mainz.plan.nights).days.mapNotNull { it.end?.kind }
        assertEquals(listOf(DayEndKind.OVERNIGHT, DayEndKind.PROPOSAL, DayEndKind.OVERNIGHT), ends)
        // "−" takes exactly that grey one away; then no "−" is left
        assertTrue(PlanDays.canRemoveDay(mainz.plan))
        val three = PlanDays.setDays(mainz.plan, 3)!!
        assertTrue(greys(three).isEmpty())
        assertFalse(PlanDays.canRemoveDay(three))
        // the same tour started with 3 days: the second night takes the last grey one, none stays
        val started3 = PlanDays.start(SharedPlan(at.map { pts[it] }, Activity.BIKE_TOURING), 3)
        val both = PlanDays.addNight(PlanDays.addNight(started3, pts, at, 30).plan, pts, at, 120).plan
        assertEquals(3, both.days)
        assertTrue(greys(both).isEmpty())
    }

    /** A trip's time is the sum of its shown days (13 + 16 = 29 min, never the whole line's 30) – head and „Gesamt“ alike. */
    @Test fun aTripsTimeIsTheSumOfItsShownDays() {
        val n = 40
        val line = (0..n).map { k -> GeoPoint(46.6 + k * 0.0002, 11.2, 300.0) }
        val l = DayLine.of(line, Activity.HIKE)
        val d1 = com.onpath.app.routing.TourDay(1, 0.0, 1.0, 1.0, 0.0, 0.0, 13 * 60.0 + 20, null, emptySet())
        val d2 = com.onpath.app.routing.TourDay(2, 1.0, 2.0, 1.0, 0.0, 0.0, 16 * 60.0 + 20, null, emptySet())
        val whole = WebDays.wholeTrip(l, listOf(d1, d2))
        assertTrue(whole, whole.contains(" · " + com.onpath.app.routing.PlannedNumbers.shown(29 * 60.0) + " · "))
    }
}
