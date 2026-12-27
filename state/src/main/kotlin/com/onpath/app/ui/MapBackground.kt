package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.OfflineReady
import com.onpath.strings.*

/**
 * A map the user sent to the background with the window's „OK“ (F-PLAN-33, owner): the
 * one sign top right in Plan, at the place of the route's offline state – green and turning while a map loads (with what loads
 * and how much), orange when nothing runs, grey when it is there. A route says apart whether something at the line itself loads
 * or only its margin (owner). Newer versions and the map ahead stay quiet. Pure.
 */
object MapBackground {
    enum class Sign { LOADING, WIFI, OFFLINE, SERVER, FAILED, DONE }
    enum class Look { ORANGE, GREEN, GREY }

    /** [turning]: something really runs. [opens]: a tap shows the progress window. */
    data class Label(val text: String, val look: Look, val turning: Boolean = false, val opens: Boolean = false)

    /** Done shows green this long, then grey (owner). */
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
        // downloaded but not joined yet loads on (its batch waits, owner: the pill said „lädt …“, the window had nothing)
        states.filter { (c, s) -> c !in installed && s != CellState.None && s !is CellState.Ready && !(held && s == CellState.Downloaded) }.keys

    /** The sign's window has something to show: [pending] areas ([loading]), or routing data loading. */
    fun hasWork(pending: Set<CellId>, routingLoading: Boolean): Boolean = pending.isNotEmpty() || routingLoading

    /**
     * Why nothing runs although areas of [states] are asked for (Karasjok: 13 areas held by the server's day limit,
     * the pill said „Offline: lädt …“): [Sign.SERVER] = the map server builds none now ([MapLoadUi.holds]: its day limit, builds
     * off – at „hour“ it goes on by itself, that is loading), [Sign.OFFLINE] = no connection. Null = something runs, or none is
     * open. The same answer for the pill and the notification; the window has its own words for it ([MapLoadUi.serverHold]).
     */
    fun holding(states: Collection<CellState>): Sign? {
        fun byServer(s: CellState) = s is CellState.Queued && MapLoadUi.holds(s.wait)
        return when {
            states.any { it is CellState.Downloading || it == CellState.Installing } -> null
            // without a connection nothing is asked for or built on for the phone, whatever the areas' last word was
            states.any { it is CellState.Offline && !it.serverSide } -> Sign.OFFLINE
            states.any { it == CellState.Requested || it is CellState.Building || it is CellState.Queued && !byServer(it) } -> null
            states.any(::byServer) -> Sign.SERVER
            else -> null
        }
    }

    /** What [areas] do together; null = nothing to say. */
    fun sign(areas: Set<CellId>, state: (CellId) -> CellState, onPhone: (CellId) -> Boolean): Sign? {
        val all = kept(areas, state, onPhone)
        if (all.isEmpty()) return null
        val open = all.filterNot { there(it, state, onPhone) }.map(state)
        return when {
            open.isEmpty() -> Sign.DONE
            holding(open) != null -> holding(open)
            open.any { it == CellState.Requested || it is CellState.Queued || it is CellState.Building || it is CellState.Downloading || it == CellState.Installing } -> Sign.LOADING
            open.any { it is CellState.WaitingForWifi } -> Sign.WIFI
            open.any { it is CellState.Offline && !it.serverSide } -> Sign.OFFLINE
            open.any { it is CellState.Offline } -> Sign.SERVER
            else -> Sign.FAILED
        }
    }

    /** [sign] while routing data the user waited for loads on behind the window: for the user that is the map too (Chriss 2026-12-27) – „Karte lädt“. */
    fun withRouting(sign: Sign?, loads: Boolean): Sign? = if (loads && (sign == null || sign == Sign.DONE)) Sign.LOADING else sign

    /**
     * The sign top right; null = none of ours ([route]'s own label stands there, or the [trip]'s). With a route that loads it
     * is the route's words. [loads]: what of the route is on its way, without one MARGIN = the own area is there, its neighbours load; [amount]: how much ([LoadAmount.signText]). [notice]: a pill or a box says the wait or the failure already – never twice. [green]: [Done.green].
     * [held]: why nothing of all that is asked for runs ([holding]) – a route that „loads“ says that instead, it does not turn.
     */
    fun label(route: OfflineReady.State?, sign: Sign?, trip: Boolean, notice: Boolean, green: Boolean = false, held: Sign? = null,
              loads: OfflineReady.Loads? = null, amount: String? = null): Label? = when {
        trip -> null
        route == OfflineReady.State.LOADING && held != null -> Label(waitWord(held), Look.ORANGE, opens = true)
        // an incomplete route while maps load in the background: the sign says what loads, a tap opens the window (captain,
        // field 17:50 – the route's „unvollständig“ hid the loading); nothing loads any more: the route's own label again
        route == OfflineReady.State.MISSING -> if (sign == Sign.LOADING) loading(loads, amount) else null
        route == OfflineReady.State.LOADING -> loading(loads ?: OfflineReady.Loads.ROUTE, amount)
        sign == Sign.LOADING -> loading(loads, amount)
        route == OfflineReady.State.READY && green -> Label(OfflineReady.pillWord(route), Look.GREEN)
        route != null || sign == null -> null
        sign == Sign.DONE -> Label(Txt.s(Res.string.maps_sign_done), if (green) Look.GREEN else Look.GREY)
        notice -> null
        else -> Label(waitWord(sign), Look.ORANGE, opens = true)
    }

    /** „Route lädt · 8 von 23 MB“, „Umgebung lädt …“, without a route „Karte lädt …“: something really runs. */
    private fun loading(what: OfflineReady.Loads?, amount: String?): Label {
        val word = Txt.s(when (what) {
            OfflineReady.Loads.ROUTE -> Res.string.maps_sign_route
            OfflineReady.Loads.MARGIN -> Res.string.maps_sign_around
            null -> Res.string.maps_sign_loading
        })
        return Label(if (amount == null) "$word …" else "$word · $amount", Look.GREEN, turning = true, opens = true)
    }

    /** „Karte wartet auf Server“ … – the sign's words while nothing runs; the notification's title says the same. */
    fun waitWord(sign: Sign): String = Txt.s(when (sign) {
        Sign.WIFI -> Res.string.maps_sign_wifi
        Sign.OFFLINE -> Res.string.maps_sign_offline
        Sign.SERVER -> Res.string.maps_sign_server
        else -> Res.string.maps_sign_failed
    })
}
