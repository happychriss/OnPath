package com.onpath.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.cells.CellTriggers
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A route's missing maps that nothing loads by itself („Später“ at the size question, cancelled, failed, waiting for Wi-Fi): never a
 * dead end (F-OFF-09, owner 2026-12-26). The box before the start has the button, the sign „Offline: unvollständig“ the question.
 */
class RouteMapsByHand(private val data: MapDataFlow, private val scope: CoroutineScope) {
    /** The question the user opened with the sign: Navigate shows only this one, never one that came by itself. */
    var tapped by mutableStateOf<CellTriggers.RouteAsk?>(null); private set

    /** What of [line]'s maps only the user can bring now ([CellTriggers.routeLoad]), in bytes; null = nothing. */
    suspend fun missing(line: List<GeoPoint>, activity: Activity): Long? = withContext(Dispatchers.Default) {
        try { data.cellTriggers.routeLoad(line, activity) } catch (e: Exception) {
            Problems.warn("cells", "Missing maps of the route unknown; no button to load them", e); null
        }
    }

    /** „Karten laden“ in the box before the start: all of the route's missing maps, also after an earlier „Später“. */
    fun load(line: List<GeoPoint>, activity: Activity) = safe("load") {
        Problems.trace("cells", "Maps of the route: the user loads them from the start's box")
        data.cellTriggers.allowRoute(line, activity)
        data.loadMissingMaps(line, activity)
    }

    /** The box before the start, waiting for Wi-Fi: what waits loads over mobile data, once. */
    fun onMobile() = safe("mobile") {
        data.background.onMobile()
        if (data.routingData.status?.phase == RoutingDataLoader.Phase.WIFI) data.routingData.loadOnMobileOnce()
    }

    /** Plan's sign tapped: maps missing that nobody loads → the question, else the line that explains the state. */
    fun planSign(vm: AppViewModel) {
        val line = vm.route?.points
        if (vm.offlineInfo || line == null || vm.offlineReady?.state != OfflineReady.State.MISSING) vm.toggleOfflineInfo()
        else ask(line, vm.planRoute.activity, { vm.route?.points === line && vm.tourSession.mode == AppMode.PLAN }, vm::toggleOfflineInfo)
    }

    /** Navigate's sign tapped: the same question, else the loading window. */
    fun navigateSign(vm: AppViewModel) {
        fun line() = vm.tourFollow.followLine ?: vm.route?.points
        val window = { data.background.tapped("Navigate") }
        val l = line()
        if (l == null || vm.offlineReady?.state != OfflineReady.State.MISSING) window()
        else ask(l, vm.planRoute.activity, { line() === l && vm.tourSession.mode == AppMode.NAVIGATE }, window)
    }

    /** [still]: the route is the same when the answer is there; [nothing]: it loads, or there is nothing to ask for. */
    private fun ask(line: List<GeoPoint>, activity: Activity, still: () -> Boolean, nothing: () -> Unit) {
        scope.launch {
            val open = missing(line, activity) != null
            if (!still()) return@launch
            if (open) safe("ask") { tapped = data.cellTriggers.askRoute(line, activity); data.routeAsk = tapped }
            // only ways are missing: a load of theirs that stopped goes on
            else safe("ways") { data.routingData.retry(force = true) }
            if (!open || data.routeAsk == null) nothing()
        }
    }

    private inline fun safe(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Problems.error("cells", "Maps of the route by hand ($what) failed; planning goes on", e) }
    }
}
