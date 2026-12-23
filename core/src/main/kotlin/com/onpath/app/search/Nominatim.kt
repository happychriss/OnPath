package com.onpath.app.search

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.onpath.app.debug.Problems
import com.onpath.app.net.Http
import com.onpath.app.net.HttpRequest
import java.net.URLEncoder
import com.onpath.app.time.Clocks

/**
 * Nominatim (OpenStreetMap Foundation) as the stand-in when Photon does not answer (owner, field case
 * „Perth“: Photon timed out, Nominatim answered). Asked only for a SUBMITTED search (the keyboard's search key / Enter),
 * never while typing. The usage policy (https://operations.osmfoundation.org/policies/nominatim/) is kept here:
 * at most one request a second ([NominatimGate]), an own User-Agent (the planner: the browser's Referer), answers kept
 * a while, the position on the same ~3 km grid as Photon ([PhotonProvider.coarse]).
 */
class NominatimProvider(
    private val userAgent: String,
    private val baseUrl: String = BASE_URL,
    private val timeoutMs: Int = 6000,
    private val gate: NominatimGate = NominatimGate.SHARED,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : SearchProvider {
    override val attribution = "Nominatim · © OpenStreetMap"

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val u = urlOf(baseUrl, query, lat, lon, limit)
        gate.cached(u)?.let { return NominatimParser.parse(it) }
        val wait = gate.reserve()
        if (wait > 0) sleep(wait)
        val body = get(u)
        gate.remember(u, body)
        return NominatimParser.parse(body)
    }

    private fun get(u: String): String {
        val r = Http.request(HttpRequest(u, headers = mapOf("User-Agent" to userAgent, "Accept" to "application/json"), timeoutMs = timeoutMs))
        if (r.code != 200) throw java.io.IOException("HTTP ${r.code}")
        return r.text()
    }

    companion object {
        const val BASE_URL = "https://nominatim.openstreetmap.org/search"

        /** Half the side of the preferred box around the rough position, in degrees (a preference, not a limit). */
        const val BOX_DEG = 0.5

        /**
         * THE request (app and planner alike; the planner fetches it itself, WebApi.nominatimUrl). The position goes out
         * only on Photon's ~3 km grid, as the centre of a preferred viewbox (not `bounded`: far places still come). Names
         * in the app's / planner's language ([lang], captain).
         */
        fun urlOf(base: String, query: String, lat: Double, lon: Double, limit: Int = PhotonProvider.LIMIT,
                  lang: String = com.onpath.strings.Txt.language()): String {
            val q = URLEncoder.encode(query.trim(), "UTF-8")
            val la = PhotonProvider.coarse(lat).toDouble(); val lo = PhotonProvider.coarse(lon).toDouble()
            fun d(v: Double) = String.format(java.util.Locale.ROOT, "%.2f", v)
            val box = "${d(lo - BOX_DEG)},${d(la + BOX_DEG)},${d(lo + BOX_DEG)},${d(la - BOX_DEG)}"
            return "$base?q=$q&format=jsonv2&addressdetails=1&accept-language=$lang&limit=$limit&viewbox=$box"
        }
    }
}

/**
 * Nominatim's own pace (its policy: at most one request a second) and its short memory of answers. Pure apart from
 * the clock, which tests set. One [SHARED] instance for the app; the planner runs the same rules in the page.
 */
class NominatimGate(private val now: () -> Long = { Clocks.nowMs() }) {
    private var next = 0L
    private val kept = LinkedHashMap<String, Pair<Long, String>>()

    /** Takes the next free slot; returns how long to wait for it (0 = go now). Slots are [GAP_MS] apart. */
    @Synchronized fun reserve(): Long {
        val t = now()
        val at = maxOf(t, next)
        next = at + GAP_MS
        return at - t
    }

    /** The answer to [url] from the last [KEEP_MS], or null. */
    @Synchronized fun cached(url: String): String? {
        val (at, body) = kept[url] ?: return null
        if (now() - at > KEEP_MS) { kept.remove(url); return null }
        return body
    }

    @Synchronized fun remember(url: String, body: String) {
        kept.remove(url)
        kept[url] = now() to body
        while (kept.size > KEEP_MAX) kept.remove(kept.keys.first())
    }

    companion object {
        const val GAP_MS = 1000L
        const val KEEP_MS = 10 * 60_000L
        const val KEEP_MAX = 30
        val SHARED = NominatimGate()
    }
}

/** Nominatim's jsonv2 answer (with addressdetails) → [Place]s, the same kinds and lines as [PhotonParser]. Pure. */
object NominatimParser {
    fun parse(json: String): List<Place> {
        val root = try { JsonParser.parseString(json) } catch (e: Exception) {
            Problems.warn("search", "Nominatim answer unreadable; no online results", e); return emptyList()
        }
        val rows = root as? JsonArray ?: return emptyList()
        val out = ArrayList<Place>()
        for (r in rows) {
            val o = r as? JsonObject ?: continue
            fun s(obj: JsonObject?, k: String) = obj?.get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
            val lat = s(o, "lat")?.toDoubleOrNull() ?: continue
            val lon = s(o, "lon")?.toDoubleOrNull() ?: continue
            val a = o.get("address") as? JsonObject
            fun ad(k: String) = s(a, k)
            val key = s(o, "category") ?: ""; val value = s(o, "type") ?: ""
            val addressType = s(o, "addresstype")
            // Nominatim gives most towns as their administrative boundary, with the town's own centre (field case
            // 2026-12-23: Meran and Bozen were dropped here); a county or state so given stays out like Photon's
            val settlement = addressType.takeIf { key == "boundary" && value == "administrative" && it in SearchKinds.SETTLEMENTS }
            if (settlement == null && PhotonParser.skipped(key, value)) continue // the same rule as Photon's: parks stay
            val (kind, sub) = if (settlement != null) "place" to settlement
                else PhotonParser.kindOf(key, value, if (addressType in setOf("house", "building")) "house" else null)
            val street = listOfNotNull(ad("road") ?: ad("pedestrian") ?: ad("footway"), ad("house_number")).joinToString(" ").ifEmpty { null }
            val name = s(o, "name") ?: street ?: continue
            val town = ad("city") ?: ad("town") ?: ad("village")
            val address = PhotonParser.addressLine(name, kind, street, ad("postcode"), town, ad("suburb"), ad("county"),
                ad("state"), ad("country"))
            // Photon's id form (o:N123), so the same place from both services is one row
            val type = s(o, "osm_type")?.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            val id = "o:" + type + (s(o, "osm_id") ?: "$lat,$lon")
            out += Place(id, name, kind, lat, lon, ele = null, sub = sub, address = address, source = Place.Source.ONLINE,
                cc = ad("country_code")?.uppercase(), town = town)
        }
        return PhotonParser.dedupe(out)
    }
}
