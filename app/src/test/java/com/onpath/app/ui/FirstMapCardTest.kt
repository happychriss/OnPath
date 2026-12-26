package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellWhy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first map of the area (owner 2026-11-08, sketch A2; 2026-11-19 form A): after the phone setup the map for here
 * loads – the wait window shows it (the card's content went into it), never over the setup (field bug: the user had to
 * wait inside the onboarding); offline, the small card says so until the map is there.
 */
class FirstMapCardTest {
    private val own = CellId(543, 361)
    private val east = CellId(544, 361)
    private val mb = 1_048_576L
    private val here = CellJob(listOf(own, east), null, CellWhy.HERE)
    private val downloading = mapOf<CellId, CellState>(own to CellState.Downloading(6 * mb, 9 * mb), east to CellState.Queued(null, null))

    private fun of(job: CellJob? = here, states: Map<CellId, CellState> = downloading, sizes: Map<CellId, Long> = emptyMap(),
                   view: Boolean = true, setup: Boolean = false, plan: Boolean = true, available: Boolean = true) =
        FirstMapCard.of(job, states, sizes, view, setup, plan, available)

    @Test fun theWaitWindowShowsWhileTheMapForHereLoadsAfterTheSetup() {
        assertEquals(FirstMapCard.Ui.Loading, of())
        assertTrue(FirstMapCard.waits(here, downloading, emptyMap(), viewWithoutDetail = true, available = true))
        assertFalse("offline: the card, no window",
            FirstMapCard.waits(here, mapOf(own to CellState.Offline("x"), east to CellState.Offline("x")), emptyMap(), true, true))
        assertTrue("the phone's very first map: the window says offline too why and when it comes",
            FirstMapCard.waits(here, mapOf(own to CellState.Offline("x"), east to CellState.Offline("x")), emptyMap(), true, true, why = true))
    }

    /**
     * „Weitermachen“ hides the window, the loading goes on; another place = the window again. „Abbrechen“ on the first map
     * (owner 2026-12-25) stops it, also for the next start, until the user asks for a map; what others need stays.
     */
    @Test fun hiddenByTheUserItStaysAwayForTheseAreasOnly() {
        assertFalse(FirstMapCard.waits(here, downloading, emptyMap(), true, true, hidden = setOf(own, east)))
        assertTrue(FirstMapCard.waits(here, downloading, emptyMap(), true, true, hidden = setOf(CellId(500, 300))))

        val stored = mutableMapOf<String, Any?>()
        val dir = java.nio.file.Files.createTempDirectory("prefs").toFile()
        fun start() = FirstMapReason({ true }, com.onpath.app.data.Prefs(com.onpath.app.data.MapPrefs(stored), dir))
        val first = start()
        assertTrue("the first map comes by itself", first.of(here) && !first.stopped)
        first.stop()
        val again = start()
        assertTrue("after a restart still stopped, its sheet does not come again", again.stopped && !again.of(here))
        for (own in listOf(CellWhy.HERE, CellWhy.UPDATE)) { again.asked(own); assertTrue("$own is not the user's ask", again.stopped) }
        again.asked(CellWhy.TAPPED)
        assertFalse("„Detailkarte laden“: maps come by themselves again", again.stopped || start().stopped)

        val packages = CellId.packagesFor(here.cells)
        assertEquals("areas and their packages", (here.cells + packages).toSet(), FirstMapReason.dropped(here, emptySet(), here.cells.toSet()).toSet())
        assertEquals("one is on the phone: it stays, with its packages", (listOf(east) + (CellId.packagesFor(listOf(east)) - CellId.packagesFor(listOf(own)).toSet())).toSet(),
            FirstMapReason.dropped(here, setOf(own), here.cells.toSet()).toSet())
    }

    @Test fun goesByItselfWhenTheMapIsThere() {
        assertNull(of(states = mapOf(own to CellState.Ready("1"), east to CellState.Ready("1"))))
        assertNull("installed areas (no state any more)", of(states = emptyMap(), sizes = mapOf(own to 9 * mb, east to 8 * mb)))
    }

    @Test fun notWhereTheViewHasTheDetailedMap() = assertNull(of(view = false))

    @Test fun offlineSaysSo() {
        val off = mapOf<CellId, CellState>(own to CellState.Offline("no connection"), east to CellState.Offline("no connection"))
        assertEquals(FirstMapCard.Ui.Offline, of(states = off))
        // one area there, the other waits for the network: still offline
        assertEquals(FirstMapCard.Ui.Offline, of(states = mapOf(own to CellState.Ready("1"), east to CellState.Offline("x"))))
    }

    @Test fun preparedOnTheServerIsWaitedForToo() =
        assertEquals(FirstMapCard.Ui.Loading, of(states = mapOf(own to CellState.Building("base", 0.4, 60), east to CellState.Requested)))

    @Test fun onlyTheMapForHere_notAPointSearchOrRoute() {
        assertNull(of(job = CellJob(listOf(own), own, CellWhy.PLANNED)))
        assertNull(of(job = CellJob(listOf(own), own, CellWhy.SEARCHED)))
        assertNull(of(job = null))
    }

    @Test fun theBoxesAskForTheRest() {
        val failed = mapOf<CellId, CellState>(own to CellState.Failed("server"), east to CellState.Failed("server"))
        assertNull("failure: the HINWEIS box with Try again", of(states = failed))
        val wifi = mapOf<CellId, CellState>(own to CellState.WaitingForWifi(9 * mb), east to CellState.WaitingForWifi(8 * mb))
        assertNull("waiting for Wi-Fi: the mobile-data question", of(states = wifi))
    }

    @Test fun onlyInPlanWithDownloadsAndNeverOverThePhoneSetup() {
        assertNull(of(plan = false))
        assertNull(of(available = false))
        assertNull(of(setup = true))
    }

    /**
     * Chriss 2026-12-25 („Ja, so bauen“): the window waits for the own area only. It goes when that is drawn – not when it is
     * downloaded or only joined –, and the areas beside it, which load on, neither keep it nor bring it back.
     */
    @Test fun theWindowGoesWhenTheOwnAreaIsDrawnNotBeforeAndNotLater() {
        val hold = MapReadyHold()
        val ui = MapLoadUi(MapLoadUi.Kind.LOADING, 60, 20)
        fun window(states: Map<CellId, CellState>, sizes: Map<CellId, Long>, generation: Int, at: Long) =
            hold.next(ui.takeIf { FirstMapCard.waits(here, states, sizes, viewWithoutDetail = true, available = true) }, at, generation)
        val besideLoads = east to CellState.Downloading(1 * mb, 9 * mb)
        hold.styled(0); hold.idle()
        assertEquals(60, window(mapOf(own to CellState.Downloading(6 * mb, 9 * mb), east to CellState.Requested), emptyMap(), 0, 0)?.percent)
        assertEquals("downloaded, being joined", 60, window(mapOf(own to CellState.Installing, besideLoads), emptyMap(), 0, 1_000)?.percent)
        val joined = mapOf(own to CellState.Ready("1"), besideLoads); val sizes = mapOf(own to 9 * mb)
        assertEquals("joined, not drawn yet: never a white map", 100, window(joined, sizes, 1, 2_000)?.percent)
        hold.styled(1)
        assertEquals(100, window(joined, sizes, 1, 2_500)?.percent)
        hold.idle()
        assertNull("the own area is drawn: the window goes, the area beside loads on", window(joined, sizes, 1, 3_000))
        assertNull("the rest joined, not drawn yet: it stays away",
            window(mapOf(own to CellState.Ready("1"), east to CellState.Ready("1")), sizes + (east to 9 * mb), 2, 60_000))
    }
}
