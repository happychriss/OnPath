@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxParser
import com.onpath.app.gpx.SportType
import com.onpath.app.routing.Activity
import com.onpath.app.routing.TrackToPlan
import com.onpath.app.time.TimeEstimate
import com.onpath.app.ui.ImportRules
import com.onpath.strings.*
import org.teavm.jso.JSExport
import org.teavm.jso.typedarrays.Int8Array

/**
 * GPX import like the app's My routes → Import GPX (AppViewModel.importGpx, docs/design/web-planner.md): the app's
 * tolerant [GpxParser], Komoot's `<trk><type>` → activity and T level ([SportType.importChoice]), distance / climb /
 * time like the track panel (file time, else the one time model), then the app's two ways to use a track: keep it
 * shown, or "Plan a route from it" ([TrackToPlan.fit] with our router and the current activity).
 */
object WebImport {
    /** [bytes] = the file; [fileName] its name (the GPX name wins). JSON for the page's track panel, or {"error": …}. */
    fun read(bytes: ByteArray, fileName: String, activity: String, sac: Int): String = try {
        val data = GpxParser.parse(bytes)
        val segs = data.allSegments
        val current = Activity.valueOf(activity)
        // touring = false: the web never records a tour
        val choice = SportType.importChoice(data.type, current, sac, touring = false)
        val pick = choice.pick
        // the app's name rule (ImportRules.gpxName); the default without the app's date: the page names it on Save
        val name = ImportRules.gpxName(data.name, fileName.ifBlank { null }) { Txt.s(Res.string.msg_name_import) }
        val geo = segs.map { s -> s.map { it.toGeo() } }
        // the app's one import stats (TimeEstimate.trackStats: distance, ascent with the GPS filter, the file's moving
        // time – else the time model with the page's pace setting, WebPace)
        val st = TimeEstimate.trackStats(segs, pick.activity, WebPace.factors(pick.activity))
        val dist = st.distanceM; val up = st.ascentM; val down = st.descentM; val dur = st.durationS
        data.type?.let { t ->
            val to = if (SportType.activityOf(t) == null) "unknown, kept ${pick.activity.name}"
                else pick.activity.name + if (pick.activity == Activity.HIKE) " T${pick.sac}" else ""
            Problems.info("gpx", "GPX import “$name”: type “${t.take(40)}” → $to")
        }
        if (data.warnings.isNotEmpty()) Problems.info("gpx", "GPX import “$name”: ${data.pointCount} points, " +
            "${data.waypoints.size} waypoints; " + data.warnings.joinToString("; "))
        buildString {
            append("{\"name\":").append(Engine.str(name))
            append(",\"activity\":").append(Engine.str(pick.activity.name)).append(",\"sac\":").append(pick.sac)
            append(",\"switch\":").append(choice.switch)
            append(",\"note\":").append(choice.note?.let { Engine.str(it) } ?: "null")
            append(",\"skippedNote\":").append(data.skippedNote?.let { Engine.str(it) } ?: "null")
            append(",\"distanceM\":").append(Engine.num(dist, 1)).append(",\"ascentM\":").append(Engine.num(up, 1))
            append(",\"descentM\":").append(Engine.num(down, 1)).append(",\"durationS\":").append(Engine.num(dur, 0))
            // the track panel's lines (ui/Panels.kt TrackPanel)
            append(",\"texts\":{\"distance\":").append(Engine.str(Format.distance(dist)))
            append(",\"duration\":").append(Engine.str(Format.duration(dur)))
            append(",\"climb\":").append(Engine.str("↑ ${Format.meters(up)}  ↓ ${Format.meters(down)}"))
            append(",\"plan\":").append(Engine.str(Txt.s(Res.string.plan_from_track)))
            append(",\"close\":").append(Engine.str(Txt.s(Res.string.plan_close_track))).append('}')
            append(",\"segments\":").append(geo.joinToString(",", "[", "]") { s -> buildString { with(Engine) { pointsJson(s) } } })
            append(",\"waypoints\":").append(data.waypoints.joinToString(",", "[", "]") { w ->
                "{\"lat\":" + Engine.num(w.lat, 6) + ",\"lon\":" + Engine.num(w.lon, 6) + ",\"name\":" + (w.name?.let { Engine.str(it) } ?: "null") +
                    ",\"type\":" + (w.type?.let { Engine.str(it) } ?: "null") + "}"
            })
            // the track panel's profile = the app's (ElevationProfile → routing/ProfileData), null = no elevation
            append(",\"profile\":"); with(Engine) { profileJson(com.onpath.app.routing.ProfileData.of(geo.flatten())) }
            // an exported OnPath plan (gpx/PlanGpx.stopsOf, the app's planFromShown): its <wpt> are the route points –
            // "Plan a route from it" takes them with their names, no fitting; null = a track to fit (TrackToPlan)
            // pinned = <type>pinned</type> of the app's / page's export (PlanGpx.pinnedOf): passed exactly again
            append(",\"stops\":").append(com.onpath.app.gpx.PlanGpx.stopsOf(geo.flatten(), data.waypoints)?.joinToString(",", "[", "]") { w ->
                "{\"lat\":" + Engine.num(w.lat, 6) + ",\"lon\":" + Engine.num(w.lon, 6) + ",\"name\":" + (w.name?.let { Engine.str(it) } ?: "null") +
                    ",\"pinned\":" + (w.type == com.onpath.app.gpx.PlanGpx.PINNED) + "}"
            } ?: "null")
            append('}')
        }
    } catch (e: Exception) {
        Problems.error("gpx", "GPX import failed", e)
        // GpxException: our own plain reason ("No track, route or waypoint found in this file.")
        val own = if (e is com.onpath.app.gpx.GpxException) e.message.orEmpty() else ""
        "{\"error\":" + Engine.str(ImportRules.gpxFailureText(own, { Txt.s(Res.string.msg_gpx_import_failed_reason, it) },
            { Txt.s(Res.string.msg_gpx_import_failed) })) + "}"
    }

    /**
     * Shown track → a plannable route with few route points (AppViewModel.planFromShown): the routing data along
     * the track is already in place (the page fetched its parts; one missing = the plain error, never a plan without it). `{"points": [[lat, lon], …]}` or {"error": …}.
     */
    fun planFromTrack(track: String, activity: String, sac: Int, loadBar: com.onpath.app.routing.ImportBar? = null): String { return try {
        val missing = Engine.partsMissing(track, activity)
        if (missing.isNotEmpty()) {
            Problems.warn("routing", "Track → plan: routing data not here: ${missing.joinToString(" ")}")
            return "{\"error\":" + Engine.str(Txt.s(Res.string.plan_from_track_wait)) + "}"
        }
        val t = Engine.parsePoints(track)
        val act = Activity.valueOf(activity)
        val t0 = System.currentTimeMillis()
        val r = com.onpath.app.routing.TrackCorridor.thinned(t, Engine.newPlanEngine(), act, sac, loadBar = loadBar) // the same import as the app (captain 2026-12-09)
        if (r.points.size < 2) "{\"error\":" + Engine.str(Txt.s(Res.string.plan_from_track_failed)) + "}" else {
            Problems.trace("plan", "Track → plan: ${t.size} track points → ${r.points.size} route points, follows " +
                "${(r.follows * 100).toInt()} %, ${r.calls} routing calls, ${r.failedLegs} legs without a route, " +
                "${System.currentTimeMillis() - t0} ms")
            "{\"points\":" + r.points.joinToString(",", "[", "]") { "[" + Engine.num(it.lat, 6) + "," + Engine.num(it.lon, 6) + "]" } +
                ",\"follows\":" + Engine.num(r.follows, 3) + ",\"calls\":" + r.calls + ",\"failedLegs\":" + r.failedLegs + "}"
        }
    } catch (e: Exception) {
        Problems.error("routing", "Track could not be turned into a plan", e)
        "{\"error\":" + Engine.str(Txt.s(Res.string.plan_from_track_failed)) + "}"
    } }
}

// ---- exports for the page (TeaVM; the module's names, see WebApi.kt) ----
@JSExport fun gpxRead(data: Int8Array, fileName: String, activity: String, sac: Int): String =
    WebImport.read(data.copyToJavaArray(), fileName, activity, sac)
@JSExport fun planFromTrack(track: String, activity: String, sac: Int): String =
    // the wait box's share done: the bar begun with the loading (importBegin) goes on
    WebImport.planFromTrack(track, activity, sac, WebTrackToPlan.takeBar())
