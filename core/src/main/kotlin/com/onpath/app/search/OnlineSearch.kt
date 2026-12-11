package com.onpath.app.search

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * An online place / address search. Results must be data we may show on our own (OSM) map –
 * so no Google APIs (their terms forbid showing results on a non-Google map); Google is a link-out only.
 */
interface SearchProvider {
    /** Display name for attribution, e.g. "Photon · © OpenStreetMap". */
    val attribution: String

    /** Blocking; call off the main thread. Throws on network errors (callers stay silent). */
    fun search(query: String, lat: Double, lon: Double, limit: Int = 10): List<Place>
}

/** Photon geocoder by Komoot (OpenStreetMap data): https://photon.komoot.io */
class PhotonProvider(
    private val userAgent: String,
    private val baseUrl: String = BASE_URL,
    private val timeoutMs: Int = 6000,
) : SearchProvider {
    override val attribution = "Photon · © OpenStreetMap"

    fun url(query: String, lat: Double, lon: Double, limit: Int): String = urlOf(baseUrl, query, lat, lon, limit)

    /** The same search for places only (towns, regions, countries) – far big cities are not lost behind shops. */
    fun placesUrl(query: String, lat: Double, lon: Double, limit: Int): String = placesUrlOf(baseUrl, query, lat, lon, limit)

    /**
     * Two requests (owner: a far city like "New York" must not be lost behind nearby shops – the location bias wins
     * over it): [requests] – the normal one, and one for places only, merged with [mergePlaces]. The places
     * request failing never costs the normal results.
     */
    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val (mainUrl, placesUrl) = requests(query, lat, lon, limit, baseUrl)
        val main = get(mainUrl)
        val places = try { get(placesUrl) } catch (e: Exception) {
            Problems.info("search", "Online search for places failed; shown without it", e); emptyList()
        }
        return mergePlaces(query, places, main)
    }

    private fun get(u: String): List<Place> {
        val c = URL(u).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", "application/json")
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val body = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return PhotonParser.parse(body)
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val BASE_URL = "https://photon.komoot.io/api/"
        /** Rows asked of the normal request (the app's SearchSession, the web planner). */
        const val LIMIT = 10

        /**
         * THE requests of an online search, in order: the normal one, then the places-only one (owner 2026-11-27: app and
         * planner send exactly these – the planner had only the first and lost „Berlin“ near Hilden). Pure: the web
         * planner fetches them itself (WebApi.photonUrls).
         */
        fun requests(query: String, lat: Double, lon: Double, limit: Int = LIMIT, base: String = BASE_URL): List<String> =
            listOf(urlOf(base, query, lat, lon, limit), placesUrlOf(base, query, lat, lon, PLACES_LIMIT))

        fun urlOf(base: String, query: String, lat: Double, lon: Double, limit: Int, zoom: Int = 12,
                  lang: String = com.onpath.strings.Txt.language()): String {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            // The server gets only a rough position (a 0.03° grid ≈ 3 km, Chriss 2026-12-04), never the exact GPS fix
            // (Settings → Privacy says ~3 km); results are ranked by the exact position on the phone (OnlineRanking / SearchRanking).
            // zoom 12 / scale 0.3: nearby first without losing far cities ("Innsbruck"). A lower zoom let DE/AT results
            // with higher importance win; a stronger bias dropped towns named in the query.
            // Names in the app's / planner's language (captain 2026-12-09; Photon knows de / en / fr), not always German.
            return "$base?q=$q&lat=${coarse(lat)}&lon=${coarse(lon)}&zoom=$zoom&location_bias_scale=0.3&limit=$limit&lang=$lang"
        }

        /**
         * The places-only request is for far cities (owner 2026-11-27, „Berlin“ near Hilden): a far zoom ([PLACES_ZOOM]), so a
         * short name with many places nearby that start like it does not hide the world city (field bug 2026-12-06: „Rom“ from
         * Germany gave five German Rom*, no Rome). Nearby places still come with the normal request.
         */
        fun placesUrlOf(base: String, query: String, lat: Double, lon: Double, limit: Int): String =
            urlOf(base, query, lat, lon, limit, PLACES_ZOOM) + PLACE_LAYERS.joinToString("") { "&layer=$it" }

        /** Photon's bias zoom of the places request: the continent, not the town (recorded from Kassel: „Rom“ → Rome, then Rom DE). */
        const val PLACES_ZOOM = 5

        /** Photon layers of the places request. */
        val PLACE_LAYERS = listOf("city", "locality", "district", "county", "state", "country")
        const val PLACES_LIMIT = 5

        /**
         * Places whose name is the query (or starts with it) go first, then the normal results; the same place twice
         * (same name, < 100 m) only once. Pure.
         */
        fun mergePlaces(query: String, places: List<Place>, main: List<Place>): List<Place> {
            val q = SearchText.normalize(query)
            val named = places.filter { p -> (listOfNotNull(p.name) + p.alt).any { SearchText.normalize(it).startsWith(q) } }
            val out = ArrayList<Place>(named)
            for (p in main) if (out.none { it.id == p.id || SearchMerge.samePlace(it, p) }) out += p
            return out
        }

        fun userAgent(version: String) = "OnPath-Android/$version (github.com/happychriss/OnPath)"

        /**
         * A coordinate on a grid of [GRID_DEG] (0.03°, Chriss 2026-12-04) for the request, written with 2 decimals; "46.68".
         * A grid cell is 0.03° × 0.03° ≈ 11.1 km² × cos(latitude): at least 3 km² up to about 74.4° (35°–71° N: 9.1–3.6 km²).
         */
        fun coarse(v: Double): String = String.format(Locale.ROOT, "%.2f", Math.round(v / GRID_DEG) * GRID_DEG)

        /** The search request's position grid in degrees (≈ 3.3 km north–south). */
        const val GRID_DEG = 0.03
    }
}

/** Photon GeoJSON → [Place]s (pure, unit-tested). */
object PhotonParser {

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
            // protected areas are boundaries too, but a goal in themselves (Chriss 2026-12-10, „Torres del Paine“).
            if (skipped(key, value)) continue
            val (kind, sub) = kindOf(key, value, s("type"))
            val street = listOfNotNull(s("street"), s("housenumber")).joinToString(" ").ifEmpty { null }
            val name = s("name") ?: street ?: continue
            val address = addressLine(name, kind, street, s("postcode"), s("city") ?: s("town") ?: s("village"),
                s("district"), s("county"), s("state"), s("country"))
            val id = "o:" + (s("osm_type") ?: "?") + (s("osm_id") ?: "${lat},${lon}")
            out += Place(id, name, kind, lat, lon, ele = null, sub = sub, address = address, source = Place.Source.ONLINE,
                cc = s("countrycode")?.uppercase(), town = s("city") ?: s("town") ?: s("village"))
        }
        return dedupe(out)
    }

    // expected: a feature with a non-numeric coordinate is skipped
    private fun JsonElement.asDoubleOrNull(): Double? = try { asDouble } catch (_: Exception) { null }

    private val SKIP_HIGHWAY = setOf("traffic_signals", "traffic_sign", "stop", "give_way", "crossing")

    /** OSM boundaries the search keeps (Chriss 2026-12-10): a park is a goal; every other boundary is an area's centroid. */
    private val KEPT_BOUNDARIES = setOf("national_park", "protected_area")

    /** True for an OSM object the online search (Photon and Nominatim) never shows. Pure. */
    fun skipped(key: String, value: String): Boolean =
        (key == "boundary" && value !in KEPT_BOUNDARIES) || (key == "highway" && value in SKIP_HIGHWAY)

    /** OSM key/value → our kind (+ place class). */
    fun kindOf(key: String, value: String, type: String? = null): Pair<String, String?> = when (key) {
        "place" -> when (value) {
            "city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "isolated_dwelling", "locality" -> "place" to value
            "house" -> "address" to null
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
            else -> "other" to value
        }
        "natural" -> when (value) {
            "peak", "volcano" -> "peak" to null
            "saddle" -> "saddle" to null
            "spring" -> "spring" to null
            "waterfall" -> "waterfall" to null
            "cave_entrance" -> "cave" to null
            else -> "other" to value
        }
        "mountain_pass" -> "saddle" to null
        "boundary" -> "park" to null // only parks get here (skipped)
        "waterway" -> if (value == "waterfall") "waterfall" to null else "other" to value
        "historic" -> when (value) { "castle" -> "castle" to null; "ruins" -> "ruins" to null; else -> "other" to value }
        "highway" -> when (value) {
            "bus_stop" -> "bus" to null
            else -> "street" to null
        }
        "railway" -> when (value) { "station", "halt", "stop" -> "train" to null; else -> "other" to value }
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

    /** Same normalised name within 100 m, or pieces of one street (same name and town): keep the first. */
    fun dedupe(list: List<Place>): List<Place> {
        val out = ArrayList<Place>()
        for (p in list) if (out.none { SearchMerge.samePlace(it, p) || sameStreet(it, p) }) out += p
        return out
    }

    private fun sameStreet(a: Place, b: Place) = a.kind == "street" && b.kind == "street" && a.town == b.town &&
        SearchText.normalize(a.name) == SearchText.normalize(b.name) && Geo.distance(a.lat, a.lon, b.lat, b.lon) < 5000
}

/**
 * Re-ranks online results (pure, unit-tested). Photon weighs importance against distance and ignores the town
 * typed in the query ("via Roma 3 Bolzano" from Meran gave Meran's Romstraße first). Here: a result in a town
 * named in the query wins, then the user's country, then distance; Photon's own order breaks ties.
 */
object OnlineRanking {
    fun rank(results: List<Place>, refLat: Double, refLon: Double, userCc: String?, queryTowns: Set<String>,
             query: String = ""): List<Place> {
        val q = SearchText.normalize(query)
        return results.withIndex().sortedByDescending { (i, p) ->
            val d = Geo.distance(refLat, refLon, p.lat, p.lon)
            var s = -1.5 * i - SearchRanking.distancePenalty(d)
            if (userCc != null && p.cc == userCc) s += 15.0
            if (p.town != null && SearchText.normalize(p.town) in queryTowns) s += SearchRanking.QUERY_TOWN_BONUS
            // a town / city named exactly like the query is what was meant, however far ("New York"; owner)
            if (q.isNotEmpty() && p.kind == "place" && p.name != null && SearchText.normalize(p.name) == q) s += EXACT_PLACE_BONUS
            s
        }.map { it.value }
    }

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
