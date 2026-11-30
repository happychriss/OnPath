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
    /** The sign was tapped: the progress window is open. */
    var open by mutableStateOf(false)
    private var doneAt = -1L
    private val waits = MapWaits(shares, learn = {})
    private var focus = emptySet<CellId>()

    fun hide(ids: Collection<CellId>) { areas = areas + ids; doneAt = -1L }
    fun clear() { areas = emptySet(); open = false; doneAt = -1L }
    /** What the sign says changed at [now] (uptime ms). */
    fun seen(sign: MapBackground.Sign?, now: Long) { doneAt = if (sign != MapBackground.Sign.DONE) -1L else if (doneAt < 0) now else doneAt }
    /** The user touched the map: the grey „Karte geladen“ goes. */
    fun touched(now: Long) { if (MapBackground.mayGo(doneAt, now)) clear() }

    /** The sign's window ([MapBackgroundWindow]): everything that loads for the user now – never an installed area's newer version; null = all there. */
    fun windowUi(states: Map<CellId, CellState>, now: Long): MapLoadUi? {
        val sizes = cells.installed.value.associate { it.id to it.totalBytes }
        fun st(c: CellId) = states[c] ?: CellState.None
        val pending = states.filter { (c, s) -> c !in sizes && s != CellState.None && s !is CellState.Ready && s != CellState.Downloaded }.keys
        if (pending.isEmpty()) { focus = emptySet(); waits.drop(); return null }
        // what is there meanwhile stays in it ("3 of 9"), what was dropped leaves it
        focus = MapBackground.kept(focus + pending, ::st) { it in sizes }
        val r = routingData().status?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }
        return waits.tick("background", now) { w -> w.update(focus, states, sizes, r, cells.joining.value, now, cells::knownSize, 0L) }
            ?.copy(here = here(), mobile = !cells.unmetered(), route = focus.count(ofRoute) * 2 > focus.size)
    }

    /** Waiting for Wi-Fi: the areas load now over mobile data, once. */
    fun onMobile() = safe("mobile") { cells.approveMobile(cells.waitingForMobileApproval().map { it.first }.filter { it in focus }) }

    /** Failed: the areas are asked for again. */
    fun retry() = safe("retry") { cells.request(focus.filter { cells.state(it) is CellState.Failed }, CellReason.POINT) }

    private inline fun safe(what: String, block: () -> Unit) {
        try { block() } catch (e: Exception) { Problems.error("cells", "Background map window ($what) failed; planning goes on", e) }
    }
}
