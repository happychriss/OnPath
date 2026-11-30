package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** „Im Hintergrund laden“ (Chriss 2026-11-30 21:12): which button says it, what it keeps, where the sign stands – F-PLAN-33. */
class MapBackgroundWiringTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/ui/$p").readText()
    private val flow = src("MapDataFlow.kt")

    @Test fun theMapWindowSaysWhatItsButtonDoes() {
        val b = src("MapLoad.kt").substringAfter("private fun mapLoadButtons").substringBefore("/** A tap on the world map")
        assertTrue(b.contains("Res.string.maps_to_background"))
        assertFalse(b.contains("Res.string.common_cancel"))
    }

    /** The route's window really stops the calculation: its word stays (Chriss 2026-11-27). */
    @Test fun theRouteWindowStillCancels() = assertTrue(src("progress/RouteWait.kt").contains("WaitButton(str(Res.string.common_cancel), onCancel)"))

    @Test fun hiddenAreasAreRemembered_andNotDroppedAsStale() {
        val hide = flow.substringAfter("fun cancelLoadModal()").substringBefore("\n    }\n")
        assertTrue(hide.contains("background.hide("))
        assertTrue("a search closed afterwards must not drop the map", flow.substringAfter("override fun waiting()").substringBefore("override fun stillNear").contains("background.areas"))
    }

    /** Bonn (Chriss 2026-11-30 21:43): the user's own map wait has the box, never the pill before it; the map for here, routing data alone and routes as before. */
    @Test fun theUsersOwnMapWaitHasNoPill() {
        val m = src("MapLoad.kt").substringAfter("fun MapLoadModal(").substringBefore("/** The window's content")
        assertTrue(m.contains("ui?.opensBox(waited) == true"))
        assertTrue("no title for the pill", m.contains("gated == null && !it.asked"))
        assertTrue(flow.contains("asked = key == \"modal\" && focus.isNotEmpty()"))
    }

    @Test fun oneLabelTopRight() {
        assertTrue(src("MapFooter.kt").contains("if (label != null) label() else if (trip != null)"))
        assertTrue(src("MapBackgroundUi.kt").contains("WaitMotion.othersMove()"))
    }
}
