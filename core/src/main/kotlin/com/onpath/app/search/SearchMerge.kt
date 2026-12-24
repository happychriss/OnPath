package com.onpath.app.search

import com.onpath.app.data.Geo

/** Merging offline and online results. */
object SearchMerge {
    const val SAME_PLACE_M = 100.0

    /** Same place: one of the names matches (normalised) and they are less than 100 m apart. */
    fun samePlace(a: Place, b: Place): Boolean {
        if (Geo.distance(a.lat, a.lon, b.lat, b.lon) >= SAME_PLACE_M) return false
        val an = (listOfNotNull(a.name) + a.alt).map { SearchText.normalize(it) }.toSet()
        return (listOfNotNull(b.name) + b.alt).any { SearchText.normalize(it) in an }
    }

    /** The two sides (or bays) of one bus stop: both stops, the same name, less than 100 m apart. */
    fun sameStop(a: Place, b: Place): Boolean = a.kind == "bus" && b.kind == "bus" && a.name != null && b.name != null &&
        SearchText.normalize(a.name) == SearchText.normalize(b.name) && Geo.distance(a.lat, a.lon, b.lat, b.lon) < SAME_PLACE_M

    /**
     * One town from two sources: a common name, both a settlement ([SearchKinds.SETTLEMENTS]), at most [SAME_TOWN_M] apart
     * (each source has its own centre). A station, a stop or a province is never the town.
     */
    fun sameTown(a: Place, b: Place): Boolean = isTown(a) && isTown(b) &&
        Geo.distance(a.lat, a.lon, b.lat, b.lon) <= SAME_TOWN_M && names(b).any { it in names(a) }

    const val SAME_TOWN_M = 10_000.0

    fun isTown(p: Place): Boolean = p.kind == "place" && p.sub in SearchKinds.SETTLEMENTS

    /** A row of the [TownList]: it gives way to the same town from OpenStreetMap. */
    fun fromTownList(p: Place): Boolean = p.id.startsWith(TownList.ID)

    private fun names(p: Place): Set<String> = (listOfNotNull(p.name) + p.alt).map { SearchText.normalize(it) }.toSet()

    /** [osm] with the other names of the list's row for the same town: „Merano“ finds the „Meran“ of OpenStreetMap. */
    fun withListNames(osm: Place, list: List<Place>): Place {
        val same = list.firstOrNull { fromTownList(it) && sameTown(it, osm) } ?: return osm
        return osm.copy(alt = (osm.alt + listOfNotNull(same.name) + same.alt).filter { it != osm.name }.distinct())
    }

    /** Online results not already among the offline ones (the offline copy wins: it has more details). */
    fun onlineExtras(offline: List<Place>, online: List<Place>): List<Place> =
        online.filter { o -> offline.none { samePlace(it, o) || sameTown(it, o) || sameStreet(it, o) } }

    /** An offline street (point anywhere on it) and Photon's piece of it: same name, under 2 km apart. */
    private fun sameStreet(off: Place, on: Place): Boolean {
        if (on.kind != "street" || off.kind != "street" || Geo.distance(off.lat, off.lon, on.lat, on.lon) >= 2000.0) return false
        val n = SearchText.normalize(on.name)
        return off.alt.any { SearchText.normalize(it) == n }
    }
}
