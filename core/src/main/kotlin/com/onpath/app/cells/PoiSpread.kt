package com.onpath.app.cells

import com.onpath.app.poi.PoiKinds
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Signs that stand close together in quiet surroundings are moved apart, so all of them show (owner: „ein Restaurant,
 * eine Liftstation nebeneinander und drumherum ist nichts … dann kann man ja trotzdem zeigen“): the lift and the inn at
 * its top station, the spring and the hut. Where much stands around (a town) nothing changes: there the map hides by
 * importance (tools/make_style.py POI_TIERS, [PoiDensity]).
 *
 * Per map zoom [MIN_ZOOM]..[MAX_ZOOM] (from 17 the places are far enough apart on the screen): signs whose boxes touch
 * form a group; a group of at most [MAX_GROUP] signs with at most [MAX_AROUND] others near it is pushed apart along the
 * direction the places really have to each other, by as little as makes them fit; the most important sign of the group
 * (the style's order, [ORDER]) stays exactly on its place, so nothing drawn before is lost. The shift goes into the POI tiles
 * ([PoiTiles]) as whole icon pixels ([xProp] / [yProp] per zoom); the style moves only the icon („icon-offset“,
 * tools/make_style.py pois()), never the place. The collision stays on, so signs still never lie on each other.
 * Kinds hidden by default do not count: they are not on the map. Mirrored by the planner (web/app/src/poispread.ts).
 * Pure – unit tested.
 */
object PoiSpread {
    const val MIN_ZOOM = 13
    const val MAX_ZOOM = 16

    /** Most signs in one group that is moved apart. */
    const val MAX_GROUP = 4

    /** Most other signs near a group for the surroundings to count as quiet. */
    const val MAX_AROUND = 3

    /** „Near“: icon pixels from a sign of the group, in x and in y. */
    const val AROUND = 90.0

    /** Farthest a sign is moved, icon pixels in x and in y (the style's interpolation ends there). */
    const val MAX_SHIFT = 36

    /** Two places closer than this get extra room, so both also show on a turned map. */
    private const val NEAR = 4.0

    /** Half a sign's collision box in icon pixels: 24 px badge, 1 screen px padding, rounding. */
    private const val HALF = 13.6
    private const val HALF_TRAIN = 16.5
    private const val ROUNDS = 60

    /** The style's „icon-size“ at the zooms [MIN_ZOOM]..[MAX_ZOOM] (PoiTilesStyleTest). */
    val SIZE = doubleArrayOf(0.78, 0.85, 0.92, 0.985)

    /** The style's „icon-size“ at [zoom] (between [MIN_ZOOM] and [MAX_ZOOM] + 1). */
    private fun iconSize(zoom: Double) = if (zoom < 15) 0.78 + (zoom - 13) * 0.07 else 0.92 + (zoom - 15) * 0.065

    /**
     * Where the map draws the icon of a POI with the tile properties [prop], in screen px (dp) from its place at [zoom]: a finger
     * means the sign it sees. 0, 0 for a sign that stands on its place.
     */
    fun onScreen(zoom: Double, prop: (String) -> Int?): Pair<Double, Double> {
        val z = floor(zoom).toInt()
        if (z !in MIN_ZOOM..MAX_ZOOM) return 0.0 to 0.0
        val size = iconSize(zoom)
        return (prop(xProp(z)) ?: 0) * size to (prop(yProp(z)) ?: 0) * size
    }

    fun xProp(z: Int) = "x$z"
    fun yProp(z: Int) = "y$z"

    /**
     * The kinds counted here, most important first: the style's placement order (tools/make_style.py POI_PRIO, checked by
     * PoiTilesStyleTest) without the kinds hidden by default ([PoiKinds.defaultHidden] – they are not on the map).
     */
    val ORDER = listOf(
        "train", "hut", "bivouac", "lift", "ferry", "shelter", "restaurant", "cafe", "viewpoint", "spring", "waterfall", "castle", "via_ferrata",
        "water", "bar", "fast_food", "camping", "church", "ruins", "cave", "museum", "chapel", "tram", "bus", "rescue",
    )
    private val orderOf = ORDER.withIndex().associate { it.value to it.index }

    /** Above every „pr“ (make_style.py POI_SORT_UNNAMED). */
    private const val BAND = 50_000L

    /** One sign: Web Mercator position (0..1), the first and the last zoom it is drawn at, a train station or not, its importance (lower = placed first). */
    class Point(val mx: Double, val my: Double, val from: Int, val to: Int, val train: Boolean, val rank: Long)

    /** A shift in icon pixels, x to the right, y down. */
    data class Shift(val x: Int, val y: Int)

    /** The sign of the POI [p] as the style draws it, null for a kind that is not on the map by default; [dz] = [PoiDensity]'s first zoom (0 = none). */
    fun sign(p: PoiDensity.Point, dz: Int, merged: Boolean, detail: Boolean): Point? {
        val order = orderOf[p.kind] ?: return null
        val bus = p.kind == "bus" || p.kind == "tram" // zoomed out one sign per stop name, from 16 every stop (make_style.py BUS_DETAIL_ZOOM)
        return Point(p.mx, p.my, max(if (bus && detail) MAX_ZOOM else MIN_ZOOM, dz), if (bus && merged) MAX_ZOOM - 1 else Int.MAX_VALUE, p.kind == "train",
            order * 2 * BAND + (if (p.named) 0 else BAND) + BAND - 1 - p.pr.coerceIn(0, BAND - 1))
    }

    /** Per zoom [MIN_ZOOM]..[MAX_ZOOM]: index in [points] → shift, only for the signs that move. */
    fun shifts(points: List<Point>): List<Map<Int, Shift>> = (MIN_ZOOM..MAX_ZOOM).map { shiftsAt(points, it) }

    private fun shiftsAt(points: List<Point>, z: Int): Map<Int, Shift> {
        val out = HashMap<Int, Shift>()
        val scale = 512.0 * (1L shl z) / SIZE[z - MIN_ZOOM]
        val at = points.indices.filter { z in points[it].from..points[it].to }
        val xs = DoubleArray(at.size) { points[at[it]].mx * scale }
        val ys = DoubleArray(at.size) { points[at[it]].my * scale }
        val half = DoubleArray(at.size) { if (points[at[it]].train) HALF_TRAIN else HALF }
        fun square(x: Long, y: Long) = (x shl 32) or y
        val grid = HashMap<Long, MutableList<Int>>()
        for (k in at.indices) grid.getOrPut(square(floor(xs[k] / AROUND).toLong(), floor(ys[k] / AROUND).toLong())) { ArrayList(2) } += k
        // the signs within AROUND of sign k in x and y, itself too, in input order
        fun near(k: Int): List<Int> {
            val cx = floor(xs[k] / AROUND).toLong(); val cy = floor(ys[k] / AROUND).toLong()
            val r = ArrayList<Int>()
            for (x in cx - 1..cx + 1) for (y in cy - 1..cy + 1) grid[square(x, y)]?.forEach { o ->
                if (abs(xs[o] - xs[k]) <= AROUND && abs(ys[o] - ys[k]) <= AROUND) r += o
            }
            return r.sorted()
        }
        val seen = BooleanArray(at.size)
        for (k in at.indices) {
            if (seen[k]) continue
            seen[k] = true
            val group = arrayListOf(k)
            val around = HashSet<Int>()
            var q = 0
            while (q < group.size) {
                val g = group[q++]
                for (o in near(g)) {
                    around += o
                    val reach = half[o] + half[g]
                    if (!seen[o] && abs(xs[o] - xs[g]) < reach && abs(ys[o] - ys[g]) < reach) { seen[o] = true; group += o }
                }
            }
            if (group.size !in 2..MAX_GROUP || around.size - group.size > MAX_AROUND) continue
            group.sort()
            val moved = apart(group.map { xs[it] }, group.map { ys[it] }, group.map { half[it] }, group.indices.minBy { points[at[group[it]]].rank }) ?: continue
            val others = around - group.toSet()
            val free = group.indices.all { i ->
                val g = group[i]
                others.all { o -> abs(xs[g] + moved[i].x - xs[o]) >= half[g] + half[o] || abs(ys[g] + moved[i].y - ys[o]) >= half[g] + half[o] }
            }
            if (!free) continue // one of the others would be covered instead
            for (i in group.indices) if (moved[i].x != 0 || moved[i].y != 0) out[at[group[i]]] = moved[i]
        }
        return out
    }

    /** The whole-pixel shifts that take the boxes off each other while [first] stays, null when they do not fit within [MAX_SHIFT]. */
    private fun apart(x: List<Double>, y: List<Double>, half: List<Double>, first: Int): List<Shift>? {
        val n = x.size
        val px = x.toDoubleArray(); val py = y.toDoubleArray()
        for (round in 0 until ROUNDS) {
            var touched = false
            for (a in 0 until n) for (b in a + 1 until n) {
                val near = max(abs(x[b] - x[a]), abs(y[b] - y[a]))
                val want = half[a] + half[b] + 1.5 + 2 * min(near, NEAR)
                val dx = px[b] - px[a]; val dy = py[b] - py[a]
                if (abs(dx) >= want - 0.01 || abs(dy) >= want - 0.01) continue
                touched = true
                if (abs(dx) >= abs(dy)) {
                    val push = want - abs(dx); val s = if (dx >= 0) 1 else -1
                    if (a == first) px[b] += s * push else if (b == first) px[a] -= s * push
                    else { px[a] -= s * push / 2; px[b] += s * push / 2 }
                } else {
                    val push = want - abs(dy); val s = if (dy >= 0) 1 else -1
                    if (a == first) py[b] += s * push else if (b == first) py[a] -= s * push
                    else { py[a] -= s * push / 2; py[b] += s * push / 2 }
                }
            }
            if (!touched) break
        }
        val r = (0 until n).map { Shift(floor(px[it] - x[it] + 0.5).toInt(), floor(py[it] - y[it] + 0.5).toInt()) }
        if (r.any { abs(it.x) > MAX_SHIFT || abs(it.y) > MAX_SHIFT }) return null
        for (a in 0 until n) for (b in a + 1 until n) {
            if (abs(x[a] + r[a].x - x[b] - r[b].x) < half[a] + half[b] && abs(y[a] + r[a].y - y[b] - r[b].y) < half[a] + half[b]) return null
        }
        return r
    }
}
