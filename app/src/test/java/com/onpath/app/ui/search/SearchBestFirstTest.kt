package com.onpath.app.ui.search

import com.onpath.app.search.AddressIndex
import com.onpath.app.search.AreaPlan
import com.onpath.app.search.Place
import com.onpath.app.search.SearchProvider
import com.onpath.app.search.SearchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Field case 2026-12-25 (Chriss, the airport of Sal in Cape Verde): Photon did not answer, „Weiter online suchen“ brought the
 * airport – below streets near home that fit one word of six. How well a hit fits decides, never where it comes from or
 * when; and a place picked once is found again, also without a network.
 */
class SearchBestFirstTest {
    @get:Rule val tmp = TemporaryFolder()

    private val airport = Place("o:W400064318", "Aeroporto Internacional Amílcar Cabral", "other", 16.7414, -22.9494, sub = "aerodrome",
        address = "Rua 5 de Março, 4110 Espargos", source = Place.Source.ONLINE, cc = "CV", town = "Espargos")

    private class Service(private val places: List<Place>?) : SearchProvider {
        val asked = AtomicInteger()
        override val attribution = "test"
        override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
            asked.incrementAndGet()
            return places ?: throw java.net.ConnectException("refused")
        }
    }

    private val prefs = HashMap<String, android.content.SharedPreferences>()
    private val main = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + main.asCoroutineDispatcher())

    /** A phone with two streets near home that fit „Cabral“ alone; the same kept places after each start. */
    private fun start(photon: Service, standIn: Service): SearchSession {
        val data = tmp.newFolder()
        val file = File(data, AddressIndex.FILE)
        File(javaClass.getResource("/search/addresses-fixture.sqlite")!!.toURI()).copyTo(file)
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
            c.createStatement().use { s ->
                for (i in 50..51) {
                    s.execute("INSERT INTO street VALUES($i, 'Cabral $i', NULL, 1, NULL, '39012', 0, 4667000, 1115000)")
                    s.execute("INSERT INTO word VALUES('cabral', $i)")
                }
            }
        }
        val store = SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs.getOrPut(name) { com.onpath.app.data.MapPrefs() }
        })
        return SearchSession(scope, data, tmp.newFolder(), store, photon, openAddresses = { com.onpath.app.search.JdbcAddressDb(it) },
            areaPlan = { AreaPlan.of(data) }, openIndex = com.onpath.app.search.JdbcSearchDb.opener, fallback = standIn,
            context = { SearchContext(46.67, 11.16, null) })
    }

    private fun <T> SearchSession.on(block: SearchSession.() -> T): T = main.submit<T> { block() }.get()
    private fun SearchSession.ids() = ui.results.map { it.place.id }
    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }
    private fun ended(block: () -> Unit) = try { block() } finally { scope.cancel(); main.shutdown() }

    @Test fun withPhotonDownTheFullMatchFromTheStandInLeads() = ended {
        for (text in listOf("Aeroporto Internacional Amílcar Cabral", "Aeroporto Internacional Amílcar Cabral, Espargos 4110",
                "Aeroporto Internacional Amílcar Cabral, Espargos 4110, Kap Verde")) {
            val s = start(Service(null), Service(listOf(airport)))
            s.on { onQuery(text) }
            waitFor("Photon failed, the streets show") { s.ui.onlineDown && s.ui.results.size >= 2 }
            s.on { submit() }
            waitFor("the stand-in answered") { s.ui.onlineState == OnlineState.DONE }
            assertEquals("$text: ${s.ids()}", airport.id, s.ids().first())
            assertTrue("the streets stay below it: ${s.ids()}", s.ids().size >= 3)
        }
        // OnPath's own search keeps its order: „Meraan“ is Meran, though a village in Tunisia is written just so
        val own = listOf(Place("o:meran", "Meran", "place", 46.67135, 11.16463, sub = "town", source = Place.Source.ONLINE, cc = "IT", exact = false),
            Place("o:tunisia", "المرعنية", "place", 34.72816, 10.49147, sub = "village", source = Place.Source.ONLINE, cc = "TN", exact = true))
        // from outside Europe with Photon's rows: one that fits no word, or its own Meran (then the own copy is left out)
        val far = Place("o:N1", "Bar Sport", "bar", 16.74, -22.94, source = Place.Source.ONLINE, cc = "CV")
        val meran = own[0].copy(id = "o:N2", exact = null)
        for ((answer, wanted) in listOf(own to own.map { it.id }, listOf(far) + own to own.map { it.id }, listOf(meran, own[1]) to listOf("o:N2", "o:tunisia"))) {
            val s = start(Service(answer), Service(null))
            s.on { onQuery("Meraan") }
            waitFor("the own search answered") { s.ui.onlineState == OnlineState.DONE }
            assertEquals(wanted, s.ids().filter { it in wanted })
        }
    }

    @Test fun aPlacePickedOnceIsFoundAgainWithoutANetwork() = ended {
        start(Service(null), Service(null)).on { remember(airport, "Flughafen Sal") }
        for (text in listOf("amilcar", "Aeroporto Internacional Amílcar Cabral, Espargos 4110, Kap Verde", "Flughafen Sal")) {
            val s = start(Service(null), Service(null)) // the app started again
            s.on { onQuery(text) }
            waitFor("the phone's own answer for $text") { !s.ui.searching }
            assertEquals("$text: ${s.ids()}", airport.id, s.ids().firstOrNull())
            // the online copy is the same row
            val online = start(Service(listOf(airport.copy(lat = airport.lat + 0.008))), Service(null))
            online.on { onQuery(text) }
            waitFor("Photon answered $text") { online.ui.onlineState == OnlineState.DONE }
            assertEquals(1, online.ids().count { it == airport.id })
        }
        // a country alone brings no picked place up
        val italy = start(Service(null), Service(null))
        italy.on { onQuery("Kap Verde") }
        waitFor("the phone's own answer") { !italy.ui.searching }
        assertFalse(airport.id in italy.ids())
        // „Löschen“ forgets the place and its text
        start(Service(null), Service(null)).on { clearRecent() }
        val s = start(Service(null), Service(null))
        s.on { onQuery("amilcar") }
        waitFor("the phone's own answer") { !s.ui.searching }
        assertFalse(airport.id in s.ids())
    }

    /** Typed: a refused connection is tried once more by itself, the stand-in never. Pasted: a submitted search, one request to it. */
    @Test fun aRefusedConnectionIsTriedAgainAndAPastedTextIsSubmitted() = ended {
        val photon = Service(null); val standIn = Service(listOf(airport))
        val s = start(photon, standIn)
        s.on { onQuery("Amílcar Cabral") }
        waitFor("both tries failed") { s.ui.onlineDown }
        assertEquals("tries, stand-in", listOf(2, 0), listOf(photon.asked.get(), standIn.asked.get()))
        assertTrue("no full match: „Weiter online suchen“ leads the list", s.ui.askOnlineFirst)
        s.on { onPaste("Amílcar Cabral, Espargos") }
        waitFor("the stand-in answered") { s.ui.onlineState == OnlineState.DONE }
        assertEquals(airport.id, s.ids().first())
        assertEquals(1, standIn.asked.get())
        for ((before, after) in listOf("" to "Amílcar Cabral", "Bar " to "Bar Olive Hilden")) assertTrue(after, SearchState.pasted(before, after))
        for ((before, after) in listOf("" to "Flughafen ", "Flug" to "Flughafen ", "Bar Olive" to "Bar Olive ", "Bar Olive" to "Olive", "a b" to "a b"))
            assertFalse("$before → $after", SearchState.pasted(before, after))
    }
}
