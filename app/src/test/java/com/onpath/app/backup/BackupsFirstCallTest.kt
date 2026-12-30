package com.onpath.app.backup

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.TrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * CLASS 1 (backup): a tour that ends while another thread is just setting up [Backups] (the app starts, the recording service
 * finishes a tour) is backed up all the same – the second caller waits for the setup instead of finding no queue.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as the other Robolectric tests in this JVM (Paparazzi)
class BackupsFirstCallTest {
    private val app get() = RuntimeEnvironment.getApplication()

    /** `Backups` and `TourDb` are one object per process: this test needs the very first call. */
    @Before fun backupsAndTheDatabaseStartAfresh() {
        val db = TourDb::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (db.get(null) as TourDb?)?.close()
        db.set(null, null)
        for (name in listOf("app", "index", "queue")) Backups::class.java.getDeclaredField(name).apply { isAccessible = true }.set(Backups, null)
    }

    /** An application whose files folder is slow: [reached] = the setup is in the middle, it goes on with [goOn]. */
    private class SlowStart(base: Context, val reached: CountDownLatch, val goOn: CountDownLatch) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File { reached.countDown(); goOn.await(20, TimeUnit.SECONDS); return super.getFilesDir() }
    }

    @Test fun aTourThatEndsDuringTheSetupIsBackedUp() {
        val id = TourDb.get(app).insertTour(TourKind.RECORDED, "T", "HIKE", 2, 1000.0, 10.0, 10.0, 600.0,
            listOf(listOf(TrackPoint(46.67, 11.17, 412.0, 1792570320000L), TrackPoint(46.68, 11.18, 415.0, 1792570325000L))))
        val reached = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val slow = SlowStart(app, reached, goOn)
        val setup = thread { Backups.init(slow) }
        assertTrue("the setup runs", reached.await(20, TimeUnit.SECONDS))
        val tourEnd = thread { Backups.tourChanged(slow, id) }
        // the second call either waits for the setup or is already back – both are over before the setup goes on
        until("the second call") { tourEnd.state == Thread.State.BLOCKED || !tourEnd.isAlive }
        goOn.countDown()
        setup.join(20_000); tourEnd.join(20_000)
        until("the tour's backup") { app.getSharedPreferences("backup", 0).getLong("lastMs", 0L) > 0L }

        // … and the folder of a phone with many tours comes back file by file: each tour is on the phone before the next track is
        // read (all tracks at once do not fit into the app's memory, and the app stopped with nothing restored)
        val db = TourDb.get(app)
        val line = db.loadSegments(id)
        val names = (1..4).map { "tour $it.gpx" }
        org.robolectric.Robolectric.buildContentProvider(FolderOf::class.java).create(DOCS).get().names = names
        val tree = android.provider.DocumentsContract.buildTreeDocumentUri(DOCS, "root")
        val onPhone = ArrayList<Int>() // tours on the phone at every opening of a file
        names.forEachIndexed { i, name ->
            val text = BackupCodec.encode(BackupMeta.of(db.getTour(id)!!.copy(uuid = "u-$i", createdMs = 1_000L + i), line), line)
            org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStreamSupplier(
                android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, name)) { onPhone += db.countAll(); text.byteInputStream() }
        }
        val before = db.countAll()
        val r = Backups.restore(slow, tree) {}
        assertEquals(BackupRestore.Result(tours = 4, plans = 0, skipped = 0, failed = 0), r)
        assertEquals("tours on the phone when the last track was read", before + 3, onPhone.last())
        assertEquals(line, db.listTours().first { it.uuid == "u-3" }.let { db.loadSegments(it.id) })
    }

    /** The picked folder with the files [names]. */
    class FolderOf : android.content.ContentProvider() {
        var names = emptyList<String>()
        override fun onCreate() = true
        override fun query(uri: android.net.Uri, cols: Array<String>?, sel: String?, args: Array<String>?, sort: String?) =
            android.database.MatrixCursor(cols!!).apply { names.forEach { addRow(arrayOf<Any?>(it, it, "application/gpx+xml", 100L)) } }
        override fun getType(uri: android.net.Uri): String? = null
        override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null
        override fun delete(uri: android.net.Uri, sel: String?, args: Array<String>?) = 0
        override fun update(uri: android.net.Uri, values: android.content.ContentValues?, sel: String?, args: Array<String>?) = 0
    }

    private companion object { const val DOCS = "com.onpath.test.docs" }

    private fun until(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!cond()) {
            check(System.currentTimeMillis() < end) { "timed out waiting for: $what (backup prefs ${app.getSharedPreferences("backup", 0).all})" }
            Thread.sleep(10)
        }
    }
}
