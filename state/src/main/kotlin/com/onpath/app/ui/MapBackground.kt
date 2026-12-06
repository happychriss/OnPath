package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.OfflineReady
import com.onpath.strings.*

/**
 * A map the user sent to the background with the window's „Im Hintergrund laden“ (F-PLAN-33, Chriss 2026-11-30 21:12): the
 * one sign top right in Plan, at the place of the route's offline state – orange while a map loads, grey when it is there.
 * Only what the user waited for: a route's margin beside the corridor, newer versions and the map ahead stay quiet. Pure.
 */
object MapBackground {
    enum class Sign { LOADING, WIFI, OFFLINE, SERVER, FAILED, DONE }
    enum class Look { ORANGE, GREEN, GREY }

    /** [turning]: something really runs. [opens]: a tap shows the progress window. */
    data class Label(val text: String, val look: Look, val turning: Boolean = false, val opens: Boolean = false)

    /** Done shows green this long, then grey (Chriss 2026-11-30 21:56). */
    const val GREEN_MS = 10_000L

    /** Follows loading → done: only what was seen loading turns green. Main thread; times are uptime ms. */
    class Done {
        private var wasLoading = false
        private var doneAt = -1L

        fun seen(loading: Boolean, done: Boolean, now: Long) {
            if (loading) doneAt = -1L
            else if (done && wasLoading) doneAt = now
            else if (!done) doneAt = -1L
            wasLoading = loading
        }

        fun green(now: Long): Boolean = doneAt >= 0 && now - doneAt < GREEN_MS
    }

    private fun there(c: CellId, state: (CellId) -> CellState, onPhone: (CellId) -> Boolean): Boolean =
        onPhone(c) || state(c).let { it is CellState.Ready || it == CellState.Downloaded }

    /** Of [areas] those still asked for or there: an area dropped since (another route, Cancel all) is no longer waited for. */
    fun kept(areas: Set<CellId>, state: (CellId) -> CellState, onPhone: (CellId) -> Boolean): Set<CellId> =
        areas.filterTo(HashSet()) { there(it, state, onPhone) || state(it) != CellState.None }

    /**
     * What still loads for the sign's window ([MapBackgroundState.windowUi]): every area asked for that is not in the map yet –
     * [installed] = in the map; [held]: a tour holds the join ([com.onpath.app.cells.MapCells.holdUpdates]), downloaded is all there is then.
     */
    fun loading(states: Map<CellId, CellState>, installed: Set<CellId>, held: Boolean): Set<CellId> =
        // downloaded but not joined yet loads on (its batch waits, owner 2026-12-06: the pill said „lädt …“, the window had nothing)
        states.filter { (c, s) -> c !in installed && s != CellState.None && s !is CellState.Ready && !(held && s == CellState.Downloaded) }.keys

    /** The sign's window has something to show: [pending] areas ([loading]), or routing data loading. */
    fun hasWork(pending: Set<CellId>, routingLoading: Boolean): Boolean = pending.isNotEmpty() || routingLoading

    /** What [areas] do together; null = nothing to say. */
    fun sign(areas: Set<CellId>, state: (CellId) -> CellState, onPhone: (CellId) -> Boolean): Sign? {
        val all = kept(areas, state, onPhone)
        if (all.isEmpty()) return null
        val open = all.filterNot { there(it, state, onPhone) }.map(state)
        return when {
            open.isEmpty() -> Sign.DONE
            open.any { it == CellState.Requested || it is CellState.Queued || it is CellState.Building || it is CellState.Downloading || it == CellState.Installing } -> Sign.LOADING
            open.any { it is CellState.WaitingForWifi } -> Sign.WIFI
            open.any { it is CellState.Offline && !it.serverSide } -> Sign.OFFLINE
            open.any { it is CellState.Offline } -> Sign.SERVER
            else -> Sign.FAILED
        }
    }

    /**
     * The sign top right; null = none of ours ([route]'s own label stands there, or the [trip]'s). With a route that loads it
     * is the route's words, in orange. [notice]: a pill or a box says the wait or the failure already – never twice. [green]: [Done.green].
     */
    fun label(route: OfflineReady.State?, sign: Sign?, trip: Boolean, notice: Boolean, green: Boolean = false): Label? = when {
        trip -> null
        // an incomplete route while maps load in the background: „Offline: lädt …“, a tap opens the window (captain 2026-12-06,
        // field 17:50 – the route's „unvollständig“ hid the loading); nothing loads any more: the route's own label again
        route == OfflineReady.State.MISSING -> if (sign == Sign.LOADING)
            Label(OfflineReady.pillWord(OfflineReady.State.LOADING), Look.ORANGE, turning = true, opens = true) else null
        route == OfflineReady.State.LOADING -> Label(OfflineReady.pillWord(route), Look.ORANGE, turning = true, opens = true)
        sign == Sign.LOADING -> Label(Txt.s(Res.string.maps_sign_loading), Look.ORANGE, turning = true, opens = true)
        route == OfflineReady.State.READY && green -> Label(OfflineReady.pillWord(route), Look.GREEN)
        route != null || sign == null -> null
        sign == Sign.DONE -> Label(Txt.s(Res.string.maps_sign_done), if (green) Look.GREEN else Look.GREY)
        notice -> null
        else -> Label(Txt.s(when (sign) {
            Sign.WIFI -> Res.string.maps_sign_wifi
            Sign.OFFLINE -> Res.string.maps_sign_offline
            Sign.SERVER -> Res.string.maps_sign_server
            else -> Res.string.maps_sign_failed
        }), Look.ORANGE, opens = true)
    }

}
