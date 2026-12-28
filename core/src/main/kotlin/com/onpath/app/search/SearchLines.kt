package com.onpath.app.search

import com.onpath.app.data.Format
import com.onpath.strings.*
import java.util.Locale

/** The kept places' and "Recent"'s line format and the Recent rule – pure, shared with the planner (WebKept). */
object SearchLines {
    const val MAX_RECENT = 20

    /**
     * [p] first, the same place not twice, at most [MAX_RECENT]. Picked again from „Zuletzt gesucht“ (no text typed) it keeps
     * the text, the other names and the country it had.
     */
    fun addRecent(recent: List<Place>, p: Place): List<Place> {
        val (before, rest) = recent.partition { it.id == p.id || SearchMerge.samePlace(it, p) }
        val old = before.firstOrNull() ?: return (listOf(p) + rest).take(MAX_RECENT)
        return (listOf(p.copy(searched = p.searched ?: old.searched, alt = p.alt.ifEmpty { old.alt }, cc = p.cc ?: old.cc)) + rest).take(MAX_RECENT)
    }

    /**
     * A search result's second line, app (SearchScreen) and planner (WebSearch) alike: „Schutzhütte · auf 2.325 m · bei Marling · 3,4 km“ –
     * kind (not when it is the title), second name, a lift's line, the height marked as such, the municipality, the town it was
     * found at ([SearchHit.via]), the distance, near the route, online.
     */
    fun subtitle(h: SearchHit): String = subtitleParts(h).let { (head, far, tail) -> head + far + tail }

    /** [subtitle] in three, with their dots: before the distance, the distance (never cut short), after it (cut short first). */
    fun subtitleParts(h: SearchHit): Triple<String, String, String> {
        val p = h.place
        val said = listOfNotNull(p.name, p.second, p.municipality).map { SearchText.normalize(it) }
        val line = if (p.kind == "lift") p.alt.firstOrNull { a -> SearchText.normalize(a).let { it.isNotEmpty() && it !in said } } else null
        val via = h.via?.takeIf { v -> SearchText.normalize(v).let { n -> n.isNotEmpty() && said.none { it == n } } }
        return Triple(listOfNotNull(p.kindLine, p.second, line, p.ele?.let { Txt.s(Res.string.search_height, Format.whole(it.toDouble())) }, p.municipality,
            via?.let { Txt.s(Res.string.search_at_place, it) }).joinToString(" · "), Format.distance(h.distanceM), listOfNotNull(
            if (h.nearRoute) Txt.s(Res.string.search_near_route) else null,
            if (p.source == Place.Source.ONLINE && !h.kept) Txt.s(Res.string.search_online) else null).joinToString("") { " · $it" }).let { (head, far, tail) -> Triple(head, if (head.isEmpty()) far else " · $far", tail) }
    }

    fun clean(s: String?) = s.orEmpty().replace('\t', ' ').replace('\n', ' ')

    fun encode(p: Place): String = listOf(p.id, clean(p.name), p.kind, p.sub.orEmpty(),
        String.format(Locale.ROOT, "%.6f", p.lat), String.format(Locale.ROOT, "%.6f", p.lon),
        p.ele?.toString().orEmpty(), clean(p.address), p.source.name,
        clean(p.town), clean(p.village), if (p.shared) "s" else "").joinToString("\t")

    /** „Zuletzt gesucht“ only, on the device: [encode] plus what finds the place again – country, other names, the text it was picked by. */
    fun encodeRecent(p: Place): String = listOf(encode(p), clean(p.cc), p.alt.joinToString("|") { clean(it).replace('|', ' ') },
        clean(p.searched)).joinToString("\t")

    fun decode(l: String): Place? {
        val p = l.split('\t'); if (p.size < 9) return null
        return Place(p[0], p[1].ifEmpty { null }, p[2], p[4].toDoubleOrNull() ?: return null, p[5].toDoubleOrNull() ?: return null,
            p[6].toIntOrNull(), p[3].ifEmpty { null }, p[7].ifEmpty { null },
            // expected: unknown/old source name → POI
            runCatching { Place.Source.valueOf(p[8]) }.getOrDefault(Place.Source.POI),
            // fields 10–11 (town, village) are missing in older entries
            town = p.getOrNull(9)?.ifEmpty { null }, village = p.getOrNull(10)?.ifEmpty { null },
            // field 12: shared into OnPath (missing in older entries)
            shared = p.getOrNull(11) == "s",
            // fields 13–15: [encodeRecent] only
            cc = p.getOrNull(12)?.ifEmpty { null }, alt = p.getOrNull(13).orEmpty().split('|').filter { it.isNotEmpty() },
            searched = p.getOrNull(14)?.ifEmpty { null })
    }
}
