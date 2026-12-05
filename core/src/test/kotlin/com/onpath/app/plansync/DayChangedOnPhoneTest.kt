package com.onpath.app.plansync

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.domain.plan.DayFollow
import com.onpath.app.domain.plan.DayPart
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import com.onpath.app.routing.WaypointInsertion
import com.onpath.app.sync.PlanOverview
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A day changed on the phone (owner 2026-12-05 09:42–09:45, captain's format decision 10:12): it touches only that day – only its
 * two grey ends turn blue, the other days keep their keys, their planner's numbers and their pieces of the overview line, the
 * phone never writes numbers and never routes the whole trip while any day keeps its numbers.
 */
class DayChangedOnPhoneTest {
    /** 300 km straight north, 1 km per line point, 3 min per km (as DayFollowTest). */
    private val n = 300
    // exactly the values a plan code gives back (1e-5°), so the phone's trip read from the code has the same doubles
    private val pts = (0..n).map { GeoPoint((4_600_000 + it * 900) / 1e5, 11.0) }
    private val line = DayLine(pts, DoubleArray(n + 1) { it * 1000.0 }, DoubleArray(n + 1), DoubleArray(n + 1), DoubleArray(n + 1) { it * 180.0 })
    private fun end(after: Int, km: Int) = OpenEnd(after, pts[km].lat, pts[km].lon)
    // plan points at km 0, 60, 140, 200, 300; five days, all ends grey: km 30, 100, 170, 250
    // days: 1 = 0 → e30, 2 = e30 → 60 → e100, 3 = e100 → 140 → e170, 4 = e170 → 200 → e250, 5 = e250 → 300
    private val ends = listOf(end(0, 30), end(1, 100), end(2, 170), end(3, 250))
    private val facts = listOf(DayFacts(30_000, 10, 10, 5_400), DayFacts(70_000, 20, 20, 12_600), DayFacts(70_000, 30, 30, 12_600),
        DayFacts(80_000, 40, 40, 14_400), DayFacts(50_000, 50, 50, 9_000))
    private val browser = SharedPlan(listOf(0, 60, 140, 200, 300).map { pts[it] }, Activity.BIKE_TOURING, days = 5, openEnds = ends, dayFacts = facts)
    private val code = PlanCode.encode(browser)
    /** The trip as the phone holds it (read from the code, without the numbers). */
    private val whole = PlanCode.decode(code)!!.copy(dayFacts = null)
    private val pieces = listOf(0 to 30, 30 to 100, 100 to 170, 170 to 250, 250 to 300).map { (a, b) -> listOf(pts.subList(a, b + 1)) }
    private val overview = PlanOverview.makeDays(code, pieces)!!

    private fun day(w: SharedPlan, k: Int): DayPart {
        val at = WaypointInsertion.routeIndices(w.points, pts)
        val days = PlanDays.of(line, at, w.days!!, w.limits, w.nights, w.openEnds)
        return DayFollow.part(w, days, at, pts, k, k)!!
    }

    private val day3 = day(whole, 3)
    /** Day 3 changed: a point put in at km 120. */
    private val edited = DayFollow.writeBack(whole, day3, listOf(pts[100], pts[120], pts[140], pts[170]), emptySet(), { null }, { null })

    private fun keys(p: SharedPlan) = PlanCode.dayKeys(PlanCode.encode(p))!!

    @Test fun theDayToChangeHasTwoGreyEnds() {
        assertEquals(listOf(pts[100], pts[140], pts[170]), day3.points)
        assertEquals(pts[100], day3.startAdded); assertEquals(pts[170], day3.endAdded)
    }

    /** grey → blue on Save: only the day's two ends, N equal, tag 9 − 2, both new points Übernachtungen. */
    @Test fun onlyTheTwoEndsOfTheChangedDayTurnBlue() {
        val (w, part) = DayFollow.pinIfChanged(code, PlanCode.encode(edited.first), edited.first, edited.second)!!
        assertEquals("N stays", 5, w.days)
        assertEquals("tag 9 minus two", listOf(ends[0], ends[3].copy(after = 6)), w.openEnds)
        assertEquals(listOf(0, 60, 100, 120, 140, 170, 200, 300).map { pts[it] }, w.points)
        assertEquals(mapOf(2 to NightMark.OVERNIGHT, 5 to NightMark.OVERNIGHT), w.nights)
        assertEquals("the days are still five", 5, PlanDays.of(line, WaypointInsertion.routeIndices(w.points, pts), 5, w.limits, w.nights, w.openEnds).days.size)
        // the neighbours keep their keys, the changed day has a new one
        val before = keys(whole); val after = keys(w)
        assertEquals(listOf(0, 1, 3, 4).map { before[it] }, listOf(0, 1, 3, 4).map { after[it] })
        assertNotEquals(before[2], after[2])
        // the day as it is now: its ends are plan points
        assertNull(part.startAdded); assertNull(part.endAdded)
        assertEquals(2, part.from); assertEquals(5, part.to)
        // start and last point never get a mark
        assertFalse(0 in w.nights); assertFalse(w.points.lastIndex in w.nights)
    }

    /** The neighbours keep their key and entries; the changed day loses only its own. */
    @Test fun theNeighboursKeepTheirNumbersAndTheirPieces() {
        val w = DayFollow.pinIfChanged(code, PlanCode.encode(edited.first), edited.first, edited.second)!!.first
        val phoneCode = PlanCode.encode(w)
        assertNull("the phone never writes numbers", PlanCode.decode(phoneCode)!!.dayFacts)
        val passed = PlanCode.decode(PlanCode.carryDerived(phoneCode, code))!!.dayFacts
        assertEquals(listOf(facts[0], facts[1], null, facts[3], facts[4]), passed)
        assertEquals(listOf(true, true, false, true, true), PlanOverview.readDays(phoneCode, PlanOverview.pass(phoneCode, overview))!!.second.map { it != null })
    }

    /** Undo before Save: the day is as opened again – nothing turns blue, the ends stay grey. */
    @Test fun undoBeforeSaveLeavesTheEndsGrey() {
        val back = DayFollow.writeBack(edited.first, edited.second, day3.points, emptySet(), { null }, { null })
        assertEquals(whole.points, back.first.points)
        assertEquals(ends, back.first.openEnds)
        assertNull(DayFollow.pinIfChanged(code, PlanCode.encode(back.first), back.first, back.second))
        // nothing changed at all: the same
        assertNull(DayFollow.pinIfChanged(code, PlanCode.encode(whole), whole, day3))
    }

    /** A second change of the same day: its ends are plan points now – no end turns blue again, N and tag 9 stay. */
    @Test fun aSecondChangeOfTheSameDay() {
        val (w1, p1) = DayFollow.pinIfChanged(code, PlanCode.encode(edited.first), edited.first, edited.second)!!
        // the plan's own marks by value (MultiDayFlow.wholeSaved adds the two)
        val marks = mapOf(pts[100] to NightMark.OVERNIGHT, pts[170] to NightMark.OVERNIGHT)
        val (w2, p2) = DayFollow.writeBack(w1, p1, listOf(pts[100], pts[120], pts[140], pts[150], pts[170]), emptySet(), { null }, { marks[it] })
        assertEquals(listOf(0, 60, 100, 120, 140, 150, 170, 200, 300).map { pts[it] }, w2.points)
        assertEquals(mapOf(2 to NightMark.OVERNIGHT, 6 to NightMark.OVERNIGHT), w2.nights)
        assertEquals(listOf(ends[0], ends[3].copy(after = 7)), w2.openEnds)
        assertNull("nothing left to turn blue", DayFollow.pinIfChanged(PlanCode.encode(w1), PlanCode.encode(w2), w2, p2))
        val k = keys(whole); val k2 = keys(w2)
        assertEquals(listOf(0, 1, 3, 4).map { k[it] }, listOf(0, 1, 3, 4).map { k2[it] })
        assertEquals(listOf(facts[0], facts[1], null, facts[3], facts[4]), PlanCode.decode(PlanCode.carryDerived(PlanCode.encode(w2), code))!!.dayFacts)
    }

    /** The router's snap moves a blue border a metre: it stays the trip's place – the neighbour keeps its key. */
    @Test fun aSnappedBorderStaysTheTripsPlace() {
        val (w1, p1) = DayFollow.pinIfChanged(code, PlanCode.encode(edited.first), edited.first, edited.second)!!
        val snapped = GeoPoint(pts[100].lat + 0.00002, pts[100].lon + 0.00001)
        val (w2, _) = DayFollow.writeBack(w1, p1, listOf(snapped, pts[120], pts[140], pts[170]), emptySet(), { null },
            { if (it == snapped || it == pts[170]) NightMark.OVERNIGHT else null })
        assertEquals(pts[100], w2.points[2])
        assertEquals(NightMark.OVERNIGHT, w2.nights[2])
        assertEquals(keys(whole)[1], keys(w2)[1])
    }

    private val phone = SyncFormat.newDevice(ByteArray(8) { 1 })
    private val web = SyncFormat.newDevice(ByteArray(8) { 2 })
    private val id = SyncFormat.newId(ByteArray(16) { 7 })

    private fun tourOf(p: PlanContent) = Tour(1, TourKind.PLANNED, "MV", 0L, p.activity.name, p.sac, 0.0, 0.0, 0.0, 0.0, "done",
        p.stops, uuid = "u", pinned = p.pinned, days = MultiDay.fromJson(p.multiDay!!.toJson()), anchors = p.anchors, trails = p.trails)

    /**
     * Round trip without echo: the phone saves the changed day → the ledger passes the other days' numbers and pieces on → the
     * item read back changes nothing on the phone (same plan, nothing new) and saving it again is the same version.
     */
    @Test fun aRoundTripWithoutEcho() {
        val ledger = SyncLedger.empty()
        val fromWeb = ledger.save(id, code, "MV", 1_000L, web, overview = overview)!!
        val t0 = tourOf(RouteItems.planContent(fromWeb)!!)
        assertEquals(facts, RouteItems.browserFacts(t0))
        // the phone: day 3 changed and saved (MultiDaySlice.overwriteWhole: pin the ends, carry the numbers per day)
        val w = DayFollow.pinIfChanged(RouteItems.planOf(t0), PlanCode.encode(edited.first), edited.first, edited.second)!!.first
        val wt = t0.copy(waypoints = w.points.map { com.onpath.app.gpx.GpxWaypoint(it.lat, it.lon, null) }, pinned = w.pinned, days = MultiDay.of(w))
        val keys = PlanCode.dayKeys(RouteItems.planOf(wt)!!)!!
        val own = DayFacts(71_000, 33, 33, 12_800)
        val (shown, ownDays) = RouteItems.carryFacts(t0.days!!, keys, 2, own)!!
        assertEquals(listOf(facts[0], facts[1], own, facts[3], facts[4]), shown)
        assertEquals(setOf(2), ownDays)
        val t1 = wt.copy(days = wt.days!!.copy(facts = shown, dayKeys = keys, ownDays = ownDays, overviewLine = true))
        assertEquals("the phone's own numbers show, they are not the planner's", shown, RouteItems.shownFacts(t1))
        assertEquals(listOf(facts[0], facts[1], null, facts[3], facts[4]), RouteItems.browserFacts(t1))
        assertTrue("never routed whole", RouteItems.browserTrip(t1))
        assertFalse(t1.copy(distanceM = 1.0).numbersUnknown)
        // the sync pass sends it
        val out = ledger.save(id, RouteItems.planOf(t1)!!, "MV", 2_000L, phone)!!
        assertEquals("the own numbers never travel", listOf(facts[0], facts[1], null, facts[3], facts[4]), PlanCode.decode(out.plan!!)!!.dayFacts)
        assertEquals(listOf(true, true, false, true, true), PlanOverview.readDays(out.plan!!, out.overview)!!.second.map { it != null })
        // ... and it comes back: the same plan, nothing new – no echo
        assertTrue(RouteItems.samePlan(RouteItems.planOf(t1), out.plan))
        assertFalse(RouteItems.newDerived(t1, RouteItems.planContent(out)!!))
        val again = ledger.save(id, RouteItems.planOf(t1)!!, "MV", 3_000L, phone)!!
        assertTrue(again.sameContent(out))
        assertEquals(out.plan, again.plan); assertEquals(out.overview, again.overview)
    }

    /** No routeWhole while other days keep their keys; only when no day keeps an entry (the one fallback). */
    @Test fun noWholeRoutingWhileOtherDaysKeepTheirKeys() {
        val t0 = tourOf(RouteItems.planContent(SyncLedger.empty().save(id, code, "MV", 1L, web, overview = overview)!!)!!)
        val w = DayFollow.pinIfChanged(code, PlanCode.encode(edited.first), edited.first, edited.second)!!.first
        assertNotNull(RouteItems.carryFacts(t0.days!!, keys(w), 2, null))
        assertEquals("without the phone's own numbers the day is unknown", null, RouteItems.carryFacts(t0.days!!, keys(w), 2, null)!!.first[2])
        val otherProfile = PlanCode.dayKeys(PlanCode.encode(w.copy(activity = Activity.MTB)))!!
        assertNull("no day keeps its key: routed whole", RouteItems.carryFacts(t0.days!!, otherProfile, 2, DayFacts(1, 1, 1, 1)))
    }
}
