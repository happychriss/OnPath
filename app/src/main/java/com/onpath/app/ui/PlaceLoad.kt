package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.cancelPlace
import com.onpath.app.cells.cancelPlan
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint

/**
 * What a searched or tapped place's wait window asked for, so its „Abbrechen“ stops that alone: what a browser tour, a route or
 * the own position ([here]) needs loads on ([cancelPlace], [RoutingDataLoader.cancelPlace]).
 */
internal class PlaceLoad(private val cells: () -> MapCells, private val routing: () -> RoutingDataLoader) {
    /** Where the map for the own position was asked for; null = not wanted. */
    var here: GeoPoint? = null
    private var open = false
    private var areas = emptySet<CellId>()

    /** The window asks for [job] (null = only routing data is missing there). */
    fun asked(job: CellJob?) { open = true; if (job != null) areas = areas + job.cells + job.margin }

    /** The window went by „OK“ or because all is there: what still loads is no longer its own. */
    fun kept() { if (!open) return; open = false; areas = emptySet(); routing().placeKept() }

    /** What „Abbrechen“ stops when the window for [waited] is a place's; empty = it is not. */
    fun own(waited: Set<CellId>): Set<CellId> = if (only(waited)) areas else emptySet()

    /** The place's window comes again ([NewMapAgain]): it is about [own] once more. */
    fun again(own: Set<CellId>) { open = own.isNotEmpty(); areas = own }

    /** All of [waited] is this window's own: a place looked at, nothing of a plan. */
    private fun only(waited: Set<CellId>) = open && areas.containsAll(waited)

    /**
     * „Abbrechen“: a wait window ([waited], [ways] = its routing data) stops its own areas, one sent behind the sign with „OK“ before loads on
     * (Chriss 2026-12-27); without one it is the sign's window, about all [behind] it. Returns the plan's areas stopped.
     */
    fun stopWaited(waited: Set<CellId>, ways: Boolean, behind: MapBackgroundState, triggers: CellTriggers): Set<CellId> {
        val window = waited.isNotEmpty() || ways
        if (window && only(waited)) {
            val back = areas.filterTo(HashSet()) { it in behind.areas } // the window came again: its areas were behind the sign
            stop(); if (back.isNotEmpty()) behind.stopped(back)
            return emptySet()
        }
        return stopPlan(if (window) waited else behind.areas, triggers).also(behind::stopped)
    }

    /** „Abbrechen“ at a new map of a plan: its maps stop (the [waited] ones first of all); its ways load on, so the route still comes. */
    private fun stopPlan(waited: Set<CellId>, triggers: CellTriggers): Set<CellId> {
        val gone = cells().cancelPlan(waited + areas)
        triggers.stopped(gone); here = null; kept()
        Problems.trace("cells", "New map stopped by the user: ${gone.size} region(s) of the plan")
        return gone
    }

    /** „Abbrechen“ at the place. */
    fun stop() {
        val at = listOfNotNull(here)
        val stay = cells().cancelPlace(areas) { CellTriggers.nearAny(it, at) }
        routing().cancelPlace(RoutingTiles.forPoints(at) + RoutingTiles.forCells(stay))
        Problems.trace("cells", "Loading of the place stopped by the user: ${areas.size - stay.size} region(s); ${stay.size} load on for others")
        open = false; areas = emptySet()
    }
}
