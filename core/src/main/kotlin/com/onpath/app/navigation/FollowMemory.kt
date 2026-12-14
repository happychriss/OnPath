package com.onpath.app.navigation

import com.onpath.app.data.TourPlan
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the running tour follows, remembered beside its pace in the trip file (`trip-pace.json`, synced to disk) – so that a
 * navigation file the phone lost when it went off ([com.onpath.app.data.SyncLater]) is never lost in silence (captain 2026-12-14):
 * is the followed plan or track saved, the guidance is built from it again ([take]); else the recording goes on and
 * Navigate says so ([lost] → `RecState.routeLost`).
 *
 * "Lost" needs the phone to have been off since ([boot] changed): after a crash or a kill the files are as they were
 * written, and no file then means the guidance was ended. A trip file without [BOOT] is from an older version – which
 * waited for every write: nothing to repair.
 */
class FollowMemory(private val boot: Int?) {

    /** What was followed. [kind] null = nothing. The stop sets hold the plan's point indices (0 = the plan's start). */
    private data class Note(val kind: NavKind?, val name: String = "", val points: Int = 0, val token: Long = 0L,
                            val reached: Boolean = false, val lead: Boolean = false, val visited: Set<Int> = emptySet(),
                            val skipped: Set<Int> = emptySet(), val passedBy: Set<Int> = emptySet())

    private var now: Note? = null
    private var before: Note? = null
    /** A trip file was read and the files were not looked at since. */
    private var resumed = false
    private var offSince = false

    /** The tour followed a route that is gone with its file: recorded on without guidance. Gone with the next route / "no route". */
    var lost = false
        private set

    /** The navigator holds [s] now (null = nothing followed). True = the trip file should be written again. */
    fun follows(s: NavSession?): Boolean {
        val n = if (s == null) Note(null) else {
            val o = s.firstNumber - 1 // a tour on "the points ahead": its stop 0 is the plan's point [firstNumber]
            fun Set<Int>.inPlan() = mapTo(sortedSetOf()) { it + o }
            Note(s.kind, s.name, s.original.size, s.token, s.reached, s.lead, (0 until o).toSet() + s.visited.inPlan(),
                s.skipped.inPlan(), s.passedBy.inPlan())
        }
        return (n != now).also { now = n }
    }

    fun write(trip: JSONObject) {
        trip.put(BOOT, boot ?: UNKNOWN)
        now?.let { n ->
            trip.put(FOLLOWS, JSONObject().putOpt("kind", n.kind?.name).put("name", n.name).put("points", n.points).put("token", n.token)
                .put("reached", n.reached).put("lead", n.lead).put("visited", JSONArray(n.visited.sorted()))
                .put("skipped", JSONArray(n.skipped.sorted())).put("passedBy", JSONArray(n.passedBy.sorted())))
        }
    }

    /** The tour goes on after a restart: what its trip file says. */
    fun read(trip: JSONObject) {
        fun JSONObject.ints(k: String) = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty()
        val was = trip.optInt(BOOT, NONE)
        offSince = was != NONE && (was == UNKNOWN || boot == null || was != boot)
        before = trip.optJSONObject(FOLLOWS)?.let { o ->
            Note(if (o.has("kind")) com.onpath.app.debug.enumOr(o.optString("kind"), NavKind.TRACK, "navigation") else null,
                o.optString("name"), o.optInt("points"), o.optLong("token"), o.optBoolean("reached"), o.optBoolean("lead"),
                o.ints("visited"), o.ints("skipped"), o.ints("passedBy"))
        }
        resumed = true
    }

    /**
     * What is navigated now: the two files – or, when the phone lost them, the saved [plan] / [track] (name, points) written
     * there again. A line without a session (older app, or the session could not be started) is followed as [plainTrack].
     */
    fun take(store: FollowStore, plan: () -> TourPlan?, track: (String, Int) -> List<GeoPoint>?,
             plainTrack: (String, List<GeoPoint>) -> NavSession): FollowStore.Followed {
        val onDisk = store.load()
        val look = resumed && offSince
        resumed = false; lost = false
        val line = onDisk.follow?.takeIf { it.second.size >= 2 }
        if (look && (line == null || onDisk.session == null) && before?.let { it.kind == null } != true) {
            val again = onDisk.session ?: rebuild(plan, track, plainTrack)
            if (again != null) {
                store.appFollows(again, again.name, again.active)
                Problems.warn("navigation", "The navigation file was lost when the phone went off: guidance again from the " +
                    (if (onDisk.session != null) "session file" else if (again.kind == NavKind.PLAN) "saved plan" else "saved track"))
                return FollowStore.Followed(again.name to again.active, again)
            }
            lost = line == null && before != null
            if (lost) Problems.warn("navigation", "The navigation file was lost when the phone went off and its route is not saved: recording on without it")
        }
        if (line == null) return FollowStore.Followed(onDisk.follow, null)
        val s = onDisk.session?.takeIf { it.active.size == line.second.size }
            // the file's token: this session replaces it (never "an older session" for mayOverwrite)
            ?: plainTrack(line.first, line.second).copy(token = onDisk.session?.token ?: 0L)
        return FollowStore.Followed(line, s)
    }

    private fun rebuild(plan: () -> TourPlan?, track: (String, Int) -> List<GeoPoint>?,
                        plainTrack: (String, List<GeoPoint>) -> NavSession): NavSession? = try {
        val was = before
        if (was?.kind == NavKind.TRACK) track(was.name, was.points)?.takeIf { it.size >= 2 }?.let {
            plainTrack(was.name, it).copy(token = was.token, version = 1, reached = was.reached)
        } else plan()?.let { of(it, was) }
    } catch (e: Exception) {
        Problems.warn("navigation", "The followed route could not be built from the saved tour", e)
        null
    }

    private fun of(p: TourPlan, was: Note?): NavSession? {
        // no line yet when it was copied (the bare points): straight lines are no route to follow
        if (p.line.size < 2 || p.distanceM <= 0.0) return null
        val s = NavSession.start(NavKind.PLAN, p.name ?: was?.name.orEmpty(),
            com.onpath.app.debug.enumOr(p.activity, Activity.HIKE, "navigation"), p.sac, p.line.map { GeoPoint(it.lat, it.lon, it.ele) },
            p.waypoints.map { GeoPoint(it.lat, it.lon) }, p.waypoints.map { it.name }, p.pinned, p.trails)
        fun Set<Int>.known() = filter { it in s.stops.indices }.toSet()
        return s.copy(token = was?.token ?: 0L, version = 1, reached = was?.reached == true, lead = was?.lead == true,
            visited = was?.visited.orEmpty().known(), skipped = was?.skipped.orEmpty().known(), passedBy = was?.passedBy.orEmpty().known())
    }

    private companion object {
        const val BOOT = "boot"
        const val FOLLOWS = "follows"
        const val UNKNOWN = -1
        const val NONE = -2
    }
}
