package com.onpath.app.e2e

import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.By
import com.onpath.app.data.TourDb
import com.onpath.app.domain.RoutesTab
import com.onpath.app.plansync.PlanSync
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.routes_browser_plan
import com.onpath.strings.sync_open_camera
import com.onpath.strings.sync_pair
import com.onpath.strings.sync_paired_plan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Pairing from Meine Touren (Chriss 2026-11-30 21:15): back in Meine Touren afterwards, and a tour the browser sends appears
 * there by itself – also one that the planning activity's filter would hide, and a later one while the page stays open.
 */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
class PairFromToursE2ETest : E2EBase() {
    private val ctx get() = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: T? = null
        scenario.onActivity { r = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return r as T
    }

    @Before fun setUp() {
        mailbox = RundgangMailbox()
        PlanSync.mailboxForTests = { mailbox.box(it) }
        val sync = java.io.File(ctx.filesDir, com.onpath.app.plansync.SyncFiles.DIR)
        // the tours are emptied here: never in an app paired with a real browser (the rule of WipeGuard, docs/team/testing.md)
        assertFalse("App ist mit einem Browser gekoppelt, erst von Hand trennen", java.io.File(sync, "pair.txt").exists())
        sync.deleteRecursively()
        launch()
    }
    private lateinit var mailbox: RundgangMailbox

    /**
     * Chriss' first install (2026-12-13): the pairing link opened by itself, the app back on the Plan map – where the poll is
     * slow (none until that day). The tour the browser sends a moment later comes within seconds, without opening Meine Touren (the browser said
     * „1 tour is not on the phone yet“ until then).
     */
    @Test fun pairedByALinkOnThePlanMapTheBrowsersTourComesWithinSeconds() {
        val secret = ByteArray(PairCode.SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val keys = SyncKeys(secret)
        val n = java.util.concurrent.atomic.AtomicInteger()
        fun browserRound(l: SyncLedger) = SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (n.incrementAndGet() and 0x7f).toByte() } }).run(l)
        val browser = SyncLedger.empty()
        val web = SyncFormat.newDevice(ByteArray(8) { 8 })
        try {
            browser.hello(web, "Chrome on Linux", System.currentTimeMillis(), com.onpath.app.sync.SyncItem.ROLE_BROWSER)
            assertTrue("browser waits", browserRound(browser) is SyncRound.Outcome.Done)
            scenario.onActivity { a -> a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PairCode.link(com.onpath.app.routing.PlanLinks.LINK_BASE, secret)))
                .setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            assertNotNull("check digits", findFresh(By.textContains(keys.check.take(3)), 10_000))
            clickText(Txt.s(Res.string.sync_pair))
            waitUntil("back on the Plan map, the pairing's own pass over", 20_000) {
                read { it.sync.state.value.let { s -> s.paired && s.lastOkMs > 0 && !s.running } && !it.routes.open && !it.settingsSlice.showSettings }
            }
            val code = com.onpath.app.routing.PlanCode.encode(com.onpath.app.routing.SharedPlan(
                listOf(com.onpath.app.routing.GeoPoint(MERAN_LAT, MERAN_LON), com.onpath.app.routing.GeoPoint(MERAN_LAT + 0.01, MERAN_LON + 0.01)),
                com.onpath.app.routing.Activity.HIKE, 2))
            assertNotNull(browser.save(SyncFormat.newId(ByteArray(16) { (3 + it).toByte() }), code, "From the browser", System.currentTimeMillis(), web))
            assertTrue(browserRound(browser) is SyncRound.Outcome.Done)
            waitUntil("the browser's tour is on the phone", 12_000) { read { it.syncDriver.marks.value.isNotEmpty() } }
            assertTrue("still on the Plan map", read { !it.routes.open && !it.settingsSlice.showSettings })
        } finally {
            val done = CountDownLatch(1)
            scenario.onActivity { vm(it).sync.unpair { done.countDown() } }
            done.await(10, TimeUnit.SECONDS)
            PlanSync.mailboxForTests = null
        }
    }

    @Test fun pairedInMeineTourenTheBrowsersToursAppearThereAndComeBackWhenLost() {
        val secret = ByteArray(PairCode.SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val keys = SyncKeys(secret)
        val n = java.util.concurrent.atomic.AtomicInteger()
        fun browserRound(l: SyncLedger) = SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (n.incrementAndGet() and 0x7f).toByte() } }).run(l)
        val browser = SyncLedger.empty()
        val web = SyncFormat.newDevice(ByteArray(8) { 8 })
        fun send(i: Int, name: String) {
            val code = com.onpath.app.routing.PlanCode.encode(com.onpath.app.routing.SharedPlan(
                listOf(com.onpath.app.routing.GeoPoint(MERAN_LAT, MERAN_LON), com.onpath.app.routing.GeoPoint(MERAN_LAT + 0.01, MERAN_LON + 0.01)),
                com.onpath.app.routing.Activity.HIKE, 2))
            assertNotNull(browser.save(SyncFormat.newId(ByteArray(16) { (i + it).toByte() }), code, name, System.currentTimeMillis(), web))
            assertTrue(browserRound(browser) is SyncRound.Outcome.Done)
        }
        try {
            // the planning activity is E-Bike: Meine Touren opens with its filter, the browser's tour is a hike
            scenario.onActivity { vm(it).planRoute.selectActivity(com.onpath.app.routing.Activity.EBIKE); vm(it).routesGo.openRoutes() }
            waitUntil("the card in Geplant", 5_000) { device.findObject(By.text(Txt.s(Res.string.routes_browser_plan))) != null }
            device.findObject(By.text(Txt.s(Res.string.routes_browser_plan))).click()
            waitUntil("the pairing window", 5_000) { device.findObject(By.text(Txt.s(Res.string.sync_open_camera))) != null }
            // the browser shows its code: the mailbox claimed, its hello in it
            browser.hello(web, "Chrome on Linux", System.currentTimeMillis(), com.onpath.app.sync.SyncItem.ROLE_BROWSER)
            assertTrue("browser waits", browserRound(browser) is SyncRound.Outcome.Done)
            // the camera read the code
            scenario.onActivity { a -> a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PairCode.link(com.onpath.app.routing.PlanLinks.LINK_BASE, secret)))
                .setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            assertNotNull("check digits", findFresh(By.textContains(keys.check.take(3)), 10_000))
            clickText(Txt.s(Res.string.sync_pair))
            waitUntil("back in Meine Touren, Geplant", 20_000) {
                read { it.sync.state.value.paired && it.routes.open && !it.settingsSlice.showSettings && it.routes.tab == RoutesTab.PLANNED }
            }
            waitUntil("said there, not on the map", 5_000) { device.findObject(By.text(Txt.s(Res.string.sync_paired_plan))) != null }
            waitUntil("nothing waits on the map") { read { it.syncNote == null } }
            send(1, "From the browser")
            waitUntil("the tour is in the list by itself", 30_000) { device.findObject(By.text("From the browser")) != null }
            shot("tours-arrived")
            // the page stays open: a later one comes too
            send(40, "A later one")
            waitUntil("a later one too", 40_000) { device.findObject(By.text("A later one")) != null }
            // field case 2026-12-26: the tours gone while the pairing stayed, then the app starts – first emptied tables, then a damaged
            // database (TourDb moves it aside and starts with an empty one). The browser keeps both, the phone gets them back, once each
            val both = listOf("A later one", "From the browser")
            val db = TourDb.get(ctx)
            fun lostAndBack(what: String, lose: () -> Unit) {
                scenario.close()
                lose()
                assertEquals("$what: no tour on the phone", 0, db.countAll())
                val before = System.currentTimeMillis()
                scenario = ActivityScenario.launch(com.onpath.app.MainActivity::class.java)
                waitUntil("$what: the app start's pass is over", 60_000) { read { it.sync.state.value.let { s -> !s.running && s.checkedMs > before } } }
                assertTrue(browserRound(browser) is SyncRound.Outcome.Done)
                assertEquals("$what: the browser keeps them", both, browser.plans().map { it.title }.sortedBy { it })
                waitUntil("$what: back on the phone, once each", 60_000) { db.listTours().map { it.name }.sorted() == both }
            }
            lostAndBack("emptied") { (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) } }
            lostAndBack("damaged") {
                db.close()
                val file = ctx.getDatabasePath("onpath.db")
                listOf("-wal", "-shm").forEach { java.io.File(file.path + it).delete() }
                file.writeBytes(ByteArray(64 * 1024) { 0x5a })
            }
        } finally {
            val done = CountDownLatch(1)
            scenario.onActivity { vm(it).sync.unpair { done.countDown() } }
            done.await(10, TimeUnit.SECONDS)
            PlanSync.mailboxForTests = null
            ctx.getDatabasePath("onpath.db").parentFile?.listFiles()?.filter { ".corrupt-" in it.name }?.forEach { it.delete() }
        }
    }
}
