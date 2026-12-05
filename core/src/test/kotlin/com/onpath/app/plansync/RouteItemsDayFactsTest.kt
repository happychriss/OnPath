package com.onpath.app.plansync

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PlanOverview
import com.onpath.app.sync.SyncItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone's reader of the planner's day numbers (plan code tag 11) and overview line (sync item field 13) – captain
 * 2026-12-05 „the day is the unit“: a synced trip keeps both only together, each day's only while that day is still the same
 * places; missing information = exactly today's way (the points as the line, routed on the phone).
 */
class RouteItemsDayFactsTest {
    private val a = GeoPoint(48.13682, 11.57492)
    private val b = GeoPoint(48.81121, 10.64298)
    private val c = GeoPoint(49.25242, 10.24263)
    private val d = GeoPoint(49.60573, 9.64482)
    private val facts = listOf(DayFacts(92_000, 410, 380, 19_800), DayFacts(81_500, 620, 590, 21_000), DayFacts(77_000, 300, 350, 17_000))
    private val trip = SharedPlan(listOf(a, b, c, d), Activity.BIKE_TOURING, 2, pinned = setOf(1), names = mapOf(0 to "München", 3 to "Würzburg"),
        days = 3, limits = DayLimits(maxTimeMin = 360, maxAscentM = 500), nights = mapOf(2 to NightMark.OVERNIGHT),
        openEnds = listOf(OpenEnd(0, 48.5, 11.1)), trails = 1, dayFacts = facts)
    private val code = PlanCode.encode(trip)
    // per day: a → end, end → b (a gap b → c: no route there), c → d
    private val segs = listOf(listOf(listOf(a, GeoPoint(48.5, 11.1))), listOf(listOf(GeoPoint(48.5, 11.1), b)), listOf(listOf(c, GeoPoint(49.4, 10.0), d)))
    private val line = PlanOverview.makeDays(code, segs)!!

    private fun item(plan: String = code, overview: String? = line) = SyncItem("id", 1L, "web", kind = SyncItem.PLAN, title = "MV", plan = plan, overview = overview)

    /** The tour as the store keeps a plan content (the days as their database JSON). */
    private fun tourOf(p: PlanContent, id: Long = 1) = Tour(id, TourKind.PLANNED, "MV", 0L, p.activity.name, p.sac, 0.0, 0.0, 0.0, 0.0, "done",
        p.stops, uuid = "u", pinned = p.pinned, days = MultiDay.fromJson(p.multiDay!!.toJson()), anchors = p.anchors, trails = p.trails)

    @Test fun aTripWithDayNumbersAndOverviewLineKeepsBothMarkedAsTheBrowsers() {
        val p = RouteItems.planContent(item())!!
        assertEquals(facts, p.dayFacts)
        assertEquals("the overview line's segments are the stored line (the gap stays a gap)", 3, p.line.size)
        assertEquals(PlanOverview.read(code, line)!!.segments, p.line)
        val md = p.multiDay!!
        assertTrue("marked as the overview line", md.overviewLine)
        assertEquals(facts, md.facts)
        assertEquals(PlanCode.dayKeys(code), md.dayKeys)
        assertArrayEquals(doubleArrayOf(250_500.0, 1_330.0, 1_320.0, 57_800.0), p.factsTotal, 0.0)
        // the store's form: the phone's own code of the trip still has the key – its numbers belong to it
        val t = tourOf(p)
        assertEquals(md, t.days)
        assertEquals(facts, RouteItems.browserFacts(t))
        assertTrue(RouteItems.browserTrip(t))
    }

    @Test fun missingInformationIsTodaysWayThePointsAsTheLineAndNoNumbers() {
        val noLine = RouteItems.planContent(item(overview = null))!!
        val noFacts = RouteItems.planContent(item(plan = PlanCode.encode(trip.copy(dayFacts = null)), overview = PlanOverview.makeDays(PlanCode.encode(trip.copy(dayFacts = null)), segs)))!!
        val old = RouteItems.planContent(item(plan = PlanCode.encode(trip.copy(dayFacts = null)), overview = null))!!
        for ((why, p) in listOf("numbers without a line" to noLine, "a line without numbers" to noFacts, "an older planner" to old)) {
            assertNull(why, p.dayFacts); assertNull(why, p.overview)
            assertEquals(why, listOf(listOf(a, b, c, d)), p.line)
            assertNull(why, p.factsTotal)
            val md = p.multiDay!!
            assertFalse(why, md.overviewLine); assertNull(why, md.facts); assertNull(why, md.dayKeys)
            val t = tourOf(p)
            assertNull(why, RouteItems.browserFacts(t)); assertFalse(why, RouteItems.browserTrip(t))
        }
        // a plan without days never gets any
        val plain = RouteItems.planContent(item(plan = PlanCode.encode(trip.copy(days = null, nights = emptyMap(), openEnds = null, dayFacts = null))))!!
        assertNull(plain.multiDay); assertNull(plain.dayFacts); assertEquals(listOf(listOf(a, b, c, d)), plain.line)
    }

    /** Rule 2: a day the planner has no numbers for stays without; the total is then not known (no sum with a hole). */
    @Test fun aDayWithoutNumbersStaysWithoutAndThereIsNoTotal() {
        val partial = trip.copy(dayFacts = listOf(facts[0], null, facts[2]))
        val pc = PlanCode.encode(partial)
        val p = RouteItems.planContent(item(plan = pc, overview = PlanOverview.makeDays(pc, segs)))!!
        assertEquals(listOf(facts[0], null, facts[2]), p.dayFacts)
        assertNull(p.factsTotal)
        val t = tourOf(p)
        assertEquals("the null survives the database JSON", listOf(facts[0], null, facts[2]), RouteItems.browserFacts(t))
        assertTrue(RouteItems.browserTrip(t))
    }

    /**
     * They belong to the days' places: a changed day drops its own by itself, the neighbours keep theirs; activity, level or
     * trails change every day; a day count the code does not give drops all.
     */
    @Test fun aChangedDayLosesOnlyItsOwnNumbers() {
        val t = tourOf(RouteItems.planContent(item())!!)
        val perDay = listOf(
            "a moved last point: day 3" to (t.copy(waypoints = t.waypoints.dropLast(1) + GpxWaypoint(49.7, 9.7, "Würzburg")) to listOf(facts[0], facts[1], null)),
            "another open end: days 1 and 2" to (t.copy(days = t.days!!.copy(openEnds = listOf(OpenEnd(0, 48.6, 11.0)))) to listOf(null, null, facts[2])),
            "the night moved to b: day 1 stays" to (t.copy(days = t.days!!.copy(nights = mapOf(1 to NightMark.OVERNIGHT))) to listOf(facts[0], null, null)),
        )
        for ((why, x) in perDay) {
            assertEquals(why, x.second, RouteItems.browserFacts(x.first))
            assertTrue(why, RouteItems.browserTrip(x.first))
        }
        val changed = listOf(
            "another day count" to t.copy(days = t.days!!.copy(days = 4)),
            "another activity" to t.copy(activity = Activity.HIKE.name),
            "another level" to t.copy(sac = 3),
            "other trails" to t.copy(trails = 2),
        )
        for ((why, x) in changed) {
            assertNull(why, RouteItems.browserFacts(x))
            assertFalse(why, RouteItems.browserTrip(x))
        }
        // a rename or another point name keeps them (not part of the key)
        assertNotNull(RouteItems.browserFacts(t.copy(name = "MV-MT", waypoints = t.waypoints.mapIndexed { i, w -> if (i == 1) w.copy(name = "Nördlingen") else w })))
        // a routed line written over the overview line drops the mark and the numbers
        assertFalse(RouteItems.browserTrip(t.copy(days = t.days!!.withoutDerived())))
    }

    /** The same trip, now worked out in the browser: new derived parts only – the pass keeps them quietly. */
    @Test fun newDerivedPartsOfTheSameTripAreSeen() {
        val worked = RouteItems.planContent(item())!!
        val bare = tourOf(RouteItems.planContent(item(plan = PlanCode.encode(trip.copy(dayFacts = null)), overview = null))!!)
        assertTrue(RouteItems.samePlan(RouteItems.planOf(bare), code))
        assertTrue("the phone keeps none yet", RouteItems.newDerived(bare, worked))
        assertFalse("already kept", RouteItems.newDerived(tourOf(worked), worked))
        assertFalse("an item without them changes nothing", RouteItems.newDerived(tourOf(worked), RouteItems.planContent(item(overview = null))!!))
        val other = trip.copy(dayFacts = facts.map { it.copy(timeS = it.timeS + 60) })
        val oc = PlanCode.encode(other)
        assertTrue("other numbers", RouteItems.newDerived(tourOf(worked), RouteItems.planContent(item(plan = oc, overview = PlanOverview.makeDays(oc, segs)))!!))
    }

    @Test fun theStoredDaysReadBackAndDamagedNumbersAreDropped() {
        val md = RouteItems.planContent(item())!!.multiDay!!
        assertEquals(md, MultiDay.fromJson(md.toJson()))
        val damaged = md.toJson().replace("\"m\":92000", "\"m\":\"x\"")
        val back = MultiDay.fromJson(damaged)!!
        assertEquals("the days stay", md.days, back.days); assertEquals(md.nights, back.nights)
        assertNull(back.facts); assertNull(back.dayKeys)
        assertTrue("the line is still the planner's overview line: no numbers along it (captain's review 2026-12-05)", back.overviewLine)
        // the phone's own code never writes them (they travel only through SyncLedger.carryDerived)
        assertNull(PlanCode.decode(RouteItems.planOf(tourOf(RouteItems.planContent(item())!!))!!)!!.dayFacts)
    }

    /**
     * Captain 2026-12-05: the trip changed on the phone goes to the browser WITHOUT the stale numbers and line – the phone's own
     * code has no tag 11 and the ledger passes the planner's on only for the days still the same (SyncLedger.save / carryDerived):
     * a new point in every day (here: a point added in day 2 and the activity changed) leaves none.
     */
    @Test fun aTripChangedOnThePhoneGoesToTheBrowserWithoutStaleNumbersOrLine() {
        val id = com.onpath.app.sync.SyncFormat.newId(ByteArray(16) { 3 })
        val ledger = com.onpath.app.sync.SyncLedger.empty()
        val item = ledger.save(id, code, "MV", 1_000L, com.onpath.app.sync.SyncFormat.newDevice(ByteArray(8) { 1 }), overview = line)!!
        val t = tourOf(RouteItems.planContent(item)!!)
        val changed = t.copy(waypoints = t.waypoints.take(2) + GpxWaypoint(48.9, 10.5, null) + t.waypoints.drop(2), activity = Activity.EBIKE.name,
            days = t.days!!.withoutDerived().copy(nights = mapOf(3 to NightMark.OVERNIGHT), routePending = true))
        val out = ledger.save(id, RouteItems.planOf(changed)!!, "MV", 2_000L, com.onpath.app.sync.SyncFormat.newDevice(ByteArray(8) { 2 }))!!
        assertNull("no stale day numbers", PlanCode.decode(out.plan!!)!!.dayFacts)
        assertNull("no stale overview line", out.overview)
        // the mark itself never travels and survives the database JSON
        assertEquals(changed.days, MultiDay.fromJson(changed.days!!.toJson()))
        assertTrue(RouteItems.samePlan(RouteItems.planOf(changed), RouteItems.planOf(changed.copy(days = changed.days!!.copy(routePending = false)))))
        assertFalse(changed.days!!.withoutDerived().routePending)
    }

    /**
     * Captain's review 2026-12-05: a row the test build of 2026-12-04 wrote (the whole trip's "derivedKey", no day keys; its line
     * the planner's thinned overview line – "MV-MT" on the S10) is an overview line WITHOUT numbers: the mark stays (never numbers
     * along the thin line, never taken as a routed line), the numbers are none – a browser trip whose numbers are missing.
     */
    @Test fun aRowWithTheWholeTripsKeyIsAnOverviewLineWithoutNumbers() {
        val old = """{"days":2,"nights":[{"i":1}],"derivedKey":4711,"facts":[{"m":65500,"up":420,"down":380,"s":15000},null],"overviewLine":true}"""
        val d = MultiDay.fromJson(old)!!
        assertTrue("still the planner's overview line", d.overviewLine)
        assertNull("no numbers", d.facts); assertNull(d.dayKeys)
        assertFalse("not a trip waiting to be routed after a phone change", d.routePending)
        assertEquals("the mark survives a write", d, MultiDay.fromJson(d.toJson()))
        val t = Tour(1, TourKind.PLANNED, "MV-MT", 0L, "BIKE_TOURING", 2, 0.0, 0.0, 0.0, 0.0, "done",
            listOf(GpxWaypoint(48.1, 11.5, null), GpxWaypoint(48.8, 10.6, null), GpxWaypoint(49.2, 10.2, null)), uuid = "mv", days = d)
        assertNull(RouteItems.browserFacts(t)); assertNull(RouteItems.shownFacts(t))
        assertFalse("routed like a browser trip whose numbers are missing", RouteItems.browserTrip(t))
    }
}
