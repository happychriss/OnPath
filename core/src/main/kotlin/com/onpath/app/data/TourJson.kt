package com.onpath.app.data

import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxWaypoint
import org.json.JSONArray
import org.json.JSONObject

/** The JSON columns of a tour (waypoints, pinned stops) – pure; [TourDb] and [TourPlan] use it. */
object TourJson {
    fun pinnedToJson(p: Set<Int>): String = JSONArray().apply { p.sorted().forEach { put(it) } }.toString()

    fun jsonToPinned(json: String?): Set<Int> {
        if (json.isNullOrBlank()) return emptySet()
        return try { JSONArray(json).let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() } } catch (e: Exception) {
            Problems.warn("db", "Stored pinned stops unreadable, dropped", e); emptySet()
        }
    }

    /**
     * [ways] = the plan's „Wegwahl“ ([com.onpath.app.routing.WayChoice.code]) as key "ways" of the first point, 0 = no key: the
     * level column beside it stays as an older app reads it, and that app skips the key – so no column of its own (captain 2026-12-30).
     */
    fun waypointsToJson(list: List<GpxWaypoint>, ways: Int = 0): String = JSONArray().apply {
        list.forEachIndexed { i, w ->
            put(JSONObject().apply {
                put("lat", w.lat); put("lon", w.lon)
                w.name?.let { put("name", it) }
                w.ele?.let { put("ele", it) }
                if (i == 0 && ways != 0) put("ways", ways)
            })
        }
    }.toString()

    fun jsonToWaypoints(json: String?): List<GpxWaypoint> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val a = JSONArray(json)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                GpxWaypoint(
                    o.getDouble("lat"), o.getDouble("lon"),
                    if (o.has("name")) o.getString("name") else null,
                    if (o.has("ele")) o.getDouble("ele") else null,
                )
            }
        } catch (e: Exception) { Problems.warn("db", "Stored waypoint list unreadable, waypoints dropped", e); emptyList() }
    }

    /** The „Wegwahl“ written with [waypointsToJson]; none = 0 (an unreadable list is reported by [jsonToWaypoints]). */
    fun waysOf(json: String?): Int = if (json == null || "\"ways\"" !in json) 0 else
        try { JSONArray(json).optJSONObject(0)?.optInt("ways", 0) ?: 0 } catch (e: org.json.JSONException) { 0 } // expected: reported there
}
