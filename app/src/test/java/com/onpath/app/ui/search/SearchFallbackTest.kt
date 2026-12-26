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
    private class Down(private val gate: CountDownLatch = CountDownLatch(0), override val sendsPosition: Boolean = false) : SearchProvider {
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

    @Test fun theStandInIsNotAskedWhenPhotonAnswersNorForAShortText() = withScope { scope ->
        val nominatim = Answers(listOf(perth))
        val s = session(scope, Answers(listOf(perth.copy(id = "o:N1"))), nominatim)
        s.onQuery("Perth")
        s.submit()
        waitFor("Photon answered") { s.ui.onlineState == OnlineState.DONE }
        s.submit()
        Thread.sleep(100)
        assertEquals(0, nominatim.asked.get())

        val short = session(scope, Down(), nominatim)
        short.onQuery("Pe")
        short.submit()
        Thread.sleep(SearchState.DEBOUNCE_MS + 200)
        assertEquals(0, nominatim.asked.get())
        assertFalse(short.ui.onlineDown)
    }

    /**
     * Someone opens the search for the first time (Chriss 2026-12-25): a note says what the online search sends. Before its
     * OK nothing goes out – not while typing, not by the search key, not for a shared place – while the phone's own search
     * answers. OK searches the typed text online; the note never comes back, also not after a restart. Without OnPath's own
     * search no position goes out (Chriss 2026-12-26): no note, the text goes online at once.
     */
    @Test fun nothingGoesOnlineBeforeTheFirstNoteIsRead() = withScope { scope ->
        val prefs = HashMap<String, android.content.SharedPreferences>()
        fun store() = SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs.getOrPut(name) { com.onpath.app.data.MapPrefs() }
        })
        val nominatim = Answers(listOf(perth))
        val photonAlone = com.onpath.app.search.OnlineServices.main("test"); val withOwn = com.onpath.app.search.OnlineServices.main("test", "http://127.0.0.1:9/own/")
        assertEquals("only the own search gets a position", listOf(false, true), listOf(photonAlone.sendsPosition, withOwn.sendsPosition))
        val photon = Down(sendsPosition = withOwn.sendsPosition); val alone = Down(sendsPosition = photonAlone.sendsPosition)
        val towns = com.onpath.app.search.TownList.EMPTY
        fun start(online: SearchProvider = photon): SearchSession {
            val data = tmp.newFolder(); val st = store()
            java.io.File(data, "pois.geojson").writeText("""{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"id":"n1","kind":"restaurant","name":"Perth Stube"},"geometry":{"type":"Point","coordinates":[6.94,51.17]}}]}""")
            return SearchSession(scope, data, tmp.newFolder(), st, online, areaPlan = { AreaPlan.of(data) },
                openIndex = com.onpath.app.search.JdbcSearchDb.opener, fallback = nominatim, towns = { towns }, onlineNote = st,
                context = { SearchContext(51.17, 6.94, null) })
        }
        val textOnly = start(alone)
        textOnly.onOpen()
        assertFalse("no position goes out: no note", textOnly.ui.onlineNote)
        textOnly.onQuery("Perth")
        waitFor("online without an OK") { alone.asked.get() > 0 }

        val s = start()
        s.onOpen()
        assertTrue(s.ui.onlineNote)
        s.onQuery("Perth")
        s.submit()
        waitFor("the phone's own hit") { s.ui.results.any { it.place.name == "Perth Stube" } }
        val shared = kotlinx.coroutines.runBlocking { s.findShared("Olive", "Mittelstraße 25, 40721 Hilden", null) }
        assertEquals("a shared place leads to the search", com.onpath.app.search.SharedPlaceLookup.Result.Unsure("Olive Hilden"), shared)
        Thread.sleep(SearchState.DEBOUNCE_MS + 200) // stays off: nothing asked
        assertEquals("asked before OK", 0, photon.asked.get() + nominatim.asked.get())
        assertFalse("no spinner, no „online does not answer“", s.ui.searching || s.ui.onlineDown)

        s.onlineNoteOk()
        assertFalse(s.ui.onlineNote)
        waitFor("the typed text goes online") { s.ui.onlineState == OnlineState.FAILED }
        s.submit()
        waitFor("the stand-in may be asked") { s.ui.onlineState == OnlineState.DONE }
        assertEquals("Photon with its one second try, the stand-in once", listOf(2, 1), listOf(photon.asked.get(), nominatim.asked.get()))

        val later = start()
        later.onOpen()
        assertFalse("once only", later.ui.onlineNote)
        later.onQuery("Perth")
        waitFor("online at once") { photon.asked.get() == 3 }
    }
}
