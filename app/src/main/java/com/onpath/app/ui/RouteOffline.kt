package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.TourCorridor
import com.onpath.app.data.AppRouting
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What [OfflineReady] says about a route: the map regions and routing parts of its **whole margin** (10 km on foot, 20 km by
 * bike; owner) – the word top right in Plan and the check before a tour starts are this one answer.
 */
object RouteOffline {
    /** A start never waits longer for the check than this; then the box asks. */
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
            val gone = map.filterValues { it == OfflineReady.Cell.MISSING }.keys
            val why = if (!cells.downloadsAvailable) null else OfflineReady.why(gone.map { states[it] }, waysWhy(routing, parts), cells.connected())
            OfflineReady.of(line, map, parts, routing::exists, st?.names?.toSet() ?: emptySet(), cellBytes + routingBytes,
                cutOff = along.size >= CellTriggers.CORRIDOR_LIMIT, why = why,
                missingBytes = if (gone.isEmpty()) 0L else bytes(cells, gone, st))
        } catch (e: Exception) {
            Problems.warn("cells", "Offline state of the route unknown; the plan's label shows none, the box asks before a tour", e)
            null
        }
    }

    /**
     * How much a load of the map areas [want] is, as far as known before it: an unknown one counts [TourCorridor.CELL_BYTES] (its
     * share of packages and routing data within); all known: with their packages and the [routing] data that loads with
     * them – then the question says what the window and the sign will ([LoadSum]). Cheap.
     */
    fun bytes(cells: MapCells, want: Collection<CellId>, routing: RoutingDataLoader.Status?): Long {
        val sizes = want.map { c -> cells.knownSize(c)?.takeIf { it > 0 } }
        val areas = sizes.sumOf { it ?: TourCorridor.CELL_BYTES }
        if (null in sizes) return areas
        return areas + CellId.packagesFor(want).filter { cells.state(it) !is CellState.Ready }.sumOf { cells.knownSize(it) ?: 0L } + (routing?.totalBytes ?: 0L)
    }

    /** Why routing parts of the route do not load; null = all there or loading. */
    private fun waysWhy(routing: RoutingDataLoader, parts: List<String>): OfflineReady.Why? {
        val st = routing.status
        val open = parts.filter { !routing.exists(it) }
        return when {
            open.isEmpty() -> null
            st == null || open.any { it !in st.names } -> OfflineReady.Why.ASK
            else -> when (st.phase) {
                RoutingDataLoader.Phase.LOADING -> null
                RoutingDataLoader.Phase.WIFI -> OfflineReady.Why.WIFI
                RoutingDataLoader.Phase.OFFLINE -> OfflineReady.Why.OFFLINE
                RoutingDataLoader.Phase.FAILED -> OfflineReady.Why.FAILED
            }
        }
    }

    /**
     * The button under the plan's offline line ([OfflineReady.button]): the route's missing map and ways load now – a „Später“ to the
     * large route's question is taken back; [OfflineReady.Why.WIFI]: once over mobile data, the setting stays.
     */
    fun load(vm: AppViewModel) {
        val line = vm.route?.points ?: return
        val why = vm.offlineReady?.why ?: return
        val activity = vm.planRoute.activity
        Problems.info("cells", "Offline line of the route: load tapped ($why)")
        try {
            vm.mapData.loadMissingMaps(line, activity, yes = true)
            val routing = AppRouting.get(vm.getApplication())
            if (why == OfflineReady.Why.WIFI) {
                val along = vm.cells.cellsAlong(line, OfflineCorridor.marginM(activity)).toSet()
                vm.cells.approveMobile(vm.cells.waitingForMobileApproval().map { it.first }.filter { it in along })
                routing.loadOnMobileOnce()
            } else routing.retry(force = true)
        } catch (e: Exception) { Problems.error("cells", "The route's missing maps could not be asked for; planning goes on", e) }
        vm.viewModelScope.launchSafe("cells", "offline line after its button") {
            val r = withContext(Dispatchers.IO) { vm.computeOfflineReady(line) }
            if (vm.route?.points === line) vm.offlineReady = r
        }
    }

    /**
     * [known]: what Plan already says of this line – answers at once. Else [check] off the main thread. [done] on the main thread:
     * true = something is missing or it cannot be told in time („Wenn ich loslaufe, muss ich sicher sein“): the box, one tap more.
     */
    fun missing(scope: CoroutineScope, known: OfflineReady.Result?, check: () -> OfflineReady.Result?, done: (Boolean) -> Unit, limitMs: Long = CHECK_MS) {
        if (known != null) { done(known.state != OfflineReady.State.READY); return }
        scope.launch {
            // the check never throws out of here: a check that broke is „cannot tell“ – the box asks (Pixel 7: a lost answer
            // made every later „Los geht's“ silent)
            val answer = scope.async(Dispatchers.IO) {
                try { check() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                    Problems.error("cells", "Map check before the start failed; the box asks", e); null
                }
            }
            val r = try { withTimeoutOrNull(limitMs) { answer.await() } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                Problems.error("cells", "Map check before the start failed; the box asks", e); null
            }
            if (r == null) Problems.warn("cells", "Map check before the start without an answer (${if (answer.isCompleted) "it cannot tell" else "over $limitMs ms"}); the box asks")
            done(r == null || r.state != OfflineReady.State.READY)
        }
    }
}
