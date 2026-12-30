package com.onpath.app.ui

import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-12-03 („auf 99, dann auf 100, dann wird der Bildschirm weiß, dann erscheint die Karte“; VISION: nothing
 * blinks): when everything is there the map style is loaded again for the new map – the wait window stays at 100 until
 * the map has drawn it, at most [MapReadyHold.MAX_MS], so the white between them is never seen.
 */
class MapReadyHoldTest {
    private val loading = MapLoadUi(MapLoadUi.Kind.FINISHING, 97, 2)

    @Test fun theWindowStaysAt100UntilTheMapDrewTheNewStyle() {
        val h = MapReadyHold()
        assertEquals(loading, h.next(loading, 0, behind = true))
        val held = h.next(null, 1_000, behind = true)!!
        assertEquals(100, held.percent)
        assertNull("no time left at 100", held.secondsLeft)
        assertTrue("it says that the map is being drawn, a ring turns beside it", held.drawing && held.window.busy && !loading.window.busy)
        assertEquals(Txt.s(Res.string.maps_phase_drawing), held.window.status)
        assertEquals(100, h.next(null, 3_000, behind = true)!!.percent)
        assertNull("drawn: the window goes", h.next(null, 3_500, behind = false))
        assertNull("and stays away", h.next(null, 4_000, behind = true))
        // by the map store's generations: the own area came with 1, its neighbours are joined as 2 meanwhile
        val g = MapReadyHold()
        g.next(loading, 0, newest = 0)
        assertEquals(100, g.next(null, 1_000, newest = 1)!!.percent)
        assertEquals("not drawn yet", 100, g.next(null, 2_000, newest = 2)!!.percent)
        g.styled(1)
        assertEquals("loaded, not drawn yet", 100, g.next(null, 2_200, newest = 2)!!.percent)
        g.rests()
        assertNull("the own area is drawn: the neighbours do not hold it", g.next(null, 2_500, newest = 2))
    }

    @Test fun neverHeldLongerThanTheLimit() {
        val h = MapReadyHold()
        h.next(loading, 0, behind = true)
        assertEquals(100, h.next(null, 1_000, behind = true)!!.percent)
        assertNull(h.next(null, 1_000 + MapReadyHold.MAX_MS, behind = true))
    }

    @Test fun nothingHeldWhenNoWindowWasShownOrTheMapIsAlreadyDrawn() {
        assertNull(MapReadyHold().next(null, 0, behind = true))
        val h = MapReadyHold()
        h.next(loading, 0, behind = false)
        assertNull(h.next(null, 500, behind = false))
    }

    @Test fun aWindowTheUserClosedIsNotHeld() {
        val h = MapReadyHold()
        h.next(loading, 0, behind = true)
        h.drop()
        assertNull(h.next(null, 500, behind = true))
    }

    @Test fun aFailedWaitIsNotHeldAsReady() {
        val h = MapReadyHold()
        h.next(MapLoadUi(MapLoadUi.Kind.FAILED, 40, null, reason = "x"), 0, behind = true)
        assertNull(h.next(null, 500, behind = true))
    }
}
