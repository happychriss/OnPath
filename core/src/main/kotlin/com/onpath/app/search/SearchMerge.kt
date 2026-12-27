package com.onpath.app.search

import com.onpath.app.data.Geo

/** Merging offline and online results. */
object SearchMerge {
    const val SAME_PLACE_M = 100.0

    /**
     * Same place: one of the names matches (normalised) and they are less than 100 m apart; of one kind also one language of a
     * name with two („Marling“ on the map, „Marling - Marlengo“ online; user-eye test 2026-12-27).
     */
    fun samePlace(a: Place, b: Place): Boolean {
        if (Geo.distance(a.lat, a.lon, b.lat, b.lon) >= SAME_PLACE_M) return false
        return shareName(a.names, b.names) || a.kind == b.kind && shareName(SearchText.fullNames(a.names), SearchText.fullNames(b.names))
    }

    /** One of the names (normalised) is the same. */
    private fun shareName(a: List<String>, b: List<String>): Boolean {
        val an = a.map { SearchText.normalize(it) }.toSet()
        return b.any { SearchText.normalize(it) in an }
    }

    /** The same first name (normalised). */
    fun sameName(a: Place, b: Place): Boolean = SearchText.normalize(a.name) == SearchText.normalize(b.name)

    /** One place from two sources is one row: the same OpenStreetMap object, [samePlace], [sameTown] or [sameWide]. */
    fun oneRow(a: Place, b: Place): Boolean = a.id == b.id || osmKey(a)?.let { it == osmKey(b) } == true ||
        samePlace(a, b) || sameTown(a, b) || sameWide(a, b)

    /** The OpenStreetMap object of an id („o:W400064318“ from the online search, „w400064318“ from the map), or null. */
    private fun osmKey(p: Place): String? = p.id.removePrefix("o:").lowercase().takeIf { OSM_ID.matches(it) }

    private val OSM_ID = Regex("[nwr][0-9]+")

    /**
     * A wide place (an airport, a park) whose sources put its point elsewhere: the same full name of two words or more, the
     * same kind, under [SAME_WIDE_M] apart. Not two branches of one chain: their kinds are left out, and two different
     * addresses are two places.
     */
    private fun sameWide(a: Place, b: Place): Boolean {
        if (a.kind != b.kind || a.sub != b.sub || a.kind in BRANCHES || a.name == null || b.name == null) return false
        if (' ' !in SearchText.normalize(a.name) || !sameName(a, b)) return false
        if (a.address != null && b.address != null && SearchText.normalize(a.address) != SearchText.normalize(b.address)) return false
        return Geo.distance(a.lat, a.lon, b.lat, b.lon) < SAME_WIDE_M
    }

    const val SAME_WIDE_M = 2_000.0

    /** Kinds that stand twice under one name close by (stops, shops, inns, car parks); streets have [sameStreet]. */
    private val BRANCHES = setOf("bus", "tram", "shop", "store", "bike_shop", "restaurant", "cafe", "bar", "fast_food", "hotel", "guest_house",
        "parking", "toilets", "charging", "water", "info", "street", "address")

    /** The two sides (or bays) of one bus stop, the S-Bahn's and the U-Bahn's station, a lift's station and its building: the same name, less than [SAME_STOP_M] apart. */
    fun sameStop(a: Place, b: Place): Boolean = a.kind == b.kind && a.kind in STOPS && a.name != null && b.name != null &&
        sameName(a, b) && Geo.distance(a.lat, a.lon, b.lat, b.lon) < SAME_STOP_M

    const val SAME_STOP_M = 250.0

    /** One place mapped twice: the same kind and name, less than [SAME_ROW_M] apart (a hut as a point and as its building). */
    fun sameRow(a: Place, b: Place): Boolean = a.kind == b.kind && a.name != null && b.name != null && sameName(a, b) &&
        Geo.distance(a.lat, a.lon, b.lat, b.lon) < SAME_ROW_M

    const val SAME_ROW_M = 30.0
    private val STOPS = setOf("bus", "tram", "train", "lift", "ferry")

    /**
     * One town from two sources: a common name, both a settlement ([SearchKinds.SETTLEMENTS]), at most [SAME_TOWN_M] apart
     * (each source has its own centre). A station, a stop or a province is never the town.
     */
    fun sameTown(a: Place, b: Place): Boolean = isTown(a) && isTown(b) &&
        Geo.distance(a.lat, a.lon, b.lat, b.lon) <= SAME_TOWN_M && shareName(a.names, b.names)

    const val SAME_TOWN_M = 10_000.0

    fun isTown(p: Place): Boolean = p.kind == "place" && p.sub in SearchKinds.SETTLEMENTS

    /** A row of the [TownList]: it gives way to the same town from OpenStreetMap. */
    fun fromTownList(p: Place): Boolean = p.id.startsWith(TownList.ID)

    /** [osm] with the other names of the list's row for the same town: „Merano“ finds the „Meran“ of OpenStreetMap. */
    fun withListNames(osm: Place, list: List<Place>): Place {
        val same = list.firstOrNull { fromTownList(it) && sameTown(it, osm) } ?: return osm
        return osm.copy(alt = (osm.alt + same.names).filter { it != osm.name }.distinct())
    }

    /** Online results not already among the offline ones (the offline copy wins: it has more details). */
    fun onlineExtras(offline: List<Place>, online: List<Place>): List<Place> =
        online.filter { o -> offline.none { oneRow(it, o) || sameStreet(it, o) } }

    /** An offline street (point anywhere on it) and the online search's piece of it: same name, under 2 km apart. */
    private fun sameStreet(off: Place, on: Place): Boolean {
        if (on.kind != "street" || off.kind != "street" || Geo.distance(off.lat, off.lon, on.lat, on.lon) >= 2000.0) return false
        val n = SearchText.normalize(on.name)
        return off.alt.any { SearchText.normalize(it) == n }
    }
}
