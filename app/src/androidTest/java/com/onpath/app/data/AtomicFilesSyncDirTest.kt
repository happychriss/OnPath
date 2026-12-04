package com.onpath.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.cells.CellStore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * [AtomicFiles.syncDir] on Android itself (captain 2026-12-04): a folder in the app's own storage can be opened and synced –
 * the map store syncs each new generation folder and the store folder with it ([CellStore.apply]). On the JVM AtomicFilesTest
 * covers it; whether Android lets a folder be opened as a channel is only known here.
 */
@RunWith(AndroidJUnit4::class)
class AtomicFilesSyncDirTest {
    @Test fun aFolderInTheAppsStorageIsSynced() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        for (base in listOfNotNull(ctx.filesDir, ctx.getExternalFilesDir(null))) {
            val dir = File(base, "syncdir-test").apply { deleteRecursively(); mkdirs() }
            try {
                File(dir, CellStore.STORE_JSON).writeText("{}")
                assertTrue("${base.path}: the folder is synced", AtomicFiles.syncDir(dir))
                assertTrue("${base.path}: its parent too", AtomicFiles.syncDir(base))
            } finally { dir.deleteRecursively() }
        }
    }
}
