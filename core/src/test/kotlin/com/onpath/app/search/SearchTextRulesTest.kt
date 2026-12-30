package com.onpath.app.search

import com.onpath.app.poi.PoiKinds
import com.onpath.app.search.SearchText.Match
import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure search rules as tables (test audit G15, replaces SearchTextTest and SearchCategoryTest's table checks): text
 * normalisation, word match, one-edit distance, kind words, and the six chips (owner 2026-10-31).
 */
class SearchTextRulesTest {

    @Test fun normaliseStripsAccentsAndPunctuation() {
        val table = listOf(
            "Meraner Hütte" to "meraner hutte",
            "Weißkugel" to "weisskugel",
            "Pippo’s Mountain Lodge" to "pippos mountain lodge",
            "Rifugio Città di Merano" to "rifugio citta di merano",
            "Hohe Weiße - Cima Bianca" to "hohe weisse cima bianca",
            null to "",
        )
        for ((raw, want) in table) assertEquals("normalize($raw)", want, SearchText.normalize(raw))
        assertEquals(listOf("st", "leonhard"), SearchText.tokens("St. Leonhard"))
    }

    @Test fun wordMatchTable() {
        // query, word, match (exact / prefix / inside the word / one typo for long words / none)
        val table = listOf(
            Triple("meran", "meran", Match.EXACT),
            Triple("mer", "meraner", Match.PREFIX),
            Triple("joch", "hochjoch", Match.INFIX),
            Triple("jo", "hochjoch", Match.NONE),            // too short for inside-word
            Triple("merna", "meran", Match.TYPO),            // swap
            Triple("rifugo", "rifugio", Match.TYPO),         // missing letter
            Triple("huette", "hutte", Match.TYPO),           // "ue" spelling
            Triple("hochganh", "hochganghaus", Match.TYPO),  // typo in a prefix
            Triple("mera", "mira", Match.TYPO),              // 4 letters: one, the whole word
            Triple("mera", "miraner", Match.NONE), Triple("mer", "mir", Match.NONE),
            Triple("hochgnaghuas", "hochganghaus", Match.FAR), Triple("patschrkofl", "patscherkofelbahn", Match.NONE), // two from 8 letters on, the whole word
            Triple("merxxn", "meran", Match.NONE),           // two edits
        )
        for ((q, w, want) in table) assertEquals("matchWord($q, $w)", want, SearchText.matchWord(q, w))
    }

    @Test fun osaDistanceAtMostOne() {
        val table = listOf(
            Triple("abcde", "abdce", true), Triple("abcde", "abcd", true), Triple("abcd", "xabcd", true),
            Triple("abcde", "badce", false), Triple("abc", "abcde", false),
        )
        for ((a, b, want) in table) assertEquals("osaAtMostOne($a, $b)", want, SearchText.osaAtMostOne(a, b))
        // two mistakes: the same as the table of all steps, for words made at random
        val r = java.util.Random(3)
        fun osa(a: String, b: String): Int {
            val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { k -> if (i == 0) k else if (k == 0) i else 0 } }
            for (i in 1..a.length) for (k in 1..b.length) {
                d[i][k] = minOf(d[i - 1][k] + 1, d[i][k - 1] + 1, d[i - 1][k - 1] + if (a[i - 1] == b[k - 1]) 0 else 1)
                if (i > 1 && k > 1 && a[i - 1] == b[k - 2] && a[i - 2] == b[k - 1]) d[i][k] = minOf(d[i][k], d[i - 2][k - 2] + 1)
            }
            return d[a.length][b.length]
        }
        repeat(20_000) {
            val a = String(CharArray(3 + r.nextInt(5)) { 'a' + r.nextInt(3) }); val b = String(CharArray(3 + r.nextInt(5)) { 'a' + r.nextInt(3) })
            assertEquals("osaAtMostTwo($a, $b)", osa(a, b) <= 2, SearchText.osaAtMostTwo(a, b))
        }
    }

    @Test fun kindWords() {
        for ((word, kind) in listOf("hutte" to "hut", "rifugio" to "hut", "bahnh" to "train" /* prefix of bahnhof */, "station" to "train", "korblift" to "lift",
            "bahnohf" to "train" /* a typing mistake */, "bushaltestelle" to "bus", "sorgente" to "spring"))
            assertTrue("$word → $kind", kind in QueryMeaning(listOf(word)).kinds)
        assertTrue(QueryMeaning(listOf("ba")).kinds.isEmpty())
        // a real word one letter from a word for a kind is no typing mistake of it (the online search's „Mountain“ as „Fountain“)
        for ((word, kind, not) in listOf(Triple("mountain", "peak", "water"), Triple("fountain", "water", "peak"), Triple("trail", "trail", "train"), Triple("train", "train", "trail")))
            assertTrue(word, kind in QueryMeaning(listOf(word)).kinds && not !in QueryMeaning(listOf(word)).kinds)
        for (word in listOf("ponte", "baden", "sasso", "butte", "steil")) assertTrue(word, QueryMeaning(listOf(word)).kinds.isEmpty())
        // „S“ is the station only as the last word („Marling S“), never as the saint before a name („S. Martino“)
        assertTrue("train" in QueryMeaning(SearchText.tokens("Marling S")).kinds)
        for (text in listOf("S. Martino", "S Martino", "s")) assertTrue(text, QueryMeaning(SearchText.tokens(text)).kinds.isEmpty())
    }

    /** Every kind a search result can have: the POI kinds plus the search-only ones. */
    private val searchable = PoiKinds.all.map { it.key }.toSet() +
        setOf("peak", "saddle", "place", "trail", "address", "street", "store", "other", "ferry")

    @Test fun theOwnersChips() {
        // every kind in at most one chip – huts excepted (Essen + Schlafen, owner 2026-11-26/27); every chip names only
        // kinds that exist
        for (k in searchable) {
            val chips = SearchKinds.Category.entries.filter { k in it.kinds }
            assertTrue("$k is in ${chips.size} chips: $chips", chips.size <= if (k == "hut") 2 else 1)
            assertEquals("Category.of($k)", chips.firstOrNull(), SearchKinds.Category.of(k))
        }
        for (c in SearchKinds.Category.entries) for (k in c.kinds) assertTrue("$c: unknown kind $k", k in searchable)
        assertEquals(listOf("PLACES", "SIGHTS", "FOOD", "WATER", "TRANSIT", "PARKING", "SLEEP"), SearchKinds.Category.entries.map { it.name })
        assertEquals(listOf("Places", "Sights", "Food", "Water", "Transit", "Parking", "Sleep"), SearchKinds.Category.entries.map { it.label })
        assertTrue(SearchKinds.Category.entries.all { ' ' !in it.label })
        // what the owner listed per chip
        val table = listOf(
            "street" to SearchKinds.Category.PLACES, "address" to SearchKinds.Category.PLACES,
            "hut" to SearchKinds.Category.FOOD, "bar" to SearchKinds.Category.FOOD /* beer gardens */,
            "peak" to SearchKinds.Category.SIGHTS, "waterfall" to SearchKinds.Category.SIGHTS,
            "spring" to SearchKinds.Category.WATER, "lift" to SearchKinds.Category.TRANSIT, "ferry" to SearchKinds.Category.TRANSIT,
            "parking" to SearchKinds.Category.PARKING, "toilets" to null,
            "hotel" to SearchKinds.Category.SLEEP, "guest_house" to SearchKinds.Category.SLEEP,
            "hostel" to SearchKinds.Category.SLEEP, "camping" to SearchKinds.Category.SLEEP,
            "bivouac" to SearchKinds.Category.SLEEP, "shelter" to null,
        )
        for ((kind, chip) in table) assertEquals("chip of $kind", chip, SearchKinds.Category.of(kind))
        // „Schlafen“ is the one shared set (PoiKinds.LODGING): a hut is in it as well as in Essen
        assertEquals(PoiKinds.LODGING, SearchKinds.Category.SLEEP.kinds)
        assertTrue("hut" in SearchKinds.Category.SLEEP.kinds && "hut" in SearchKinds.Category.FOOD.kinds)
    }

    @Test fun lodging() {
        for (k in listOf("hut", "bivouac", "camping", "hotel", "guest_house", "hostel")) assertTrue(k, PoiKinds.isLodging(k))
        for (k in listOf("shelter", "restaurant", null, "unknown")) assertTrue("$k", !PoiKinds.isLodging(k))
        for (k in listOf("hotel", "guest_house", "hostel")) assertTrue("$k hidden by default", k in PoiKinds.defaultHidden)
        // a user who never chose (old default stored) gets today's default with the beds hidden
        assertEquals(PoiKinds.defaultHidden,
            PoiKinds.upgradeHidden(setOf("shop", "parking", "toilets", "picnic", "info", "bike_shop", "charging")))
        for ((word, kind) in listOf("pension" to "guest_house", "jugendherberge" to "hostel", "hotel" to "hotel"))
            assertTrue("$word → $kind", kind in QueryMeaning(listOf(word)).kinds)
    }

    // ---- the user-eye test of 150 searches (2026-12-27): one case per finding

    private fun pl(name: String?, kind: String, lat: Double, lon: Double, sub: String? = null, alt: List<String> = emptyList(), online: Boolean = false, exact: Boolean? = null) =
        Place("$kind:$name:$lat", name, kind, lat, lon, sub = sub, alt = alt, source = if (online) Place.Source.ONLINE else Place.Source.POI, exact = exact)
    private fun rank(text: String, vararg places: Place, lat: Double = 47.5, lon: Double = 11.0) =
        OfflineIndex(places.map { OfflineIndex.Entry(it) }).search(SearchQuery(text, null, lat, lon))

    @Test fun aFittingOnlineRowStandsOverMapRowsThatOnlyHaveAPiece() {
        val q = SearchQuery("Gipfel Zugspitze", null, 48.14, 11.58)
        val map = rank("Gipfel Zugspitze", pl("Zugspitzblick", "viewpoint", 48.13, 11.57), pl("Zugspitzstraße", "bus", 48.14, 11.58), lat = 48.14, lon = 11.58)
        // the service did not see „Gipfel“: our rule does – a full match, not a part
        val online = SearchRanking.onlineHits(listOf(pl("Zugspitze", "peak", 47.421, 10.985, online = true, exact = false)), q)
        assertTrue(!online.single().part)
        assertEquals("Zugspitze", SearchRanking.mix(map, online).first().place.name)
        // also when the map's rows were on screen before the online answer came (rows kept, SearchState): the peak goes first
        assertEquals("Zugspitze", SearchRanking.goalsFirst(SearchRanking.mix(map, online, keepShown = true), "Gipfel Zugspitze").first().place.name)
        // a far row none of our rules sees is a part and goes nowhere, whatever the service says
        val vogel = SearchRanking.onlineHits(listOf(pl("Rheinseilbahn", "attraction", 50.95, 6.97, online = true, exact = true)), SearchQuery("Seilbahn Vogel", null, 46.37, 14.11))
        assertTrue(vogel.none { !it.part })
        // „Brocken“ from Hamburg: the peak called so before streets on the map that only look like it, also when it comes later
        val streets = rank("Brocken", pl("Brockesstraße", "street", 53.56, 10.01), pl("Brückenstraße", "bus", 53.55, 9.98), lat = 53.55, lon = 9.99)
        val peak = SearchRanking.onlineHits(listOf(pl("Brocken", "peak", 51.8, 10.62, online = true, exact = true)), SearchQuery("Brocken", null, 53.55, 9.99))
        assertEquals("Brocken", SearchRanking.goalsFirst(SearchRanking.mix(streets, peak, keepShown = true), "Brocken").first().place.name)
        // „Sunnegga Bahn“: the lift station Sunnegga is one, beside the one that says so
        assertEquals(2, rank("Sunnegga Bahn", pl("Sunneggabahn Talstation", "lift", 47.5, 11.0), pl("Sunnegga", "lift", 47.51, 11.01)).count { it.tier > 0 })
        // „Fähre“ is a landing of the online search, never a name that only looks like the word far away
        val landing = SearchAnswerParser.kindOf("amenity", "ferry_terminal").first
        val cux = SearchQuery("Fähre Helgoland", null, 53.86, 8.70)
        assertEquals(listOf("Schiffsanleger Helgoland"), SearchRanking.onlineHits(listOf(pl("Schiffsanleger Helgoland", landing, 53.876, 8.701, online = true, exact = true),
            pl("Place Abbé Jean-Baptiste Favre", "street", 46.0, 6.0, online = true, exact = true)), cux).map { it.place.name })
        // maps of two regions: a far row that only looks like the text goes once one near by fits; called so it stays, alone too
        fun two(text: String, vararg p: Place) = SearchRanking.goalsFirst(rank(text, *p, lat = 46.02, lon = 7.75), text).map { it.place.name }
        val way = pl("Schwarzer Weg", "street", 51.2, 8.5)
        assertEquals(listOf("Schwarzsee"), two("Schwarzse", pl("Schwarzsee", "lift", 45.99, 7.71), way))
        assertEquals(listOf("Schwarzsee", "Schwarzsee"), two("Schwarzsee", pl("Schwarzsee", "lift", 45.99, 7.71), pl("Schwarzsee", "peak", 51.2, 8.5), way))
        assertEquals(emptyList<String?>(), two("Fähre Helgoland", pl("Helgoländer Straße", "street", 51.2, 8.5), pl("Helgolandstraße", "bus", 51.2, 8.5)))
        // a street of the address list that has only a part of the words, far away: the same („An der Bahn“ 835 km from „Sunnegga Bahn“)
        fun street(text: String, name: String, vararg p: Place) = SearchRanking.goalsFirst(SearchRanking.rank(p.map { OfflineIndex.Entry(it) }, SearchQuery(text, null, 46.02, 7.75),
            listOf(AddressHit(pl(name, "street", 51.2, 8.5), 0.6, 1, part = true))), text).map { it.place.name }
        assertEquals(listOf("Sunnegga"), street("Sunnegga Bahn", "An der Bahn", pl("Sunnegga", "lift", 46.017, 7.77)))
        assertEquals(emptyList<String?>(), street("Fähre Helgoland", "Helgoländer Straße"))
        assertEquals(listOf("Hauptstraße"), street("Hauptstraße Winterberk", "Hauptstraße"))
        // „Fahrenholz“ says no „Fähre“
        assertEquals(emptyList<String?>(), SearchRanking.goalsFirst(listOf(SearchRanking.addressHit(AddressHit(pl("Fahrenholzstraße", "street", 46.02, 7.76), 0.85, 2),
            SearchQuery("Fähre", null, 46.02, 7.75))), "Fähre").map { it.place.name })
        assertEquals(listOf("Alte Fähre"), two("Fähre", pl("Fahrenholzstraße", "street", 46.02, 7.76), pl("Alte Fähre", "bus", 46.02, 7.76)))
        // the sight called as typed near by, from the online search: before the map's stop, car park and toilets of that name
        val kugelbake = rank("Kugelbake", pl("Döse, Kugelbake", "bus", 53.89, 8.675), pl("Kugelbake", "parking", 53.89, 8.674), lat = 53.88, lon = 8.69)
        val sight = SearchRanking.onlineHits(listOf(pl("Kugelbake", "attraction", 53.892, 8.687, online = true, exact = true)), SearchQuery("Kugelbake", null, 53.88, 8.69))
        assertEquals("attraction", SearchRanking.goalsFirst(SearchRanking.mix(kugelbake, sight, keepShown = true), "Kugelbake").first().place.kind)
        // only a word for a kind: the nearest, whatever sort of it („Alm“: an alp that is an inn, 1.7 km, before the huts 12 km away)
        assertEquals("Kochelberg-Alm", two("Alm", pl("Wangalm", "hut", 46.1, 7.75), pl("Kochelberg-Alm", "restaurant", 46.03, 7.76)).first())
        // the same word in the names: the place to go to before street, stop and inn called after it („Vintgr“, the gorge)
        assertEquals("Blejski Vintgar", two("Vintgr", pl("Cesta v Vintgar", "street", 46.02, 7.76), pl("Pension Vintgar", "guest_house", 46.02, 7.76),
            pl("Postaja Vintgar", "bus", 46.02, 7.76), pl("Blejski Vintgar", "attraction", 46.03, 7.77)).first())
        // a far name with a typing mistake goes too beside a near one („Marienplaz“: no stop 80 km away)
        assertEquals(listOf("train"), SearchRanking.goalsFirst(rank("Marienplaz", pl("Marienplatz", "train", 46.02, 7.76), pl("Marienplatz", "bus", 46.7, 7.75), lat = 46.02, lon = 7.75), "Marienplaz").map { it.place.kind })
        // a name with a typing mistake is still found on the only map there is, however far
        assertEquals(listOf("Zugspitze"), two("Zugspize", pl("Zugspitze", "peak", 47.42, 10.98)))
        // only „Fähre“: the landings before the map's stops and snack bars with the word in their name, also when they come later
        val named = rank("Fähre", pl("Teufelsbrück (Fähre)", "bus", 53.55, 9.99), pl("Fähre 7", "fast_food", 53.551, 9.991), lat = 53.55, lon = 9.99)
        assertEquals(2, named.size)
        val landings = SearchRanking.onlineHits(listOf(pl("Altona", landing, 53.545, 9.95, online = true, exact = true)), SearchQuery("Fähre", null, 53.55, 9.99))
        assertEquals("Altona", SearchRanking.goalsFirst(SearchRanking.mix(named, landings, keepShown = true), "Fähre").first().place.name)
        assertEquals("Ferry landing", SearchKinds.of(landing).label)
        assertEquals(listOf("Alte Liebe"), SearchRanking.onlineHits(listOf(pl("Alte Liebe", "attraction", 53.873, 8.711, online = true, exact = true),
            pl("Na Kovárně", "street", 50.069, 14.454, online = true, exact = true)), SearchQuery("Alte Lieb", null, 53.86, 8.70)).map { it.place.name })
        // far away and called a little differently: it stays, as a part, when most of the text is in its name – not for one word of it
        fun far(text: String, name: String, kind: String) = SearchRanking.onlineHits(listOf(pl(name, kind, 67.1, 17.0, online = true, exact = false)), SearchQuery(text, null, 48.14, 11.58)).map { it.part }
        assertEquals(listOf(true), far("STF Såmmarlappa Fjällstuga", "Såmmarlappa fjällstuga", "hut"))
        assertEquals(listOf(true), far("Hintere Krottnealpe", "Hintere Krottenalm", "hut"))
        assertEquals(emptyList<Boolean>(), far("Naturschutzgebiet Huntloser Moor", "Moor", "place"))
        // near by just what was typed, far away only a name with its words: the near ones first
        fun far(text: String, near: List<SearchHit>, online: Place) = SearchRanking.goalsFirst(SearchRanking.mix(near,
            SearchRanking.onlineHits(listOf(online), SearchQuery(text, null, 47.5, 11.0))), text).map { it.place.name }
        assertEquals("Leiteralm", far("Leiter Alm", rank("Leiter Alm", pl("Leiteralm", "restaurant", 47.53, 11.02)),
            pl("Leiterhütte", "hut", 46.86, 13.82, online = true, exact = true)).first())
        assertEquals(listOf("Kirche", "Abzweig Silbach"), far("Bus Silbach", rank("Bus Silbach", pl("Silbach", "place", 47.53, 11.02, sub = "village"),
            pl("Kirche", "bus", 47.531, 11.021)), pl("Abzweig Silbach", "bus", 50.52, 10.8, online = true, exact = true)).filter { it != "Silbach" })
        // one row for a name with two languages: the map has one, the service both
        val station = pl("Marling", "train", 46.6642, 11.1387)
        assertTrue(SearchMerge.onlineExtras(listOf(station), listOf(pl("Marling - Marlengo", "train", 46.66418, 11.13866, online = true))).isEmpty())
        assertEquals(1, SearchMerge.onlineExtras(listOf(station), listOf(pl("Marling - Marlengo", "bus", 46.66418, 11.13866, online = true))).size)
        // „Café Les Houches“: the cafés at the village of that name
        val houches = rank("Café Les Houches", pl("Les Houches", "place", 45.89, 6.80, sub = "village"), pl("Le Délice", "cafe", 45.891, 6.801),
            pl("Café du Centre", "cafe", 45.92, 6.87), lat = 45.92, lon = 6.87)
        assertEquals("Le Délice", houches.first().place.name)
    }

    @Test fun anIslandCalledAsTypedLeadsLikeATown() {
        // „Santo Antão“ (Chriss 2026-12-28): the island of Cape Verde is an „Insel“, and called as typed it leads like a town
        fun island(name: String = "Santo Antão") = """{"type":"Feature","geometry":{"type":"Point","coordinates":[-25.162,17.0555]},
            "properties":{"osm_key":"place","osm_value":"island","type":"city","exact":true,"name":"$name","countrycode":"CV","country":"Kap Verde"}}"""
        fun feature(lon: Double, lat: Double, value: String, cc: String, name: String = "Santo Antão", key: String = "place") = """{"type":"Feature","geometry":{"type":"Point","coordinates":[$lon,$lat]},
            "properties":{"osm_key":"$key","osm_value":"$value","type":"city","exact":true,"name":"$name","countrycode":"$cc"}}"""
        fun answer(vararg f: String) = """{"type":"FeatureCollection","features":[${f.joinToString(",")}]}"""
        val parsed = SearchAnswerParser.parse(answer(island())).single()
        assertEquals("place" to "island", parsed.kind to parsed.sub)
        assertEquals(Txt.s(Res.string.search_place_island), SearchKinds.of(parsed.kind, parsed.sub).label)
        for (v in listOf("islet", "archipelago")) assertEquals("place" to "island", SearchAnswerParser.kindOf("place", v))
        // the service's answer as on plan-test: the Portuguese village and hamlets of that name before the island, one far peak
        val service = answer(feature(-27.804, 38.548, "village", "PT"), feature(-35.2945, -8.1209, "city", "BR", "Vitória de Santo Antão"),
            feature(-53.843, -29.639, "suburb", "BR"), island(), feature(-7.131, 40.836, "peak", "PT", key = "natural"),
            feature(-8.053, 40.340, "hamlet", "PT"), feature(-8.835, 39.674, "hamlet", "PT"))
        fun rows(text: String, lat: Double, lon: Double, map: List<SearchHit>): List<String> {
            val online = SearchRanking.onlineHits(SearchAnswerParser.parse(service), SearchQuery(text, null, lat, lon))
            return SearchRanking.goalsFirst(SearchRanking.mix(map, online, keepShown = true), text).map { "${it.place.name}|${it.place.kind}|${it.place.sub}" }
        }
        val isle = "Santo Antão|place|island"
        for (text in listOf("Santo Antão", "Santo Antao")) {
            // from Cape Verde (9 km): the island first, before the namesakes 2400–3070 km away
            assertEquals(text, isle, rows(text, 17.0, -25.1, emptyList()).first())
            // from Hilden: the map's churches „St. Antonius“ were on screen first; the island goes before them, beside the town of its name
            val churches = rank(text, pl("St. Antonius", "church", 51.17, 6.95), pl("St. Antonius", "church", 51.2, 7.0),
                pl("Antoniuskapelle", "chapel", 51.15, 6.9), lat = 51.18, lon = 6.93)
            val hilden = rows(text, 51.18, 6.93, churches)
            val firstChurch = hilden.indexOfFirst { it.startsWith("St. Antonius") || it.startsWith("Antoniuskapelle") }
            assertTrue("$text $hilden", hilden.indexOf(isle) in 0..2 && (firstChurch < 0 || hilden.indexOf(isle) < firstChurch))
        }
        // the own search reads „kap verden“ as the country and sends only the island (PR 101): it stays, from anywhere
        val text = "Santo Antao kap verden"
        for ((lat, lon) in listOf(51.18 to 6.93, 17.0 to -25.1)) {
            val online = SearchRanking.onlineHits(SearchAnswerParser.parse(answer(island())), SearchQuery(text, null, lat, lon))
            val rows = SearchRanking.goalsFirst(SearchRanking.mix(emptyList(), online, keepShown = true), text)
            assertEquals("from $lat,$lon", "Santo Antão", rows.firstOrNull()?.place?.name)
        }
        // „Insel Helgoland“ (captain 2026-12-28): the word says what is looked for, the others what it is called – before or behind
        // the name, in any language, with a typing mistake; the village and the landing of that name come after it
        fun first(text: String, vararg p: Place) = SearchRanking.goalsFirst(rank(text, *p), text).firstOrNull()?.place?.let { "${it.name}|${it.sub ?: it.kind}" }
        val helgoland = arrayOf(pl("Helgoland", "place", 47.501, 11.0, sub = "village"), pl("Helgoland", "ferry", 47.5, 11.0), pl("Helgoland", "place", 47.6, 11.0, sub = "island"))
        for (q in listOf("Insel Helgoland", "Helgoland Insel", "isola di Helgoland", "île Helgoland", "ilha Helgoland", "Eiland Helgoland", "Insle Helgoland"))
            assertEquals(q, "Helgoland|island", first(q, *helgoland))
        assertEquals("no island on the map: the village", "Helgoland|village", first("Insel Helgoland", helgoland[0]))
        val far = SearchRanking.onlineHits(listOf(pl("Helgoland", "place", 54.18, 7.89, sub = "island", online = true, exact = false)), SearchQuery("Insel Helgoland", null, 47.5, 11.0))
        assertEquals("from the Alps, online", listOf(false), far.map { it.part })
        // lakes, valleys, glaciers and mountains alike
        assertEquals("Königssee|lake", first("Lago Königssee", pl("Königssee", "bus", 47.5, 11.0), pl("Königssee", "lake", 47.6, 11.0)))
        for ((q, name, value) in listOf(Triple("Glacier Aletsch", "Aletschgletscher", "glacier"), Triple("Valle Klostertal", "Klostertal", "valley")))
            assertEquals("$name|$value", first(q, pl(name, "bus", 47.5, 11.0), pl(name, "other", 47.6, 11.0, sub = value)))
        for (q in listOf("Berg Brocken", "Mount Brocken", "Gipfel Brocken")) assertEquals(q, "Brocken|peak", first(q, pl("Brocken", "bus", 47.5, 11.0), pl("Brocken", "peak", 47.6, 11.0)))
        // a name that has the word itself stays on top, whatever it is; so does the village in a stop's question
        assertEquals("Insel Mainau|island", first("Insel Mainau", pl("Mainau", "place", 47.5, 11.0, sub = "island"), pl("Insel Mainau", "place", 47.6, 11.0, sub = "island")))
        assertEquals("Val Gardena|village", first("Val Gardena", pl("Gardena", "other", 47.5, 11.0, sub = "valley"), pl("Val Gardena", "place", 47.6, 11.0, sub = "village")))
        // but what is only called after the island comes behind it; beside another word for a kind it is a part of the name
        assertEquals("Capri|island", first("Insel Capri", pl("Insel Capri", "restaurant", 47.5, 11.0), pl("Capri", "place", 47.55, 11.0, sub = "island")))
        // first what is of the kind, with or without the word in its name, then the other goals called so, also next door (captain 2026-12-30)
        assertEquals("Mainau|island", first("Insel Mainau", pl("Insel Mainau", "ferry", 47.5, 11.0), pl("Mainau", "place", 47.6, 11.0, sub = "island")))
        assertEquals("Lago Blu|lake", first("Lago Blu", pl("Lago Blu", "ferry", 47.5, 11.0), pl("Lago Blu", "hut", 47.5, 11.01), pl("Lago Blu", "lake", 47.6, 11.0)))
        assertEquals("Zell am See|town", first("Zell am See", pl("Zell am See", "ferry", 47.5, 11.0), pl("Zell am See", "place", 47.6, 11.0, sub = "town")))
        // the landing „Isola Bella“ next door before the peak of that name in Sicily that the service sends first
        val stresa = SearchQuery("Isola Bella", null, 45.885, 8.535)
        val landing = rank("Isola Bella", pl("Isola Bella", "ferry", 45.895, 8.526), pl("Caffetteria Isola Bella", "cafe", 45.896, 8.526), lat = 45.885, lon = 8.535)
        val sicily = SearchRanking.onlineHits(listOf(pl("Isola Bella", "peak", 37.85, 15.3, online = true, exact = true)), stresa)
        assertEquals("ferry", SearchRanking.goalsFirst(SearchRanking.mix(landing, sicily), "Isola Bella").first().place.kind)
        // the service's landing is no lake: it stays all the same, never behind a row with fewer of the words („Zürich Landesmuseum (See)“)
        val zurich = SearchRanking.onlineHits(listOf(pl("Landesmuseum", "museum", 47.379, 8.54, online = true, exact = false),
            pl("Zürich Landesmuseum", "ferry", 47.38, 8.541, online = true, exact = false)), SearchQuery("Zürich Landesmuseum (See)", null, 51.17, 6.93))
        assertEquals(setOf("museum", "ferry"), SearchRanking.goalsFirst(SearchRanking.mix(emptyList(), zurich), "Zürich Landesmuseum (See)").map { it.place.kind }.toSet())
        // no island there: nothing, not what has the name with a mistake or only a part of it
        assertEquals(null, first("Insel Mainau", pl("Mainaustraße", "bus", 47.5, 11.0), pl("Zum Maibaum", "restaurant", 47.5, 11.0)))
        assertEquals(null, first("Isola Bella", pl("Bella Napoli", "restaurant", 47.5, 11.0), pl("Bella Pizza", "restaurant", 47.5, 11.0)))
        assertEquals("Berghaus Bergsee|hut", first("Hütte Bergsee", pl("Bergsee", "lake", 47.5, 11.0), pl("Berghaus Bergsee", "hut", 47.55, 11.0)))
        assertEquals("Dorfplatz|bus", first("Bushaltestelle Val Gardena", pl("Dorfplatz", "bus", 47.501, 11.0), pl("Val Gardena", "place", 47.5, 11.0, sub = "village")))
        // alone it is a name as ever: Island is a country too, Isola a village; „Irland“ is no mistake for it
        for (q in listOf("Island", "Isola", "See", "Irland Dublin")) assertTrue(q, QueryMeaning(SearchText.tokens(q)).kinds.isEmpty())
    }

    @Test fun aWholeNameWithOneMistakeStillLeads() {
        val hits = rank("Matterhrn", pl("Matterhornblick", "restaurant", 47.5, 11.0), pl("Matterhorn", "peak", 45.976, 7.658),
            pl("Matterhorn Glacier Ride", "lift", 47.51, 11.0))
        assertEquals("Matterhorn", hits.first().place.name)
        assertEquals(3, hits.first().tier)
        // a word still being typed is no mistake: „Kreuzeckb“ is the Kreuzeckbahn, not the peak Kreuzeck
        assertEquals("Kreuzeckbahn", rank("Kreuzeckb", pl("Kreuzeck", "peak", 47.45, 11.06), pl("Kreuzeckbahn", "lift", 47.47, 11.06)).first().place.name)
        // far online rows fit well or count as a part: „Plouvien“ 1071 km is no „Plönlien“
        val far = SearchRanking.onlineHits(listOf(pl("Plouvien", "place", 48.53, -4.43, sub = "village", online = true, exact = true),
            pl("Plönlein", "attraction", 49.375, 10.18, online = true, exact = true)), SearchQuery("Plönlien", null, 49.37, 10.18))
        assertEquals(listOf(true, false), far.map { it.part })
        // one mistake in a whole town's name: found from anywhere („Meraan“ from Hamburg)
        assertTrue(SearchRanking.onlineHits(listOf(pl("Meran", "place", 46.67, 11.16, sub = "town", online = true, exact = true)), SearchQuery("Meraan", null, 53.55, 9.99)).none { it.part })
    }

    @Test fun moreWordsForKinds() {
        for ((text, kind) in listOf("u-bahn" to "train", "ubahn" to "train", "straßenbahn" to "train", "tram" to "bus", "öffis" to "bus", "öpnv" to "train",
            "einkehr" to "restaurant", "jause" to "hut", "essen gehen" to "restaurant", "was essen" to "cafe", "kaffee und kuchen" to "cafe",
            "koča" to "hut", "gostilna" to "restaurant", "gostišče" to "restaurant", "žičnica" to "lift", "sedežnica" to "lift", "avtobusna postaja" to "bus")) {
            val m = QueryMeaning(SearchText.tokens(text))
            assertTrue("$text → $kind", kind in m.kinds && m.onlyKind)
        }
        // „Dom“ stays a church (captain: no Slovenian hut word), names of a cathedral find it
        assertTrue("hut" !in QueryMeaning(listOf("dom")).kinds)
        assertEquals("Hohe Domkirche Sankt Petrus", rank("Dom", pl("Groß Sankt Martin", "church", 50.9376, 6.9603),
            pl("Hohe Domkirche Sankt Petrus", "church", 50.9413, 6.9583, alt = listOf("Kölner Dom")), lat = 50.9375, lon = 6.9603).first().place.name)
        // a beer garden moves the other bars back, it does not drop them; the station called „Hauptbahnhof“ first
        val beer = rank("Biergarten", pl("Zum Hirsch", "bar", 47.5, 11.0), pl("Biergarten Seehaus", "restaurant", 47.52, 11.0))
        assertEquals(listOf("Biergarten Seehaus", "Zum Hirsch"), beer.map { it.place.name })
        val hbf = rank("Hauptbahnhof", pl("Ostbahnhof", "train", 47.5, 11.0), pl("München Hauptbahnhof", "train", 47.55, 11.0))
        assertEquals("München Hauptbahnhof", hbf.first().place.name)
        // a place called as typed is still found by the new word – a kind alone means the nearest ones („Pizzeria“ is no
        // name to jump ahead with: „Le Fayet - Gare“ 13 km stood before the station next door)
        val named = rank("Einkehr", pl("Gasthof Post", "restaurant", 47.5, 11.0), pl("Einkehr", "restaurant", 47.6, 11.0))
        assertEquals(listOf("Gasthof Post", "Einkehr"), named.map { it.place.name })
        // a whole mail pasted into the search: every run of its 600 words was over 500 MB (out of memory on a phone)
        val mail = (1..600).map { "wort$it" }
        val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = mx.getThreadAllocatedBytes(Thread.currentThread().id)
        val towns = QueryMeaning(mail).towns.map { it.second }
        val mb = (mx.getThreadAllocatedBytes(Thread.currentThread().id) - before) / 1_000_000
        assertTrue("$mb MB for a pasted mail", mb < 20)
        assertTrue("names of a few words are still looked for", "wort600" in towns && "wort7 wort8 wort9 wort10" in towns)
    }

    @Test fun aWordForAKindInsideAnotherWordIsNoneOfIt() {
        assertEquals(listOf("Burg Linn"), rank("Burg", pl("RothenburgMuseum", "museum", 47.5, 11.0), pl("Burg Linn", "castle", 47.6, 11.0)).map { it.place.name })
        assertTrue(rank("Fähre", pl("Fahrradladen", "bike_shop", 47.5, 11.0), pl(null, "ferry", 47.6, 11.0)).none { it.place.name == "Fahrradladen" })
    }

    /** A map built before the tram stops answers „Tram“ with buses and trains as ever; with them, they lead. */
    @Test fun tramWithAndWithoutTramStops() {
        val old = arrayOf(pl("Markt", "bus", 47.5, 11.0), pl("Ostbahnhof", "train", 47.51, 11.0))
        assertEquals(listOf("Markt", "Ostbahnhof"), rank("Tram", *old).map { it.place.name })
        assertEquals(listOf("Rathaus", "Markt", "Ostbahnhof"), rank("Tram", *old, pl("Rathaus", "tram", 47.505, 11.0)).map { it.place.name })
        assertEquals("a tram far away does not hide the bus next door", "Markt", rank("Tram", *old, pl("Rathaus", "tram", 48.1, 11.0)).first().place.name)
    }

    @Test fun farOnlineRowsOnlyWhenCalledSo() {
        val hamburg = 53.55 to 9.99
        fun online(text: String, vararg p: Place) = SearchRanking.onlineHits(p.toList(), SearchQuery(text, null, hamburg.first, hamburg.second)).map { it.place.name }
        // only a kind: one near by or none – a hamlet called „Kneipe“ 264 km away is none of them
        assertEquals(listOf("Zum Anker"), online("Kneipe", pl("Kneipe", "place", 51.6, 8.9, sub = "hamlet", online = true), pl("Zum Anker", "bar", 53.56, 9.98, online = true)))
        // a town called so stays however far; so does a place searched by its whole name
        assertEquals(listOf("Essen"), online("Essen", pl("Essen", "place", 51.45, 7.01, sub = "city", online = true)))
        assertEquals(listOf("Brocken"), online("Brocken", pl("Brocken", "peak", 51.8, 10.62, online = true, exact = true)))
        assertEquals(listOf("Zugspitze"), online("Zugspitze", pl("Zugspitze", "peak", 47.42, 10.98, online = true)))
        // only a part of the words fits, far away: dropped
        // but a place whose whole name was typed, with a typing mistake, stays however long the words around it are
        assertEquals(listOf("Huntloser Moor"), online("Naturschutzgebiet Hutnloser Moor", pl("Huntloser Moor", "park", 53.0, 8.3, online = true, exact = false)))
        assertEquals(emptyList<String>(), online("Burg Kinshasa Hilden", pl("Kinshasa", "place", -4.3, 15.3, sub = "city", online = true)))
    }

    @Test fun theGreyLineNamesTheTownItWasFoundAtAndMarksTheHeight() {
        val hits = rank("Restaurant Marling", pl("Marling", "place", 46.65, 11.12, sub = "village"), pl("Zur Linde", "restaurant", 46.652, 11.121))
        val linde = hits.single { it.place.name == "Zur Linde" }
        assertEquals("Marling", linde.via)
        val line = SearchLines.subtitle(linde)
        // large type never cuts the distance: a part of its own
        val parts = SearchLines.subtitleParts(linde)
        assertEquals(line, parts.first + parts.second + parts.third)
        assertEquals(" · " + com.onpath.app.data.Format.distance(linde.distanceM), parts.second)
        // every way to travel has its own sign
        assertEquals(4, listOf("train", "bus", "ferry", "lift").map { SearchKinds.of(it).glyph }.distinct().size)
        // one name of one kind stands once within 50 m; the kind that was typed before streets
        val stops = SearchRanking.stopsOnce(rank("Bahnhof Marling", pl("Marling", "train", 46.66, 11.12), pl("Marling", "train", 46.6603, 11.12), lat = 46.66, lon = 11.12))
        assertEquals(1, stops.size)
        assertEquals("train", rank("Bahnhof", pl("Bahnhofstraße", "street", 46.66, 11.12), pl("Marling", "train", 46.7, 11.12), lat = 46.66, lon = 11.12).first().place.kind)
        assertTrue(line, line.contains(Txt.s(Res.string.search_at_place, "Marling")))
        // a place from the online search says nothing about where it came from (Chriss 2026-12-28); distance and route stay
        val far = SearchHit(pl("Zur Linde", "restaurant", 46.652, 11.121, online = true), 0.0, 2, 900.0, true)
        assertEquals(" · " + com.onpath.app.data.Format.distance(900.0) to " · " + Txt.s(Res.string.search_near_route), SearchLines.subtitleParts(far).let { it.second to it.third })
        // the height is marked as one, never two numbers in metres side by side („695 m · 605 m“)
        val peak = SearchLines.subtitle(SearchHit(pl("Hirzer", "peak", 46.7, 11.2).copy(ele = 2781), 0.0, 2, 605.0, false))
        assertTrue(peak, peak.contains(Txt.s(Res.string.search_height, com.onpath.app.data.Format.whole(2781.0))))
        // the menu's line never repeats the title (a geo: link without a name: „Ort“ stood twice), a height still shows
        assertEquals(null, pl(null, "other", 46.7, 11.2).menuLine)
        assertEquals(com.onpath.app.data.Format.meters(2065.0), pl(null, "lift", 46.7, 11.2).copy(ele = 2065).menuLine)
        assertEquals(SearchKinds.of("cafe").label + " · " + com.onpath.app.data.Format.meters(605.0), pl("Waldcafé", "cafe", 46.7, 11.2).copy(ele = 605).menuLine)
        // a lift's line from its other names tells two stations of one name apart
        val lift = SearchLines.subtitle(SearchHit(pl("Furi", "lift", 46.0, 7.7, alt = listOf("Matterhorn Express")), 0.0, 2, 900.0, false))
        assertTrue(lift, lift.contains("Matterhorn Express"))
    }

    @Test fun onePlaceMappedTwiceIsOneRowAndNamelessOnesComeAfter() {
        fun hit(p: Place, d: Double) = SearchHit(p, 0.0, 2, d, false)
        val once = SearchRanking.stopsOnce(listOf(hit(pl("Zuegghütte", "hut", 46.7, 11.1), 900.0), hit(pl("Zuegghütte", "hut", 46.7001, 11.1), 920.0),
            hit(pl("Zuegghütte", "hut", 46.72, 11.1), 3000.0)))
        assertEquals("a point and its building: one; 2 km away: another", 2, once.size)
        // a lift with a name before the nameless station beside you
        val lifts = rank("Seilbahn", pl(null, "lift", 47.5, 11.0), pl("Kreuzeckbahn", "lift", 47.505, 11.0))
        assertEquals("Kreuzeckbahn", lifts.first().place.name)
    }

    @Test fun onlineKindsHaveAName() {
        for ((tag, kind) in listOf(("tourism" to "attraction") to "attraction", ("natural" to "water") to "lake", ("aeroway" to "aerodrome") to "airfield"))
            assertEquals(kind, SearchAnswerParser.kindOf(tag.first, tag.second).first)
        val locale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals(Txt.s(Res.string.search_kind_place), SearchKinds.of("other", "clothes").label)
        } finally { java.util.Locale.setDefault(locale) }
    }
}
