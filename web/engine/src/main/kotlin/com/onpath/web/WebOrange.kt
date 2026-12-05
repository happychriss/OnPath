package com.onpath.web

import btools.mapaccess.OnPathExtraWays
import com.onpath.app.debug.Problems
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Proof of concept "orange ways" (branch poc/orange-ways, `?orange=1`): GPX tracks the page collected become extra ways
 * BRouter may route on (btools.mapaccess.OnPathExtraWays, the jars' onpath2 hook). Not in the app, not on main.
 *
 * Input `{"tracks":[[[lat,lon,ele|null],…],…],"joinM":15,"endJoinM":60,"tags":"highway=path …"}`; no tracks = off.
 * Each track is densified to ≤ 10 m (a junction beside a long straight piece is still seen) – a point joins every
 * network node within joinM (its two ends within endJoinM), points of different tracks join each other the same way.
 */
object WebOrange {
    /** A short hash of the loaded tracks ("" = none): part of the routing fingerprint, so stored legs never mix. */
    var hash = ""
        private set

    fun set(json: String): String = try {
        OnPathExtraWays.clear()
        val o = JSONObject(json)
        val tracks = o.optJSONArray("tracks") ?: JSONArray()
        val join = o.optInt("joinM", 15)
        val endJoin = o.optInt("endJoinM", 60)
        o.optString("tags", "").takeIf { it.isNotBlank() }?.let { OnPathExtraWays.wayTags = it }
        var points = 0
        for (t in 0 until tracks.length()) {
            val seg = tracks.getJSONArray(t)
            val lons = ArrayList<Int>(); val lats = ArrayList<Int>(); val eles = ArrayList<Short>()
            for (i in 0 until seg.length()) {
                val p = seg.getJSONArray(i)
                val lat = p.getDouble(0); val lon = p.getDouble(1)
                val ele = if (p.length() > 2 && !p.isNull(2)) (p.getDouble(2) * 4).roundToInt().toShort() else Short.MIN_VALUE
                val x = ((lon + 180) * 1e6).roundToInt(); val y = ((lat + 90) * 1e6).roundToInt()
                if (lons.isNotEmpty()) {
                    val px = lons.last(); val py = lats.last(); val pe = eles.last()
                    val n = ceil(metres(px, py, x, y) / 10.0).toInt()
                    for (k in 1 until n) {
                        lons.add(px + (x - px) * k / n); lats.add(py + (y - py) * k / n)
                        eles.add(if (pe == Short.MIN_VALUE || ele == Short.MIN_VALUE) Short.MIN_VALUE else (pe + (ele - pe) * k / n).toShort())
                    }
                }
                lons.add(x); lats.add(y); eles.add(ele)
            }
            if (lons.size < 2) continue
            OnPathExtraWays.addTrack(lons.toIntArray(), lats.toIntArray(), eles.toShortArray(), join, endJoin)
            points += lons.size
        }
        OnPathExtraWays.joinTracks()
        hash = if (OnPathExtraWays.isActive()) (json.hashCode().toLong() and 0xffffffffL).toString(16) else ""
        """{"ok":true,"tracks":${tracks.length()},"points":$points,"nodes":${OnPathExtraWays.size()}}"""
    } catch (e: Exception) {
        Problems.warn("routing", "Orange ways not loaded", e)
        OnPathExtraWays.clear(); hash = ""
        """{"ok":false}"""
    }

    private fun metres(x1: Int, y1: Int, x2: Int, y2: Int): Double {
        val lat = ((y1 + y2) / 2.0 / 1e6 - 90) * Math.PI / 180
        val dx = (x2 - x1) / 1e6 * 111320.0 * cos(lat); val dy = (y2 - y1) / 1e6 * 110540.0
        return sqrt(dx * dx + dy * dy)
    }
}
