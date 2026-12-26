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
 * The offline search names a place as the map does (owner 2026-12-26): the local name, and small the one in the app's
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
        return tmp.newFolder().also { PmTiles.write(mapOf(t.id to PmTiles.gzip(t.bytes())), File(it, OfflineIndex.BASE)) }
    }

    @Test fun aPlaceIsFoundByItsLocalNameAndTheOneInTheAppsLanguage() {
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
    }

    /** Places kept or picked before the local names came first: they stay as they are, and are known as the same place. */
    @Test fun aPlaceKeptUnderItsGermanNameStaysTheSamePlace() {
        Locale.setDefault(Locale.GERMANY)
        val now = OfflineIndex.load(mapFolder(), tmp.newFolder()).entries.map { it.place }.first { it.name == "Vrchlabí" }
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
