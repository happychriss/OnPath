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
 * cities (owner 2026-11-27, „Berlin“ near Hilden): it asks with a weak bias (a far zoom), and Rome comes. Since 2026-12-23
 * (captain, with the world's towns in the app): a place within 30 km leads its namesakes, farther away the larger one does.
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
        // with the world's towns, on both sides of the 30 km: the list's Rome shows first, then Photon brings the German hamlet
        val packed = File("../app/src/main/assets/search/${TownList.FILE}").readBytes()
        val towns = TownList.read(packed)
        val hamlet = photon("rom-kassel-places").first { it.name == "Rom" && it.cc == "DE" && it.sub == "hamlet" }
        /** The rows for [text] searched [km] south of [at]: the map's [local] and the list, then with [online] joined. */
        fun rows(text: String, at: Place, km: Double, local: List<Place>, online: List<Place>): List<SearchHit> {
            val q = SearchQuery(text, null, at.lat - km / 111.2, at.lon, null)
            val offline = SearchRanking.goalsFirst(SearchRanking.withTowns(OfflineIndex(local.map { OfflineIndex.Entry(it) }).search(q), TownList.hits(towns.find(text, "de"), q), q.limit), text)
            return SearchRanking.goalsFirst(SearchRanking.keepShown(offline, SearchRanking.mix(offline, SearchRanking.onlineHits(online, q))), text)
        }
        fun List<SearchHit>.said() = map { "${it.place.name} ${it.place.cc} ${it.place.sub ?: it.place.kind} ${it.place.id} ${(it.distanceM / 1000).toInt()} km" }
        val roms = PhotonProvider.mergePlaces("Rom", photon("rom-kassel-places"), photon("rom-kassel"))
        for ((km, first) in listOf(29.0 to "DE", 31.0 to "IT")) {
            val l = rows("Rom", hamlet, km, emptyList(), roms)
            assertEquals("Rom $km km from the hamlet: ${l.said()}", first, l.first().place.cc)
            assertTrue("both in the first three, $km km: ${l.said()}", l.take(3).map { it.place }.let { t -> t.any { it.id == hamlet.id } && t.any { it.cc == "IT" && it.name == "Rom" } })
            assertEquals("Rome once: ${l.said()}", 1, l.count { it.place.name == "Rom" && it.place.cc == "IT" && SearchMerge.isTown(it.place) })
        }
        // „Halle“: the near one leads with and without its map; from Hilden the large one, the other still in sight
        val westf = Place("n:halle", "Halle (Westf.)", "place", 52.0606, 8.3597, sub = "town", source = Place.Source.MAP, alt = listOf("Halle"))
        val stop = Place("n:stop", "Halle", "train", 52.02, 8.36, source = Place.Source.POI)
        for (local in listOf(emptyList(), listOf(stop), listOf(westf, stop))) {
            val l = rows("Halle", westf, 5.0, local, emptyList())
            assertTrue("5 km from Halle (Westf.), map ${local.size}: ${l.said()}", SearchMerge.isTown(l.first().place) && l.first().distanceM < 10_000)
        }
        assertEquals("the map's name and position", "n:halle", rows("Halle", westf, 5.0, listOf(westf, stop), emptyList()).first().place.id)
        val far = rows("Halle", Place("h", "Hilden", "place", 51.17, 6.94), 0.0, emptyList(), emptyList())
        assertTrue("Halle (Saale) first from Hilden: ${far.said()}", far.first().place.let { com.onpath.app.data.Geo.distance(it.lat, it.lon, 51.48, 11.97) < 10_000 })
        assertTrue("Halle (Westf.) in the first three: ${far.said()}", far.take(3).any { com.onpath.app.data.Geo.distance(it.place.lat, it.place.lon, westf.lat, westf.lon) < 10_000 })

        // a damaged file never stops the search: cut in the packed file, cut in a line, a line without its fields, half a letter
        fun gz(b: ByteArray) = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
        val plain = java.util.zip.GZIPInputStream(packed.inputStream()).use { it.readBytes() }
        assertTrue(TownList.read(packed.copyOf(packed.size / 2)).isEmpty)
        assertTrue(TownList.read(gz("Rom".toByteArray())).find("Rom", "de").isEmpty())
        val line = plain.indexOfFirst { it == '\n'.code.toByte() } + 1
        for (cut in line..line + 400) TownList.read(gz(plain.copyOf(cut))).find("rom", "de")
        val bad = "Rom\nM\u00fc".toByteArray().dropLast(1).toByteArray() + "\n\tRom|\n\n".toByteArray()
        assertEquals("only whole lines count", towns.find("Rom", "de").map { it.place.id }, TownList.read(gz(bad + plain)).let { l -> l.find("mü", "de"); l.find("müx", "de"); l.find("Rom", "de") }.map { it.place.id })
    }

    @Test fun otherWorldCitiesWithAGermanNamesakeStayFirst() {
        for ((q, cc) in listOf("Paris" to "FR", "London" to "GB", "Mailand" to "IT")) {
            val top = shown(q, "${q.lowercase()}-kassel", "${q.lowercase()}-kassel-places").take(3)
            assertTrue("$q: the city ($cc) among the first three: ${top.map { "${it.name} ${it.cc}" }}", top.any { it.name == q && it.cc == cc && it.kind == "place" })
        }
    }
}
