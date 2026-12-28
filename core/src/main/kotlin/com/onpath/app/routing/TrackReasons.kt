package com.onpath.app.routing

import com.onpath.app.data.Geo
import com.onpath.app.suggest.NetReader

/**
 * Why a plan leaves its GPX track at a place (Chriss 2026-12-27: „wirklich den Grund nennen, wenn das geht“) – read from the
 * routing data under the track, never guessed: no reason there = null, and the list says nothing.
 */
object TrackReasons {
    enum class Reason { CONSTRUCTION, BLOCKED, FORBIDDEN, PRIVATE, ONEWAY, HARD, NO_WAY }

    /** The track is looked at every so many metres. */
    const val STEP_M = 5.0
    /** A way this near and running with the track is the track's way (GPS and drawn lines are a little off). */
    const val UNDER_M = 15.0
    /** Two ways this close to each other are both under the track. */
    const val BESIDE_M = 5.0
    /** A reason counts from this length on – a building site from less (a small bridge) –, less is an inexact track. */
    const val LEAST_M = 15.0
    /** „No way in the map“ only for a stretch this long in one piece: shorter ones are an inexact track. */
    const val NO_WAY_M = 40.0

    /** The reason for the stretch [line] of the track. */
    fun of(line: List<GeoPoint>, reader: NetReader, profile: NetReader.Profile, activity: Activity): Reason? {
        val at = dense(line)
        if (at.size < 2) return null
        return pick(reader.under(profile, at.map { doubleArrayOf(it.lon, it.lat) }, UNDER_M), activity != Activity.HIKE)
    }

    internal fun dense(line: List<GeoPoint>): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for ((a, b) in line.zipWithNext()) {
            val n = kotlin.math.ceil(Geo.distance(a, b) / STEP_M).toInt().coerceAtLeast(1)
            for (k in 0 until n) out += GeoPoint(a.lat + (b.lat - a.lat) * k / n, a.lon + (b.lon - a.lon) * k / n)
        }
        line.lastOrNull()?.let { out += it }
        return out
    }

    /** The reason that holds for the longest part of the places; a barrier on the way says more than the way that ends there. */
    internal fun pick(places: List<NetReader.Place?>, bike: Boolean): Reason? {
        val steps = IntArray(Reason.entries.size); var blocked = false
        var bare = 0
        fun endBare() { if (bare * STEP_M >= NO_WAY_M) steps[Reason.NO_WAY.ordinal] += bare; bare = 0 }
        for (p in places) {
            if (p == null) { endBare(); continue }
            if (p.barrier?.contains("barrier=debris") == true) blocked = true
            if (p.ways.isEmpty()) { if (p.anyWay) endBare() else bare++; continue }
            endBare()
            // the nearest way, or one hardly farther off: the good path before and behind a short bridge does not hide it
            val why = p.ways.filter { it.m <= p.ways.first().m + BESIDE_M }.map { reason(it.tags, it.costFactor, it.against, bike) }
            // the bridge being built lies between two good paths, and nearer than either
            if (p.ways.any { it.m <= p.ways.first().m + 2 && "highway=construction" in it.tags }) { steps[Reason.CONSTRUCTION.ordinal]++; continue }
            // a way under the track that may be taken: no reason here
            if (null !in why) steps[why.first()!!.ordinal]++
        }
        endBare()
        val most = Reason.entries.filter { steps[it.ordinal] * STEP_M >= (if (it == Reason.CONSTRUCTION) 2 * STEP_M else LEAST_M) }.maxByOrNull { steps[it.ordinal] }
        return if (blocked && (most == null || most == Reason.NO_WAY || most == Reason.HARD)) Reason.BLOCKED else most
    }

    /** What keeps the router off a way with these tags; null = it may take it. */
    internal fun reason(tags: String, costFactor: Float, against: Float, bike: Boolean): Reason? {
        val t = tags.split(' ').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val own = t[if (bike) "bicycle" else "foot"]
        return when {
            t["highway"] == "construction" -> Reason.CONSTRUCTION
            own == "no" || bike && own == "use_sidepath" -> Reason.FORBIDDEN
            own == "private" -> Reason.PRIVATE
            own == null && t["access"] == "private" -> Reason.PRIVATE
            own == null && (t["access"] == "no" || bike && t["vehicle"] in NOT) -> Reason.FORBIDDEN
            t["highway"] in MOTOR || t["motorroad"] == "yes" -> Reason.FORBIDDEN
            costFactor >= ONEWAY && against < ONEWAY -> Reason.ONEWAY
            costFactor >= CLOSED && ("sac_scale" in t || "mtb:scale" in t || t["highway"] == "via_ferrata") -> Reason.HARD
            costFactor >= CLOSED -> Reason.FORBIDDEN
            else -> null
        }
    }

    private val NOT = setOf("no", "private")
    private val MOTOR = setOf("motorway", "motorway_link")
    private const val CLOSED = 9_998f
    /** the profiles' cost for a way against its direction (100 and more) */
    private const val ONEWAY = 100f
}
