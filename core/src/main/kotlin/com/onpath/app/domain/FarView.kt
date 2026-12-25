package com.onpath.app.domain

/**
 * A place without its detailed map is shown from farther away (owner): the world overview has coast and place names only
 * below zoom 10 (map/Overview.kt SPLIT_ZOOM), nearer it is an empty surface. Once the detailed map is there, the map goes
 * to the normal zoom one time – never after the user moved it ([com.onpath.app.ui.MapViewSlice]). One rule for the start
 * at my position, a found place and the locate button in Plan.
 */
object FarView {
    const val ZOOM = 9.0
    /** My position: a map zoomed out farther than [NEAR_FROM] goes to [POSITION_ZOOM], a nearer one keeps its zoom. */
    const val POSITION_ZOOM = 15.0
    private const val NEAR_FROM = 13.0

    /** The zoom a place is shown at: [normal] with the detailed map there, else from farther away. */
    fun zoom(normal: Double, detailed: Boolean): Double = if (detailed) normal else minOf(normal, ZOOM)

    /** The normal zoom for my position on a map now at [current]. */
    fun positionZoom(current: Double): Double = if (current < NEAR_FROM) POSITION_ZOOM else current
}
