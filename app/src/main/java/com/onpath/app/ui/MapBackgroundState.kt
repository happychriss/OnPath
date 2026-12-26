package com.onpath.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellState
import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OfflineReady
import com.onpath.app.domain.StepShares
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint

/** The areas the user sent to the background (F-PLAN-33), and their progress window. Main thread. */
class MapBackgroundState(
    private val cellsOf: () -> MapCells,
    private val routingData: () -> RoutingDataLoader,
    shares: () -> StepShares,
    /** The area was asked for by a route. */
    private val ofRoute: (CellId) -> Boolean,
    /** The map for here is what loads. */
    private val here: () -> Boolean,
) {
    private val cells get() = cellsOf()
    /** Waited for in a window that the user hid; also what still loaded when the app was closed. */
    var areas by mutableStateOf(emptySet<CellId>()); private set
    /** The sign was tapped: the progress window is open. */
    var open by mutableStateOf(false)
    /** Loading → done, for the green ten seconds. */
    val done = MapBackground.Done()
    private val waits = MapWaits(shares, learn = {})
    private var focus = emptySet<CellId>()
    private val counted get() = BackgroundAction.counted
    private val signAmount = SignAmount(cellsOf, routingData)

    /** Of [areas]: the user's own ones, on the map first. */
    private var own by mutableStateOf(emptySet<CellId>())
    /** The own area is on the map, its neighbours still load: the sign says „Umgebung lädt“. */
    val around: OfflineReady.Loads? get() = OfflineReady.Loads.MARGIN.takeIf { own.isNotEmpty() && cells.installed.value.mapTo(HashSet()) { it.id }.containsAll(own) }

    fun hide(ids: Collection<CellId>, own: Set<CellId> = emptySet()) { areas = areas + ids; if (ids.isNotEmpty()) this.own = own; counted.ask(areas) }
    /** The window stands for one of [ids]: the sign after it goes on with the same sum. */
    fun follow(ids: Set<CellId>) { signAmount.text(null, null, null) { ids } }
    /** The hidden window's run goes on in the sign's window. */
    fun takeOver(window: MapWaits) = window.handOver(waits, KEY)
    /** Nothing loads any more: the next window measures its own run. */
    fun rest() {
        waits.drop(); focus = emptySet(); signAmount.rest()
        counted.background(cells.states.value, cells.installed.value.mapTo(HashSet()) { it.id }, cells.holdUpdates, routing = false)
    }
    fun clear() { areas = emptySet(); own = emptySet(); counted.ask(areas); open = false }
    /** The sign tapped in [where] (Plan / Navigate): the window opens. */
    fun tapped(where: String) { Problems.trace("cells", "Map sign tapped in $where: the loading window opens"); open = true }
    /** Plan ⇄ Navigate: a window tapped open in the other mode never pops up here (owner, Samsung). */
    fun modeChanged() { open = false }
    /** The user touched the map: the grey „Karte geladen“ goes. */
    fun touched(now: Long) { if (areas.isNotEmpty() && MapBackground.sign(areas, cells::state, { c -> cells.installed.value.any { it.id == c } }) == MapBackground.Sign.DONE && !done.green(now)) clear() }

    /** How much the sign says ([SignAmount]): of the route [line], or – [loads] null – of all that loads for the user. Off the main thread. */
    fun amount(loads: OfflineReady.Loads?, line: List<GeoPoint>?, activity: Activity?): String? = signAmount.text(loads, line, activity) {
        counted.background(cells.states.value, cells.installed.value.mapTo(HashSet()) { it.id }, cells.holdUpdates, routingData().loading)
    }

    /** The sign's window ([MapBackgroundWindow]): everything that loads for the user now – never an installed area's newer version; null = all there. */
    fun windowUi(states: Map<CellId, CellState>, now: Long): MapLoadUi? {
        val sizes = cells.installed.value.associate { it.id to it.totalBytes }
        val pending = MapBackground.loading(states, sizes.keys, cells.holdUpdates)
        val r = routingData().status?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }
        if (!MapBackground.hasWork(pending, r != null)) { rest(); return null }
        // what is there meanwhile stays in it ("3 of 9"), what was dropped leaves it – the notification counts the same
        focus = counted.background(states, sizes.keys, cells.holdUpdates, r != null)
        return waits.tick(KEY, now) { w -> w.update(focus, states, sizes, r, cells.joining.value, now, cells::knownSize, 0L, held = cells.holdUpdates, beside = MapBeside.loads(focus, cells::state, cells::knownSize, r)) }
            ?.copy(here = here(), mobile = !cells.unmetered(), route = focus.count(ofRoute) * 2 > focus.size)
    }

    /** Waiting for Wi-Fi: the areas load now over mobile data, once. */
    fun onMobile() = safe("mobile") { cells.approveMobile(cells.waitingForMobileApproval().map { it.first }.filter { it in focus }) }

    /** Failed: the areas are asked for again. */
    fun retry() = safe("retry") { cells.request(focus.filter { cells.state(it) is CellState.Failed }, CellReason.POINT) }

    private companion object { const val KEY = "background" }

    private inline fun safe(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Problems.error("cells", "Background map window ($what) failed; planning goes on", e) }
    }
}
