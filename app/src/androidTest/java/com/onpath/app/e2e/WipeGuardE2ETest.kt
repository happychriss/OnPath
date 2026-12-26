package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.plansync.SyncFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** [WipeGuard] on the app's real pairing file, in a folder of its own (the app's own pairing is not touched). */
@RunWith(AndroidJUnit4::class)
class WipeGuardE2ETest {
    @Test fun aPairedAppIsNotWipedAndStaysPaired() {
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "wipe-guard-test")
        dir.deleteRecursively(); dir.mkdirs()
        try {
            WipeGuard.check(dir) // not paired: nothing is said
            val files = SyncFiles(dir)
            files.savePairing(ByteArray(com.onpath.app.sync.PairCode.SECRET_BYTES) { 7 }, 1L)
            val e = assertThrows(AssertionError::class.java) { WipeGuard.check(dir) }
            assertEquals(WipeGuard.PAIRED, e.message)
            assertNotNull("the guard never unpairs", files.pairing())
        } finally { dir.deleteRecursively() }
    }
}
