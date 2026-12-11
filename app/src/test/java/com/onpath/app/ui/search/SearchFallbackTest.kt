package com.onpath.app.ui.search

import com.onpath.app.search.AreaPlan
import com.onpath.app.search.Place
import com.onpath.app.search.SearchProvider
import com.onpath.app.search.SearchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Field case 2026-12-09 (Chriss, „Perth“ on the Pixel): Photon did not answer (6 s timeout), the search showed only the
 * map's places. Now a SUBMITTED search (the keyboard's search key) asks the stand-in (Nominatim) once – never while
 * typing; when that does not answer either, the line „Die Online-Suche antwortet gerade nicht …“ shows ([SearchUi.onlineDown]).
 */
class SearchFallbackTest {
    @get:Rule val tmp = TemporaryFolder()

    private val perth = Place("o:N29277817", "Perth", "place", -31.9559, 115.8606, sub = "city", address = "Westaustralien",
        source = Place.Source.ONLINE, cc = "AU", town = "Perth")

    /** Photon: a timeout, after [gate] opens (so a test can submit while it is still asking). */
    private class Down(private val gate: CountDownLatch = CountDownLatch(0)) : SearchProvider {
        val asked = AtomicInteger()
        override val attribution = "down"
        override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
            asked.incrementAndGet(); gate.await(10, TimeUnit.SECONDS); throw SocketTimeoutException("timeout")
        }
    }

    private class Answers(private val places: List<Place>) : SearchProvider {
        val asked = AtomicInteger()
        override val attribution = "stand-in"
        override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
            asked.incrementAndGet(); return places
        }
    }

    private fun waitFor(what: String, ms: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }

    private fun session(scope: CoroutineScope, online: SearchProvider, fallback: SearchProvider?): SearchSession {
        val data = tmp.newFolder()
        return SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), online, areaPlan = { AreaPlan.of(data) }, openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            fallback = fallback, context = { SearchContext(51.17, 6.94, null) })
    }

    private fun withScope(block: (CoroutineScope) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try { block(scope) } finally { scope.cancel() }
    }

    @Test fun photonTimeoutThenSubmitShowsTheStandInsHit() = withScope { scope ->
        val photon = Down(); val nominatim = Answers(listOf(perth))
        val s = session(scope, photon, nominatim)
        s.onQuery("Perth")
        waitFor("Photon failed") { s.ui.onlineState == OnlineState.FAILED }
        assertEquals("typing alone never asks the stand-in", 0, nominatim.asked.get())
        assertTrue(s.ui.onlineDown)

        s.submit()
        waitFor("stand-in answered") { s.ui.onlineState == OnlineState.DONE }
        assertEquals(listOf("Perth"), s.ui.results.map { it.place.name })
        assertFalse(s.ui.onlineDown)
        assertEquals(1, nominatim.asked.get())
    }

    @Test fun submitWhilePhotonStillAsksTakesTheStandInWhenItFails() = withScope { scope ->
        val hold = CountDownLatch(1)
        val photon = Down(hold); val nominatim = Answers(listOf(perth))
        val s = session(scope, photon, nominatim)
        s.onQuery("Perth")
        waitFor("Photon asked") { photon.asked.get() == 1 }
        s.submit()
        hold.countDown()
        waitFor("stand-in answered") { s.ui.onlineState == OnlineState.DONE }
        assertEquals(listOf("Perth"), s.ui.results.map { it.place.name })
        assertEquals(1, nominatim.asked.get())
    }

    @Test fun bothDownShowTheLine() = withScope { scope ->
        val nominatim = Down()
        val s = session(scope, Down(), nominatim)
        s.onQuery("Perth")
        waitFor("Photon failed") { s.ui.onlineState == OnlineState.FAILED }
        s.submit()
        waitFor("stand-in asked") { nominatim.asked.get() == 1 }
        waitFor("both failed") { s.ui.onlineState == OnlineState.FAILED }
        assertTrue(s.ui.onlineDown)
        assertTrue(s.ui.results.isEmpty())
    }

    @Test fun anAnsweringPhotonNeverAsksTheStandIn() = withScope { scope ->
        val nominatim = Answers(listOf(perth))
        val s = session(scope, Answers(listOf(perth.copy(id = "o:N1"))), nominatim)
        s.onQuery("Perth")
        s.submit()
        waitFor("Photon answered") { s.ui.onlineState == OnlineState.DONE }
        s.submit()
        Thread.sleep(100)
        assertEquals(0, nominatim.asked.get())
    }

    @Test fun shortTextsStayOffline() = withScope { scope ->
        val nominatim = Answers(listOf(perth))
        val s = session(scope, Down(), nominatim)
        s.onQuery("Pe")
        s.submit()
        Thread.sleep(SearchState.DEBOUNCE_MS + 200)
        assertEquals(0, nominatim.asked.get())
        assertFalse(s.ui.onlineDown)
    }
}
