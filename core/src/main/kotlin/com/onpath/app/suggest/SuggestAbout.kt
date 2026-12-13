package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import kotlin.math.max

/**
 * The wish's time and ascent as one value each, set with − / + (owner 2026-12-13, tester feedback point 3, variant A):
 * „etwa 2 h“ in ½-h steps, „etwa 400 m“ in 50-m steps, the bottom of the ascent is „egal“. The span the search uses
 * around a value is this one rule, for app and planner alike (the app's SuggestWish.ask, the planner's WebSuggest):
 * a quarter either way, at least ¼ h / 50 m. The scales' numbers are mirrored in the planner's suggest.ts (steps only).
 */
object SuggestAbout {
    const val H_MIN = 0.5
    const val H_MAX = 8.0
    const val H_STEP = 0.5
    const val UP_MAX = 1500.0
    const val UP_STEP = 50.0
    /** The time's pre-set: „etwa 2 h“. */
    const val HOURS_START = 2.0

    /** The ascent's pre-set from the activity: on foot 400 m, mountain bikes 800 m, the other bikes 600 m. */
    fun ascentStart(a: Activity): Double = when (a) {
        Activity.HIKE -> 400.0
        Activity.MTB, Activity.EMTB -> 800.0
        else -> 600.0
    }

    /** „etwa [about] h“ → from–to hours: a quarter either way, at least a quarter hour. */
    fun hours(about: Double): DoubleArray {
        val h = about.coerceIn(H_MIN, H_MAX)
        val d = max(0.25, h / 4)
        return doubleArrayOf(h - d, h + d)
    }

    /** „etwa [about] m“ → from–to metres (whole 10 m): a quarter either way, at least 50 m; null or ≤ 0 = „egal“ (null). */
    fun ascent(about: Double?): Array<Double?>? {
        if (about == null || about <= 0.0) return null
        val a = about.coerceAtMost(UP_MAX)
        val d = max(UP_STEP, a / 4)
        fun ten(v: Double) = Math.round(v / 10.0) * 10.0
        return arrayOf(ten(max(0.0, a - d)), ten(a + d))
    }

    /** One tap on − ([dir] -1) or + (+1) on the time. */
    fun stepHours(v: Double, dir: Int): Double = (v + dir * H_STEP).coerceIn(H_MIN, H_MAX)

    /** One tap on − or + on the ascent; 0 = „egal“. */
    fun stepAscent(v: Double, dir: Int): Double = (v + dir * UP_STEP).coerceIn(0.0, UP_MAX)
}
