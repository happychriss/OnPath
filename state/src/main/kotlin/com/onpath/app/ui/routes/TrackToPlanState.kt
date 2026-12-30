package com.onpath.app.ui.routes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.PlanGpx
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.TrackToPlan
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.Say
import com.onpath.app.ui.ShownTrack
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.strings.*

/**
 * Re-traces a track off the caller's thread ([TrackToPlan.fit] with our router): [got] runs on the caller's thread with the
 * fit, or null (the straight-line engine, or a failure – reported as before unless [cancel] was asked). The app:
 * `CoroutineTrackFitter` (the routing background thread); the planner: its routing worker. [progress]: the share done in
 * percent, on the caller's thread too.
 */
fun interface TrackFitter {
    fun fit(track: List<GeoPoint>, act: Activity, level: Int, cancel: RouteCancel, progress: (Int) -> Unit, got: (TrackToPlan.Result?) -> Unit)
}

/** What [TrackToPlanState] asks of the rest of the app (the main thread). */
interface TrackToPlanPorts : Say {
    /** The track shown on the map; null = none. */
    val shown: ShownTrack?
    /** The plan [before] gives way to a new one (its marked-trails level goes with it). */
    fun newPlan(before: List<GeoPoint>) = Unit
    /** Closes the shown track. */
    fun closeShown()
    /** The plan's activity. */
    val activity: Activity
    /** The plan's T level. */
    val sac: Int
    /** The routing data parts [track] crosses with [act]. */
    fun routingParts(track: List<GeoPoint>, act: Activity): List<String>
    /** Routing data along [parts] is checked / asked for: the parts still missing. */
    fun ensureRoutingData(parts: List<String>): List<String>
    /** The plan's points are changed by [block] – one Undo step, stored, routed. */
    fun change(block: MutableList<GeoPoint>.() -> Unit)
    fun rememberPlaceName(p: GeoPoint, name: String)
    /**
     * The plan's activity / T level as they were before the track shown here switched them (null = unchanged): the plan that
     * leaves the map goes under Zuletzt with its own, with its detour points. Read once, on the success path.
     */
    fun leavingProfile(): OwnProfile? = null
}

/**
 * A track made a plan: "Als Plan übernehmen" ([planFromShown]) – an exported plan GPX comes back with
 * its own points, any other track is re-traced by [fitter] with the current activity; the result replaces the plan (Undo brings
 * it back, the replaced plan goes under Zuletzt). [busy] = a modal box with Cancel over everything (owner – nothing
 * else at the same time; it takes minutes for a long track, points set meanwhile were overwritten).
 * Android-free and coroutine-free: the browser planner takes this file as it is.
 */
class TrackToPlanState(
    private val plan: PlanDocument,
    private val save: SaveState,
    private val ports: TrackToPlanPorts,
    private val fitter: TrackFitter,
    /** Elapsed real time in ms (the duration of the track fit in the log). */
    private val elapsedMs: () -> Long,
) {
    var busy by mutableStateOf(false)
        private set

    /** The share of the running take that is done, 0..100 – never back (a long tour takes minutes, 4:26 on a Pixel 7 for 624 km). */
    var percent by mutableStateOf(0)
        private set
    private var cancelRun: RouteCancel? = null

    private fun sayError(text: String, place: NoticePlace) = ports.say(text, NoticeKind.ERROR, place)

    fun cancel() {
        Problems.trace("plan", "Track → plan cancelled by the user")
        cancelRun?.cancel()
        busy = false
    }

    /**
     * The track sheet's "Als Plan übernehmen" (owner; routing/TrackToPlan): our router and the current activity re-trace
     * the track; the result replaces the plan (Undo brings it back). An unsaved plan asks first ([unlessUnsaved], P3).
     */
    fun planFromShown() = unlessUnsaved("Track → plan") { planFromShownNow() }

    fun planFromShownNow() {
        val sh = ports.shown ?: return
        val track = sh.segments.flatten().takeIf { it.size >= 2 } ?: return
        // an exported OnPath plan (gpx/PlanGpx): its <wpt> are the route points – the plan comes back exactly, with names
        PlanGpx.stopsOf(track, sh.waypoints)?.let { stops ->
            Problems.trace("plan", "Track → plan: the file's ${stops.size} route points (a plan GPX), no fitting")
            val pts = stops.map { GeoPoint(it.lat, it.lon) }
            val leaving = ports.leavingProfile() // before the track closes: the note belongs to the shown track
            ports.closeShown()
            // pinned route points come back pinned
            plan.pin(PlanGpx.pinnedOf(stops).map { pts[it] })
            save.keepAsDraft("replaced by a track's plan", leaving)
            ports.newPlan(plan.points.toList())
            ports.change { clear(); addAll(pts) }
            stops.forEachIndexed { i, w -> w.name?.let { ports.rememberPlaceName(pts[i], it) } }
            return
        }
        planFromLine(track, ports.routingParts(track, ports.activity), ports.activity, ports.sac) { if (it) ports.closeShown() }
    }

    /**
     * [track] → a plan (routing/TrackToPlan) with [act] / [level], [parts] = its routing data; [done] true just before the plan replaces the old one,
     * false when nothing changes. The replaced plan goes under Zuletzt only here, on the success path (a failed or cancelled take leaves Zuletzt alone), as
     * [leaving] (its activity / T level when the caller switched them already), else as the ports say.
     */
    fun planFromLine(track: List<GeoPoint>, parts: List<String>, act: Activity, level: Int, leaving: OwnProfile? = null, done: (Boolean) -> Unit) {
        if (busy) return done(false)
        // routing data along the track first: without a part the plan would leave the track there; not checked counts as missing
        val missing = try { ports.ensureRoutingData(parts).isNotEmpty() } catch (e: Exception) {
            Problems.warn("routing", "Routing data along the track not checked; no plan from the track", e); true
        }
        if (missing) { sayError(Txt.s(Res.string.plan_from_track_wait), NoticePlace.MAP); return done(false) }
        busy = true
        percent = 0
        val cancel = RouteCancel().also { cancelRun = it }
        val t0 = elapsedMs()
        // a cancelled run may still tell its share: not in the box of the next one
        fitter.fit(track, act, level, cancel, { if (cancelRun === cancel && it > percent) percent = it.coerceAtMost(100) }) { r ->
            if (cancelRun === cancel) cancelRun = null
            if (cancel.isCancelled) done(false) // the user cancelled: nothing changes
            else {
                busy = false
                if (r == null || r.points.size < 2) { sayError(Txt.s(Res.string.plan_from_track_failed), NoticePlace.MAP); done(false) }
                else {
                    Problems.trace("plan", "Track → plan: ${track.size} track points → ${r.points.size} route points, follows ${(r.follows * 100).toInt()} %, " +
                        "${r.calls} routing calls, ${r.failedLegs} legs without a route, ${elapsedMs() - t0} ms")
                    val own = leaving ?: ports.leavingProfile() // before [done] closes the shown track
                    done(true)
                    save.keepAsDraft("replaced by a track's plan", own)
                    ports.newPlan(plan.points.toList())
                    ports.change { clear(); addAll(r.points) }
                }
            }
        }
    }
}
