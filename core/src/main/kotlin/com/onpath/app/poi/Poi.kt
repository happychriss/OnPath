package com.onpath.app.poi

/** One OSM point of interest from pois.geojson (all data is OpenStreetMap, ODbL). */
data class Poi(
    val id: String,
    val kind: String,
    val name: String?,
    val lat: Double,
    val lon: Double,
    val ele: Int? = null,
    val openingHours: String? = null,
    val phone: String? = null,
    val website: String? = null,
    val wikipedia: String? = null,
    val cuisine: String? = null,
    /** Its other names, for the search only: a second language, the lift's line ("alt", joined by „|“; maps before have none). */
    val alt: List<String> = emptyList(),
) {
    val kindInfo: PoiKind get() = PoiKinds.of(kind)

    /** Name, or the kind label in the app's language when unnamed. */
    fun title(): String = name ?: kindInfo.label

    /** "pizza;regional" -> "Pizza, Regional". */
    val cuisineLabel: String?
        get() = cuisine?.split(';', ',')?.map { it.trim().replace('_', ' ') }?.filter { it.isNotEmpty() }
            ?.joinToString(", ") { s -> s.replaceFirstChar { it.uppercase() } }?.ifEmpty { null }

    /** OSM opening_hours split into display lines ("Mo-Fr 08:00-18:00; Sa 08:00-12:00" -> 2 lines). */
    val openingHoursLines: List<String>
        get() = openingHours?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    /** First phone number when several are given ("+39 1; +39 2"). */
    val firstPhone: String? get() = phone?.split(';')?.firstOrNull()?.trim()?.ifEmpty { null }

    companion object {
        /** Pure mapping from GeoJSON properties (values may be String / Number / null). */
        fun fromProperties(props: Map<String, Any?>, lat: Double, lon: Double): Poi? {
            fun str(k: String): String? = props[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            val kind = str("kind") ?: return null
            val ele = props["ele"].let { v ->
                when (v) {
                    is Number -> v.toDouble()
                    null -> null
                    else -> v.toString().replace(",", ".").trim().toDoubleOrNull()
                }
            }?.let { Math.round(it).toInt() }
            return Poi(
                id = str("id") ?: "${kind}@$lat,$lon",
                kind = kind,
                name = str("name"),
                lat = lat, lon = lon,
                ele = ele,
                openingHours = str("opening_hours"),
                phone = str("phone"),
                website = str("website"),
                wikipedia = str("wikipedia"),
                cuisine = str("cuisine"),
                alt = str("alt")?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
            )
        }
    }
}
