package com.onpath.app.ui

import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What [OfflineReady] says about a route: the map regions and routing parts of its **whole margin** (10 km on foot, 20 km by
 * bike; Chriss 2026-11-29 22:14) – the word top right in Plan and the check before a tour starts are this one answer.
 */
object RouteOffline {
    /** A start never waits longer for the check than this; then it starts. */
    const val CHECK_MS = 2_000L

    /** Blocking (file checks): call off the main thread. Null for no route or when it cannot tell (reported). */
    fun of(cells: MapCells, routing: RoutingDataLoader, line: List<GeoPoint>, activity: Activity?): OfflineReady.Result? {
        if (line.size < 2) return null
        return try {
            val states = cells.states.value
            val installed = cells.installed.value.map { it.id }.toSet()
            val along = cells.cellsAlong(line, OfflineCorridor.marginM(activity))
            val map = along.associateWith { c -> OfflineReady.cell(states[c], c in installed || cells.hasDetailedMap(c.center)) }
            val parts = RoutingTiles.forLine(line, activity)
            val st = routing.status?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }
            val cellBytes = along.sumOf { c -> (states[c] as? CellState.Downloading)?.let { (it.totalBytes - it.doneBytes).coerceAtLeast(0) } ?: 0L }
            val routingBytes = st?.let { (it.totalBytes - it.doneBytes).coerceAtLeast(0) } ?: 0L
            OfflineReady.of(line, map, parts, routing::exists, st?.names?.toSet() ?: emptySet(), cellBytes + routingBytes,
                cutOff = along.size >= CellTriggers.CORRIDOR_LIMIT)
        } catch (e: Exception) {
            Problems.warn("cells", "Offline state of the route unknown; the plan's label shows none, a tour starts without the check", e)
            null
        }
    }

    /** [check] off the main thread; [done] on it: true = something is missing. Cannot tell or too slow = false: a tour is never held up. */
    fun missing(scope: CoroutineScope, check: () -> OfflineReady.Result?, done: (Boolean) -> Unit) {
        scope.launch {
            val answer = scope.async(Dispatchers.IO) { check() }
            val r = withTimeoutOrNull(CHECK_MS) { answer.await() }
            if (r == null && !answer.isCompleted) Problems.warn("cells", "Map check before the start took more than $CHECK_MS ms; the tour starts")
            done(r != null && r.state != OfflineReady.State.READY)
        }
    }
}
