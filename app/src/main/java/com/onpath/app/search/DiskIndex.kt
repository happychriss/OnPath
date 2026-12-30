package com.onpath.app.search

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.poi.Poi

/**
 * The offline search index on disk ([SearchAreas] writes it, one SQLite file for all map areas). Only what ranking
 * needs is held in memory, and only once a search ran: per entry its kind, position and the ids of its name words, plus
 * the vocabulary of distinct words (~10 MB for 170 000 entries instead of ~80 MB of [Place] objects). Every match is
 * scored exactly as by [SearchRanking.rank] (same words, same rules, same order); only the results shown are read
 * from the file ([Place] with all details). Never throws from [search] / [place] / [placesIn]: a broken file is
 * reported, gives no results and marks the index [broken].
 */
class DiskIndex internal constructor(
    private val db: () -> SearchDb,
    /** The plan's area keys in order; region areas leave out what an installed cell owns. */
    private val areas: List<String>,
    private val regionKeys: Set<String>,
    private val installed: Set<Int>,
    /** Row ids of the trail pieces kept by the merge ([OfflineIndex.mergeTrailIndices]), in entry order. */
    private val trailRids: IntArray,
    override val size: Int,
    override val signature: String,
) : PlaceIndex {

    @Volatile override var broken: Boolean = false
        private set

    @Volatile private var words: WordIndex? = null

    private fun fail(what: String, e: Throwable) {
        broken = true
        Problems.warn("search", "Offline search index unreadable ($what); it is built again", e)
    }

    override fun warmUp() {
        try { wordIndex() } catch (e: Exception) { fail("reading", e) }
    }

    override fun search(q: SearchQuery, addresses: List<AddressHit>): List<SearchHit> = try {
        val w = wordIndex()
        val ranked = rank(w, q, addresses)
        val rows = rowsOf(ranked.mapNotNull { c -> c.i.takeIf { it >= 0 }?.let { w.rid[it] } } + ranked.mapNotNull { c -> c.via.takeIf { it >= 0 }?.let { w.rid[it] } })
        ranked.mapNotNull { c ->
            if (c.addr != null) return@mapNotNull c.addr.copy(nearRoute = c.nearRoute)
            val trail = c.i - w.trailStart
            val p = rows[w.rid[c.i]]?.let { r -> if (trail in 0 until w.trailCount) r.trail(trail) else r.place() }
                ?: return@mapNotNull null // its area was replaced meanwhile (the new index is on its way)
            SearchHit(p, c.score, c.tier, c.d, c.nearRoute, via = if (c.via >= 0) rows[w.rid[c.via]]?.name else null)
        }
    } catch (e: Exception) {
        fail("search", e); addresses.filter { a -> q.category?.kinds?.let { a.place.kind in it } ?: true }.map { SearchRanking.addressHit(it, q) }
            .sortedWith(SearchRanking.ORDER).take(q.limit)
    }

    override fun place(id: String): Place? = try {
        if (id.startsWith("t:")) {
            val k = id.removePrefix("t:").toIntOrNull()
            k?.takeIf { it in trailRids.indices }?.let { rowsOf(listOf(trailRids[it]))[trailRids[it]]?.trail(it) }
        } else {
            val found = ArrayList<Row>()
            db().query("SELECT $COLS FROM entry WHERE pid = ? AND part IN (0, 1) AND ${areaFilter()}", id) { found += Row.of(it) }
            found.filter { visible(it) }.sortedWith(UNION_ORDER()).firstOrNull()?.place()
        }
    } catch (e: Exception) { fail("place", e); null }

    override fun placesIn(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, kinds: Set<String>): List<Place> = try {
        if (kinds.isEmpty()) emptyList() else {
            val found = ArrayList<Row>()
            db().query("SELECT $COLS FROM entry WHERE lat >= ${num(minLat)} AND lat <= ${num(maxLat)} AND lon >= ${num(minLon)} " +
                "AND lon <= ${num(maxLon)} AND part IN (0, 1) AND name IS NOT NULL AND kind IN (${kinds.joinToString(",") { quote(it) }}) " +
                "AND ${areaFilter()}") { found += Row.of(it) }
            found.filter { visible(it) }.sortedWith(UNION_ORDER()).map { it.place() }
        }
    } catch (e: Exception) { fail("places", e); emptyList() }

    /** Every entry as a [Place], in index order (tests and checks – reads the whole file; never in the app). */
    fun allPlaces(): List<Place> {
        val w = wordIndex()
        val rows = rowsOf(w.rid.toList())
        return (0 until w.n).mapNotNull { i ->
            val t = i - w.trailStart
            rows[w.rid[i]]?.let { r -> if (t in 0 until w.trailCount) r.trail(t) else r.place() }
        }
    }

    /** Index order: POIs (areas in plan order), trails, base-map places. */
    @Suppress("FunctionName")
    private fun UNION_ORDER(): Comparator<Row> {
        val pos = areas.withIndex().associate { it.value to it.index }
        return compareBy<Row> { it.part }.thenBy { pos[it.area] ?: Int.MAX_VALUE }.thenBy { it.rid }
    }

    private fun visible(r: Row) = !(r.area in regionKeys && r.cell in installed)

    private fun areaFilter() = "area IN (${areas.joinToString(",") { quote(it) }})"

    private fun rowsOf(rids: List<Int>): Map<Int, Row> {
        if (rids.isEmpty()) return emptyMap()
        val out = HashMap<Int, Row>()
        for (chunk in rids.distinct().chunked(500)) {
            db().query("SELECT $COLS FROM entry WHERE rid IN (${chunk.joinToString(",")})") { r -> Row.of(r).let { out[it.rid] = it } }
        }
        return out
    }

    // ------------------------------------------------------------------------------------------- words in memory

    /** What ranking needs, per entry in index order; built from the file once (then kept). */
    internal class WordIndex(
        val n: Int,
        val kindCode: ShortArray, val kinds: Array<String>, val subs: Array<String?>,
        val lat: DoubleArray, val lon: DoubleArray, val named: BooleanArray, val rid: IntArray,
        /** Distinct word ids of entry i: words[wordStart[i] until wordStart[i + 1]]. */
        val wordStart: IntArray, val words: IntArray,
        /** Full names of entry i: names nameStart[i] until nameStart[i + 1]; name k = tokens[tokenStart[k] until tokenStart[k + 1]]. */
        val nameStart: IntArray, val tokenStart: IntArray, val tokens: IntArray,
        val vocab: Array<String>,
        /** Per entry [KindWords.cuisineOf]. */
        val cuisine: ByteArray,
        val trailStart: Int, val trailCount: Int,
    ) {
        /** Per word [QueryMeaning.isExtra]. */
        val extra = BooleanArray(vocab.size) { QueryMeaning.isExtra(vocab[it]) }
    }

    /** Collects entries in index order into a [WordIndex]. */
    internal class WordIndexBuilder {
        private val vocab = HashMap<String, Int>()
        private val vocabList = ArrayList<String>()
        private val kindMap = HashMap<Pair<String, String?>, Int>()
        private val kinds = ArrayList<Pair<String, String?>>()
        private var kindCode = ShortArray(1024); private var lat = DoubleArray(1024); private var lon = DoubleArray(1024)
        private var named = BooleanArray(1024); private var cuisine = ByteArray(1024); private var rid = IntArray(1024)
        private var wordStart = IntArray(1025); private var words = IntArray(4096)
        private var nameStart = IntArray(1025); private var tokenStart = IntArray(2048); private var tokens = IntArray(4096)
        private var nw = 0; private var nNames = 0; private var nt = 0
        var n = 0; private set
        var trailStart = 0
        var trailCount = 0
        private val entryWords = ArrayList<Int>(16)

        private fun wordId(w: String): Int = vocab.getOrPut(w) { vocabList += w; vocabList.size - 1 }

        /** [full]: the entry's normalized full names joined by '|' (as stored), or null / empty. */
        fun add(rowId: Int, kind: String, sub: String?, la: Double, lo: Double, hasName: Boolean, full: String?, serves: String? = null) {
            if (n == lat.size) {
                val m = n * 2
                kindCode = kindCode.copyOf(m); lat = lat.copyOf(m); lon = lon.copyOf(m); named = named.copyOf(m); cuisine = cuisine.copyOf(m); rid = rid.copyOf(m)
                wordStart = wordStart.copyOf(m + 1); nameStart = nameStart.copyOf(m + 1)
            }
            val k = Pair(kind, sub)
            val code = kindMap.getOrPut(k) { kinds += k; kinds.size - 1 }
            if (code > Short.MAX_VALUE) throw IllegalStateException("too many kinds")
            kindCode[n] = code.toShort(); lat[n] = la; lon[n] = lo; named[n] = hasName; cuisine[n] = KindWords.cuisineOf(serves).toByte(); rid[n] = rowId
            entryWords.clear()
            if (!full.isNullOrEmpty()) for (name in full.split('|')) {
                if (name.isEmpty()) continue
                if (nNames + 1 >= tokenStart.size) tokenStart = tokenStart.copyOf(tokenStart.size * 2)
                tokenStart[nNames] = nt
                for (t in name.split(' ')) {
                    if (t.isEmpty()) continue
                    val id = wordId(t)
                    if (nt == tokens.size) tokens = tokens.copyOf(nt * 2)
                    tokens[nt++] = id
                    if (id !in entryWords) entryWords += id
                }
                nNames++
                tokenStart[nNames] = nt
            }
            nameStart[n + 1] = nNames
            if (nw + entryWords.size > words.size) words = words.copyOf(maxOf(words.size * 2, nw + entryWords.size))
            for (id in entryWords) words[nw++] = id
            wordStart[n + 1] = nw
            n++
        }

        fun build() = WordIndex(n, kindCode.copyOf(n), kinds.map { it.first }.toTypedArray(), kinds.map { it.second }.toTypedArray(),
            lat.copyOf(n), lon.copyOf(n), named.copyOf(n), rid.copyOf(n), wordStart.copyOf(n + 1), words.copyOf(nw),
            nameStart.copyOf(n + 1), tokenStart.copyOf(nNames + 1), tokens.copyOf(nt), vocabList.toTypedArray(), cuisine.copyOf(n), trailStart, trailCount)
    }

    @Synchronized private fun wordIndex(): WordIndex {
        words?.let { return it }
        val t0 = System.currentTimeMillis()
        val b = WordIndexBuilder()
        val d = db()
        fun part(p: Int) {
            for (a in areas) {
                val region = a in regionKeys
                d.query("SELECT rid, kind, sub, lat, lon, name IS NOT NULL, full, cell, cuisine FROM entry WHERE area = ? AND part = $p ORDER BY rid", a) { r ->
                    if (region && r.long(7).toInt() in installed) return@query
                    b.add(r.long(0).toInt(), r.str(1)!!, r.str(2), r.double(3), r.double(4), r.long(5) != 0L, r.str(6), r.str(8))
                }
            }
        }
        part(PART_POI)
        b.trailStart = b.n
        val trails = HashMap<Int, Row>()
        for (chunk in trailRids.toList().chunked(500)) {
            d.query("SELECT $COLS FROM entry WHERE rid IN (${chunk.joinToString(",")})") { r -> Row.of(r).let { trails[it.rid] = it } }
        }
        for (rid in trailRids) {
            val r = trails[rid] ?: throw java.io.IOException("trail row $rid missing")
            b.add(rid, "trail", null, r.lat, r.lon, true, r.full)
        }
        b.trailCount = b.n - b.trailStart
        part(PART_PLACE)
        val w = b.build()
        words = w
        Problems.trace("search", "Search words read: ${w.n} entries, ${w.vocab.size} words in ${System.currentTimeMillis() - t0} ms")
        return w
    }

    // ------------------------------------------------------------------------------------------- ranking

    /** A candidate: entry [i] (or an address, i = -1). */
    private class Cand(val i: Int, var score: Double, var tier: Int, val d: Double, val addr: SearchHit?, val via: Int = -1) {
        var nearRoute = false
        val lat: Double get() = addr!!.place.lat
        val lon: Double get() = addr!!.place.lon
    }

    /** [SearchRanking.rank], step by step the same, on the word ids. */
    private fun rank(w: WordIndex, q: SearchQuery, addresses: List<AddressHit>): List<Cand> {
        val qTokens = SearchText.tokens(q.text)
        if (qTokens.isEmpty() && q.category == null) return emptyList()
        val nq = qTokens.size
        val kinds = q.category?.kinds
        val meaning = QueryMeaning(qTokens)
        val nk = w.kinds.size
        val inCategory = BooleanArray(nk) { kinds == null || w.kinds[it] in kinds }
        val boost = DoubleArray(nk) { SearchRanking.boost(meaning, w.kinds[it], w.subs[it]) }
        val reach = DoubleArray(nk) { QueryMeaning.reach(w.kinds[it], w.subs[it]) }
        // how each query word matches each word of the vocabulary (Match ordinal; higher = better)
        val match = Array(nq) { t -> val qt = qTokens[t]; ByteArray(w.vocab.size) { v -> SearchText.matchWord(qt, w.vocab[v]).ordinal.toByte() } }
        val exactId = IntArray(nq) { t -> match[t].indexOfFirst { it.toInt() == EXACT } }
        val rest = IntArray(meaning.rest.size).also { ids -> meaning.rest.forEachIndexed { k, r -> ids[k] = exactId[qTokens.indexOf(r)] } }
        val canBeCalled = rest.isNotEmpty() && rest.size < nq && rest.none { it < 0 }
        val towns = SearchRanking.Towns(meaning)
        val runs = meaning.towns.map { (bits, _) -> bits to (0 until nq).filter { bits and (1 shl it) != 0 }.map { exactId[it] }.toIntArray() }.filter { (_, ids) -> ids.none { it < 0 } }
        if (runs.isNotEmpty()) for (i in 0 until w.n) {
            val kc = w.kindCode[i].toInt()
            if (reach[kc] > 0) for ((bits, ids) in runs) townNamed(w, i, ids).let {
                if (it > 0) towns.add(bits, w.kinds[kc], w.subs[kc], it == 2, w.lat[i], w.lon[i], Geo.distance(q.refLat, q.refLon, w.lat[i], w.lon[i]), i)
            }
        }
        val sorts = Array(nk) { QueryMeaning.sortOf(w.kinds[it], w.subs[it]) }
        val meant = BooleanArray(nk) { sorts[it] in meaning.kinds }
        val beside = BooleanArray(nk) { canBeCalled && meaning.saidBeside(sorts[it]) }
        val best = IntArray(nq)
        val cand = ArrayList<Cand>()
        val calledSo = ArrayList<Cand>(); val begun = ArrayList<Cand>()
        for (i in 0 until w.n) {
            val kc = w.kindCode[i].toInt()
            if (!inCategory[kc]) continue
            var any = nq == 0 || meant[kc]
            for (t in 0 until nq) {
                val m = match[t]
                var o = 0
                for (j in w.wordStart[i] until w.wordStart[i + 1]) { val x = m[w.words[j]].toInt(); if (x > o) o = x }
                best[t] = o
                if (o > 0) any = true
            }
            if (!any) continue // no word of its own: a town alone finds nothing
            fun fit(near: Int) = meaning.judge(sorts[kc], near, w.cuisine[i].toInt(), w.named[i], { fullNameMatch(w, i, nq, match, exactId, qTokens) },
                { canBeCalled && isCalled(w, i, rest) }) { MATCHES[best[it]] }
            val d = Geo.distance(q.refLat, q.refLon, w.lat[i], w.lon[i])
            val (score, tier, via) = towns.score(fit(0), w.lat[i], w.lon[i], boost[kc], d) { fit(it) } ?: continue
            cand += Cand(i, score, tier, d, null, via)
            if (!meaning.onlyKind) when (if (beside[kc] && isCalled(w, i, rest)) 2 else nameAsTyped(w, i, nq, match, exactId)) { 2 -> calledSo += cand.last(); 1 -> begun += cand.last() }
        }
        if (calledSo.isNotEmpty() || begun.isNotEmpty()) for (c in cand) if (c.tier == 3 && c !in calledSo) { c.score = SearchRanking.slipBehind(c.score); c.tier = 1 }
        // a name as typed before the names that only begin so ([SearchRanking.asTypedFirst])
        if (calledSo.isNotEmpty() && begun.isNotEmpty()) for (c in calledSo) {
            val over = begun.filter { it.tier == c.tier }.maxOfOrNull { it.score } ?: continue
            if (over >= c.score) c.score = SearchRanking.typedOver(over, c.score)
        }
        addresses.forEach { a ->
            if (kinds == null || a.place.kind in kinds) SearchRanking.addressHit(a, q).let { cand += Cand(-1, it.score, it.tier, it.distanceM, it) }
        }
        val top = SearchRanking.withoutOthers(cand) { it.tier }.sortedWith(compareBy<Cand> { it.addr?.part == true }.thenByDescending { it.tier }.thenByDescending { it.score }).take(400)
        val line = q.route?.takeIf { it.size >= 2 }?.let { SearchRanking.simplify(it, 400) }
        if (line != null) {
            val b = Geo.bounds(line)!!
            val pad = 0.015
            for (c in top) {
                val la = if (c.i >= 0) w.lat[c.i] else c.lat
                val lo = if (c.i >= 0) w.lon[c.i] else c.lon
                val inBox = la in (b[0] - pad)..(b[2] + pad) && lo in (b[1] - pad * 1.5)..(b[3] + pad * 1.5)
                if (inBox && Geo.distanceToLine(la, lo, line) <= SearchRanking.NEAR_ROUTE_M) c.nearRoute = true
            }
        }
        return top.sortedWith(compareBy<Cand> { it.addr?.part == true }.thenByDescending { it.tier }
            .thenByDescending { it.score + if (it.nearRoute) SearchRanking.NEAR_ROUTE_BONUS else 0.0 }).take(q.limit)
    }

    /**
     * 2 = a full name equals the query, 1 = one starts with it, 0 = neither. A full name is its words joined by single
     * spaces ([SearchText.normalize]), so "equals" = the same words, "starts with" = the same words before the last
     * query word, which starts that name word.
     */
    private fun fullNameMatch(w: WordIndex, i: Int, nq: Int, match: Array<ByteArray>, exactId: IntArray, qTokens: List<String>): Int {
        var res = 0
        for (k in w.nameStart[i] until w.nameStart[i + 1]) {
            val s = w.tokenStart[k]; val len = w.tokenStart[k + 1] - s
            if (len < nq) continue
            if (len == nq) { // one typing mistake from the whole name: as if typed right ([SearchRanking.oneSlipFrom])
                var slips = 0
                for (t in 0 until nq) { val id = w.tokens[s + t]; if (id != exactId[t]) { val q = qTokens[t]
                    slips = if (slips == 0 && SearchRanking.slipOf(q, w.vocab[id])) 1 else 2 } }
                if (slips == 1) return 2
            }
            var same = true
            for (t in 0 until nq - 1) if (w.tokens[s + t] != exactId[t]) { same = false; break }
            if (!same) continue
            val last = w.tokens[s + nq - 1]
            if (len == nq && last == exactId[nq - 1]) return 2
            if (match[nq - 1][last] >= PREFIX) res = 1
        }
        return res
    }

    /** 2 = a full name is the query as typed, 1 = one has its last word only begun, 0 = neither (no typing mistakes, unlike [fullNameMatch]). */
    private fun nameAsTyped(w: WordIndex, i: Int, nq: Int, match: Array<ByteArray>, exactId: IntArray): Int {
        if (nq == 0) return 0
        var res = 0
        for (k in w.nameStart[i] until w.nameStart[i + 1]) {
            val s = w.tokenStart[k]; val len = w.tokenStart[k + 1] - s
            if (len < nq || (0 until nq - 1).any { w.tokens[s + it] != exactId[it] }) continue
            val last = w.tokens[s + nq - 1]
            if (len == nq && last == exactId[nq - 1]) return 2
            if (last != exactId[nq - 1] && match[nq - 1][last] >= PREFIX) res = 1 // the word only begun
        }
        return res
    }

    /** 2 = a name of entry [i] is the words [ids], 1 = one begins with them ([SearchRanking.Towns.add]). */
    private fun townNamed(w: WordIndex, i: Int, ids: IntArray): Int {
        var res = 0
        for (k in w.nameStart[i] until w.nameStart[i + 1]) {
            val s = w.tokenStart[k]; val len = w.tokenStart[k + 1] - s
            if (len < ids.size || ids.indices.any { w.tokens[s + it] != ids[it] }) continue
            if (len == ids.size) return 2
            res = 1
        }
        return res
    }

    /** [QueryMeaning.isCalled] on the word ids: a name of entry [i] is [rest] and words that say its kind. */
    private fun isCalled(w: WordIndex, i: Int, rest: IntArray): Boolean = (w.nameStart[i] until w.nameStart[i + 1]).any { k ->
        val name = w.tokenStart[k] until w.tokenStart[k + 1]
        rest.all { r -> name.any { w.tokens[it] == r } } && name.all { w.tokens[it] in rest || w.extra[w.tokens[it]] }
    }

    // ------------------------------------------------------------------------------------------- rows

    /** One row of the entry table. */
    internal class Row(
        val rid: Int, val area: String, val part: Int, val pid: String?, val kind: String, val sub: String?, val name: String?,
        val alt: String?, val lat: Double, val lon: Double, val ele: Int?, val oh: String?, val phone: String?,
        val web: String?, val wiki: String?, val cuisine: String?, val cell: Int, val full: String?, val second: String?,
    ) {
        fun place(): Place = when (part) {
            PART_POI -> Place.fromPoi(Poi(pid ?: "", kind, name, lat, lon, ele, oh, phone, web, wiki, cuisine, splitAlt(alt), second))
            else -> Place(id = pid ?: "", name = name, kind = kind, lat = lat, lon = lon, ele = ele, sub = sub,
                source = Place.Source.MAP, alt = splitAlt(alt), second = second)
        }

        /** The [k]-th merged trail (this row is its kept piece). */
        fun trail(k: Int) = Place("t:$k", name, "trail", lat, lon, source = Place.Source.TRAIL, alt = splitAlt(alt), second = second)

        companion object {
            fun of(r: SearchDb.Row) = Row(r.long(0).toInt(), r.str(1)!!, r.long(2).toInt(), r.str(3), r.str(4)!!, r.str(5), r.str(6),
                r.str(7), r.double(8), r.double(9), if (r.isNull(10)) null else r.long(10).toInt(), r.str(11), r.str(12),
                r.str(13), r.str(14), r.str(15), r.long(16).toInt(), r.str(17), r.str(18))
        }
    }

    companion object {
        const val PART_POI = 0
        const val PART_PLACE = 1
        const val PART_TRAIL = 2

        internal const val COLS = "rid, area, part, pid, kind, sub, name, alt, lat, lon, ele, oh, phone, web, wiki, cuisine, cell, full, second"

        /** Separator of other names in the alt column (never in a name). */
        const val ALT_SEP = '\u001f'

        private val MATCHES = SearchText.Match.entries.toTypedArray()
        private val PREFIX = SearchText.Match.PREFIX.ordinal
        private val EXACT = SearchText.Match.EXACT.ordinal

        fun splitAlt(s: String?): List<String> = if (s.isNullOrEmpty()) emptyList() else s.split(ALT_SEP)

        /** Normalized full names of a name and its other names, as stored in the full column. */
        fun fullOf(name: String?, alt: List<String>): String =
            SearchText.fullNames(listOfNotNull(name) + alt).joinToString("|")

        internal fun quote(s: String) = "'" + s.replace("'", "''") + "'"
        private fun num(d: Double) = if (d.isFinite()) d.toString() else "0"
    }
}
