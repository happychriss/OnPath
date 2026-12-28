package com.onpath.app.data

import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.rides.RideRecord
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.routes_kind_imported
import com.onpath.strings.routes_kind_planned
import com.onpath.strings.routes_kind_recorded
import org.jetbrains.compose.resources.StringResource

enum class TourKind(private val labelRes: StringResource) {
    PLANNED(Res.string.routes_kind_planned), RECORDED(Res.string.routes_kind_recorded), IMPORTED(Res.string.routes_kind_imported);

    /** "Planned route" / "Geplante Route" (strings_routes.xml); the stored form is the enum name. */
    val label: String get() = Txt.s(labelRes)
}

data class Tour(
    val id: Long,
    val kind: TourKind,
    val name: String,
    val createdMs: Long,
    val activity: String?,
    val sac: Int,
    val distanceM: Double,
    val ascentM: Double,
    val descentM: Double,
    val durationS: Double,
    /** "done" or, for a recording in progress, "active". */
    val state: String,
    /** Planned: via points; imported: GPX waypoints. */
    val waypoints: List<GpxWaypoint>,
    /** Stable id across reinstalls and phones (backup file record, restore dedupe). */
    val uuid: String = "",
    /** Planned: indices of [waypoints] pinned on a POI. */
    val pinned: Set<Int> = emptySet(),
    /** In the recycle bin since (ms); null = in My routes. */
    val deletedMs: Long? = null,
    /** Recorded: bus / car / lift rides found and what the user chose (rides/); null = none, read as recorded. */
    val rides: RideRecord? = null,
    /** Planned: kept automatically under "Zuletzt" when it left the map (owner), not saved by the user. */
    val draft: Boolean = false,
    /** Recorded: a copy of the plan it followed is stored ([TourPlan], `tour_plan`) – Gemacht offers Planen / Los geht's. */
    val hasPlan: Boolean = false,
    /**
     * Planned: the difficulty badge's level when it was saved (`RouteSummary.Difficulty` name: EASY / MODERATE /
     * DIFFICULT – distance + ascent raised by the trail technique, which needs the way details only the plan has); null =
     * not known (saved before schema 7, imported, recorded, restored from a backup). A hike's T level is [sac]. Kept for
     * sorting by difficulty later (owner: "erst ohne, später dazu").
     */
    val difficulty: String? = null,
    /**
     * Planned / imported / recorded: starred in My routes (owner, favourites variant C – the ☆ Favoriten filter
     * pill shows only these). Kept in the GPX backup's record (key "favourite") and, for plans and imported tracks, synced
     * with the browser (item field 9). Every existing tour reads false.
     */
    val favourite: Boolean = false,
    /**
     * Recorded: the plan it followed is a round trip (its points end at its start) – set when My routes reads the list
     * (ui/routes/RoundTrip); null = not known there (no plan: the row guesses from the line). Not stored.
     */
    val roundTrip: Boolean? = null,
    /**
     * Recorded: the average speed while moving (km/h) – the overview's „Ø Tempo“ (TourReview.averageFromTimes), set when
     * My routes reads the list from `tour-times.json`; null = not known there (the row shows its time instead). Not stored.
     */
    val avgKmh: Double? = null,
    /**
     * Planned: a multi-day tour's days (N, limits, night marks, description – docs/design/multi-day-tours.md stage 4);
     * null = a normal route (every tour saved before schema 9). Stored in `tours.days` (JSON), backed up, synced.
     */
    val days: MultiDay? = null,
    /**
     * Planned multi-day tour: map areas of its corridor are missing ("Karten fehlen" in My routes) – set when My routes
     * reads the list; null = not known / not a multi-day tour. Not stored.
     */
    val mapsMissing: Boolean? = null,
    /**
     * Planned: the hidden via points by index of [waypoints] (docs/design/detour-stitch.md); empty = none. As JSON:
     * [AnchorsJson]. Backed up and synced (tag 7 of the plan code).
     */
    val anchors: Map<Int, Anchors> = emptyMap(),
    /**
     * Planned: „Markierten Wegen folgen“ it is routed with ([com.onpath.app.routing.MarkedTrails], owner: part of the
     * plan like activity and T level); null = not known (saved before schema 12): the device's. Stored, backed up, synced.
     */
    val trails: Int? = null,
    /**
     * Planned, an Entwurf ([draft]): the saved route it was made from (a saved route changed and left the map, owner –
     * „Los geht's“ on it then makes no second route); null = none (a plan never saved, every row before schema 14). Local only:
     * never synced, never backed up.
     */
    val draftOf: Long? = null,
    /**
     * Recorded: the multi-day route (its stable [uuid]) and day (1-based, [planDay]) this tour rode – set when the day was
     * loaded from the day sheet / "Tag n fahren" and then recorded (owner). Read from the plan copy beside the
     * row ([TourPlan.day], `tour_plan.day`, schema 11); null = no day of a multi-day route (every tour before schema 11).
     * A day is done (✓) while a recorded tour not in the bin references it and reached the day's goal ([planReached]);
     * one that stopped before stays tied to the day as „angefangen“ (`DayPick.ridden` / `DayPick.started` in :state, MD-5).
     * The day stays remembered while the plan's start and goal stay (points between may change – `MultiDaySlice.followedDay`,
     * owner). A copy of the route ("Speichern als Kopie", a re-import, a day saved as its own tour) gets a new
     * [uuid] and so carries none of the ridden days – on purpose.
     */
    val planUuid: String? = null,
    val planDay: Int? = null,
    /**
     * Recorded with [planUuid]: the multi-day route's name for Gemacht's "Tag 3 von …" – set when My routes reads the list
     * (the route's own name while it is in My routes, else the plan copy's); null = not known there. Not stored.
     */
    val planName: String? = null,
    /** Recorded with [planUuid]: the multi-day route is in My routes (its day sheet can open). Not stored. */
    val planOpens: Boolean = false,
    /**
     * Recorded with [planDay]: the start and end of the day as it was ridden – the first and last point of its plan copy
     * ([TourPlan.waypoints]); set when My routes reads the list, null = not known. The ✓ counts only while the route's day
     * still starts and ends there (owner, `DayPick.matches` in :state). Not stored.
     */
    val planEnds: Pair<GeoPoint, GeoPoint>? = null,
    /**
     * Recorded with [planDay]: the recording reached the day's goal (the end of [planEnds]) – it came within 200 m of it after
     * leaving it (MD-5, owner: a day is done only when navigated to its goal); false = stopped before („angefangen“);
     * null = not known. Set when My routes reads the list (`DayPick.reached` over the recorded track). Not stored.
     */
    val planReached: Boolean? = null,
    /**
     * Planned: its stored line is only its own points ([isOwnPoints]: straight legs between the waypoints – saved on the phone
     * without routing data), though a distance is stored: straight lines never silently count as a route.
     * Set when the row is read (TourDb); false = a routed line or not known. Not stored.
     */
    val lineOfPoints: Boolean = false,
    /**
     * Planned: the length of its stored line ([com.onpath.app.data.Geo.length]), what the opened plan, its profile and its days say. A row
     * saved before 2026-12-28 stores the router's own metres in [distanceM], a little more. Set when My routes reads the list; null = not
     * read yet, or the line is none of this phone's ([lengthFromLine]). Not stored, and never a key: [distanceM] stays what the row says.
     */
    val lineM: Double? = null,
) {
    /** The length the lists show and sort by. */
    val shownDistanceM: Double get() = lineM ?: distanceM

    /** Its stored line is a route worked out by this phone: its length counts – not the planner's thinned overview line, nor its points alone. */
    val lengthFromLine: Boolean get() = kind == TourKind.PLANNED && !numbersUnknown && days?.overviewLine != true

    /**
     * Planned: its km / ascent / descent / time are not known – the stored 0 of [distanceM]..[durationS] means „unknown“,
     * never „0 km“ (captain, two states: numbers or being routed). True while a trip waits to be routed
     * ([MultiDay.routePending]), a browser trip lacks a day's numbers ([MultiDay.facts] with a null) or a plan synced
     * from the browser is not routed yet (stored 0 m), or its line is only its points ([lineOfPoints]). Derived, not stored. Every reader that shows,
     * sorts or computes with the numbers asks this first (the list: docs in the day-numbers report, RouteNumbersTest).
     */
    val numbersUnknown: Boolean get() = kind == TourKind.PLANNED && (distanceM <= 0.0 || lineOfPoints && days?.overviewLine != true ||
        days?.let { d -> d.routePending || d.overviewLine && d.facts.orEmpty().let { f -> f.isEmpty() || null in f } } == true)

    /**
     * Planned: its stored line is its points, not routed yet – a plan synced from the browser before the phone routed it
     * (stored 0 m), a trip waiting to be routed ([MultiDay.routePending]), a plan saved as straight legs between its points
     * ([lineOfPoints]); not a browser trip with the planner's overview line. Its preview line is drawn dotted, without numbers (implies [numbersUnknown]).
     */
    val lineUnrouted: Boolean get() = kind == TourKind.PLANNED &&
        (days?.routePending == true || days?.overviewLine != true && (distanceM <= 0.0 || lineOfPoints))

    companion object {
        /** How close (degrees, ~0.5 m) a line point lies to a waypoint to be that waypoint – a routed line is snapped onto ways. */
        private const val SAME_DEG = 5e-6

        /**
         * [line] is nothing but [waypoints]: at least two points and every one of them a waypoint – straight legs, never
         * routed. A routed line has the router's nodes between the points, and its ends snapped onto the way. Pure.
         */
        fun isOwnPoints(line: List<List<GeoPoint>>, waypoints: List<GeoPoint>): Boolean {
            val all = line.flatten()
            if (all.size < 2 || waypoints.size < 2) return false
            return all.all { p -> waypoints.any { w -> kotlin.math.abs(w.lat - p.lat) <= SAME_DEG && kotlin.math.abs(w.lon - p.lon) <= SAME_DEG } }
        }
    }
}
