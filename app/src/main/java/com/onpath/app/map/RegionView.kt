package com.onpath.app.map

import android.app.ActivityManager
import android.content.Context
import com.onpath.app.debug.Problems
import org.json.JSONArray
import org.json.JSONObject

/**
 * The region packages' map (z7–9) goes on past zoom 9 where no detailed map is, magnified and paler: roads, water, woods,
 * towns and long trails instead of an empty area (Chriss 2026-12-26). Full to [FADE_FROM], gone at [GONE]: nearer, the
 * coarse lines would pass for a detailed map without its paths. Loads nothing; the packages are on the phone already.
 *
 * Added to the style after [Overview.merge]: own sources on the same files that end at z9 (MapLibre magnifies them), fills,
 * lines and the packages' relief under [Overview.COVER] (hidden where the detailed map is), names above it and kept out of
 * the detailed areas by a filter – whole at the edge, never twice. The planner does the same (web/app/src/cells.ts regionView).
 */
object RegionView {
    const val SUFFIX = "~region"
    const val OPACITY = 0.6
    const val FADE_FROM = 13.0
    const val GONE = 14.5
    private const val LAST_TILES = 9
    /** Detailed source → its region copy; the names are in FlightLook.DETAIL_SOURCES (far flights leave them out). */
    val SOURCES = mapOf("base" to "regionbase", "overlays" to "regionoverlays")

    /** Its tiles need about 60 MB (emulator, 2026-12-26): a phone with little memory keeps the plain overview there. */
    fun fits(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass <= StillPicture.LITTLE_MB } != true

    /** [cover]: the areas with the detailed map. Without packages or an overview in the style: unchanged. Never throws. */
    fun add(styleJson: String, cover: List<DoubleArray>, packages: List<DoubleArray>): String {
        if (packages.isEmpty()) return styleJson
        return try {
            val root = JSONObject(styleJson)
            val sources = root.getJSONObject("sources")
            val layers = root.getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            // under the cover; without any detailed area there is none: right above the overview
            val at = layers.indexOfFirst { it.optString("id") == Overview.COVER }.takeIf { it >= 0 }
                ?: (layers.indexOfLast { it.optString("id").endsWith(Overview.UNDER) } + 1)
            if (at !in 1 until layers.size) return styleJson
            for ((from, to) in SOURCES) sources.optJSONObject(from)?.let {
                sources.put(to, JSONObject(it.toString()).put("minzoom", Overview.PACKAGE_ZOOM.toInt()).put("maxzoom", LAST_TILES))
            }
            val outside = JSONArray().put("!").put(JSONArray().put("within").put(Overview.multiPolygon(cover)))
            val out = JSONArray()
            layers.forEachIndexed { i, l ->
                if (i == at) layers.forEach { d -> if (d.optString("type") != "symbol") copy(d)?.let(out::put) }
                out.put(l)
                if (l.optString("type") == "symbol") copy(l)?.let { c ->
                    if (cover.isNotEmpty()) c.put("filter", l.optJSONArray("filter")?.let { JSONArray().put("all").put(it).put(outside) } ?: outside)
                    out.put(c)
                }
            }
            root.put("layers", out).toString()
        } catch (e: Exception) {
            Problems.warn("map", "Region map not carried on past zoom 9, areas without a detailed map stay empty", e)
            styleJson
        }
    }

    /** The region copy of [l], or null: not a layer the packages fill, one that ends below z10, or only a trail's halo. */
    private fun copy(l: JSONObject): JSONObject? {
        val source = l.optString("source")
        val relief = source == Overview.REGION_SHADE_SOURCE
        val max = l.optDouble("maxzoom", GONE)
        if (!relief && (source !in SOURCES || l.optDouble("minzoom", 0.0) >= Overview.SPLIT_ZOOM || max <= Overview.SPLIT_ZOOM)) return null
        val id = l.getString("id")
        if ("-halo" in id) return null
        val c = JSONObject(l.toString()).put("id", id + SUFFIX).put("source", SOURCES[source] ?: source)
            .put("minzoom", Overview.SPLIT_ZOOM).put("maxzoom", if (relief) GONE else minOf(max, GONE))
        val paint = c.optJSONObject("paint") ?: JSONObject().also { c.put("paint", it) }
        val type = l.getString("type")
        // the relief is opaque: it hides the coarse world overview inside a package, as below z10
        for (k in if (type == "symbol") listOf("text-opacity", "icon-opacity") else listOf("$type-opacity"))
            paint.put(k, fading((if (relief) 1.0 else OPACITY) * full(paint.opt(k))))
        return c
    }

    /** A layer's opacity as one number: a zoom curve counts with its last value (a curve cannot stand inside another). */
    private fun full(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        is JSONArray -> (v.opt(v.length() - 1) as? Number)?.toDouble() ?: 1.0
        else -> 1.0
    }

    private fun fading(v: Double): JSONArray = JSONArray().put("interpolate").put(JSONArray().put("linear")).put(JSONArray().put("zoom"))
        .put(FADE_FROM).put(v).put(GONE).put(0)
}
