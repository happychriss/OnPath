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
    /** Routing data the user waited for loads on, its window is gone: for the user the map still loads ([MapBackground.withRouting]). */
    var routing by mutableStateOf(false); private set
    private var routingAsked = false
    /** The sign was tapped: the progress window is open. */
    var open by mutableStateOf(false)
    /** Loading → done, for the green ten seconds. */
    val done = MapBackground.Done()
    private val waits = MapWaits(shares, learn = {})
    private var focus = emptySet<CellId>()
    private val counted get() = BackgroundAction.counted
    private val sum get() = BackgroundAction.sum

    /** Of [areas]: the user's own ones, on the map first. */
    private var own by mutableStateOf(emptySet<CellId>())
    /** The own area is on the map, its neighbours still load: the sign says „Umgebung lädt“. */
    val around: OfflineReady.Loads? get() = OfflineReady.Loads.MARGIN.takeIf { own.isNotEmpty() && cells.installed.value.mapTo(HashSet()) { it.id }.containsAll(own) }

    fun hide(ids: Collection<CellId>, own: Set<CellId> = emptySet()) { areas = areas + ids; if (ids.isNotEmpty()) this.own = own; counted.ask(areas); routingAsked = true; routingChanged() }
    /** Routing data goes on, pauses or is there. */
    fun routingChanged() { val s = routingData().status; if (s == null) routingAsked = false; routing = routingAsked && s?.phase == RoutingDataLoader.Phase.LOADING }
    /** A large route's question opened: its load is counted from here. */
    fun asks() = sum.rest()
    /** „Laden“: the [bytes] the question said stand until every size is known. */
    fun asked(bytes: Long) = sum.asked(bytes)
    /** The hidden window's run goes on in the sign's window. */
    fun takeOver(window: MapWaits) = window.handOver(waits, KEY)
    /** Nothing loads any more: the next window measures its own run. */
    fun rest() {
        waits.drop(); focus = emptySet(); sum.rest()
        counted.background(cells.states.value, cells.installed.value.mapTo(HashSet()) { it.id }, cells.holdUpdates, routing = false)
    }
    fun clear() { areas = emptySet(); own = emptySet(); counted.ask(areas); open = false; routingAsked = false; routing = false }
    /** „Abbrechen“ stopped [gone]: the others load on behind the sign. */
    fun stopped(gone: Set<CellId>) { areas = areas - gone; if (areas.isEmpty()) clear() else { own = own - gone; counted.ask(areas); open = false } }
    /** The sign tapped in [where] (Plan / Navigate): the window opens. */
    fun tapped(where: String) { Problems.trace("cells", "Map sign tapped in $where: the loading window opens"); open = true }
    /** Plan ⇄ Navigate: a window tapped open in the other mode never pops up here (owner, Samsung). */
    fun modeChanged() { open = false }
    /** The user touched the map: the grey „Karte geladen“ goes. */
    fun touched(now: Long) { if (!routing && areas.isNotEmpty() && MapBackground.sign(areas, cells::state, { c -> cells.installed.value.any { it.id == c } }) == MapBackground.Sign.DONE && !done.green(now)) clear() }

    /** How much all is that loads for the user – the sign and the windows say this one sum ([LoadSum]); null = nothing, or not known (reported). */
    fun amount(): LoadAmount? = try {
        val here = cells.installed.value.mapTo(HashSet()) { it.id }
        sum.next(counted.background(cells.states.value, here, cells.holdUpdates, routingData().loading), cells::state, here, cells::knownSize, routingData().status)
    } catch (e: Exception) { Problems.warn("cells", "Size of what loads unknown; the sign shows its words only", e); null }

    /** The sign's window ([MapBackgroundWindow]): everything that loads for the user now – never an installed area's newer version; null = all there. */
    fun windowUi(states: Map<CellId, CellState>, now: Long): MapLoadUi? {
        val sizes = cells.installed.value.associate { it.id to it.totalBytes }
        val pending = MapBackground.loading(states, sizes.keys, cells.holdUpdates)
        val r = routingData().status?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }
        if (!MapBackground.hasWork(pending, r != null)) { rest(); return null }
        // what is there meanwhile stays in it ("3 of 9"), what was dropped leaves it – the notification counts the same
        focus = counted.background(states, sizes.keys, cells.holdUpdates, r != null)
        return waits.tick(KEY, now) { w -> w.update(focus, states, sizes, r, cells.joining.value, now, cells::knownSize, 0L, held = cells.holdUpdates, beside = MapBeside.loads(focus, cells::state, cells::knownSize, r), whole = amount()) }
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
