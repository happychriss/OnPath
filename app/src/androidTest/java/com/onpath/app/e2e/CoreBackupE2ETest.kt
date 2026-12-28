package com.onpath.app.e2e

import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.backup_offer_restore
import com.onpath.strings.backup_row_hide
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.onpath.app.backup.Backups
import com.onpath.app.data.TourDb
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.concurrent.thread

/**
 * CORE FEATURE C11 end to end: record a short tour with a mock GPS → end it → its GPX appears in
 * Documents/OnPath → the app forgets everything like a reinstall (tours, backup index, folder settings) → restore
 * through the real folder picker ("Use this folder" → "Allow", UiAutomator) → the tour is back, same id and points.
 * (A real `pm clear` would end this test process too, so the wipe is done from inside the app.)
 */
@RunWith(AndroidJUnit4::class)
class CoreBackupE2ETest : E2EBase() {
    @Volatile private var walking = true
    @Volatile private var lat = 46.6714
    @Volatile private var lon = 11.1700
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sh(cmd: String): String = device.executeShellCommand(cmd)

    @Before fun setUp() {
        WipeGuard.check()
        sh("appops set com.android.shell android:mock_location allow")
        for (p in PROVIDERS) {
            sh("cmd location providers add-test-provider $p")
            sh("cmd location providers set-test-provider-enabled $p true")
        }
        fix()
        thread(isDaemon = true) { while (walking) { lat += 0.00002; lon += 0.00003; fix(); pause(500, "walker thread: a fix every 0.5 s") } }
        launch()
        waitUntil("GPS fix in the app", 20_000) { var ok = false; scenario.onActivity { ok = vm(it).tracker.location.value != null }; ok }
    }

    @After fun stopGps() {
        walking = false
        try { scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
        for (p in PROVIDERS) sh("cmd location providers remove-test-provider $p")
    }

    private fun fix() { for (p in PROVIDERS) sh("cmd location providers set-test-provider-location $p --location $lat,$lon --accuracy 4") }

    private companion object { val PROVIDERS = listOf("gps", "network") }

    @Test fun finishedTourIsBackedUpAndRestoredAfterAWipe() {
        // 1. record a short tour and end it
        scenario.onActivity { vm(it).tourSession.startRecording() }
        waitUntil("recording", 20_000) { var r = false; scenario.onActivity { r = vm(it).recState.value != null }; r }
        // metres, not seconds: below ShortRecording.MIN_M (50 m from the start) the tour goes to the recycle bin, no finished tour.
        // On a slow emulator the walker gives fewer fixes: 12 s were 44 m there (GitHub 2026-12-28)
        val from = com.onpath.app.routing.GeoPoint(lat, lon)
        val recorded = { com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0 }
        waitUntil("more than 60 m recorded", 120_000, { "recorded ${recorded()} m, the walker went ${com.onpath.app.data.Geo.distance(from, com.onpath.app.routing.GeoPoint(lat, lon))} m" }) {
            recorded() > com.onpath.app.domain.tour.ShortRecording.MIN_M + 10
        }
        scenario.onActivity { vm(it).tourEnd.stopRecording() }
        var tourId = -1L
        waitUntil("tour finished", 20_000) { scenario.onActivity { tourId = vm(it).tour.finishedTour?.id ?: -1L }; tourId >= 0 }
        scenario.onActivity { vm(it).closeSavedTour() }
        val db = TourDb.get(ctx)
        val tour = db.getTour(tourId)!!
        val points = db.loadSegments(tourId).sumOf { it.size }
        assertTrue("points recorded: $points", points >= 2)

        // 2. the GPX appears in Documents/OnPath (found by the tour's uuid inside the file)
        var file = ""
        waitUntil("backup file in Documents/OnPath", 20_000) {
            // no shell here (no globbing, no quotes): grep all of Documents, then keep this build's folder – "OnPath", in
            // the test app "OnPath Test" (BackupFolder.NAME, a space a command line without a shell cannot pass)
            file = sh("grep -rl ${tour.uuid} /sdcard/Documents").trim()
            file.lines().any { it.endsWith(".gpx") && "/Documents/${com.onpath.app.backup.BackupFolder.NAME}/" in it && "/Deleted/" !in it }
        }
        pause(3_000, "a place name may still rename the tour and its file")

        // 3. "wipe": no tours, no backup index, no folder settings (like a reinstall)
        (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) }
        Backups.forgetLikeReinstall(ctx)
        scenario.onActivity { vm(it).routesFlow.refreshTours() }

        // 4. restore through the folder picker
        scenario.onActivity { vm(it).restoreOffer = true; vm(it).routes.open = true } // the row in the empty My routes
        clickText(Txt.s(Res.string.backup_offer_restore))
        val use = device.wait(Until.findObject(By.text(Pattern.compile("(?i)use this folder|diesen ordner verwenden")) /* or a German phone */), 15_000)
        if (use == null) { shot("picker"); fail("folder picker did not show \"Use this folder\" – ${state()}") }
        use!!.click()
        device.wait(Until.findObject(By.text(Pattern.compile("(?i)allow|zulassen"))), 10_000)?.click()
        waitUntil("restore finished", 60_000) {
            var busy = true; scenario.onActivity { busy = vm(it).restoreProgress != null }
            !busy && db.allUuids().contains(tour.uuid)
        }

        // 5. the tour is back – same id, date, kind and points (files of earlier runs may come back too)
        val back = db.listTours().single { it.uuid == tour.uuid }
        val now = db.getTour(back.id)!!
        assertEquals(tour.kind, now.kind)
        assertEquals(tour.createdMs, now.createdMs)
        assertEquals(points, db.loadSegments(now.id).sumOf { it.size })
        assertNotNull("result message", device.wait(Until.findObject(By.textContains("restored")), 5_000))
    }

    // ---------------- the row in the empty My routes ----------------

    /** The row „OnPath-Sicherung gefunden“: not in a list with tours, in the empty one; × puts it away for good (once, remembered). */
    @Test fun theRestoreRowIsOnlyInTheEmptyListAndTheCrossPutsItAwayForGood() {
        val db = TourDb.get(ctx)
        val restore = Txt.s(Res.string.backup_offer_restore)
        (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) }
        db.insertTour(com.onpath.app.data.TourKind.IMPORTED, "E2E one tour", "HIKE", 1, 100.0, 0.0, 0.0, 60.0,
            listOf(listOf(com.onpath.app.gpx.TrackPoint(46.6714, 11.1700), com.onpath.app.gpx.TrackPoint(46.6724, 11.1710))))
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", false).commit()
        scenario.onActivity { vm(it).restoreOffer = true; vm(it).routesFlow.refreshTours(); vm(it).routes.open = true }
        soft("with a tour in the list there is no row") { waitUntil("the list with the tour", 10_000) { device.findObject(By.textContains("E2E one tour")) != null }
            goneFresh(By.text(restore), 3_000) }
        (db.listTours()).forEach { db.deleteTour(it.id) }
        scenario.onActivity { vm(it).routesFlow.refreshTours() }
        soft("the empty list shows the row") { findFresh(By.text(restore), 10_000) != null }
        soft("× hides it at once") { device.findObject(By.desc(Txt.s(Res.string.backup_row_hide)))!!.click(); goneFresh(By.text(restore), 8_000) }
        soft("× turns the offer off") { var off = false; scenario.onActivity { off = !vm(it).restoreOffer }; off }
        soft("× is remembered for good") { Backups.restoreOffered(ctx) }
        assertSeen()
    }

    // ---------------- GPX import, export, data import ----------------

    /** The share sheets the app starts (MapScreen starts them at once, so the event list is empty by then): taken, not shown. */
    private val chooser = java.util.concurrent.LinkedBlockingQueue<android.content.Intent>()
    private fun watchShares(): android.app.Instrumentation.ActivityMonitor {
        val m = object : android.app.Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: android.content.Intent): android.app.Instrumentation.ActivityResult? {
                if (intent.action != android.content.Intent.ACTION_CHOOSER) return null
                chooser.add(intent)
                return android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null)
            }
        }
        InstrumentationRegistry.getInstrumentation().addMonitor(m)
        return m
    }

    /** What the app handed to the share sheet (the intent inside the chooser), or null when nothing came. */
    private fun waitShare(): android.content.Intent? {
        val c = chooser.poll(20, java.util.concurrent.TimeUnit.SECONDS) ?: return null
        @Suppress("DEPRECATION") return c.getParcelableExtra(android.content.Intent.EXTRA_INTENT)
    }

    /**
     * A GPX file becomes a tour that is backed up and shown on the map; Export all and Export GPX hand a readable file to the share
     * sheet; a map-data file reloads the style. (One walk: the effects the user sees, each named when it fails.)
     */
    @Test fun aGpxFileBecomesATourBackedUpAndShownAndTheExportsReachTheShareSheet() {
        val db = TourDb.get(ctx)
        val name = "E2E Import Walk"
        val file = java.io.File(ctx.cacheDir, "e2e-import.gpx")
        val pts = (0 until 5).joinToString("") { """<trkpt lat="${46.6714 + it * 0.0002}" lon="${11.1700 + it * 0.0002}"></trkpt>""" }
        file.writeText("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="e2e" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>$name</name><type>Cycling</type><trkseg>$pts</trkseg></trk></gpx>""")
        (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) }
        scenario.onActivity { vm(it).planRoute.selectActivity(com.onpath.app.routing.Activity.HIKE, false); vm(it).routes.open = true }
        scenario.onActivity { vm(it).importExport.importGpx(android.net.Uri.fromFile(file)) }
        waitUntil("the import ended", 30_000) { var b = true; scenario.onActivity { b = vm(it).notices.busy != null }; !b && db.listTours().any { it.name == name } }
        val tour = db.listTours().single { it.name == name }
        soft("the tour is an imported one with its points") { tour.kind == com.onpath.app.data.TourKind.IMPORTED && db.loadSegments(tour.id).sumOf { it.size } == 5 }
        soft("the file's sport is the tour's activity and the planning activity") {
            val want = com.onpath.app.gpx.SportType.activityOf("Cycling")!!.activity
            var now: com.onpath.app.routing.Activity? = null; scenario.onActivity { now = vm(it).planRoute.activity }
            tour.activity == want.name && now == want && want != com.onpath.app.routing.Activity.HIKE
        }
        soft("My routes is left after the import") { var ok = false; scenario.onActivity { ok = !vm(it).routes.open }; ok }
        soft("the track is shown on the map") { var ok = false; scenario.onActivity { ok = vm(it).routesFlow.shown?.tourId == tour.id && vm(it).routesFlow.shown?.imported == true }; ok }
        soft("the imported tour is backed up as a GPX file") {
            var f = ""
            waitUntil("backup file of the import", 20_000) {
                f = sh("grep -rl ${tour.uuid} /sdcard/Documents").trim()
                f.lines().any { it.endsWith(".gpx") && "/Documents/${com.onpath.app.backup.BackupFolder.NAME}/" in it && "/Deleted/" !in it }
            }; true
        }
        soft("a failed import ends the busy marker too (a file that is no GPX)") {
            val bad = java.io.File(ctx.cacheDir, "e2e-bad.gpx").apply { writeText("not a gpx at all") }
            scenario.onActivity { vm(it).importExport.importGpx(android.net.Uri.fromFile(bad)) }
            waitUntil("busy ends after a bad file", 20_000) { var b = true; scenario.onActivity { b = vm(it).notices.busy != null }; !b }
            db.countAll() == 1
        }

        // Export all: a zip of every tour, readable through the share sheet's grant
        val monitor = watchShares()
        scenario.onActivity { vm(it).importExport.exportAll() }
        val all = waitShare()
        soft("Export all reached the share sheet") { all != null }
        soft("Export all is a zip") { all!!.type == "application/zip" }
        soft("Export all grants reading to the receiver") { all!!.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 }
        soft("Export all: the file of this app's provider, in its export folder, with the tour inside") {
            @Suppress("DEPRECATION") val uri = all!!.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)!!
            val names = mutableListOf<String>(); var text = ""
            java.util.zip.ZipInputStream(ctx.contentResolver.openInputStream(uri)!!).use { z ->
                while (true) { val e = z.nextEntry ?: break; names += e.name; text += String(z.readBytes()) }
            }
            uri.authority == ctx.packageName + ".files" && "export" in (uri.path ?: "") && names.any { it.endsWith(".gpx") } && name in text
        }
        soft("the busy marker of Export all ended") { var b = true; scenario.onActivity { b = vm(it).notices.busy != null }; !b }
        scenario.onActivity { vm(it).importExport.exportTour(db.getTour(tour.id)!!) }
        val one = waitShare()
        InstrumentationRegistry.getInstrumentation().removeMonitor(monitor)
        soft("Export GPX reached the share sheet") { one != null }
        soft("Export GPX is a gpx file") { one!!.type == "application/gpx+xml" }
        soft("Export GPX grants reading to the receiver") { one!!.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 }
        soft("Export GPX: the file of this app's provider, readable, with the tour") {
            @Suppress("DEPRECATION") val uri = one!!.getParcelableExtra<android.net.Uri>(android.content.Intent.EXTRA_STREAM)!!
            uri.authority == ctx.packageName + ".files" && String(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }).contains(name)
        }

        // map data: a file that is no new map reloads the style; the busy line ends and says so
        val data = java.io.File(ctx.cacheDir, "e2e-pins.geojson").apply { writeText("""{"type":"FeatureCollection","features":[]}""") }
        var style = -1
        scenario.onActivity { style = vm(it).styleVersion }
        scenario.onActivity { vm(it).importExport.importData(android.net.Uri.fromFile(data)) }
        soft("the data import ends") { waitUntil("the data import ended", 20_000) { var b = true; scenario.onActivity { b = vm(it).dataBusy != null }; !b }; true }
        soft("a file that is no new map reloads the style, no restart") {
            var ok = false; scenario.onActivity { ok = vm(it).styleVersion > style && !vm(it).restartForData }; ok
        }
        java.io.File(dataDir, "e2e-pins.geojson").delete()
        // a second data import asked while one runs is ignored: the style reloads once, not twice
        soft("a data import asked while one runs is ignored") {
            var before = 0; scenario.onActivity { before = vm(it).styleVersion }
            scenario.onActivity { vm(it).importExport.importData(android.net.Uri.fromFile(data)); vm(it).importExport.importData(android.net.Uri.fromFile(data)) }
            waitUntil("both calls over", 20_000) { var b = true; scenario.onActivity { b = vm(it).dataBusy != null }; !b }
            pause(2_000, "a second import that was taken would end a moment later")
            var after = 0; scenario.onActivity { after = vm(it).styleVersion }
            java.io.File(dataDir, "e2e-pins.geojson").delete()
            after - before == 1
        }

        // the restore offer (after a wipe): once, only for an empty list and an existing backup folder (the tour's backup is there now)
        fun offered(): Boolean { var o = false; scenario.onActivity { o = vm(it).restoreOffer }; return o }
        fun ask() { scenario.onActivity { vm(it).restoreOffer = false; vm(it).importExport.checkRestoreOffer() } }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", false).commit()
        soft("no restore offer while there are tours") { ask(); pause(2_000, "the check runs off the main thread"); !offered() }
        (db.listTours()).forEach { db.deleteTour(it.id) }
        soft("an empty list with a backup folder is offered the restore") { ask(); waitUntil("the offer", 8_000) { offered() }; true }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        soft("the offer is made once: not again after it was answered") { ask(); pause(2_000, "the check runs off the main thread"); !offered() }
        assertSeen()
    }
}
