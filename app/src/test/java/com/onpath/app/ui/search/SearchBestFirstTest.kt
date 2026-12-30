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
 * Field case 2026-12-25 (Chriss, the airport of Sal in Cape Verde): the online search did not answer at first, then brought the
 * airport – below streets near home that fit one word of six. How well a hit fits decides, never where it comes from or
 * when; and a place picked once is found again, also without a network.
 */
class SearchBestFirstTest {
    @get:Rule val tmp = TemporaryFolder()

    private val airport = Place("o:W400064318", "Aeroporto Internacional Amílcar Cabral", "other", 16.7414, -22.9494, sub = "aerodrome",
        address = "Rua 5 de Março, 4110 Espargos", source = Place.Source.ONLINE, cc = "CV", town = "Espargos")

    /** The online search; null = it refuses the connection. */
    private class Service(@Volatile var places: List<Place>?) : SearchProvider {
        val asked = AtomicInteger()
        @Volatile var hangs = 0L // the next request answers only after so many ms
        override fun search(query: String, lat: Double, lon: Double): List<Place> {
            asked.incrementAndGet()
            val wait = hangs; hangs = 0; Thread.sleep(wait)
            return places ?: throw java.net.ConnectException("refused")
        }
    }

    private val prefs = HashMap<String, android.content.SharedPreferences>()
    private val main = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + main.asCoroutineDispatcher())

    /** The map of home: names that say a word for a kind, and one of a town. */
    private val homeMap = listOf(Triple("Flughafen Terminal A/B", "train", 51.278), Triple("Flughafen Düsseldorf", "train", 51.290),
        Triple("Flughafen Halle 6", "bus", 51.281), Triple("Supermarkt Meyer", "shop", 51.170), Triple("Hilden", "train", 51.169))

    /** A phone with two streets near home that fit „Cabral“ alone, and [homeMap]; the same kept places after each start. */
    private fun start(online: Service, lat: Double = 46.67, lon: Double = 11.16): SearchSession {
        val data = tmp.newFolder()
        File(data, com.onpath.app.search.OfflineIndex.POIS).writeText(homeMap.withIndex().joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { (i, p) ->
            """{"type":"Feature","geometry":{"type":"Point","coordinates":[6.77,${p.third}]},"properties":{"id":"n$i","kind":"${p.second}","name":"${p.first}"}}"""
        })
        // near Merano: a hut and a trail with the local name and the German one
        File(data, com.onpath.app.search.OfflineIndex.POIS).let { f -> f.writeText(f.readText().removeSuffix("]}") +
            """,{"type":"Feature","geometry":{"type":"Point","coordinates":[11.30,46.70]},"properties":{"id":"hut","kind":"hut","name":"Rifugio Bolzano","name_de":"Schlernhaus"}}]}""") }
        File(data, com.onpath.app.search.OfflineIndex.TRAILS).writeText("""{"type":"FeatureCollection","features":[{"type":"Feature",
            "geometry":{"type":"LineString","coordinates":[[11.20,46.70],[11.21,46.70],[11.22,46.70]]},"properties":{"t":"n","name":"Sentiero delle grotte","name_de":"Höhlenweg","tier":1,"len":1500}}]}""")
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
        return SearchSession(scope, data, tmp.newFolder(), store, online, openAddresses = { com.onpath.app.search.JdbcAddressDb(it) },
            areaPlan = { AreaPlan.of(data) }, openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            context = { SearchContext(lat, lon, null) })
    }

    private fun <T> SearchSession.on(block: SearchSession.() -> T): T = main.submit<T> { block() }.get()
    private fun SearchSession.ids() = ui.results.map { it.place.id }
    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }
    private fun ended(block: () -> Unit) = try { block() } finally { scope.cancel(); main.shutdown() }

    @Test fun theFullMatchLeadsAlsoWhenItComesOnlyOnTheSearchKey() = ended {
        for (text in listOf("Aeroporto Internacional Amílcar Cabral", "Aeroporto Internacional Amílcar Cabral, Espargos 4110",
                "Aeroporto Internacional Amílcar Cabral, Espargos 4110, Kap Verde")) {
            val online = Service(null)
            val s = start(online)
            s.on { onQuery(text) }
            waitFor("the online search failed, the streets show") { s.ui.onlineDown && s.ui.results.size >= 2 }
            online.places = listOf(airport)
            s.on { submit() }
            waitFor("the online search answered") { s.ui.onlineState == OnlineState.DONE }
            assertEquals("$text: ${s.ids()}", airport.id, s.ids().first())
            assertTrue("the streets stay below it: ${s.ids()}", s.ids().size >= 3)
        }
        // OnPath's own search keeps its order: „Meraan“ is Meran, though a village in Tunisia is written just so
        val own = listOf(Place("o:meran", "Meran", "place", 46.67135, 11.16463, sub = "town", source = Place.Source.ONLINE, cc = "IT", exact = false),
            Place("o:tunisia", "المرعنية", "place", 34.72816, 10.49147, sub = "village", source = Place.Source.ONLINE, cc = "TN", exact = true))
        start(Service(own)).let { s ->
            s.on { onQuery("Meraan") }
            waitFor("the own search answered") { s.ui.onlineState == OnlineState.DONE }
            assertEquals(own.map { it.id }, s.ids().filter { id -> own.any { it.id == id } })
        }
        // on Sal with the map of home (Chriss 2026-12-29: „Flughafen“ showed the stations of Düsseldorf, 4,664 km away): a word for a
        // kind alone means one near by; with a town's name it is found from anywhere
        val field = airport.copy(kind = "airfield", sub = null, exact = true)
        val market = Place("o:N1", "Minimercado", "shop", 16.598, -22.906, source = Place.Source.ONLINE, cc = "CV", exact = true)
        for ((text, answer, shown) in listOf(Triple("Flughafen", listOf(field), listOf(field.id)), Triple("Supermarkt", listOf(market), listOf(market.id)),
                Triple("Flughafen", emptyList(), emptyList()), Triple("Banhof", emptyList(), emptyList()),
                Triple("Flughafen Düsseldorf", emptyList(), listOf("n1")), Triple("Bahnhof Hilden", emptyList(), listOf("n4")))) {
            val s = start(Service(answer), 16.60, -22.905)
            s.on { onQuery(text) }
            waitFor("both searches answered $text") { !s.ui.searching && !s.ui.indexing }
            assertEquals("$text on Sal", shown, s.ids())
            assertEquals("$text: one line says that nothing is there", if (shown.isEmpty()) NothingFound.ANYWHERE else null, s.ui.nothingFound)
        }
        // a chip without a text says a kind too: „Bahn“ on Sal shows no station of home, at home it does
        for ((lat, lon, shown) in listOf(Triple(16.60, -22.905, emptySet()), Triple(51.17, 6.93, setOf("n0", "n1", "n2", "n4")))) {
            val s = start(Service(null), lat, lon)
            s.on { onCategory(com.onpath.app.search.SearchKinds.Category.TRANSIT) }
            waitFor("the phone's own answer for the chip") { !s.ui.searching && !s.ui.indexing }
            assertEquals("the chip at $lat", shown, s.ids().toSet())
            assertEquals(if (shown.isEmpty()) NothingFound.OF_KIND else null, s.ui.nothingFound)
        }
        // a trail and a hut are found by the name on the sign and by the German one, and shown by the one on the sign
        for ((text, name) in listOf("Höhlenweg" to "Sentiero delle grotte", "Sentiero delle grotte" to "Sentiero delle grotte",
                "Schlernhaus" to "Rifugio Bolzano", "Rifugio Bolzano" to "Rifugio Bolzano")) {
            val s = start(Service(emptyList()))
            s.on { onQuery(text) }
            waitFor("both searches answered $text") { !s.ui.searching && !s.ui.indexing }
            assertEquals(text, name, s.ui.results.firstOrNull()?.place?.name)
        }
        // at home the airport stands before the stops that are called after it
        start(Service(listOf(field.copy(id = "o:dus", name = "Flughafen Düsseldorf", lat = 51.28, lon = 6.76, town = null, cc = "DE"))), 51.17, 6.93).let { s ->
            s.on { onQuery("Flughafen") }
            waitFor("both searches answered") { !s.ui.searching && !s.ui.indexing }
            assertEquals("o:dus", s.ids().first())
            assertTrue("${s.ids()}", s.ids().containsAll(listOf("n0", "n2")))
        }
    }

    @Test fun aPlacePickedOnceIsFoundAgainWithoutANetwork() = ended {
        start(Service(null)).on { remember(airport, "Flughafen Sal") }
        for (text in listOf("amilcar", "Aeroporto Internacional Amílcar Cabral, Espargos 4110, Kap Verde", "Flughafen Sal")) {
            val s = start(Service(null)) // the app started again
            s.on { onQuery(text) }
            waitFor("the phone's own answer for $text") { !s.ui.searching }
            assertEquals("$text: ${s.ids()}", airport.id, s.ids().firstOrNull())
            // the online copy is the same row
            val online = start(Service(listOf(airport.copy(lat = airport.lat + 0.008))))
            online.on { onQuery(text) }
            waitFor("the online search answered $text") { online.ui.onlineState == OnlineState.DONE }
            assertEquals(1, online.ids().count { it == airport.id })
        }
        // a country alone brings no picked place up
        val italy = start(Service(null))
        italy.on { onQuery("Kap Verde") }
        waitFor("the phone's own answer") { !italy.ui.searching }
        assertFalse(airport.id in italy.ids())
        // „Löschen“ forgets the place and its text
        start(Service(null)).on { clearRecent() }
        val s = start(Service(null))
        s.on { onQuery("amilcar") }
        waitFor("the phone's own answer") { !s.ui.searching }
        assertFalse(airport.id in s.ids())
    }

    /** Typed: a refused connection is tried once more by itself. Pasted: a submitted search, one request. */
    @Test fun aRefusedConnectionIsTriedAgainAndAPastedTextIsSubmitted() = ended {
        val online = Service(null)
        val s = start(online)
        s.on { onQuery("Amílcar Cabral") }
        waitFor("both tries failed") { s.ui.onlineDown }
        assertEquals("tries", 2, online.asked.get())
        online.places = listOf(airport)
        s.on { onPaste("Amílcar Cabral, Espargos") }
        waitFor("the online search answered") { s.ui.onlineState == OnlineState.DONE }
        assertEquals(airport.id, s.ids().first())
        assertEquals(3, online.asked.get())
        // the server hangs: asked once more beside it, the first answer shows (2026-12-27: answers took up to 11 s)
        online.hangs = 8_000
        s.on { onQuery("Aeroporto Amílcar") }
        val from = System.nanoTime()
        waitFor("the second request answered") { s.ui.onlineState == OnlineState.DONE }
        assertTrue("without waiting for the hanging one", System.nanoTime() - from < 6_000_000_000)
        assertEquals(5, online.asked.get())
        for ((before, after) in listOf("" to "Amílcar Cabral", "Bar " to "Bar Olive Hilden")) assertTrue(after, SearchState.pasted(before, after))
        for ((before, after) in listOf("" to "Flughafen ", "Flug" to "Flughafen ", "Bar Olive" to "Bar Olive ", "Bar Olive" to "Olive", "a b" to "a b"))
            assertFalse("$before → $after", SearchState.pasted(before, after))
    }
}
