package com.onpath.app.plansync

import android.app.Application
import com.onpath.app.data.TourDb
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PlanOverview
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncLedger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * The captain's risk (2026-12-04, route-not-ready): a trip from the browser goes through the phone's REAL store – sync item →
 * [RouteItems.planContent] → [DbTourStore] (the tour database, its days as JSON, its waypoints as JSON) → [RouteItems.planOf]
 * – and comes out with the same [PlanCode.dayKeys]; the planner's day numbers (tag 11) and overview line (field 13) are still
 * on the item the phone writes ([SyncLedger.save] passes them on), the phone never drops or re-encodes them into something
 * else. The stored line is the overview line, marked as one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class DbTourStoreTripTest {
    private lateinit var app: Application
    private lateinit var store: DbTourStore
    private val db get() = TourDb.get(app)

    private fun forgetTourDb() {
        val f = TourDb::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (f.get(null) as TourDb?)?.close()
        f.set(null, null)
    }

    @Before fun setUp() {
        forgetTourDb()
        app = RuntimeEnvironment.getApplication()
        store = DbTourStore(app, db) { com.onpath.app.time.Factors() }
        Problems.clear()
    }

    @After fun tearDown() { forgetTourDb(); app.deleteDatabase("onpath.db") }

    private val pts = listOf(GeoPoint(48.13682, 11.57492), GeoPoint(48.81121, 10.64298), GeoPoint(49.25242, 10.24263),
        GeoPoint(49.60573, 9.64482), GeoPoint(50.54499, 7.28755))
    private val facts = listOf(DayFacts(92_000, 410, 380, 19_800), null, DayFacts(77_000, 300, 350, 17_000), DayFacts(120_000, 900, 950, 30_000))

    /** Everything a planner's trip can carry: names, a pin, a detour point, a hotel night, limits, open ends, trails, a description. */
    private val trip = SharedPlan(pts, Activity.BIKE_TOURING, 2, pinned = setOf(1), names = mapOf(0 to "München", 2 to "Dinkelsbühl", 4 to "Bonn"),
        title = null, anchors = mapOf(1 to Anchors(after = listOf(GeoPoint(48.85, 10.55)))), days = 4,
        limits = DayLimits(maxTimeMin = 360, maxAscentM = 800), nights = mapOf(2 to NightMark(Hotel("Gasthof Sonne", "Marktplatz 1", null))),
        description = "Vier Tage an den Main", openEnds = listOf(OpenEnd(0, 48.5, 11.1), OpenEnd(3, 50.0, 8.6)), trails = 1, dayFacts = facts)
    private val code = PlanCode.encode(trip)
    // per day: p0 → e0, e0 → p1 → p2, p2 → p3 → e3 (no route p2 → p3: a gap), e3 → p4
    private val segs = listOf(listOf(listOf(pts[0], GeoPoint(48.5, 11.1))), listOf(listOf(GeoPoint(48.5, 11.1), pts[1], pts[2])),
        listOf(listOf(pts[3], GeoPoint(50.0, 8.6))), listOf(listOf(GeoPoint(50.0, 8.6), pts[4])))
    private val line = PlanOverview.makeDays(code, segs)!!
    private val id = SyncFormat.newId(ByteArray(16) { 7 })
    private val web = SyncFormat.newDevice(ByteArray(8) { 1 })
    private val phone = SyncFormat.newDevice(ByteArray(8) { 2 })

    @Test fun aTripFromTheBrowserKeepsItsKeyDayNumbersAndOverviewLineThroughTheTourDatabase() {
        assertNotNull("the browser's code carries its numbers", PlanCode.decode(code)!!.dayFacts)
        val ledger = SyncLedger.empty()
        val item = ledger.save(id, code, "MV-MT", 1_000L, web, overview = line)!!
        assertEquals(line, item.overview)
        // in: what the pass does with a new plan
        val t0 = store.addPlan("MV-MT", RouteItems.planContent(item)!!, 5_000L)
        assertEquals("dated as told, not by its arrival", 5_000L, db.getTour(t0.id)!!.createdMs)
        val t = db.getTour(t0.id)!!
        assertTrue("stored marked as the overview line", t.days!!.overviewLine)
        assertEquals("the overview line is the stored line, its gap a gap", PlanOverview.read(code, line)!!.segments,
            db.loadSegments(t.id).map { s -> s.map { GeoPoint(it.lat, it.lon) } })
        assertEquals(facts, RouteItems.browserFacts(t))
        assertTrue(RouteItems.browserTrip(t))
        assertEquals("a day without numbers: no total (0, shown as none – never a straight line's)", listOf(0.0, 0.0, 0.0, 0.0), listOf(t.distanceM, t.ascentM, t.descentM, t.durationS))
        assertEquals("", com.onpath.app.ui.routes.RouteRowActions.cardFacts(t).line)
        assertFalse(t.days!!.routePending)
        // out: the phone's own code of the stored trip has the planner's day keys – the numbers and the line belong to it
        val mine = RouteItems.planOf(t)!!
        assertEquals(PlanCode.dayKeys(code), PlanCode.dayKeys(mine))
        assertTrue("no echo of the unchanged trip", RouteItems.samePlan(mine, item.plan, RouteItems.PHONE_KEEPS_DAYS))
        assertNull("the phone writes no numbers of its own", PlanCode.decode(mine)!!.dayFacts)
        // and when it writes the trip anyway (a rename's new version): tag 11 and field 13 are passed on as they came
        val back = ledger.save(id, mine, "MV-MT 2", 2_000L, phone)!!
        assertEquals(facts, PlanCode.decode(back.plan!!)!!.dayFacts)
        assertEquals(line, back.overview)
        assertNotNull(PlanOverview.read(back.plan, back.overview))
        // the same through a replace (a newer version of the trip from the browser)
        assertTrue(store.replacePlan(t, RouteItems.planContent(item)!!))
        val r = db.getTour(t.id)!!
        assertEquals(PlanCode.dayKeys(code), PlanCode.dayKeys(RouteItems.planOf(r)!!))
        assertTrue(RouteItems.browserTrip(r))
    }

    /** Every day known: the stored numbers are the planner's sums – never the overview line's (it has no heights). */
    @Test fun withNumbersForEveryDayTheTripStoresTheirSums() {
        val all = facts.map { it ?: DayFacts(60_000, 200, 210, 14_000) }
        val c = PlanCode.encode(trip.copy(dayFacts = all))
        val item = SyncLedger.empty().save(id, c, "MV", 1_000L, web, overview = PlanOverview.makeDays(c, segs))!!
        val t = db.getTour(store.addPlan("MV", RouteItems.planContent(item)!!, 5_000L).id)!!
        assertEquals(all.sumOf { it.distanceM }.toDouble(), t.distanceM, 0.0)
        assertEquals(all.sumOf { it.ascentM }.toDouble(), t.ascentM, 0.0)
        assertEquals(all.sumOf { it.descentM }.toDouble(), t.descentM, 0.0)
        assertEquals(all.sumOf { it.timeS }.toDouble(), t.durationS, 0.0)
    }

    /** An older planner (no tag 11, no field 13): exactly today's way – the points as the line, no mark, no numbers. */
    @Test fun withoutTheBrowsersInformationTheTripIsStoredAsToday() {
        val c = PlanCode.encode(trip.copy(dayFacts = null))
        val item = SyncLedger.empty().save(id, c, "MV", 1_000L, web)!!
        val t = db.getTour(store.addPlan("MV", RouteItems.planContent(item)!!, 5_000L).id)!!
        assertFalse(t.days!!.overviewLine); assertNull(t.days!!.facts)
        // two states only (captain 2026-12-05): no numbers until the phone has routed it – no straight-line km
        assertTrue("waits to be routed", t.days!!.routePending)
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), listOf(t.distanceM, t.ascentM, t.descentM, t.durationS))
        assertEquals("My routes: only „N Tage“", "", com.onpath.app.ui.routes.RouteRowActions.cardFacts(t).line)
        assertEquals(listOf(pts), db.loadSegments(t.id).map { s -> s.map { GeoPoint(it.lat, it.lon) } })
        assertFalse(RouteItems.browserTrip(t))
        assertEquals(PlanCode.dayKeys(c), PlanCode.dayKeys(RouteItems.planOf(t)!!))
    }

    /** Rule 2 for a simple plan too (captain 2026-12-05): from the browser and not routed yet – no straight-line km, nothing shown. */
    @Test fun aSimplePlanNotRoutedYetHasNoNumbersAndItsCardShowsNone() {
        val c = PlanCode.encode(SharedPlan(pts.take(3), Activity.HIKE, 2))
        val t = db.getTour(store.addPlan("Alm", RouteItems.planContent(SyncLedger.empty().save(id, c, "Alm", 1_000L, web)!!)!!, 5_000L).id)!!
        assertNull(t.days)
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), listOf(t.distanceM, t.ascentM, t.descentM, t.durationS))
        assertEquals("", com.onpath.app.ui.routes.RouteRowActions.cardFacts(t).line)
        // routed (the phone's numbers): shown as always
        assertTrue(com.onpath.app.ui.routes.RouteRowActions.cardFacts(t.copy(distanceM = 4_100.0, ascentM = 82.0, durationS = 4_500.0, lineOfPoints = false)).line.isNotEmpty())
    }
}
