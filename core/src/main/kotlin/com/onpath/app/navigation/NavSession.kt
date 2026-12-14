package com.onpath.app.navigation

import com.onpath.app.data.AtomicFiles
import com.onpath.app.data.SyncLater
import com.onpath.app.routing.Activity
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.WayAttrs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import com.onpath.app.routing.JunctionCue
import com.onpath.app.routing.JunctionShape
import com.onpath.app.data.Geo

/** What is navigated: a plan (stops known) or a followed track (no stops). */
enum class NavKind { PLAN, TRACK }

/**
 * One navigation session (docs/plan-auto-reroute.md §7): the **original** line as planned (never changed by re-routing),
 * its stops, and – after the user took a new route – the **current** line (way back + rest of the original).
 * Persisted as `nav-session.json` (atomic tmp + rename) so a restart of the service keeps both (R-07).
 */
data class NavSession(
    val kind: NavKind,
    val name: String,
    val activity: Activity,
    val sac: Int,
    val original: List<GeoPoint>,
    val stops: List<NavStop> = emptyList(),
    /** Line navigated now; null = the original. */
    val current: List<GeoPoint>? = null,
    /** On [current]: where the untouched rest of the original starts. */
    val spliceAtM: Double = 0.0,
    /** On [original]: where that rest starts. */
    val resumeAlongM: Double = 0.0,
    /** On [original]: progress when the user left it (re-routing targets lie ahead of it). */
    val leftAtM: Double = 0.0,
    /** Stops the user came within [visitedM] of during the tour (from a good fix). */
    val visited: Set<Int> = emptySet(),
    /** Bumped whenever the navigated line changes (UI re-reads it). */
    val version: Int = 0,
    /**
     * The user has been on the navigated line during this tour (owner 2026-10-31). Until then a position away from it
     * is "the route starts 31 km away", never "off route"; saved so a restart mid-tour does not forget it.
     */
    val reached: Boolean = false,
    /**
     * "Guide me" was chosen for this route while it was never reached (Bug 02, owner 2026-10-31): a plan edited before
     * the route is reached is led to again at once (here → the start → all points), never dropped for the bare plan.
     */
    val lead: Boolean = false,
    /**
     * Who wrote this session: a new value each time the app chooses what is followed; re-routes keep it. A re-route of
     * an older session never overwrites the app's newer file ([mayOverwrite], fix-tour-edit-line.md cause 4).
     */
    val token: Long = 0,
    /**
     * The plan's number of [stops]'s first stop (1 = the plan's start). A tour that follows only the points ahead after a
     * plan edit ("follow position → 3 points ahead") has the plan's point 7 as its first stop: box and voice say "Stopp 7",
     * as the map numbers it (owner 2026-11-01, Rosellen replay: "warum Stopp 2?").
     */
    val firstNumber: Int = 1,
    /**
     * Stops left out on purpose ("Neue Route ohne Stopp 7"): in [visited] too (never routed to again), but never
     * "reached" – the voice says nothing for them (owner 2026-11-01: "Stopp 2 erreicht, den wir gar nicht erreicht haben").
     */
    val skipped: Set<Int> = emptySet(),
    /**
     * Stops the planned line cannot reach ([StopsBesideRoute]) where the rider got to the line's nearest place: not "reached"
     * (no voice, not passed on the map), but they no longer hold the arrival back ([openStops]) or a later stop.
     */
    val passedBy: Set<Int> = emptySet(),
    /** The followed plan's marked-trails level ([com.onpath.app.routing.MarkedTrails]): re-routes use it; null = the device's. */
    val trails: Int? = null,
) {
    /** The number the map shows for stop [i] of [stops]. */
    fun numberOf(i: Int): Int = i + firstNumber
    val active: List<GeoPoint> get() = current ?: original
    val rerouted: Boolean get() = current != null

    /** Route points between start and goal that still hold the arrival back ([com.onpath.app.routing.ArrivalGate]). */
    val openStops: Int get() = (1 until stops.size - 1).count { it !in visited && it !in passedBy }

    /**
     * Stop [i] may count as reached now (owner 2026-11-03): before the route is reached only point 1 (a lead passing a
     * later point – or a round trip's closing point at the start – reaches nothing); after it, a later stop only when
     * every stop before it is reached / left out / passed by, or the progress along the planned line ([progressM]) got
     * there (a stop passed 40–50 m beside the way stays behind, not ahead). A round trip's way back to point 1 is never
     * reached at the start.
     */
    fun inOrder(i: Int, visited: Set<Int>, progressM: Double): Boolean {
        if (i == 0) return true
        if (!reached) return false
        if ((0 until i).all { it in visited || it in skipped || it in passedBy }) return true
        return !rerouted && progressM >= stops[i].alongM - visitedM(activity)
    }

    companion object {
        /** A stop counts as reached this close (owner 2026-11-01: was 40 m; phone GPS outside is good to 3–10 m) … */
        const val VISITED_HIKE_M = VisitRadius.HIKE_M
        const val VISITED_BIKE_M = VisitRadius.BIKE_M
        /** … and only from a fix at least this good (indoor jumps of 50–190 m with "20 m" accuracy stay out). */
        const val VISITED_MAX_ACCURACY_M = 20.0
        /** … and said at the closest approach: within this, or inside the radius and this much farther again. */
        const val VISITED_NOW_M = 10.0
        const val VISITED_AWAY_M = 3.0
        fun visitedM(a: Activity): Double = VisitRadius.of(a)
        const val FILE = "nav-session.json"

        /**
         * The service may write its (re-routed) session over the file only when the file still holds the same
         * session ([onDisk] = the file's token, see [NavSessionStore.tokenOnDisk]): a re-route that finished just after
         * the app chose a new line (plan edited during the tour) must not bring the old line back. No file and a token
         * the app gave ([mine] != 0): the app ended the guidance meanwhile (`clearFollow` deletes the file, its
         * FOLLOW_CHANGED comes a moment later) – the result is dropped as well, else "Guide me" wrote the removed route
         * back (NavSessionStoreTest). Only the service's own session without a file (token 0) writes freely.
         */
        fun mayOverwrite(onDisk: Long?, mine: Long): Boolean = onDisk == mine || (onDisk == null && mine == 0L)

        /** A new session for [line]; plan stops are placed along it in order. */
        fun start(kind: NavKind, name: String, activity: Activity, sac: Int, line: List<GeoPoint>,
                  stops: List<GeoPoint> = emptyList(), names: List<String?> = emptyList(), pinned: Set<Int> = emptySet(), trails: Int? = null): NavSession {
            val nl = NavLine(line)
            val alongs = if (stops.isEmpty() || !nl.isUsable) emptyList() else nl.alongsInOrder(stops)
            val ns = alongs.mapIndexed { i, a -> NavStop(stops[i], a, names.getOrNull(i), i in pinned) }
            return NavSession(kind, name, activity, sac, line, ns, trails = trails)
        }

        /**
         * A fresh session for a plan edited mid-tour ([fresh]), after [old]: once on the route, off the edited line is off
         * route as before ([reached] carries over); never reached but "Guide me" chosen → [lead] carries over and the
         * service leads to the edited plan again ([needsLead]). A followed track starts afresh.
         */
        fun afterPlanEdit(old: NavSession?, fresh: NavSession): NavSession {
            if (old == null || old.kind != NavKind.PLAN || fresh.kind != NavKind.PLAN || fresh.rerouted) return fresh
            // a different plan (none of its points was in the old one – a route loaded on the way, owner 2026-11-03):
            // not an edit – it starts afresh at its point ① (the way there / the mid-route question), nothing carried
            if (old.stops.isNotEmpty() && fresh.stops.isNotEmpty() &&
                fresh.stops.none { f -> old.stops.any { o -> Geo.distance(o.point, f.point) < 1.0 } }) return fresh
            return when {
                old.reached -> if (fresh.reached) fresh else fresh.copy(reached = true)
                old.lead && !fresh.reached && !fresh.lead -> fresh.copy(lead = true)
                else -> fresh
            }
        }
    }

    /** "Guide me" holds for this plan but no way there is followed yet (plan edited before the route was reached). */
    val needsLead: Boolean get() = lead && !reached && !rerouted && kind == NavKind.PLAN
}

/**
 * JSON file for [NavSession]; never throws (a broken file = no session). Written and renamed at once, synced a moment later
 * ([later]): both writers are on the main thread, and one fsync took seconds while map files were written (S10 2026-12-04,
 * Pixel 7 2026-12-14). [later] null = never synced (a hand-over file, gone when it is taken).
 */
class NavSessionStore(private val file: File, private val later: SyncLater? = SyncLater.shared) {

    /** One lock per file for every store of it in the process (the guard of [saveIfMine]). */
    private val lock = lockOf(file)

    /** Whose session the file held after this process last wrote it, and how the file looked then; under [lock]. */
    private class Lock { var token: Long? = null; var length = -1L; var changed = -1L }

    private fun remember(token: Long?) { lock.token = token; lock.length = file.length(); lock.changed = file.lastModified() }

    fun save(s: NavSession?) = synchronized(lock) {
        try {
            lock.token = null
            if (s == null) file.delete() else {
                AtomicFiles.writeText(file, toJson(s).toString(), sync = false)
                remember(s.token)
                later?.later(file)
            }
        } catch (e: Exception) {
            Problems.error("navigation", "Navigation session file could not be saved; a restart may lose the route", e)
        }
        Unit
    }

    /** [block] as one step among every store of this file in the process ([FollowStore]: the session and the line together). */
    fun <T> locked(block: () -> T): T = synchronized(lock, block)

    /** Removes the file without a word (a hand-over file that was taken). */
    fun delete() { file.delete() }

    fun load(): NavSession? = try {
        if (!file.isFile) null else fromJson(JSONObject(file.readText()))
    } catch (e: Exception) {
        Problems.warn("navigation", "Navigation session file unreadable; no session restored", e)
        null
    }

    /**
     * The file's token for [NavSession.mayOverwrite]: null = no file (the app deleted it, or there never was one); a
     * file that is there but unreadable counts as [mine] – nobody's newer session, the writer's complete one replaces it.
     * Known without reading the whole line again while the file is as this process left it.
     */
    fun tokenOnDisk(mine: Long): Long? = synchronized(lock) {
        if (!file.isFile) null
        else lock.token?.takeIf { lock.length == file.length() && lock.changed == file.lastModified() }
            ?: load()?.token?.also { remember(it) } ?: mine
    }

    /**
     * The service's write of its (re-routed / changed) session: only while the file still holds that session
     * ([NavSession.mayOverwrite]). False = not written: the app follows something else.
     *
     * The look at the file and the write are one step among every store of this file in the process (the app's and the
     * service's). A guard, not a repair: today both writers run on the main thread, so nothing can come between the two
     * anyway; once the recording leaves the main thread, this keeps the app's new session from landing between them
     * and being written over by the old line (NavSessionStoreTest, two threads).
     */
    fun saveIfMine(s: NavSession): Boolean = synchronized(lock) {
        if (!NavSession.mayOverwrite(tokenOnDisk(s.token), s.token)) return false
        save(s)
        true
    }

    companion object {
        private val locks = ConcurrentHashMap<String, Lock>()
        private fun lockOf(file: File): Lock = locks.getOrPut(file.absoluteFile.normalize().path) { Lock() }

        fun toJson(s: NavSession): JSONObject = JSONObject()
            .put("v", 1)
            .put("kind", s.kind.name).put("name", s.name).put("activity", s.activity.name).put("sac", s.sac)
            .put("original", pts(s.original))
            .put("originalWays", ways(s.original) ?: JSONObject.NULL)
            .put("originalTurns", turns(s.original) ?: JSONObject.NULL)
            .put("originalShapes", shapes(s.original) ?: JSONObject.NULL)
            .put("stops", JSONArray().apply {
                s.stops.forEach { st ->
                    put(JSONObject().put("lat", st.point.lat).put("lon", st.point.lon).put("along", st.alongM)
                        .put("name", st.name ?: JSONObject.NULL).put("pinned", st.pinned))
                }
            })
            .put("current", s.current?.let { pts(it) } ?: JSONObject.NULL)
            .put("currentWays", s.current?.let { ways(it) } ?: JSONObject.NULL)
            .put("currentTurns", s.current?.let { turns(it) } ?: JSONObject.NULL)
            .put("currentShapes", s.current?.let { shapes(it) } ?: JSONObject.NULL)
            .put("spliceAt", s.spliceAtM).put("resumeAlong", s.resumeAlongM).put("leftAt", s.leftAtM)
            .put("visited", JSONArray().apply { s.visited.sorted().forEach { put(it) } })
            .put("version", s.version)
            .put("reached", s.reached)
            .put("lead", s.lead)
            .put("token", s.token)
            .put("firstNumber", s.firstNumber)
            .put("trails", s.trails ?: JSONObject.NULL)
            .put("skipped", JSONArray().apply { s.skipped.sorted().forEach { put(it) } })
            .put("passedBy", JSONArray().apply { s.passedBy.sorted().forEach { put(it) } })

        fun fromJson(o: JSONObject): NavSession? {
            val original = withShapes(withTurns(withWays(readPts(o.getJSONArray("original")), o.optJSONArray("originalWays")),
                o.optJSONArray("originalTurns")), o.optJSONArray("originalShapes"))
            if (original.size < 2) return null
            val stops = o.optJSONArray("stops")?.let { a ->
                (0 until a.length()).map { i ->
                    val s = a.getJSONObject(i)
                    NavStop(GeoPoint(s.getDouble("lat"), s.getDouble("lon")), s.getDouble("along"),
                        if (s.isNull("name")) null else s.optString("name"), s.optBoolean("pinned"))
                }
            }.orEmpty()
            val current = if (o.isNull("current")) null else o.optJSONArray("current")?.let {
                withShapes(withTurns(withWays(readPts(it), o.optJSONArray("currentWays")), o.optJSONArray("currentTurns")),
                    o.optJSONArray("currentShapes"))
            }?.takeIf { it.size >= 2 }
            val visited = o.optJSONArray("visited")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty()
            return NavSession(
                // missing / unknown enum names (older files) fall back to defaults – warned once (audit 2026-11-07)
                kind = com.onpath.app.debug.enumOr(o.optString("kind").ifEmpty { null }, NavKind.TRACK, "navigation"),
                name = o.optString("name", "Route"),
                activity = com.onpath.app.debug.enumOr(o.optString("activity").ifEmpty { null }, Activity.HIKE, "navigation"),
                sac = o.optInt("sac", 3),
                original = original, stops = stops, current = current,
                spliceAtM = o.optDouble("spliceAt", 0.0), resumeAlongM = o.optDouble("resumeAlong", 0.0),
                leftAtM = o.optDouble("leftAt", 0.0), visited = visited, version = o.optInt("version", 0),
                // a file without the key was written by an older app during a running tour: assume it was reached
                reached = o.optBoolean("reached", true),
                lead = o.optBoolean("lead", false),
                token = o.optLong("token", 0L),
                trails = com.onpath.app.routing.MarkedTrails.known(if (o.isNull("trails")) null else o.optInt("trails", -1)),
                firstNumber = o.optInt("firstNumber", 1).coerceAtLeast(1),
                skipped = o.optJSONArray("skipped")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty(),
                passedBy = o.optJSONArray("passedBy")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty(),
            )
        }

        private fun pts(l: List<GeoPoint>) = JSONArray().apply {
            l.forEach { put(it.lat); put(it.lon); put(it.ele ?: JSONObject.NULL) }
        }

        /** Way attributes of a line (time model, [GeoPoint.way]) as runs [startIndex, code, ...]; null = none known. */
        private fun ways(l: List<GeoPoint>): JSONArray? {
            if (l.none { it.way != null }) return null
            val a = JSONArray()
            var last: String? = "\u0000"
            l.forEachIndexed { i, p ->
                val c = p.way?.code()
                if (c != last) { a.put(i); a.put(c ?: JSONObject.NULL); last = c }
            }
            return a
        }

        /** Puts the runs written by [ways] back on the points; anything odd = no attributes (times as without). */
        private fun withWays(l: List<GeoPoint>, a: JSONArray?): List<GeoPoint> = try {
            if (a == null || a.length() < 2) l else {
                val out = l.toMutableList()
                var r = 0
                while (r + 1 < a.length()) {
                    val from = a.getInt(r)
                    val to = if (r + 2 < a.length()) a.getInt(r + 2) else l.size
                    val w = if (a.isNull(r + 1)) null else WayAttrs.parse(a.getString(r + 1))
                    for (i in from.coerceAtLeast(0) until to.coerceAtMost(l.size)) out[i] = out[i].copy(way = w)
                    r += 2
                }
                out
            }
        } catch (e: Exception) {
            Problems.warn("navigation", "Way attributes in navigation session unreadable; times computed without them", e)
            l
        }

        /** Junction instructions of a line ([GeoPoint.turn]) as pairs [index, code, ...]; null = none. */
        private fun turns(l: List<GeoPoint>): JSONArray? {
            if (l.none { it.turn != null }) return null
            val a = JSONArray()
            // "RNDB:2:-85" = roundabout, 2nd exit, angle (older sessions: "RNDB:2" or the code alone)
            l.forEachIndexed { i, p -> p.turn?.let { a.put(i); a.put(if (p.exit > 0) "${it.code}:${p.exit}:${p.turnAngle.toInt()}" else it.code) } }
            return a
        }

        /** Puts the pairs written by [turns] back; anything odd = no junction cues (navigation works without). */
        private fun withTurns(l: List<GeoPoint>, a: JSONArray?): List<GeoPoint> = try {
            if (a == null || a.length() < 2) l else {
                val out = l.toMutableList()
                var r = 0
                while (r + 1 < a.length()) {
                    val i = a.getInt(r)
                    val parts = a.optString(r + 1).split(':')
                    val cue = JunctionCue.ofCode(parts[0])
                    val exit = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val angle = parts.getOrNull(2)?.toFloatOrNull() ?: 0f
                    if (cue != null && i in out.indices) out[i] = out[i].copy(turn = cue, exit = exit, turnAngle = angle)
                    r += 2
                }
                out
            }
        } catch (e: Exception) {
            Problems.warn("navigation", "Junction instructions in navigation session unreadable; no junction vibration", e)
            l
        }

        /**
         * The ways at the junctions ([GeoPoint.shape], the bike's "could one go wrong" check) as pairs [index, text];
         * null = none. Own key, so an older app reading the file keeps its junctions.
         */
        private fun shapes(l: List<GeoPoint>): JSONArray? {
            if (l.none { it.shape != null }) return null
            val a = JSONArray()
            l.forEachIndexed { i, p -> p.shape?.let { a.put(i); a.put(it.encode()) } }
            return a
        }

        /** Puts the pairs written by [shapes] back on junction points; anything odd = no shape (the cue falls back). */
        private fun withShapes(l: List<GeoPoint>, a: JSONArray?): List<GeoPoint> = try {
            if (a == null || a.length() < 2) l else {
                val out = l.toMutableList()
                var r = 0
                while (r + 1 < a.length()) {
                    val i = a.getInt(r)
                    val shape = JunctionShape.decode(a.optString(r + 1))
                    if (shape != null && i in out.indices && out[i].turn != null) out[i] = out[i].copy(shape = shape)
                    r += 2
                }
                out
            }
        } catch (e: Exception) {
            Problems.warn("navigation", "Junction shapes in navigation session unreadable; bike cues at every junction but slight bends", e)
            l
        }

        private fun readPts(a: JSONArray): List<GeoPoint> = (0 until a.length() / 3).map {
            val e = if (a.isNull(it * 3 + 2)) null else a.optDouble(it * 3 + 2).takeIf { v -> !v.isNaN() }
            GeoPoint(a.getDouble(it * 3), a.getDouble(it * 3 + 1), e)
        }
    }
}
