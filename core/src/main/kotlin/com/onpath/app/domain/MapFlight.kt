package com.onpath.app.domain

import com.onpath.app.routing.GeoPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * How long the map flies to another place (owner: from Hilden to Hurghada, nicer than a jump). The arc – out, across, in –
 * is MapLibre's own flight (van Wijk & Nuij, "Smooth and efficient zooming and panning"; app: animateCamera, planner:
 * flyTo, both with curve [RHO]); here only its time, from the length of that arc as it is seen, so that a short way stays
 * short and nobody waits for a long one.
 */
object MapFlight {
    /** The longest flight (ms), and on a phone whose map stutters ([com.onpath.app.map.ReliefAuto.stutters]). */
    const val MAX_MS = 3_500
    const val MAX_SLOW_MS = 1_200
    /** Time per unit of the arc: a bit over three seconds for some thousand kilometres. */
    private const val MS_PER_UNIT = 330.0
    /** MapLibre's default curve. */
    private const val RHO = 1.42
    /** MapLibre's world at zoom 0 (dp / CSS px). */
    private const val WORLD = 512.0

    /**
     * Milliseconds from [from] at [fromZoom] to [to] at [toZoom] on a map [view] dp wide or high (the larger); at least
     * [base], what a short move takes. 0 = no animation wanted ([animate] false: the system's „remove animations“).
     */
    fun ms(from: GeoPoint, fromZoom: Double, to: GeoPoint, toZoom: Double, view: Double, base: Int, slow: Boolean = false, animate: Boolean = true): Int {
        if (!animate) return 0
        val s = length(distance(from, to) * WORLD * exp(fromZoom * ln(2.0)), view, view / exp((toZoom - fromZoom) * ln(2.0)))
        if (!s.isFinite()) return base
        return (s * MS_PER_UNIT).roundToInt().coerceIn(base, maxOf(base, if (slow) MAX_SLOW_MS else MAX_MS))
    }

    /** The arc's length: [u] = the way, [w0] / [w1] = the view's size before and after, all in px at the first zoom. */
    private fun length(u: Double, w0: Double, w1: Double): Double {
        if (u < 1.0) return abs(ln(w1 / w0)) / RHO
        val r2 = RHO * RHO
        fun r(w: Double, sign: Int): Double {
            val b = (w1 * w1 - w0 * w0 + sign * r2 * r2 * u * u) / (2 * w * r2 * u)
            return if (b > 0) -ln(sqrt(b * b + 1) + b) else ln(sqrt(b * b + 1) - b) // the same, exact for large b
        }
        return (r(w1, -1) - r(w0, 1)) / RHO
    }

    /** Distance on the map, 1 = once around the world (the short way over the date line). */
    private fun distance(a: GeoPoint, b: GeoPoint): Double {
        val dx = abs(a.lon - b.lon) / 360.0
        return hypot(minOf(dx, 1 - dx), y(a.lat) - y(b.lat))
    }

    private fun y(lat: Double) = ln(tan(PI / 4 + lat.coerceIn(-85.0, 85.0) * PI / 360)) / (2 * PI)
}
