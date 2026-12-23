package com.onpath.app.search

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.ln

/**
 * The world's towns (GeoNames, from 5 000 people; `tools/build_towns.py`), on the phone and in the planner: a town is found
 * by its name in its own country's languages, German, English or Italian – also far from the maps on the phone and with
 * every online service down (Chriss 2026-12-23, „Meran“ from Hilden).
 *
 * The unpacked file stays as bytes (~3 MB) and is read through per search: a name is compared letter by letter in
 * [SearchText.normalize]'s form and left at the first letter that differs, so nothing is built for the other 64 000 towns.
 * [data] is empty or ends with a line end ([read]): every loop below stops there, whatever a damaged file holds.
 */
class TownList private constructor(private val data: ByteArray) {
    class Town(val place: Place, val population: Int, val exact: Boolean)

    val isEmpty: Boolean get() = data.isEmpty()

    /** The towns one of whose names is [text] ([Town.exact]) or starts with it; from [MIN_LETTERS] letters on. */
    fun find(text: String, lang: String = com.onpath.strings.Txt.language()): List<Town> {
        val q = SearchText.normalize(text)
        if (q.length < MIN_LETTERS) return emptyList()
        val out = ArrayList<Town>()
        var at = 0
        while (at < data.size) {
            var end = at
            var best = NONE
            var field = 0
            // the first five fields hold names
            while (field < 5) {
                val m = match(q, end)
                if (m > best) best = m
                while (data[end] != TAB && data[end] != BAR && data[end] != NEWLINE) end++
                if (data[end] == NEWLINE) break
                if (data[end] == TAB) field++
                end++
            }
            while (data[end] != NEWLINE) end++
            if (best != NONE) town(String(data, at, end - at, Charsets.UTF_8), best == EXACT, lang)?.let { out += it }
            at = end + 1
        }
        return out
    }

    /** How the name starting at byte [start] (up to a tab or bar) matches the normalized [q]. */
    private fun match(q: String, start: Int): Int {
        var i = start
        var n = 0
        var space = false
        while (true) {
            val b = data[i].toInt()
            if (b == TAB.toInt() || b == BAR.toInt() || b == NEWLINE.toInt()) return if (n == q.length) EXACT else NONE
            if (b >= 0) { // most letters: no text is built for them
                i++
                val c = ascii[b]
                if (c == ' ') { space = n > 0; continue }
                if (c == DROPPED) continue
                if (n == q.length) return PREFIX
                if (space) { if (q[n] != ' ') return NONE; n++; space = false }
                if (n == q.length) return PREFIX
                if (q[n] != c) return NONE
                n++
                continue
            }
            val more = when { b and 0xE0 == 0xC0 -> 1; b and 0xF0 == 0xE0 -> 2; else -> return NONE } // expected: no town name we search for has a letter beyond the basic plane
            var cp = b and (0x3F shr more)
            for (k in 1..more) {
                val c = data[i + k].toInt()
                if (c and 0xC0 != 0x80) return NONE // a damaged letter; also keeps the read inside the line
                cp = (cp shl 6) or (c and 0x3F)
            }
            i += more + 1
            val f = fold(cp)
            if (f == " ") { space = n > 0; continue }
            if (f.isEmpty()) continue
            if (n == q.length) return PREFIX
            if (space) { if (q[n] != ' ') return NONE; n++; space = false }
            for (c in f) { if (n == q.length) return PREFIX; if (q[n] != c) return NONE; n++ }
        }
    }

    private fun town(line: String, exact: Boolean, lang: String): Town? {
        val f = line.split('\t')
        if (f.size < 9) return null
        val lat = f[5].toDoubleOrNull() ?: return null
        val lon = f[6].toDoubleOrNull() ?: return null
        val people = f[8].toIntOrNull() ?: 0
        val shown = when (lang) { "de" -> f[1]; "en" -> f[2]; "it" -> f[3]; else -> "" }.ifEmpty { f[0] }
        val alt = (f.subList(0, 4) + f[4].split('|')).filter { it.isNotEmpty() && it != shown }.distinct()
        val sub = if (people >= CITY_PEOPLE) "city" else if (people >= TOWN_PEOPLE) "town" else "village"
        return Town(Place("$ID${f[7]}:${f[5]},${f[6]}", shown, "place", lat, lon, sub = sub, address = countryName(f[7], lang),
            source = Place.Source.MAP, alt = alt, cc = f[7]), people, exact)
    }

    private fun countryName(cc: String, lang: String): String =
        java.util.Locale("", cc).getDisplayCountry(java.util.Locale(lang)).ifEmpty { cc }

    companion object {
        const val FILE = "towns.bin"
        /** The start of a list town's [Place.id]. */
        const val ID = "g:"
        const val MIN_LETTERS = 3
        /** At most so many towns named like the text / starting with it go into the list. */
        const val MAX_EXACT = 5
        const val MAX_PREFIX = 3
        private const val CITY_PEOPLE = 100_000
        private const val TOWN_PEOPLE = 5_000
        private const val NONE = 0
        private const val PREFIX = 1
        private const val EXACT = 2
        private const val TAB = '\t'.code.toByte()
        private const val BAR = '|'.code.toByte()
        private const val NEWLINE = '\n'.code.toByte()

        val EMPTY = TownList(ByteArray(0))

        /** Reads the packed file; unreadable = [EMPTY], the search goes on without it. */
        fun read(packed: ByteArray): TownList = try {
            val all = GZIPInputStream(ByteArrayInputStream(packed)).use { it.readBytes() }
            val end = all.lastIndexOf(NEWLINE) + 1
            if (end < all.size || end == 0) Problems.warn("search", "Town list cut off; searched with its first $end of ${all.size} bytes")
            TownList(if (end == all.size) all else all.copyOf(end))
        } catch (e: Exception) {
            Problems.warn("search", "Town list unreadable; searched without it", e); EMPTY
        }

        private val folds = arrayOfNulls<String>(0x10000)
        private val APOSTROPHES = "'’`´"

        /** One letter as [SearchText.normalize] writes it: "" = dropped (accents, apostrophes), " " = between words. */
        private fun fold(cp: Int): String = folds[cp] ?: run {
            val c = cp.toChar()
            val n = SearchText.normalize(c.toString())
            (if (n.isNotEmpty()) n else if (c in APOSTROPHES || Character.getType(c) in MARKS) "" else " ").also { folds[cp] = it }
        }
        private const val DROPPED = '\u0000'
        private val ascii by lazy { CharArray(128) { fold(it).firstOrNull() ?: DROPPED } }
        private val MARKS = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt())

        /**
         * [towns] on the offline score scale. Of the towns named like the text the near ones and the largest come along
         * ([SearchRanking.goalsFirst] orders them); of those starting with it the best scored: ten times the people count as
         * much as a tenth of the way.
         */
        fun hits(towns: List<Town>, q: SearchQuery): List<SearchHit> {
            val all = towns.map { t ->
                val d = Geo.distance(q.refLat, q.refLon, t.place.lat, t.place.lon)
                val size = 10.0 * ln(maxOf(t.population, TOWN_PEOPLE).toDouble() / TOWN_PEOPLE)
                val text = if (t.exact) 135.0 + OnlineRanking.EXACT_PLACE_BONUS else 85.0
                SearchHit(t.place, text + SearchKinds.boost("place", t.place.sub) + size - SearchRanking.distancePenalty(d), if (t.exact) 3 else 2, d, false, t.population)
            }.sortedWith(SearchRanking.ORDER)
            val exact = all.filter { it.tier == 3 }
            val nearest = exact.minByOrNull { it.distanceM }
            return (listOfNotNull(nearest) + exact.sortedByDescending { it.people }).distinct().take(MAX_EXACT) + all.filter { it.tier == 2 }.take(MAX_PREFIX)
        }
    }
}
