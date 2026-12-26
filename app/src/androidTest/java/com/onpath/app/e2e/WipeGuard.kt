package com.onpath.app.e2e

import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.plansync.SyncFiles
import java.io.File

/**
 * Called first by every test that empties the tours from inside the app and leaves the sync folder: an app paired with a
 * browser is never emptied – the test ends red. A paired app sends tours missing from its database as deleted: such a test took 27
 * plans out of the shared list too (Pixel 7, 2026-12-26). It never unpairs: the pairing may hang on the owner's real mailbox.
 * `pm clear` and a reinstall take the pairing along and need no guard.
 */
object WipeGuard {
    const val PAIRED = "App ist mit einem Browser gekoppelt, erst von Hand trennen"

    /** The file alone counts: an unreadable pairing is a pairing too. */
    fun check(syncDir: File = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, SyncFiles.DIR)) {
        if (File(syncDir, "pair.txt").exists()) throw AssertionError(PAIRED)
    }
}
