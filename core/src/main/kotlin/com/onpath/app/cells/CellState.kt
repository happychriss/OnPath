package com.onpath.app.cells

import com.onpath.strings.*

/** Why cells are requested (map-cells.md `reason`, §9 triggers). */
enum class CellReason(val api: String) {
    /** T1 / T3: the user's point or own position – highest priority. */
    POINT("point"),
    /** Close neighbours of a point; T5: the next cell ahead on a tour. */
    NEAR("near"),
    /** T4: cells along a computed route. */
    CORRIDOR("corridor"),
    /** Newer version of an installed cell – checked after a route was computed there. */
    REFRESH("refresh"),
    /**
     * An installed cell built for an older style (content schema below [CellApi.CELL_SCHEMA], e.g. without small
     * streets): rebuilt and loaded at once, also on mobile data – the map is incomplete until then.
     */
    UPDATE("point"),
    /**
     * A region package (z7, map zooms 7–9, map-cells.md) for the cells installed or asked for – asked for by the app
     * itself, quietly: no card, no modal, never dropped as stale; the server builds it at refresh priority.
     */
    PACKAGE("refresh"),
    /**
     * A newer version of an installed cell that lies finished on the server ([NewerMaps], once a day on Wi-Fi): loaded without asking
     * the doorman, so it never starts a build – never sent.
     */
    NEWER("none"),
}

/** What the phone knows about one cell – the card and the Settings list show this. */
sealed interface CellState {
    /** Not on the phone, not asked for. */
    data object None : CellState
    /** Asked for, no answer from the server yet. */
    data object Requested : CellState
    data class Queued(val position: Int?, val etaS: Int?, val wait: String? = null, val retryAtMs: Long? = null) : CellState // wait: CellApi.CellStatus.wait
    data class Building(val step: String, val progress: Double, val etaS: Int?) : CellState
    /** Ready on the server, waiting for Wi-Fi (or the user's yes to mobile data, [MapCells.approveMobile]). */
    data class WaitingForWifi(val bytes: Long?) : CellState
    data class Downloading(val doneBytes: Long, val totalBytes: Long) : CellState {
        val percent: Int get() = if (totalBytes <= 0) 0 else (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)
    }
    /** Joining the downloaded cell into the map. */
    data object Installing : CellState
    /** A newer version downloaded during a tour ([MapCells.holdUpdates]): joined into the map after the tour / back in Plan. */
    data object Downloaded : CellState
    data class Ready(val version: String) : CellState
    /** No connection / server not reachable: retried by itself; [message] plain language. [serverSide]: busy / 5xx – online. */
    data class Offline(val message: String, val serverSide: Boolean = false) : CellState
    /** [retryable]: asking again later may work (server failed to build, damaged download); false: e.g. app too old. */
    data class Failed(val message: String, val retryable: Boolean = true) : CellState
}

/** States that mean "still on its way to the phone". */
fun CellState.isLoading() = this is CellState.Requested || this is CellState.Queued || this is CellState.Building ||
    this is CellState.Downloading || this is CellState.Installing

/** Short plain-language line for a state ("building – base 40 %", "downloading 60 %") – debug list, card rows. */
fun CellState.label(): String = when (this) {
    CellState.None -> Txt.s(Res.string.maps_state_not_on_phone)
    CellState.Requested -> Txt.s(Res.string.maps_state_waiting)
    is CellState.Queued -> etaS?.let { Txt.s(Res.string.maps_state_waiting_min, (it + 59) / 60) } ?: Txt.s(Res.string.maps_state_waiting)
    is CellState.Building -> etaS?.let { Txt.s(Res.string.maps_state_building_min, (progress * 100).toInt(), (it + 59) / 60) }
        ?: Txt.s(Res.string.maps_state_building, (progress * 100).toInt())
    is CellState.WaitingForWifi -> bytes?.let { Txt.s(Res.string.maps_state_wifi_mb, it / 1_048_576) } ?: Txt.s(Res.string.maps_state_wifi)
    is CellState.Downloading -> if (totalBytes <= 0) Txt.s(Res.string.maps_state_downloading) else Txt.s(Res.string.maps_state_downloading_pct, percent)
    CellState.Installing -> Txt.s(Res.string.maps_state_installing)
    CellState.Downloaded -> Txt.s(Res.string.maps_state_downloaded)
    is CellState.Ready -> Txt.s(Res.string.maps_state_ready, version)
    is CellState.Offline -> message
    is CellState.Failed -> message
}
