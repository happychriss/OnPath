package com.onpath.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Field bug 2026-12-11 (emulator, VISION „never lose a track“): a tour saved at 12:10:13 ("done", 2.5 km) came back
 * after a power cut 12 s later as "active", 3.6 km, ride included – the save was gone. The tour database runs in WAL
 * mode; Android opens WAL connections with `PRAGMA synchronous = NORMAL` (1), and in WAL + NORMAL a commit is not
 * fsynced: it sits in the page cache until a checkpoint and is lost when the power goes. A recorded point, the end of a
 * tour, a save and a delete must be on the storage when the commit returns: FULL (2).
 * The power cut itself: tools/test/save_then_poweroff.sh (SavePowerCutTool).
 */
@RunWith(AndroidJUnit4::class)
class TourDbDurabilityTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    /**
     * The value of the connection that writes: in WAL mode a read outside a transaction goes to a reading connection
     * (Android's pool), which keeps its own setting; inside a transaction every statement runs on the primary one.
     */
    private fun synchronous(db: TourDb): Long {
        val w = db.writableDatabase
        w.beginTransaction()
        try { return w.compileStatement("PRAGMA synchronous").use { it.simpleQueryForLong() } } finally { w.endTransaction() }
    }

    @Test fun theAppsTourDatabaseSyncsEveryCommit() {
        assertEquals("PRAGMA synchronous of the app's tour database (0 OFF, 1 NORMAL, 2 FULL, 3 EXTRA): a commit must " +
            "survive a power cut", 2L, synchronous(TourDb.get(ctx)))
    }

    @Test fun aFreshlyOpenedTourDatabaseSyncsEveryCommitToo() {
        val name = "durability-test.db"
        ctx.deleteDatabase(name)
        val db = TourDb(ctx, name)
        try {
            assertEquals("synchronous after a fresh open", 2L, synchronous(db))
            // a write, then again: a reconfigured connection keeps it
            db.writableDatabase.execSQL("CREATE TABLE IF NOT EXISTS t(x INTEGER)")
            db.writableDatabase.execSQL("INSERT INTO t(x) VALUES (1)")
            assertEquals("synchronous after a write", 2L, synchronous(db))
        } finally { db.close(); ctx.deleteDatabase(name) }
    }
}
