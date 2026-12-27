package com.onpath.app.search

import com.onpath.app.data.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchTest {

    // Real answers in the format of our search (GeoJSON), shortened.
    private val algund = """{"type":"FeatureCollection","features":[
      {"type":"Feature","properties":{"osm_type":"R","osm_id":47284,"osm_key":"place","osm_value":"village","type":"city","name":"Algund","county":"Bozen","state":"Trentino-Südtirol","country":"Italien","postcode":"39022","countrycode":"IT","extra":{"admin_level":"8"}},"geometry":{"type":"Point","coordinates":[11.1230691,46.6825194]}},
      {"type":"Feature","properties":{"osm_type":"N","osm_id":7416709365,"osm_key":"railway","osm_value":"halt","type":"house","name":"Algund","street":"Bahnhofsplatz","district":"Dorf","city":"Algund","county":"Bozen","state":"Trentino-Südtirol","country":"Italien","postcode":"39022","countrycode":"IT"},"geometry":{"type":"Point","coordinates":[11.1318251,46.6788576]}}]}"""

    private val house = """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"osm_type":"N","osm_id":2755796708,"osm_key":"place","osm_value":"house","type":"house","housenumber":"10","street":"Laubengasse","locality":"Historischer Ortskern","city":"Meran","county":"Bozen","state":"Trentino-Südtirol","country":"Italien","postcode":"39012","countrycode":"IT"},"geometry":{"type":"Point","coordinates":[11.1643935,46.6717354]}}]}"""

    @Test fun parsesPlacesAndStations() {
        val r = SearchAnswerParser.parse(algund)
        assertEquals(2, r.size)
        assertEquals("place", r[0].kind); assertEquals("village", r[0].sub)
        assertEquals("Bozen, Trentino-Südtirol", r[0].address)
        assertEquals(46.6825194, r[0].lat, 1e-9); assertEquals(11.1230691, r[0].lon, 1e-9)
        assertEquals("train", r[1].kind)
        assertEquals("Bahnhofsplatz, 39022 Algund", r[1].address)
        assertEquals(Place.Source.ONLINE, r[1].source)
        assertEquals("o:R47284", r[0].id)
    }

    @Test fun addressWithoutNameUsesStreet() {
        val p = SearchAnswerParser.parse(house).single()
        assertEquals("Laubengasse 10", p.name)
        assertEquals("address", p.kind)
        assertEquals("39012 Meran", p.address)
    }

    @Test fun brokenJsonGivesNothing() {
        assertTrue(SearchAnswerParser.parse("<html>busy</html>").isEmpty())
        assertTrue(SearchAnswerParser.parse("""{"features":[{"geometry":null}]}""").isEmpty())
    }

    @Test fun kindMapping() {
        assertEquals("hut" to null, SearchAnswerParser.kindOf("tourism", "alpine_hut"))
        assertEquals("bivouac" to null, SearchAnswerParser.kindOf("tourism", "wilderness_hut"))
        assertEquals("bus" to null, SearchAnswerParser.kindOf("highway", "bus_stop"))
        assertEquals("street" to null, SearchAnswerParser.kindOf("highway", "residential"))
        assertEquals("place" to "town", SearchAnswerParser.kindOf("place", "town"))
        assertEquals("peak" to null, SearchAnswerParser.kindOf("natural", "peak"))
        assertEquals("lift" to null, SearchAnswerParser.kindOf("aerialway", "station"))
        assertEquals("train" to null, SearchAnswerParser.kindOf("railway", "station"))
        assertEquals("water" to null, SearchAnswerParser.kindOf("amenity", "drinking_water"))
        assertEquals("store" to "clothes", SearchAnswerParser.kindOf("shop", "clothes"))
        assertEquals("Clothes", SearchKinds.of("other", "clothes").label)
        assertEquals("Village", SearchKinds.of("place", "village").label)
        assertEquals("Dorf", com.onpath.app.poi.inGerman { SearchKinds.of("place", "village").label })
    }

    @Test fun urlAndUserAgent() {
        val u = OwnSearchProvider.urlOf("https://search.test/api/", " Meraner Hütte", 46.684213, 11.144987)
        assertEquals("https://search.test/api/?q=Meraner+H%C3%BCtte&limit=20&lang=en&lat=46.68&lon=11.13", u)
        // the names come in the app's language (captain 2026-12-09), not always German
        assertTrue(com.onpath.app.poi.inGerman { OwnSearchProvider.urlOf("https://search.test/api/", "Rom", 46.68, 11.14) }.contains("&lang=de&"))
        assertEquals("OnPath/0.6.0 (+https://onpath.earth)", com.onpath.app.net.UserAgent.of("0.6.0"))
        assertEquals("https://www.google.com/maps/search/?api=1&query=Spar%20Algund", GoogleSearchLink.url(" Spar Algund "))
    }

    /** What the first start promises („auf etwa 3 × 3 km gerundet“, Chriss 2026-12-27): OnPath's own search, the only one that gets a position, never gets the exact GPS fix. */
    @Test fun requestSendsOnlyARoughPosition() {
        val precise = Regex("""[?&](lat|lon)=(-?\d+)(?:\.(\d+))?""")
        for ((lat, lon) in listOf(46.684213 to 11.144987, -33.868820 to 151.209290, 46.675 to 11.165, 0.0 to -0.004999, 71.17 to -179.999, 89.999999 to 179.999999)) {
            val found = precise.findAll(OwnSearchProvider.urlOf("https://own/api/", "Laurinstraße 5", lat, lon)).toList()
            assertEquals(2, found.size)
            for (m in found) assertTrue("too precise: ${m.value}", m.groupValues[3].length <= 2)
            val (sLat, sLon) = found.map { it.value.substringAfter('=').toDouble() }
            assertTrue("a place on the earth: $sLat, $sLon", sLat in -90.0..90.0 && sLon in -180.0..180.0)
            // half a cell each way: about 1.7 km north–south, half the cell's width east–west (up to twice 3 km next to the pole)
            assertTrue("the sent place is near: $lat, $lon → $sLat, $sLon", Geo.distance(lat, lon, sLat, sLon) < 4_000)
        }
    }

    /**
     * All places that send the same value fill a cell of at least 3 × 3 km on every latitude, at the date line too – so places less than 3 km
     * apart send the same value unless a cell's border lies between them (Central Europe and beyond). Walked in 50 m steps.
     */
    @Test fun aSearchCellIsAtLeast3KilometresWideAndHighEverywhere() {
        fun runs(values: List<String>): List<Int> {
            val out = ArrayList<Int>(); var n = 1
            for (i in 1 until values.size) if (values[i] == values[i - 1]) n++ else { out += n; n = 1 }
            return out.drop(1) // the first one is cut by the walk's start
        }
        for (lat in listOf(0.0, 35.01, -33.87, 46.68, 48.14, 50.0, 51.17, 54.9, 60.17, 65.0, 71.17, 78.22)) for (from in listOf(6.5, -0.1, 179.8)) {
            val step = 50 / Geo.mPerDegLon(lat)
            val sent = (0..600).map { i -> (from + i * step).let { OwnSearchProvider.coarseLon(lat, if (it >= 180) it - 360 else it) } }
            val widths = runs(sent).map { it * 50 }
            assertTrue("at $lat°, from $from°: cells $widths m wide", widths.size >= 5 && widths.all { it in 2_950..3_400 })
        }
        assertEquals("180° is -180°", OwnSearchProvider.coarseLon(50.0, 180.0), OwnSearchProvider.coarseLon(50.0, -180.0))
        val heights = runs((0..1_000).map { OwnSearchProvider.coarseLat(46.0 + it * 50 / Geo.M_PER_DEG) }).map { it * 50 }
        assertTrue("cells $heights m high", heights.size >= 5 && heights.all { it in 3_250..3_400 })
        // Hilden: 2.9 km east–west, inside one cell
        val step = 360.0 / (360 * Geo.mPerDegLon(51.18 + 0.015) / 3_000).toLong(); val mid = Math.round(6.94 / step) * step; val half = 1_450 / Geo.mPerDegLon(51.17)
        assertEquals(OwnSearchProvider.coarseLon(51.17, mid - half), OwnSearchProvider.coarseLon(51.17, mid + half))
    }

    @Test fun deduplicatesOnlineAgainstOffline() {
        val offline = listOf(Place("n1", "Bahnhof Algund", "train", 46.6788, 11.1318, alt = listOf("Algund")))
        val online = SearchAnswerParser.parse(algund)
        val extra = SearchMerge.onlineExtras(offline, online)
        assertEquals(listOf("place"), extra.map { it.kind }) // the station (same name, < 100 m) is dropped
        // Same name but 2 km apart: both stay.
        val far = Place("o:x", "Algund", "place", 46.70, 11.12)
        assertTrue(SearchMerge.onlineExtras(listOf(online[0]), listOf(far)).isNotEmpty())
        // Different name, same spot: both stay.
        assertTrue(SearchMerge.onlineExtras(offline, listOf(online[1].copy(name = "Bar Stazione"))).isNotEmpty())
        // Within the online list itself
        assertEquals(1, SearchAnswerParser.dedupe(listOf(online[1], online[1].copy(id = "o:other", lat = online[1].lat + 0.0003))).size)
    }

    @Test fun addressLineNeverRepeatsName() {
        assertEquals("Bozen", SearchAnswerParser.addressLine("Meran", "place", null, null, "Meran", null, "Bozen", null, "Italien"))
        assertNull(SearchAnswerParser.addressLine("X", "other", null, null, null, null, null, null, null))
    }

    /** An administrative boundary's centroid (e.g. the province "Bozen") lies in a forest, not in the town: skipped. */
    @Test fun skipsAdministrativeBoundariesAndSigns() {
        val json = """{"features":[
          {"geometry":{"coordinates":[11.2301833,46.6559296]},"properties":{"name":"Bozen","osm_key":"boundary","osm_value":"administrative","osm_type":"R","osm_id":1}},
          {"geometry":{"coordinates":[11.3547399,46.4984781]},"properties":{"name":"Bozen","osm_key":"place","osm_value":"city","osm_type":"N","osm_id":2}},
          {"geometry":{"coordinates":[11.3199164,46.4787258]},"properties":{"name":"Bozen","osm_key":"highway","osm_value":"traffic_sign","osm_type":"N","osm_id":3}}]}"""
        val r = SearchAnswerParser.parse(json)
        org.junit.Assert.assertEquals(1, r.size)
        org.junit.Assert.assertEquals("city", r[0].sub)
        org.junit.Assert.assertEquals(46.4985, r[0].lat, 1e-3)
    }

    @Test fun onlineRankingPrefersNamedTownThenCountryThenDistance() {
        fun pl(id: String, name: String, town: String, cc: String, lat: Double, lon: Double, kind: String = "address") =
            Place(id, name, kind, lat, lon, source = Place.Source.ONLINE, cc = cc, town = town)
        val meran = pl("a", "Romstraße 3", "Meran", "IT", 46.6695, 11.152)
        val bozen = pl("b", "Romstraße 3", "Bozen", "IT", 46.4905, 11.342)
        val r = OnlineRanking.rank(listOf(meran, bozen), 46.67, 11.16, "IT", OnlineRanking.queryTowns("via Roma 3 Bozen", emptyList()))
        assertEquals("b", r.first().id)
        val de = pl("d", "Hauptstraße 10", "Peißenberg", "DE", 47.8, 11.07)
        val it = pl("i", "Hauptstraße 10", "Terlan", "IT", 46.53, 11.25)
        assertEquals("i", OnlineRanking.rank(listOf(de, it), 46.67, 11.16, "IT", emptySet()).first().id)
        // an answer by importance: the namesake nearby may be its last
        // row – 60 km away it still leads the ones 500 km away, in the provider's order and as shown (near Hilden)
        val far = (1..19).map { pl("f$it", "Schloss Burg", "Ort $it", "DE", 47.5 + it * 0.01, 11.0, "castle") }
        val near = pl("n", "Schloss Burg", "Solingen", "DE", 51.17, 7.80, "castle")
        val ranked = OnlineRanking.rank(far + near, 51.17, 6.94, "DE", emptySet(), "Schloss Burg")
        assertEquals("n", ranked.first().id)
        assertEquals("n", SearchRanking.mix(emptyList(), SearchRanking.onlineHits(ranked.take(10), SearchQuery("Schloss Burg", null, 51.17, 6.94, null))).first().place.id)
    }

    @Test fun streetPiecesAreOneResult() {
        val json = """{"features":[
          {"properties":{"osm_type":"W","osm_id":1,"osm_key":"highway","osm_value":"primary","name":"Romstraße","city":"Meran","countrycode":"IT"},"geometry":{"coordinates":[11.15,46.67]}},
          {"properties":{"osm_type":"W","osm_id":2,"osm_key":"highway","osm_value":"tertiary","name":"Romstraße","city":"Meran","countrycode":"IT"},"geometry":{"coordinates":[11.16,46.672]}}]}"""
        val r = SearchAnswerParser.parse(json)
        assertEquals(1, r.size)
        assertEquals("IT", r[0].cc); assertEquals("Meran", r[0].town)
    }
}
