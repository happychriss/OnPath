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
 * come from the map wait behind the orange sign ([MapLoadUi]) – how much of it, the time only when it is known and only at the
 * bar's right end (Chriss 2026-12-06, Fassung C: „Noch ca. 2 Min.“), without a network a grey bar and the sentence „Offline: 3 von 7
 * Karten da …“.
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
        assertNull("no size known: no line, never a count of areas (Chriss 2026-12-26)", l.line)
        assertEquals("the time at the bar's right end", "Noch ca. 2 Min.", l.barLabel)
        assertNull(l.offlineTitle)
        assertTrue(!l.paused)
        val mb = 1_048_576L
        val half = StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 75, null).copy(amount = com.onpath.app.ui.LoadAmount(242 * mb, 117 * mb)))!!
        assertEquals("117 von 242 MB", half.line)
        assertEquals("the bar is the line's „117 von 242 MB“, not the time over all steps (field, Chriss 2026-12-26)", 48, half.percent)
        assertTrue("they load", l.loading)
        assertTrue("one failed: they will not all come by themselves", !StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 43, 120).copy(failed = 1))!!.loading)
        val held = StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 43, 120).copy(serverWait = "off"))!!
        assertTrue("the server holds them: the bar stands, nothing loads", held.paused && !held.loading)
    }

    @Test fun withoutAReliableTimeNoTime() {
        val none = StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 12, null))!!
        assertNull("no estimate: no label at the bar", none.barLabel)
        val late = StartBoxLoad.of(ui(MapLoadUi.Kind.FINISHING, 90, 30, late = true))!!
        assertNull("a late step says no time", late.barLabel)
    }

    @Test fun withoutANetworkTheBarIsGreyAndTheSentenceSaysWhatIsHere() {
        val l = StartBoxLoad.of(ui(MapLoadUi.Kind.OFFLINE, 43, null))!!
        assertTrue(l.paused)
        assertEquals(43, l.percent)
        assertEquals("Offline: 3 von 7 Karten da, der Rest kommt mit Netz.", l.offlineTitle)
        assertNull("the count is in the sentence", l.line)
        assertNull("paused: no time", l.barLabel)
    }

    @Test fun waitingForWifiIsSaidSoTheBoxCanOfferMobileData() {
        val l = StartBoxLoad.of(ui(MapLoadUi.Kind.WIFI, 10, null))!!
        assertTrue(l.waitsForWifi && l.paused && !l.loading)
        assertTrue(!StartBoxLoad.of(ui(MapLoadUi.Kind.LOADING, 10, null))!!.waitsForWifi)
    }

    @Test fun aFailureSaysWhy() =
        assertEquals("Kein Platz", StartBoxLoad.of(ui(MapLoadUi.Kind.FAILED, 10, null).copy(reason = "Kein Platz"))!!.line)

    @Test fun nothingLoadingIsNoProgress() = assertNull(StartBoxLoad.of(null))
}
