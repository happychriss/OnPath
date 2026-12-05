package com.onpath.app.domain

import com.onpath.app.navigation.Provisional
import com.onpath.app.recording.GpsStatus
import com.onpath.app.recording.useNetworkFix
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_start_approx

/**
 * „Als Ziel“ from my position (owner 2026-12-04, S10 indoors: „Ja, mit WLAN-Position planen“): which position a route
 * may start from. A GPS fix as before (the chip says WEAK / GOOD). Without one, a fresh approximate position – the
 * tracker's own Wi-Fi / fused fix, published or kept for planning only (LocationTracker.planApprox) – is used too, and
 * the plan sheet says „Start ungefähr (±… m)“ ([hint], [com.onpath.app.domain.plan.PlanSession.approxStart]; owner
 * 2026-12-05). The start never moves to a later GPS fix by itself. Old or very coarse stays blocked. Pure.
 */
object FromMe {
    /**
     * An approximate fix older than this is no start (the seed from an hour ago, a fix from the train). Navigate's own
     * limit for an indoor start ([Provisional.MAX_AGE_MS]); longer than the GPS chip's 20 s because Android throttles
     * Wi-Fi scans (4 per 2 min for an app in the foreground) – a still phone indoors gets a new network fix only every
     * 30–60 s (the S10's case).
     */
    const val MAX_AGE_MS = Provisional.MAX_AGE_MS

    /**
     * Coarser than this is no start: a cell guess (typically ±500 m … km) would start the route on the wrong side of a
     * valley or river. ±200 m (the owner's Wi-Fi case) passes with room; Navigate's dot limit is 150 m (NET_MAX_ACCURACY_M).
     */
    const val APPROX_MAX_M = 300f

    /** A GPS fix counts as current this long – the same 20 s as the GPS chip (LocationTracker.status). */
    const val GPS_FRESH_MS = 20_000L

    /** The app's current fix as the tracker holds it: [provider] ("gps", "network", "fused"), accuracy, age. */
    data class Fix(val provider: String?, val hasAccuracy: Boolean, val accuracyM: Float, val ageMs: Long) {
        val gps: Boolean get() = provider == "gps"
    }

    /** A usable start: [approxM] = how approximate (±m: a Wi-Fi / fused fix, a GPS fix worse than [EXACT_GPS_M]), null = exact. */
    data class Use(val approxM: Int?)

    /** The position a route may start from now, or null (none usable: no permission, location off, old, coarse). */
    fun use(status: GpsStatus, fix: Fix?): Use? {
        if (status == GpsStatus.NO_PERMISSION || status == GpsStatus.OFF || fix == null) return null
        // a GPS fix: as before – the chip's status says whether it is current
        if (fix.gps) return if (status == GpsStatus.WEAK || status == GpsStatus.GOOD)
            Use(if (fix.hasAccuracy && fix.accuracyM > EXACT_GPS_M) Math.round(fix.accuracyM) else null) else null
        if (!fix.hasAccuracy || fix.accuracyM > APPROX_MAX_M || fix.ageMs > MAX_AGE_MS) return null
        return Use(Math.round(fix.accuracyM).coerceAtLeast(1))
    }

    /** A fix with its place: the tracker's published fix (the map's dot) or its [Route.PLAN_ONLY] fix. */
    data class Seen(val p: GeoPoint, val fix: Fix)

    /** The start „Als Ziel“ from my position uses: [p], [approxM] = ±m when it is approximate ([Use]), null = exact. */
    data class Start(val p: GeoPoint, val approxM: Int?)

    /**
     * THE rule for „Als Ziel“ from my position – the first-point menu, the POI menu and the place card ask this one
     * function (owner 2026-12-04, „mit WLAN-Position planen“): the [published] fix (the map's dot) by [use]; when it is
     * not usable and older than [GPS_FRESH_MS] (or there is none), the tracker's [planApprox] – a Wi-Fi / fused fix the
     * map and the track did not take ([network] → [Route.PLAN_ONLY], e.g. indoors after a GPS fix at the door) – by the
     * same [use] limits (≤ [APPROX_MAX_M], ≤ [MAX_AGE_MS] old, so it ages out by itself). null = no usable start.
     */
    fun start(status: GpsStatus, published: Seen?, planApprox: Seen?): Start? {
        if (published != null) use(status, published.fix)?.let { return Start(published.p, it.approxM) }
        if (published != null && published.fix.ageMs <= GPS_FRESH_MS) return null
        val a = planApprox?.takeIf { !it.fix.gps } ?: return null
        return use(status, a.fix)?.let { Start(a.p, it.approxM) }
    }

    /** Where the tracker puts a network / fused fix ([network]). */
    enum class Route {
        /** The map's dot and the track's listener (LocationTracker.publish) – the old rule [useNetworkFix], unchanged. */
        PUBLISH,
        /** Only as a possible plan start ([start]'s planApprox): never the dot, never a track point. */
        PLAN_ONLY,
        DROP,
    }

    /**
     * A network / fused fix in the tracker: shown and recorded only by the unchanged [useNetworkFix]; a fix it rejects
     * (GPS was seen, the fix is worse than NET_MAX_ACCURACY_M or GPS is not stale yet) may still be a plan start when it
     * is within [APPROX_MAX_M] – the border to recording: such a fix never reaches the track or the dot.
     */
    fun network(lastGpsElapsed: Long, nowElapsed: Long, hasAccuracy: Boolean, accuracyM: Float, lastGpsAccuracyM: Float): Route = when {
        useNetworkFix(lastGpsElapsed, nowElapsed, hasAccuracy, accuracyM, lastGpsAccuracyM) -> Route.PUBLISH
        hasAccuracy && accuracyM <= APPROX_MAX_M -> Route.PLAN_ONLY
        else -> Route.DROP
    }

    /**
     * A GPS fix worse than this is approximate too (the sheet says so): the GPS chip's WEAK (LocationTracker.status). A
     * GOOD fix (≤ 25 m) is an exact start – the sheet says nothing.
     */
    const val EXACT_GPS_M = 25f

    /** The ±m the sheet shows for [m]: to the nearest 10 m, at least 10 (±203 m → ±200 m; a fix is never that exact). */
    fun shownM(m: Int): Int = maxOf(10, Math.round(m / 10.0).toInt() * 10)

    /**
     * The sheet says so only above this (captain 2026-12-05): at ±30 m the start sits visibly right, and outdoors under trees
     * a line from 25 m on would be constant noise – the line is for the Wi-Fi case (owner 2026-12-05).
     */
    const val HINT_ABOVE_M = 50

    /** The sheet's line for an approximate start of ±[m] (null = exact or ≤ [HINT_ABOVE_M], no line): „Start ungefähr (±200 m)“. */
    fun hint(m: Int?): String? = m?.takeIf { it > HINT_ABOVE_M }?.let { Txt.s(Res.string.plan_start_approx, shownM(it)) }
}
