package com.onpath.app.e2e

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.MainActivity
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.PlanSync
import com.onpath.app.plansync.SyncFiles
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Field case 2026-12-26 (Pixel 7): 27 saved plans, paired with a browser; then the tours were gone while the pairing stayed
 * (a test had emptied the database; [aCorruptDatabase] = the way a user can get there) and the app started. The browser
 * keeps all 27, the phone gets them back. The mailbox is in memory – no server, no real pairing.
 */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
class EmptiedAppSyncE2ETest : E2EBase() {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val mailbox = RundgangMailbox()

    private fun wipeTours() = TourDb.get(ctx).let { db -> (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) } }

    @After fun tidy() {
        if (launched) scenario.close()
        PlanSync.mailboxForTests = null
        File(ctx.filesDir, SyncFiles.DIR).deleteRecursively()
        wipeTours()
        ctx.getDatabasePath("onpath.db").parentFile?.listFiles()?.filter { ".corrupt-" in it.name }?.forEach { it.delete() }
    }

    @Test fun emptiedTours() = theBrowserKeepsEveryPlanAndThePhoneGetsThemBack { wipeTours() }

    /** The file is damaged while the app is closed: TourDb moves it aside and starts with an empty one. */
    @Test fun aCorruptDatabase() = theBrowserKeepsEveryPlanAndThePhoneGetsThemBack {
        TourDb.get(ctx).close()
        val file = ctx.getDatabasePath("onpath.db")
        listOf("-wal", "-shm").forEach { File(file.path + it).delete() }
        file.writeBytes(ByteArray(64 * 1024) { 0x5a })
    }

    private fun theBrowserKeepsEveryPlanAndThePhoneGetsThemBack(lose: () -> Unit) {
        val secret = ByteArray(PairCode.SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val keys = SyncKeys(secret)
        PlanSync.mailboxForTests = { mailbox.box(it) }
        File(ctx.filesDir, SyncFiles.DIR).deleteRecursively()
        wipeTours()
        val db = TourDb.get(ctx)
        val names = (1..27).map { "Plan %02d".format(it) }
        names.forEachIndexed { i, name ->
            val stops = listOf(GpxWaypoint(MERAN_LAT, MERAN_LON, null), GpxWaypoint(MERAN_LAT + 0.001 * (i + 1), MERAN_LON + 0.001, null))
            db.insertTour(TourKind.PLANNED, name, "HIKE", 2, 100.0, 0.0, 0.0, 60.0, listOf(stops.map { TrackPoint(it.lat, it.lon) }), stops)
        }
        SyncFiles(File(ctx.filesDir, SyncFiles.DIR)).savePairing(secret, System.currentTimeMillis())

        var n = 0
        val browser = SyncLedger.empty()
        browser.hello(SyncFormat.newDevice(ByteArray(8) { 8 }), "Chrome on Linux", System.currentTimeMillis(), SyncItem.ROLE_BROWSER)
        fun inBrowser(): List<String?> {
            assertTrue(SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (n++).toByte() } }).run(browser) is SyncRound.Outcome.Done)
            return browser.plans().map { it.title }.sortedBy { it }
        }
        fun lastPass(): Long { var t = 0L; scenario.onActivity { t = vm(it).sync.state.value.let { s -> if (s.running) 0L else s.checkedMs } }; return t }

        launch()
        waitUntil("the 27 plans are in the browser", 60_000) { inBrowser() == names }

        scenario.close()
        lose()
        assertEquals("no tour on the phone", 0, db.countAll())
        val before = System.currentTimeMillis()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitUntil("the app start's pass is over", 60_000) { lastPass() > before }
        val after = inBrowser()
        android.util.Log.i("EmptiedAppSync", "in the browser after the emptied app's pass: ${after.size} of ${names.size}")
        assertEquals("the browser keeps every plan", names, after)
        waitUntil("the 27 plans are back on the phone", 60_000) { db.listTours().map { it.name }.sorted() == names }
        val again = System.currentTimeMillis()
        scenario.onActivity { vm(it).sync.request("test: once more", manual = true) }
        waitUntil("one more pass is over", 60_000) { lastPass() > again }
        assertEquals("still all there", names, inBrowser())
        assertEquals("each once", names, db.listTours().map { it.name }.sorted())
    }
}
