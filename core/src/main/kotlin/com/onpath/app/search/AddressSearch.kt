package com.onpath.app.search

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import java.io.Closeable
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Minimal read-only SQL access (Android SQLite on the phone, JDBC in unit tests). */
interface AddressDb : Closeable {
    /** Rows as arrays of Long / String / null. Only string arguments are bound; ids are inlined. */
    fun rows(sql: String, vararg args: String): List<Array<Any?>>
}

/** One address hit before distance ranking: [text] 0..~1.35, [tier] and [part] as in [SearchHit]. */
data class AddressHit(val place: Place, val text: Double, val tier: Int, val part: Boolean = false)

/**
 * The names of a town or street: [stored] is the German one where there is one (all that files of format 1 have); [tags] the
 * local one and the ones in the app's languages in the map data's words, null = [stored] says it all.
 */
internal class AddressNames(val stored: String, val alt: List<String>, private val tags: Map<String, String>?) {
    /** As the map shows them, in the app's language of the moment. */
    fun shown(): PlaceNames.Names = tags?.let { PlaceNames.of(it) } ?: PlaceNames.Names(stored, null)
    /** Older files do not say which other name is which: the first one is the second line. */
    fun second(): String? = if (tags == null) alt.firstOrNull() else null
    val all: List<String> get() = listOf(stored) + alt
}

/**
 * Offline address search over `addresses.sqlite` (built by tools/extract_addresses.py; schema in that script).
 * One file per region or map cell; [AddressIndex] merges several. Never throws: a broken file gives no results.
 */
class AddressFile(private val db: AddressDb, val key: String) : Closeable {

    class Town internal constructor(val id: Long, val kind: String, private val named: AddressNames, val cc: String?,
                                    val lat: Double, val lon: Double) {
        val name: String get() = named.shown().shown
        val norms: List<String> = SearchText.fullNames(named.all)
        val words: Set<String> = norms.flatMap { it.split(' ') }.toSet()
    }

    private class Street(val id: Long, val named: AddressNames, val town: Long?, val loc: Long?,
                         val pc: String?, val pseudo: Int, val lat: Double, val lon: Double)

    val towns: Map<Long, Town>
    val defaultCc: String?
    /** The columns of the local name and the app languages' (format 2); an older file has none. */
    private val nameCols: String

    init {
        val format = db.rows("SELECT v FROM meta WHERE k = 'format'").firstOrNull()?.get(0)?.toString()?.toIntOrNull() ?: 1
        nameCols = if (format >= 2) ", sign, de, en, latin" else ""
        towns = db.rows("SELECT id, kind, name, alt, cc, lat, lon$nameCols FROM town").associate { r ->
            val id = r[0] as Long
            id to Town(id, r[1] as String, named(r, 2, 3, 7), r[4] as String?, e5(r[5]), e5(r[6]))
        }
        defaultCc = db.rows("SELECT v FROM meta WHERE k = 'cc'").firstOrNull()?.get(0) as String?
    }

    /** Villages, hamlets, districts of the file (every place in its area is stored, also in older files). */
    private val smallPlaces: List<Town> = towns.values.filter { it.kind in VILLAGE_KINDS || it.kind in HAMLET_KINDS }

    /**
     * The village / fraction an address point lies in ("Völlan", not only the municipality "Lana"; owner):
     * the nearest place within [VILLAGE_M]; hamlets and city quarters count double the distance, so a village
     * wins over a farm group next door. Null when none is near. Pure lookup in memory.
     */
    fun villageAt(lat: Double, lon: Double): Town? {
        var best: Town? = null
        var bd = VILLAGE_M
        for (t in smallPlaces) {
            if (kotlin.math.abs(t.lat - lat) > 0.03 || kotlin.math.abs(t.lon - lon) > 0.045) continue
            val d = Geo.distance(lat, lon, t.lat, t.lon) * (if (t.kind in HAMLET_KINDS) 2.0 else 1.0)
            if (d < bd) { best = t; bd = d }
        }
        return best
    }

    override fun close() = db.close()

    /** Country of the nearest town within 30 km, or null. */
    fun countryNear(lat: Double, lon: Double): String? {
        val t = towns.values.filter { it.cc != null }.minByOrNull { Geo.distance(lat, lon, it.lat, it.lon) } ?: return null
        return if (Geo.distance(lat, lon, t.lat, t.lon) < 30_000) t.cc else null
    }

    /** Towns whose full name (any language) is a run of query words: "bolzano" → Bozen. */
    fun townsNamed(words: List<String>): List<Town> {
        val runs = HashSet<String>()
        for (i in words.indices) for (j in i + 1..words.size) runs += words.subList(i, j).joinToString(" ")
        return towns.values.filter { t -> t.norms.any { it in runs } }
    }

    fun search(q: AddressQuery, max: Int = 30): List<AddressHit> {
        val words = q.words.filter { it.length >= 2 }.ifEmpty { q.words }
        if (words.isEmpty()) return emptyList()
        // One word: each street of its first block of ids ([streetsOf]) is a hit, so all hits come from that block – only
        // its ids are read ("s" matches thousands of streets). Several words: whole sets (each is checked per street).
        val first = if (words.size == 1 && max <= BLOCK) streetsWithPrefix(words[0], enough = BLOCK) else null
        val hits = search(q, words, max, first)
        // fewer hits than streets in the block (street rows missing: a broken file): as before, with the whole set
        if (first != null && first.size >= BLOCK && hits.size < max) return search(q, words, max, null)
        return hits
    }

    private fun search(q: AddressQuery, words: List<String>, max: Int, firstSet: Set<Long>?): List<AddressHit> {
        val streetSets = words.mapIndexed { i, w -> if (i == 0 && firstSet != null) firstSet else streetsWithPrefix(w) }.toMutableList()
        val townSets = words.map { w -> towns.values.filter { t -> t.words.any { it.startsWith(w) } }.map { it.id }.toSet() }
        // Typo tolerance: a word that matches nothing ("garibali") is retried with up to 1 (2 for long words) wrong
        // letters; such matches rank lower (tier 1).
        val fuzzy = HashSet<Int>()
        for (i in words.indices) if (streetSets[i].isEmpty() && townSets[i].isEmpty() && words[i].length >= 5) {
            streetSets[i] = streetsFuzzy(words[i]); if (streetSets[i].isNotEmpty()) fuzzy += i
        }
        val anchor = streetSets.withIndex().filter { it.value.isNotEmpty() }.minByOrNull { it.value.size } ?: return emptyList()
        val matched = words.indices.filter { streetSets[it].isNotEmpty() || townSets[it].isNotEmpty() }
        val out = ArrayList<AddressHit>()
        // street rows only until [max] hits: a short word ("s") matches thousands of streets a file
        for (s in streetsOf(anchor.value)) {
            // the village only when the street's own words and towns do not decide (a scan of the file's places)
            val v by lazy(LazyThreadSafetyMode.NONE) { villageAt(s.lat, s.lon)?.id }
            if (!matched.all { i -> s.id in streetSets[i] || s.town in townSets[i] || s.loc in townSets[i] || v in townSets[i] }) continue
            val norms = s.named.all.map { SearchText.normalize(it) } // once per name (the costly part)
            val sWords = norms.flatMap { n -> n.split(' ').filter { it.isNotEmpty() } }.flatMap { listOf(it) + AddressQuery.splitSuffix(it) }.toSet()
            val byStreet = matched.filter { s.id in streetSets[it] }.map { words[it] }
            var score = 0.0
            for (i in matched) {
                val w = words[i]
                score += if (i in fuzzy) 0.7 else if (s.id in streetSets[i]) (if (w in sWords) 1.0 else 0.85) else 0.9
            }
            score = score / words.size + (if (q.postcode != null && q.postcode == s.pc) 0.1 else 0.0)
            val joined = byStreet.joinToString(" ")
            val exactName = norms.any { it.replace(" ", "") == joined.replace(" ", "") }
            val part = matched.size < words.size
            var tier = when { exactName -> 3; byStreet.all { it in sWords } -> 2; else -> 1 }
            if (part || fuzzy.isNotEmpty()) tier = 1
            val house = q.number?.let { n -> houseOf(s.id, n) }
            if (house != null) out += AddressHit(place(s, house.first, house.second, house.third), score + 0.05, tier, part)
            out += AddressHit(place(s, null, s.lat, s.lon), score - if (q.number != null) 0.1 else 0.0,
                if (q.number != null && house == null) tier else minOf(tier, 2), part)
            if (out.size >= max) return out
        }
        return out
    }

    /** Streets with a word that starts like [w] give or take one or two wrong letters (first two letters exact). */
    private fun streetsFuzzy(w: String): Set<Long> {
        val head = w.take(2)
        val maxD = if (w.length >= 8) 2 else 1
        val cands = db.rows("SELECT DISTINCT w FROM word WHERE w >= ? AND w < ? LIMIT 20000", head, upper(head))
            .mapNotNull { it[0] as? String }
            .filter { c -> (-1..1).any { d -> val n = w.length + d; n in 1..c.length && editDistance(w, c.take(n)) <= maxD } }
            .take(200)
        if (cands.isEmpty()) return emptySet()
        return cands.chunked(100).flatMap { chunk ->
            db.rows("SELECT street FROM word WHERE w IN (${chunk.joinToString(",") { "?" }}) LIMIT 5000", *chunk.toTypedArray())
                .map { it[0] as Long }
        }.toSet()
    }

    /**
     * Streets with a word starting with [w], in word order, from at most [WORD_ROWS] word rows; read page by page only
     * until [enough] streets are known (then the set is its first [enough] streets).
     */
    private fun streetsWithPrefix(w: String, enough: Int = Int.MAX_VALUE): Set<Long> {
        val out = LinkedHashSet<Long>()
        var offset = 0
        var page = if (enough == Int.MAX_VALUE) WORD_ROWS else 2 * enough
        while (offset < WORD_ROWS && out.size < enough) {
            val n = minOf(page, WORD_ROWS - offset)
            val rows = db.rows("SELECT street FROM word WHERE w >= ? AND w < ? ORDER BY w, street LIMIT $n OFFSET $offset", w, upper(w))
            for (r in rows) out += r[0] as Long
            if (rows.size < n) break
            offset += n; page *= 2
        }
        return out
    }

    /**
     * The streets of [ids], read lazily: in blocks of [BLOCK] ids (in the order of [ids]), each block by ascending id,
     * read in growing steps (40, 80, … rows) – the caller stops as soon as it has its hits.
     */
    private fun streetsOf(ids: Set<Long>): Sequence<Street> = ids.asSequence().chunked(BLOCK).flatMap { block ->
        val sorted = block.sorted()
        sequence {
            var from = 0
            var step = 40
            while (from < sorted.size) {
                val to = minOf(sorted.size, from + step)
                yieldAll(streetRows(sorted.subList(from, to)))
                from = to; step *= 2
            }
        }
    }

    /** The street rows of [ids] (a few hundred at most), in id order. */
    private fun streetRows(ids: List<Long>): List<Street> =
        db.rows("SELECT id, name, alt, town, loc, pc, p, lat, lon$nameCols FROM street WHERE id IN (${ids.joinToString(",")}) ORDER BY id").map { r ->
            Street(r[0] as Long, named(r, 1, 2, 9), r[3] as Long?, r[4] as Long?, r[5] as String?,
                (r[6] as Long).toInt(), e5(r[7]), e5(r[8]))
        }

    /** Exact house number, else the first one starting with it ("7" → "7a"). */
    private fun houseOf(street: Long, n: String): Triple<String, Double, Double>? {
        val want = AddressQuery.normNumber(n)
        val rows = db.rows("SELECT num, lat, lon FROM house WHERE street = $street")
        val r = rows.firstOrNull { AddressQuery.normNumber(it[0] as String) == want }
            ?: rows.firstOrNull { AddressQuery.normNumber(it[0] as String).let { x -> x.startsWith(want) && !x[want.length].isDigit() } }
            ?: return null
        return Triple(r[0] as String, e5(r[1]), e5(r[2]))
    }

    private fun place(s: Street, num: String?, lat: Double, lon: Double): Place {
        val muni = s.town?.let { towns[it] }
        // village of the address point itself (a long street can run through two); the extractor's street locality
        // (2 km around the street's point) when none is near; the municipality when there is neither
        val village = villageAt(lat, lon) ?: s.loc?.let { towns[it] }
        fun numbered(n: String) = listOfNotNull(n, num).joinToString(" ")
        val names = s.named.shown()
        val label = numbered(names.shown)
        val shown = village?.name ?: muni?.name
        return Place(
            id = "a:$key:${s.id}" + (num?.let { ":$it" } ?: ""),
            name = listOfNotNull(label, shown).joinToString(" · "),
            kind = if (num != null || s.pseudo == 1) "address" else "street",
            lat = lat, lon = lon,
            address = listOfNotNull(s.named.second()?.let(::numbered), s.pc).joinToString(" · ").ifEmpty { null },
            source = Place.Source.MAP,
            alt = listOf(label) + (if (names.shown == s.named.stored) s.named.alt else s.named.all.filter { it != names.shown }).map(::numbered),
            cc = muni?.cc ?: village?.cc ?: defaultCc,
            town = muni?.name ?: village?.name,
            village = shown,
            second = names.second?.let(::numbered),
        )
    }

    companion object {
        /** A village / fraction further than this from an address is not named for it. */
        const val VILLAGE_M = 2000.0
        /** Street ids are read in blocks of this many (the order hits are found in). */
        private const val BLOCK = 500
        /** At most this many word rows per query word (a cap that also decides which streets a short word finds). */
        private const val WORD_ROWS = 5000
        val VILLAGE_KINDS = setOf("city", "town", "village", "suburb")
        val HAMLET_KINDS = setOf("hamlet", "quarter", "neighbourhood")

        private fun e5(v: Any?) = ((v as? Long) ?: 0L) / 1e5
        /** The names in row [r]: the stored one, the others, and from [cols] on what the file has beside them ([nameCols]). */
        private fun named(r: Array<Any?>, name: Int, alt: Int, cols: Int): AddressNames {
            val stored = r[name] as String
            val more = r.drop(cols).map { it as? String }
            if (more.all { it == null }) return AddressNames(stored, split(r[alt]), if (more.isEmpty()) null else mapOf("name" to stored))
            val (sign, de, en, latin) = more
            return AddressNames(stored, split(r[alt]), listOfNotNull("name" to (sign ?: stored), de?.let { "name_de" to it }, en?.let { "name_en" to it },
                latin?.let { "name:latin" to it }, latin?.let { "name:nonlatin" to "1" }).toMap())
        }

        private fun split(v: Any?) = (v as? String)?.split('|')?.filter { it.isNotEmpty() } ?: emptyList()

        /** Levenshtein distance (insert, delete, replace = 1). */
        fun editDistance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1); cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }

        /** Smallest string greater than every string starting with [w]. */
        fun upper(w: String): String = w.dropLast(1) + (w.last() + 1)
    }
}

/** All address files of the data folder: `addresses.sqlite` plus `addresses/` (one file per map cell). */
class AddressIndex(val files: List<AddressFile>, val signature: String = "") : Closeable {

    /**
     * Hits of every file, in file order. The files are searched side by side (one file per map cell, often 20+);
     * [cancelled] (a newer keystroke) stops the files not started yet – the answer is then incomplete and not shown.
     */
    fun search(q: AddressQuery, cancelled: () -> Boolean = { false }): List<AddressHit> {
        val perFile = if (files.size < 2) files.map { f -> safe { f.search(q) } ?: emptyList() } else {
            val tasks = files.map { f -> Callable { if (cancelled()) emptyList() else safe { f.search(q) } ?: emptyList() } }
            val done = try { pool.invokeAll(tasks) } catch (e: InterruptedException) {
                // expected: the caller is being stopped and does not use the answer
                Thread.currentThread().interrupt(); return emptyList()
            }
            done.map { r -> try { r.get() } catch (e: ExecutionException) {
                Problems.warn("search", "Offline address search failed in one file; no offline addresses from it", e.cause ?: e); emptyList()
            } }
        }
        val all = perFile.flatten()
        // the same street from two cells: keep one per name within 2 km
        val out = ArrayList<AddressHit>()
        for (h in all) if (out.none { it.place.name == h.place.name &&
                Geo.distance(it.place.lat, it.place.lon, h.place.lat, h.place.lon) < 2000 }) out += h
        return out
    }

    fun countryNear(lat: Double, lon: Double): String? = files.firstNotNullOfOrNull { safe { it.countryNear(lat, lon) } }

    /** Towns of every file whose name (any language) is a run of query words ([AddressFile.townsNamed]). */
    fun townsNamed(words: List<String>): List<AddressFile.Town> = files.flatMap { f -> safe { f.townsNamed(words) } ?: emptyList() }

    override fun close() { files.forEach { safe { it.close() } } }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (e: Exception) {
        Problems.warn("search", "Offline address file unreadable; no offline addresses from it", e); null
    }

    companion object {
        const val FILE = "addresses.sqlite"
        const val DIR = "addresses"

        /** Threads for searching the files side by side (daemon threads, kept for the process; idle ones end). */
        private val pool: ExecutorService by lazy {
            val n = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            ThreadPoolExecutor(n, n, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
                Thread(r, "address-search").apply { isDaemon = true }
            }.apply { allowCoreThreadTimeOut(true) }
        }

        fun sources(dataDir: File): List<File> =
            (listOf(File(dataDir, FILE)) + (File(dataDir, DIR).listFiles { f -> f.name.endsWith(".sqlite") }?.sortedBy { it.name } ?: emptyList()))
                .filter { it.isFile }

        fun signature(dataDir: File): String = signatureOf(sources(dataDir))

        private fun signatureOf(files: List<File>): String = files.joinToString(";") { "${it.name}:${it.length()}:${it.lastModified()}" }

        /**
         * Opens every address file; a broken one is skipped and logged. The signature is of the files listed before opening:
         * a file arriving meanwhile is not in it, so the next search opens again.
         */
        fun open(dataDir: File, opener: (File) -> AddressDb): AddressIndex {
            val listed = sources(dataDir)
            val sig = signatureOf(listed)
            val files = listed.mapNotNull { f ->
                var db: AddressDb? = null
                try { AddressFile(opener(f).also { db = it }, f.nameWithoutExtension) } catch (e: Exception) {
                    // opened but unreadable (older schema, half-written): the handle must not leak
                    try { db?.close() } catch (c: Exception) {
                        Problems.warn("search", "Offline address file ${f.name} not closed after a failed read", c)
                    }
                    Problems.warn("search", "Offline address file ${f.name} unreadable; skipped", e); null
                }
            }
            return AddressIndex(files, sig)
        }
    }
}
