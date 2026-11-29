package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * „Im Browser mit einer anderen OnPath-Version geplant – Route kann leicht abweichen“ is gone (Chriss 2026-11-29 18:44:
 * nothing to do with it); the log line and the check for newer routing data stay (SyncedRoutingFlowTest).
 */
class NoSyncRoutingLineTest {
    @Test fun noLineInThePlanSheet() {
        assertFalse(File("src/main/java/com/onpath/app/ui/PlanPanel.kt").readText().contains("syncRouting"))
        assertFalse(File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText().contains("syncRouting"))
        for (v in listOf("values", "values-de"))
            assertFalse(File("../strings/src/commonMain/composeResources/$v/strings_sync.xml").readText().contains("sync_routing_other"))
    }

    @Test fun theLogAndTheTilesStay() {
        val s = File("../state/src/main/kotlin/com/onpath/app/ui/sync/SyncedRoutingSlice.kt").readText()
        assertTrue(s.contains("another routing fingerprint") && s.contains("host.refreshRoutingTiles(o.refresh"))
    }
}
