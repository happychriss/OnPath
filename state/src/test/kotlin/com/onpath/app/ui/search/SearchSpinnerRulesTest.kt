package com.onpath.app.ui.search

import com.onpath.app.search.Place
import com.onpath.app.search.SavedPlaces
import com.onpath.app.search.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The spinner in the search field (owner 2026-12-06: „einfach nur den kreisel, für beide suchen“): [SearchUi.searching]
 * from the first letter until the offline AND – for 3+ letters – the online search have ended (answered, failed or timed
 * out). Only then may „nothing found“ show. The driver's stages are called by hand here, in the order the app's
 * SearchSession and the planner's worker call them.
 */
class SearchSpinnerRulesTest {
    private class Driven(online: Boolean) : SearchState(object : SearchPorts {
        override fun saved() = SavedPlaces()
        override fun recent(): List<Place> = emptyList()
        override fun addRecent(p: Place) {}
        override fun clearRecent() {}
        override fun indexedPlace(id: String): Place? = null
    }, online, { SearchContext(51.17, 6.94, null) }) {
        var last: Search? = null
        override fun run() { last = begin(); val s = last ?: return; if (!s.useOnline) onlineOff() }
    }

    private val hit = SearchHit(Place("n1", "Spar Algund", "supermarket", 46.68, 11.13), 90.0, 3, 3000.0, false)

    @Test fun spinnerFromTheFirstKeystrokeUntilBothEnded() {
        val d = Driven(online = true)
        assertFalse("empty search: no spinner", d.ui.searching)
        d.onQuery("spar")
        assertTrue("typed: spinner at once (offline running, online waits its 350 ms)", d.ui.searching)
        assertEquals("the online wait already counts as searching", OnlineState.LOADING, d.ui.onlineState)
        val s = d.last!!
        d.offlineDone(s, emptyList(), emptyList())
        assertTrue("offline found nothing, online still on its way: spinner stays", d.ui.searching)
        assertTrue(d.onlineLoading(s))
        d.onlineDone(s, OnlineAnswer(emptyList(), emptySet(), 51.17, 6.94))
        assertFalse("both ended: spinner gone", d.ui.searching)
    }

    @Test fun onlineFailedOrTimedOutEndsTheSpinner() {
        val d = Driven(online = true)
        d.onQuery("spar algund")
        val s = d.last!!
        d.offlineDone(s, listOf(hit), emptyList())
        assertTrue(d.ui.searching)
        d.onlineDone(s, null) // offline, server unreachable, or the 6 s limit
        assertFalse(d.ui.searching)
        assertEquals(OnlineState.FAILED, d.ui.onlineState)
    }

    @Test fun onlineFirstThenOfflineStillSpins() {
        val d = Driven(online = true)
        d.onQuery("spar algund")
        val s = d.last!!
        // the planner's worker may answer online first: the spinner waits for the offline part too
        d.onlineDone(s, OnlineAnswer(emptyList(), emptySet(), 51.17, 6.94))
        assertTrue("offline not answered yet for this text", d.ui.searching)
        d.offlineDone(s, emptyList(), emptyList())
        assertFalse(d.ui.searching)
    }

    @Test fun shortTextOfflineOnly() {
        val d = Driven(online = true)
        d.onQuery("sp")
        assertEquals("under 3 letters: no online search", OnlineState.IDLE, d.ui.onlineState)
        assertTrue(d.ui.searching)
        d.offlineDone(d.last!!, emptyList(), emptyList())
        assertFalse(d.ui.searching)
    }

    @Test fun noProviderOfflineOnly() {
        val d = Driven(online = false)
        d.onQuery("spar algund")
        assertTrue(d.ui.searching)
        d.offlineDone(d.last!!, emptyList(), emptyList())
        assertFalse(d.ui.searching)
    }

    @Test fun aNewKeystrokeSpinsAgainAndTheOldAnswerIsDropped() {
        val d = Driven(online = true)
        d.onQuery("spar")
        val old = d.last!!
        d.offlineDone(old, emptyList(), emptyList())
        d.onlineDone(old, null)
        assertFalse(d.ui.searching)
        d.onQuery("spar a")
        assertTrue(d.ui.searching)
        assertFalse("the older run's answer is dropped", d.offlineDone(old, emptyList(), emptyList()))
        assertTrue(d.ui.searching)
    }

    @Test fun clearedSearchNoSpinner() {
        val d = Driven(online = true)
        d.onQuery("spar")
        d.clear()
        assertFalse(d.ui.searching)
    }
}
