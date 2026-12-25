package com.onpath.app.ui

import com.onpath.app.domain.OfflineReady
import com.onpath.strings.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The offline sign in the navigation (Chriss 2026-12-04 „offline A ist gewählt“) is the Plan's: the same rule
 * ([MapBackground.label] first, else the route's own state, [OfflineReady.pillWord]) gives the same words and colours.
 */
class NavOfflineSignWordsTest {
    private val before = Locale.getDefault()
    @Before fun de() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private fun word(route: OfflineReady.State) =
        MapBackground.label(route, null, trip = false, notice = false)?.text ?: OfflineReady.pillWord(route)

    @Test fun loadingIsGreenWithItsWord() {
        val l = MapBackground.label(OfflineReady.State.LOADING, null, trip = false, notice = false)!!
        assertEquals(Txt.s(Res.string.maps_sign_route) + " …", l.text)
        assertEquals(MapBackground.Look.GREEN, l.look)
    }

    @Test fun readyAndIncompleteAreTheRoutesOwnSign() {
        assertNull(MapBackground.label(OfflineReady.State.READY, null, trip = false, notice = false))
        assertEquals("Offline verfügbar", word(OfflineReady.State.READY))
        assertNull(MapBackground.label(OfflineReady.State.MISSING, null, trip = false, notice = false))
        assertEquals("Offline: unvollständig", word(OfflineReady.State.MISSING))
    }
}
