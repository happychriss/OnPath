package com.onpath.app.search

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import java.net.URLEncoder

/**
 * An online place / address search. Results must be data we may show on our own (OSM) map –
 * so no Google APIs (their terms forbid showing results on a non-Google map); Google is a link-out only.
 * The one there is: OnPath's own ([OwnSearchProvider]); an interface for the tests.
 */
fun interface SearchProvider {
    /** Blocking; call off the main thread. Throws on network errors (callers stay silent). [lat] / [lon]: the search's centre. */
    fun search(query: String, lat: Double, lon: Double): List<Place>
}

/** The own search's answer (GeoJSON in the form the Photon geocoder made common) → [Place]s (pure, unit-tested). */
object SearchAnswerParser {

    fun parse(json: String): List<Place> {
        val root = try { JsonParser.parseString(json) } catch (e: Exception) {
            Problems.warn("search", "Online search answer unreadable; no online results", e); return emptyList()
        }
        val feats = (root as? JsonObject)?.get("features") as? com.google.gson.JsonArray ?: return emptyList()
        val out = ArrayList<Place>()
        for (f in feats) {
            val o = f as? JsonObject ?: continue
            val coords = ((o.get("geometry") as? JsonObject)?.get("coordinates") as? com.google.gson.JsonArray) ?: continue
            if (coords.size() < 2) continue
            val lon = coords[0].asDoubleOrNull() ?: continue
            val lat = coords[1].asDoubleOrNull() ?: continue
            val p = o.get("properties") as? JsonObject ?: JsonObject()
            fun s(k: String) = p.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
            val key = s("osm_key") ?: ""; val value = s("osm_value") ?: ""
            // Not places you can go to: an administrative area's "centre" is just a point somewhere inside it (the
            // province's centroid lies in a forest, not in the town), likewise traffic signs. National parks and
            // protected areas are boundaries too, but a goal in themselves (owner, „Torres del Paine“).
            if (skipped(key, value)) continue
            val (kind, sub) = kindOf(key, value, s("type"))
            val street = listOfNotNull(s("street"), s("housenumber")).joinToString(" ").ifEmpty { null }
            val name = s("name") ?: street ?: continue
            val exact = s("exact")?.toBooleanStrictOrNull()
            // the own search sends a town's two names in one („Bozen / Bolzano“): each is its name, so it is one row with the town list's
            val names = if (exact != null && kind == "place") name.split(" / ").map { it.trim() }.filter { it.isNotEmpty() && it != name } else emptyList()
            val address = addressLine(name, kind, street, s("postcode"), s("city") ?: s("town") ?: s("village"),
                s("district"), s("county"), s("state"), s("country"))
            val id = "o:" + (s("osm_type") ?: "?") + (s("osm_id") ?: "$lat,$lon,${SearchText.normalize(name)}")
            out += Place(id, name, kind, lat, lon, ele = null, sub = sub, address = address, source = Place.Source.ONLINE, extent = if (kind == "park") extentOf(p) else null,
                cc = s("countrycode")?.uppercase(), town = s("city") ?: s("town") ?: s("village"),
                alt = names, exact = exact)
        }
        return dedupe(out)
    }

    /** The answer's „extent“ [minLon, maxLat, maxLon, minLat] as [west, south, east, north]; null when missing or not 4 numbers. */
    private fun extentOf(p: JsonObject): List<Double>? {
        val a = p.get("extent") as? com.google.gson.JsonArray ?: return null
        if (a.size() != 4) return null
        val v = (0 until 4).map { a[it].asDoubleOrNull()?.takeIf { d -> d.isFinite() } ?: return null }
        return listOf(minOf(v[0], v[2]), minOf(v[1], v[3]), maxOf(v[0], v[2]), maxOf(v[1], v[3]))
    }

    // expected: a feature with a non-numeric coordinate is skipped
    private fun JsonElement.asDoubleOrNull(): Double? = try { asDouble } catch (_: Exception) { null }

    private val SKIP_HIGHWAY = setOf("traffic_signals", "traffic_sign", "stop", "give_way", "crossing")

    /** OSM boundaries the search keeps (owner): a park is a goal; every other boundary is an area's centroid. */
    private val KEPT_BOUNDARIES = setOf("national_park", "protected_area")

    /** True for an OSM object the online search never shows. Pure. */
    fun skipped(key: String, value: String): Boolean =
        (key == "boundary" && value !in KEPT_BOUNDARIES) || (key == "highway" && value in SKIP_HIGHWAY)

    /** OSM key/value → our kind (+ place class). */
    fun kindOf(key: String, value: String, type: String? = null): Pair<String, String?> = when (key) {
        "place" -> when (value) {
            "city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "isolated_dwelling", "locality" -> "place" to value
            "house" -> "address" to null
            // an island, islet or archipelago is a place of its own: „Insel“, weighed like a village (Santo Antão, 2026-12-28)
            "island", "islet", "archipelago" -> "place" to "island"
            else -> "place" to null
        }
        "tourism" -> when (value) {
            "alpine_hut" -> "hut" to null
            "wilderness_hut" -> "bivouac" to null
            "camp_site", "caravan_site" -> "camping" to null
            "hotel", "motel" -> "hotel" to null
            "guest_house" -> "guest_house" to null
            "hostel" -> "hostel" to null
            "viewpoint" -> "viewpoint" to null
            "museum" -> "museum" to null
            "information" -> "info" to null
            "picnic_site" -> "picnic" to null
            "attraction", "theme_park", "zoo" -> "attraction" to null
            else -> "other" to value
        }
        "natural" -> when (value) {
            "peak", "volcano" -> "peak" to null
            "saddle" -> "saddle" to null
            "spring" -> "spring" to null
            "waterfall" -> "waterfall" to null
            "cave_entrance" -> "cave" to null
            "water" -> "lake" to null
            else -> "other" to value
        }
        "mountain_pass" -> "saddle" to null
        "boundary" -> "park" to null // only parks get here (skipped)
        "leisure" -> if (value == "nature_reserve" || value == "park") "park" to null else "other" to value
        "aeroway" -> if (value == "aerodrome" || value == "airport" || value == "airstrip") "airfield" to null else "other" to value
        "waterway" -> if (value == "waterfall") "waterfall" to null else "other" to value
        "historic" -> when (value) { "castle" -> "castle" to null; "ruins" -> "ruins" to null; else -> "other" to value }
        "highway" -> when (value) {
            "bus_stop" -> "bus" to null
            "via_ferrata" -> "via_ferrata" to null
            "emergency_access_point" -> "rescue" to null
            else -> "street" to null
        }
        "railway" -> when (value) { "station", "halt", "stop" -> "train" to null; "tram_stop" -> "tram" to null; else -> "other" to value }
        "emergency" -> if (value == "phone") "rescue" to null else "other" to value
        "public_transport" -> "bus" to null
        "aerialway" -> "lift" to null
        "amenity" -> when (value) {
            "restaurant" -> "restaurant" to null
            "cafe" -> "cafe" to null
            "bar", "pub", "biergarten" -> "bar" to null
            "fast_food" -> "fast_food" to null
            "drinking_water", "fountain", "water_point" -> "water" to null
            "shelter" -> "shelter" to null
            "parking" -> "parking" to null
            "ferry_terminal" -> "ferry" to null
            "toilets" -> "toilets" to null
            "bus_station" -> "bus" to null
            "place_of_worship" -> "church" to null
            "charging_station" -> "charging" to null
            "bicycle_repair_station" -> "bike_shop" to null
            else -> "other" to value
        }
        "shop" -> when (value) {
            "supermarket", "convenience", "bakery", "butcher", "greengrocer", "deli", "farm" -> "shop" to null
            "bicycle" -> "bike_shop" to null
            else -> "store" to value
        }
        "building" -> "address" to null
        else -> if (type == "house") "address" to null else if (type == "street") "street" to null else "other" to value.ifEmpty { null }
    }

    /**
     * Readable second line. Addresses/POIs: "Hauptstraße 3, 39012 Meran"; places: "Burggrafenamt, Südtirol".
     * Never repeats the name.
     */
    fun addressLine(name: String, kind: String, street: String?, postcode: String?, city: String?,
                    district: String?, county: String?, state: String?, country: String?): String? {
        val parts = if (kind == "place") listOfNotNull(city, county, state)
        else listOfNotNull(street, listOfNotNull(postcode, city ?: district).joinToString(" ").ifEmpty { null }, if (city == null) county else null)
        return parts.filter { it != name }.distinct().joinToString(", ").ifEmpty { country?.takeIf { it != name } }
    }

    /** Same normalised name within 100 m, one town ([SearchMerge.sameTown]), or pieces of one street (same name and town): keep the first. */
    fun dedupe(list: List<Place>): List<Place> {
        val out = ArrayList<Place>()
        for (p in list) if (out.none { SearchMerge.samePlace(it, p) || SearchMerge.sameTown(it, p) || sameStreet(it, p) }) out += p
        return out
    }

    private fun sameStreet(a: Place, b: Place) = a.kind == "street" && b.kind == "street" && a.town == b.town &&
        SearchMerge.sameName(a, b) && Geo.distance(a.lat, a.lon, b.lat, b.lon) < 5000
}

/**
 * Ranks online results (pure, unit-tested): a result in a town named in the query wins, then the user's country, then
 * distance; the place further up in the answer only breaks near ties. The rows of OnPath's own search ([Place.exact]) keep
 * the order they came in ([ownOrder]): it has weighed all that already.
 */
object OnlineRanking {
    fun rank(results: List<Place>, refLat: Double, refLon: Double, userCc: String?, queryTowns: Set<String>,
             query: String = ""): List<Place> {
        val q = SearchText.normalize(query)
        return results.withIndex().sortedByDescending { (i, p) ->
            val d = Geo.distance(refLat, refLon, p.lat, p.lon)
            var s = -ORDER_STEP * i - SearchRanking.distancePenalty(d)
            if (userCc != null && p.cc == userCc) s += 15.0
            if (p.town != null && SearchText.normalize(p.town) in queryTowns) s += SearchRanking.QUERY_TOWN_BONUS
            // a town / city named exactly like the query is what was meant, however far ("New York"; owner)
            if (q.isNotEmpty() && p.kind == "place" && p.name != null && SearchText.normalize(p.name) == q) s += EXACT_PLACE_BONUS
            s
        }.map { it.value }.let { ownOrder(it, results) }
    }

    /**
     * [sorted] with its rows of OnPath's own search ([Place.exact]) in the order they came in [answer]; every other row stays
     * where it is. Only moved, never added or lost: a row that [answer] does not have comes after the others.
     */
    fun ownOrder(sorted: List<Place>, answer: List<Place>): List<Place> {
        val slots = sorted.indices.filter { sorted[it].exact != null }
        val rows = slots.map { sorted[it] }.sortedBy { row ->
            answer.indexOfFirst { it.id == row.id || SearchMerge.samePlace(it, row) }.let { if (it < 0) Int.MAX_VALUE else it }
        }
        val out = sorted.toMutableList()
        slots.forEachIndexed { i, at -> out[at] = rows[i] }
        return out
    }

    /**
     * What one place further down in the service's answer costs: little enough that the namesake 60 km away passes the ones 500 km
     * away from the last row, enough that among goals equally far away (Yosemite's park and its streets) the important one leads.
     */
    private const val ORDER_STEP = 0.5

    /** Larger than the distance penalty of the far side of the world (10 · ln(20 000 km) ≈ 99). */
    const val EXACT_PLACE_BONUS = 100.0

    /** Town names a query may mean: its words and word pairs, plus all language variants of known towns. */
    fun queryTowns(text: String, known: List<AddressFile.Town>): Set<String> {
        val t = SearchText.tokens(text)
        val out = HashSet<String>(t)
        for (i in 0 until t.size - 1) out += t[i] + " " + t[i + 1]
        for (k in known) out += k.norms
        return out
    }
}

/** Google Maps text search as a link-out (nothing from Google is fetched or stored). */
object GoogleSearchLink {
    /** Google ranks by the device's location itself; the documented search URL has no bias parameter. */
    fun url(query: String): String =
        "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
}
