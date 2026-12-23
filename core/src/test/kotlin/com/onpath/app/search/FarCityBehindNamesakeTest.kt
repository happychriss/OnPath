package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Field bug (Chriss 2026-12-06 16:25): „die suche nach rom bringt den ort rom in deutschland, danach nicht mehr das rom in
 * italien“. Photon's answers recorded 2026-12-06 from a rough position in the middle of Germany (Kassel, 51.30 / 9.51):
 * with the places request biased like the normal one (zoom 12), the five place rows are all German („Rom“ hamlet, Romrod,
 * Rommerode …) – Rome itself is not in either answer, so no ranking can bring it back. The places request is there for far
 * cities (owner 2026-11-27, „Berlin“ near Hilden): it asks with a weak bias (a far zoom), and Rome comes – with the nearby
 * German Rom still first.
 */
class FarCityBehindNamesakeTest {
    private fun photon(name: String) = PhotonParser.parse(File("src/test/resources/photon/$name.json").readText())
    private val kassel = 51.30 to 9.51

    /** The list the user sees from Photon's two answers: merged, ranked (Germany first), mixed like the offline hits. */
    private fun shown(query: String, main: String, places: String): List<Place> {
        val merged = PhotonProvider.mergePlaces(query, photon(places), photon(main))
        val ranked = OnlineRanking.rank(merged, kassel.first, kassel.second, "DE", OnlineRanking.queryTowns(query, emptyList()), query)
        val q = SearchQuery(query, null, kassel.first, kassel.second, null)
        return SearchRanking.mix(emptyList(), SearchRanking.onlineHits(ranked.take(10), q)).map { it.place }
    }

    @Test fun thePlacesRequestAsksWithAWeakBias() {
        val u = PhotonProvider.placesUrlOf(PhotonProvider.BASE_URL, "Rom", kassel.first, kassel.second, PhotonProvider.PLACES_LIMIT)
        val zoom = Regex("[?&]zoom=(\\d+)").find(u)?.groupValues?.get(1)?.toInt()
        assertTrue("the places request may not centre on the town nearby, it is for far cities ($u)", zoom != null && zoom <= 5)
        // the normal request keeps its bias: nearby first
        assertTrue(PhotonProvider.urlOf(PhotonProvider.BASE_URL, "Rom", kassel.first, kassel.second, 10).contains("zoom=12"))
    }

    @Test fun romFromGermanyShowsTheNearbyRomAndRome() {
        // the old places answer (zoom 12): Rome is in neither answer – the cause, not the ranking
        val before = photon("rom-kassel-places-before") + photon("rom-kassel")
        assertFalse("recorded: no Italian Rom with the strong bias", before.any { it.cc == "IT" })
        val top = shown("Rom", "rom-kassel", "rom-kassel-places").take(3)
        assertEquals("the nearby German Rom first", "DE", top.first().cc)
        assertTrue("Rome (Italy) among the first three: ${top.map { "${it.name} ${it.cc}" }}", top.any { it.name == "Rom" && it.cc == "IT" && it.kind == "place" })
        // with the world's towns (TownList) Rome is there before any answer; the nearby Rom joins and stays in sight
        val q = SearchQuery("Rom", null, kassel.first, kassel.second, null)
        val towns = TownList.read(File("../app/src/main/assets/search/${TownList.FILE}").readBytes())
        val offline = SearchRanking.withTowns(emptyList(), TownList.hits(towns.find("Rom", "de"), q), q.limit)
        assertEquals("Rom IT", offline.first().place.let { "${it.name} ${it.cc}" })
        val online = SearchRanking.onlineHits(PhotonProvider.mergePlaces("Rom", photon("rom-kassel-places"), photon("rom-kassel")), q)
        val both = SearchRanking.keepShown(offline, SearchRanking.mix(offline, online), "Rom").map { it.place }
        assertTrue("the nearby Rom in sight: ${both.map { "${it.name} ${it.cc} ${it.id}" }}", both.take(6).any { it.name == "Rom" && it.cc == "DE" })
        assertEquals("Rome once", 1, both.count { it.name == "Rom" && it.cc == "IT" && SearchMerge.isTown(it) })
    }

    @Test fun otherWorldCitiesWithAGermanNamesakeStayFirst() {
        for ((q, cc) in listOf("Paris" to "FR", "London" to "GB", "Mailand" to "IT")) {
            val top = shown(q, "${q.lowercase()}-kassel", "${q.lowercase()}-kassel-places").take(3)
            assertTrue("$q: the city ($cc) among the first three: ${top.map { "${it.name} ${it.cc}" }}", top.any { it.name == q && it.cc == cc && it.kind == "place" })
        }
    }
}
