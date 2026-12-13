package com.onpath.app.plansync

import android.app.Application
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.MemoryServer
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * Sync during a recording: what was asked for runs – the phone's own change ([PlanSync.changed]), the manual ⟳, and since
 * Chriss 2026-12-13 („wenn ich meine Touren öffne, dann checkt das Handy immer“) My routes being open ([PlanSync.poll]; where
 * it may ask is [SyncPoll]'s rule). It sends and fetches, and the browser's tours come into My routes at once – only the
 * route the plan belongs to (the one being followed) stays as it is until the tour has ended. Every other trigger does
 * nothing (battery). The recorded track is never touched. Runs the real [PlanSync] worker against a mailbox in memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // native SQLite would load a native runtime that breaks Paparazzi (layoutlib) in the same test JVM
class PlanSyncDuringTourTest {
    @get:Rule val tmp = TemporaryFolder()

    private val secret = ByteArray(32) { (it * 3 + 5).toByte() }
    private val keys = SyncKeys(secret)
    private val server = MemoryServer()
    private val store = FakeTourStore()
    /** The saved route the plan belongs to (the view model's plan.linkId), -1 = none. */
    @Volatile private var followedId = -1L
    @Volatile private var recording = false
    private lateinit var sync: PlanSync

    private val web = SyncFormat.newDevice(ByteArray(8) { 9 })
    private val browser = SyncLedger.empty()
    private var n = 0
    private val browserRound = SyncRound(keys, server.box(keys), { ByteArray(12) { (n++).toByte() } })
    private fun browserSync() = browserRound.run(browser)
    private fun browserPlan(title: String) = browser.plans().single { it.title == title }
    private fun tombstones() = browser.entries.values.count { it.item.kind == SyncItem.PLAN && it.item.deleted }

    private val a = GeoPoint(46.67171, 11.15003)
    private val b = GeoPoint(46.68512, 11.13470)
    private val c = GeoPoint(46.69020, 11.16110)

    private val noRouting = object : RoutingStamp {
        override fun fingerprint(): String? = null
        override fun days(): Map<String, Long?> = emptyMap()
    }

    @Before fun setUp() {
        PlanSync.mailboxForTests = { server.box(it) }
        val dir = tmp.newFolder("sync")
        SyncFiles(dir).savePairing(secret, System.currentTimeMillis())
        sync = PlanSync(RuntimeEnvironment.getApplication(), store, { recording }, {}, followed = { followedId }, dir = dir, routing = noRouting, places = null)
    }

    @After fun tearDown() { sync.stop(); PlanSync.mailboxForTests = null }

    /** Waits until the asked-for pass (and its follow-up, if any) has run. */
    private fun settle() {
        val until = System.currentTimeMillis() + 15_000
        Thread.sleep(50)
        while (sync.busy()) { check(System.currentTimeMillis() < until) { "the sync pass did not end" }; Thread.sleep(20) }
    }

    /** Offline: the phone's change stays in the outbox and the row counts it; back online the ⟳ sends it. */
    @Test fun unsentChangesAreCountedAfterAPass() {
        store.savePlanned("Waalweg", listOf(a, b, c))
        server.offline = true
        sync.request("first", manual = true); settle()
        assertEquals(1, sync.state.value.unsent)
        server.offline = false
        sync.request("pulled", manual = true); settle()
        assertEquals(0, sync.state.value.unsent)
    }

    @Test fun duringARecordingToursComeInButTheFollowedRouteWaitsForTheEnd() {
        val gone = store.savePlanned("Waalweg", listOf(a, b, c))
        store.savePlanned("Followed", listOf(a, c))
        sync.request("first", manual = true); settle()
        browserSync()
        assertEquals(setOf("Waalweg", "Followed"), browser.plans().map { it.title }.toSet())

        // the browser changes the route the phone will follow and plans a new one
        browser.rename(browserPlan("Followed").id, "Followed (browser)", System.currentTimeMillis(), web)
        browser.save(SyncFormat.newId(ByteArray(16) { 7 }), PlanCode.encode(SharedPlan(listOf(b, c), Activity.HIKE, 2)),
            "New from the browser", System.currentTimeMillis(), web)
        browserSync()

        // the tour starts, following "Followed"
        recording = true
        val followed = store.byName("Followed")
        followedId = followed.id
        // a trigger nobody asked for (the app back, the network back) does nothing during a tour (battery)
        val calls = server.calls
        sync.request("back in the app"); settle()
        assertEquals("no pass of its own during a tour", calls, server.calls)
        assertEquals(setOf("Waalweg", "Followed"), store.live().map { it.name }.toSet())
        // My routes is opened: the new tour is there, the followed one as it was
        sync.poll("my routes opened"); settle()
        assertEquals(setOf("Waalweg", "Followed", "New from the browser"), store.live().map { it.name }.toSet())
        assertEquals("the route being followed stays untouched", followed, store.byName("Followed"))
        // saved once more in the browser while the tour goes on (Chriss' evening): the next look brings that too
        browserSync()
        browser.save(browserPlan("New from the browser").id, PlanCode.encode(SharedPlan(listOf(b, c, a), Activity.HIKE, 2)),
            "New, saved again", System.currentTimeMillis() + 1_000, web)
        browserSync()
        sync.poll("poll"); settle()
        assertEquals(3, store.byName("New, saved again").waypoints.size)

        // deleted on the phone during the tour: the change goes up at once
        store.update(gone) { it.copy(deletedMs = System.currentTimeMillis()) }
        sync.changed("deleted"); settle()
        browserSync()
        assertTrue("the browser sees the tombstone of the phone's delete", tombstones() == 1 && browser.plans().none { it.title == "Waalweg" })
        assertEquals("the route being followed stays untouched", followed, store.byName("Followed"))

        // the manual ⟳ during the tour: the same
        sync.request("pulled", manual = true); settle()
        assertEquals(followed, store.byName("Followed"))
        assertTrue("the row says that something comes after the tour", sync.state.value.afterTour)
        assertEquals("nothing left unsent", 0, sync.state.value.unsent)

        // the tour ended: the full pass brings in what waited
        recording = false; followedId = -1L
        sync.request("tour ended"); settle()
        assertEquals(setOf("Followed (browser)", "New, saved again"), store.live().map { it.name }.toSet())
        assertFalse(sync.state.value.afterTour)
        assertEquals(1, tombstones())
    }

    /** During the tour every trigger was skipped (back in the app on another page): the tour's end still runs the full pass (captain 2026-12-13). */
    @Test fun afterATourWithOnlySkippedTriggersTheEndRunsTheFullPass() {
        sync.request("first", manual = true); settle()
        browser.save(SyncFormat.newId(ByteArray(16) { 9 }), PlanCode.encode(SharedPlan(listOf(a, c), Activity.HIKE, 2)), "Planned meanwhile",
            System.currentTimeMillis(), web)
        browserSync()
        recording = true
        val calls = server.calls
        sync.request("back in the app"); settle()
        sync.request("network back"); settle()
        assertEquals("all skipped", calls, server.calls)
        assertFalse("nothing is known to wait", sync.state.value.afterTour)
        recording = false
        sync.request("tour ended"); settle()
        assertEquals(listOf("Planned meanwhile"), store.live().map { it.name })
    }

    /** The followed route deleted in the browser during the tour: it stays on the phone until the tour has ended. */
    @Test fun theFollowedRouteDeletedInTheBrowserGoesAfterTheTour() {
        store.savePlanned("Followed", listOf(a, c))
        sync.request("first", manual = true); settle()
        browserSync()
        recording = true; followedId = store.byName("Followed").id
        browser.delete(browserPlan("Followed").id, System.currentTimeMillis() + 1_000, web)
        browserSync()
        sync.poll("my routes opened"); settle()
        assertEquals(listOf("Followed"), store.live().map { it.name })
        recording = false
        sync.request("tour ended"); settle()
        assertTrue(store.live().isEmpty())
    }

    /**
     * Class 1 (captain 2026-12-13): points are recorded WHILE passes bring tours into the same database (the app's one
     * [com.onpath.app.data.TourDb]) – afterwards the track has every point, in order, and the ride's row is unchanged.
     */
    @Test fun aTrackRecordedWhileToursComeInIsComplete() {
        val app = RuntimeEnvironment.getApplication()
        val db = com.onpath.app.data.TourDb.get(app)
        val real = PlanSync(app, DbTourStore(app, db) { com.onpath.app.time.Factors() }, { true }, {}, dir = tmp.newFolder("sync-db").also {
            SyncFiles(it).savePairing(secret, System.currentTimeMillis())
        }, routing = noRouting, places = null)
        try {
            val ride = db.insertTour(com.onpath.app.data.TourKind.RECORDED, "Ride", Activity.HIKE.name, 2, 0.0, 0.0, 0.0, 0.0, emptyList(), state = "active", uuid = "ride-1")
            val before = db.getTour(ride)
            val stop = java.util.concurrent.atomic.AtomicBoolean()
            val written = java.util.concurrent.atomic.AtomicInteger()
            val failure = java.util.concurrent.atomic.AtomicReference<Throwable>()
            val gps = Thread {
                try {
                    while (!stop.get()) {
                        val k = written.get()
                        db.appendPoint(ride, k, 0, com.onpath.app.gpx.TrackPoint(46.0 + k * 1e-5, 11.0, 300.0, 1_000L + k))
                        written.incrementAndGet()
                    }
                } catch (t: Throwable) { failure.set(t) }
            }
            gps.start()
            val during = ArrayList<Int>()
            repeat(12) { i ->
                browser.save(SyncFormat.newId(ByteArray(16) { (40 + i).toByte() }), PlanCode.encode(SharedPlan(listOf(a, b, c), Activity.HIKE, 2)),
                    "Tour $i", System.currentTimeMillis(), web)
                browserSync()
                val from = written.get()
                real.poll("poll")
                val until = System.currentTimeMillis() + 15_000
                Thread.sleep(20)
                while (real.busy()) { check(System.currentTimeMillis() < until) { "the sync pass did not end" }; Thread.sleep(5) }
                during += written.get() - from
            }
            stop.set(true); gps.join(10_000)
            failure.get()?.let { throw AssertionError("a point could not be written", it) }
            assertTrue("points came during every pass: $during", during.all { it > 0 })
            assertEquals("every tour came in", (0 until 12).map { "Tour $it" }.toSet(),
                db.listTours().filter { it.kind == com.onpath.app.data.TourKind.PLANNED }.map { it.name }.toSet())
            val track = db.loadSegments(ride).single()
            assertEquals("every point, in order", (0 until written.get()).map { 1_000L + it }, track.map { it.timeMs })
            assertEquals("the ride's row as it was", before, db.getTour(ride))
        } finally {
            real.stop()
            val f = com.onpath.app.data.TourDb::class.java.getDeclaredField("instance").apply { isAccessible = true }
            db.close(); f.set(null, null)
            app.deleteDatabase("onpath.db")
        }
    }
}
