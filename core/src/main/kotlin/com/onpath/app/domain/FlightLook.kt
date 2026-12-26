package com.onpath.app.domain

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint

/**
 * What the map shows during a far flight ([MapFlight]): on the way only the world overview – areas whose detailed map is
 * there would flash up one after the other –, at the end the detailed map comes in softly (owner 2026-12-25). Short
 * ways, panning and zooming by hand never change anything. Shared by the app (map/SoftDetail) and the planner (softdetail.ts).
 */
object FlightLook {
    /** From this way on (m) the flight goes over other areas: the overview alone. */
    const val FAR_M = 150_000.0
    /** The detailed map goes when the flight is above this zoom (the overview's own zooms end here, map/Overview SPLIT_ZOOM). */
    const val HIDE_BELOW_ZOOM = 10.0
    /** How long the detailed map takes to come in (ms). */
    const val FADE_MS = 600
    /** The longest wait for its tiles before it comes in anyway (ms). */
    const val WAIT_MS = 2_000

    /** The style's sources of the detailed map; everything else – overview, route, position, points – always stays. */
    val DETAIL_SOURCES = setOf("base", "overlays", "terrain", "contours", "pois", "region-shade", "detail-cover",
        "regionbase", "regionoverlays") // the last two: the planner's region view

    fun overviewOnly(from: GeoPoint, to: GeoPoint): Boolean = Geo.distance(from, to) >= FAR_M

    /**
     * When the detailed map goes in a far flight: at the first drawn frame above [HIDE_BELOW_ZOOM], or when the flight's clock says it
     * is above it ([MapFlight.aboveMs]), whichever comes first – a phone that draws its first frame late would else keep the detailed
     * map on the way and miss its soft return. [later] runs something after so many ms, on the thread that calls the rest.
     */
    class StepBack(private val later: (Int, () -> Unit) -> Unit, private val hide: () -> Unit) {
        private var flight = 0
        private var due = false

        fun starts(aboveMs: Int?) {
            val mine = ++flight
            due = true
            if (aboveMs != null) later(aboveMs) { if (mine == flight) now() }
        }

        fun camera(zoom: Double) { if (zoom < HIDE_BELOW_ZOOM) now() }

        /** Arrived, stopped or replaced: what comes later hides nothing any more. */
        fun ends() { due = false }

        private fun now() { if (due) { due = false; hide() } }
    }
}
