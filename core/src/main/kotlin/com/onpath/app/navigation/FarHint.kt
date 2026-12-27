package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint

/**
 * „Route beginnt … entfernt“ stands once it was shown (Chriss 2026-12-27, Pixel 8: it went on and off): an inaccurate
 * position, minutes without a new one or the first GPS fix of a phone lying still (the service asks only while moving,
 * [com.onpath.app.recording.GuidanceGate.offRouteCheck]) do not take it away. It goes with the answer ([NavState.quiet]), the
 * route reached, another route, the end of the tour, or a known position near enough for „Hinführen“ (the service asks that).
 * One per app; main thread only.
 */
class FarHint {
    private var held: NavPrompt.FarStart? = null
    private var of: Pair<Long, Long>? = null

    /**
     * What Navigate shows: the service's question, else the far start on the provisional position ([FarLead.onProvisional]),
     * else the one that stands. [known] = the position when it is good enough to count the distance from; null = the last number stays.
     */
    fun shown(tourId: Long?, nav: NavState?, known: GeoPoint?, fix: Provisional.Fix?): NavPrompt? {
        val s = nav?.session
        val key = if (tourId != null && s != null) tourId to s.token else null
        if (key != of) { of = key; held = null }
        val asked = nav?.prompt
        if (s == null || asked != null || nav.quiet || s.reached || s.rerouted) {
            // the service forgets its question when it reads the same route again: the answer then goes without its number
            held = (asked as? NavPrompt.FarStart)?.takeIf { it.tooFar }?.copy(id = FarLead.PROVISIONAL_ID)
            return asked
        }
        val start = s.original.firstOrNull()
        held = FarLead.onProvisional(nav, known, fix) ?: held?.let { h ->
            val now = h.copy(maxM = FarLead.maxM(s.activity)) // the activity may have been switched
            if (known == null || start == null) now else now.copy(distanceM = Geo.distance(known, start), bearingDeg = Geo.bearing(known, start))
        }?.takeIf { it.tooFar }
        return held
    }
}
