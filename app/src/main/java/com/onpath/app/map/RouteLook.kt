package com.onpath.app.map

/**
 * The planned route's line on the map, in dp: one place for the map ([MapController] "planned-route") and the route
 * overview's map picture ([RouteSnapshot]), so both draw the route equally wide (owner 2026-11-07: the overview's line was
 * far too thin).
 */
object RouteLook {
    const val LINE_DP = 6f
    /** The white casing under it. */
    const val CASING_DP = 10f
    /**
     * A recorded tour's followed plan under its track in the overview (owner 2026-11-07: "thin, plan blue, low weight"):
     * width in dp and opacity.
     */
    const val PLAN_UNDER_DP = 3f
    const val PLAN_UNDER_OPACITY = 0.6f
    /**
     * A line not routed yet ([com.onpath.app.data.Tour.lineUnrouted], owner 2026-12-06): round dots, the gap between two in
     * line widths (map pictures: MapLibre's line-dasharray; drawn shapes: the same in pixels).
     */
    const val DOT_GAP = 2f
}
