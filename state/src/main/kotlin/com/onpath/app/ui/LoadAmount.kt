package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.strings.*

/**
 * How much one load is, in the one line every download says (owner 2026-12-25: whenever the app loads something, the size
 * stands there): map areas, their region packages and routing data in one sum. Every size known: „23 MB“ before, „8 von
 * 23 MB“ while it loads. A size not known yet (the server still builds the area): „unter 60 MB“ – the largest measured, never a
 * guess at the likely size –, and once bytes come „8 MB geladen, insgesamt unter 60 MB“: the whole is never left out. Pure.
 */
data class LoadAmount(
    /** Bytes of everything whose size is known. */
    val known: Long,
    /** Of all: on the phone already. */
    val got: Long = 0,
    /** Map areas whose size nobody has said yet. */
    val unknownAreas: Int = 0,
    /** The most the rest without a size can be (routing parts, a package alone). */
    val unknownRest: Long = 0,
    /** Of [known] and [unknownRest]: region packages – the most of an unknown area holds them already. */
    val packages: Long = 0,
    /** What the question before the load said it is about (0 = none asked): it stands while a size is unknown, never less than what is known. */
    val about: Long = 0,
) {
    val exact: Boolean get() = unknownAreas <= 0 && unknownRest <= 0

    /** The size is not known, but the question said about how much: the same number goes on. */
    private val asAsked: Boolean get() = !exact && about > 0

    /** At most this many MB, in steps of 5 while something is unknown. */
    val mostMb: Int get() = if (exact) up(known) else (up(known + unknownRest - (if (unknownAreas > 0) packages else 0L)) + newAreasMb(unknownAreas) + 4) / 5 * 5

    /** How much of it is here, 0..99 (100 is „everything joined“, never said by bytes); null = nothing to load. */
    val percent: Int? get() {
        val all = if (exact) known else if (asAsked) maxOf(about, known) else mostMb * MB
        return if (all <= 0) null else (got.coerceIn(0, all) * 100 / all).toInt().coerceAtMost(99)
    }

    /** What is here of [known], in whole MB; all of it is the whole („2 von 2 MB“, never „1 von 2“ for 1.6 MB). */
    private val gotOfKnown: Int get() = if (got >= known) up(known) else (got.coerceAtLeast(0) / MB).toInt()

    /** The line; null = nothing to load. */
    val text: String? get() {
        val gotMb = (got / MB).toInt()
        return when {
            exact && known <= 0 -> null
            exact && got <= 0 -> Txt.s(Res.string.maps_bytes, up(known))
            exact -> Txt.s(Res.string.maps_bytes_count, gotOfKnown, up(known))
            asAsked -> aboutText(gotMb)
            gotMb <= 0 -> Txt.s(Res.string.maps_bytes_under, mostMb)
            else -> Txt.s(Res.string.maps_bytes_got, gotMb, mostMb)
        }
    }

    /** „etwa 370 MB“, once bytes came „8 von etwa 370 MB“. */
    private fun aboutText(gotMb: Int): String = up(maxOf(about, known)).let { all ->
        if (gotMb <= 0) Txt.s(Res.string.maps_bytes_about, all) else Txt.s(Res.string.maps_bytes_count_about, gotMb, all) }

    /** The sign's amount beside its words, while it loads: „8 von 23 MB“; the whole not known yet: „unter 60 MB“, never only what is here (it reads as the whole); null = nothing to say. */
    val signText: String? get() = when {
        asAsked -> text
        !exact -> Txt.s(Res.string.maps_bytes_under, mostMb)
        known <= 0 -> null
        else -> Txt.s(Res.string.maps_bytes_count, gotOfKnown, up(known))
    }

    companion object {
        private const val MB = 1_048_576L
        /** Whole MB of [bytes], rounded up – every place that says a size of a load. */
        fun up(bytes: Long): Int = ((bytes + MB - 1) / MB).toInt()

        /**
         * The largest [n] neighbouring map areas together with their region package, rounded up (all 4,830 built areas measured
         * 2026-12-25: 57 MB Paris, 83, 107, 127 MB Holland); every further one 30 MB.
         */
        private val NEW_AREAS_MB = intArrayOf(0, 60, 85, 110, 130)
        private const val FURTHER_AREA_MB = 30
        fun newAreasMb(n: Int): Int = NEW_AREAS_MB[n.coerceIn(0, 4)] + (n - 4).coerceAtLeast(0) * FURTHER_AREA_MB

        /** No region package is larger (the largest measured: 3.5 MB). */
        const val PACKAGE_MAX_BYTES = 4L * MB

        /** What [areas] and [routing] still are, before anything of them loads (a question, a load that waits). */
        fun of(areas: Collection<CellId>, states: Map<CellId, CellState>, known: (CellId) -> Long?, routing: LoadAmount? = null): LoadAmount {
            val sizes = areas.map { MapLoads.knownBytes(states[it], null) ?: known(it) }
            return LoadAmount(sizes.sumOf { it ?: 0L }, areas.sumOf { (states[it] as? CellState.Downloading)?.doneBytes ?: 0L }, sizes.count { it == null }) + routing
        }
    }

    operator fun plus(o: LoadAmount?): LoadAmount = if (o == null) this else
        LoadAmount(known + o.known, got + o.got, unknownAreas + o.unknownAreas, unknownRest + o.unknownRest, packages + o.packages, maxOf(about, o.about))
}

/** One load of a sum: a region package, the routing data, for the sign a map area too. [total] null = its size is not known, [most] = what it is at most then. */
data class BesideLoad(val key: String, val got: Long, val total: Long?, val most: Long, /** It is on the phone. */ val done: Boolean = false,
                      /** A region package. */ val pack: Boolean = false,
                      /** A map area: without a size it counts as one of [LoadAmount.unknownAreas], as in the window ([most] is not used). */ val area: Boolean = false)

/** The loads beside one wait, remembered: what arrived meanwhile still counts, what was on the phone before never does. */
class BesideSum {
    private val seen = LinkedHashMap<String, BesideLoad>()

    fun next(now: List<BesideLoad>): LoadAmount {
        val byKey = now.associateBy { it.key }
        for (l in now) if (!l.done) {
            // parts of it arrived (the routing data's parts leave the list one by one): the whole stays, the rest is what is left
            val whole = maxOf(l.total ?: 0L, seen[l.key]?.total ?: 0L)
            seen[l.key] = if (l.total == null) l else l.copy(total = whole, got = (whole - (l.total - l.got)).coerceIn(0L, whole))
        }
        for ((k, l) in seen.toMap()) {
            val n = byKey[k]
            if (n == null) seen.remove(k) // dropped or failed: it does not load any more
            else if (n.done) seen[k] = l.copy(got = l.total ?: n.total ?: l.got, total = l.total ?: n.total ?: l.got)
        }
        return LoadAmount(seen.values.sumOf { it.total ?: 0L }, seen.values.sumOf { it.got }, seen.values.count { it.area && it.total == null },
            seen.values.sumOf { if (it.total == null && !it.area) it.most else 0L },
            seen.values.sumOf { if (it.pack) it.total ?: it.most else 0L })
    }
}
