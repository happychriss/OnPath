package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import kotlin.math.max
import kotlin.math.min

/**
 * The wish's time, length and ascent as one value each, set with − / + (owner, tester feedback point 3,
 * variant A; the length and „egal“ the same day): „etwa 2 h“ in ½-h steps, „etwa 8 km“ in 1-km steps on foot and 5-km
 * steps on wheels, „etwa 400 m“ in 50-m steps. 0 = „egal“, the bottom of every scale and what all three start with. The
 * first + on the time or the length jumps to what is usual. A search needs the time **or** the length ([valid]); setting
 * one makes the other „egal“ (the sheets), so the two never contradict each other. The span the search uses around a
 * value is this one rule, for app and planner alike (the app's SuggestWish.ask, the planner's WebSuggest): a quarter
 * either way, at least ¼ h / 1 km / 50 m. The scales' numbers are mirrored in the planner's suggest.ts (steps only);
 * WebSuggestTest compares them.
 */
object SuggestAbout {
    const val H_MIN = 0.5
    const val H_MAX = 8.0
    const val H_STEP = 0.5
    const val UP_MAX = 1500.0
    const val UP_STEP = 50.0
    /**
     * The ascent's „möglichst eben“ (owner 2026-12-20, card „Minus ab egal“): − on „egal“ goes here, + back to „egal“.
     * Not a number of metres: the search limits the ascent relative to the way and the steepest stretch (Character).
     */
    const val FLAT = -1.0
    /** The usual time, the first + on „egal“: „etwa 2 h“. */
    const val HOURS_START = 2.0

    private fun foot(a: Activity) = a == Activity.HIKE

    /** The usual length, the first + on „egal“: on foot 8 km; on wheels about 2 h at the activity's pace (settings.json). */
    fun kmStart(a: Activity): Double = when (a) {
        Activity.HIKE -> 8.0
        Activity.MTB, Activity.EMTB -> 25.0
        Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.EBIKE -> 35.0
    }
    fun kmStep(a: Activity): Double = if (foot(a)) 1.0 else 5.0
    fun kmMin(a: Activity): Double = if (foot(a)) 2.0 else 5.0
    fun kmMax(a: Activity): Double = if (foot(a)) 30.0 else 120.0

    /** Enough for a search: a time or a length (owner: „Länge oder Zeit festlegen“). */
    fun valid(hours: Double, km: Double): Boolean = hours > 0.0 || km > 0.0

    /** „etwa [about] h“ → from–to hours: a quarter either way, at least a quarter hour. */
    fun hours(about: Double): DoubleArray {
        val h = about.coerceIn(H_MIN, H_MAX)
        val d = max(0.25, h / 4)
        return doubleArrayOf(h - d, h + d)
    }

    /** „etwa [about] km“ → from–to km: a quarter either way, at least 1 km. */
    fun km(about: Double, a: Activity): DoubleArray {
        val km = about.coerceIn(kmMin(a), kmMax(a))
        val d = max(1.0, km / 4)
        return doubleArrayOf(km - d, km + d)
    }

    /** „etwa [about] m“ → from–to metres (whole 10 m): a quarter either way, at least 50 m; null or ≤ 0 = „egal“ (null). */
    fun ascent(about: Double?): Array<Double?>? {
        if (about == null || about <= 0.0) return null
        val a = about.coerceAtMost(UP_MAX)
        val d = max(UP_STEP, a / 4)
        fun ten(v: Double) = Math.round(v / 10.0) * 10.0
        return arrayOf(ten(max(0.0, a - d)), ten(a + d))
    }

    /**
     * One tap on a scale that starts at „egal“ (0): the first + jumps to [start], the first − one step below it (owner
     * 2026-12-20: „müsste 1,5 Stunden anzeigen“); at [least] − rests (no way round back to „egal“ – time and length
     * make each other „egal“ when the other is set).
     */
    private fun step(v: Double, dir: Int, start: Double, step: Double, least: Double, most: Double): Double = when {
        v <= 0.0 -> if (dir > 0) start else maxOf(least, start - step)
        v + dir * step < least -> least
        else -> min(most, v + dir * step)
    }

    /** One tap on − ([dir] -1) or + (+1) on the time; 0 = „egal“. */
    fun stepHours(v: Double, dir: Int): Double = step(v, dir, HOURS_START, H_STEP, H_MIN, H_MAX)

    /** One tap on − or + on the length for activity [a]; 0 = „egal“. */
    fun stepKm(v: Double, dir: Int, a: Activity): Double = step(v, dir, kmStart(a), kmStep(a), kmMin(a), kmMax(a))

    /**
     * One tap on − or + on the ascent, one scale „möglichst eben“ ([FLAT], the bottom) · „egal“ (0, the start) · 50 m …
     * [UP_MAX]: + counts up from „egal“ (how much is too much differs a lot), − goes down to „möglichst eben“.
     */
    fun stepAscent(v: Double, dir: Int): Double = when {
        v < 0.0 -> if (dir > 0) 0.0 else FLAT
        v == 0.0 -> if (dir > 0) UP_STEP else FLAT
        else -> (v + dir * UP_STEP).let { if (it < UP_STEP) 0.0 else min(UP_MAX, it) }
    }

    /** The wished length [km] when the activity changes: kept on the same scale (bike → MTB), else what is usual there. */
    fun kmFor(km: Double, from: Activity, to: Activity): Double = if (km <= 0.0 || foot(from) == foot(to)) km else kmStart(to)
}
