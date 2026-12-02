package com.onpath.app.ui

import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Rd5Parts

/**
 * A plan from the browser could not be routed yet (owner's Pixel 2026-11-29, München → Hilden): its routing data along its
 * points loads in the background – on Wi-Fi only (a long plan is 100 MB, nobody asked for it); on mobile data it waits until
 * the plan is opened, as before. Not during a tour ([locked]).
 */
object SyncedPlanData {
    fun load(points: List<GeoPoint>, cells: MapCells, loader: RoutingDataLoader, locked: Boolean) = try {
        if (locked) Unit
        else if (!cells.unmetered()) Problems.trace("routing", "Plan from the browser: its routing data waits for Wi-Fi or for opening it")
        else { loader.ensure(RoutingTiles.forLine(points, Rd5Parts.POINT_MARGIN_M)); Unit }
    } catch (e: Exception) { Problems.error("routing", "Routing data for a plan from the browser not asked for; opening it loads it", e) }
}
