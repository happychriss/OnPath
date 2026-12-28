package com.onpath.app.plansync

import com.onpath.app.data.TourKind
import com.onpath.app.domain.routes.RouteSort
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.AesGcm
import com.onpath.app.sync.MemoryServer
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncJoin
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import com.onpath.app.sync.SyncTrack
import com.onpath.app.sync.TrackCode
import com.onpath.app.sync.TrackPt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

/**
 * CORE FEATURE (A-007, web planner phase 2, docs/design/web-sync.md): saved routes and imported GPX tracks sync
 * between the phone and the paired browser – save, rename, delete both ways; a change from the browser updates the
 * route and routes it again; a delete from the browser moves it to the recycle bin (never gone for good); a conflict
 * keeps both versions; never during a recording; unpair ends the mailbox and keeps every route. The browser here is
 * the shared ledger + round (the web planner runs the same Kotlin); the mailbox has sync.js's rules (MemoryServer;
 * the real sync.js: SyncMailboxE2ETest).
 */
class CorePlanSyncTest {
    @get:Rule val tmp = TemporaryFolder()

    private val secret = ByteArray(32) { (it * 3 + 5).toByte() }
    private val keys = SyncKeys(secret)
    private val server = MemoryServer()
    private val store = FakeTourStore()
    private var clock = 1_793_000_000_000L
    private val rnd = Random(42)
    private val files by lazy { SyncFiles(tmp.newFolder("sync")).also { it.savePairing(secret, clock) } }
    private val phone by lazy {
        PlanSyncPass(files, store, { server.box(it) }, { n -> rnd.nextBytes(n) }, { clock }, "Pixel 8",
            { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm)
    }
    private var recording = false
    private fun phoneSync() = phone.run { recording }!!.also { clock += 1000 }

    // the browser: the web planner's side (same shared code)
    private val web = SyncFormat.newDevice(ByteArray(8) { 9 })
    private val browser = SyncLedger.empty()
    private var n = 0
    private val browserRound = SyncRound(keys, server.box(keys), { ByteArray(12) { (n++).toByte() } })
    private fun browserSync() = browserRound.run(browser).also { clock += 1000 }
    private fun browserPlan(title: String) = browser.plans().single { it.title == title }

    private val a = GeoPoint(46.67171, 11.15003)
    private val b = GeoPoint(46.68512, 11.13470)
    private val c = GeoPoint(46.69020, 11.16110)

    @Test fun aSavedRouteReachesTheBrowserWithPointsNamesAndPins() {
        store.savePlanned("Waalweg", listOf(a, b, c), Activity.HIKE, 3, names = mapOf(1 to "Leiter Alm"), pinned = setOf(1))
        val r = phoneSync()
        assertTrue(r.outcome is SyncRound.Outcome.Done)
        browserSync()
        val p = PlanCode.decode(browserPlan("Waalweg").plan!!)!!
        assertEquals(listOf(a, b, c), p.points)
        assertEquals(Activity.HIKE, p.activity); assertEquals(3, p.sac)
        assertEquals(mapOf(1 to "Leiter Alm"), p.names); assertEquals(setOf(1), p.pinned)
        assertEquals("Pixel 8", browser.devices(web).single().name)
        assertFalse("the server sees no title", server.stored(keys).contains("Waalweg"))
        // nothing echoes: more passes on both sides upload nothing new
        phoneSync(); browserSync()
        val again = phoneSync().outcome as SyncRound.Outcome.Done
        assertEquals(0, again.pushed)
    }

    /**
     * Field bug Chriss 2026-12-27: tours saved in the browser before pairing (the last one from a GPX file) stood upside down
     * in the phone's „Neueste zuerst“ – the newest at the very bottom. They are moved into the phone's folder newest first
     * (the web's syncTake), so the phone took them in in that order and dated each by its arrival. And the way back: a
     * phone's tours, all sent in one pass, stand in the browser in the phone's order. One arriving never moves the others.
     */
    @Test fun aFirstPairingKeepsTheOrderOfMyRoutesOnBothSides() = com.onpath.app.testkit.JdbcTours().use { db ->
        val pass = PlanSyncPass(files, JdbcTourStore(db) { clock }, { server.box(it) }, { k -> rnd.nextBytes(k) }, { clock }, "Pixel 8",
            { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm)
        fun phonePass() { clock += 1000; assertEquals(0, pass.run { false }!!.failed); clock += 1000 }
        fun onPhone() = RouteSort.sort(db.listTours(), RouteSort.DEFAULT).map { it.name }
        fun inBrowser() = (browser.plans() + browser.tracks()).sortedByDescending { it.updatedAt }.map { it.title }

        // the phone's own tours, saved days apart, before it was ever paired
        val day = 86_400_000L
        val wps = listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) }
        for ((i, name) in listOf("Phone 1", "Phone 2", "Phone 3", "Phone 4").withIndex())
            db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, waypoints = wps, createdMs = clock - (9 - 2 * i) * day)
        // the browser's, saved in between, without a phone; the last one made from a GPX file just now
        val alone = SyncLedger.empty()
        for ((i, name) in listOf("Browser 1", "Browser 2", "Browser 3").withIndex())
            alone.save(id(20 + i), PlanCode.encode(SharedPlan(listOf(a, b), Activity.HIKE, 2)), name, clock - (8 - 2 * i) * day, web)
        alone.saveTrack(id(30), TrackCode.fit(SyncTrack(listOf(listOf(TrackPt(a.lat, a.lon, 600.0), TrackPt(b.lat, b.lon, 700.0))), Activity.HIKE, 2))!!,
            "GPX track", clock - day / 2, web)
        alone.save(id(31), PlanCode.encode(SharedPlan(listOf(a, c), Activity.HIKE, 2)), "From GPX", clock, web)
        for (it in alone.plans() + alone.tracks()) browser.take(it)

        browserSync(); phonePass(); browserSync()
        val newestFirst = listOf("From GPX", "GPX track", "Phone 4", "Browser 3", "Phone 3", "Browser 2", "Phone 2", "Browser 1", "Phone 1")
        assertEquals("the phone", newestFirst, onPhone())
        assertEquals("the browser", newestFirst, inBrowser())
        // a tour edited in the browser keeps its date on the phone, as before (name and date stay)
        browser.save(id(20), PlanCode.encode(SharedPlan(listOf(a, b, c), Activity.HIKE, 2)), "Browser 1", clock, web)
        browserSync(); phonePass()
        assertEquals("an edit moves nothing on the phone", newestFirst, onPhone())
        // a browser whose clock runs ahead: never dated in the future, so a tour saved here afterwards is the newest
        browser.save(id(32), PlanCode.encode(SharedPlan(listOf(b, c), Activity.HIKE, 2)), "Clock ahead", clock + day, web)
        browserSync(); phonePass()
        db.insertTour(TourKind.PLANNED, "Saved here", Activity.HIKE.name, 2, waypoints = wps, createdMs = clock)
        assertEquals(listOf("Saved here", "Clock ahead") + newestFirst, onPhone())
    }

    /**
     * The phone of Chriss 2026-12-27 as the app before left it: the browser's tours dated by their arrival, newest first – and
     * no note that dates were ever corrected. The first pass of the new app gives them the browser's date, once: tours made
     * on the phone keep theirs (also one edited in the browser since), nothing else in any table changes, nothing goes up.
     */
    @Test fun toursDatedByTheirArrivalGetTheBrowsersDateOnce() = com.onpath.app.testkit.JdbcTours().use { db ->
        val pass = PlanSyncPass(files, JdbcTourStore(db) { clock }, { server.box(it) }, { k -> rnd.nextBytes(k) }, { clock }, "Pixel 8",
            { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm)
        var touring = false
        fun phonePass() = pass.run { touring }!!.also { clock += 1000 }
        fun dates() = db.listTours().associate { it.name to it.createdMs }
        /** Every row of the tours and points without the date: what must not change. */
        fun rest() = listOf("tours", "points").associateWith { t ->
            db.db.createStatement().use { s -> s.executeQuery("SELECT * FROM $t ORDER BY rowid").use { r ->
                val cols = (1..r.metaData.columnCount).filter { r.metaData.getColumnName(it) != "created" }
                buildList { while (r.next()) add(cols.map { r.getObject(it) }) }
            } }
        }
        val day = 86_400_000L
        val wps = listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) }
        for ((i, name) in listOf("Phone kept", "Phone, edited in the browser", "Phone, renamed here").withIndex())
            db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, waypoints = wps, createdMs = clock - (20 - i) * day)
        val saved = clock - 9 * day
        for ((i, name) in listOf("Old", "Middle", "New", "Later renamed on the phone").withIndex())
            browser.save(id(40 + i), PlanCode.encode(SharedPlan(listOf(a, b), Activity.HIKE, 2)), name, saved + i * day, web)
        browserSync(); phonePass(); browserSync()
        val edited = browserPlan("Phone, edited in the browser")
        browser.save(edited.id, PlanCode.encode(SharedPlan(listOf(a, c), Activity.HIKE, 2)), edited.title, clock, web)
        browserSync(); phonePass()
        // the state the app before left: arrival dates, upside down
        val arrived = clock - day / 2
        for ((i, name) in listOf("New", "Middle", "Old", "Later renamed on the phone").withIndex())
            db.setCreated(db.listTours().single { it.name == name }.id, arrived + i)
        db.rename(db.listTours().single { it.name == "Later renamed on the phone" }.id, "Renamed on the phone")
        phonePass(); browserSync(); phonePass()
        assertTrue(java.io.File(files.dir, "dates.txt").delete())
        val before = dates(); val rows = rest(); val links = files.links().all.toMap()
        val items = files.ledger().entries.mapValues { it.value.item }
        val inBrowser = browser.write()
        assertEquals(listOf("Old", "Middle", "New"), before.entries.sortedByDescending { it.value }.map { it.key }.filter { it in listOf("Old", "Middle", "New") })

        // while a tour records nothing is touched, and it is not used up
        touring = true
        phonePass()
        assertEquals(before, dates())
        touring = false
        // the database is full: said, tried again next pass
        db.failWrites = 1
        phonePass()
        assertFalse(files.datesCorrected())
        val r = phonePass()
        assertTrue("My routes is drawn again", r.toursChanged)
        assertEquals("nothing sent", 0, (r.outcome as SyncRound.Outcome.Done).pushed)
        assertTrue(files.datesCorrected())
        assertEquals("only the browser's tours, and only those surely known",
            before + mapOf("Old" to saved, "Middle" to saved + day, "New" to saved + 2 * day), dates())
        assertEquals("no plan, line or other column changed", rows, rest())
        assertEquals(links, files.links().all.toMap())
        assertEquals("no item changed", items, files.ledger().entries.mapValues { it.value.item })
        browserSync()
        assertEquals("nothing arrived in the browser", inBrowser, browser.write())
        // once: a date set afterwards stays
        db.setCreated(db.listTours().single { it.name == "Old" }.id, clock)
        val set = dates()
        assertFalse(phonePass().toursChanged)
        assertEquals(set, dates())
    }

    /**
     * Captain 2026-12-05 („the day is the unit“): a trip from the browser with its day numbers (tag 11) and overview line
     * (field 13) – the phone stores it (the days in the store's JSON form, as the database keeps them), writes its own plan code
     * again on a rename, and the item it sends still has the same day keys, the numbers and the line; nothing goes back
     * without a change of the phone's own; a changed day loses only its own numbers and piece.
     */
    @Test fun aTripsDayNumbersAndOverviewLinePassThroughThePhoneUnchanged() {
        val d = GeoPoint(46.72, 11.20)
        val trip = SharedPlan(listOf(a, b, c, d), Activity.BIKE_TOURING, 2, names = mapOf(0 to "Algund"), days = 3,
            limits = com.onpath.app.routing.DayLimits(240, 400), nights = mapOf(2 to com.onpath.app.routing.NightMark.OVERNIGHT),
            openEnds = listOf(com.onpath.app.routing.OpenEnd(0, 46.678, 11.143)), trails = 1,
            dayFacts = listOf(com.onpath.app.routing.DayFacts(5_000, 120, 80, 1_500), null, com.onpath.app.routing.DayFacts(4_200, 40, 90, 1_100)))
        val code = PlanCode.encode(trip)
        val e = GeoPoint(46.678, 11.143)
        val line = com.onpath.app.sync.PlanOverview.makeDays(code, listOf(listOf(listOf(a, e)), listOf(listOf(e, b, c)), listOf(listOf(c, d))))!!
        browser.save(id(7), code, "MV", clock, web, overview = line)
        browserSync()
        phoneSync()
        val t = store.byName("MV")
        // the store's database form of the days (MultiDay JSON) – the phone writes its code from what it keeps
        val kept = t.copy(days = com.onpath.app.data.MultiDay.fromJson(t.days!!.toJson()))
        assertEquals("the phone's own code has the planner's day keys", PlanCode.dayKeys(code), PlanCode.dayKeys(RouteItems.planOf(kept)!!))
        assertTrue("no echo of an unchanged trip", RouteItems.samePlan(code, RouteItems.planOf(kept)))
        val since = browser.since
        browserSync()
        assertEquals("nothing came back", code, browserPlan("MV").plan)
        assertTrue(browser.since >= since)
        // a rename on the phone: a new version from the phone – the numbers and the line are still on it
        store.update(t) { it.copy(name = "MV-MT") }
        phoneSync(); browserSync()
        val back = browserPlan("MV-MT")
        assertEquals(PlanCode.dayKeys(code), PlanCode.dayKeys(back.plan!!))
        assertEquals(trip.dayFacts, PlanCode.decode(back.plan!!)!!.dayFacts)
        assertEquals(line, back.overview)
        assertNotNull(com.onpath.app.sync.PlanOverview.read(back.plan, back.overview))
        // the last point moved on the phone: day 3 loses its numbers and its piece (rule 2), the others keep theirs
        store.update(store.byName("MV-MT")) { it.copy(waypoints = it.waypoints.take(3) + GpxWaypoint(46.73, 11.21, null)) }
        phoneSync(); browserSync()
        val moved = browserPlan("MV-MT")
        assertEquals(listOf(trip.dayFacts!![0], null, null), PlanCode.decode(moved.plan!!)!!.dayFacts)
        assertEquals(listOf(true, true, false), com.onpath.app.sync.PlanOverview.readDays(moved.plan, moved.overview)!!.second.map { it != null })
        // the activity changed too: no day is the same – nothing passes on
        store.update(store.byName("MV-MT")) { it.copy(activity = Activity.HIKE.name) }
        phoneSync(); browserSync()
        val other = browserPlan("MV-MT")
        assertNull(PlanCode.decode(other.plan!!)!!.dayFacts)
        assertNull(other.overview)
    }

    /**
     * Night decision 2026-12-04 (phone reader): a trip that came without the planner's numbers (an older planner, routed as
     * before) and is later worked out in the browser – a new version with only tag 11 and field 13 new – gets them on the phone:
     * the overview line as its line, marked, the numbers; no "Changed" tag, nothing to route, nothing sent back.
     */
    @Test fun aTripWorkedOutLaterInTheBrowserGetsItsNumbersAndOverviewLineQuietly() {
        val d = GeoPoint(46.72, 11.20)
        val bare = SharedPlan(listOf(a, b, c, d), Activity.BIKE_TOURING, 2, days = 2, openEnds = listOf(com.onpath.app.routing.OpenEnd(1, 46.688, 11.15)))
        browser.save(id(8), PlanCode.encode(bare), "Etsch", clock, web)
        browserSync()
        val first = phoneSync()
        val t = store.byName("Etsch")
        assertEquals("routed on the phone as before", listOf(t.id), first.toRoute)
        assertFalse(RouteItems.browserTrip(t))
        files.marks.remove(t.uuid) // opened
        // the browser works it out: the same plan with its day numbers and overview line
        val facts = listOf(com.onpath.app.routing.DayFacts(2_400, 90, 20, 2_000), com.onpath.app.routing.DayFacts(4_100, 130, 160, 3_100))
        val code = PlanCode.encode(bare.copy(dayFacts = facts))
        val e = GeoPoint(46.688, 11.15)
        val line = com.onpath.app.sync.PlanOverview.makeDays(code, listOf(listOf(listOf(a, b, e)), listOf(listOf(e, c, d))))!!
        browser.save(id(8), code, "Etsch", clock, web, overview = line)
        browserSync()
        val second = phoneSync()
        val now = store.byName("Etsch")
        assertTrue("kept as the browser's trip", RouteItems.browserTrip(now))
        assertEquals(facts, RouteItems.browserFacts(now))
        assertEquals(com.onpath.app.sync.PlanOverview.read(code, line)!!.segments, store.segments(now.id).map { s -> s.map { GeoPoint(it.lat, it.lon) } })
        assertTrue("nothing to route", second.toRoute.isEmpty())
        assertNull("no Changed tag", files.marks.of(now.uuid))
        browserSync()
        assertEquals("nothing came back", code, browserPlan("Etsch").plan)
    }

    @Test fun renameAndDeleteOnThePhoneReachTheBrowserALostTourComesBack() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        store.update(t) { it.copy(name = "Algunder Waalweg") }
        phoneSync(); browserSync()
        assertEquals(listOf("Algunder Waalweg"), browser.plans().map { it.title })
        // to the recycle bin → deleted in the browser; restored → back
        store.update(t) { it.copy(deletedMs = clock) }
        phoneSync(); browserSync()
        assertTrue(browser.plans().isEmpty())
        store.update(t) { it.copy(deletedMs = null) }
        phoneSync(); browserSync()
        assertEquals(listOf("Algunder Waalweg"), browser.plans().map { it.title })
        // deleted, then the bin emptied before any pass (no network, a phone paired again later): the note tells the browser
        val quick = store.savePlanned("Kurz", listOf(a, c))
        phoneSync(); browserSync()
        assertEquals(2, browser.plans().size)
        store.update(quick) { it.copy(deletedMs = clock) }; store.deleteForGood(quick)
        phoneSync(); browserSync()
        assertEquals(listOf("Algunder Waalweg"), browser.plans().map { it.title })
        // recycle bin emptied (deleted for good): stays deleted, the link goes
        store.update(t) { it.copy(deletedMs = clock) }; phoneSync()
        store.deleteForGood(t); phoneSync(); browserSync()
        assertTrue(browser.plans().isEmpty())
        assertTrue(files.links().all.isEmpty())
        // field case 2026-12-26: the phone's tours were gone (a test had emptied the database), the pairing and the sync files were
        // still there – the next pass sent a delete for all 27 plans. Only missing here = not deleted by the user: the browser
        // keeps them, the phone gets them back
        store.savePlanned("Waalweg", listOf(a, b, c), names = mapOf(1 to "Leiter Alm"))
        store.savePlanned("Ifinger", listOf(a, c))
        store.saveImported("Ultental GPX", listOf(listOf(TrackPoint(46.6, 11.1, 600.0), TrackPoint(46.61, 11.11, 620.0))))
        val binned = store.savePlanned("Alt", listOf(b, c))
        phoneSync(); browserSync()
        store.update(binned) { it.copy(deletedMs = clock) }
        phoneSync(); browserSync()
        val had = setOf("Waalweg", "Ifinger", "Ultental GPX")
        fun inBrowser() = (browser.plans() + browser.tracks()).mapTo(HashSet()) { it.title }
        assertEquals(had, inBrowser())
        store.list.clear(); store.lines.clear() // the database is new and empty, files/sync is as it was
        phoneSync(); browserSync(); phoneSync(); browserSync()
        assertEquals("nothing deleted in the browser", had, inBrowser())
        assertEquals("back on the phone, once each; what was in the bin stays deleted", had.sorted(), store.live().map { it.name }.sorted())
        assertEquals(listOf(a, b, c), store.byName("Waalweg").waypoints.map { GeoPoint(it.lat, it.lon) })
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
    }

    @Test fun aRouteFromTheBrowserIsSavedAndRouted() {
        browser.save(id(1), plan(listOf(a, b, c), Activity.MTB, names = mapOf(0 to "Algund")), "Meran → Vellau", clock, web)
        browserSync()
        val r = phoneSync()
        val t = store.byName("Meran → Vellau")
        assertEquals(TourKind.PLANNED, t.kind)
        assertEquals(listOf(a, b, c), t.waypoints.map { GeoPoint(it.lat, it.lon) })
        assertEquals("Algund", t.waypoints[0].name)
        assertEquals(Activity.MTB.name, t.activity)
        assertEquals(listOf(t.id), r.toRoute)
        assertTrue(r.toursChanged)
        // the browser moves a point → the route changes and is routed again; a rename only renames
        browser.save(id(1), plan(listOf(a, c), Activity.MTB), "Meran → Vellau", clock, web); browserSync()
        val r2 = phoneSync()
        assertEquals(listOf(a, c), store.byName("Meran → Vellau").waypoints.map { GeoPoint(it.lat, it.lon) })
        assertEquals(listOf(t.id), r2.toRoute)
        browser.rename(id(1), "Vellau", clock, web); browserSync()
        val r3 = phoneSync()
        assertEquals("Vellau", store.list.single { it.id == t.id }.name)
        assertTrue(r3.toRoute.isEmpty())
        // no echo back to the browser
        val before = browser.since
        browserSync()
        assertEquals(1, server.itemCount(keys) - browser.plans().size) // only the phone's hello besides the plan
        assertTrue(browser.since >= before)
    }

    @Test fun aDeleteFromTheBrowserMovesTheRouteToTheRecycleBin() {
        val t = store.savePlanned("Ifinger", listOf(a, b))
        phoneSync(); browserSync()
        val item = browser.plans().single().id
        browser.delete(item, clock, web); browserSync()
        val r = phoneSync()
        assertEquals(1, r.binned)
        val inBin = store.list.single { it.id == t.id }
        assertNotNull("in the recycle bin, never deleted for good", inBin.deletedMs)
        // the browser brings it back (a newer save of the same item) → out of the recycle bin, with the new points
        browser.save(item, plan(listOf(a, c)), "Ifinger", clock, web); browserSync()
        assertEquals(listOf(t.id), phoneSync().toRoute)
        val back = store.list.single()
        assertNull(back.deletedMs)
        assertEquals(listOf(a, c), back.waypoints.map { GeoPoint(it.lat, it.lon) })
    }

    @Test fun importedTracksSyncBothWays() {
        // coordinates on the 1e-5° grid of the track code (the phone keeps its own line anyway)
        val segs = listOf(List(300) { i -> TrackPoint((4_660_000 + i * 20) / 1e5, (1_110_000 + i * 10) / 1e5, 600.0 + i) },
            listOf(TrackPoint(46.7, 11.2, 900.0)))
        val t = store.saveImported("Ultental GPX", segs, listOf(GpxWaypoint(46.6, 11.1, "Start")), Activity.MTB)
        phoneSync(); browserSync()
        val item = browser.tracks().single()
        assertEquals("Ultental GPX", item.title)
        val tr = TrackCode.of(item.track)!!
        assertEquals(Activity.MTB, tr.activity)
        assertEquals(segs.map { s -> s.map { TrackPt(it.lat, it.lon, it.ele) } }, tr.segments)
        assertEquals("Start", tr.marks.single().name)
        assertTrue(browser.plans().isEmpty())
        // renamed in the browser: renamed on the phone, the line stays the phone's own
        browser.rename(item.id, "Ultental", clock, web); browserSync()
        val linesBefore = store.lines[t.id]
        phoneSync()
        assertEquals("Ultental", store.list.single { it.id == t.id }.name)
        assertTrue(linesBefore === store.lines[t.id])
        // a track from the browser → an imported track on the phone
        val text = TrackCode.fit(SyncTrack(listOf(listOf(TrackPt(46.5, 11.0, 300.0), TrackPt(46.51, 11.01, 320.0))), Activity.HIKE, 4))!!
        browser.saveTrack(id(3), text, "Vigiljoch", clock, web); browserSync()
        phoneSync()
        val got = store.byName("Vigiljoch")
        assertEquals(TourKind.IMPORTED, got.kind)
        assertEquals(4, got.sac)
        assertEquals(listOf(TrackPoint(46.5, 11.0, 300.0), TrackPoint(46.51, 11.01, 320.0)), store.lines[got.id]!!.single())
        // deleted in the browser → recycle bin
        browser.delete(id(3), clock, web); browserSync(); phoneSync()
        assertNotNull(store.list.single { it.id == got.id }.deletedMs)
    }

    @Test fun recordedToursAreNotSynced() {
        store.saveRecorded("Tour 29 Oct")
        phoneSync(); browserSync()
        assertTrue(browser.plans().isEmpty() && browser.tracks().isEmpty())
    }

    @Test fun aConflictKeepsBothVersions() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        val id = browser.plans().single().id
        // both rename while apart; the browser is later (newer wins), the phone's name stays as a copy
        store.update(t) { it.copy(name = "Phone name") }
        clock += 10
        browser.rename(id, "Browser name", clock + 5_000, web)
        browserSync()
        val r = phoneSync()
        assertTrue(r.toursChanged)
        browserSync()
        val want = setOf("Browser name", "Phone name (copy)")
        assertEquals(want, store.live().map { it.name }.toSet())
        assertEquals(want, browser.plans().map { it.title }.toSet())
        // a second pass changes nothing
        phoneSync(); browserSync()
        assertEquals(2, store.live().size)
    }

    /** A-017: a German phone shows the losing version as "… (Kopie)"; the browser keeps " (copy)" and nothing is renamed back. */
    @Test fun aConflictCopyIsShownInThePhonesLanguage() {
        val de = PlanSyncPass(files, store, { server.box(it) }, { n -> rnd.nextBytes(n) }, { clock }, "Pixel 8",
            { "Route" }, AesGcm, PlanSync.copyLabel("Kopie"))
        fun deSync() = de.run { recording }!!.also { clock += 1000 }
        val t = store.savePlanned("Waalweg", listOf(a, b))
        deSync(); browserSync()
        val id = browser.plans().single().id
        store.update(t) { it.copy(name = "Handy") }
        clock += 10
        browser.rename(id, "Browser", clock + 5_000, web)
        browserSync(); deSync(); browserSync()
        assertEquals(setOf("Browser", "Handy (Kopie)"), store.live().map { it.name }.toSet())
        assertEquals(setOf("Browser", "Handy (copy)"), browser.plans().map { it.title }.toSet())
        // more passes: the German name is not sent back as a rename
        deSync(); browserSync()
        val again = deSync().outcome as SyncRound.Outcome.Done
        assertEquals(0, again.pushed)
        assertEquals(setOf("Browser", "Handy (copy)"), browser.plans().map { it.title }.toSet())
        assertEquals(" (copy)", PlanSync.copyLabel(" "))
    }

    /**
     * A-017: the phone is paired; a second browser (laptop + desktop, a friend's PC) shows its own code, the phone scans
     * it → the same check digits and Pair (never "unpair first") → one JOIN item in that browser's fresh mailbox, readable
     * only with that browser's key; it carries the phone's code. The phone keeps its one mailbox, ledger and links; the
     * second browser moves in and sees the phone's routes.
     */
    @Test fun aSecondBrowserIsSentIntoThePhonesMailbox() {
        store.savePlanned("Waalweg", listOf(a, b, c))
        phoneSync(); browserSync()
        val ledgerBefore = files.ledger().write()
        val linksBefore = files.links().write()
        // the second browser: its own fresh code, it has claimed its mailbox and waits (its own hello in it)
        val secretB = ByteArray(32) { (it * 5 + 77).toByte() }
        val keysB = SyncKeys(secretB)
        val webB = SyncFormat.newDevice(ByteArray(8) { 6 })
        val browserB = SyncLedger.empty().also { it.hello(webB, "Firefox on Windows", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(browserB)
        assertEquals(PairStep.JOIN, PairStep.of(keys.mailbox, keysB.mailbox))
        assertEquals(PairStep.ALREADY, PairStep.of(keys.mailbox, keys.mailbox))
        assertEquals(PairStep.PAIR, PairStep.of(null, keysB.mailbox))

        val o = phone.join(secretB)
        assertEquals(SyncRound.Outcome.Done(0, 1, 0), o)
        // the phone: still paired with its mailbox, ledger and links unchanged, nothing new in its mailbox
        assertEquals(keys.mailbox, SyncKeys(files.pairing()!!.secret!!).mailbox)
        assertEquals(ledgerBefore, files.ledger().write())
        assertEquals(linksBefore, files.links().write())
        assertEquals(2, server.itemCount(keysB)) // the browser's hello + the JOIN – nothing else
        assertFalse("the server cannot read the code", server.stored(keysB).contains(PairCode.encode(secret)))
        // the second browser's next pull finds the JOIN, opened with its own key only
        val bRound = SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(browserB)
        assertEquals(0, (bRound as SyncRound.Outcome.Done).unreadable)
        val adopted = SyncJoin.secretIn(browserB)!!
        assertTrue(secret.contentEquals(adopted))
        assertEquals(files.device { ByteArray(it) }, browserB.get(SyncJoin.ID)!!.device) // folder key = the phone's id
        // it moves into the phone's mailbox (deletes its own) and reads from 0: the phone's routes, the phone's hello
        assertEquals(200, server.box(keysB).end().status)
        val moved = SyncLedger.empty().also { it.hello(webB, "Firefox on Windows", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(SyncKeys(adopted), server.box(SyncKeys(adopted)), { ByteArray(12) { (n++).toByte() } }).run(moved)
        assertEquals(listOf("Waalweg"), moved.plans().map { it.title })
        val phoneHello = moved.devices(webB).single { it.role == SyncItem.ROLE_PHONE }
        assertEquals("Pixel 8", phoneHello.name)
        // the phone sees the second browser's hello in its own mailbox now
        phoneSync()
        assertTrue(files.ledger().devices(files.device { ByteArray(it) }).any { it.name == "Firefox on Windows" && it.role == SyncItem.ROLE_BROWSER })
        // scanning the same second code again just writes the JOIN once more (on its current revision)
        val secretC = ByteArray(32) { (it * 9 + 3).toByte() }
        assertEquals(SyncRound.Outcome.Done(0, 1, 0), phone.join(secretC))
        assertEquals(SyncRound.Outcome.Done(0, 1, 0), phone.join(secretC))
        assertEquals(1, server.itemCount(SyncKeys(secretC)))
        // a used-up code (that browser already moved and deleted its mailbox): Ended; offline: Offline
        assertEquals(SyncRound.Outcome.Ended, phone.join(secretB))
        server.offline = true
        assertEquals(SyncRound.Outcome.Offline, phone.join(secretC))
        server.offline = false
        // the own browser's code: nothing to redirect
        assertNull(phone.join(secret))
    }

    /**
     * Field bug 2026-10-31: the browser unpaired itself (its hello as a tombstone, the mailbox stays) – the phone is still
     * paired but no longer "connected" (☰ "Pair with browser" + "Unpaired in the browser"). Scanning a new browser code
     * then JOINs it into the phone's existing mailbox: no new key, the routes stay, the new browser gets them, and once
     * its hello is in the phone's ledger it is connected again.
     */
    @Test fun aBrowserThatUnpairedItselfCanBePairedAgainIntoTheSameMailbox() {
        val me = files.device { ByteArray(it) }
        store.savePlanned("Waalweg", listOf(a, b, c))
        phoneSync()
        assertEquals("paired, no browser hello yet", BrowserLink.WAITING, BrowserLink.of(files.ledger(), me))
        browser.hello(web, "Chrome on Linux", clock, SyncItem.ROLE_BROWSER)
        browserSync(); phoneSync()
        assertEquals(BrowserLink.CONNECTED, BrowserLink.of(files.ledger(), me))
        // the browser unpairs (web sync.ts: its hello written as deleted, pushed, no DELETE of the mailbox)
        assertTrue(browser.delete(SyncFormat.deviceItemId(web), clock, web))
        browserSync()
        val r = phoneSync()
        assertTrue("the mailbox still answers", r.outcome is SyncRound.Outcome.Done)
        assertNotNull("the phone keeps its pairing", files.pairing())
        assertEquals(BrowserLink.UNPAIRED, BrowserLink.of(files.ledger(), me))
        assertNull("no browser name any more", r.peer)

        // a new code from the browser (a fresh mailbox): JOIN – the phone stays paired
        val secretB = ByteArray(32) { (it * 7 + 11).toByte() }
        val keysB = SyncKeys(secretB)
        val webB = SyncFormat.newDevice(ByteArray(8) { 5 })
        val browserB = SyncLedger.empty().also { it.hello(webB, "Chrome on Linux", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(browserB)
        assertEquals(PairStep.JOIN, PairStep.of(SyncKeys(files.pairing()!!.secret!!).mailbox, keysB.mailbox))
        val ledgerBefore = files.ledger().write()
        assertEquals(SyncRound.Outcome.Done(0, 1, 0), phone.join(secretB))
        assertTrue("no new key", secret.contentEquals(files.pairing()!!.secret!!))
        assertEquals(ledgerBefore, files.ledger().write())
        // the browser reads the JOIN, moves into the phone's mailbox and says hello there
        SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(browserB)
        val adopted = SyncJoin.secretIn(browserB)!!
        assertTrue(secret.contentEquals(adopted))
        val moved = SyncLedger.empty().also { it.hello(webB, "Chrome on Linux", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(SyncKeys(adopted), server.box(SyncKeys(adopted)), { ByteArray(12) { (n++).toByte() } }).run(moved)
        assertEquals("no data lost: the browser gets the phone's routes", listOf("Waalweg"), moved.plans().map { it.title })
        val back = phoneSync()
        assertEquals(BrowserLink.CONNECTED, BrowserLink.of(files.ledger(), me))
        assertEquals("Chrome on Linux", back.peer)
        assertEquals(listOf("Waalweg"), store.tours().filter { it.deletedMs == null }.map { it.name })
    }

    @Test fun joinNeedsAPairing() {
        val unpaired = PlanSyncPass(SyncFiles(tmp.newFolder("fresh")), store, { server.box(it) }, { n -> rnd.nextBytes(n) }, { clock },
            "Pixel 8", { "Route" }, AesGcm)
        assertNull(unpaired.join(ByteArray(32) { 4 }))
    }

    /** A-017: the phone's hello says "phone" (role 1), so a browser with several partners knows which hello names the phone. */
    @Test fun thePhonesHelloCarriesThePhoneRole() {
        phoneSync(); browserSync()
        assertEquals(SyncItem.ROLE_PHONE, browser.devices(web).single().role)
    }

    /**
     * Owner 2026-12-06 (250 tours for phone + browser together): the phone's first hello in a mailbox says how many tours it
     * brings (field 14) – planned and imported, not recorded; later changes do not rewrite it.
     */
    @Test fun thePhonesFirstHelloSaysHowManyToursItBrings() {
        store.savePlanned("Waalweg", listOf(a, b))
        store.savePlanned("Ifinger", listOf(a, b))
        store.saveImported("Ultental GPX", listOf(List(50) { i -> TrackPoint((4_660_000 + i * 20) / 1e5, (1_110_000 + i * 10) / 1e5, 600.0 + i) }), emptyList(), Activity.MTB)
        store.saveRecorded("Tour 29 Oct")
        phoneSync(); browserSync()
        assertEquals(3, browser.devices(web).single().tours)
        store.savePlanned("Meran", listOf(a, b))
        phoneSync(); browserSync()
        assertEquals("a later tour does not rewrite the hello", 3, browser.devices(web).single().tours)
    }

    /** A-017: the browser shows the phone by the name the user gave it; without one the model; never fails. */
    @Test fun phoneNameIsTheUsersDeviceNameElseTheModel() {
        assertEquals("Christophs Pixel", PlanSync.deviceName({ " Christophs Pixel " }, "Pixel 8"))
        assertEquals("Pixel 8", PlanSync.deviceName({ null }, "Pixel 8"))
        assertEquals("Pixel 8", PlanSync.deviceName({ "  " }, "Pixel 8"))
        assertEquals("Pixel 8", PlanSync.deviceName({ throw SecurityException("not allowed") }, "Pixel 8"))
        assertEquals("Android", PlanSync.deviceName({ null }, null))
        assertEquals("Android", PlanSync.deviceName({ null }, " "))
    }

    /** My routes / the ⟳ during a tour (Chriss 2026-12-13): the browser's tour comes in, nothing waits. */
    @Test fun aPassDuringARecordingBringsTheBrowsersTour() {
        browser.save(id(1), plan(listOf(a, b)), "Planned meanwhile", clock, web); browserSync()
        recording = true
        val r = phoneSync()
        assertFalse(r.skippedForRecording)
        assertTrue(r.toursChanged)
        assertEquals("Planned meanwhile", store.list.single().name)
    }

    /**
     * Field bug 2026-10-31 (owner: "the phone says paired and the planner says nothing"): paired while a tour recorded –
     * the phone skipped every pass, so its hello never reached the browser, which waited ("Warten auf Handy") forever.
     * Now the scan arms one handshake that runs also during a tour: the phone's hello goes up, one pull shows the
     * browser's hello (WAITING → CONNECTED); no route goes up, nothing comes into the tours, the tour data is not even
     * read; then nothing more until the tour has ended – then the routes sync both ways.
     */
    @Test fun pairingDuringATourSaysHelloButTheRoutesWaitForTheTourEnd() {
        val me = files.device { ByteArray(it) }
        store.savePlanned("Waalweg", listOf(a, b, c))
        // the phone's route is in its ledger, still to upload (an earlier pass that did not reach the server)
        server.offline = true; phoneSync(); server.offline = false
        // the browser shows its code: its hello waits in the new mailbox; it has a route of its own too
        browser.hello(web, "Chrome on Linux", clock, SyncItem.ROLE_BROWSER)
        browser.save(id(1), plan(listOf(a, b)), "From the browser", clock, web)
        val peak = com.onpath.app.search.Place("n:12", "Mutspitze", "peak", 46.7203, 11.1251)
        com.onpath.app.sync.PlaceSync(com.onpath.app.search.SearchStore::encode, com.onpath.app.search.SearchStore::decode)
            .export(browser, com.onpath.app.search.SavedPlaces(null, listOf(peak)), clock, web)
        browserSync()
        recording = true
        // the scan (PlanSync.pair): the ledger forgotten, the pairing stored, one handshake armed
        files.saveLedger(files.ledger().also { it.forget() })
        assertEquals("paired, the browser not seen yet", BrowserLink.WAITING, BrowserLink.of(files.ledger(), me))
        val gate = PassGate()
        assertEquals("no scan: nothing during a tour", PassGate.Step.SKIP, gate.next(touring = true))
        gate.arm()
        assertEquals(PassGate.Step.HANDSHAKE, gate.next(touring = true))
        val noTours = object : TourStore {
            override fun tours() = error("tour data read during a tour")
            override fun segments(id: Long) = error("tour data read during a tour")
            override fun deletedForGood() = store.deletedForGood()
            override fun count() = store.count() // the one thing allowed: how many, no tour read
            override fun addPlan(name: String, plan: PlanContent, createdMs: Long, uuid: String?) = error("tour written during a tour")
            override fun replacePlan(t: com.onpath.app.data.Tour, plan: PlanContent) = error("tour written during a tour")
            override fun addTrack(name: String, track: TrackContent, createdMs: Long, uuid: String?) = error("tour written during a tour")
            override fun replaceTrack(t: com.onpath.app.data.Tour, track: TrackContent) = error("tour written during a tour")
            override fun rename(t: com.onpath.app.data.Tour, name: String) = error("tour written during a tour")
            override fun setCreated(t: com.onpath.app.data.Tour, createdMs: Long) = error("tour written during a tour")
            override fun setFavourite(t: com.onpath.app.data.Tour, favourite: Boolean) = error("tour written during a tour")
            override fun toBin(t: com.onpath.app.data.Tour) = error("tour written during a tour")
            override fun fromBin(t: com.onpath.app.data.Tour) = error("tour written during a tour")
        }
        val places = CorePlaceSyncTest.MemoryPlaces()
        val touring = PlanSyncPass(files, noTours, { server.box(it) }, { n -> rnd.nextBytes(n) }, { clock }, "Pixel 8",
            { "Route" }, AesGcm, places = places)
        val r = touring.handshake()!!
        clock += 1000
        assertTrue(r.outcome is SyncRound.Outcome.Done)
        assertTrue("the routes wait for the tour end", r.skippedForRecording)
        assertEquals("Chrome on Linux", r.peer)
        assertEquals("the browser's hello seen", BrowserLink.CONNECTED, BrowserLink.of(files.ledger(), me))
        assertEquals("not a good pass: no 'synced' time", 0L, files.lastOk())
        assertEquals("the kept place waits too", listOf(browser.places().single().id), files.links().pending.filter { files.ledger().get(it)?.kind == SyncItem.PLACE })
        assertTrue(places.s.favourites.isEmpty())
        assertEquals("the phone's route stays to upload", listOf("Waalweg"),
            files.ledger().outbox().filter { it.item.kind == SyncItem.PLAN }.map { it.item.title })
        // the browser sees the phone – and no route of the phone yet
        browserSync()
        assertEquals("Pixel 8", browser.devices(web).single { it.role == SyncItem.ROLE_PHONE }.name)
        // the handshake's hello says how many tours the phone brings – counted, no tour read (the browser pairs at 500)
        assertEquals(1, browser.devices(web).single { it.role == SyncItem.ROLE_PHONE }.tours)
        assertEquals(listOf("From the browser"), browser.plans().map { it.title })
        assertEquals(listOf("Waalweg"), store.list.map { it.name })
        // the tour goes on: no more handshakes, no loop
        assertEquals(PassGate.Step.SKIP, gate.next(touring = true))
        assertEquals(PassGate.Step.SKIP, gate.next(touring = true))
        // after the tour: the full pass – both ways
        recording = false
        assertEquals(PassGate.Step.FULL, gate.next(touring = false))
        val after = phoneSync()
        assertFalse(after.skippedForRecording)
        assertTrue(files.lastOk() > 0)
        assertEquals(setOf("Waalweg", "From the browser"), store.live().map { it.name }.toSet())
        browserSync()
        assertEquals(setOf("Waalweg", "From the browser"), browser.plans().map { it.title }.toSet())
        assertEquals("the count stays the phone's own route, not the browser's", 1, browser.devices(web).single { it.role == SyncItem.ROLE_PHONE }.tours)
    }

    /**
     * Owner 2026-10-31, the second half: after a scan the phone said "connected" while the browser still waited – an old
     * live hello of an earlier browser was in the ledger. A JOIN scan waits for a hello after it ([PairScan], kept in
     * sync/scan.txt): WAITING until the scanned browser said hello, then CONNECTED; a handshake during a tour finds it.
     */
    @Test fun anOldBrowserHelloIsNotTheBrowserJustScanned() {
        val me = files.device { ByteArray(it) }
        browser.hello(web, "Chrome on Linux", clock, SyncItem.ROLE_BROWSER)
        browserSync(); phoneSync()
        assertEquals(BrowserLink.CONNECTED, BrowserLink.of(files.ledger(), me))
        clock += 3_600_000
        // another browser's code, scanned during a tour (PlanSync.join: the scan noted, then the JOIN)
        recording = true
        val secretB = ByteArray(32) { (it * 7 + 11).toByte() }
        val keysB = SyncKeys(secretB)
        val webB = SyncFormat.newDevice(ByteArray(8) { 5 })
        val waitingB = SyncLedger.empty().also { it.hello(webB, "Firefox on Windows", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(waitingB)
        files.saveScan(PairScan.of(files.ledger(), me, clock))
        assertEquals(SyncRound.Outcome.Done(0, 1, 0), phone.join(secretB))
        clock += 1000
        assertEquals("the old browser's hello is no sign", BrowserLink.WAITING, BrowserLink.of(files.ledger(), me, files.scan()))
        // a handshake before the browser read the JOIN: still waiting
        phone.handshake()
        assertEquals(BrowserLink.WAITING, BrowserLink.of(files.ledger(), me, files.scan()))
        // the browser reads the JOIN, moves into the phone's mailbox and says hello there
        SyncRound(keysB, server.box(keysB), { ByteArray(12) { (n++).toByte() } }).run(waitingB)
        val moved = SyncLedger.empty().also { it.hello(webB, "Firefox on Windows", clock, SyncItem.ROLE_BROWSER) }
        SyncRound(SyncKeys(SyncJoin.secretIn(waitingB)!!), server.box(keys), { ByteArray(12) { (n++).toByte() } }).run(moved)
        phone.handshake()
        assertEquals(BrowserLink.CONNECTED, BrowserLink.of(files.ledger(), me, files.scan()))
        // a restart reads the same scan: the file holds it
        assertEquals(files.scan(), SyncFiles(files.dir).scan())
        phone.forgetHere()
        assertNull("unpair forgets the scan", files.scan())
    }

    @Test fun aFailedSaveIsTriedAgain() {
        browser.save(id(1), plan(listOf(a, b)), "Try again", clock, web); browserSync()
        store.failWrites = 1
        val r = phoneSync()
        assertEquals(1, r.failed)
        assertTrue(store.list.isEmpty())
        assertTrue(files.links().pending.isNotEmpty())
        phoneSync()
        assertEquals("Try again", store.list.single().name)
        assertTrue(files.links().pending.isEmpty())
    }

    @Test fun unpairEndsTheMailboxAndKeepsEveryRoute() {
        store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        assertEquals(200, phone.unpair())
        assertTrue(server.ended(keys))
        assertEquals(0, server.itemCount(keys))
        assertNull(files.pairing())
        assertEquals(1, store.live().size)
        assertNull(phone.run { false }) // not paired: no pass
        // the browser learns it on its next round (its plans stay there too)
        assertEquals(SyncRound.Outcome.Ended, browserSync())
        assertEquals(1, browser.plans().size)
        // a new pairing: every route goes to the new mailbox
        val second = ByteArray(32) { 77 }
        files.savePairing(second, clock)
        phoneSync()
        assertEquals(2, server.itemCount(SyncKeys(second))) // the route + the hello
    }

    @Test fun endedInTheBrowserKeepsTheRoutes() {
        store.savePlanned("Waalweg", listOf(a, b))
        phoneSync()
        server.box(keys).end() // the browser unpaired
        val r = phoneSync()
        assertEquals(SyncRound.Outcome.Ended, r.outcome)
        phone.forgetHere()
        assertNull(files.pairing())
        assertEquals(1, store.live().size)
        // the ledger keeps the route, to upload on a new pairing
        assertEquals(1, files.ledger().outbox().size)
    }

    @Test fun offlineKeepsEverythingForLater() {
        store.savePlanned("Offline", listOf(a, b))
        server.offline = true
        assertEquals(SyncRound.Outcome.Offline, phoneSync().outcome)
        server.offline = false
        phoneSync(); browserSync()
        assertEquals(listOf("Offline"), browser.plans().map { it.title })
    }

    // ---- field bug 2026-11-12 („Bad Honnef → Bonn“): one browser Save after 4 quiet days made a phone tour vanish ----
    // The rules (docs/design/sync-research-2026-11-12.md, owner 2026-11-12): the version seen decides, not the clock;
    // an old pending change from the browser never pushes away what the phone saved since.
    private val days = 24 * 3600_000L

    @Test fun anOldBrowserDeleteNeverBinsATourThePhoneSavedSince() {
        val t = store.savePlanned("Bonn", listOf(a, b))
        phoneSync(); browserSync()
        val id = browser.plans().single().id
        // the browser deleted it long ago (its clock even runs ahead) – waiting, never sent (Save sends it later)
        browser.delete(id, clock + 10 * days, web)
        // four quiet days; the phone saves the tour anew (Bad Honnef → Bonn)
        clock += 4 * days
        store.update(t) { it.copy(name = "Bad Honnef → Bonn", waypoints = listOf(a, c).map { p -> GpxWaypoint(p.lat, p.lon, null) }) }
        phoneSync()
        browserSync() // the browser's Save: everything waiting goes
        phoneSync(); browserSync()
        val live = store.list.single { it.id == t.id }
        assertNull("never to the recycle bin – the phone saved it after the browser's delete", live.deletedMs)
        assertEquals("Bad Honnef → Bonn", live.name)
        assertEquals(listOf(a, c), live.waypoints.map { GeoPoint(it.lat, it.lon) })
        assertEquals(listOf("Bad Honnef → Bonn"), browser.plans().map { it.title })
    }

    @Test fun anOldBrowserEditNeverOverwritesATourThePhoneSavedSince() {
        val t = store.savePlanned("Bonn", listOf(a, b))
        phoneSync(); browserSync()
        val id = browser.plans().single().id
        browser.rename(id, "Old browser name", clock + 10 * days, web) // waiting, clock ahead
        clock += 4 * days
        store.update(t) { it.copy(name = "Bad Honnef → Bonn") }
        phoneSync()
        browserSync(); phoneSync(); browserSync()
        val live = store.list.single { it.id == t.id }
        assertNull(live.deletedMs)
        assertEquals("the phone's tour keeps its name and points", "Bad Honnef → Bonn", live.name)
        val want = setOf("Bad Honnef → Bonn", "Old browser name (copy)") // the browser's old edit at most as a copy
        assertEquals(want, store.live().map { it.name }.toSet())
        assertEquals(want, browser.plans().map { it.title }.toSet())
    }

    // ---- field bug 2026-11-12 (donald, owner's Pixel): a re-pairing brought 52 routes the phone already had back as NEW ----
    // The phone was reinstalled: its tours came back from Android's backup, its sync files (links, ledger) did not. Its
    // first pass gave every tour a new item id, while the browser's folder still held the same tours under the old ids
    // and sent them after the pairing – the phone added each of them as a new route (same name, other uuid).

    @Test fun aReinstalledPhoneNeverGetsItsOwnRoutesBackAsNew() {
        store.savePlanned("Waalweg", listOf(a, b), names = mapOf(1 to "Leiter Alm"))
        store.savePlanned("Bad Honnef → Bonn", listOf(a, c))
        store.saveImported("Ritten.gpx", listOf(listOf(TrackPoint(a.lat, a.lon, 500.0), TrackPoint(b.lat, b.lon, 520.0))))
        phoneSync(); browserSync()
        val oldIds = (browser.plans() + browser.tracks()).filter { it.isUserItem && !it.deleted }.map { it.id }.toSet()
        assertEquals(3, oldIds.size)
        // reinstall: the tours stay (backup), the sync files are gone; a new pairing (new mailbox) – the browser's folder
        // comes along with its old ids, waiting, and the browser sends them right after the pairing
        val second = ByteArray(32) { 51 }
        val keys2 = SyncKeys(second)
        val files2 = SyncFiles(tmp.newFolder("sync-reinstalled")).also { it.savePairing(second, clock) }
        val phone2 = PlanSyncPass(files2, store, { server.box(it) }, { n -> rnd.nextBytes(n) }, { clock }, "Pixel 8",
            { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm)
        fun phone2Sync() = phone2.run { false }!!.also { clock += 1000 }
        browser.restart()
        val browser2 = SyncRound(keys2, server.box(keys2), { ByteArray(12) { (n++).toByte() } })
        fun browser2Sync() = browser2.run(browser).also { clock += 1000 }
        browser2Sync()
        phone2Sync(); browser2Sync(); phone2Sync(); browser2Sync(); phone2Sync()
        assertEquals("each route once on the phone", listOf("Bad Honnef → Bonn", "Ritten.gpx", "Waalweg"),
            store.live().map { it.name }.sorted())
        val inBrowser = (browser.plans() + browser.tracks()).filter { it.isUserItem && !it.deleted }
        assertEquals("each route once in the browser", listOf("Bad Honnef → Bonn", "Ritten.gpx", "Waalweg"),
            inBrowser.map { it.title.orEmpty() }.sorted())
        assertEquals("the browser's ids are kept", oldIds, inBrowser.map { it.id }.toSet())
        // and it stays so: more passes add nothing
        phone2Sync(); browser2Sync(); phone2Sync()
        assertEquals(3, store.live().size)
    }

    @Test fun twoDifferentRoutesWithTheSameNameStayTwo() {
        store.savePlanned("Runde", listOf(a, b))
        phoneSync(); browserSync()
        // the browser saves another route with the same name but other points: a new route on the phone
        browser.save(id(7), plan(listOf(b, c)), "Runde", clock, web)
        browserSync(); phoneSync()
        assertEquals(2, store.live().count { it.name == "Runde" })
    }

    // ---- favourites (owner 2026-11-13): the star travels with plans and imported tracks (item field 9) ----

    @Test fun aStarTravelsBothWaysWithoutATagOrAnEcho() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        val g = store.saveImported("Ritten.gpx", listOf(listOf(TrackPoint(a.lat, a.lon, 500.0), TrackPoint(b.lat, b.lon, 520.0))))
        phoneSync(); browserSync()
        assertTrue((browser.plans() + browser.tracks()).all { it.favourite != true })
        // starred on the phone → starred in the browser
        store.update(t) { it.copy(favourite = true) }; store.update(g) { it.copy(favourite = true) }
        phoneSync(); browserSync()
        assertEquals(true, browserPlan("Waalweg").favourite)
        assertEquals(true, browser.tracks().single().favourite)
        // nothing echoes
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
        // the star taken away in the browser → gone on the phone, the route is not tagged "Changed"
        browser.setFavourite(browserPlan("Waalweg").id, false, clock, web); browserSync()
        val r = phoneSync()
        assertFalse(store.byName("Waalweg").favourite)
        assertTrue(store.byName("Ritten.gpx").favourite)
        assertTrue(r.toursChanged)
        assertNull(files.marks.of(t.uuid))
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
    }

    @Test fun aStarredRouteFromTheBrowserArrivesStarred() {
        browser.save(id(1), plan(listOf(a, b)), "Meran → Vellau", clock, web, favourite = true)
        browser.save(id(2), plan(listOf(a, c)), "Lana", clock, web)
        browserSync(); phoneSync()
        assertTrue(store.byName("Meran → Vellau").favourite)
        assertFalse(store.byName("Lana").favourite)
    }

    /**
     * An older page (no field 9) renames a starred route: the phone keeps its star and says it again; existing routes
     * without a star are no reason to upload anything after the update.
     */
    @Test fun anOlderPageNeverTakesAStarAwayAndNoRouteGoesUpAgain() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        store.savePlanned("Lana", listOf(a, c))
        phoneSync(); browserSync()
        store.update(t) { it.copy(favourite = true) }
        phoneSync(); browserSync()
        // the older page: it knows no star – its rename writes the item without field 9
        val old = olderPage(browser)
        old.rename(old.plans().single { it.title == "Waalweg" }.id, "Algunder Waalweg", clock, web)
        assertNull(old.plans().single { it.title == "Algunder Waalweg" }.favourite)
        SyncRound(keys, server.box(keys), { ByteArray(12) { (n++).toByte() } }).run(old); clock += 1000
        phoneSync()
        assertTrue("the phone keeps its star", store.byName("Algunder Waalweg").favourite)
        phoneSync() // its next pass says the star again (the item from the older page said none)
        browserSync()
        assertEquals("the phone said its star again", true, browserPlan("Algunder Waalweg").favourite)
        assertFalse(browserPlan("Lana").favourite == true)
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
    }

    // a star never makes a copy (owner 2026-11-13): a star-only change takes the other side's edit; a delete wins over it

    /** The phone stars a route the browser renamed meanwhile (unseen): one route, the new name, starred – no copy. */
    @Test fun aStarMeetingAnUnseenRenameKeepsTheRenameAndTheStar() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        browser.rename(browserPlan("Waalweg").id, "Algunder Waalweg", clock, web); browserSync()
        store.update(t) { it.copy(favourite = true) } // starred on the phone before it saw the rename
        phoneSync(); browserSync(); phoneSync(); browserSync()
        assertEquals(listOf("Algunder Waalweg"), store.live().map { it.name })
        assertEquals(listOf("Algunder Waalweg"), browser.plans().map { it.title })
        assertTrue(store.byName("Algunder Waalweg").favourite)
        assertEquals(true, browserPlan("Algunder Waalweg").favourite)
    }

    /** The star lands first, the browser's rename (made before it saw the star) after: the rename and the star, no copy. */
    @Test fun aStarThatLandsFirstKeepsABrowserRename() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        browser.rename(browserPlan("Waalweg").id, "Algunder Waalweg", clock, web) // waiting in the browser
        store.update(t) { it.copy(favourite = true) }; phoneSync()
        browserSync(); phoneSync(); browserSync()
        assertEquals(listOf("Algunder Waalweg"), store.live().map { it.name })
        assertEquals(listOf("Algunder Waalweg"), browser.plans().map { it.title })
        assertTrue(store.byName("Algunder Waalweg").favourite)
        assertEquals(true, browserPlan("Algunder Waalweg").favourite)
    }

    /** The browser's delete lands first, the phone starred offline: the delete wins – the route goes to the bin, no copy. */
    @Test fun aBrowserDeleteThatLandsFirstWinsOverAStar() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        browser.delete(browserPlan("Waalweg").id, clock, web); browserSync()
        store.update(t) { it.copy(favourite = true) }
        phoneSync(); browserSync(); phoneSync(); browserSync()
        assertTrue("nothing live on the phone", store.live().isEmpty())
        assertNotNull("in the recycle bin", store.list.single { it.id == t.id }.deletedMs)
        assertTrue(browser.plans().isEmpty())
    }

    /** The star lands first, the browser's delete (made before it saw the star) after: the delete still wins. */
    @Test fun aStarThatLandsFirstNeverUndoesABrowserDelete() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        browser.delete(browserPlan("Waalweg").id, clock, web) // waiting in the browser
        store.update(t) { it.copy(favourite = true) }; phoneSync()
        browserSync(); phoneSync(); browserSync()
        assertTrue(browser.plans().isEmpty())
        assertTrue(store.live().isEmpty())
        assertNotNull(store.list.single { it.id == t.id }.deletedMs)
    }

    /** A star set while a browser change waits (during a recording) survives its import and then reaches the browser. */
    @Test fun aStarSetWhileAChangeWaitsSurvives() {
        val t = store.savePlanned("Waalweg", listOf(a, b))
        phoneSync(); browserSync()
        browser.rename(browserPlan("Waalweg").id, "Algunder Waalweg", clock, web); browserSync()
        recording = true; phoneSync() // the rename waits
        store.update(t) { it.copy(favourite = true) } // starred during the tour
        recording = false; phoneSync()
        assertEquals("Algunder Waalweg", store.list.single { it.id == t.id }.name)
        assertTrue("the star set meanwhile stays", store.list.single { it.id == t.id }.favourite)
        phoneSync(); browserSync()
        assertEquals(true, browserPlan("Algunder Waalweg").favourite)
        assertEquals(1, browser.plans().size)
    }

    /**
     * A multi-day tour from the browser (owner 2026-11-17, docs/design/multi-day-tours.md): the phone saves it as a
     * normal route (its store keeps the days from stage 4 on) and never sends it back without its days – passes on both
     * sides leave the browser's N, limits, night marks and description as they were; the days reach [PlanContent].
     */
    @Test fun aMultiDayTourFromTheBrowserKeepsItsDays() {
        val d = GeoPoint(46.70020, 11.17110)
        val tour = SharedPlan(listOf(a, b, c, d), Activity.BIKE_TOURING, 2, names = mapOf(2 to "Gasthof Post"), days = 3,
            limits = com.onpath.app.routing.DayLimits(300, 1000),
            nights = mapOf(1 to com.onpath.app.routing.NightMark.OVERNIGHT,
                2 to com.onpath.app.routing.NightMark(com.onpath.app.routing.Hotel("Gasthof Post", link = "https://b.example/p"))),
            description = "Drei Tage")
        val code = PlanCode.encode(tour)
        browser.save(id(3), code, "Drei Tage", clock, web)
        browserSync()
        phoneSync()
        val t = store.byName("Drei Tage")
        assertEquals(listOf(a, b, c, d), t.waypoints.map { GeoPoint(it.lat, it.lon) })
        assertEquals("Gasthof Post", t.waypoints[2].name)
        repeat(2) { phoneSync(); browserSync() }
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
        assertEquals(code, browserPlan("Drei Tage").plan)
        val content = RouteItems.planContent(browserPlan("Drei Tage"))!!
        assertEquals(3, content.days); assertEquals(tour.nights, content.nights); assertEquals("Drei Tage", content.description)
        // two items compare with their days; the phone's route with an item without them while it cannot keep them
        val noDays = PlanCode.encode(tour.copy(days = null, nights = emptyMap()))
        assertFalse(RouteItems.samePlan(code, noDays))
        assertTrue(RouteItems.samePlan(code, noDays, days = false))
        // a point moved in the browser still changes the phone's route
        browser.save(id(3), PlanCode.encode(tour.copy(points = listOf(a, c, c, d))), "Drei Tage", clock, web); browserSync()
        phoneSync()
        assertEquals(listOf(a, c, c, d), store.byName("Drei Tage").waypoints.map { GeoPoint(it.lat, it.lon) })
        // the phone's store keeps the days (stage 4)
        assertEquals("…and waits to be routed (no numbers until then, captain 2026-12-05)", com.onpath.app.data.MultiDay.of(tour)!!.copy(routePending = true), store.byName("Drei Tage").days)
    }

    /**
     * Stage 4 ([RouteItems.PHONE_KEEPS_DAYS]): the phone stores a multi-day tour with its days; a night set in the browser
     * comes in; the phone's own change (a day edit written back) goes out WITH the days – no pass ever drops the browser's
     * nights, also not when the phone changed only the points.
     */
    @Test fun thePhoneKeepsAndSendsTheDays() {
        assertTrue(RouteItems.PHONE_KEEPS_DAYS)
        val d = GeoPoint(46.70020, 11.17110)
        val tour = SharedPlan(listOf(a, b, c, d), Activity.BIKE_TOURING, 2, days = 3,
            nights = mapOf(1 to com.onpath.app.routing.NightMark.OVERNIGHT))
        browser.save(id(4), PlanCode.encode(tour), "Drei Tage", clock, web)
        browserSync(); phoneSync()
        assertEquals(3, store.byName("Drei Tage").days?.days)
        assertEquals(mapOf(1 to com.onpath.app.routing.NightMark.OVERNIGHT), store.byName("Drei Tage").days?.nights)
        // a hotel on night 2 set in the browser comes in
        val hotel = com.onpath.app.routing.NightMark(com.onpath.app.routing.Hotel("Gasthof Post", link = "https://b.example/p"))
        val withHotel = tour.copy(nights = tour.nights + (2 to hotel), names = mapOf(2 to "Gasthof Post"))
        browser.save(id(4), PlanCode.encode(withHotel), "Drei Tage", clock, web); browserSync()
        phoneSync()
        assertEquals(hotel, store.byName("Drei Tage").days?.nights?.get(2))
        repeat(2) { phoneSync(); browserSync() }
        assertEquals(PlanCode.encode(withHotel), browserPlan("Drei Tage").plan)
        // the phone changes the route (a point added on day 1, the marks moved with their points): it goes out with the days
        val e = GeoPoint(46.67500, 11.14000)
        val t = store.byName("Drei Tage")
        val after = com.onpath.app.routing.PlanDays.afterEdit(withHotel, listOf(a, e, b, c, d))
        store.update(t) { it.copy(waypoints = after.points.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, after.names[i]) },
            days = com.onpath.app.data.MultiDay.of(after)) }
        phoneSync(); browserSync()
        val got = PlanCode.decode(browserPlan("Drei Tage").plan!!)!!
        assertEquals(listOf(a, e, b, c, d), got.points)
        assertEquals(3, got.days)
        assertEquals(mapOf(2 to com.onpath.app.routing.NightMark.OVERNIGHT, 3 to hotel), got.nights)
        assertEquals(0, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
        // a normal route saved on the phone stays a normal route in the browser
        store.savePlanned("Waalweg", listOf(a, b)); phoneSync(); browserSync()
        assertNull(PlanCode.decode(browserPlan("Waalweg").plan!!)!!.days)
    }

    /** [l] as an older page keeps it: every item without field 9 (it skips the tag). */
    private fun olderPage(l: SyncLedger): SyncLedger {
        val lines = l.write().split('\n').filter { it.isNotBlank() }
        return SyncLedger.read((listOf(lines.first()) + lines.drop(1).map { line ->
            val p = line.split(' ')
            val item = SyncFormat.decode(SyncFormat.fromText(p[2])!!)!!.copy(favourite = null)
            "${p[0]} ${p[1]} ${SyncFormat.toText(SyncFormat.encode(item))}"
        }).joinToString("\n"))
    }

    private fun id(k: Int) = SyncFormat.newId(ByteArray(16) { k.toByte() })
    private fun plan(points: List<GeoPoint>, act: Activity = Activity.HIKE, names: Map<Int, String> = emptyMap()) =
        PlanCode.encode(SharedPlan(points, act, 2, names = names))

    /**
     * Schema 11 → 12 (Chriss 2026-11-29, found before the first start on a phone): the update of the app is no edit – the plans
     * saved before keep an unknown marked-trails level, the first sync after it sends nothing. Filling the level in sent them all.
     */
    @Test fun anUpdateOfTheTourDatabaseSendsNoPlan() {
        val file = tmp.newFile("onpath.db").also { it.delete() }
        val old = java.sql.DriverManager.getConnection("jdbc:sqlite:${file.path}")
        fun x(sql: String) = old.createStatement().use { it.execute(sql) }
        com.onpath.app.data.TourSchema.CREATE.forEach { x(it) }
        for (t in listOf("tours", "tour_plan")) x("ALTER TABLE $t DROP COLUMN trails")
        x("ALTER TABLE points DROP COLUMN way") // a version-11 database (schema 13 added it)
        x("ALTER TABLE tours DROP COLUMN draft_of") // … and schema 14 draft_of
        val wps = com.onpath.app.data.TourJson.waypointsToJson(listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) })
        val days = com.onpath.app.data.MultiDay(2, nights = mapOf(1 to com.onpath.app.routing.NightMark.OVERNIGHT)).toJson()
        x("INSERT INTO tours(kind, name, created, activity, sac, uuid, waypoints, pinned) VALUES ('PLANNED', 'Waalweg', 1, 'HIKE', 2, 'u1', '$wps', '[]')")
        x("INSERT INTO tours(kind, name, created, activity, sac, uuid, waypoints, pinned, days) VALUES ('PLANNED', 'Reise', 2, 'BIKE_TOURING', 2, 'u2', '$wps', '[]', '$days')")
        // the app before the update: the same two plans, synced
        store.list += com.onpath.app.data.Tour(1, TourKind.PLANNED, "Waalweg", 1, "HIKE", 2, 0.0, 0.0, 0.0, 0.0, "done",
            listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) }, uuid = "u1")
        store.list += com.onpath.app.data.Tour(2, TourKind.PLANNED, "Reise", 2, "BIKE_TOURING", 2, 0.0, 0.0, 0.0, 0.0, "done",
            listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) }, uuid = "u2", days = com.onpath.app.data.MultiDay.fromJson(days))
        phoneSync()
        val before = files.ledger().entries.mapValues { it.value.item }
        // the update, then the plans as the new app reads them from the upgraded database
        for (step in com.onpath.app.data.TourSchema.stepsFrom(11)) x(step.sql)
        old.close()
        val upgraded = com.onpath.app.testkit.JdbcTours(file.path)
        val plans = upgraded.listTours()
        assertEquals(listOf("Reise", "Waalweg"), plans.map { it.name }.sorted())
        store.list.clear(); store.list += plans
        val r = phoneSync()
        assertEquals("nothing sent", 0, (r.outcome as SyncRound.Outcome.Done).pushed)
        assertEquals("no item changed", before, files.ledger().entries.mapValues { it.value.item })
        // the counter-check: a filled level would be an edit of both
        store.list.replaceAll { it.copy(trails = 1) }
        assertEquals(2, (phoneSync().outcome as SyncRound.Outcome.Done).pushed)
        upgraded.close()
        theUpdateFrom01823LosesNothingAndSendsNothing()
    }

    /**
     * The database as release 0.18.23 made it (schema 14, its statements word for word) → 15 (`deleted_tours`): the real tables under the
     * pass, with tours, the recycle bin, a draft, a recording and the links. Nothing is lost, nothing is sent; then every way a tour's
     * row goes on the phone says the right thing.
     */
    private fun theUpdateFrom01823LosesNothingAndSendsNothing() {
        val path = File(tmp.root, "v01823.db").path
        val old = java.sql.DriverManager.getConnection("jdbc:sqlite:$path")
        fun x(sql: String) = old.createStatement().use { it.execute(sql) }
        fun dump() = listOf("tours", "points", "tour_plan").associateWith { t -> old.createStatement().use { s -> s.executeQuery("SELECT * FROM $t ORDER BY rowid").use { r ->
            buildList { while (r.next()) add((1..r.metaData.columnCount).map { r.getString(it) }) } } } }
        x("""CREATE TABLE tours(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            kind TEXT NOT NULL, name TEXT NOT NULL, created INTEGER NOT NULL,
            activity TEXT, sac INTEGER NOT NULL DEFAULT 3,
            distance REAL NOT NULL DEFAULT 0, ascent REAL NOT NULL DEFAULT 0,
            descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0,
            state TEXT NOT NULL DEFAULT 'done', waypoints TEXT,
            uuid TEXT, pinned TEXT, deleted_at INTEGER, rides TEXT, draft INTEGER NOT NULL DEFAULT 0, difficulty TEXT,
            favourite INTEGER NOT NULL DEFAULT 0, days TEXT, anchors TEXT, trails INTEGER, draft_of INTEGER)""")
        x("CREATE INDEX tours_uuid ON tours(uuid)")
        x("""CREATE TABLE points(
            tour_id INTEGER NOT NULL, seq INTEGER NOT NULL, seg INTEGER NOT NULL,
            lat REAL NOT NULL, lon REAL NOT NULL, ele REAL, time INTEGER, acc REAL, way TEXT)""")
        x("CREATE INDEX points_tour ON points(tour_id, seq)")
        x("""CREATE TABLE IF NOT EXISTS tour_plan(
            tour_id INTEGER PRIMARY KEY, name TEXT, activity TEXT NOT NULL, sac INTEGER NOT NULL,
            waypoints TEXT NOT NULL, pinned TEXT, line TEXT,
            distance REAL NOT NULL DEFAULT 0, ascent REAL NOT NULL DEFAULT 0, descent REAL NOT NULL DEFAULT 0,
            duration REAL NOT NULL DEFAULT 0, source_uuid TEXT, updated INTEGER NOT NULL, anchors TEXT, day INTEGER, trails INTEGER)""")
        val wps = com.onpath.app.data.TourJson.waypointsToJson(listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) })
        fun row(id: Int, kind: String, name: String, more: String = "0, 0, NULL") {
            x("INSERT INTO tours(id, kind, name, created, activity, sac, uuid, waypoints, pinned, draft, favourite, trails) VALUES ($id, '$kind', '$name', $id, 'HIKE', 2, 'v$id', '$wps', '[]', $more)")
            listOf(a, b, c).forEachIndexed { i, p -> x("INSERT INTO points(tour_id, seq, seg, lat, lon, ele) VALUES ($id, $i, 0, ${p.lat}, ${p.lon}, 600)") }
        }
        row(1, "PLANNED", "Waalweg", "0, 1, 1"); row(2, "PLANNED", "Ifinger"); row(3, "IMPORTED", "Ultental GPX")
        row(4, "PLANNED", "Im Papierkorb"); row(5, "PLANNED", "Entwurf", "1, 0, NULL"); row(6, "RECORDED", "Gefahren")
        x("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, updated) VALUES (6, 'Waalweg', 'HIKE', 2, '$wps', 1)")

        val secret2 = ByteArray(32) { (it * 5 + 1).toByte() }
        val keys2 = SyncKeys(secret2)
        val files2 = SyncFiles(tmp.newFolder("sync01823")).also { it.savePairing(secret2, clock) }
        val browser2 = SyncLedger.empty()
        fun browserSees(): List<String?> {
            assertTrue(SyncRound(keys2, server.box(keys2), { ByteArray(12) { (n++).toByte() } }).run(browser2) is SyncRound.Outcome.Done)
            return (browser2.plans() + browser2.tracks()).map { it.title }.sortedBy { it }
        }
        fun <T> app(f: (com.onpath.app.testkit.JdbcTours, () -> Int) -> T): T = com.onpath.app.testkit.JdbcTours(path).use { db ->
            val pass = PlanSyncPass(files2, JdbcTourStore(db) { clock }, { server.box(it) }, { k -> rnd.nextBytes(k) }, { clock }, "Pixel 8",
                { if (it == SyncItem.TRACK) "Track" else "Route" }, AesGcm)
            f(db) { clock += 1000; (pass.run { false }!!.outcome as SyncRound.Outcome.Done).pushed }
        }
        // 0.18.23: everything synced, one tour in the recycle bin
        app { db, sync -> sync(); db.setDeleted(4, clock); sync(); assertEquals("settled", 0, sync()) }
        val saved = listOf("Ifinger", "Ultental GPX", "Waalweg")
        assertEquals(saved, browserSees())
        val rows = dump(); val links = files2.links().all.toMap()
        assertEquals(6, rows["tours"]!!.size); assertEquals(18, rows["points"]!!.size); assertEquals(4, links.size)

        // the update
        com.onpath.app.data.TourSchema.tablesFrom(14).forEach { x(it) }
        com.onpath.app.data.TourSchema.stepsFrom(14).forEach { x(it.sql) }
        app { db, sync ->
            val items = files2.ledger().entries.mapValues { it.value.item }
            assertEquals("nothing sent", 0, sync())
            assertEquals("no item changed", items, files2.ledger().entries.mapValues { it.value.item })
            assertEquals("no tour, point or plan copy lost or changed", rows, dump())
            assertEquals(links, files2.links().all.toMap())
            assertEquals(saved, browserSees())
            // rows that go without the recycle bin are never synced ones (a draft replaced by its saved route, a dropped start): nothing said
            db.deleteTour(5); db.deleteTour(6)
            assertEquals(0, sync())
            // binned before the update, the bin emptied after it: deleted already, stays deleted
            db.deleteTour(4)
            assertEquals(0, sync()); assertEquals(0, sync())
            // deleted by the user, the bin emptied before any pass: told once, never back
            db.setDeleted(2, clock); db.deleteTour(2)
            assertEquals(1, sync())
            assertEquals(listOf("Ultental GPX", "Waalweg"), browserSees())
            assertEquals(0, sync())
            assertEquals(listOf("Ultental GPX", "Waalweg"), db.listTours().map { it.name }.sorted())
        }
        old.close()
    }
}
