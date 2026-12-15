package com.onpath.app.routing

import com.onpath.strings.*

/** The pure rules of the BRouter engine (profile per activity, via correction, wait counter) – no Android, no btools. */
object RouterRules {
    /** How long the last request on this thread waited for the engine lock (ms) – for the per-route log line. */
    /** Public: BRouterEngine (stays in :app, another module once this moves) sets it after taking the lock. */
    val lastLockWait = ThreadLocal<Long>()

    /** Ms the last limited request on the calling thread waited for another route to finish (0 = none / unknown). */
    fun lastLockWaitMs(): Long = lastLockWait.get() ?: 0L

    val CANCELLED: String get() = Txt.s(Res.string.plan_err_cancelled)

    /**
     * Longest out-and-back spike (one way) BRouter cuts at a via point – and the Planner at a leg join (its
     * trimSpike, PLANNER_VERSION 4). Much shorter for hiking, where a via point on a spur is usually a deliberate
     * goal (summit, viewpoint): 250 m cut off a point 100 m up a spur. 50 m still trims small snapping spikes.
     */
    /** Public: BRouterEngine (other module later) uses it as BRouter's via-correction distance. */
    fun viaCorrectionM(activity: Activity): Double =
        if (activity == Activity.HIKE) VIA_CORRECTION_HIKE_M else VIA_CORRECTION_M
    private const val VIA_CORRECTION_M = 400.0
    private const val VIA_CORRECTION_HIKE_M = 50.0

    /**
     * Profile per activity. Bike (BIKE_TOURING) and E-bike = touring.brf, OnPath's copy of trekking.brf for a normal bike
     * (owner: paved bike ways and quiet ways, traffic and rough gravel avoided). E-bike changes only power, speed and
     * mass (keyValues).
     */
    /** Public: BRouterEngine (other module later) picks the .brf file with it. */
    fun profileFile(activity: Activity): String = when (activity) {
        Activity.BIKE_TOURING, Activity.EBIKE -> "touring.brf"
        Activity.BIKE_TREKKING -> "trekking.brf"
        Activity.MTB, Activity.EMTB -> "mtb.brf"
        Activity.HIKE -> "hiking-mountain.brf"
    }

    /** Profile parameter overrides; BRouter injects these as numeric `assign`s that win over the .brf. */
    fun keyValues(activity: Activity, sacLimit: Int, trails: Int): MutableMap<String, String> {
        val kv = HashMap<String, String>()
        // BRouter's turn instructions at real junctions → GeoPoint.turn (junction vibration + lock screen, owner).
        // A mode > 1 makes BRouter compute them (1 = "auto-choose" leaves the field 0 = none in RoutingContext); the mode
        // only changes output formats we do not use. 4 = comment style.
        kv["turnInstructionMode"] = "4"
        // remove out-and-back spikes at via points (BRouter reads these as global profile variables)
        kv["correctMisplacedViaPoints"] = "1"
        kv["correctMisplacedViaPointsDistance"] = viaCorrectionM(activity).toInt().toString()
        // keep all way tags in the track messages (surface, tracktype, sac_scale ... for the breakdown)
        kv["processUnusedTags"] = "1"
        // snap points within MAX_SNAP_M in one pass and fail fast (before any search) when a point
        // is further away, instead of BRouter widening the search up to 60 km
        kv["use_dynamic_range"] = "0"
        kv["waypointCatchingRange"] = MAX_SNAP_M.toInt().toString()
        when (activity) {
            Activity.EBIKE -> {
                kv["bikerPower"] = "180"; kv["maxSpeed"] = "25"; kv["totalMass"] = "110"
            }
            Activity.EMTB -> {
                kv["bikerPower"] = "180"; kv["maxSpeed"] = "25"; kv["totalMass"] = "115"
            }
            Activity.HIKE -> {
                // above the limit = forbidden (profile). Preferred = the limit but at most T3: a marked T2/T3 trail beats the
                // untagged path next to it ("unknown is not easy"), yet a T5 setting means "can do", not "seek T5".
                val sac = sacLimit.coerceIn(1, 5)
                kv["SAC_scale_limit"] = sac.toString()
                kv["SAC_scale_preferred"] = minOf(sac, 3).toString()
            }
            else -> Unit
        }
        // „Markierten Wegen folgen“ (Settings → Plan, owner 2026-11-27): how strongly marked trails are preferred
        kv.putAll(MarkedTrails.keyValues(activity, trails))
        return kv
    }

    const val MAX_SNAP_M = 1000.0
}
