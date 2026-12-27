package com.onpath.app.ui

import com.onpath.app.routing.ProfileData

/**
 * Indices of the points to draw for [columns] pixel columns: all when there are few, else per column the first, the
 * lowest, the highest and the last point, in order (the line looks the same at that width). Pure, unit-tested.
 */
fun columnIndices(dist: DoubleArray, ele: DoubleArray, total: Double, columns: Int): IntArray {
    val n = dist.size
    if (n <= 4 * columns || total <= 0) return IntArray(n) { it }
    val out = ArrayList<Int>(4 * columns + 2)
    var i = 0
    while (i < n) {
        val col = (dist[i] / total * columns).toInt().coerceIn(0, columns - 1)
        var lo = i; var hi = i; var j = i
        while (j + 1 < n && (dist[j + 1] / total * columns).toInt().coerceIn(0, columns - 1) == col) {
            j++
            if (ele[j] < ele[lo]) lo = j
            if (ele[j] > ele[hi]) hi = j
        }
        for (k in listOf(i, minOf(lo, hi), maxOf(lo, hi), j)) if (out.isEmpty() || out.last() < k) out += k
        i = j + 1
    }
    return out.toIntArray()
}

/** Which heights the profile's left axis writes (pure, `ProfileAxisTest`). */
object ProfileAxis {
    /**
     * [min] and [max] at the drawn heights [yMin] / [yMax] (pixels, y down) with labels [textH] high: both when they
     * keep a label's height and a bit apart and differ as written (whole metres), else only [max].
     */
    fun labels(min: Double, max: Double, yMin: Float, yMax: Float, textH: Float): List<Double> =
        if (min.toInt() != max.toInt() && kotlin.math.abs(yMin - yMax) >= textH * 1.2f) listOf(min, max) else listOf(max)

    /** The room left of the line for a height label [labelW] wide: the normal font's [min], more where the label needs it. */
    fun left(labelW: Float, gap: Float, min: Float): Float = maxOf(min, labelW + gap)

    /**
     * The drawing's top so that a label in the top right corner never lies on the line: [share] = how high the line gets
     * under it (0 = [bottom], 1 = the top), [clear] = the label's lower edge. [min] while the line passes below it or
     * there is no room to give (a sheet just opening).
     */
    fun top(share: Float, bottom: Float, clear: Float, min: Float): Float {
        if (share <= 0f || clear <= min || clear >= bottom) return min
        return maxOf(min, bottom - (bottom - clear) / share)
    }

    /**
     * The highest point of the line from [fromM] metres to the end (between two points too). The way may go on past the last
     * point with a height ([ProfileData.total] is the whole way): from there on the last height counts.
     */
    fun highestFrom(d: ProfileData, fromM: Double): Double {
        var best = d.ele.last()
        if (fromM >= d.dist.last()) return best
        for (i in d.dist.indices.reversed()) {
            if (d.dist[i] >= fromM) { if (d.ele[i] > best) best = d.ele[i]; continue }
            val next = d.dist[i + 1]
            val at = d.ele[i] + (fromM - d.dist[i]) / (next - d.dist[i]).coerceAtLeast(1e-9) * (d.ele[i + 1] - d.ele[i])
            return maxOf(best, at)
        }
        return best
    }

    /** The room under the line for the distance labels [labelH] high: the normal font's [min], more where they need it. */
    fun bottom(labelH: Float, gap: Float, min: Float): Float = maxOf(min, labelH + gap)
}

/**
 * The profile's fill (Chriss 2026-12-26, "Kräftiges Grün"): the area under the line carries the four steepness steps
 * (< 5 %, 5–10 %, 10–15 %, > 15 %) in full colour. Pure, unit-tested; the planner's profile.ts has the same rule.
 */
object ProfileFill {
    /** A stretch of one step [cls]: from kept point [from] to kept point [to] (positions in the kept list). */
    data class Run(val cls: Int, val from: Int, val to: Int)

    /**
     * The drawn stretches in order, without a gap: each span between two kept points takes the steepest step of the
     * segments in it (a short steep bit stays visible on a long route), neighbours of the same step are one stretch.
     */
    fun runs(keep: IntArray, steep: List<Int>): List<Run> {
        val out = ArrayList<Run>()
        for (j in 0 until keep.size - 1) {
            var k = 0
            for (i in keep[j] until minOf(keep[j + 1], steep.size)) if (steep[i] > k) k = steep[i]
            val last = out.lastOrNull()
            if (last != null && last.cls == k) out[out.lastIndex] = last.copy(to = j + 1) else out += Run(k, j, j + 1)
        }
        return out
    }
}
