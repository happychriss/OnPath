package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Field bug (Chriss 2026-12-06 16:25): „die suche nach rom bringt den ort rom in deutschland, danach nicht mehr das rom in
 * italien“. Since 2026-12-23 (captain, with the world's towns in the app): a place within 30 km leads its namesakes, farther
 * away the larger one does.
 */
class FarCityBehindNamesakeTest {
    @Test fun theNearNamesakeLeadsWithin30KmElseTheLargeTown() {
        // on both sides of the 30 km: the list's Rome shows first, then the online search brings the German hamlet
        val packed = File("../app/src/main/assets/search/${TownList.FILE}").readBytes()
        val towns = TownList.read(packed)
        val hamlet = Place("o:hamlet", "Rom", "place", 50.98, 7.65, sub = "hamlet", source = Place.Source.ONLINE, cc = "DE")
        val rome = Place("o:rome", "Rom", "place", 41.8933, 12.4829, sub = "city", source = Place.Source.ONLINE, cc = "IT")
        /** The rows for [text] searched [km] south of [at]: the map's [local] and the list, then with [online] joined. */
        fun rows(text: String, at: Place, km: Double, local: List<Place>, online: List<Place>): List<SearchHit> {
            val q = SearchQuery(text, null, at.lat - km / 111.2, at.lon, null)
            val offline = SearchRanking.goalsFirst(SearchRanking.withTowns(OfflineIndex(local.map { OfflineIndex.Entry(it) }).search(q), TownList.hits(towns.find(text, "de"), q), q.limit), text)
            return SearchRanking.goalsFirst(SearchRanking.keepShown(offline, SearchRanking.mix(offline, SearchRanking.onlineHits(online, q))), text)
        }
        fun List<SearchHit>.said() = map { "${it.place.name} ${it.place.cc} ${it.place.sub ?: it.place.kind} ${it.place.id} ${(it.distanceM / 1000).toInt()} km" }
        val roms = listOf(hamlet, rome)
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

        // „ola“ on Sal (Chriss 2026-12-30): the bar next door before the small Olas on other continents, whether they come from the list or online
        val sal = Place("sal", "Santa Maria", "place", 16.601, -22.905)
        val bar = Place("n:bar", "Óla Brazil", "bar", 16.6073, -22.905, source = Place.Source.POI)
        val olas = listOf(Place("o:pa", "Olá", "place", 8.41, -80.65, sub = "town", source = Place.Source.ONLINE, cc = "PA"),
            Place("o:us", "Ola", "place", 35.03, -93.22, sub = "village", source = Place.Source.ONLINE, cc = "US"))
        val ola = rows("ola", sal, 0.0, listOf(bar), olas)
        assertEquals("the bar 700 m away first: ${ola.said()}", listOf("n:bar", "RU", "PA", "US"), ola.take(4).map { it.place.cc ?: it.place.id })
        // the bar only from online: it comes later and stays below the rows on screen
        val late = rows("ola", sal, 0.0, emptyList(), olas + bar.copy(id = "o:bar", source = Place.Source.ONLINE))
        assertTrue("a late row lifts nothing: ${late.said()}", late.first().place.cc == "RU" && late.any { it.place.id == "o:bar" })
        // as small, but a goal: the town before the restaurant next door that has its name; so is a larger one from another continent
        val hilden = Place("h", "Hilden", "place", 51.17, 6.94)
        for ((text, at, kind) in listOf(Triple("Zermatt", hilden, "restaurant"), Triple("Meran", hilden, "restaurant"), Triple("Meran", sal, "cafe"))) {
            val l = rows(text, at, 0.0, listOf(Place("n:$kind", text, kind, at.lat + 0.005, at.lon, source = Place.Source.POI)), emptyList())
            assertTrue("$text from ${at.name}: ${l.said()}", SearchMerge.isTown(l.first().place) && l.any { it.place.id == "n:$kind" })
        }

        // a typing mistake: the town all the same, also far away and without its map; never beside one that is spelled so
        for ((typed, name) in listOf("Meraan" to "Meran", "Bozn" to "Bozen", "Innsbruk" to "Innsbruck", "Berln" to "Berlin"))
            assertEquals(typed, name, rows(typed, Place("m", "Meran", "place", 46.67, 11.16), 0.0, emptyList(), emptyList()).first().place.name)
        assertTrue(towns.find("Meran", "de").none { it.near } && towns.find("Mer", "de").none { it.near })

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
}
