package com.onpath.app.recording

import com.onpath.app.data.Geo
import com.onpath.app.gpx.TrackPoint

/**
 * When the „GPS jumps" are right and the last point is the wrong one (captain 2026-12-12; core „never lose a track").
 * [PointFilter] compares every fix with the last accepted point. Was that one a wrong far position – the first fix of a
 * tour, the first after a GPS gap – every real fix after it was a jump and dropped, for as long as the distance divided
 * by the time stayed above [PointFilter.MAX_SPEED_MS]: 50 km off = 24 minutes without track, navigation, arrival.
 *
 * So the dropped fixes are compared with each other: [AGREE] in a row, each reachable from the one before, are the real
 * place. The last of them starts a new track piece, no distance across. Scattered jumps never agree; a wrong place that
 * holds for fewer fixes stays out as before. Not thread-safe (the location thread only).
 */
class JumpRun {
    private var prev: TrackPoint? = null
    private var agreeing = 0

    /** Fix [p] was judged [verdict]: is it the new place (kept, as the first point of a new piece)? */
    fun newPlace(p: TrackPoint, verdict: PointFilter.Verdict): Boolean {
        if (verdict != PointFilter.Verdict.JUMP) { prev = null; agreeing = 0; return false }
        agreeing = if (prev?.let { reachable(it, p) } == true) agreeing + 1 else 1
        prev = p
        if (agreeing < AGREE) return false
        prev = null; agreeing = 0
        return true
    }

    private fun reachable(a: TrackPoint, b: TrackPoint): Boolean {
        val dt = ((b.timeMs ?: return false) - (a.timeMs ?: return false)) / 1000.0
        return dt > 0 && Geo.distance(a.lat, a.lon, b.lat, b.lon) / dt <= PointFilter.MAX_SPEED_MS
    }

    companion object {
        /** Fixes in a row that agree: 5 s at one fix a second; a jump the receiver corrects at once is shorter. */
        const val AGREE = 5
    }
}
