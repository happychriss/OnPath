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
                       val trails: Int? = null,
                       /**
                        * The planner's day numbers (tag 10) and overview line (item field 12) of a multi-day trip – only both
                        * together, both bound to the item's plan code ([derivedKey]); null = none: the phone routes the trip as
                        * before (night decision 2026-12-04, route-not-ready).
                        */
                       val dayFacts: List<com.onpath.app.routing.DayFacts?>? = null,
                       val overview: com.onpath.app.sync.PlanOverview.Line? = null,
                       val derivedKey: PlanCode.ContentKey? = null) {
    /** The route's stops as saved (GpxWaypoint with the names, like AppViewModel.savedStops). */
    val stops: List<GpxWaypoint> get() = points.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, names[i]) }

    /** The planner worked the trip out: its day numbers and overview line came together, for this plan. */
    private val browser: Boolean get() = days != null && dayFacts != null && overview != null && derivedKey != null

    /** The days as the phone stores them ([Tour.days]); null for a normal plan. With [browser]: the planner's numbers, their key, the overview mark. */
    val multiDay: com.onpath.app.data.MultiDay? get() = days?.let {
        // without the planner's numbers a trip is stored as its points and routed on the phone: until then it has no numbers
        // (two states only – numbers or being routed, captain 2026-12-05)
        com.onpath.app.data.MultiDay(it, limits, nights, description, openEnds, dayFacts.takeIf { browser }, derivedKey?.parts?.takeIf { browser }, browser,
            routePending = !browser)
    }

    /** The line the store keeps: the planner's overview line (its segments – a gap = no route there) or the points (routed later). */
    val line: List<List<GeoPoint>> get() = overview?.segments?.takeIf { browser } ?: listOf(points)

    /**
     * Distance, ascent, descent and time stored with [line]: the planner's day numbers summed when every day has them; 0 for a
     * trip whose total is not known (a day without numbers, or waiting to be routed – shown as none, never a straight line's);
     * a normal plan its points' length until it is routed (as before).
     */
    val numbers: DoubleArray get() = factsTotal ?: if (multiDay != null) DoubleArray(4)
        else doubleArrayOf(com.onpath.app.data.Geo.length(points), 0.0, 0.0, 0.0)

    /** The planner's sums ([numbers] uses them first). */
    val factsTotal: DoubleArray? get() = dayFacts?.takeIf { browser && it.isNotEmpty() && it.all { f -> f != null } }?.filterNotNull()?.let { fs ->
        doubleArrayOf(fs.sumOf { it.distanceM.toDouble() }, fs.sumOf { it.ascentM.toDouble() }, fs.sumOf { it.descentM.toDouble() }, fs.sumOf { it.timeS.toDouble() })
    }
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
        val code = item.plan ?: return null
        val p = PlanCode.decode(code)?.takeIf { it.points.size >= 2 } ?: return null
        // the planner's day numbers + overview line (decode and read drop them when they belong to another plan): both or none
        val line = if (p.days != null && p.dayFacts != null) com.onpath.app.sync.PlanOverview.read(code, item.overview) else null
        val both = line != null && p.dayFacts != null
        if (p.days != null && !both && (p.dayFacts != null || item.overview != null))
            com.onpath.app.debug.Problems.trace("sync", "Trip from the browser with only ${if (p.dayFacts != null) "day numbers" else "an overview line"} – routed on the phone as before")
        return PlanContent(p.points, p.activity, p.sac, p.pinned, p.names, p.days, p.limits, p.nights, p.description, p.anchors, p.openEnds, p.trails,
            p.dayFacts.takeIf { both }, line.takeIf { both }, PlanCode.contentKey(code).takeIf { both })
    }

    /**
     * The planner's day numbers of trip [t] (tag 10 as the sync stored them, [com.onpath.app.data.MultiDay.facts]) while they still
     * belong to it: its plan code now ([planOf]) has the key they came with. Null = none, or the trip changed since (rule 2: then
     * no numbers, never the old ones). The phone never makes its own (night decision 2026-12-04).
     */
    fun browserFacts(t: Tour): List<com.onpath.app.routing.DayFacts?>? {
        val d = t.days ?: return null
        val facts = d.facts ?: return null
        val key = d.derivedKey ?: return null
        if (planOf(t)?.let(PlanCode::contentKey)?.parts != key) return null
        return facts.takeIf { it.size == d.days }
    }

    /**
     * Trip [t] came from the browser worked out (night decision 2026-12-04): its stored line is the planner's overview line and
     * its day numbers still belong to it – the phone never routes it whole, only the day that is opened.
     */
    fun browserTrip(t: Tour): Boolean = t.days?.overviewLine == true && browserFacts(t) != null

    /**
     * [c] (the same plan as [t], [samePlan]) brings the planner's day numbers and overview line that [t] does not keep yet –
     * the browser worked out a trip the phone already has (a sync item with new derived parts only). An item without them
     * changes nothing: what [t] keeps still belongs to it or drops by itself ([browserFacts]).
     */
    fun newDerived(t: Tour, c: PlanContent): Boolean {
        val d = c.multiDay?.takeIf { it.overviewLine } ?: return false
        val mine = t.days ?: return true
        return !mine.overviewLine || mine.derivedKey != d.derivedKey || mine.facts != d.facts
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
