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

    /** The highest point of the line from [fromM] metres to the end (between two points too). */
    fun highestFrom(d: ProfileData, fromM: Double): Double {
        var best = d.ele.last()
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
 * The profile's fill (owner, polish 8): [BASE_ALPHA] of the line's colour at the top fading to nothing, and
 * where the way is steep up to [MAX_EXTRA_ALPHA] more. The slope is taken over [WINDOW_M] around each point (so a DEM
 * bump or a short ramp does not paint a stripe) and turned into [LEVELS] fine steps from 5 % (nothing) to 15 % and more
 * (all) – neighbouring steps differ by a few per cent of colour, the fill shades along the way. Pure, unit-tested.
 */
object ProfileFill {
    const val BASE_ALPHA = 0.30f
    const val MAX_EXTRA_ALPHA = 0.22f
    const val LEVELS = 8
    const val WINDOW_M = 300.0
    private const val FROM_PCT = 5.0
    private const val TO_PCT = 15.0

    fun alpha(level: Int): Float = MAX_EXTRA_ALPHA * level / (LEVELS - 1)

    /** Per point its level 0..[LEVELS]-1: the absolute slope over [WINDOW_M] centred on it, 5 % → 0, ≥ 15 % → top. */
    fun levels(dist: DoubleArray, ele: DoubleArray): IntArray {
        val n = minOf(dist.size, ele.size)
        val out = IntArray(n)
        if (n < 2) return out
        var a = 0; var b = 0
        for (i in 0 until n) {
            // the window [dist[i] - W/2, dist[i] + W/2], clamped to the profile
            while (dist[a] < dist[i] - WINDOW_M / 2 && a < i) a++
            while (b + 1 < n && dist[b + 1] <= dist[i] + WINDOW_M / 2) b++
            if (b < i) b = i
            var lo = a; var hi = b
            // at the ends the window is too short: widen it to the full width where the profile allows
            while (dist[hi] - dist[lo] < WINDOW_M && (lo > 0 || hi < n - 1)) { if (lo > 0) lo--; if (hi < n - 1) hi++ }
            val run = dist[hi] - dist[lo]
            if (run <= 0) continue
            val pct = kotlin.math.abs(ele[hi] - ele[lo]) / run * 100
            val share = ((pct - FROM_PCT) / (TO_PCT - FROM_PCT)).coerceIn(0.0, 1.0)
            out[i] = Math.round(share * (LEVELS - 1)).toInt()
        }
        return out
    }
}
