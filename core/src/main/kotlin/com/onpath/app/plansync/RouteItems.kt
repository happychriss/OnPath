package com.onpath.app.plansync

import com.onpath.app.data.Tour
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncMerge
import com.onpath.app.sync.SyncTrack
import com.onpath.app.sync.TrackCode
import com.onpath.app.sync.TrackMark
import com.onpath.app.sync.TrackPt

/**
 * What a synced plan puts into a planned route: its points (with names) and pins, activity and T level – and, for a
 * multi-day tour (owner 2026-11-17), N, the limits per day, the night marks and the description (the phone store keeps
 * them from stage 4 on, docs/design/multi-day-tours.md §8).
 */
data class PlanContent(val points: List<GeoPoint>, val activity: Activity, val sac: Int, val pinned: Set<Int>,
                       val names: Map<Int, String>, val days: Int? = null, val limits: DayLimits = DayLimits.NONE,
                       val nights: Map<Int, NightMark> = emptyMap(), val description: String? = null,
                       /** The hidden via points by index (tag 7 of the plan code, docs/design/detour-stitch.md §3). */
                       val anchors: Map<Int, com.onpath.app.routing.Anchors> = emptyMap(),
                       /** The planner's open day ends (tag 9), kept and passed on as they are. */
                       val openEnds: List<com.onpath.app.routing.OpenEnd>? = null,
                       /** The plan's marked-trails level (tag 8); null = not known. */
                       val trails: Int? = null) {
    /** The route's stops as saved (GpxWaypoint with the names, like AppViewModel.savedStops). */
    val stops: List<GpxWaypoint> get() = points.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, names[i]) }

    /** The days as the phone stores them ([Tour.days]); null for a normal plan. */
    val multiDay: com.onpath.app.data.MultiDay? get() = days?.let { com.onpath.app.data.MultiDay(it, limits, nights, description, openEnds) }
}

/** What a synced track puts into an imported tour. */
data class TrackContent(val segments: List<List<TrackPoint>>, val waypoints: List<GpxWaypoint>, val activity: Activity, val sac: Int)

/**
 * Saved routes and imported tracks ⇄ sync items (docs/design/web-sync.md §11.3, owner 2026-10-29): a planned route is
 * a plan item (its plan code: points, activity, T level, pins, point names – the same text as a plan link), an imported
 * GPX track a track item ([TrackCode]). The title is the route's name. Recorded tours are not synced.
 */
object RouteItems {
    /** Planned routes and imported tracks are synced; recordings are not. */
    fun synced(t: Tour): Boolean = t.state == "done" && (t.kind == com.onpath.app.data.TourKind.PLANNED || t.kind == com.onpath.app.data.TourKind.IMPORTED)

    fun kindOf(t: Tour): Int = if (t.kind == com.onpath.app.data.TourKind.PLANNED) SyncItem.PLAN else SyncItem.TRACK

    fun activityOf(t: Tour): Activity = t.activity?.let { a -> Activity.entries.firstOrNull { it.name == a } } ?: Activity.HIKE

    /** The plan code of a planned route (the title is the item's, not inside the code); null below two points. */
    fun planOf(t: Tour): String? {
        if (t.waypoints.size < 2) return null
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        val plan = SharedPlan(pts, activityOf(t), t.sac.coerceIn(1, 5), t.pinned.filter { it in pts.indices }.toSet(),
            t.waypoints.mapIndexedNotNull { i, w -> w.name?.let { i to it } }.toMap(), title = null,
            // an unknown activity is a hike here: anchors that lie on another profile do not go into the code
            anchors = com.onpath.app.routing.AnchorSet.of(t.anchors.filterKeys { it in pts.indices },
                t.activity?.let { a -> Activity.entries.firstOrNull { it.name == a } }, t.sac).forProfile(activityOf(t), t.sac.coerceIn(1, 5)), trails = t.trails)
        // a multi-day tour travels with its days (stage 4): N, limits, night marks, description
        return PlanCode.encode(t.days?.into(plan) ?: plan)
    }

    /**
     * The phone's route store keeps a multi-day tour's days (N, limits, night marks, description) – true since stage 4 of
     * docs/design/multi-day-tours.md ([Tour.days]): a saved route and its item compare with them, so a night set in the
     * browser comes in and the phone's own change goes out with them. While it was false, they compared without the days
     * ([samePlan]) – else every sync pass would have sent the route back without its days and wiped the browser's.
     */
    const val PHONE_KEEPS_DAYS = true

    /**
     * Same plan (points, activity, T level, pins, names and – with [days] – a multi-day tour's days) – a title inside a
     * code made elsewhere does not count. Two items compare with their days; a saved route on the phone with an item
     * with [PHONE_KEEPS_DAYS].
     */
    fun samePlan(a: String?, b: String?, days: Boolean = true): Boolean = normal(a, days) == normal(b, days)

    // the day numbers (tag 10) are derived, never content: a browser item with them and the phone's own code without them
    // are the same plan (else every pass would send the route back – night decision 2026-12-04)
    private fun normal(code: String?, days: Boolean): String? = code?.let(PlanCode::decode)?.copy(title = null, dayFacts = null)
        ?.let { if (days) it else it.copy(days = null, limits = DayLimits.NONE, nights = emptyMap(), description = null, openEnds = null) }
        ?.let(PlanCode::encode)

    fun planContent(item: SyncItem): PlanContent? {
        val p = item.plan?.let(PlanCode::decode)?.takeIf { it.points.size >= 2 } ?: return null
        return PlanContent(p.points, p.activity, p.sac, p.pinned, p.names, p.days, p.limits, p.nights, p.description, p.anchors, p.openEnds, p.trails)
    }

    /** The track item text of an imported tour (thinned to fit when long); null without points. */
    fun trackOf(t: Tour, segments: List<List<TrackPoint>>): String? = TrackCode.fit(SyncTrack(
        segments.map { s -> s.map { TrackPt(it.lat, it.lon, it.ele) } }, activityOf(t), t.sac.coerceIn(1, 5),
        t.waypoints.map { TrackMark(it.lat, it.lon, it.name) }))

    /** Activity and T level of a track item equal the tour's (a cheap check – the points are compared only on change). */
    fun sameTrackHeader(t: Tour, item: SyncItem): Boolean = TrackCode.header(item.track) == (activityOf(t) to t.sac.coerceIn(1, 5))

    fun trackContent(item: SyncItem): TrackContent? {
        val tr = TrackCode.of(item.track)?.takeIf { s -> s.segments.any { it.isNotEmpty() } } ?: return null
        return TrackContent(tr.segments.filter { it.isNotEmpty() }.map { s -> s.map { TrackPoint(it.lat, it.lon, it.ele) } },
            tr.marks.map { GpxWaypoint(it.lat, it.lon, it.name) }, tr.activity, tr.sac)
    }

    /**
     * The name as the item keeps it (compare with [SyncItem.title]); a copy shown with the local [copyLabel]
     * (" (Kopie)") keeps the stored marker [SyncMerge.COPY].
     */
    fun title(t: Tour, copyLabel: String = SyncMerge.COPY): String? = SyncFormat.cleanTitle(SyncMerge.storedTitle(t.name, copyLabel))
}
