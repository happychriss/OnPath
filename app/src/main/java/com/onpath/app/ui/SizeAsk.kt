package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How much a map would load, asked of the server before the question says it (captain 2026-12-27: „unter 165 MB“ stood over two
 * small areas – 80 of it for four pieces of routing data of 0.2 MB together): the areas built already with their packages (status,
 * no build starts) and the routing data's index. The question never waits long for it: after its time it says the most it can
 * be, as offline ([LoadAmount]). An area nobody has built yet has no size on the server either. One question at a time.
 */
class SizeAsk(private val scope: CoroutineScope, private val cells: () -> MapCells, private val routing: () -> RoutingDataLoader) {
    private val one = Mutex()
    /** When an area without a size was asked about ([one] held): not again at every move of the map. */
    private val askedAt = HashMap<CellId, Long>()
    private var tap: Job? = null
    /** A tap's question is on its way, not shown yet. */
    var tapWaits = false; private set

    /** What a map for [at] with the areas [want] loads, after at most [waitMs]; null = it cannot tell (reported). */
    suspend fun amount(at: GeoPoint, want: List<CellId>, waitMs: Long): LoadAmount? {
        val ask = ask(at, want)
        try { withTimeoutOrNull(waitMs) { ask.join() } } catch (e: CancellationException) { ask.cancel(); throw e } // the map moved on
        return now(at, want)
    }

    /** The question after a tap on the map: [show] after a moment, and once more when the sizes come later while it [open]s still. */
    fun tapped(at: GeoPoint, want: List<CellId>, open: () -> Boolean, show: (LoadAmount) -> Unit) {
        tap?.cancel(); tapWaits = true
        tap = scope.launch {
            val ask = ask(at, want)
            val inTime = withTimeoutOrNull(TAP_MS) { ask.join() } != null
            show(now(at, want) ?: LoadAmount(0, unknownAreas = want.size)); tapWaits = false
            if (inTime) return@launch
            ask.join()
            if (open()) now(at, want)?.let(show)
        }
    }

    private suspend fun now(at: GeoPoint, want: List<CellId>): LoadAmount? = withContext(Dispatchers.IO) {
        try { MapBeside.amountFor(at, want, cells(), routing()) } catch (e: Exception) {
            Problems.warn("cells", "Size of the detailed map here unknown; offered without it", e); null }
    }

    private fun ask(at: GeoPoint, want: List<CellId>): Job = scope.launch(Dispatchers.IO) {
        one.withLock {
            try {
                val t = System.currentTimeMillis(); val map = cells()
                val unknown = (want + CellId.packagesFor(want).filter { p -> map.installed.value.none { it.id == p } })
                    .filter { map.knownSize(it) == null && t - (askedAt[it] ?: 0L) > ASK_AGAIN_MS }
                if (unknown.isNotEmpty() && map.builtOnServer(unknown) != null) unknown.forEach { askedAt[it] = t }
                routing().askSizes(MapBeside.routingFor(at, want))
            } catch (e: Exception) { Problems.warn("cells", "Sizes of a map not asked of the server; the question says the most it can be", e) }
        }
    }

    companion object {
        /** A tap's question comes after this at the latest, the offer over the map (nobody waits for it) and the map for here later. */
        const val TAP_MS = 700L
        const val OFFER_MS = 4_000L
        private const val ASK_AGAIN_MS = 5 * 60_000L
    }
}
