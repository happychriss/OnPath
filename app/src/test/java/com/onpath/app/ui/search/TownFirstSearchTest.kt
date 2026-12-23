package com.onpath.app.ui.search

import com.onpath.app.search.AreaPlan
import com.onpath.app.search.NominatimGate
import com.onpath.app.search.NominatimProvider
import com.onpath.app.search.OfflineIndex
import com.onpath.app.search.PhotonProvider
import com.onpath.app.search.SearchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder

/**
 * Field case 2026-12-23 (Chriss, „Meran“ from Hilden): Photon refused the connection, the search key asked Nominatim, and
 * the town was still missing. The way of the user over real HTTP against local servers: Photon's port is closed,
 * Nominatim gives its answers recorded that day (towns as boundary / administrative). The town is the first row,
 * above the station and the stop of the same name.
 */
class TownFirstSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun recorded(n: String) = javaClass.classLoader!!.getResourceAsStream("nominatim/$n-hilden.json")!!.readBytes()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }

    @Test fun withPhotonDownTheTownLeadsOverStationAndStop() {
        val data = tmp.newFolder("data")
        File(data, OfflineIndex.POIS).writeText("""{"type":"FeatureCollection","features":[""" +
            listOf("Meran", "Merano", "Bozen").flatMapIndexed { i, n -> listOf("train", "bus").mapIndexed { k, kind ->
                """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.93 + i * 0.01},${51.16 + k * 0.01}]},"properties":{"id":"$kind-$n","kind":"$kind","name":"$n"}}"""
            } }.joinToString(",") + "]}")
        val closed = ServerSocket(0).use { it.localPort } // nothing listens there: connection refused, as in the field
        val nominatim = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        kotlin.concurrent.thread(isDaemon = true) {
            while (!nominatim.isClosed) {
                val c = try { nominatim.accept() } catch (_: java.net.SocketException) { break } // expected: closed at the test's end
                c.use {
                    val r = it.getInputStream().bufferedReader()
                    val first = r.readLine() ?: return@use
                    while (!r.readLine().isNullOrEmpty()) Unit
                    val b = recorded(URLDecoder.decode(Regex("[?&]q=([^& ]*)").find(first)!!.groupValues[1], "UTF-8").lowercase())
                    it.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush()
                    }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val s = SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
                override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
            }), PhotonProvider("test", "http://127.0.0.1:$closed/api/", 2000), areaPlan = { AreaPlan.of(data) },
                openIndex = com.onpath.app.search.JdbcSearchDb.opener,
                fallback = NominatimProvider("test", "http://127.0.0.1:${nominatim.localPort}/search", 2000, NominatimGate()) { },
                context = { SearchContext(51.17, 6.94, null) })
            val wrong = ArrayList<String>()
            for ((query, town) in listOf("Meran" to "o:R47283", "Merano" to "o:R47283", "Bozen" to "o:R47207")) {
                s.onQuery(query)
                waitFor("Photon failed for $query") { s.ui.query == query && s.ui.onlineState == OnlineState.FAILED }
                s.submit()
                waitFor("the stand-in answered $query") { s.ui.onlineState == OnlineState.DONE }
                val rows = s.ui.results.map { "${it.place.name} ${it.place.kind}/${it.place.sub} ${it.place.id}" }
                println("after the search key, $query: $rows")
                if (s.ui.results.firstOrNull()?.place?.id != town) wrong += "$query: $rows"
            }
            assertEquals("the town first, before station and stop", emptyList<String>(), wrong)
        } finally { scope.cancel(); nominatim.close() }
    }
}
