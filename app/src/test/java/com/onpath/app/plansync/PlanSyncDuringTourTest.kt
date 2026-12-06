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
 * Half sync during a recording (Chriss 2026-12-06, „Ja, so, vor dem Release“; captain's go on C): while a tour records, a
 * pass asked for by the phone's own change ([PlanSync.changed]) or the manual ⟳ ([PlanSync.request] manual) SENDS the
 * phone's changes and FETCHES the browser's – but nothing comes into the phone's tours until the tour has ended (the route
 * being followed stays as it is). The regular poll does nothing during a tour (battery). The tour's end runs the full pass.
 * Runs the real [PlanSync] worker against a mailbox in memory.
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
        sync = PlanSync(RuntimeEnvironment.getApplication(), store, { recording }, {}, dir = dir, routing = noRouting, places = null)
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

    @Test fun duringARecordingThePhonesDeleteReachesTheBrowserButNothingComesIntoTheToursUntilTheEnd() {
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
        // the regular poll during a tour asks nothing (battery)
        val calls = server.calls
        sync.poll("poll"); settle()
        assertEquals("no poll pass during a tour", calls, server.calls)

        // deleted on the phone during the tour: the change goes up at once
        store.update(gone) { it.copy(deletedMs = System.currentTimeMillis()) }
        sync.changed("deleted"); settle()
        browserSync()
        assertTrue("the browser sees the tombstone of the phone's delete", tombstones() == 1 && browser.plans().none { it.title == "Waalweg" })
        // the browser's changes were fetched, but the tours stay as they were until the tour ends
        assertEquals("the route being followed stays untouched", followed, store.byName("Followed"))
        assertFalse("nothing new comes in during the tour", store.list.any { it.name == "New from the browser" })

        // the manual ⟳ during the tour: the same half pass – still nothing into the tours
        sync.request("pulled", manual = true); settle()
        assertEquals(followed, store.byName("Followed"))
        assertTrue("the row says the routes come after the tour", sync.state.value.afterTour)
        assertEquals("nothing left unsent", 0, sync.state.value.unsent)

        // the tour ended: the full pass brings in what came
        recording = false
        sync.request("tour ended"); settle()
        assertEquals(setOf("Followed (browser)", "New from the browser"), store.live().map { it.name }.toSet())
        assertFalse(sync.state.value.afterTour)
        assertEquals(1, tombstones())
    }
}
