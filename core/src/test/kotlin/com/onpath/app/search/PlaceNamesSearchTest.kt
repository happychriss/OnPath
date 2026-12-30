package com.onpath.app.search

import com.onpath.app.cells.PmTiles
import com.onpath.app.testkit.MapTile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

/**
 * The offline search names a place as the map does (owner): the local name, and small the one in the app's
 * language – and finds it by both, in the German and the English app.
 */
class PlaceNamesSearchTest {
    @get:Rule val tmp = TemporaryFolder()
    private val locale = Locale.getDefault()
    @After fun back() = Locale.setDefault(locale)

    /** Around Vrchlabí, tags as in the map cells; the last two only stand there for their names. */
    private fun mapFolder(): File {
        val t = MapTile.at(10, 50.62, 15.61, "place").apply {
            point(mapOf("class" to "town", "name" to "Vrchlabí", "name:latin" to "Vrchlabí", "name_int" to "Vrchlabí", "name:de" to "Hohenelbe", "name_de" to "Hohenelbe", "name_en" to "Vrchlabí"), 50.627, 15.609)
            point(mapOf("class" to "town", "name" to "Merano - Meran", "name:latin" to "Merano - Meran", "name_int" to "Merano", "name:de" to "Meran", "name_de" to "Meran", "name_en" to "Merano"), 50.60, 15.55)
            point(mapOf("class" to "city", "name" to "Москва", "name:latin" to "Moskva", "name:nonlatin" to "Москва", "name_int" to "Moscow", "name:de" to "Moskau", "name_de" to "Moskau", "name_en" to "Moscow"), 50.58, 15.50)
        }
        val trail = MapTile.at(14, 50.61, 15.605, "trailnames").apply {
            val (lat, lon) = 50.61 to 15.605
            line(mapOf("t" to "n", "name" to "Sentiero delle grotte", "name_de" to "Höhlenweg", "len" to 900), lat to lon, lat to lon + 0.001, lat to lon + 0.002)
        }
        return tmp.newFolder().also {
            PmTiles.write(mapOf(t.id to PmTiles.gzip(t.bytes())), File(it, OfflineIndex.BASE))
            PmTiles.write(mapOf(trail.id to PmTiles.gzip(trail.bytes())), File(it, OfflineIndex.OVERLAYS))
            File(it, OfflineIndex.POIS).writeText("""{"type":"FeatureCollection","features":[
                {"type":"Feature","geometry":{"type":"Point","coordinates":[15.61,50.62]},"properties":{"id":"n1","kind":"lift","name":"Sessellift Vellau - Seggiovia Velloi","name_de":"Sessellift Vellau"}},
                {"type":"Feature","geometry":{"type":"Point","coordinates":[15.62,50.62]},"properties":{"id":"n2","kind":"hut","name":"Rifugio Bolzano","name_de":"Schlernhaus","alt":"Schlernhaus"}}]}""")
        }
    }

    @Test fun aPlaceIsFoundByBothNamesAndAKeptOneStaysTheSamePlace() {
        val data = mapFolder(); val cache = tmp.newFolder()
        fun first(text: String) = OfflineIndex.load(data, cache).search(SearchQuery(text, null, 50.6, 15.6)).firstOrNull()?.place
        fun names(text: String) = first(text).let { it?.name to it?.second }

        Locale.setDefault(Locale.GERMANY)
        for (text in listOf("vrchlabi", "hohenelbe")) assertEquals(text, "Vrchlabí" to "Hohenelbe", names(text))
        for (text in listOf("meran", "merano")) assertEquals(text, "Meran" to null, names(text))
        for (text in listOf("moskau", "moskva", "moscow", "москва")) assertEquals(text, "Москва" to "Moskau", names(text))
        // the language changes: the names kept from before do not answer any more
        Locale.setDefault(Locale.US)
        for (text in listOf("vrchlabi", "hohenelbe")) assertEquals(text, "Vrchlabí" to null, names(text))
        for (text in listOf("meran", "merano")) assertEquals(text, "Merano" to null, names(text))
        assertEquals("Москва" to "Moscow", names("moskau"))
        // trails, huts and lifts the same
        for ((lang, second) in listOf(Locale.GERMANY to listOf("Höhlenweg", "Schlernhaus"), Locale.US to listOf(null, null))) {
            Locale.setDefault(lang)
            for (text in listOf("sentiero delle grotte", "höhlenweg")) assertEquals(text, "Sentiero delle grotte" to second[0], names(text))
            for (text in listOf("rifugio bolzano", "schlernhaus")) assertEquals(text, "Rifugio Bolzano" to second[1], names(text))
            for (text in listOf("sessellift vellau", "seggiovia velloi")) assertEquals(text, "n1", first(text)?.id)
        }
        Locale.setDefault(Locale.GERMANY)
        first("seggiovia velloi")!!.let { assertEquals("Sessellift Vellau" to listOf("Seggiovia Velloi"), it.name to it.alt) }

        // places kept or picked before the local names came first: they stay as they are, and are known as the same place
        Locale.setDefault(Locale.GERMANY)
        val now = first("vrchlabi")!!
        val fromMap = SearchLines.decode(SearchLines.encode(Place(now.id, "Hohenelbe", "place", now.lat, now.lon, sub = "town", source = Place.Source.MAP)))!!
        val online = Place("o:N1", "Hohenelbe", "place", now.lat + 0.0002, now.lon, sub = "town", source = Place.Source.ONLINE)
        for (old in listOf(fromMap, online)) {
            val kept = SavedPlaces(home = old, favourites = listOf(old))
            assertTrue(kept.isFavourite(now)); assertTrue(kept.isHome(now))
            assertEquals("Hohenelbe", kept.favourites.single().name)
            assertEquals("picked again: one row", listOf("Vrchlabí"), SearchLines.addRecent(listOf(old), now).map { it.name })
        }
        assertNull(SavedPlaces(favourites = listOf(online)).toggleFavourite(now).favourites.firstOrNull())
    }
}
