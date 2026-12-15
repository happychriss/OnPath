package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nominatim, the stand-in when Photon does not answer (Chriss 2026-12-09, „Perth“): the usage policy (one request a
 * second, answers kept, the position only on the ~3 km grid) and its answer read like Photon's.
 */
class NominatimRulesTest {
    // recorded 2026-12-09 (format=jsonv2&addressdetails=1&accept-language=de, q=Perth), shortened
    private val perth = """[{"place_id":434248162,"osm_type":"node","osm_id":29277817,"lat":"-31.9558967","lon":"115.8605784",
        "category":"place","type":"city","addresstype":"city","name":"Perth",
        "address":{"city":"Perth","state":"Westaustralien","postcode":"6000","country":"Australien","country_code":"au"}},
        {"place_id":274913187,"osm_type":"node","osm_id":21262494,"lat":"56.3958757","lon":"-3.4303103",
        "category":"place","type":"city","addresstype":"city","name":"Perth",
        "address":{"city":"Perth","county":"Perth and Kinross","state":"Schottland","country":"Vereinigtes Königreich","country_code":"gb"}},
        {"osm_type":"relation","osm_id":1,"lat":"50","lon":"7","category":"boundary","type":"administrative","name":"Kreis"},
        {"osm_type":"way","osm_id":77,"lat":"51.1655","lon":"6.9395","category":"highway","type":"residential","addresstype":"road",
        "name":"Mittelstraße","address":{"road":"Mittelstraße","town":"Hilden","postcode":"40721","country":"Deutschland","country_code":"de"}}]"""

    @Test fun answerReadsLikePhoton() {
        val p = NominatimParser.parse(perth)
        assertEquals(listOf("Perth", "Perth", "Mittelstraße"), p.map { it.name })
        assertEquals("o:N29277817", p[0].id) // Photon's id form: one row when both services know the place
        assertEquals("place", p[0].kind); assertEquals("city", p[0].sub)
        assertEquals("AU", p[0].cc); assertEquals(-31.9558967, p[0].lat, 1e-9)
        assertEquals("Perth and Kinross, Schottland", p[1].address)
        assertEquals("street", p[2].kind); assertEquals("Hilden", p[2].town)
        assertTrue(p.all { it.source == Place.Source.ONLINE })
    }

    @Test fun brokenAnswerIsNoPlaces() {
        assertTrue(NominatimParser.parse("<html>busy</html>").isEmpty())
        assertTrue(NominatimParser.parse("{\"error\":\"x\"}").isEmpty())
    }

    @Test fun positionGoesOutOnlyOnTheGrid() {
        val u = NominatimProvider.urlOf(NominatimProvider.BASE_URL, " Perth ", 51.16834, 6.93777)
        assertTrue(u, u.startsWith("https://nominatim.openstreetmap.org/search?q=Perth&format=jsonv2&addressdetails=1"))
        // centre 51.18 / 6.93 (the 0.03° grid), half a degree either way; never the exact fix
        assertTrue(u, u.endsWith("&viewbox=6.43,51.68,7.43,50.68"))
        assertFalse(u, u.contains("51.168") || u.contains("6.937"))
        assertFalse(u, u.contains("bounded"))
    }

    @Test fun namesInTheAppsLanguage() {
        assertTrue(NominatimProvider.urlOf("b", "Rom", 51.0, 7.0, 10, "en").contains("&accept-language=en&"))
        assertTrue(NominatimProvider.urlOf("b", "Rom", 51.0, 7.0, 10, "de").contains("&accept-language=de&"))
    }

    @Test fun oneRequestASecond() {
        var t = 10_000L
        val g = NominatimGate { t }
        assertEquals(0, g.reserve())
        assertEquals(1000, g.reserve())       // a second one at once waits a second
        assertEquals(2000, g.reserve())       // and a third two
        t += 5_000
        assertEquals(0, g.reserve())          // after a quiet while: at once again
        t += 300
        assertEquals(700, g.reserve())
    }

    @Test fun answersAreKeptAWhile() {
        var t = 0L
        val g = NominatimGate { t }
        g.remember("u", "[]")
        t += NominatimGate.KEEP_MS - 1
        assertEquals("[]", g.cached("u"))
        t += 2
        assertNull(g.cached("u"))
        repeat(NominatimGate.KEEP_MAX + 5) { g.remember("k$it", "$it") }
        assertNull(g.cached("k0"))            // the oldest go first
        assertEquals("${NominatimGate.KEEP_MAX + 4}", g.cached("k${NominatimGate.KEEP_MAX + 4}"))
    }

    @Test fun aKeptAnswerAsksNothingAndAFreshOneWaitsItsTurn() {
        var t = 0L
        val g = NominatimGate { t }
        val slept = ArrayList<Long>()
        val p = NominatimProvider("ua", "http://127.0.0.1:9/none", 200, g) { slept += it; t += it }
        val u = NominatimProvider.urlOf("http://127.0.0.1:9/none", "Perth", 51.17, 6.94, 20)
        g.remember(u, perth)
        assertEquals(3, p.search("Perth", 51.17, 6.94, 20).size)
        assertTrue("no wait for a kept answer", slept.isEmpty())
        g.reserve() // someone asked just now
        runCatching { p.search("Hilden", 51.17, 6.94, 20) } // nothing listens: fails, but only after its turn
        assertEquals(listOf(1000L), slept)
        // what really goes out (Http port, JVM driver) against a local server: our User-Agent, Accept, method, body; a non-200 is an IOException
        val seen = java.util.Collections.synchronizedList(ArrayList<String>())
        var status = 200
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            seen += "${ex.requestMethod}|${ex.requestHeaders.getFirst("User-Agent")}|${ex.requestHeaders.getFirst("Accept")}|${ex.requestBody.readBytes().toString(Charsets.UTF_8)}"
            val b = perth.toByteArray(); ex.sendResponseHeaders(status, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}/search"
            val ua = com.onpath.app.net.UserAgent.of("0.6.0")
            assertEquals(3, NominatimProvider(ua, base, 3000, NominatimGate { t }) { }.search("Perth", 51.17, 6.94, 20).size)
            assertEquals(listOf("GET|$ua|application/json|"), seen.toList())
            seen.clear()
            val post = com.onpath.app.net.Http.request(com.onpath.app.net.HttpRequest("http://127.0.0.1:${server.address.port}/x", "POST",
                mapOf("User-Agent" to ua, "Accept" to "text/plain"), "hello".toByteArray(), 3000))
            assertEquals(listOf("POST|$ua|text/plain|hello"), seen.toList())
            assertEquals(200, post.code)
            status = 503
            val failed = try { NominatimProvider(ua, base, 3000, NominatimGate { t }) { }.search("Hilden", 51.17, 6.94, 20); null } catch (e: java.io.IOException) { e }
            assertEquals("HTTP 503", failed?.message)
        } finally {
            server.stop(0)
        }
    }
}
