package com.onpath.app.ui.search

import com.onpath.app.data.Geo
import com.onpath.app.search.AreaPlan
import com.onpath.app.search.NominatimGate
import com.onpath.app.search.NominatimProvider
import com.onpath.app.search.OfflineIndex
import com.onpath.app.search.PhotonProvider
import com.onpath.app.search.SearchStore
import com.onpath.app.search.TownList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * Field case 2026-12-23 (Chriss, „Meran“ from Hilden): Photon refused the connection, the search key asked Nominatim, and
 * the town was still missing. The user's way over real HTTP against local servers: Photon's port is closed, Nominatim gives
 * its answers recorded that day (towns as boundary / administrative). The town is the first row, above the station and the
 * stop of the same name – first without the town list, so the list hides no fault of the services, then with it, then
 * with both services down.
 */
class TownFirstSearchTest {
    @get:Rule val tmp = TemporaryFolder()

    /** BUILT after NationalParkSearchTest's case, not recorded: the municipality before the park of that name. */
    private val torresDelPaine = """[{"osm_type":"relation","osm_id":9000002,"lat":"-51.1","lon":"-72.7","category":"boundary",
        "type":"administrative","addresstype":"municipality","name":"Torres del Paine"},
        {"osm_type":"relation","osm_id":9000001,"lat":"-50.95","lon":"-73.0","category":"boundary","type":"national_park",
        "addresstype":"national_park","name":"Parque Nacional Torres del Paine"}]"""

    /** The town centres (Pfarrplatz in Meran, Waltherplatz in Bozen): a pick must land in the town, not in the middle of its area. */
    private val centres = mapOf("o:R47283" to (46.6715 to 11.1625), "o:R47207" to (46.4983 to 11.3548))

    /** Set: the recorded answers with „town“ / „city“ REBUILT as „municipality“ (how Nominatim names many in AT, CH, IT) – not recorded. */
    @Volatile private var asMunicipality = false

    private fun answer(q: String): ByteArray {
        if (q == "Torres del Paine") return torresDelPaine.toByteArray()
        val recorded = javaClass.classLoader!!.getResourceAsStream("nominatim/${q.lowercase()}-hilden.json")!!.readBytes().toString(Charsets.UTF_8)
        if (!asMunicipality) return recorded.toByteArray()
        return recorded.replace(Regex("\"addresstype\":\\s*\"(town|city)\""), "\"addresstype\":\"municipality\"").also { check(it != recorded) }.toByteArray()
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(2) }
    }

    private fun closedPort() = ServerSocket(0).use { it.localPort } // nothing listens there: connection refused, as in the field

    private fun nominatim() = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { server ->
        kotlin.concurrent.thread(isDaemon = true) {
            while (true) {
                val c = try { server.accept() } catch (_: java.net.SocketException) { break } // expected: closed at the test's end
                c.use {
                    val r = it.getInputStream().bufferedReader()
                    val first = r.readLine() ?: return@use
                    while (!r.readLine().isNullOrEmpty()) Unit
                    val b = answer(URLDecoder.decode(Regex("[?&]q=([^& ]*)").find(first)!!.groupValues[1], "UTF-8"))
                    it.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush()
                    }
                }
            }
        }
    }

    @Test fun withPhotonDownTheTownLeadsOverStationAndStop() {
        val data = tmp.newFolder("data")
        File(data, OfflineIndex.POIS).writeText("""{"type":"FeatureCollection","features":[""" +
            listOf("Meran", "Merano", "Bozen").flatMapIndexed { i, n -> listOf("train", "bus").mapIndexed { k, kind ->
                """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.93 + i * 0.01},${51.16 + k * 0.01}]},"properties":{"id":"$kind-$n","kind":"$kind","name":"$n"}}"""
            } }.plus(listOf("Hilden", "Bozen").mapIndexed { i, n -> // the station named after the town, next to the searcher
                """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.94 + i * 0.001},51.17]},"properties":{"id":"hbf-$n","kind":"train","name":"$n Bahnhof"}}"""
            } + """{"type":"Feature","geometry":{"type":"Point","coordinates":[6.9302,51.17]},"properties":{"id":"bus-Meran-2","kind":"bus","name":"Meran"}}""") // the stop's other side
                .joinToString(",") + "]}")
        val list = TownList.read(File("src/main/assets/search/${TownList.FILE}").readBytes())
        val server = nominatim()
        // the search's state belongs to one thread, as the app's main thread
        val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + main)
        fun SearchSession.type(q: String) = runBlocking(main) { onQuery(q) }
        fun SearchSession.ask() = runBlocking(main) { submit(); yield() } // yield: the request has started
        fun session(standInPort: Int, towns: TownList) = SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), PhotonProvider("test", "http://127.0.0.1:${closedPort()}/api/", 2000), areaPlan = { AreaPlan.of(data) },
            openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            fallback = NominatimProvider("test", "http://127.0.0.1:$standInPort/search", 2000, NominatimGate()) { }, towns = { towns },
            networkUp = { false }, // the refused port stays refused: no second try to wait for
            context = { SearchContext(51.17, 6.94, null) })
        fun SearchSession.rows() = ui.results.map { "${it.place.name} ${it.place.kind}/${it.place.sub} ${it.place.id}" }
        val wrong = ArrayList<String>()
        try {
            for (towns in listOf(TownList.EMPTY, list)) for (rebuilt in listOf(false, true)) for (way in listOf("the search key", "the row „search online again“")) {
                asMunicipality = rebuilt
                val s = session(server.localPort, towns)
                for ((query, town) in listOf("Meran" to "o:R47283", "Merano" to "o:R47283", "Bozen" to "o:R47207")) {
                    // without the list nothing says that „Merano“ is „Meran“: the row is there, below the exact names
                    val first = query != "Merano" || !towns.isEmpty
                    s.type(query)
                    if (way == "the search key") s.ask() // while Photon is still asked; the row shows only after it failed
                    else { waitFor("Photon failed for $query") { s.ui.query == query && s.ui.onlineDown }; s.ask() }
                    waitFor("the stand-in answered $query") { s.ui.onlineState == OnlineState.DONE }
                    val ids = s.ui.results.map { it.place.id }
                    val case = "$query, $way, ${if (towns.isEmpty) "no list" else "with the list"}${if (rebuilt) ", municipality" else ""}: ${s.rows()}"
                    if (if (first) ids.firstOrNull() != town else town !in ids) wrong += "town not first – $case"
                    if (ids.count { it == town || it.startsWith(TownList.ID) && query != "Merano" } != 1) wrong += "the town not exactly once – $case"
                    s.ui.results.first { it.place.id == town }.place.let { p ->
                        val m = Geo.distance(p.lat, p.lon, centres.getValue(town).first, centres.getValue(town).second)
                        if (m > 2000) wrong += "${m.toInt()} m from the town's centre – $case"
                    }
                    if ("o:R47046" in ids) wrong += "the province as a town – $case"
                    if (s.ui.results.map { it.place.kind }.let { "train" !in it || "bus" !in it }) wrong += "station and stop gone – $case"
                    if (query == "Meran" && s.ui.results.count { it.place.name == "Meran" && it.place.kind == "bus" } != 1) wrong += "the stop's two sides are not one row – $case"
                }
            }
            // the owner's park before the municipality of its name
            session(server.localPort, list).let { s ->
                s.type("Torres del Paine"); s.ask()
                waitFor("the stand-in answered Torres del Paine") { s.ui.onlineState == OnlineState.DONE }
                if (s.ui.results.map { it.place.id } != listOf("o:R9000001", "o:R9000002")) wrong += "the park not first: ${s.rows()}"
            }
            // both services down: the towns come from the list, in the app's language, under them the line and the row
            val s = session(closedPort(), list)
            for ((query, cc) in listOf("Meran" to "IT", "Merano" to "IT", "Bozen" to "IT", "Bolzano" to "IT", "Hilden" to "DE", "Rom" to "IT", "Köln" to "DE", "Perth" to "AU")) {
                s.type(query)
                waitFor("Photon failed for $query") { s.ui.query == query && s.ui.onlineDown }
                s.ask()
                waitFor("the stand-in failed for $query") { s.ui.onlineDown }
                val first = s.ui.results.firstOrNull()?.place
                if (first?.kind != "place" || first.cc != cc) wrong += "both down, $query: ${s.rows()}"
                if (query in setOf("Hilden", "Bozen") && s.ui.results.none { it.place.id == "hbf-$query" }) wrong += "„$query Bahnhof“ gone: ${s.rows()}"
            }
            assertTrue(s.ui.onlineDown)
        } finally { scope.cancel(); main.close(); server.close() }
        assertEquals("the town first, once, before station and stop", "", wrong.joinToString("\n"))
    }
}
