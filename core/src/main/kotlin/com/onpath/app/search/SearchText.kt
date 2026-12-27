package com.onpath.app.search

import java.text.Normalizer
import java.util.Locale

/**
 * Text normalisation and word matching for the offline search. Pure Kotlin (unit-tested).
 *
 * "Meraner Hütte" → "meraner hutte", "Weißkugel" → "weisskugel", "Pippo’s" → "pippos".
 * German and Italian names both work because accents are stripped, not transliterated
 * (ä → a, so "Hutte" and "Hütte" match; "Huette" is one typo away and also matches).
 */
object SearchText {

    private val MARKS = Regex("\\p{M}+")
    private val APOSTROPHES = Regex("['’`´]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(s: String?): String {
        if (s.isNullOrBlank()) return ""
        val lower = s.lowercase(Locale.ROOT).replace("ß", "ss").replace("æ", "ae").replace("ø", "o").replace("ł", "l")
        val noMarks = MARKS.replace(Normalizer.normalize(lower, Normalizer.Form.NFD), "")
        return NON_WORD.replace(APOSTROPHES.replace(noMarks, ""), " ").trim()
    }

    /** [names] normalized, each once. */
    fun fullNames(names: List<String>): List<String> = names.flatMap { n -> listOf(n) + n.split(" / ", " - ").takeIf { it.size > 1 }.orEmpty() }
        .map { normalize(it) }.filter { it.isNotEmpty() }.distinct() // „Mont Blanc / Monte Bianco“ is called both ways

    fun tokens(s: String?): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }

    /** How well one query word matches one name word. Higher is better, 0 = no match. */
    enum class Match(val score: Double) { NONE(0.0), FAR(0.35), TYPO(0.45), INFIX(0.6), PREFIX(0.85), EXACT(1.0) }

    /**
     * Rules: exact word; prefix ("mer" → "meraner"); inside a compound word for 3+ letters
     * ("joch" → "hochjoch"); typos (edit, swap, missing/extra letter) as many as [slips] allows: one is also
     * found in the start of a longer word from 5 letters on ("hochganh" → "hochganghaus").
     */
    fun matchWord(q: String, t: String): Match {
        if (q.isEmpty() || t.isEmpty()) return Match.NONE
        if (q == t) return Match.EXACT
        if (t.startsWith(q)) return Match.PREFIX
        if (q.length >= 3 && t.contains(q)) return Match.INFIX
        if (q.length >= 5 && withinOneEdit(q, t) || q.length == 4 && osaAtMostOne(q, t)) return Match.TYPO
        return if (slips(q) == 2 && osaAtMostTwo(q, t)) Match.FAR else Match.NONE
    }

    /** So many typing mistakes a word may have: none up to 3 letters, one from 4 on, two from 8 on (Chriss' typo project 2026-12-25). */
    fun slips(q: String): Int = if (q.length < 4) 0 else if (q.length < 8) 1 else 2

    /** [q] is [t], the whole of it, but for the typing mistakes it may have ([slips]). */
    fun nearly(q: String, t: String): Boolean = when (slips(q)) { 0 -> q == t; 1 -> osaAtMostOne(q, t); else -> osaAtMostTwo(q, t) }

    /** [osaAtMostOne] with two: after the first difference each way to mend it is tried, the rest may have one more. */
    fun osaAtMostTwo(a: String, b: String): Boolean {
        val la = a.length; val lb = b.length
        if (kotlin.math.abs(la - lb) > 2) return false
        var i = 0
        while (i < la && i < lb && a[i] == b[i]) i++
        if (la - i <= 2 && lb - i <= 2) return true
        return i < la && i < lb && rest(a, i + 1, b, i + 1) || i < la && rest(a, i + 1, b, i) || i < lb && rest(a, i, b, i + 1) ||
            i + 1 < la && i + 1 < lb && a[i] == b[i + 1] && a[i + 1] == b[i] && rest(a, i + 2, b, i + 2)
    }

    /** [a] from [i] on and [b] from [k] on differ by at most one mistake. */
    private fun rest(a: String, i: Int, b: String, k: Int): Boolean {
        val la = a.length; val lb = b.length
        if (kotlin.math.abs((la - i) - (lb - k)) > 1) return false
        var x = i; var y = k
        while (x < la && y < lb && a[x] == b[y]) { x++; y++ }
        val ra = la - x; val rb = lb - y
        if (ra <= 1 && rb <= 1) return true
        if (ra == rb) return a.regionMatches(x + 1, b, y + 1, ra - 1) ||
            a[x] == b[y + 1] && a[x + 1] == b[y] && a.regionMatches(x + 2, b, y + 2, ra - 2)
        return if (ra > rb) a.regionMatches(x + 1, b, y, rb) else b.regionMatches(y + 1, a, x, ra)
    }

    private fun withinOneEdit(q: String, t: String): Boolean {
        if (kotlin.math.abs(q.length - t.length) <= 1 && osaAtMostOne(q, t)) return true
        // Typo inside a prefix of a longer word: compare with the start of t (same length ±1).
        if (t.length > q.length) {
            for (len in (q.length - 1)..(q.length + 1)) {
                if (len in 1 until t.length && osaAtMostOne(q, t, len)) return true
            }
        }
        return false
    }

    /**
     * True when [a] and the first [lb] chars of [b] differ by at most one substitution, insertion,
     * deletion or adjacent swap. No allocations (runs for every word of the index).
     */
    fun osaAtMostOne(a: String, b: String, lb: Int = b.length): Boolean {
        val la = a.length
        if (kotlin.math.abs(la - lb) > 1) return false
        var i = 0
        while (i < la && i < lb && a[i] == b[i]) i++
        if (i == la && i == lb) return true
        if (la == lb) {
            // substitution or adjacent swap at i
            if (a.regionMatches(i + 1, b, i + 1, la - i - 1)) return true
            return i + 1 < la && a[i] == b[i + 1] && a[i + 1] == b[i] && a.regionMatches(i + 2, b, i + 2, la - i - 2)
        }
        // one insertion/deletion at i
        return if (la > lb) a.regionMatches(i + 1, b, i, lb - i) else b.regionMatches(i + 1, a, i, la - i)
    }
}
