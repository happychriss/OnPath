package com.onpath.app.search

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/**
 * Parks in the online search (captain 2026-12-11, after the live check of the TEST planner): „Yosemite“ from Germany
 * showed no park – with the position bias Photon leaves the far park out of the normal answer, and Photon has it as
 * leisure=nature_reserve. A third, small request asks for parks only ([PhotonProvider.parksUrlOf]); a park shows the whole
 * park when picked ([Place.extent]). All Photon answers here are synthetic (Photon's GeoJSON format, made-up ids).
 */
class ParkSearchTest {
    private fun feature(id: Int, name: String, key: String, value: String, lon: Double, lat: Double, cc: String = "US",
                        type: String = "other", extent: String? = null) =
        """{"type":"Feature","properties":{"osm_type":"R","osm_id":$id,"osm_key":"$key","osm_value":"$value","type":"$type",""" +
            """"name":"$name","country":"X","countrycode":"$cc"${extent?.let { ",\"extent\":$it" } ?: ""}},""" +
            """"geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""
    private fun answer(vararg f: String) = """{"type":"FeatureCollection","features":[${f.joinToString(",")}]}"""

    private val park = feature(8000001, "Yosemite National Park", "leisure", "nature_reserve", -119.55, 37.84,
        extent = "[-119.88,38.19,-119.20,37.49]")
    /** The normal answer from Köln: no park – a shop, a house, streets and creeks named Yosemite (as Photon live). */
    private val main = answer(
        feature(1, "Yosemite", "shop", "sports", 6.95, 50.94, "DE", "house"),
        feature(2, "Yosemite", "building", "house", 1.03, 51.85, "GB", "house"),
        *(3..10).map { feature(it, "Yosemite Drive", "highway", "residential", -97.0 + it, 33.0 + it, type = "street") }.toTypedArray())
    private val places = answer(feature(20, "Yosemite", "place", "hamlet", -84.3, 37.1, type = "district"),
        feature(21, "Yosemite West", "place", "hamlet", -119.6, 37.65, type = "district"))
    private val cologne = 50.94 to 6.96

    @Test fun aNatureReserveIsAParkWithItsArea() {
        val p = PhotonParser.parse(answer(park)).single()
        assertEquals("park", p.kind)
        assertEquals(listOf(-119.88, 37.49, -119.20, 38.19), p.extent)
        // only a park carries its area: a street's extent is no place to show
        assertNull(PhotonParser.parse(answer(feature(5, "X", "highway", "residential", 7.0, 51.0, extent = "[6.9,51.1,7.1,50.9]"))).single().extent)
    }

    @Test fun theParksRequestAsksOnlyForParksOnTheSameGrid() {
        val (mainUrl, _, parksUrl) = PhotonProvider.requests("Yosemite", 50.9417, 6.9583)
        for (t in PhotonProvider.PARK_TAGS) assertTrue(parksUrl, parksUrl.contains("&osm_tag=$t"))
        assertTrue(parksUrl, parksUrl.contains("limit=${PhotonProvider.PARKS_LIMIT}") && parksUrl.contains("zoom=${PhotonProvider.PLACES_ZOOM}"))
        // the same rounded position as the normal request (~3 km grid)
        val pos = Regex("lat=[^&]+&lon=[^&]+")
        assertEquals(pos.find(mainUrl)!!.value, pos.find(parksUrl)!!.value)
    }

    /** What the page and the app show: merged, ranked, the first ten, scored as rows (SearchState.onlineAnswer / onlineDone). */
    private fun shown(parks: String?, ref: Pair<Double, Double> = cologne): List<Place> {
        val merged = PhotonProvider.mergeParks("Yosemite", PhotonProvider.mergePlaces("Yosemite", PhotonParser.parse(places), PhotonParser.parse(main)),
            parks?.let { PhotonParser.parse(it) } ?: emptyList())
        val ranked = OnlineRanking.rank(merged, ref.first, ref.second, "DE", emptySet(), "Yosemite").take(10)
        val q = SearchQuery("Yosemite", refLat = ref.first, refLon = ref.second)
        return SearchRanking.onlineHits(ranked, q).sortedByDescending { it.score }.map { it.place }
    }

    @Test fun yosemiteFromGermanyShowsThePark() {
        assertTrue("set-up: without the parks answer no park (the TEST planner 2026-12-11)", shown(null).none { it.kind == "park" })
        val rows = shown(answer(park))
        assertTrue(rows.map { it.name }.toString(), rows.any { it.name == "Yosemite National Park" && it.kind == "park" })
    }

    @Test fun aNearerPlaceOfTheSameNameStaysAboveThePark() {
        // standing near the hamlet Yosemite (Kentucky): the hamlet first – the park (no extra weight) never above it
        val rows = shown(answer(park), 37.1 to -84.3)
        val hamlet = rows.indexOfFirst { it.name == "Yosemite" && it.kind == "place" }
        val p = rows.indexOfFirst { it.kind == "park" }
        assertEquals(rows.map { it.name }.toString(), 0, hamlet)
        assertTrue(rows.map { it.name }.toString(), p == -1 || p > hamlet)
    }

    @Test fun aParkComesOnceAndAtMostThree() {
        val again = PhotonParser.parse(answer(park)).single()
        val merged = PhotonProvider.mergeParks("Yosemite", listOf(again) + PhotonParser.parse(main), PhotonParser.parse(answer(park)))
        assertEquals(1, merged.count { it.kind == "park" })
        val many = (1..5).map { feature(8100000 + it, "Yosemite Park $it", "boundary", "national_park", 10.0 + it, 47.0) }
        val five = PhotonProvider.mergeParks("Yosemite", PhotonParser.parse(main), PhotonParser.parse(answer(*many.toTypedArray())))
        assertEquals(PhotonProvider.PARKS_LIMIT, five.count { it.kind == "park" })
    }

    @Test fun aFailingParksRequestCostsNothing() {
        // a local Photon: the normal and the places request answer, the parks request fails (HTTP 500)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/") { ex ->
            val q = ex.requestURI.rawQuery ?: ""
            val (code, body) = when {
                q.contains("osm_tag=") -> 500 to "busy"
                q.contains("layer=") -> 200 to places
                else -> 200 to main
            }
            val b = body.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        server.start()
        try {
            val provider = PhotonProvider("OnPath-test", "http://127.0.0.1:${server.address.port}/api/")
            val got = provider.search("Yosemite", cologne.first, cologne.second)
            val without = PhotonProvider.mergePlaces("Yosemite", PhotonParser.parse(places), PhotonParser.parse(main))
            assertEquals(without.map { it.id }, got.map { it.id })
            assertNotNull(got.firstOrNull())
        } finally { server.stop(0) }
    }

    @Test fun aParkNotNamedLikeTheQueryStaysOut() {
        // Photon's park answer is fuzzy (live 2026-12-11: „Algund“ gave „Alaungdaw Kathapa National Park“, Myanmar)
        val far = PhotonParser.parse(answer(feature(8200001, "Alaungdaw Kathapa National Park", "boundary", "national_park", 94.4, 22.3, "MM")))
        assertTrue(PhotonProvider.mergeParks("Algund", emptyList(), far).isEmpty())
        // the query's words inside the name are enough („Torres del Paine“ → „Parque Nacional Torres del Paine“)
        val torres = PhotonParser.parse(answer(feature(8200002, "Parque Nacional Torres del Paine", "boundary", "national_park", -73.0, -50.95, "CL")))
        assertEquals(1, PhotonProvider.mergeParks("Torres del Paine", emptyList(), torres).size)
    }
}
