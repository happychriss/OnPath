package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The loading notification: which states still load, and the action's one number. */
class MapLoadServiceTest {
    @Test fun whatCountsAsLoading() {
        assertTrue(MapLoadService.loading(CellState.Requested))
        assertTrue(MapLoadService.loading(CellState.Building("contours", 0.5, 60)))
        assertTrue(MapLoadService.loading(CellState.Downloading(1, 10)))
        assertFalse("waiting for Wi-Fi is the user's choice, not loading", MapLoadService.loading(CellState.WaitingForWifi(10)))
        assertFalse(MapLoadService.loading(CellState.Ready("v1")))
        assertFalse(MapLoadService.loading(CellState.Offline("no connection")))
    }

    /**
     * The notification says the sign's facts (one action, [com.onpath.app.ui.BackgroundAction]): the map areas counted –
     * „3 of 7 map areas“, never a percent (VISION 2026-11-27); nothing counted yet: "Preparing".
     */
    @Test fun theNotificationSaysTheAreasCounted() {
        assertEquals("3 of 7 map areas", MapLoadService.text(3 to 7))
        assertEquals("Preparing", MapLoadService.text(0 to 0))
        assertEquals("Preparing", MapLoadService.text(null))
    }

    /** Held by the server's limit (Karasjok 2026-12-05: „Loading the map …“, „0 of 13 map areas“) or offline: what the sign and the window say. */
    @Test fun theNotificationSaysWhyNothingRuns() {
        val before = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
        try {
            val day = CellState.Queued(1, null, wait = "day", retryAtMs = java.time.Instant.parse("2026-12-05T22:24:56Z").toEpochMilli())
            val (title, why) = MapLoadService.held(listOf(day, day, CellState.Ready("1")))!!
            assertEquals("Map is waiting for the server", title)
            assertEquals(com.onpath.app.ui.MapLoadUi.serverHoldOf("day", day.retryAtMs, 60), why)
            assertTrue("the local time: $why", why.contains("23:24"))
            assertEquals("Map is waiting for a connection" to com.onpath.app.ui.MapLoadUi.OFFLINE_TEXT, MapLoadService.held(listOf(day, CellState.Offline("x"))))
            assertEquals("one area comes: the count", null, MapLoadService.held(listOf(day, CellState.Downloading(1, 9))))
        } finally { java.util.TimeZone.setDefault(before) }
    }

    /** The action counts map areas only (routing data is no area); an area that left it is done. */
    @Test fun theActionCountsAreasOnly() {
        val a = com.onpath.app.domain.ActionPercent()
        a.update(listOf(com.onpath.app.domain.ActionPercent.Item("cell:1", 10, 0.2), com.onpath.app.domain.ActionPercent.Item("cell:2", 10, 0.5),
            com.onpath.app.domain.ActionPercent.Item("routing", 10, 0.1)))
        assertEquals(0 to 2, a.areas())
        a.update(listOf(com.onpath.app.domain.ActionPercent.Item("cell:2", 10, 0.9)))
        assertEquals("cell:1 left: done", 1 to 2, a.areas())
    }

    /** Routing data in Settings (captain 2026-11-28): real bytes of a known size – „12 of 40 MB“ – never a percent. */
    @Test fun manualLoadSaysRealBytes() {
        val mb = 1_048_576L
        assertEquals("12 of 40 MB", com.onpath.app.ui.progress.BesideCount.bytes(12 * mb + 5, 40 * mb))
        assertEquals("written: all of it", "40 of 40 MB", com.onpath.app.ui.progress.BesideCount.bytes(39 * mb, 40 * mb, writing = true))
        assertEquals(null, com.onpath.app.ui.progress.BesideCount.bytes(5, 0))
        assertEquals("1 of 7 map areas", com.onpath.app.ui.progress.BesideCount.line(1, 7))
    }
}
