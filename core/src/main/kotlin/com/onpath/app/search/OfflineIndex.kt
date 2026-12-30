package com.onpath.app.search

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.onpath.app.data.DataNames
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.poi.Poi
import com.onpath.app.routing.GeoPoint
import java.io.File
import java.io.InputStreamReader
import kotlin.math.ln

/** What the user asked for and where they are looking. */
data class SearchQuery(
    val text: String,
    val category: SearchKinds.Category? = null,
    /** Reference for distances: the position if known, else the map centre. */
    val refLat: Double,
    val refLon: Double,
    /** Current planned route line (for "near your route"), or null. */
    val route: List<GeoPoint>? = null,
    val limit: Int = 60,
)

/**
 * One ranked result. [tier]: 3 = whole name equals the query, 2 = name/words start with it, 1 = other match.
 * [score]: text match, kind boost, minus distance (higher = better); see [SearchRanking.ORDER].
 * [people]: how many live there, for a town the [TownList] knows; else 0. [part]: only some of the typed words fit (a street
 * for „Restaurant Olive Hilden“ by „Olive“ alone); it goes below every full match and waits for the online
 * search ([com.onpath.app.ui.search.SearchState]).
 */
data class SearchHit(val place: Place, val score: Double, val tier: Int, val distanceM: Double, val nearRoute: Boolean, val people: Int = 0, val part: Boolean = false,
                     /** The name of the town, peak or pass the hit was found at („Kirche Marling“: Marling), or null. */
                     val via: String? = null)

/**
 * In-memory offline search index over one map folder: POIs (pois.geojson), peaks/passes and place names
 * (base.pmtiles, cached), trail names (trailnames.geojson, t = "n"; without it: layer "trailnames" of
 * overlays.pmtiles). Missing files just mean fewer results. The app uses [DiskIndex] (same answers, kept on disk);
 * this one is the reference it is tested against, and the readers / helpers here are shared.
 */
class OfflineIndex(val entries: List<Entry>, override val signature: String = "") : PlaceIndex {

    /** [country]: the words of its country's names – they fit a typed word, but never find the place alone. */
    class Entry(val place: Place, val words: Array<String>, val fullNames: Array<String>, val country: List<String> = emptyList()) {
        constructor(place: Place) : this(
            place,
            place.names.flatMap { SearchText.tokens(it) }.distinct().toTypedArray(),
            SearchText.fullNames(place.names).toTypedArray(),
        )
    }

    override val size: Int get() = entries.size

    override fun search(q: SearchQuery, addresses: List<AddressHit>): List<SearchHit> = SearchRanking.rank(entries, q, addresses)

    override fun place(id: String): Place? = entries.firstOrNull { it.place.id == id }?.place

    override fun placesIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, kinds: Set<String>): List<Place> =
        entries.map { it.place }.filter {
            it.source != Place.Source.TRAIL && it.name != null && it.kind in kinds && it.lat in minLat..maxLat && it.lon in minLon..maxLon
        }

    companion object {
        const val POIS = "pois.geojson"
        const val TRAILS = "trailnames.geojson"
        const val BASE = "base.pmtiles"
        const val OVERLAYS = DataNames.OVERLAYS
        private const val CACHE = "search-places-v2.tsv"

        /** Changes when any of the source files changes (size + modification time). */
        fun signature(dataDir: File): String = listOf(POIS, TRAILS, BASE, OVERLAYS).joinToString(";") { n ->
            val f = File(dataDir, n); if (f.isFile) "$n:${f.length()}:${f.lastModified()}" else "$n:-"
        }

        /** Builds the index; never throws (a broken file is skipped and logged). Call off the main thread. */
        fun load(dataDir: File, cacheDir: File, sig: String = signature(dataDir)): OfflineIndex {
            val places = ArrayList<Place>()
            safe("pois") { places += readPois(File(dataDir, POIS)) }
            safe("trails") {
                val geojson = File(dataDir, TRAILS)
                places += if (geojson.isFile) readTrails(geojson) else readTrailsFromTiles(File(dataDir, OVERLAYS))
            }
            safe("base") { places += baseMapPlaces(File(dataDir, BASE), cacheDir).map { it.toPlace() } }
            return OfflineIndex(places.map { Entry(it) }, sig)
        }

        private inline fun safe(what: String, block: () -> Unit) {
            try { block() } catch (e: Throwable) { Problems.warn("search", "Search index: $what skipped (file unreadable)", e) }
        }

        /** A base-map peak / place as a search [Place]. */
        fun placeOf(i: BaseMapPlaces.Item) = i.toPlace()

        private fun BaseMapPlaces.Item.toPlace() = Place(
            id = "m:$kind:${"%.5f".format(java.util.Locale.ROOT, lat)},${"%.5f".format(java.util.Locale.ROOT, lon)}",
            name = name, kind = kind, lat = lat, lon = lon, ele = ele, sub = sub, source = Place.Source.MAP, alt = alt, second = second,
        )

        /** Peaks + places from the base map, cached in [cacheDir] (keyed by size + mtime of base.pmtiles and the app's language). */
        fun baseMapPlaces(base: File, cacheDir: File): List<BaseMapPlaces.Item> {
            if (!base.isFile) return emptyList()
            val key = "${base.length()}:${base.lastModified()}:${com.onpath.strings.Txt.language()}"
            val cache = File(cacheDir, CACHE)
            if (cache.isFile) try {
                val lines = cache.readLines()
                if (lines.firstOrNull() == key) return lines.drop(1).mapNotNull { parseCacheLine(it) }
            } catch (e: Exception) { Problems.warn("search", "Search place cache unreadable; reading the base map again", e) }
            val items = BaseMapPlaces.read(base)
            try {
                cacheDir.mkdirs()
                val tmp = File(cacheDir, "$CACHE.tmp")
                tmp.bufferedWriter().use { w ->
                    w.write(key); w.write("\n")
                    for (it in items) { w.write(cacheLine(it)); w.write("\n") }
                }
                // plain rename (also compiled for the web planner: TeaVM has no File.toPath, so not data/AtomicFiles)
                if (!tmp.renameTo(cache)) Problems.warn("search", "Search place cache not saved (rename failed); rebuilt on next start")
            } catch (e: Exception) { Problems.warn("search", "Search place cache not written; rebuilt on next start", e) }
            return items
        }

        private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('|', '/')

        fun cacheLine(i: BaseMapPlaces.Item) = listOf(i.kind, i.sub ?: "", i.lat.toString(), i.lon.toString(),
            i.ele?.toString() ?: "", clean(i.name), i.alt.joinToString("|") { clean(it) }, i.second?.let(::clean) ?: "").joinToString("\t")

        fun parseCacheLine(l: String): BaseMapPlaces.Item? {
            val p = l.split('\t')
            if (p.size < 7) return null
            return BaseMapPlaces.Item(p[5], p[6].split('|').filter { it.isNotEmpty() }, p[0], p[1].ifEmpty { null },
                p[2].toDoubleOrNull() ?: return null, p[3].toDoubleOrNull() ?: return null, p[4].toIntOrNull(), p.getOrNull(7)?.ifEmpty { null })
        }

        // ---------------- GeoJSON (streaming, tolerant) ----------------

        fun readPois(f: File): List<Place> = readPoisGrouped(f) { _, _ -> Unit }[Unit].orEmpty()

        /**
         * POIs per group: [group] maps a point to its group (the map area owning it) or null (left out; its properties
         * are skipped unread when the geometry comes first, as in our files – a scan for a few areas stays cheap).
         */
        fun <K : Any> readPoisGrouped(f: File, group: (Double, Double) -> K?): Map<K, List<Place>> {
            if (!f.isFile) return emptyMap()
            val out = HashMap<K, ArrayList<Place>>()
            readFeatures(f, keepPoint = { lat, lon -> group(lat, lon) != null }) { type, coords, props ->
                if (type != "Point") return@readFeatures
                val c = coords as? List<*> ?: return@readFeatures
                val lon = (c.getOrNull(0) as? Double) ?: return@readFeatures
                val lat = (c.getOrNull(1) as? Double) ?: return@readFeatures
                val k = group(lat, lon) ?: return@readFeatures
                Poi.fromProperties(props, lat, lon)?.let { out.getOrPut(k) { ArrayList() } += Place.fromPoi(it) }
            }
            return out
        }

        /** Trail names from a format-2 overlays.pmtiles (layer "trailnames"), merged like [readTrails]. */
        fun readTrailsFromTiles(f: File): List<Place> {
            if (!f.isFile) return emptyList()
            return mergeTrailParts(BaseMapPlaces.readTrailNames(f).map { TrailPart(it) })
        }

        data class TrailPart(val name: String, val lat: Double, val lon: Double, val len: Double, val alt: List<String> = emptyList(), val second: String? = null) {
            constructor(t: BaseMapPlaces.TrailName) : this(t.name, t.lat, t.lon, t.len, t.alt, t.second)
        }

        /** Trail names (t = "n"): one entry per name and area (parts within 2 km merge), placed mid-trail. */
        fun readTrails(f: File): List<Place> = mergeTrailParts(readTrailPartsGrouped(f) { _, _ -> Unit }[Unit].orEmpty())

        /** Unmerged trail pieces of trailnames.geojson per group of their middle point (null = left out). */
        fun <K : Any> readTrailPartsGrouped(f: File, group: (Double, Double) -> K?): Map<K, List<TrailPart>> {
            if (!f.isFile) return emptyMap()
            val out = HashMap<K, ArrayList<TrailPart>>()
            readFeatures(f) { type, coords, props ->
                if (type != "LineString" || props["t"] != "n") return@readFeatures
                val names = PlaceNames.of(props) ?: return@readFeatures
                val pts = (coords as? List<*>)?.mapNotNull { p -> (p as? List<*>)?.let { (it.getOrNull(1) as? Double) to (it.getOrNull(0) as? Double) } }
                    ?.filter { it.first != null && it.second != null } ?: return@readFeatures
                if (pts.isEmpty()) return@readFeatures
                val mid = pts[pts.size / 2]
                val k = group(mid.first!!, mid.second!!) ?: return@readFeatures
                out.getOrPut(k) { ArrayList() } += TrailPart(names.shown, mid.first!!, mid.second!!, (props["len"] as? Double) ?: 0.0, PlaceNames.others(props, names), names.second)
            }
            return out
        }

        /** Longest piece first; a piece within 2 km of a kept piece of the same name is dropped. Pure, unit-tested. */
        fun mergeTrailParts(parts: List<TrailPart>): List<Place> = mergeTrailIndices(parts).mapIndexed { k, i ->
            val p = parts[i]
            Place("t:$k", p.name, "trail", p.lat, p.lon, source = Place.Source.TRAIL, alt = p.alt, second = p.second)
        }

        /** [mergeTrailParts] as the indices (into [parts]) of the kept pieces, in result order. */
        fun mergeTrailIndices(parts: List<TrailPart>): List<Int> {
            val kept = HashMap<String, MutableList<TrailPart>>()
            val out = ArrayList<Int>()
            for (i in parts.indices.sortedByDescending { parts[it].len }) {
                val p = parts[i]
                val list = kept.getOrPut(SearchText.normalize(p.name)) { ArrayList() }
                if (list.any { Geo.distance(it.lat, it.lon, p.lat, p.lon) < 2000.0 }) continue
                list += p
                out += i
            }
            return out
        }

        /**
         * Streams the features of a GeoJSON file. [keepPoint]: a Point whose position it rejects is skipped – its
         * properties are not parsed when the geometry came first.
         */
        private fun readFeatures(f: File, keepPoint: ((Double, Double) -> Boolean)? = null,
                                 onFeature: (String?, Any?, Map<String, Any?>) -> Unit) {
            JsonReader(InputStreamReader(f.inputStream().buffered(1 shl 16), Charsets.UTF_8)).use { r ->
                r.isLenient = true
                r.beginObject()
                while (r.hasNext()) {
                    if (r.nextName() != "features") { r.skipValue(); continue }
                    r.beginArray()
                    while (r.hasNext()) {
                        var type: String? = null; var coords: Any? = null; var props: Map<String, Any?> = emptyMap()
                        var skip = false
                        fun rejected(): Boolean {
                            if (keepPoint == null || type != "Point") return false
                            val c = coords as? List<*> ?: return false
                            val lon = c.getOrNull(0) as? Double ?: return false
                            val lat = c.getOrNull(1) as? Double ?: return false
                            return !keepPoint(lat, lon)
                        }
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "geometry" -> {
                                    if (r.peek() == JsonToken.NULL) { r.nextNull(); continue }
                                    r.beginObject()
                                    while (r.hasNext()) when (r.nextName()) {
                                        "type" -> type = r.nextString()
                                        "coordinates" -> coords = readValue(r)
                                        else -> r.skipValue()
                                    }
                                    r.endObject()
                                }
                                "properties" -> {
                                    if (!skip && rejected()) skip = true
                                    if (skip) { r.skipValue(); continue }
                                    @Suppress("UNCHECKED_CAST")
                                    props = (readValue(r) as? Map<String, Any?>) ?: emptyMap()
                                }
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                        if (!skip) onFeature(type, coords, props)
                    }
                    r.endArray()
                }
            }
        }

        private fun readValue(r: JsonReader): Any? = when (r.peek()) {
            JsonToken.BEGIN_ARRAY -> { val l = ArrayList<Any?>(); r.beginArray(); while (r.hasNext()) l += readValue(r); r.endArray(); l }
            JsonToken.BEGIN_OBJECT -> { val m = HashMap<String, Any?>(); r.beginObject(); while (r.hasNext()) m[r.nextName()] = readValue(r); r.endObject(); m }
            JsonToken.NUMBER -> r.nextDouble()
            JsonToken.BOOLEAN -> r.nextBoolean()
            JsonToken.NULL -> { r.nextNull(); null }
            else -> r.nextString()
        }
    }
}

/** Matching and ranking (pure, unit-tested). */
object SearchRanking {
    /** A result within this distance of the planned line is "near your route". */
    const val NEAR_ROUTE_M = 1000.0
    /** Score points for "near your route" – as much as ~6 km less distance; never lifts a result over a better tier. */
    const val NEAR_ROUTE_BONUS = 20.0
    /** An online result ranks this much below an offline one that matches as well (the offline copy has more details). */
    const val ONLINE_PENALTY = 5.0
    /** Online results whose town is named in the query ("via Roma 3 Bolzano"), as in [OnlineRanking]. */
    const val QUERY_TOWN_BONUS = 30.0

    /**
     * The one order of the mixed result list (owner: one list, best first – no blocks per source):
     * the hits with every typed word before those with a part of them, then how well the text matches (tier), then the
     * score (text, kind, distance to the position / map centre, near the route) – never where a hit comes from or when it came.
     */
    val ORDER: Comparator<SearchHit> = compareBy<SearchHit> { it.part }.thenByDescending { it.tier }
        .thenByDescending { it.score + if (it.nearRoute) NEAR_ROUTE_BONUS else 0.0 }

    /** How [e] fits the typed text ([QueryMeaning.judge]), or null. [near]: the typed words that name the town it is at. */
    fun textMatch(meaning: QueryMeaning, e: OfflineIndex.Entry, near: Int = 0): QueryMeaning.Fit? = meaning.judge(
        QueryMeaning.sortOf(e.place.kind, e.place.sub), near, KindWords.cuisineOf(e.place.poi?.cuisine), e.place.name != null,
        named = { if (e.fullNames.any { it == meaning.full || oneSlipFrom(meaning.tokens, it) }) 2 else if (e.fullNames.any { it.startsWith(meaning.full) }) 1 else 0 },
        soCalled = { e.fullNames.any { meaning.isCalled(it.split(' ')) } },
        country = if (e.country.isEmpty()) null else { i -> val q = meaning.tokens[i]
            if (q in e.country) SearchText.Match.EXACT else if (e.country.any { it.startsWith(q) }) SearchText.Match.PREFIX else SearchText.Match.NONE },
        match = { i -> var best = SearchText.Match.NONE
            for (w in e.words) { val m = SearchText.matchWord(meaning.tokens[i], w); if (m > best) best = m; if (m == SearchText.Match.EXACT) break }
            best },
    )

    /** A whole name [full] is the typed [tokens] but for one typing mistake in one word of [SLIP_NAME]+ letters („Matterhrn“). */
    fun oneSlipFrom(tokens: List<String>, full: String): Boolean {
        val words = full.split(' ')
        if (words.size != tokens.size) return false
        var slips = 0
        for (k in words.indices) if (words[k] != tokens[k]) {
            if (++slips > 1 || !slipOf(tokens[k], words[k])) return false
        }
        return slips == 1
    }
    const val SLIP_NAME = 6

    /** [typed] is the name's word [word] with one typing mistake – not a word still being typed („Kreuzeckb“ is no „Kreuzeck“). */
    fun slipOf(typed: String, word: String): Boolean = typed.length >= SLIP_NAME && !typed.startsWith(word) && !word.startsWith(typed) &&
        SearchText.osaAtMostOne(typed, word)

    /** How [p], a place that is not of the index, fits every typed word, or null. */
    private fun fits(meaning: QueryMeaning, p: Place) = textMatch(meaning, onlineEntry(p))?.takeIf { it.tier > 0 }

    /** Places of another kind than the typed one stand only where nothing else is found ([QueryMeaning.Fit]). */
    fun <T> withoutOthers(found: List<T>, tier: (T) -> Int): List<T> = if (found.any { tier(it) > 0 }) found.filter { tier(it) > 0 } else found

    /** The towns, peaks and passes the typed text names beside another word („Bahnhof Marling“): a place at one of them has its words. */
    class Towns(private val meaning: QueryMeaning) {
        class Town(val bits: Int, val lat: Double, val lon: Double, val reach: Double, val distanceM: Double, val ref: Int)
        /** A place's tier and score; [via]: the [Town.ref] of the town it was found at, -1 = none. */
        data class Scored(val score: Double, val tier: Int, val via: Int = -1)
        private val found = ArrayList<Town>()

        /** A town of the index whose name is ([whole]) or begins with the words [bits] of the text. */
        fun add(bits: Int, kind: String, sub: String?, whole: Boolean, lat: Double, lon: Double, distanceM: Double, ref: Int = -1) {
            val reach = QueryMeaning.reach(kind, sub)
            if (reach > 0 && (whole || sub in SearchKinds.SETTLEMENTS)) found += Town(bits, lat, lon, reach, distanceM, ref)
        }

        /** The nearest few for each run of words. */
        val best: List<Town> by lazy(LazyThreadSafetyMode.NONE) { found.groupBy { it.bits }.values.flatMap { l -> l.sortedBy { it.distanceM }.take(3) } }

        /** The town a place stands at, with its distance in metres; null = none. */
        fun at(lat: Double, lon: Double): Pair<Town, Double>? {
            var out: Pair<Town, Double>? = null
            for (t in best) {
                if (kotlin.math.abs(lat - t.lat) * 111_000 > t.reach) continue
                val d = Geo.distance(lat, lon, t.lat, t.lon)
                val o = out
                if (d <= t.reach && (o == null || t.bits.countOneBits() > o.first.bits.countOneBits() || t.bits.countOneBits() == o.first.bits.countOneBits() && d < o.second)) out = t to d
            }
            return out
        }

        /**
         * Tier and score of a place: [plain] = how it fits by itself, else [there] = with the words of the town it is at; then
         * its distance to the town counts, and a little which of several towns of the name is nearer.
         */
        inline fun score(plain: QueryMeaning.Fit?, lat: Double, lon: Double, boost: Double, distanceM: Double, there: (Int) -> QueryMeaning.Fit?): Scored? {
            val own = plain?.let { Scored(100.0 * it.text + boost - distancePenalty(distanceM), it.tier) }
            if (best.isEmpty() || own != null && own.tier > 1) return own
            val (town, d) = at(lat, lon) ?: return own
            val fit = there(town.bits)?.takeIf { it.anchored } ?: return own
            if (own != null && own.tier >= fit.tier) return own
            return Scored(100.0 * fit.text + boost - distancePenalty(d) - FAR_TOWN * distancePenalty(town.distanceM), fit.tier, town.ref)
        }
    }
    const val FAR_TOWN = 0.3

    /** The kinds whose name equal to the query leads over every other hit ([textMatch]): places to go to, not shops. */
    val EXACT_NAME_LEADS = setOf("place", "peak", "saddle", "spring", "waterfall", "hut", "castle", "lift", "ferry", "via_ferrata", "attraction",
        "island", "lake", "valley", "glacier")

    /**
     * [SearchKinds.boost] for a text: half where only a word for one sort of a kind is typed – a near „Alm“ that is an inn before huts far off;
     * without such a word less for what is only called after the goal ([CALLED_AFTER]).
     */
    fun boost(meaning: QueryMeaning, kind: String, sub: String?): Double = when {
        meaning.surelyKind && meaning.narrow -> SearchKinds.boost(kind, sub) / 2
        !meaning.asksKind && kind in CALLED_AFTER -> SearchKinds.boost(kind, sub) - AFTER
        else -> SearchKinds.boost(kind, sub)
    }

    /** Stops, car parks, streets and houses often have the name of the goal near by („Vintgar“, a gorge). */
    private val CALLED_AFTER = setOf("bus", "tram", "parking", "toilets", "street", "address", "guest_house", "hotel")
    private const val AFTER = 8.0

    /** Distance penalty in score points: 0 next to you, ~18 at 5 km, ~30 at 20 km. */
    fun distancePenalty(m: Double) = 10.0 * ln(1.0 + m / 1000.0)

    /** An offline address hit as a [SearchHit] (same score scale as names: text, kind boost, distance). */
    fun addressHit(a: AddressHit, q: SearchQuery): SearchHit {
        val d = Geo.distance(q.refLat, q.refLon, a.place.lat, a.place.lon)
        // „bahnhof“ means stations: the „Bahnhofstraße“ comes after them
        val tier = if (QueryMeaning(SearchText.tokens(q.text)).onlyKind) 1 else a.tier
        return SearchHit(a.place, 100.0 * a.text + SearchKinds.boost(a.place.kind, a.place.sub) - distancePenalty(d), tier, d, false, part = a.part)
    }

    fun rank(entries: List<OfflineIndex.Entry>, q: SearchQuery, addresses: List<AddressHit> = emptyList()): List<SearchHit> {
        val qTokens = SearchText.tokens(q.text)
        if (qTokens.isEmpty() && q.category == null) return emptyList()
        val kinds = q.category?.kinds
        val meaning = QueryMeaning(qTokens)
        val towns = Towns(meaning)
        for ((k, e) in entries.withIndex()) if (meaning.towns.isNotEmpty() && QueryMeaning.reach(e.place.kind, e.place.sub) > 0) for ((bits, run) in meaning.towns) {
            val whole = e.fullNames.any { it == run }
            if (whole || e.fullNames.any { it.startsWith("$run ") })
                towns.add(bits, e.place.kind, e.place.sub, whole, e.place.lat, e.place.lon, Geo.distance(q.refLat, q.refLon, e.place.lat, e.place.lon), k)
        }
        val cand = ArrayList<SearchHit>()
        val calledSo = HashSet<SearchHit>() // a name is the text as typed
        val begun = ArrayList<SearchHit>()  // a name only begins with it
        for (e in entries) {
            if (kinds != null && e.place.kind !in kinds) continue
            val d = Geo.distance(q.refLat, q.refLon, e.place.lat, e.place.lon)
            val (score, tier, via) = towns.score(textMatch(meaning, e), e.place.lat, e.place.lon, boost(meaning, e.place.kind, e.place.sub), d) { near -> textMatch(meaning, e, near) } ?: continue
            cand += SearchHit(e.place, score, tier, d, false, via = if (via >= 0) entries[via].place.name else null)
            if (!meaning.onlyKind && e.fullNames.any { it == meaning.full }) calledSo += cand.last()
            else if (!meaning.onlyKind && e.fullNames.any { it.length > meaning.full.length && it.startsWith(meaning.full) && it[meaning.full.length] != ' ' }) begun += cand.last()
        }
        if (calledSo.isNotEmpty() || begun.isNotEmpty()) for (i in cand.indices) if (cand[i].tier == 3 && cand[i] !in calledSo) cand[i] = cand[i].let { it.copy(score = slipBehind(it.score), tier = 1) }
        asTypedFirst(cand, calledSo, begun)
        addresses.forEach { if (kinds == null || it.place.kind in kinds) cand += addressHit(it, q) }
        // Best few hundred by text, then the (more expensive) route check.
        val top = withoutOthers(cand) { it.tier }.sortedWith(compareBy<SearchHit> { it.part }.thenByDescending { it.tier }.thenByDescending { it.score }).take(400)
        val line = q.route?.takeIf { it.size >= 2 }?.let { simplify(it, 400) }
        val withRoute = if (line == null) top else {
            val b = Geo.bounds(line)!!
            val pad = 0.015
            top.map { h ->
                val p = h.place
                val inBox = p.lat in (b[0] - pad)..(b[2] + pad) && p.lon in (b[1] - pad * 1.5)..(b[3] + pad * 1.5)
                if (inBox && Geo.distanceToLine(p.lat, p.lon, line) <= NEAR_ROUTE_M) h.copy(nearRoute = true) else h
            }
        }
        return withRoute.sortedWith(ORDER).take(q.limit)
    }

    /**
     * A name as typed goes before the names whose word it only begins, in its tier, however far („Bozn“, a bar: before the
     * „Bozner Eck“ near by; captain 2026-12-27). A name with the typed word whole keeps its place („Restaurant Olive“,
     * „Nebelhornbahn Talstation“ before the stop „Nebelhornbahn“).
     */
    private fun asTypedFirst(cand: MutableList<SearchHit>, calledSo: Set<SearchHit>, begun: List<SearchHit>) {
        if (calledSo.isEmpty() || begun.isEmpty()) return
        for (i in cand.indices) {
            val h = cand[i]
            if (h !in calledSo) continue
            val over = begun.filter { it.tier == h.tier && it.part == h.part }.maxOfOrNull { it.score } ?: continue
            if (over >= h.score) cand[i] = h.copy(score = typedOver(over, h.score))
        }
    }

    /**
     * The score of a name with a typing mistake ([oneSlipFrom]) where another row has the text as typed: it does not lead there
     * („Schali“, a car park: before „Schalb“ and „Chalais“ far away).
     */
    fun slipBehind(score: Double) = score - 100.0 * QueryMeaning.NAMED_SO

    /** The score of a name as typed lifted just over [over], the best name that only begins so: among each other they keep their order. */
    fun typedOver(over: Double, score: Double) = over + 0.001 / (1.0 + over - score)

    /**
     * Online results (already deduplicated against the offline ones and in the provider's order) on the offline
     * score scale, so both can be mixed into one list: the same text match over name, other names, town, address and
     * country (the service may match words we cannot see: then a part, tier 1), kind boost, distance, the provider's order as a small
     * tie-break, [QUERY_TOWN_BONUS] for a town named in the query, minus [ONLINE_PENALTY].
     */
    fun onlineHits(places: List<Place>, q: SearchQuery, queryTowns: Set<String> = emptySet(),
                   /** Where the online search was centred (a town named in the query), for the distance score. */
                   centreLat: Double = q.refLat, centreLon: Double = q.refLon): List<SearchHit> {
        val meaning = QueryMeaning(SearchText.tokens(q.text))
        val qFull = meaning.full
        val farOff = HashSet<Place>() // far away and two typing mistakes from the text: not lifted by the service's order
        return places.mapIndexedNotNull { i, p ->
            // beside „Insel“ or „See“ another kind of place is one of the service's own, as without the word („Zürich Landesmuseum (See)“)
            val judged = textMatch(meaning, onlineEntry(p))?.takeIf { it.tier > 0 || meaning.asksKind }
            val match = judged?.takeIf { it.tier > 0 }
            val text = match?.text ?: 0.5
            val tier = judged?.tier ?: 1 // 0: of another kind, it stands only where nothing else is found ([mix])
            val d = Geo.distance(q.refLat, q.refLon, p.lat, p.lon)
            val dc = if (centreLat == q.refLat && centreLon == q.refLon) d else Geo.distance(centreLat, centreLon, p.lat, p.lon)
            val named = p.isNamed(qFull)
            // only a kind: one near by or none; a part of the words: not from far away – never a place called as typed
            // („Kneipe“, a hamlet 264 km away; „Brocken“ from Hamburg stays; captain 2026-12-27) nor one with most of the words
            if (dc > FAR_ONLINE_M && (notTheNext(meaning, p, named) || !meaning.onlyKind && !named && match == null && p.exact != true && !meaning.mostly(p) && !meaning.wholeNameTyped(p)))
                return@mapIndexedNotNull null
            // far away, of another kind than typed, and we see none of the words („Fähre Helgoland“: a street 892 km away)
            if (dc > FAR_ONLINE_M && judged == null && !named && meaning.asksKind && p.kind !in meaning.kinds && !meaning.mostly(p) && !meaning.wholeNameTyped(p)) return@mapIndexedNotNull null
            var score = 100.0 * text + boost(meaning, p.kind, p.sub) - distancePenalty(dc) - 1.5 * i - ONLINE_PENALTY
            if (p.town != null && SearchText.normalize(p.town) in queryTowns) score += QUERY_TOWN_BONUS
            // a town / city named exactly like the query is what was meant, however far – also over a nearby shop of that
            // name (owner's Pixel: „Paris“ from Hilden showed the hairdresser „Paris“ in Düsseldorf first); not for a word for a kind
            if (p.kind == "place" && named && !meaning.surelyKind) score += OnlineRanking.EXACT_PLACE_BONUS
            // every typed word fits by our rule: a full match, also where the service did not see a word for the kind („Gipfel Zugspitze“)
            // far away it must fit well: „Plouvien“ 1071 km is no „Plönlien“
            val full = match != null && (dc <= FAR_ONLINE_M || match.text >= SURE_FAR)
            val farSlip = match != null && !full && match.text < SearchText.Match.TYPO.score // „Meraan“ is Meran from anywhere, „Plönlien“ no „Plouvien“
            if (farSlip) farOff += p
            // far away and none of our rules sees the words: a part, whatever the service says („Rheinseilbahn“ 731 km for „Seilbahn Vogel“)
            SearchHit(p, score, tier, d, false, part = if (full) false else if (farSlip || match == null && dc > FAR_ONLINE_M) true else p.exact?.not() ?: true)
        }.let { all ->
            // near by a place that fits: a far one of which we see no word goes („Alte Lieb“: the Alte Liebe, no lanes 870 km away)
            if (all.none { !it.part && it.tier > 0 && it.distanceM <= FAR_ONLINE_M }) all
            else all.filterNot { it.part && it.distanceM > FAR_ONLINE_M && !SearchMerge.isTown(it.place) && textMatch(meaning, onlineEntry(it.place)) == null && !meaning.mostly(it.place) }
        }.let { inOwnOrder(it, farOff) }
    }

    /**
     * Only a word for a kind was typed („Flughafen“): farther than [FAR_ONLINE_M] a place is not meant, from the map or online –
     * unless it is [named] so itself and a town („Essen“) or of two words („Schloss Burg“).
     */
    private fun notTheNext(meaning: QueryMeaning, p: Place, named: Boolean): Boolean =
        meaning.onlyKind && !(named && (!meaning.surelyKind || SearchMerge.isTown(p) || meaning.tokens.size > 1))

    /** Rows that fit only a word for a kind (from the map too), or only some words, stay within this distance of the search's centre. */
    const val FAR_ONLINE_M = 50_000.0
    /** The least text match of a far online row that counts as a full match: every word whole or begun, no typing mistake. */
    const val SURE_FAR = 0.8

    /**
     * OnPath's own search ([OwnSearchProvider]) has weighed town, distance and house number already: its rows keep their order
     * among each other – a row ranks at least as high as the ones behind it, on the shared scale. Also one that is only near the
     * text before one that fits it: „Meraan“ is Meran, not the village in Tunisia with that name.
     */
    private fun inOwnOrder(hits: List<SearchHit>, farOff: Set<Place> = emptySet()): List<SearchHit> {
        val out = hits.toMutableList()
        var next: SearchHit? = null // the own row behind
        for (i in out.indices.reversed()) if (out[i].place.exact != null && out[i].place !in farOff) {
            next?.let { n -> if (ORDER.compare(out[i], n) >= 0) out[i] = out[i].copy(part = n.part, tier = n.tier, score = n.score + 0.001) }
            next = out[i]
        }
        return out
    }

    /** The own search says so ([Place.exact]), else: every word of [text] is in the place's name, other names, town, address, postcode or country. */
    fun fullMatch(p: Place, text: String): Boolean = p.exact ?: (fits(QueryMeaning(SearchText.tokens(text)), p) != null)

    /**
     * The offline [hits] with the places picked before and the favourites ([kept]) that fit every typed word, on the same
     * scale – found again without a network. A place the hits have already is one row: the map's, with the better match.
     */
    fun withKept(hits: List<SearchHit>, kept: List<Place>, q: SearchQuery): List<SearchHit> {
        val qTokens = SearchText.tokens(q.text)
        if (qTokens.isEmpty() || kept.isEmpty()) return hits
        val meaning = QueryMeaning(qTokens)
        val out = ArrayList(hits)
        for (p in kept) {
            if (q.category != null && p.kind !in q.category.kinds) continue
            val fit = fits(meaning, p) ?: continue
            val d = Geo.distance(q.refLat, q.refLon, p.lat, p.lon)
            val h = SearchHit(p, 100.0 * fit.text + boost(meaning, p.kind, p.sub) - distancePenalty(d), fit.tier, d, false)
            val at = out.indexOfFirst { SearchMerge.oneRow(it.place, p) }
            if (at < 0) out += h
            else out[at] = out[at].let { it.copy(score = maxOf(it.score, h.score), tier = maxOf(it.tier, h.tier), part = false) }
        }
        return out.sortedWith(ORDER).take(q.limit)
    }

    /**
     * An online or kept place as an index entry: its words are those of the name, other names, town, address and the text it
     * was picked by, beside them its country's.
     */
    private fun onlineEntry(p: Place) = OfflineIndex.Entry(p, (listOfNotNull(p.name, p.town, p.address, p.searched) + p.alt)
        .flatMap { SearchText.tokens(it) }.distinct().toTypedArray(),
        SearchText.fullNames(p.names).toTypedArray(),
        Countries.words(p.cc))

    /**
     * Online places (found for an earlier text) that also match [text] by the words we see – name, town, address, country – so
     * they stay in the list while the user types on ("olive hild" → "olive hilde": the restaurant in Hilden stays).
     */
    fun stillMatching(places: List<Place>, text: String): List<Place> {
        val qTokens = SearchText.tokens(text)
        if (qTokens.isEmpty()) return emptyList()
        val meaning = QueryMeaning(qTokens)
        return places.filter { fits(meaning, it) != null }
    }

    /**
     * The next list for the SAME text as the one on screen ([shown]): every row shown stays where it is (updated when
     * [next] has it again – a town of the [TownList] by the same town from OpenStreetMap), rows of [next] not shown yet go
     * below, in [next]'s order. Nothing moves or vanishes under the finger (owner). A new text is ranked afresh.
     */
    fun keepShown(shown: List<SearchHit>, next: List<SearchHit>): List<SearchHit> {
        val kept = shown.map { s ->
            next.firstOrNull { it.place.id == s.place.id }
                ?: next.firstOrNull { SearchMerge.fromTownList(s.place) && SearchMerge.sameTown(s.place, it.place) } ?: s
        }
        return kept + next.filter { n -> kept.none { SearchMerge.oneRow(it.place, n.place) } }
    }

    /**
     * The places named exactly like the query lead the list – over a station, a stop or a shop of that name, also when they
     * arrive after the other rows (the one exception to [keepShown]; owner, „Paris“ and „Meran“ from Hilden). Among them
     * (captain): one within [NEAR_PLACE_M] of the search's position first, farther away the larger one („Rom“:
     * Italy before the German hamlet; an island counts as a town), the nearest never below the third row. A far hamlet goes up only behind a town of its
     * name: alone it does not push a hut or peak down. Then [parksBeforeAreas], then [nearBeforeFarOff]. All other rows keep their order.
     */
    fun goalsFirst(shownList: List<SearchHit>, query: String?): List<SearchHit> = nearBeforeFarOff(goals(shownList, query), query)

    /**
     * A small place on another continent goes behind what the maps on the phone have in reach with every typed word („ola“ on Sal:
     * the bar „Óla Brazil“ 700 m away before Ola in Russia; Chriss 2026-12-30). Its size alone does not tell: Ola has 6 347 people,
     * Zermatt 6 629, and Zermatt stays before a restaurant „Zermatt“ in Hilden. A near row from online lifts nothing: it may come
     * later, and rows do not move under the finger (captain). Countries, regions and islands are no such place.
     */
    private fun nearBeforeFarOff(list: List<SearchHit>, query: String?): List<SearchHit> {
        if (SearchText.normalize(query).isEmpty()) return list
        val last = list.indexOfLast { it.distanceM <= IN_REACH_M && it.tier >= 2 && !it.part && it.place.source != Place.Source.ONLINE }
        if (last < 0) return list
        val (farOff, others) = list.take(last + 1).partition {
            it.distanceM > FAR_OFF_M && it.people < KNOWN_PEOPLE && it.place.sub != "city" &&
                (SearchMerge.isTown(it.place) || it.place.kind == "place" && it.place.sub == "hamlet")
        }
        return if (farOff.isEmpty()) list else others + farOff + list.drop(last + 1)
    }

    /** In reach on foot or by bike in a day or two (Chriss 2026-12-30). */
    private const val IN_REACH_M = 100_000.0
    /** Farther than this is another continent, as in the own search (`FAR` in tools/search-trial/src/search.js). */
    private const val FAR_OFF_M = 3_000_000.0
    /** A town of so many people is meant from everywhere (Meran has 41 000); 0 = not known, thus small: the [TownList] has the larger ones. */
    private const val KNOWN_PEOPLE = 20_000

    private fun goals(shownList: List<SearchHit>, query: String?): List<SearchHit> {
        val q = SearchText.normalize(query)
        // a chip alone says a kind too: the next ones are meant
        if (q.isEmpty()) return shownList.filterNot { it.place.source != Place.Source.ONLINE && it.distanceM > FAR_ONLINE_M }
        // rows of another kind stood only while nothing else was found: one of the kind typed (online, later) goes before them
        // („Gipfel Zugspitze“ from München: the peak before „Zugspitzblick“ and the stop „Zugspitzstraße“)
        fun fits(h: SearchHit) = h.tier > 0 && !h.part
        val all = kindFirst(typedFirst(nearFirst(if (shownList.firstOrNull()?.tier == 0 && shownList.any { fits(it) })
            shownList.filter { fits(it) } + shownList.filter { !fits(it) } else shownList, q), q), query)
        val list = withoutFarKinds(withoutFarLikes(all, q), query, q)
        nearTown(all, q)?.let { t -> return listOf(t) + list.filter { it !== t } }
        // an island called as typed counts like a town („Santo Antão“: the island of Cape Verde before the Portuguese villages)
        fun townLike(p: Place) = SearchMerge.isTown(p) || p.kind == "place" && p.sub == "island"
        val exact = list.filter { (townLike(it.place) || it.place.kind == "place" && it.place.sub == "hamlet") && it.place.isNamed(q) }
        val (near, far) = exact.partition { it.distanceM <= NEAR_PLACE_M }
        val (towns, hamlets) = far.partition { townLike(it.place) }
        // „Burg“, „Belvedere“: the kind is meant, the places of that name come behind the nearest three
        if (exact.isNotEmpty() && QueryMeaning(SearchText.tokens(query)).surelyKind) {
            val rest = list.filter { it !in exact }
            val named = near.sortedBy { it.distanceM } + towns.sortedByDescending { it.people } + hamlets
            return rest.take(KIND_ROWS) + named.take(1) + rest.drop(KIND_ROWS) + named.drop(1)
        }
        val lead = (near + towns.sortedByDescending { it.people } + (if (towns.isEmpty()) emptyList() else hamlets)).toMutableList()
        val nearest = lead.minByOrNull { it.distanceM } ?: return list
        if (lead.indexOf(nearest) > 2) { lead.remove(nearest); lead.add(2, nearest) }
        return parksBeforeAreas(lead + list.filter { it !in lead }, query)
    }

    /**
     * A row farther than [NEAR_PLACE_M] that is not called as typed stands behind the ones near by that are just what was typed:
     * found at the place named („Bus Silbach“: the stops there, before „Hinternah, Abzweig Silbach“ 176 km away), or called so
     * with other gaps („Leiter Alm“: the Leiteralm, before the Leiterhütte 204 km away; user-eye test 2026-12-27).
     */
    private fun nearFirst(list: List<SearchHit>, q: String): List<SearchHit> {
        val joined = q.replace(" ", "")
        fun typed(h: SearchHit) = h.via != null || SearchText.fullNames(h.place.names).any { SearchText.normalize(it).replace(" ", "") == joined }
        val last = list.indexOfLast { it.distanceM <= NEAR_PLACE_M && it.tier > 0 && !it.part && typed(it) }
        if (last < 0) return list
        val (far, near) = list.take(last + 1).partition { it.distanceM > NEAR_PLACE_M && !it.place.isNamed(q) }
        return if (far.isEmpty()) list else near + far + list.drop(last + 1)
    }

    /**
     * Two maps on the phone, one at home and one on holiday: a place of the map farther than [NEAR_PLACE_M] that only looks like the
     * text goes, once a place near by fits („Schwarzsee“ in Zermatt: no „Schwarzer Weg“ 835 km away; user-eye test 2026-12-27).
     * One of another kind than typed goes always: nothing found says more than a far street („Fähre Helgoland“ without a network).
     */
    private fun withoutFarLikes(list: List<SearchHit>, q: String): List<SearchHit> {
        val least = if (list.any { it.tier >= 2 && !it.part && it.distanceM <= NEAR_PLACE_M }) 2 else 1
        val meaning = QueryMeaning(q.split(' '))
        // only some of the words: beside anything that fits near by, or without the kind that was typed
        val noPart = list.any { it.tier > 0 && !it.part && it.distanceM <= NEAR_PLACE_M } || meaning.asksKind
        return list.filterNot { it.place.source != Place.Source.ONLINE && (it.tier < least || it.part && noPart || least == 2 && !asTyped(it, meaning.rest)) && it.distanceM > NEAR_PLACE_M && !it.place.isNamed(q) }
    }

    /** Two maps on the phone, only a word for a kind: the places of the far one go ([notTheNext]; „Flughafen“ on Sal: no stop in Düsseldorf, Chriss 2026-12-29). */
    private fun withoutFarKinds(list: List<SearchHit>, query: String?, q: String): List<SearchHit> {
        val meaning = QueryMeaning(SearchText.tokens(query))
        return list.filterNot { it.place.source != Place.Source.ONLINE && it.distanceM > FAR_ONLINE_M && notTheNext(meaning, it.place, it.place.isNamed(q)) }
    }

    /**
     * Only a word for a kind: the places of it go before those of another kind that have the word only in their name, also when
     * they come later („Fähre“ in Hamburg: the landings before the stops „… (Fähre)“ of the map; user-eye test 2026-12-27).
     */
    private fun kindFirst(list: List<SearchHit>, query: String?): List<SearchHit> {
        val meaning = QueryMeaning(SearchText.tokens(query))
        if (!meaning.surelyKind) return list
        // a street of the address list whose name does not say the word is none („Fahrenholzstraße“)
        val (of, other) = list.filterNot { it.place.kind == "street" && it.place.source != Place.Source.ONLINE && textMatch(meaning, onlineEntry(it.place)) == null }
            .partition { it.tier >= 2 && !it.part }
        return of + other
    }

    /** All [words] stand in the names, the address or the town of [h] as typed, whole or as a piece. */
    private fun asTyped(h: SearchHit, words: Collection<String>): Boolean = h.via != null ||
        (h.place.names + listOfNotNull(h.place.address, h.place.town)).flatMap { SearchText.tokens(it) }
            .let { t -> words.all { w -> t.any { SearchText.matchWord(w, it) >= SearchText.Match.INFIX } } }

    /**
     * The place called as typed goes before rows that have the text only with a typing mistake, also when it comes later and is
     * far („Brocken“ from Hamburg: the peak before „Brockesstraße“, „Brückenstraße“; user-eye test 2026-12-27).
     */
    private fun typedFirst(list: List<SearchHit>, q: String): List<SearchHit> {
        val words = q.split(' ')
        val i = list.indexOfFirst { it.tier == 3 && !it.part && it.place.isNamed(q) }
        if (i <= 0 || QueryMeaning(words).onlyKind) return list
        // a goal of that name near by: before the stops, car parks and toilets there that have it too („Kugelbake“)
        val goal = list[i].place.kind != "place" && list[i].distanceM <= NEAR_PLACE_M
        return if (!goal && list.take(i).any { asTyped(it, words) }) list else listOf(list[i]) + list.filterIndexed { k, _ -> k != i }
    }

    /**
     * The town [q] nearly names („Meraan“, „Bozn“), or null: where no row has the words as they are typed, it goes before those
     * that only begin with them („Bozner …“), when it is large or near enough ([NEAR_TOWN], [LARGE]). Never while a town's name is still
     * being typed.
     */
    private fun nearTown(list: List<SearchHit>, q: String): SearchHit? {
        val words = q.split(' ')
        val t = list.filter { h -> SearchMerge.isTown(h.place) && h.place.names.any { SearchText.nearly(q, SearchText.normalize(it)) } }
            .maxByOrNull { it.score }?.takeIf { it.score >= NEAR_TOWN || it.place.sub in LARGE && it.distanceM <= NEAR_PLACE_M && !begun(list, q) } ?: return null
        val said = list.any { h -> SearchMerge.isTown(h.place) && h.place.names.any { SearchText.normalize(it).startsWith(q) } ||
            (h.place.names + listOfNotNull(h.place.address, h.place.town)).flatMap { SearchText.tokens(it) }.containsAll(words) }
        return t.takeIf { !said && !QueryMeaning(words).onlyKind }
    }

    /** The least score of a [nearTown]: Brixen from Meran, Berlin from everywhere; no far village. */
    const val NEAR_TOWN = 30.0

    /**
     * A city or town within [NEAR_PLACE_M] is a [nearTown] whatever its score: „Bozn“ from Meran is Bozen, 24 km – not while
     * a word of another row is [begun].
     */
    private val LARGE = setOf("city", "town")

    /** [q] begins a word of a row with [SearchRanking.SLIP_NAME] − 1 letters or more: still being typed („Bozne“ → „Bozner Eck“). */
    private fun begun(list: List<SearchHit>, q: String) = q.length >= SLIP_NAME - 1 &&
        list.any { h -> h.place.names.any { n -> SearchText.normalize(n).let { it.startsWith(q) || it.contains(" $q") } } }

    /** So many rows of the kind that was typed stand before a town of the same name. */
    const val KIND_ROWS = 3

    /** A place this near the search's position leads its namesakes, however large they are. */
    const val NEAR_PLACE_M = 30_000.0

    /**
     * A park named with all words of the query goes before a municipality named like it („Torres del Paine“; captain):
     * a municipality is an area, the park is the goal. A city, town or village keeps its lead over a park.
     */
    private fun parksBeforeAreas(list: List<SearchHit>, query: String?): List<SearchHit> {
        val words = SearchText.tokens(query)
        val at = list.indexOfFirst { it.place.kind == "place" && it.place.sub == "municipality" && it.place.isNamed(words.joinToString(" ")) }
        if (at < 0) return list
        val parks = list.drop(at).filter { it.place.kind == "park" && named(it.place, words) }
        return if (parks.isEmpty()) list else list.take(at) + parks + list.drop(at).filter { it !in parks }
    }

    /** Every one of [words] begins a word of [p]'s names. */
    private fun named(p: Place, words: List<String>): Boolean {
        val nameWords = p.names.flatMap { SearchText.tokens(it) }
        return words.isNotEmpty() && words.all { w -> nameWords.any { it.startsWith(w) } }
    }

    /**
     * The map's rows with each bus stop once, the nearest ([SearchMerge.sameStop]; OpenStreetMap has a point per side of the
     * road: „Meran, Brunnenplatz“ stood three times), and each station once. Any other kind: one name, one kind within
     * [SearchMerge.SAME_ROW_M] is one place mapped twice (user-eye test 2026-12-27); farther apart two stay two.
     */
    fun stopsOnce(hits: List<SearchHit>): List<SearchHit> {
        val out = ArrayList<SearchHit>()
        for (h in hits) {
            val at = out.indexOfFirst { SearchMerge.sameStop(it.place, h.place) || SearchMerge.sameRow(it.place, h.place) }
            if (at < 0) out += h else if (h.distanceM < out[at].distanceM) out[at] = h
        }
        return out
    }

    /**
     * The offline [hits] with the [towns] of the [TownList]: a town the map has too is one row – the map's, with the list's
     * other names, its size and at least its score.
     */
    fun withTowns(hits: List<SearchHit>, towns: List<SearchHit>, limit: Int): List<SearchHit> {
        if (towns.isEmpty()) return hits
        val list = towns.map { it.place }
        val map = hits.map { h ->
            val t = towns.firstOrNull { SearchMerge.sameTown(it.place, h.place) } ?: return@map h
            h.copy(place = SearchMerge.withListNames(h.place, list), score = maxOf(h.score, t.score), tier = maxOf(h.tier, t.tier), people = t.people)
        }
        val (near, own) = (map + towns.filter { t -> map.none { SearchMerge.sameTown(it.place, t.place) } }).sortedWith(ORDER)
            .partition { SearchMerge.fromTownList(it.place) && it.tier == 1 }
        return if (near.isEmpty()) own.take(limit) else (own.take(limit) + near).sortedWith(ORDER) // nearly named like the text: [nearTown]
    }

    /**
     * Offline and online hits as one list in [ORDER]. [keepShown]: the offline rows were already on screen when the
     * online ones arrived – they stay exactly where they are and the online rows go below them, ranked among
     * themselves (owner: rows never move under the finger). The next
     * keystroke re-ranks everything.
     */
    fun mix(offline: List<SearchHit>, online: List<SearchHit>, keepShown: Boolean = false): List<SearchHit> {
        if (online.isEmpty()) return offline
        // places of another kind stand only where nothing else is found ([withoutOthers]), over both lists
        val fitting = (offline + online).any { it.tier > 0 }
        val on = if (fitting) online.filter { it.tier > 0 } else online
        return if (keepShown && offline.isNotEmpty()) offline + on.sortedWith(ORDER) else withoutOthers(offline + on) { it.tier }.sortedWith(ORDER)
    }

    /** Every n-th point (plus the last), at most [max] points. */
    fun simplify(line: List<GeoPoint>, max: Int): List<GeoPoint> {
        if (line.size <= max) return line
        val step = (line.size + max - 1) / max
        return line.filterIndexed { i, _ -> i % step == 0 } + line.last()
    }
}
