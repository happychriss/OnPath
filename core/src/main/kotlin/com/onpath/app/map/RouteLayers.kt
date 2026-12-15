package com.onpath.app.map

/**
 * What the map draws for the planned route and its ferry pieces, as data (ids, order, filter, colour, width, dash) –
 * the pattern of [ActivityLayers]: the look lives here, the map controller only applies it (app: map/LineLayerSpecs.kt;
 * the browser planner draws the same layers in web/app). Pure Kotlin: no Android, no MapLibre.
 *
 * The lists are in drawing order (first = lowest); the controller adds them one by one just below the position dot.
 */
object RouteLayers {
    /** The route's deep blue (high contrast on green / beige). */
    const val ROUTE_COLOR = "#1E3FAE"
    const val CASING_COLOR = "#FFFFFF"
    /** Source of the planned route's legs; carries the feature properties "straight" (Boolean) and "c" (dash colour). */
    const val PLANNED_SOURCE = "planned-route"
    const val FERRY_SOURCE = "planned-ferry"
    const val FERRY_COLOR = "#2F86C9"

    /** Which features of the source a layer shows: all, only the routed legs, only the straight (not routed) ones. */
    enum class Legs { ALL, ROUTED, STRAIGHT }

    /** [colorFromFeature]: the colour is the feature property of that name (a "#rrggbb" string) instead of [color]. */
    data class LineSpec(
        val id: String,
        val source: String,
        val color: String,
        val width: Float,
        val legs: Legs = Legs.ALL,
        val colorFromFeature: String? = null,
        val dash: List<Float>? = null,
        val roundJoin: Boolean = false,
        val roundCap: Boolean = false,
        val opacity: Float? = null,
    )

    /** Routed legs solid, failed legs (straight fallback) dashed in the colour of the leg ([colorFromFeature] "c"). */
    val planned: List<LineSpec> = listOf(
        LineSpec("planned-route-casing", PLANNED_SOURCE, CASING_COLOR, RouteLook.CASING_DP, Legs.ROUTED, roundJoin = true, roundCap = true),
        LineSpec("planned-route", PLANNED_SOURCE, ROUTE_COLOR, RouteLook.LINE_DP, Legs.ROUTED, roundJoin = true, roundCap = true),
        LineSpec("planned-straight-casing", PLANNED_SOURCE, CASING_COLOR, 7f, Legs.STRAIGHT, roundCap = true),
        LineSpec("planned-straight", PLANNED_SOURCE, ROUTE_COLOR, 4f, Legs.STRAIGHT, colorFromFeature = "c", dash = listOf(1.5f, 1.5f)),
    )

    /** A white band hides the route on a ferry crossing, the ferry blue dashed on it. */
    val ferry: List<LineSpec> = listOf(
        LineSpec("$FERRY_SOURCE-casing", FERRY_SOURCE, CASING_COLOR, RouteLook.CASING_DP, roundJoin = true, roundCap = true),
        LineSpec(FERRY_SOURCE, FERRY_SOURCE, FERRY_COLOR, RouteLook.LINE_DP, dash = listOf(1.2f, 0.8f), roundJoin = true),
    )

    const val GPX_COLOR = "#8E24AA"       // purple: a shown GPX / recorded tour's line
    const val REC_COLOR = "#EF6C00"       // orange: the live recording line
    const val SUGGEST_COLOR = "#335A85"
    const val GPX_SOURCE = "gpx-track"
    const val SUGGEST_SOURCE = "suggest-loop"
    const val REC_SOURCE = "recorded-track"

    /** A line with a white casing 4 wide under it (casing id "$source-casing", line id = source), both round. */
    fun casedLine(source: String, color: String, width: Float): List<LineSpec> = listOf(
        LineSpec("$source-casing", source, CASING_COLOR, width + 4f, roundJoin = true, roundCap = true),
        LineSpec(source, source, color, width, roundJoin = true, roundCap = true),
    )

    /** The shown track (a recorded / imported tour's line). */
    val shownTrack: List<LineSpec> = casedLine(GPX_SOURCE, GPX_COLOR, 5f)
    val suggestedLoop: List<LineSpec> = casedLine(SUGGEST_SOURCE, SUGGEST_COLOR, 5f)
    /** The live recording line during a tour. */
    val recordedTrack: List<LineSpec> = casedLine(REC_SOURCE, REC_COLOR, 4.5f)

    // ---- the smaller lines of the map: rides, original route while navigating, proposal, guide, gaps, candidate join, spot
    const val NAV_ORIGINAL_COLOR = "#8A8F98"  // grey: the original route while a new one is followed
    const val GAP_COLOR = "#8A8A8A"
    const val SPOT_COLOR = "#F2A000"
    const val RIDES_SOURCE = "tour-rides"
    const val LIFTS_SOURCE = "tour-lifts"
    const val GAPS_SOURCE = "plan-gaps"
    const val NAV_ORIGINAL_SOURCE = "nav-original"
    const val NAV_PROPOSAL_SOURCE = "nav-proposal"
    const val NAV_GUIDE_SOURCE = "nav-guide"
    const val MARK_JOIN_SOURCE = "candidate-join"
    const val SPOT_SOURCE = "route-spot"
    const val JOIN_WIDTH = 2.5f
    val JOIN_DASH: List<Float> = listOf(2f, 2f)

    fun rideLine(source: String, color: String) =
        LineSpec(source, source, color, 3.5f, dash = listOf(1.4f, 1.2f), roundJoin = true, opacity = 0.9f)
    val rides = rideLine(RIDES_SOURCE, NAV_ORIGINAL_COLOR)
    val lifts = rideLine(LIFTS_SOURCE, GPX_COLOR)
    val navOriginal = LineSpec(NAV_ORIGINAL_SOURCE, NAV_ORIGINAL_SOURCE, NAV_ORIGINAL_COLOR, 3f, roundJoin = true, roundCap = true, opacity = 0.85f)
    val navProposal = LineSpec(NAV_PROPOSAL_SOURCE, NAV_PROPOSAL_SOURCE, ROUTE_COLOR, 5f, dash = listOf(1.6f, 1.2f), roundJoin = true)
    val navGuide = LineSpec(NAV_GUIDE_SOURCE, NAV_GUIDE_SOURCE, "#C62828", 3f, dash = listOf(1f, 1.5f), opacity = 0.9f)
    /** The missing piece to an unreachable point. */
    val gaps = LineSpec(GAPS_SOURCE, GAPS_SOURCE, GAP_COLOR, 4f, dash = listOf(1.2f, 1.2f), roundCap = true)
    /** The candidate's thin dashed preview line to where it would join the route. */
    val markJoin = LineSpec(MARK_JOIN_SOURCE, MARK_JOIN_SOURCE, ROUTE_COLOR, JOIN_WIDTH, dash = JOIN_DASH, roundCap = true, opacity = 0.9f)
    /** The warning spot: its piece of route drawn wide amber. */
    val spot = LineSpec(SPOT_SOURCE, SPOT_SOURCE, SPOT_COLOR, 10f, roundJoin = true, roundCap = true, opacity = 0.75f)
}
