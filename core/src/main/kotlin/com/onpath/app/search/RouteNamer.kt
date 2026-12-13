package com.onpath.app.search

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.*

/**
 * Proposes a short route name from where it starts and ends ("Algund → Meran", "Round trip from Algund",
 * "Algund → Hochmuth (via Leiter Alm)"), offline, from the search index's places (pure, unit-tested).
 *
 * Label of an end point, best first:
 *  1. the name of a stop added from a place (pinned POI, search result),
 *  2. a hut / peak / pass / castle / waterfall within [LANDMARK_M],
 *  3. an inn or café (often an Alm) within [INN_M] when no village or town is within 1 km,
 *  4. a town / village / hamlet / farm close by (radius by class, nearest relative to its radius wins),
 *  5. "near X" / „bei X“: the nearest town or village within [NEAR_M]. A name of one such place reads "Near X" /
 *     „In der Nähe von X“, never "In near X" (the German app, chain run 2026-12-13).
 * Returns null when nothing fits – the caller then keeps its old default name.
 */
object RouteNamer {
    const val MAX_LEN = 40
    /** End within this distance of the start: a round trip. */
    const val LOOP_M = 200.0
    /**
     * A round trip goes somewhere: its farthest point is at least this far from the start (a 300 m test ride that ends
     * where it began is no "Rundtour", owner's Pixel 2026-11-06).
     */
    const val OUT_M = 500.0
    const val LANDMARK_M = 150.0
    const val INN_M = 100.0
    const val NEAR_M = 8000.0

    private val LANDMARKS = setOf("hut", "bivouac", "peak", "saddle", "castle", "waterfall")
    private val INNS = setOf("restaurant", "cafe", "shelter")
    private val PLACE_RADIUS = mapOf(
        "city" to 3000.0, "town" to 3000.0, "village" to 2000.0, "hamlet" to 1000.0,
        "isolated_dwelling" to 300.0, "locality" to 300.0,
    )
    private val NEAR_CLASSES = setOf("city", "town", "village")

    /** The only kinds [name] and [label] look at. */
    val KINDS: Set<String> = LANDMARKS + INNS + "place"

    /**
     * The places of [index] that [name] / [label] look at for [points]: [KINDS] in their box plus [NEAR_M] (with
     * margin) – a few hundred instead of the whole index. Blocking (disk) – off the main thread.
     */
    fun placesNear(index: PlaceIndex, points: List<GeoPoint>): List<Place> {
        val b = Geo.bounds(points) ?: return emptyList()
        val pad = Geo.degLat(1.5 * NEAR_M)
        val far = maxOf(kotlin.math.abs(b[0]), kotlin.math.abs(b[2])) + pad
        val padLon = Geo.degLon(1.5 * NEAR_M, far.coerceAtMost(80.0))
        return index.placesIn(b[0] - pad, b[1] - padLon, b[2] + pad, b[3] + padLon, KINDS)
    }

    /**
     * [line]: the route or track (at least start and end); [places]: offline index places (may be empty);
     * [startName] / [endName]: names of the first / last stop when they came from a place; [viaNames]: names of
     * middle stops that came from a place, in route order.
     */
    fun name(line: List<GeoPoint>, places: List<Place>, startName: String? = null, endName: String? = null,
             viaNames: List<String> = emptyList()): String? {
        if (line.size < 2) return null
        val start = line.first(); val end = line.last()
        val near = candidates(line, places)
        val sAt = startName?.trim()?.takeIf { it.isNotEmpty() } ?: placeAt(start, near)
        val eAt = endName?.trim()?.takeIf { it.isNotEmpty() } ?: placeAt(end, near)
        val sNear = if (sAt == null) nearest(start, near) else null
        val eNear = if (eAt == null) nearest(end, near) else null
        val s = sAt ?: sNear?.let(::nearText)
        val e = eAt ?: eNear?.let(::nearText)
        val via = viaNames.map { it.trim() }.firstOrNull { it.isNotEmpty() && it != s && it != e }
        val gap = Geo.distance(start, end)
        val far = line.maxOf { Geo.distance(start, it) }
        val loop = gap <= LOOP_M && far >= OUT_M
        if (loop || (s != null && s == e)) {
            val top = via ?: farthestLandmark(line, near)?.takeIf { it != s }
            if (s == null) return top?.let { fit(Txt.s(Res.string.search_route_round_to, it)) }
            if (!loop && top != null) "$s – $top – $s".takeIf { it.length <= MAX_LEN }?.let { return it }
            // start and end in the same place but no loop (owner's Pixel 2026-11-06: a 554 m ride across Hilden was
            // "Rundtour ab Hilden"): a round trip only when it went out and came back – else "In Hilden"
            if (loop || far >= maxOf(2 * OUT_M, 2 * gap)) return fit(
                if (sNear != null) Txt.s(Res.string.search_route_round_near, sNear) else Txt.s(Res.string.search_route_round_from, s))
            return fit(if (sNear != null) Txt.s(Res.string.search_route_near, sNear) else Txt.s(Res.string.search_route_in, s))
        }
        return when {
            s != null && e != null -> {
                val base = "$s → $e"
                via?.let { Txt.s(Res.string.search_route_via, base, it) }?.takeIf { it.length <= MAX_LEN } ?: fit(base)
            }
            sNear != null -> fit(Txt.s(Res.string.search_route_near, sNear))
            s != null -> fit(Txt.s(Res.string.search_route_from, s))
            eNear != null -> fit(Txt.s(Res.string.search_route_near, eNear))
            e != null -> fit(Txt.s(Res.string.search_route_to, e))
            else -> null
        }
    }

    /** Named places in the route's box plus [NEAR_M] (keeps the per-point scans small). */
    private fun candidates(line: List<GeoPoint>, places: List<Place>): List<Place> {
        val b = Geo.bounds(line) ?: return emptyList()
        val dLat = Geo.degLat(NEAR_M)
        val dLon = Geo.degLon(NEAR_M, ((b[0] + b[2]) / 2).coerceIn(-80.0, 80.0))
        return places.filter {
            !it.name.isNullOrBlank() && it.lat in (b[0] - dLat)..(b[2] + dLat) && it.lon in (b[1] - dLon)..(b[3] + dLon)
        }
    }

    /** Label of one end point (rules 2–5 above) in the app's language, or null. */
    fun label(p: GeoPoint, places: List<Place>): String? = placeAt(p, places) ?: nearest(p, places)?.let(::nearText)

    private fun nearText(town: String): String = Txt.s(Res.string.maps_name_near, town)

    /** Rule 5's town or village, its bare name. */
    private fun nearest(p: GeoPoint, places: List<Place>): String? =
        places.filter { it.kind == "place" && it.sub in NEAR_CLASSES && !it.name.isNullOrBlank() }
            .map { it to Geo.distance(p.lat, p.lon, it.lat, it.lon) }
            .filter { it.second <= NEAR_M }.minByOrNull { it.second }?.first?.name

    /** The place right at an end point (rules 2–4), or null – never a "near X". */
    fun placeAt(p: GeoPoint, places: List<Place>): String? {
        var landmark: Place? = null; var landmarkD = LANDMARK_M
        var place: Place? = null; var placeScore = 1.0
        var inn: Place? = null; var innD = INN_M
        var villageWithin1km = false
        for (c in places) {
            if (c.name.isNullOrBlank()) continue
            val d = Geo.distance(p.lat, p.lon, c.lat, c.lon)
            if (d > NEAR_M) continue
            when {
                c.kind in LANDMARKS -> if (d <= landmarkD) { landmark = c; landmarkD = d }
                c.kind in INNS -> if (d <= innD) { inn = c; innD = d }
                c.kind == "place" -> {
                    val r = PLACE_RADIUS[c.sub] ?: continue
                    if (d / r <= placeScore) { place = c; placeScore = d / r }
                    if (c.sub in NEAR_CLASSES && d <= 1000.0) villageWithin1km = true
                }
            }
        }
        return landmark?.name ?: inn?.takeIf { !villageWithin1km }?.name ?: place?.name
    }

    /** Hut / peak / pass near the point of the line farthest from its start (the "top" of a round trip). */
    private fun farthestLandmark(line: List<GeoPoint>, places: List<Place>): String? {
        val start = line.first()
        val top = line.maxByOrNull { Geo.distance(start, it) } ?: return null
        if (Geo.distance(start, top) < 500.0) return null
        return places.filter { it.kind in LANDMARKS }
            .map { it to Geo.distance(top.lat, top.lon, it.lat, it.lon) }
            .filter { it.second <= 300.0 }.minByOrNull { it.second }?.first?.name
    }

    /** Over-long names (rare) are cut with an ellipsis so lists stay readable. */
    private fun fit(s: String): String = if (s.length <= MAX_LEN + 15) s else s.take(MAX_LEN + 14).trimEnd() + "…"
}
