package com.onpath.app.ui.search

import com.onpath.app.search.AreaPlan
import com.onpath.app.search.OfflineIndex
import com.onpath.app.search.OwnSearchProvider
import com.onpath.app.search.SearchStore
import com.onpath.app.search.TownList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.Executors

/**
 * Field case 2026-12-23 (Chriss, „Meran“ from Hilden): the online search refused the connection and the town was missing.
 * The town comes from the app's town list and is the first row, above the station and the stop of the same name.
 */
class TownFirstSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }

    @Test fun withTheOnlineSearchDownTheTownLeadsOverStationAndStop() {
        val data = tmp.newFolder("data")
        File(data, OfflineIndex.POIS).writeText("""{"type":"FeatureCollection","features":[""" +
            listOf("Meran", "Merano", "Bozen").flatMapIndexed { i, n -> listOf("train", "bus").mapIndexed { k, kind ->
                """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.93 + i * 0.01},${51.16 + k * 0.01}]},"properties":{"id":"$kind-$n","kind":"$kind","name":"$n"}}"""
            } }.plus(listOf("Hilden", "Bozen").mapIndexed { i, n -> // the station named after the town, next to the searcher
                """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.94 + i * 0.001},51.17]},"properties":{"id":"hbf-$n","kind":"train","name":"$n Bahnhof"}}"""
            } + """{"type":"Feature","geometry":{"type":"Point","coordinates":[6.9302,51.17]},"properties":{"id":"bus-Meran-2","kind":"bus","name":"Meran"}}""") // the stop's other side
                .joinToString(",") + "]}")
        val list = TownList.read(File("src/main/assets/search/${TownList.FILE}").readBytes())
        val closedPort = ServerSocket(0).use { it.localPort } // nothing listens there: connection refused, as in the field
        // the search's state belongs to one thread, as the app's main thread
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        val s = SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), OwnSearchProvider("test", "http://127.0.0.1:$closedPort/api/", 2000), areaPlan = { AreaPlan.of(data) },
            openIndex = com.onpath.app.search.JdbcSearchDb.opener, towns = { list },
            networkUp = { false }, // the refused port stays refused: no second try to wait for
            context = { SearchContext(51.17, 6.94, null) })
        fun rows() = s.ui.results.map { "${it.place.name} ${it.place.kind}/${it.place.sub} ${it.place.id}" }
        val wrong = ArrayList<String>()
        try {
            // in the app's language or the town's own
            for ((query, cc) in listOf("Meran" to "IT", "Merano" to "IT", "Bozen" to "IT", "Bolzano" to "IT", "Hilden" to "DE", "Rom" to "IT", "Köln" to "DE", "Perth" to "AU")) {
                runBlocking(main) { s.onQuery(query) }
                waitFor("the online search failed for $query") { s.ui.query == query && s.ui.onlineDown }
                val first = s.ui.results.firstOrNull()?.place
                if (first?.kind != "place" || first.cc != cc) wrong += "$query: ${rows()}"
                if (query in setOf("Meran", "Bozen") && s.ui.results.map { it.place.kind }.let { "train" !in it || "bus" !in it }) wrong += "station and stop gone, $query: ${rows()}"
                if (query == "Meran" && s.ui.results.count { it.place.name == "Meran" && it.place.kind == "bus" } != 1) wrong += "the stop's two sides are not one row: ${rows()}"
                if (query in setOf("Hilden", "Bozen") && s.ui.results.none { it.place.id == "hbf-$query" }) wrong += "„$query Bahnhof“ gone: ${rows()}"
            }

            // no index yet (a new install, a damaged file – minutes with many areas): the town and the online row show at
            // once, a place of the map joins them when the index is there; before, all of it waited for the index
            val reading = java.util.concurrent.CountDownLatch(1)
            val online = com.onpath.app.search.SearchProvider { _, _, _ -> listOf(com.onpath.app.search.Place("o:N1", "Meran Museum", "museum",
                46.67, 11.16, source = com.onpath.app.search.Place.Source.ONLINE, cc = "IT", town = "Meran")) }
            val fresh = SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
                override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
            }), online, areaPlan = { reading.await(30, java.util.concurrent.TimeUnit.SECONDS); AreaPlan.of(data) },
                openIndex = com.onpath.app.search.JdbcSearchDb.opener, towns = { list }, context = { SearchContext(51.17, 6.94, null) })
            try {
                for (text in listOf("Mera", "Meran")) runBlocking(main) { fresh.onQuery(text) } // typing on does not wait longer
                waitFor("town and online row without the index") { fresh.ui.results.map { it.place.kind }.containsAll(listOf("place", "museum")) }
                assertEquals("the view says that the offline search is still being prepared", true, fresh.ui.indexing)
                assertEquals("the town first", "place IT", fresh.ui.results.first().place.let { "${it.kind} ${it.cc}" })
            } finally { reading.countDown() }
            waitFor("the station joins by itself, nothing on screen goes") {
                !fresh.ui.indexing && fresh.ui.results.map { it.place.kind }.containsAll(listOf("place", "museum", "train"))
            }
        } finally { scope.cancel(); main.close() }
        assertEquals("the town first, before station and stop", "", wrong.joinToString("\n"))
    }
}
