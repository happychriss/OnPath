package com.onpath.app.ui.tour

import com.onpath.app.ui.MapLoadUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The box before „Los geht’s“ while the route's maps load (Chriss 2026-12-03 22:50 „ich mag V1A“): the bar and the line
 * come from the map wait behind the orange sign ([MapLoadUi]) – the count, the time only when it is known, without a
 * network a grey bar and the sentence „Offline: 3 von 7 Karten da …“. Never a number of its own.
 */
class StartBoxLoadTest {
    private val before = Locale.getDefault()
    @Before fun de() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private fun ui(kind: MapLoadUi.Kind, percent: Int, secondsLeft: Int?, late: Boolean = false) =
        MapLoadUi(kind, percent, secondsLeft, regions = 7, regionsDone = 3, late = late)

    @Test fun loadingShowsTheBarTheCountAndTheTime() {
        val l = StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 43, 120))!!
        assertEquals(43, l.percent)
        assertEquals("3 von 7 Kartenbereichen · noch etwa 2 Minuten", l.line)
        assertNull(l.offlineTitle)
        assertTrue(!l.paused)
    }

    @Test fun withoutAReliableTimeOnlyTheCount() {
        assertEquals("3 von 7 Kartenbereichen", StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 12, null))!!.line)
        assertEquals("a late step says no time", "3 von 7 Kartenbereichen", StartBoxLoad.of(ui(MapLoadUi.Kind.FINISHING, 90, 30, late = true))!!.line)
    }

    @Test fun withoutANetworkTheBarIsGreyAndTheSentenceSaysWhatIsHere() {
        val l = StartBoxLoad.of(ui(MapLoadUi.Kind.OFFLINE, 43, null))!!
        assertTrue(l.paused)
        assertEquals(43, l.percent)
        assertEquals("Offline: 3 von 7 Karten da, der Rest kommt mit Netz.", l.offlineTitle)
        assertNull("the count is in the sentence", l.line)
    }

    @Test fun nothingLoadingIsNoProgress() = assertNull(StartBoxLoad.of(null))
}
