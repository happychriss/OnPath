package com.onpath.app.search

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** OnPath's own search ([OwnSearchProvider]) against a local server: what goes out, what its answers become, and how it fails. */
class OwnSearchTest {
    private fun place(name: String, lat: Double) = """{"type":"Feature","geometry":{"type":"Point","coordinates":[11.16,$lat]},
        "properties":{"exact":true,"osm_key":"amenity","osm_value":"restaurant","name":"$name","city":"Meran","countrycode":"IT"}}"""

    @Test fun oneRequestWithTheRoughPositionAndTheAnswerInItsOrder() {
        val asked = CopyOnWriteArrayList<String>()
        var answer = 200 to """{"type":"FeatureCollection","features":[${place("Rose", 46.9)},${place("Rosen", 46.68)}]}"""
        var slowMs = 0L
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = pool
        server.createContext("/") { ex ->
            asked += ex.requestURI.toString()
            Thread.sleep(slowMs)
            val (code, body) = answer
            val b = body.toByteArray()
            try { ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) } } catch (_: IOException) { /* expected: the phone gave up waiting */ }
        }
        server.start()
        try {
            val own = OwnSearchProvider("OnPath-test", "http://127.0.0.1:${server.address.port}/own/", 400)

            // two rows it calls exact: a postcode it does not send is no missing word, its order stays, the nearer row does not pass
            val two = own.search("Rose 39012 Meran", 46.684213, 11.144987)
            assertEquals("one request", 1, asked.size)
            assertTrue("only the rough position goes out: $asked", asked[0].contains("lat=${OwnSearchProvider.coarseLat(46.684213)}&lon=${OwnSearchProvider.coarseLon(46.684213, 11.144987)}"))
            val ranked = OnlineRanking.rank(two, 46.68, 11.14, "IT", setOf("meran"), "Rose 39012 Meran")
            val hits = SearchRanking.onlineHits(ranked, SearchQuery("Rose 39012 Meran", null, 46.68, 11.14, null)).sortedWith(SearchRanking.ORDER)
            assertEquals(listOf("Rose", "Rosen"), hits.map { it.place.name })
            assertTrue(hits.none { it.part })

            // recorded from the service (2026-12-26, asked from Hilden)
            answer = 200 to """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[6.93646,51.16914]},"properties":{"osm_key":"place","osm_value":"house","type":"house","exact":true,"street":"Mittelstraße","housenumber":"40","city":"Hilden"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[6.93204,51.16826]},"properties":{"osm_key":"amenity","osm_value":"restaurant","type":"other","exact":true,"name":"Restaurant Olive","city":"Hilden"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[11.16463,46.67135]},"properties":{"osm_key":"place","osm_value":"town","type":"city","exact":false,"name":"Meran","countrycode":"IT","country":"Italien"}}]}"""
            assertEquals(listOf("Mittelstraße 40, address, Hilden", "Restaurant Olive, restaurant, Hilden", "Meran, place, Italien"),
                own.search("Mittelstraße 40 Hilden", 51.17, 6.93).map { "${it.name}, ${it.kind}, ${it.address}" })

            // recorded with what the service covers (version a307497c, 2026-12-26, from Meran): the coverage changes nothing here
            answer = 200 to """{"type":"FeatureCollection","coverage":[{"kinds":["place","peak","address","poi"],"boxes":[[-32,34,-10,67.5],[-10,35.97,-1,72],[-1,37.6,11.6,72],[11.6,34,35,72],[35,37,40,72]]}],"features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[11.16463,46.67135]},"properties":{"osm_key":"place","osm_value":"town","type":"city","exact":true,"name":"Meran","countrycode":"IT","country":"Italien"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[11.1492,46.6732]},"properties":{"osm_key":"railway","osm_value":"station","type":"other","exact":true,"name":"Merano - Meran","city":"Meran - Merano","district":"Merano - Meran"}}]}"""
            assertEquals(listOf("Meran, place", "Merano - Meran, train"), own.search("Meran", 46.68, 11.13).map { "${it.name}, ${it.kind}" })

            // a town's two names in one: one row with the town list's
            val bozen = SearchAnswerParser.parse("""{"features":[{"geometry":{"coordinates":[11.35474,46.49848]},"properties":{"osm_key":"place","osm_value":"city","type":"city","exact":true,"name":"Bozen / Bolzano","countrycode":"IT"}}]}""").single()
            assertEquals("Bozen / Bolzano", bozen.name)
            assertTrue(SearchMerge.sameTown(bozen, Place("x", "Bozen", "place", 46.49067, 11.33982, sub = "town")))

            fun failed() = try { own.search("Rose Meran", 46.68, 11.14); false } catch (_: IOException) { true }
            slowMs = 1_500
            assertTrue("no answer in time", failed())
            slowMs = 0; answer = 503 to "busy"
            assertTrue("down", failed())
        } finally { server.stop(0); pool.shutdownNow() }
    }
}
