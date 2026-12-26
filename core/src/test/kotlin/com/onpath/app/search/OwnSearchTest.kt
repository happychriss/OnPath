package com.onpath.app.search

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * OnPath's own search before Photon (owner 2026-12-25, „OnPath Test“ only) against a local server that plays both: with a
 * full match Photon is not asked; nothing, only a part of the words, an error or no answer in time asks Photon by itself.
 */
class OwnSearchTest {
    /** [exact]: what the own search says of its row; null = Photon's row, with its OSM number. */
    private fun place(id: Int, name: String, city: String, lat: Double, exact: Boolean? = null) = """{"type":"Feature","geometry":{"type":"Point","coordinates":[11.16,$lat]},
        "properties":{${if (exact == null) "\"osm_type\":\"N\",\"osm_id\":$id" else "\"exact\":$exact"},"osm_key":"amenity","osm_value":"restaurant","name":"$name","city":"$city","countrycode":"IT"}}"""
    private fun answer(vararg f: String, covers: String = coverage()) = """{"type":"FeatureCollection","features":[${f.joinToString(",")}],"coverage":$covers}"""
    /** What the service says it knows: the Alps and Germany with all kinds, [more] regions. */
    private fun coverage(vararg more: String) = (listOf("""{"kinds":["place","peak","address","poi"],"boxes":[[5,43,17,52],[-10,50,2,59]]}""") + more).joinToString(",", "[", "]")

    @Test fun theOwnSearchFirstAndPhotonByItselfWhenItHasNoFullMatch() {
        val asked = CopyOnWriteArrayList<String>()
        var own: () -> Pair<Int, String> = { 200 to answer() }
        var photon = 200 to answer(place(2, "Gasthof Rose", "Meran", 46.68))
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = pool
        server.createContext("/") { ex ->
            asked += ex.requestURI.toString()
            val (code, body) = if (ex.requestURI.path == "/own/") own() else photon
            val b = body.toByteArray()
            try { ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) } } catch (_: IOException) { /* expected: the phone gave up waiting */ }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            var near = listOf(46.68 to 11.14)
            val both = OwnSearchFirst(OwnSearchProvider("OnPath-test", "$base/own/", 400), PhotonProvider("OnPath-test", "$base/api/")) { near }
            fun ask(): List<String?> { asked.clear(); return both.search("Rose Meran", 46.684213, 11.144987).map { it.name } }
            fun photonAsked() = asked.any { it.startsWith("/api/") }

            own = { 200 to answer(place(1, "Rose", "Meran", 46.67, true)) }
            assertEquals(listOf("Rose"), ask())
            assertFalse("a full match: Photon is not asked", photonAsked())
            assertEquals("one request", 1, asked.size)
            assertTrue("only the rough position goes out: $asked", asked[0].contains("lat=${OwnSearchProvider.coarse(46.684213)}&lon=${OwnSearchProvider.coarse(11.144987)}"))

            // where the service does not say that it knows the place Photon is asked as well (owner on Sal, Cape Verde), also with a full match
            asked.clear()
            assertEquals(listOf("Gasthof Rose", "Rose"), both.search("Rose Meran", 16.73, -22.94).map { it.name })
            assertTrue(photonAsked() && asked.any { it.startsWith("/own/") })
            // Photon gets the text and the language, nothing of where the user is (Chriss 2026-12-26)
            for (r in asked.filter { it.startsWith("/api/") })
                assertEquals(r, emptySet<String>(), Regex("[?&]([^=&]+)=").findAll(r).map { it.groupValues[1] }.toSet() - setOf("q", "limit", "lang", "layer", "osm_tag"))
            // the user is there, the search is centred on a town the service knows and the text names
            near = listOf(16.73 to -22.94, 46.68 to 11.14)
            assertEquals(listOf("Gasthof Rose", "Rose"), ask())
            assertTrue("where the user is goes to nobody: $asked", asked.none { "16.7" in it || "22.9" in it })
            near = listOf(46.68 to 11.14)

            // a place in Colorado: the own search alone as soon as its answer names Colorado, for the kinds it names – without a new app
            val town = """{"type":"Feature","geometry":{"type":"Point","coordinates":[-105.52,40.38]},"properties":{"exact":true,"osm_key":"place","osm_value":"town","type":"city","name":"Estes Park","countrycode":"US"}}"""
            val cafe = """{"type":"Feature","geometry":{"type":"Point","coordinates":[-105.52,40.38]},"properties":{"exact":true,"osm_key":"amenity","osm_value":"cafe","name":"Estes Park Cafe","city":"Estes Park"}}"""
            near = listOf(40.0 to -105.3)
            fun alone(query: String, row: String, covers: String): Boolean {
                asked.clear(); own = { 200 to answer(row, covers = covers) }
                assertTrue("the own row is there", both.search(query, 40.0, -105.3).any { it.name.orEmpty().startsWith("Estes Park") })
                return !photonAsked()
            }
            val colorado = coverage("""{"kinds":["place","peak"],"boxes":[[-109.05,37,-102.05,41]]}""")
            assertFalse("not named yet", alone("Estes Park", town, coverage()))
            assertTrue("named", alone("Estes Park", town, colorado))
            assertFalse("a café: Colorado is named without them", alone("Estes Park Cafe", cafe, colorado))
            for (bad in listOf("[]", "null", "7", """[{"kinds":["place"]}]""", """[{"kinds":["place"],"boxes":[[1,2]]}]"""))
                assertFalse("nothing readable said: $bad", alone("Estes Park", town, bad))
            near = listOf(46.68 to 11.14)

            own = { 200 to answer() }
            assertEquals("nothing found", listOf("Gasthof Rose"), ask())
            own = { 200 to answer(place(3, "Rosengarten", "Bozen", 46.5, false), place(2, "Gasthof Rose", "Bozen", 46.68, false)) }
            assertEquals("only a part fits: both, the same place once", listOf("Gasthof Rose", "Rosengarten"), ask())
            own = { 503 to "busy" }
            assertEquals("down", listOf("Gasthof Rose"), ask())
            own = { Thread.sleep(1_500); 200 to answer(place(1, "Rose", "Meran", 46.67, true)) }
            assertEquals("too slow", listOf("Gasthof Rose"), ask())

            // two rows it calls exact: a postcode it does not send is no missing word, its order stays, the nearer row does not pass
            own = { 200 to answer(place(5, "Rose", "Meran", 46.9, true), place(6, "Rosen", "Meran", 46.68, true)) }
            val two = both.search("Rose 39012 Meran", 46.684213, 11.144987)
            val ranked = OnlineRanking.rank(two, 46.68, 11.14, "IT", setOf("meran"), "Rose 39012 Meran")
            val hits = SearchRanking.onlineHits(ranked, SearchQuery("Rose 39012 Meran", null, 46.68, 11.14, null)).sortedWith(SearchRanking.ORDER)
            assertEquals(listOf("Rose", "Rosen"), hits.map { it.place.name })
            assertTrue(hits.none { it.part })

            // two of its rows became one, and one it never sent: the rows left keep their place in its order, none comes back or is lost
            val (a, b, c) = listOf("a" to 46.1, "b" to 46.2, "c" to 46.3).map { (n, lat) -> Place(n, n, "cafe", lat, 11.0, exact = true) }
            val photons = Place("p", "p", "cafe", 46.4, 11.0)
            assertEquals(listOf("a", "p", "c"), OnlineRanking.ownOrder(listOf(c, photons, a), listOf(a, b, c)).map { it.id })
            assertEquals(listOf("a", "p", "b", "c"), OnlineRanking.ownOrder(listOf(c, photons, b, a), listOf(a, b)).map { it.id })

            // recorded from the service (2026-12-26, asked from Hilden)
            own = { 200 to """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[6.93646,51.16914]},"properties":{"osm_key":"place","osm_value":"house","type":"house","exact":true,"street":"Mittelstraße","housenumber":"40","city":"Hilden"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[6.93204,51.16826]},"properties":{"osm_key":"amenity","osm_value":"restaurant","type":"other","exact":true,"name":"Restaurant Olive","city":"Hilden"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[11.16463,46.67135]},"properties":{"osm_key":"place","osm_value":"town","type":"city","exact":false,"name":"Meran","countrycode":"IT","country":"Italien"}}],"coverage":${coverage()}}""" }
            assertEquals(listOf("Mittelstraße 40, address, Hilden", "Restaurant Olive, restaurant, Hilden", "Meran, place, Italien"),
                both.search("Mittelstraße 40 Hilden", 51.17, 6.93).map { "${it.name}, ${it.kind}, ${it.address}" })

            // recorded with what the service covers (version a307497c, 2026-12-26, from Meran): Meran alone, without Photon
            near = listOf(46.68 to 11.13)
            asked.clear()
            own = { 200 to """{"type":"FeatureCollection","coverage":[{"kinds":["place","peak","address","poi"],"boxes":[[-32,34,-10,67.5],[-10,35.97,-1,72],[-1,37.6,11.6,72],[11.6,34,35,72],[35,37,40,72]]}],"features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[11.16463,46.67135]},"properties":{"osm_key":"place","osm_value":"town","type":"city","exact":true,"name":"Meran","countrycode":"IT","country":"Italien"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[11.1492,46.6732]},"properties":{"osm_key":"railway","osm_value":"station","type":"other","exact":true,"name":"Merano - Meran","city":"Meran - Merano","district":"Merano - Meran"}}]}""" }
            assertEquals(listOf("Meran, place", "Merano - Meran, train"), both.search("Meran", 46.68, 11.13).map { "${it.name}, ${it.kind}" })
            assertFalse("Photon is not asked", photonAsked())
            near = listOf(46.68 to 11.14)

            // a town's two names in one: one row with the town list's
            val bozen = PhotonParser.parse("""{"features":[{"geometry":{"coordinates":[11.35474,46.49848]},"properties":{"osm_key":"place","osm_value":"city","type":"city","exact":true,"name":"Bozen / Bolzano","countrycode":"IT"}}]}""").single()
            assertEquals("Bozen / Bolzano", bozen.name)
            assertTrue(SearchMerge.sameTown(bozen, Place("x", "Bozen", "place", 46.49067, 11.33982, sub = "town")))

            photon = 503 to "busy"
            own = { 200 to answer(place(3, "Rosengarten", "Bozen", 46.5, false)) }
            assertEquals("Photon down: the own rows stay", listOf("Rosengarten"), ask())
            own = { 503 to "busy" }
            assertTrue("both down: the search failed, as today", try { ask(); false } catch (_: IOException) { true })
        } finally { server.stop(0); pool.shutdownNow() }
    }
}
