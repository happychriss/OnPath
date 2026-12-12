package com.onpath.app.navigation

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint

/**
 * "Guide me" in two steps (owner test 2026-12-06 16:55: 780 m took ~45 s while the whole tour was routed before anything
 * was shown): the navigator takes the short way first – here → point ① + the whole planned line ([Rerouter.Lead.SHORT]) –
 * and then asks this for the whole tour fresh from here through all points ([Rerouter.Lead.WHOLE]) in the background.
 * The whole tour replaces only the short way it was asked for: same [NavSession.version], the route not reached yet,
 * no question or other search open. Not found → the short way stays (reported). Not the navigator's running job:
 * off-route questions on the way there are not held up by it; a newer job drops it ([drop]).
 */
internal class WholeLead {
    private var job = -1
    private var version = -1
    /** The line version this swapped in ([took]); -1 = none. */
    private var taken = -1

    fun isFor(id: Int) = job >= 0 && id == job

    fun drop() { job = -1 }

    /** Line [v] is the whole tour that replaced the short way of the same tap: its „Neue Route“ was said ([VoiceGuide]). */
    fun took(v: Int) = taken >= 0 && v == taken

    /** The background job [id] after the short way was taken in [session]; none for a plan of fewer than two points. */
    fun start(id: Int, session: NavSession, original: NavLine, from: GeoPoint?): Navigator.Step {
        if (session.stops.size < 2 || from == null) return Navigator.Step()
        job = id; version = session.version
        return Navigator.Step(job = Navigator.Job(id, request(from, original, session, Rerouter.Lead.WHOLE)))
    }

    /**
     * The whole tour handed to [take] (line, way-there length, resume along, skip stop, turn round) when it may replace the
     * short way; else nothing changes. [idle] = no question open, no other search running.
     */
    fun result(outcome: Rerouter.Outcome, session: NavSession, idle: Boolean,
               take: (List<GeoPoint>, Double, Double, Int?, Boolean) -> Navigator.Step): Navigator.Step {
        job = -1
        when (outcome) {
            is Rerouter.Found -> {
                if (session.version == version && !session.reached && idle) {
                    return take(outcome.line, outcome.legM, outcome.resumeAlongM, null, false)
                        .also { taken = version + 1; Problems.trace("navigation", "Guide me: the whole tour taken") } // take bumps the version once
                }
                Problems.trace("navigation", "Guide me: the whole tour came after the way there changed – not taken")
            }
            is Rerouter.Failed -> if (outcome.reason != Rerouter.Reason.CANCELLED) Problems.warn("navigation",
                "Guide me: the whole tour could not be computed (${outcome.reason}) – the short way to point 1 stays")
        }
        return Navigator.Step()
    }

    companion object {
        /** The way there from [from] to the start of [session]'s plan; [lead] = which part. */
        fun request(from: GeoPoint, original: NavLine, session: NavSession, lead: Rerouter.Lead) = Rerouter.Request(from,
            original, 0.0, session.stops, session.visited, session.activity, session.sac,
            perRequestMs = Navigator.LEAD_REQUEST_MS, totalMs = Navigator.LEAD_TOTAL_MS, toStart = true,
            trails = session.trails, lead = lead)
    }
}
