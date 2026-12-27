package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint

/**
 * „Route beginnt … entfernt“ stands once it was shown (Chriss 2026-12-27, Pixel 8: it went on and off): an inaccurate
 * position, minutes without a new one or the first GPS fix of a phone lying still (the service asks only while moving,
 * [com.onpath.app.recording.GuidanceGate.offRouteCheck]) do not take it away. It goes with the answer ([NavState.quiet]), the
 * route reached, a way taken there („Hinführen“), the end of the tour, or a known position near enough for „Hinführen“ (the service asks that).
 * The route read again in the same tour (worked out anew, an edited plan: a new token) keeps it while its start is too far
 * from the last known position: the service starts afresh there and would ask only after the next metres on GPS.
 * One per app; main thread only.
 */
class FarHint {
    private var held: NavPrompt.FarStart? = null
    private var of: Long? = null
    private var place: GeoPoint? = null // the last known position

    /**
     * What Navigate shows: the service's question, else the far start on the provisional position ([FarLead.onProvisional]),
     * else the one that stands. [known] = the position when it is good enough to count the distance from; null = the last number stays.
     */
    fun shown(tourId: Long?, nav: NavState?, known: GeoPoint?, fix: Provisional.Fix?): NavPrompt? {
        val s = nav?.session
        val key = tourId.takeIf { s != null }
        if (key != of) { of = key; held = null; place = null }
        if (known != null) place = known
        val asked = nav?.prompt
        if (s == null || asked != null || nav.quiet || s.reached || s.rerouted) {
            // the service forgets its question when it reads the same route again: the answer then goes without its number
            held = (asked as? NavPrompt.FarStart)?.takeIf { it.tooFar }?.copy(id = FarLead.PROVISIONAL_ID)
            return asked
        }
        val start = s.original.firstOrNull()
        held = FarLead.onProvisional(nav, known, fix) ?: held?.let { h ->
            val now = h.copy(maxM = FarLead.maxM(s.activity)) // the activity may have been switched
            val at = place
            if (at == null || start == null) now else now.copy(distanceM = Geo.distance(at, start), bearingDeg = Geo.bearing(at, start))
        }?.takeIf { it.tooFar }
        return held
    }
}
