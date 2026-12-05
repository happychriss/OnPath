package com.onpath.app.data

import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The routing parts in the corridors of several lines ([RoutingTiles.forLine]), walked off the main thread: S10 2026-12-04,
 * `Rd5Parts.forBox ← RoutingTiles.forLine ← MapDataFlow.loadTourMaps` held the main thread 675 ms for a whole trip's line.
 */
object CorridorKeys {
    /** One key list per line, in the lines' order; null = the walk failed (reported, nothing is asked for – as before). */
    suspend fun offMain(lines: List<List<GeoPoint>>, marginM: Double, on: CoroutineDispatcher = Dispatchers.Default): List<List<String>>? =
        withContext(on) {
            runCatching { lines.map { RoutingTiles.forLine(it, marginM) } }
                .onFailure { Problems.error("routing", "Routing data download (multi-day) failed; planning goes on", it) }
                .getOrNull()
        }
}
