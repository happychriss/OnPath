package com.onpath.app.search

import com.onpath.app.data.Format
import com.onpath.app.poi.Poi
import com.onpath.app.poi.PoiGroup
import com.onpath.app.poi.PoiKind
import com.onpath.app.poi.PoiKinds
import com.onpath.strings.*
import org.jetbrains.compose.resources.StringResource

/**
 * A place found by the search, or a POI tapped on the map – the shared model behind the place card.
 * Offline places are OpenStreetMap data from the region package; online ones come from OnPath's own search (also OSM).
 * Nothing from Google is ever stored here.
 */
data class Place(
    val id: String,
    val name: String?,
    /** A [PoiKinds] key, or one of the search-only kinds in [SearchKinds] (peak, place, trail …). */
    val kind: String,
    val lat: Double,
    val lon: Double,
    val ele: Int? = null,
    /** Finer class, e.g. "village" for kind "place". */
    val sub: String? = null,
    /** Readable address or region line (online results), e.g. "Hauptstraße 3, 39012 Meran". */
    val address: String? = null,
    val source: Source = Source.POI,
    /** Other names (Italian name, full bilingual name) – searched, not shown. */
    val alt: List<String> = emptyList(),
    /** Full OSM details when the place is a POI from pois.geojson. */
    val poi: Poi? = null,
    /** ISO country code (online results, offline addresses) – for "same country first". */
    val cc: String? = null,
    /** Town / municipality (online results, offline addresses). */
    val town: String? = null,
    /**
     * Offline addresses: the village / fraction shown after the street ("Hauptstraße 5 · Völlan"); [town] is then
     * the municipality ("Lana"), shown small on line 2. Null for everything else.
     */
    val village: String? = null,
    /** A small note that stays on the place card, e.g. "Position from the address" for a shared place. */
    val note: String? = null,
    /** Shared into OnPath (Google Maps → Share → OnPath): "Recent" shows it with a share sign (owner). */
    val shared: Boolean = false,
    /**
     * A park's area from the online search („extent“) as [west, south, east, north]: picking it shows the whole
     * park, not a corner at zoom 14 (captain). Null for everything else.
     */
    val extent: List<Double>? = null,
    /**
     * The text this place was picked by in the search: it finds the place again („Zuletzt gesucht“, [SearchLines]). Stays on
     * the device – never in the backup or the sync.
     */
    val searched: String? = null,
    /**
     * OnPath's own search says itself whether the row fits every typed word (true) or is only near it (false) – it knows more
     * than it sends, e.g. the postcode. Null for every other source: the app looks at the words ([SearchRanking.fullMatch]).
     */
    val exact: Boolean? = null,
    /**
     * The place's name in the app's language (or, for another script, in Latin letters), shown small beside the local [name];
     * null when that one says it already ([PlaceNames]). From the map only, also in [alt]; a kept place does without it.
     */
    val second: String? = null,
) {
    enum class Source { POI, MAP, TRAIL, ONLINE }

    val kindInfo: PoiKind get() = SearchKinds.of(kind, sub)

    /** Its name and its other names. */
    val names: List<String> get() = listOfNotNull(name) + alt

    /** One of its names is the (normalized) text [q]. */
    fun isNamed(q: String): Boolean = names.any { SearchText.normalize(it) == q }

    /** Name, or the kind label in the app's language when unnamed. */
    fun title(): String = name ?: kindInfo.label

    /** The kind for line 2; null when it is the [title] already. */
    val kindLine: String? get() = kindInfo.label.takeIf { name != null }

    /** The line under the [title] in a place's menu, app and planner: kind and height; null when neither says more than the title. */
    val menuLine: String? get() = listOfNotNull(kindLine, ele?.let { Format.meters(it.toDouble()) }).joinToString(" · ").ifEmpty { null }

    /** The municipality for line 2 of an address, when it differs from the village in the name; else null. */
    val municipality: String?
        get() = town?.takeIf { village != null && SearchText.normalize(it) != SearchText.normalize(village) }

    val openingHoursLines: List<String> get() = poi?.openingHoursLines ?: emptyList()

    /** As a [Poi] (for the existing card / pinned-POI logic). */
    fun toPoi(): Poi = poi ?: Poi(id = id, kind = kind, name = name, lat = lat, lon = lon, ele = ele, second = second)

    companion object {
        fun fromPoi(p: Poi): Place = Place(p.id, p.name, p.kind, p.lat, p.lon, p.ele, source = Source.POI, poi = p, alt = p.alt, second = p.second)

        /**
         * A named route point as a place to keep („Merken“ in the point menu, owner). The point keeps only its
         * name and spot, so the kind is "other"; [SavedPlaces.same] matches it by name + spot, so a POI kept from its own
         * menu shows „Gemerkt“ here too.
         */
        fun ofRoutePoint(name: String, lat: Double, lon: Double): Place =
            Place("pt:%.6f,%.6f".format(java.util.Locale.ROOT, lat, lon), name, "other", lat, lon)
    }
}

/** Labels, colours and category chips for search results (POI kinds plus peaks, places, trails, addresses). */
object SearchKinds {
    private const val PEAK = 0xFF8A5A2B
    private const val PLACE = 0xFF3D4F5C
    private const val TRAIL = 0xFFB3541E

    private val extra = listOf(
        PoiKind("peak", PoiGroup.OTHER, "▲", Res.string.search_kind_peak),
        PoiKind("saddle", PoiGroup.OTHER, "⌒", Res.string.search_kind_saddle),
        PoiKind("place", PoiGroup.OTHER, "●", Res.string.search_kind_place),
        PoiKind("trail", PoiGroup.OTHER, "〰", Res.string.search_kind_trail),
        PoiKind("address", PoiGroup.OTHER, "⌂", Res.string.search_kind_address),
        PoiKind("street", PoiGroup.OTHER, "═", Res.string.search_kind_street),
        PoiKind("store", PoiGroup.FOOD, "■", Res.string.search_kind_store),
        PoiKind("park", PoiGroup.SIGHT, "♣", Res.string.search_kind_park),
        PoiKind("attraction", PoiGroup.SIGHT, "★", Res.string.search_kind_attraction),
        PoiKind("lake", PoiGroup.WATER, "≈", Res.string.search_kind_lake),
        PoiKind("airfield", PoiGroup.OTHER, "✈", Res.string.search_kind_airfield),
        PoiKind("ferry", PoiGroup.TRANSPORT, "⛴", Res.string.poi_kind_ferry),
    ).associateBy { it.key }

    private val placeSub: Map<String, StringResource> = mapOf(
        "city" to Res.string.search_place_city, "town" to Res.string.search_place_town,
        "village" to Res.string.search_place_village, "hamlet" to Res.string.search_place_hamlet,
        "suburb" to Res.string.search_place_suburb, "neighbourhood" to Res.string.search_place_neighbourhood,
        "quarter" to Res.string.search_place_quarter, "isolated_dwelling" to Res.string.search_place_isolated_dwelling,
        "locality" to Res.string.search_place_locality, "island" to Res.string.search_place_island,
    )

    /**
     * The settlements ([Place.sub] of kind "place") that lead when named like the query and are one place with their
     * namesake close by ([SearchMerge.sameTown]).
     */
    val SETTLEMENTS = setOf("city", "town", "village", "municipality")

    /** Colour of a kind's icon (ARGB). */
    fun argb(kind: String): Long = when (kind) {
        "peak", "saddle" -> PEAK
        "place", "address", "street" -> PLACE
        "trail" -> TRAIL
        else -> of(kind).group.argb
    }

    fun of(kind: String, sub: String? = null): PoiKind {
        if (kind == "place" && sub != null) placeSub[sub]?.let { return PoiKind("place", PoiGroup.OTHER, "●", it) }
        if (kind == "other") {
            // an OSM value we have no name for ("clothes" -> "Clothes") shows as it is in English; in another language a
            // plain „Ort“, never an English word (user-eye test 2026-12-27: „Attraction“, „Water“)
            return if (sub == null || Txt.language() != "en") PoiKind("other", PoiGroup.OTHER, "•", Res.string.search_kind_place)
            else PoiKind("other", PoiGroup.OTHER, "•", null, sub.replace('_', ' ').replaceFirstChar { it.uppercase() })
        }
        return extra[kind] ?: PoiKinds.of(kind)
    }

    /**
     * Category chips in the search view, in order, with one short word each (owner: Orte · Sehenswert · Essen
     * · Wasser · Bahn · Parken · Schlafen). [kinds] is THE table of which search kinds a chip shows – every kind is in at most one
     * chip, huts excepted (Essen + Schlafen; `SearchTextRulesTest.theOwnersChips`); kinds in none (shops, toilets, bivouacs, trails …) are found by text only. Pure, also
     * compiled by the web planner.
     */
    enum class Category(private val res: StringResource, val kinds: Set<String>) {
        /** Towns, villages, streets and addresses (the offline address hits come along). */
        PLACES(Res.string.search_cat_places, setOf("place", "street", "address")),
        /** Worth a look: peaks, passes, viewpoints, castles, ruins, churches, chapels, caves, museums, waterfalls, via ferratas. */
        SIGHTS(Res.string.search_cat_sights,
            setOf("peak", "saddle", "viewpoint", "castle", "ruins", "church", "chapel", "cave", "museum", "waterfall", "via_ferrata")),
        /** Restaurants, inns, cafés, beer gardens (OSM biergarten → bar), snack bars, huts / Almen. */
        FOOD(Res.string.search_cat_food, setOf("restaurant", "cafe", "bar", "fast_food", "hut")),
        /** Drinking water, fountains, springs. */
        WATER(Res.string.search_cat_water, setOf("water", "spring")),
        /** Train stations, bus and tram stops, cable cars / lifts, ferry landings. */
        TRANSIT(Res.string.search_cat_transit, setOf("train", "bus", "tram", "lift", "ferry")),
        /** Car parks (hiking car parks included). */
        PARKING(Res.string.search_cat_parking, setOf("parking")),
        /**
         * Places to stay (owner, „Schlafen“ last): [PoiKinds.LODGING]. Huts are also in [FOOD] (a hut feeds and
         * beds you) – the one kind in two chips; [of] keeps giving FOOD for it (FOOD comes first).
         */
        SLEEP(Res.string.search_cat_sleep, PoiKinds.LODGING),
        ;
        /** Chip text in the app's language. */
        val label: String get() = Txt.s(res)

        companion object {
            /** The chip a kind belongs to, or null (found by text only). */
            fun of(kind: String): Category? = entries.firstOrNull { kind in it.kinds }
        }
    }

    /** Ranking boost by kind: things hikers and bikers aim for come first. */
    fun boost(kind: String, sub: String?): Double = when (kind) {
        "hut", "peak" -> 12.0
        "bivouac", "viewpoint", "train", "lift", "ferry" -> 8.0
        "place" -> when (sub) { "city", "town" -> 14.0; "village", "municipality", "island" -> 10.0; "suburb" -> 6.0; "hamlet" -> 4.0; else -> 2.0 }
        "saddle", "waterfall", "castle" -> 6.0
        "trail", "shelter", "camping", "spring", "ruins", "museum", "hostel", "via_ferrata" -> 4.0
        "guest_house" -> 3.0
        "hotel" -> 2.0
        "restaurant", "cafe", "water" -> 3.0
        "bus", "tram", "church", "chapel" -> 2.0
        "parking", "toilets", "rescue" -> 0.0
        else -> 1.0
    }
}
