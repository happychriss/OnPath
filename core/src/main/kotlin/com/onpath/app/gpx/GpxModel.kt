package com.onpath.app.gpx

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.WayAttrs
import com.onpath.strings.*

/**
 * One recorded/imported point. [timeMs] is UTC epoch millis, null if unknown. [way]: what the way to the next point is like – a
 * routed line keeps it when it is stored (the time model, docs/design/time-estimate.md R5, R7); recorded and imported points have none.
 */
data class TrackPoint(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val timeMs: Long? = null,
    val way: WayAttrs? = null,
) {
    fun toGeo() = GeoPoint(lat, lon, ele, way)

    companion object {
        /** A point of a routed line as it is stored: place, elevation and its way. */
        fun of(p: GeoPoint) = TrackPoint(p.lat, p.lon, p.ele, way = p.way)
    }
}

/** [type] = the waypoint's GPX `<type>` (OnPath's plan export: [PlanGpx.PINNED] for a pinned route point). */
data class GpxWaypoint(val lat: Double, val lon: Double, val name: String?, val ele: Double? = null, val type: String? = null)

/**
 * A line with one or more segments (gaps between segments are not drawn). [type] = its `<type>` as written (Komoot:
 * the sport, see [SportType]), null if none.
 */
data class GpxLine(val name: String?, val segments: List<List<TrackPoint>>, val isRoute: Boolean, val type: String? = null)

data class GpxData(
    val name: String?,
    val lines: List<GpxLine>,
    val waypoints: List<GpxWaypoint>,
    /** Human-readable notes about things that were skipped or repaired. */
    val warnings: List<String> = emptyList(),
) {
    /** "Some parts of the file were skipped." – one grey line for the user when the parser skipped something (app +
     *  planner; the warnings themselves are in Diagnostics). */
    val skippedNote: String? get() = if (warnings.isEmpty()) null else Txt.s(Res.string.msg_gpx_parts_skipped)

    /**
     * The line(s) to draw / measure / follow. A file with a track draws only its tracks: a planned-route export (OsmAnd,
     * BaseCamp …) holds the same way twice, as `<rte>` control points and as `<trk>` geometry, which made one line
     * with double distance and time. A file with routes only draws its routes.
     */
    val allSegments: List<List<TrackPoint>> get() {
        val drawn = lines.filter { l -> l.segments.any { it.isNotEmpty() } }
        val tracks = drawn.filter { !it.isRoute }
        return (tracks.ifEmpty { drawn }).flatMap { it.segments }.filter { it.isNotEmpty() }
    }
    val pointCount: Int get() = allSegments.sumOf { it.size }
    val isEmpty: Boolean get() = pointCount == 0 && waypoints.isEmpty()
    /** The first line's `<type>` (the sport), null if no line has one. */
    val type: String? get() = lines.firstNotNullOfOrNull { it.type }
}
