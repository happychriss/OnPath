package com.onpath.app.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.viewModelScope
import com.onpath.app.backup.Backups
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.SyncPassResult
import com.onpath.app.plansync.SyncReport
import com.onpath.app.search.Place
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import java.io.File

/**
 * CLASS 1 (backup, sync): the real view model with its real adapters, real backup and real sync worker (Robolectric, the
 * media store is the shadow's). A kept place, a deleted tour, a restore and a GPX import must each reach the BACKUP (a file
 * is written / the last-backup time set) and the SYNC (a pass is asked for: [asked]), and a
 * restore / a browser pass must drop the cache of the kept places. Before this test each of these hooks was pinned as source
 * text only (a cut hook = a place or tour silently neither backed up nor synced; breaking them turned no functional test red).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as the other Robolectric tests in this JVM (Paparazzi)
open class BackupSyncHooksThroughViewModelTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val backup get() = app.getSharedPreferences("backup", 0)
    private val hut = Place(id = "p1", name = "Hut", kind = "peak", lat = 46.67, lon = 11.17)
    private val track = listOf(listOf(TrackPoint(46.67, 11.17, 412.0, 1792570320000L), TrackPoint(46.68, 11.18, 415.0, 1792570325000L)))

    /** `Backups` and `TourDb` are one object per process: they keep the first test's application / database; each test starts them afresh. */
    @Before fun backupsAndTheDatabaseStartAfresh() {
        val db = TourDb::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (db.get(null) as TourDb?)?.close()
        db.set(null, null)
        for (name in listOf("app", "index", "queue")) {
            val f = Backups::class.java.getDeclaredField(name).apply { isAccessible = true }
            f.set(if (java.lang.reflect.Modifier.isStatic(f.modifiers)) null else Backups, null)
        }
    }

    private var huntVm: AppViewModel? = null
    /** Rejections and errors no coroutine reports. */
    private val uncaught = java.util.Collections.synchronizedList(ArrayList<String>())
    private fun field(o: Any, n: String): Any? = generateSequence<Class<*>>(o.javaClass) { it.superclass }.firstNotNullOf { c -> c.declaredFields.firstOrNull { it.name == n } }.apply { isAccessible = true }.get(o)
    private fun dump(): String = buildString {
        val q = Looper.getMainLooper().queue
        append("\nMAIN mode=" + org.robolectric.shadows.ShadowLooper.looperMode() + " idle=" + shadowOf(Looper.getMainLooper()).isIdle)
        append(" queue=" + runCatching { generateSequence(field(q, "mMessages")) { field(it, "next") }.take(20).joinToString(" | ") }.getOrElse { it.toString() })
        append("\nSCHEDULED " + runCatching { shadowOf(Looper.getMainLooper()).scheduler.size() }.getOrElse { it.toString() })
        append("\nJOBS ")
        fun tree(j: kotlinx.coroutines.Job, d: Int) { append("\n" + "  ".repeat(d) + j); if (d < 4) j.children.forEach { tree(it, d + 1) } }
        huntVm?.let { v -> tree((v.viewModelScope.coroutineContext[kotlinx.coroutines.Job])!!, 1) }
        append("\nTOURS " + runCatching { huntVm?.db?.listTours()?.map { it.name } }.getOrElse { it.toString() } + " progress=" + huntVm?.restoreProgress + " error=" + huntVm?.errorCard)
        append("\nUNCAUGHT " + uncaught.toList())
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle() // the view model's main-thread continuations run here
            check(System.currentTimeMillis() < end) { "timed out waiting for: $what (backup prefs ${backup.all}; problems ${com.onpath.app.debug.Problems.snapshot().take(40).map { it.level.toString() + " " + it.area + " " + it.message }})" + dump() }
            Thread.sleep(25)
        }
    }

    /**
     * How many passes the sync was asked for. It only grows, so a poll cannot miss a hook. `busy()` can be missed: unpaired, it is
     * true for only 1.5 s (`PlanSync.CHANGE_DELAY_MS`), and a stalled test thread looks again after it is over.
     */
    private fun asked(vm: AppViewModel): Int =
        com.onpath.app.plansync.PlanSync::class.java.getDeclaredField("asked").apply { isAccessible = true }.getInt(vm.sync)

    /** The view model, its start pass over: what asks for a pass afterwards is the hook under test. */
    private fun viewModel(): AppViewModel = AppViewModel(app).also { vm -> huntVm = vm; Thread.setDefaultUncaughtExceptionHandler { t, e -> uncaught += t.name + " " + e.stackTraceToString().take(1500) }; waitFor("the start pass over") { !vm.sync.busy() } }

    @Test fun aKeptPlaceANewTourAndABrowserPassReachBackupAndSync() {
        val vm = viewModel()
        // keeping a place: the places file is backed up, the browser is told
        var before = asked(vm)
        vm.keptPlaces.setFavourite(hut, true)
        assertTrue("keeping a place asks the sync for a pass", asked(vm) > before)
        waitFor("the places file is backed up") { backup.getString("placesHandle", null) != null && !backup.getBoolean("placesDirty", true) }
        // removing it: told again
        backup.edit().remove("placesHandle").apply()
        before = asked(vm)
        vm.keptPlaces.setFavourite(hut, false)
        assertTrue("removing a place asks the sync for a pass", asked(vm) > before)
        waitFor("the places file is backed up again") { backup.getString("placesHandle", null) != null }
        // a pass that brought Zuhause / favourites from the browser: the cache of the kept places is read again
        vm.keptPlaces.isFavourite(hut)
        assertNotNull("the places are read", vm.keptPlaces.savedPlaces)
        vm.syncDriver.onReport(SyncReport(false, SyncPassResult(null, placesChanged = true)))
        assertNull("a browser pass with places drops the cache", vm.keptPlaces.savedPlaces)
    }

    @Test fun aDeletedTourIsBackedUpForgottenAndSynced() {
        val vm = viewModel()
        val id = vm.db.insertTour(TourKind.IMPORTED, "T", "HIKE", 2, 1000.0, 10.0, 10.0, 600.0, track)
        val t = vm.db.getTour(id)!!
        vm.sync.files.marks.arrived(t.uuid) // a route that came from the browser and was not opened
        assertNull("nothing backed up yet", backup.getString("lastMs", null)?.takeIf { it != "0" })
        val before = asked(vm)
        vm.routesFlow.deleteTour(t)
        waitFor("the tour's backup") { backup.getLong("lastMs", 0L) > 0L }
        waitFor("the sync asked") { asked(vm) > before }
        assertTrue("its 'new from the browser' mark is forgotten", vm.sync.files.marks.state.value.isEmpty())
    }

    @Test fun aRestoreReReadsTheKeptPlacesAndTellsTheSyncAndAGpxImportTellsItToo() {
        val vm = viewModel()
        vm.keptPlaces.isFavourite(hut)
        assertNotNull("the places are read", vm.keptPlaces.savedPlaces)
        // a restore that fails (not a folder tree: Backups.restore throws, the result is null): today the progress is gone, the cache
        // is dropped all the same, the browser is NOT told, and the user gets the error box (Settings is not open: on the map)
        var before = asked(vm)
        vm.importExport.restoreFrom(Uri.parse("content://nothing/not-a-tree"))
        waitFor("the failed restore over") { vm.restoreProgress == null && vm.notices.errorCard != null }
        assertNull("a failed restore drops the cache of the kept places too", vm.keptPlaces.savedPlaces)
        assertTrue("a failed restore tells the sync nothing", asked(vm) == before)
        vm.notices.errorCard = null
        vm.keptPlaces.isFavourite(hut)
        assertNotNull("the places are read again", vm.keptPlaces.savedPlaces)
        // a restore (an empty folder is a result too): the places are read again, the browser is told
        vm.importExport.restoreFrom(Uri.parse("content://nothing/tree/empty"))
        waitFor("the restore told the sync") { asked(vm) > before }
        assertNull("a restore drops the cache of the kept places", vm.keptPlaces.savedPlaces)
        // a GPX import: backed up and told
        val gpx = File(app.cacheDir, "in.gpx").apply {
            writeText("<?xml version=\"1.0\"?><gpx version=\"1.1\" creator=\"t\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><name>G</name><trkseg>" +
                "<trkpt lat=\"46.67\" lon=\"11.17\"><ele>400</ele></trkpt><trkpt lat=\"46.68\" lon=\"11.18\"><ele>410</ele></trkpt></trkseg></trk></gpx>")
        }
        before = asked(vm)
        vm.importExport.importGpx(Uri.fromFile(gpx))
        waitFor("the import told the sync") { asked(vm) > before }
        waitFor("the imported tour's backup") { backup.getLong("lastMs", 0L) > 0L }
        assertTrue("the track is in My routes", vm.db.listTours().any { it.name == "G" })
    }
}
