package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Test

/** "New York" searched from South Tyrol: the city comes first in the list, before the nearby shops of that name. */
class FarCitySearchTest {
    private fun shop(id: String, name: String, lat: Double, lon: Double, kind: String = "restaurant") =
        Place("o:N$id", name, kind, lat, lon, source = Place.Source.ONLINE)
    private val bistro = shop("1", "New York Bistro", 47.27, 11.39)          // Innsbruck
    private val yorker = shop("2", "New Yorker", 46.50, 11.35, "clothes")    // Bozen
    private val city = Place("o:R175905", "New York", "place", 40.71, -74.01, sub = "city", source = Place.Source.ONLINE)
    private val mills = Place("o:N3", "New York Mills", "place", 46.52, -95.37, sub = "village", source = Place.Source.ONLINE)

    @Test fun theCityIsFirstAfterRanking() {
        val answer = listOf(bistro, yorker, city)
        val ranked = OnlineRanking.rank(answer, 46.67, 11.16, "IT", emptySet(), "New York")
        assertEquals("New York", ranked.first().name)
        val q = SearchQuery("New York", null, 46.67, 11.16, null)
        val hits = SearchRanking.mix(emptyList(), SearchRanking.onlineHits(ranked, q))
        assertEquals(city, hits.first().place)

        // Owner's Pixel 2026-11-27: „Paris“ searched from Hilden showed the hairdresser „Paris“ in Düsseldorf first
        val paris = listOf(shop("4", "Paris", 51.22, 6.78, "hairdresser").copy(cc = "DE"), Place("o:R7444", "Paris", "place", 48.8535, 2.3484, sub = "city", source = Place.Source.ONLINE, cc = "FR"))
        val from = SearchQuery("Paris", null, 51.169, 6.93, null)
        val shown = SearchRanking.mix(emptyList(), SearchRanking.onlineHits(OnlineRanking.rank(paris, 51.169, 6.93, "DE", emptySet(), "Paris"), from))
        assertEquals("FR", shown.first().place.cc)
    }

    @Test fun nearbyShopStillWinsWithoutAnExactPlace() {
        val ranked = OnlineRanking.rank(listOf(mills, bistro), 46.67, 11.16, "IT", emptySet(), "New York")
        assertEquals("only an exact name gets the bonus", "New York Bistro", ranked.first().name)
    }
}
