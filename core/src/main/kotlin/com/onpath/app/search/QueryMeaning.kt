package com.onpath.app.search

import com.onpath.app.search.SearchText.Match

/**
 * What a typed text means, once for every list the search ranks ([SearchRanking.rank], the app's DiskIndex, online and kept
 * rows). The whole text counts, not single words of it (Chriss 2026-12-27):
 *  - A word for a kind („Bahnhof“, „Pizzeria“, „Seilbahn“) says what is looked for, not what it is called. A place of that
 *    kind has it, whatever its name („Meran“ is a station). A bus stop „Bahnhof Töll“ only says so in its name.
 *  - Only such words: the nearest places of the kind.
 *  - „Insel“, „See“, „Tal“, „Gletscher“ are such words only beside a name („Insel Helgoland“, [KindWords.beside]) and without another
 *    word for a kind („Hütte Bergsee“ is a hut); alone they are a name: Island is a country too, Isola a village.
 *  - The other words are the name, in any order, or a place it is at („Bahnhof Marling“, „Hütte bei Cortina“: [anchored]).
 */
class QueryMeaning(val tokens: List<String>) {
    private val n = tokens.size
    val full: String = tokens.joinToString(" ")

    /** Per word: the kind it names as a whole word, alone or with its neighbour („cable car“). */
    private val word: Array<KindWord?> = arrayOfNulls(n)
    /** The word is one for a kind with a typing mistake („Banhof“): a name that has it as typed goes first. */
    private val slip = BooleanArray(n)
    /** The word is one only beside a name ([KindWords.beside]). */
    private val landmark = BooleanArray(n)
    /** Per word: the kinds of the words it only begins (the word being typed). */
    private val begun: List<Set<String>>
    /** Joins the others („in“, „bei“, „della“): it may be missing. */
    private val joins: BooleanArray

    init {
        for (i in 0 until n) {
            if (i + 1 < n) KindWords.of(tokens[i] + " " + tokens[i + 1])?.let { word[i] = it; word[i + 1] = it }
            // „Kaffee und Kuchen“: one expression, the „und“ only joins
            if (word[i] == null && i + 2 < n && tokens[i + 1] in AND) KindWords.of(tokens[i] + " " + tokens[i + 2])?.let { word[i] = it; word[i + 2] = it }
            // „Meran S“ is its station; an „s“ alone is nothing yet, before a name a saint („S. Martino“)
            if (word[i] == null && (tokens[i].length > 1 || n > 1 && i == n - 1)) word[i] = KindWords.of(tokens[i])
        }
        begun = tokens.indices.map { if (word[it] == null && it == n - 1) KindWords.begunBy(tokens[it]) else emptySet() }
        for (i in 0 until n) if (word[i] == null && begun[i].isEmpty() && KindWords.beside(tokens[i]) == null) KindWords.near(tokens[i], n == 1)?.let { word[i] = it; slip[i] = true }
        if (word.all { it == null }) for (find in listOf(KindWords::beside, KindWords::nearBeside)) {
            val found = tokens.map(find)
            // beside a word that is the name
            if (word.any { it != null } || tokens.indices.none { found[it] == null && tokens[it] !in JOINS }) break
            for (i in 0 until n) found[i]?.let { word[i] = it; landmark[i] = true; slip[i] = KindWords.beside(tokens[i]) == null }
        }
        val some = tokens.indices.any { tokens[it] !in JOINS && word[it] == null } || tokens.indices.any { word[it] != null }
        joins = BooleanArray(n) { some && tokens[it] in JOINS }
    }

    /** The words that are the name: without those for a kind and those that join. */
    val rest: Set<String> = tokens.filterIndexed { i, _ -> word[i] == null && !joins[i] }.toSet()

    /** [name] (words of a place's name) without its own words for kinds is [rest]: „Bahnhof Marling“, „Marling“. */
    fun isCalled(name: List<String>): Boolean = rest.isNotEmpty() && rest.size < tokens.size && name.containsAll(rest) && name.all { it in rest || isExtra(it) }

    /** The only words for a kind are ones for an island, a lake, a mountain, a valley or a glacier beside the name („Insel Helgoland“, „Monte Rosa“). */
    private val beside = rest.isNotEmpty() && word.any { it != null } && word.indices.all { val w = word[it]; w == null || landmark[it] || w.landscape && "peak" in w.main }

    /** „Insel Helgoland“: a place of [kind] ([sortOf]) that [isCalled] „Helgoland“ is called as typed, as if its name had the word. */
    fun saidBeside(kind: String): Boolean = beside && word.any { it != null && kind in it.all }

    /** Nothing but words for a kind („Bahnhof“, „cable car“, „Hütte in der“): the nearest of them are meant. */
    val onlyKind: Boolean = n > 0 && (0 until n).all { word[it] != null || joins[it] } && word.any { it != null }

    /** [onlyKind], and spelled right: no town is meant. */
    val surelyKind: Boolean = onlyKind && slip.none { it }

    /** A word for one sort of a kind („Alm“, „Pizzeria“): the name says it, not the kind. */
    val narrow: Boolean = word.any { it != null && it.narrow > 0.0 }

    /** Such a word is also a usual part of names („Berg“, „Joch“, „Weg“): names with it stay beside the kind. */
    private val landscape = onlyKind && word.all { it == null || it.landscape }

    /** All kinds the words may mean: an unnamed place of them is a result too. */
    val kinds: Set<String> = (word.flatMap { it?.all.orEmpty() } + begun.flatten()).toSet()

    /** A word asks for a stop, an inn, a peak …: not only one of [KindWords.beside], which are parts of many names too („Val Gardena“). */
    val asksKind: Boolean = word.indices.any { word[it] != null && !landmark[it] } || begun.any { it.isNotEmpty() }

    /** The result of [judge]: [text] 0..~1.4 and the [tier] as in [SearchHit], 0 = only when nothing else fits
     *  („Seilbahn Kornmarkt“, a stop, where no lift has the name); [anchored]: some words name the place it is at. */
    class Fit(val text: Double, val tier: Int, val anchored: Boolean)

    /**
     * How a place of [kind] ([sortOf]) fits, or null. [match]: the [Match] of each word with the best word of its names; [named]: 2 = one
     * of its names is the text, 1 = one begins with it; [soCalled]: without words for kinds one of its names is the text's
     * ([rest]); [cuisine]: [cuisineOf] what it serves; [near]: words (bits) that name the town it is at; [country]: the match
     * with its country's name – it fits a word, but never finds the place alone.
     */
    fun judge(kind: String, near: Int = 0, cuisine: Int = 0, hasName: Boolean = true, named: () -> Int, soCalled: () -> Boolean, country: ((Int) -> Match)? = null, match: (Int) -> Match): Fit? {
        if (n == 0) return Fit(0.0, 1, false)
        if (!hasName && kind !in kinds) return null
        var sum = 0.0
        var count = 0
        var sure = true          // every word fits whole or is begun
        var exact = true         // every word stands so in the name
        var own = false
        var right = false        // it is of the kind that was typed
        var sort = false         // and that word is not a usual part of names („Piz“, „Passo“)
        var plain = 0.0          // of a wider kind, and its name does not say the narrower one („Pizzeria“)
        var other = false        // of another kind, and its name does not say the typed one
        var missing = 0          // words that only the town around says
        for (i in 0 until n) {
            val m = match(i)
            val w = word[i].takeUnless { slip[i] && m >= Match.PREFIX }
            if (w != null && slip[i]) sure = false
            var s = m.score
            // its name says the word; „Burg“ inside a word is a town's („RothenburgMuseum“), not a castle
            val says = m >= (if (slip[i]) Match.FAR else if (tokens[i] in WHOLE) Match.EXACT else if (tokens[i] in INNER_NOT) Match.PREFIX else Match.INFIX)
            if (m != Match.EXACT) exact = false
            if (w != null) {
                when {
                    kind in w.main || kind in w.named && (says || w.cuisine and cuisine != 0) -> {
                        s = if (kind in w.main) 1.0 else SAYS_KIND; right = true; if (!w.landscape) sort = true
                        if (!says && w.cuisine and cuisine == 0 && (w.standIns.isEmpty() || kind in w.standIns)) plain = maxOf(plain, w.narrow)
                    }
                    // only a kind: a name never finds it by a mistake or a piece inside a word („Fähre“ is no „Fahrradladen“,
                    // „Burg“ no „RothenburgMuseum“)
                    onlyKind && m != Match.NONE && (m < Match.PREFIX || tokens[i] in WHOLE && !says) -> return null
                    kind in w.named -> { s = maxOf(s, KIND_SCORE); if (m < Match.PREFIX) sure = false }
                    // not of the kind, and its name does not say it: a word that only looks like it says nothing („Fähre“ is no „Favre“);
                    // for an island only a goal called so without the word: the village „Helgoland“, no „Mainaustraße“, no „Bella Pizza“
                    !says && (m < Match.INFIX || tokens[i] in WHOLE) -> { if (onlyKind || landmark[i] && !(kind in SearchRanking.EXACT_NAME_LEADS && soCalled())) return null; s = UNSAID_KIND; other = true }
                }
            } else if (s < BEGUN_KIND && kind in begun[i]) { s = BEGUN_KIND; own = true }
            if (s > 0.0 && (w == null || right)) own = true
            if (s < Match.PREFIX.score && country != null) s = maxOf(s, country(i).score.takeIf { it >= Match.PREFIX.score } ?: 0.0)
            if (s < Match.PREFIX.score && near and (1 shl i) != 0) { s = AT_TOWN; missing++ }
            // beside a town every word is said to its end, only the last one may still be typed
            else if (near != 0 && w == null && m == Match.PREFIX && i < n - 1) sure = false
            if (s == 0.0) { if (joins[i]) continue; return null }
            if (s < Match.PREFIX.score) sure = false
            sum += s; count++
        }
        if (count == 0 || !own && !onlyKind) return null
        var text = sum / count
        val named = named()
        if (onlyKind) {
            if (surelyKind && named == 2 && kind in SearchRanking.EXACT_NAME_LEADS) return Fit(text, 2, false) // „Burg“: a village, but no more than a castle
            text -= plain
            if ((landscape || n > 1) && named > 0) text += NAME_BEGINS // „Cascata del“ is still being typed
            if (!hasName && kind in NAMED_KINDS) text -= PLAIN
            return Fit(text, if (if (surelyKind) right || landscape && sure else sure) 2 else 1, false)
        }
        // the town alone finds nothing: the place has another word, or is of the kind
        if (missing > 0 && !right && missing >= count) return null
        if (right) text += if (sort) RIGHT_KIND else NAME_BEGINS
        text -= plain
        if (right && soCalled()) text += SO_CALLED
        if (!hasName && kind in NAMED_KINDS) text -= PLAIN
        if (missing > 0 && !sure) text -= PLAIN // „Rifuio Nuvolau“: the hut of that name before the one beside the peak
        if (other) return Fit(text, 0, missing > 0)
        return when {
            // goals called as typed lead; a shop of that name does not jump ahead of nearer ones (owner's „Olive“, 2026-11-28)
            // a word for a kind says what is looked for: a waterfall called „Meraner Hütte“ does not lead „Meraner Hütte“
            // – beside „Insel“ or „See“ first the island called so, with or without that word, and a town that has the word in its name
            // („Zell am See“), then the other goals called so: the landing „Isola Bella“ (captain 2026-12-30; the same rule in the
            // search service, byGroup in tools/search-trial/src/search.js)
            named == 2 && kind in SearchRanking.EXACT_NAME_LEADS && (right || word.indices.all { word[it] == null || slip[it] || landmark[it] && kind == "place" }) -> Fit(text + NAMED_SO, 3, false)
            right && beside && soCalled() -> Fit(text + NAME_BEGINS, 3, false)
            beside && named == 2 && kind in SearchRanking.EXACT_NAME_LEADS -> Fit(text + NAMED_SO, 2, false)
            named > 0 || exact && n > 1 -> Fit(text + NAME_BEGINS, 2, missing > 0)
            else -> Fit(text, if (sure) 2 else 1, missing > 0)
        }
    }

    /** Runs of words that may name a town, a peak or a pass the place is at: their bits and their text; never the whole question. No name
     * has more than [NAME_WORDS] words: every run of a pasted mail was hundreds of MB. */
    val towns: List<Pair<Int, String>> = if (n < 2) emptyList() else (0 until n).flatMap { from -> (from until minOf(n, from + NAME_WORDS)).mapNotNull { to ->
        val run = from..to
        // a town's name may begin with a joining word („Café Les Houches“), never end with one
        if (to - from + 1 == n || joins[from] && (from == 0 || to == from) || joins[to] || run.all { word[it] != null } || (tokens[from].length < 3 && from == to)) null
        else run.fold(0) { bits, i -> bits or (1 shl i) } to tokens.subList(from, to + 1).joinToString(" ")
    } }

    /**
     * Most of what was typed (its letters, without words for a kind) is in the names of [p]: „STF Såmmarlappa Fjällstuga“ is the
     * hut Såmmarlappa, „Hintere Krottnealpe“ the Hintere Krottenalm – „Huntloser Moor“ is not the town Moor, nor
     * „Burg Kinshasa Hilden“ the city: a town of which only the name fits is where it would be, not what was typed.
     */
    fun mostly(p: Place): Boolean {
        if (SearchMerge.isTown(p)) return false
        val asked = tokens.filterIndexed { i, t -> t.length > 2 && !joins[i] && (word[i] == null || landmark[i]) }.distinct()
        val names = (listOfNotNull(p.name, p.town) + p.alt).flatMap { SearchText.tokens(it) }.filter { it.length > 2 }
        if (p.exact == true && names.isNotEmpty() && names.none { n -> n.any { it in 'a'..'z' } }) return true // another script: only the service can read it
        val found = asked.sumOf { q ->
            if (names.any { SearchText.nearly(q, it) }) q.length
            else names.filter { t -> t.length > 5 && (-1..1).any { SearchText.nearly(q.take(t.length + it), t) } }.maxOfOrNull { minOf(it.length, q.length) } ?: 0
        }
        return 2 * found > asked.sumOf { it.length }
    }

    /**
     * The whole name of [p] was typed, typing mistakes allowed, whatever stands around it: „Naturschutzgebiet Hutnloser Moor“ is
     * the Huntloser Moor. Not a town (see [mostly]) and not a short name („Alm“).
     */
    fun wholeNameTyped(p: Place): Boolean {
        if (SearchMerge.isTown(p)) return false
        return (listOfNotNull(p.name) + p.alt).any { n ->
            val words = SearchText.tokens(n)
            words.sumOf { it.length } >= WHOLE_NAME && words.all { w -> tokens.any { SearchText.nearly(it, w) } }
        }
    }

    companion object {
        private const val WHOLE_NAME = 8
        private const val NAME_WORDS = 12
        /** A place of a wider kind than typed, or whose name alone has the word. */
        const val KIND_SCORE = 0.7
        /** A place of a wider kind whose name says the typed one („Sauerlandhütte“, a shelter). */
        const val SAYS_KIND = 0.92
        const val BEGUN_KIND = 0.85
        const val UNSAID_KIND = 0.3
        const val AT_TOWN = 0.8
        const val SO_CALLED = 0.2
        const val NAMED_SO = 0.35
        const val NAME_BEGINS = 0.15
        const val RIGHT_KIND = 0.25
        const val PLAIN = 0.15

        /** Kinds whose places have a name: one without comes after them. */
        private val NAMED_KINDS = setOf("hut", "restaurant", "cafe", "bar", "hotel", "guest_house", "hostel", "castle", "peak", "camping", "museum", "lift")

        /** A word of a name that says its kind or only joins the others: the name is said without it. */
        fun isExtra(word: String) = word in JOINS || KindWords.of(word) != null || KindWords.beside(word) != null

        /** The kind that words name: an island is a place, a glacier, a valley and a hill one of „other“ ([SearchAnswerParser.kindOf]). */
        fun sortOf(kind: String, sub: String?): String = when {
            kind == "place" && sub == "island" || kind == "other" && (sub == "glacier" || sub == "valley") -> sub
            kind == "other" && (sub == "hill" || sub == "ridge") -> "peak"
            else -> kind
        }

        /** Words for a kind that inside another word are part of a name, not the kind. */
        private val INNER_NOT = setOf("burg", "burgen")
        /** Such a word also begins others that say nothing of the kind („Fahrenholzstraße“ is no „Fähre“). */
        private val WHOLE = setOf("fahre")
        private val AND = setOf("und", "and", "e", "et")

        private val JOINS = ("in im am an der die das den dem von vom bei beim zu zum zur nahe near at the of to la le lo il les de du des et e di del della delle dei al alla " +
            "und and l d").split(" ").toSet()

        /** How far from a town (a peak, a pass) a place is still „at“ it, in metres; 0 = [kind] is nothing to be at. */
        fun reach(kind: String, sub: String?): Double = when (kind) {
            "place" -> when (sub) { "city" -> 9_000.0; "town" -> 5_000.0; "village", "municipality" -> 3_500.0; "locality", "isolated_dwelling" -> 1_000.0; else -> 2_000.0 }
            "peak", "saddle" -> 2_500.0
            else -> 0.0
        }
    }
}

/** A word that names a kind. [main]: what it means; [named]: these too when their name says it. [narrow]: what a place of
 *  [main] loses whose name does not say the word: it may be another sort; with [standIns] only these lose it – they answer
 *  where the installed map does not know the kind yet („Tram“ on a map built before the tram stops). [cuisine]: what is served says it as well. */
class KindWord(val main: Set<String>, val named: Set<String>, val narrow: Double, val landscape: Boolean, val cuisine: Int, val standIns: Set<String> = emptySet()) { val all get() = main + named }

/** The words for kinds in German, English, Italian and French ([SearchText.normalize]d). */
object KindWords {
    private val words = HashMap<String, KindWord>()

    private fun add(main: String, text: String, named: String = "", narrow: Double = 0.0, landscape: Boolean = false, cuisine: Int = 0, standIns: String = "") {
        fun set(s: String) = s.split(' ').filter { it.isNotEmpty() }.toSet()
        for (w in text.split(',')) {
            val k = SearchText.normalize(w)
            val o = words[k]
            words[k] = KindWord(o?.main.orEmpty() + set(main), o?.named.orEmpty() + set(named), narrow, landscape, cuisine, set(standIns))
        }
    }

    init {
        add("train", "bahnhof, bahnhöfe, bhf, zug, s-bahn, s, train, train station, railway station, stazione, stazione ferroviaria, treno, gare, station, " +
            "u-bahn, u bahn, ubahn, metro, subway")
        add("train", "bahn", named = "lift") // „Sunnegga Bahn“ is the lift there
        add("train", "hauptbahnhof, hbf", narrow = 0.3) // the station called so first (search service 3ff467b97)
        add("tram train bus", "tram, trams, straßenbahn, straßenbahnhaltestelle, tramway, tram stop, tramhaltestelle", narrow = 0.2, standIns = "train bus")
        add("train bus", "postaja")
        add("train", "železniška postaja")
        add("bus tram train", "öffis, öpnv, nahverkehr, public transport")
        add("bus", "avtobusna postaja")
        add("lift", "seilbahn, seilbahnen, bergbahn, bergbahnen, gondel, gondelbahn, kabinenbahn, luftseilbahn, umlaufbahn, lift, lifte, skilift, " +
            "funivia, cabinovia, telecabina, ovovia, funicolare, cable car, cableway, gondola, ropeway, aerialway, téléphérique, télécabine, žičnica")
        add("lift", "sessellift, sesselbahn, korblift, seggiovia, chairlift, chair lift, télésiège, standseilbahn, funicular, sedežnica", narrow = 0.07)
        add("lift", "bergstation, talstation, mittelstation, stazione a monte, stazione a valle", narrow = 0.15)
        add("ferry", "fähre, fähren, fähranleger, fähranlegestelle, schiffsanleger, schiffsanlegestelle, bootsanleger, anleger, anlegestelle, ferry, ferry terminal, ferry landing, traghetto, traghetti, imbarcadero")
        add("bus tram", "bus, bushaltestelle, bushaltestellen, haltestelle, haltestellen, busbahnhof, bus stop, bus station, stop, fermata, fermata autobus, autobus, arrêt, arrêt de bus")
        add("hut", "hütte, hütten, berghütte, berghütten, alpenhütte, schutzhütte, schutzhaus, hut, huts, mountain hut, alpine hut, rifugio, rifugi, refuge, cabane, koča", named = "bivouac shelter restaurant guest_house hostel")
        add("hut", "alm, almen, alpe, alp, malga, malghe, baita, jausenstation, almhütte", named = "restaurant guest_house cafe bar bivouac shelter", narrow = 0.15)
        add("bivouac", "biwak, biwakschachtel, bivacco, bivacchi, bivouac, wilderness hut", named = "hut shelter")
        add("shelter", "unterstand, unterstände, shelter, wetterschutz, riparo, abri", named = "bivouac")
        add("via_ferrata", "klettersteig, klettersteige, via ferrata, vie ferrate, ferrata, eisenweg")
        add("rescue", "rettungspunkt, rettungspunkte, notrufsäule, notrufsäulen, notruf, rescue point, emergency phone, sos")
        add("viewpoint", "aussicht, aussichtsturm, observation tower, aussichtspunkt, aussichtspunkte, viewpoint, view point, view, lookout, belvedere, panorama, punto panoramico, point de vue", named = "peak restaurant")
        add("water", "wasser, trinkwasser, trinkbrunnen, brunnen, wasserstelle, water, drinking water, water fountain, fountain, acqua, acqua potabile, fontana, fontanella, eau, eau potable, fontaine", named = "spring")
        add("spring", "quelle, quellen, spring, sorgente, fonte, source", named = "water")
        add("waterfall", "wasserfall, wasserfälle, waterfall, waterfalls, cascata, cascate, cascade", named = "viewpoint")
        add("cave", "höhle, höhlen, cave, grotta, grotte, caverna")
        add("peak", "gipfel, peak, summit, sommet, vetta")
        add("peak", "berg, cima, monte, mont, piz, mountain", landscape = true)
        add("saddle", "pass, passo, joch, sattel, saddle, forcella, col, bocchetta, scharte, mountain pass", landscape = true)
        add("parking", "parkplatz, parkplätze, parken, wanderparkplatz, parking, car park, parking lot, parcheggio, parcheggi")
        add("restaurant", "restaurant, restaurants, ristorante, ristoranti, essen, food", named = "cafe bar fast_food hotel guest_house hut")
        add("restaurant", "gasthof, gasthaus, wirtshaus, berggasthof, berggasthaus, trattoria, osteria, inn, auberge, buschenschank", named = "cafe bar hotel guest_house hut", narrow = 0.15)
        add("restaurant", "pizzeria, pizza", named = "fast_food cafe bar", narrow = 0.15, cuisine = PIZZA)
        add("restaurant cafe hut fast_food", "einkehr, einkehren, jause, essen gehen, was essen, etwas essen, place to eat", named = "guest_house hotel bar")
        add("restaurant", "gostilna, gostišče", named = "guest_house hotel cafe bar", narrow = 0.15)
        add("fast_food", "imbiss, fast food, snack, snackbar", named = "restaurant cafe")
        add("cafe", "cafe, kaffee, coffee, caffè, café, kaffee kuchen", named = "bar restaurant shop")
        add("cafe", "eisdiele, eiscafe, gelateria, ice cream, konditorei", named = "shop fast_food", narrow = 0.15, cuisine = ICE)
        add("bar", "bar, pub, kneipe", named = "cafe restaurant")
        add("bar", "biergarten, beer garden", named = "restaurant cafe hotel guest_house", narrow = 0.3) // moves bars back, does not drop them
        add("camping", "camping, campingplatz, campingplätze, zeltplatz, zelt, campsite, camp site, campground, campeggio")
        add("hotel", "hotel, hotels, motel, albergo, alberghi", named = "guest_house hostel")
        add("hotel guest_house hostel", "unterkunft, unterkünfte, übernachtung, übernachten, lodging, accommodation, alloggio")
        add("guest_house", "pension, gästehaus, ferienhof, b&b, bed and breakfast, guesthouse, guest house, garni, pensione, affittacamere", named = "hotel")
        add("hostel", "hostel, jugendherberge, herberge, ostello, youth hostel", named = "hut")
        add("castle", "burg, schloss, castello, castel, château", named = "ruins museum hotel", narrow = 0.15)
        add("castle", "castle, burgen, schlösser, festung, fortezza", named = "ruins museum")
        add("ruins", "ruine, burgruine, ruins, rovine, ruderi", named = "castle", )
        add("church chapel", "kirche, kirchen, church, chiesa, église, kloster")
        // the church called so first: „Dom“ in Köln is the Kölner Dom, not the next church (user-eye test 2026-12-27)
        add("church chapel", "dom, duomo, münster, kathedrale, cathedral, cattedrale", narrow = 0.3)
        add("chapel", "kapelle, chapel, cappella, chapelle", named = "church", narrow = 0.15)
        add("toilets", "wc, toilette, toiletten, toilet, toilets, klo, bagno, bagni, restroom, public toilet")
        add("museum", "museum, museen, museo, musée")
        add("trail", "weg, steig, trail, sentiero, wanderweg", landscape = true)
        add("shop", "supermarkt, supermarkets, supermarket, supermercato, laden, geschäft, lebensmittel, shop, negozio, alimentari, grocery", named = "store")
        add("shop", "bäckerei, bäcker, bakery, panificio, boulangerie", named = "cafe store", narrow = 0.15)
        add("bike_shop", "fahrrad, fahrradladen, fahrradwerkstatt, radwerkstatt, radladen, bike, bike shop, bici, noleggio bici")
        add("charging", "ladestation, charging, charging station")
        add("airfield", "flughafen, airport, aéroport, aeroporto, aeropuerto, lufthavn, flygplats, lotnisko, letiste, letisko") // the search service's list (kinds.js)
        add("info", "info, tourismusbüro, touristinfo, tourist information, information, tourismusverein")
        add("picnic", "rastplatz, picknick, picknickplatz, picnic, area picnic")
    }

    const val PIZZA = 1
    const val ICE = 2

    /** What is served, as far as a typed word asks for it: [PIZZA], [ICE] (OpenStreetMap's cuisine). */
    fun cuisineOf(cuisine: String?): Int = if (cuisine == null) 0 else (if ("pizza" in cuisine) PIZZA else 0) or (if ("ice_cream" in cuisine) ICE else 0)

    fun of(word: String): KindWord? = words[word]

    /** Words for a kind only beside a name („Insel Helgoland“); the same list as the search service's (tools/search-trial/src/kinds.js). */
    private val besideWords: Map<String, KindWord> = mapOf(
        "island" to "insel, inseln, eiland, island, isle, islet, isola, isole, île, îles, isla, islas, ilha, ilhas",
        "lake" to "see, bergsee, stausee, weiher, lake, lago, laghetto, lac, jezero",
        "valley" to "tal, valley, val, valle, vallée",
        "glacier" to "gletscher, ferner, glacier, ghiacciaio, vedretta, glaciar",
        "peak" to "mount, montagna, montagne, pico",
    ).flatMap { (kind, list) -> list.split(',').map { SearchText.normalize(it) to KindWord(setOf(kind), emptySet(), 0.0, landscape = true, cuisine = 0) } }.toMap()

    fun beside(word: String): KindWord? = besideWords[word]

    /** As [near] for the words of [beside], from 5 letters. */
    fun nearBeside(q: String): KindWord? = if (q.length < 5 || q in REAL_WORDS) null
        else besideWords.keys.filter { it.length >= 5 && SearchText.osaAtMostOne(q, it) }.minOrNull()?.let { besideWords[it] }

    /** The kinds of the words that [q] (4+ letters) only begins. */
    fun begunBy(q: String): Set<String> = if (q.length < 4) emptySet() else words.filterKeys { ' ' !in it && it.startsWith(q) }.values.flatMap { it.main }.toSet()

    /**
     * Real words one letter from a word for a kind: never its typing mistake (the online search's „Mountain“ as „Fountain“).
     * A word for a kind itself never gets here ([QueryMeaning] takes it as typed): „mountain“, „fountain“, „hütten“, „trail“.
     */
    private val REAL_WORDS = ("ponte ponti conte baden faden alpen sasso butte steil malta basta plage moste mente monde " +
        "hotte halle stelle porte forte fonts rouge " +
        "hohe hohl hole ohle steg rain rail aqua baia life lite sack tran muse mala paso reno font lade fahr rune runs tail ruin mone alme irland ville walle").split(' ').map { SearchText.normalize(it) }.toSet()

    /** The word (5+ letters) that [q] is but for one typing mistake. Not two: a „Kidergarten“ is no „Biergarten“. With 4 letters
     * only beside other words („Hüte Europahütte“), [alone] „Hotl“ is still being typed. */
    fun near(q: String, alone: Boolean = true): KindWord? = if (q.length < (if (alone) 5 else 4) || q in REAL_WORDS) null
        else words.keys.filter { it.length >= 5 && ' ' !in it && SearchText.osaAtMostOne(q, it) }.minOrNull()?.let { words[it] }
}
