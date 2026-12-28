package com.onpath.app.map

import com.onpath.app.routing.GeoPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The hidden line a path's name stands on: the path smoothed and moved up, so the name is above the path, does not cover it, and
 * its letters are even (Chriss 2026-12-27; the planner's namelines.ts alike). MapLibre on the phone measures the letters on
 * the path and then moves each aside ("text-offset"): in a bend they lay on each other. Here they are measured where they stand.
 *
 * Sizes are screen dp at [lifted]'s zoom, so the line is made again when the zoom changes. A line that turns back east / west is
 * cut there: "up" stays one side of each part. Pure.
 */
object NameLines {
    /** From this zoom names are drawn (tools/style_trail_names.py). */
    const val MIN_ZOOM = 13.0
    /** Half the smoothing window. */
    private const val SMOOTH_DP = 10.0
    /** The line is cut into steps of this length first, every [KEEP]th is kept. */
    private const val STEP_DP = 1.0
    private const val KEEP = 5
    /** Steeper than this (east-west part of the way per north-south part) a piece has no east / west of its own. */
    private const val STEEP = 0.3
    private const val M_PER_DEG = 110_540.0
    private const val M_PER_DEG_LON = 111_320.0

    /** How far above the path: the letters grow with the zoom (11 sp at 13, 14 at 17). */
    fun liftDp(zoom: Double): Double = 11.5 + 0.75 * (zoom.coerceIn(13.0, 17.0) - 13.0)

    fun lifted(line: List<GeoPoint>, zoom: Double): List<List<GeoPoint>> {
        if (line.size < 2) return emptyList()
        val lat0 = line[0].lat
        val k = M_PER_DEG_LON * cos(Math.toRadians(lat0))
        val dp = 78_271.517 * cos(Math.toRadians(lat0)) / 2.0.pow(zoom) // metres per dp
        var x = ArrayList<Double>(); var y = ArrayList<Double>()
        x += line[0].lon * k; y += line[0].lat * M_PER_DEG
        for (i in 1 until line.size) {
            val ax = x.last(); val ay = y.last(); val bx = line[i].lon * k; val by = line[i].lat * M_PER_DEG
            val n = max(1, ceil(hypot(bx - ax, by - ay) / (STEP_DP * dp)).toInt())
            for (j in 1..n) { x += ax + (bx - ax) * j / n; y += ay + (by - ay) * j / n }
        }
        val w = (SMOOTH_DP / STEP_DP).roundToInt()
        repeat(2) { x = mean(x, w); y = mean(y, w) }
        val keep = x.indices.filter { it % KEEP == 0 || it == x.size - 1 }
        val up = liftDp(zoom) * dp
        return parts(keep.map { x[it] }, keep.map { y[it] }).map { (px, py) ->
            val side = if (px.last() >= px.first()) 1.0 else -1.0
            var ux = ArrayList<Double>(px.size); var uy = ArrayList<Double>(px.size)
            for (i in px.indices) {
                val a = max(0, i - 1); val b = min(px.size - 1, i + 1)
                val dx = px[b] - px[a]; val dy = py[b] - py[a]; val d = max(0.01, hypot(dx, dy))
                ux += px[i] - side * dy / d * up; uy += py[i] + side * dx / d * up
            }
            repeat(2) { ux = mean(ux, 2); uy = mean(uy, 2) }
            ux.indices.map { GeoPoint(uy[it] / M_PER_DEG, ux[it] / k) }
        }
    }

    /** Moving mean over [w] values to both sides, fewer (and as many on each side) near the ends – those stay. */
    private fun mean(v: List<Double>, w: Int): ArrayList<Double> {
        val sum = DoubleArray(v.size + 1)
        val base = v[0] // small numbers: the running sum keeps its digits
        for (i in v.indices) sum[i + 1] = sum[i] + (v[i] - base)
        return v.indices.mapTo(ArrayList(v.size)) { i -> val h = min(w, min(i, v.size - 1 - i)); base + (sum[i + h + 1] - sum[i - h]) / (2 * h + 1) }
    }

    private fun parts(x: List<Double>, y: List<Double>): List<Pair<List<Double>, List<Double>>> {
        val out = ArrayList<Pair<List<Double>, List<Double>>>()
        var from = 0; var dir = 0
        fun cut(to: Int) { if (to - from >= 2) out += x.subList(from, to + 1) to y.subList(from, to + 1) }
        for (i in 1 until x.size) {
            val dx = x[i] - x[i - 1]
            val s = if (abs(dx) < STEEP * abs(y[i] - y[i - 1])) 0 else if (dx > 0) 1 else -1
            if (s != 0 && dir != 0 && s != dir) { cut(i - 1); from = i - 1 }
            if (s != 0) dir = s
        }
        cut(x.size - 1)
        return out
    }
}
