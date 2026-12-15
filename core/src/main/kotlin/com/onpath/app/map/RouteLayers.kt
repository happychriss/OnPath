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
}
