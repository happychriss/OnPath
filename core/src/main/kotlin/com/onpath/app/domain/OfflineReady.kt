package com.onpath.app.domain

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Rd5Parts
import com.onpath.strings.*

/**
 * "Ohne Netz ✓ / ⟳ / ⚠" in the plan's mode pill (owner, comparison card 3 – offline made visible, A-020 §4):
 * can the current route be ridden without a network? Pure, unit-tested (`OfflineReadyTest`).
 *
 * - The **map** of the route and its whole margin (OfflineCorridor, 10 km on foot, 20 km by bike): every map region is on the phone (an installed cell, a
 *   region package, or one downloaded during a tour and waiting to be joined).
 * - The **ways** (routing data) in the route's corridor: the same parts the app loads for a computed route
 *   (`RoutingTiles.forLine` for the plan's activity: 10 km either side on foot, 20 km by bike) are on the phone.
 * - READY when both hold; LOADING when everything missing is on its way (a cell requested / building / downloading, a
 *   routing part in the loader's running list); MISSING when something is missing and not loading (no network, Wi-Fi
 *   only, failed, outside the regions loaded for a long route).
 */
object OfflineReady {
    enum class State { READY, LOADING, MISSING }

    /** One map region's part in the answer. */
    enum class Cell { HERE, LOADING, MISSING }

    /** What loads of a route: something at the line itself (map or ways), or only its margin (the areas and parts beside it). */
    enum class Loads { ROUTE, MARGIN }

    /** Why something of a route is missing and does not load; the first that holds is said ([why]). [ASK]: nobody asked for it („Später“, stopped). */
    enum class Why { ASK, WIFI, FAILED, OFFLINE, SERVER }

    /**
     * The answer for a route. [missingMapM]: metres of the line over a region that is not on the phone (loading or
     * missing); [waysMissing]: routing data for the corridor is not all on the phone; [loadingBytes]: what is still to
     * download (0 = unknown).
     * [marginMissing]: map areas beside the line are not on the phone (the route's margin, OfflineCorridor), or the corridor was cut off.
     * [why]: why the missing does not load (MISSING only), null = not known or nothing to do; [missingBytes]: how much map that is (0 = unknown).
     * [loads]: what of it is on its way now – null = nothing.
     */
    data class Result(val state: State, val missingMapM: Double, val waysMissing: Boolean, val loadingBytes: Long,
                      val marginMissing: Boolean = false, val loads: Loads? = null,
                      val why: Why? = null, val missingBytes: Long = 0)

    /** Less of the line without a map is not said in metres. */
    const val SHOWN_M = 50.0

    /** The map areas the line itself runs through. */
    fun areasAt(line: List<GeoPoint>): Set<CellId> = CellId.alongLine(line, 0.0).toSet()

    /** The routing parts ([Rd5Parts.Part.key]) the line itself runs through. */
    fun partsAt(line: List<GeoPoint>): Set<String> = Rd5Parts.forCorridor(line, 0.0).mapTo(HashSet()) { it.key }

    /**
     * A region's state as the map cells report it, [onPhone] = installed or covered by a region package. Only a region
     * that is IN the map counts (owner: "Ohne Netz" only when every map of the route really is on the phone):
     * still being joined ([CellState.Installing]) is LOADING, not HERE. [CellState.Downloaded] is HERE: only the newer version
     * of an area the map shows waits for the tour's end – nothing loads, and no sign says so (as in the app's MapBackground).
     */
    fun cell(s: CellState?, onPhone: Boolean): Cell = when {
        onPhone -> Cell.HERE
        s is CellState.Ready || s is CellState.Downloaded -> Cell.HERE
        s is CellState.Installing -> Cell.LOADING
        s is CellState.Requested || s is CellState.Queued || s is CellState.Building || s is CellState.Downloading -> Cell.LOADING
        else -> Cell.MISSING // None, waiting for Wi-Fi, offline, failed: nothing comes by itself now
    }

    /**
     * The state of the route [line]: [cells] = the regions along it with their [Cell] state, [parts] = the corridor's
     * routing parts, [partHere] = on the phone, [partsLoading] = in the loader's running list. [cells]:
     * the whole margin (owner); [cutOff]: the corridor was longer than what is looked at. Null for no route.
     */
    fun of(line: List<GeoPoint>, cells: Map<CellId, Cell>, parts: Collection<String>, partHere: (String) -> Boolean,
           partsLoading: Set<String>, loadingBytes: Long = 0, cutOff: Boolean = false,
           why: Why? = null, missingBytes: Long = 0): Result? {
        if (line.size < 2) return null
        val notHere = cells.filterValues { it != Cell.HERE }
        val partsMissing = parts.filter { !partHere(it) }
        if (notHere.isEmpty() && partsMissing.isEmpty() && !cutOff) return Result(State.READY, 0.0, false, 0)
        val cellsComing = notHere.filterValues { it == Cell.LOADING }.keys
        val partsComing = partsMissing.filter { it in partsLoading }
        val loads = when {
            cellsComing.isEmpty() && partsComing.isEmpty() -> null
            areasAt(line).let { at -> cellsComing.any { it in at } } || partsAt(line).let { at -> partsComing.any { it in at } } -> Loads.ROUTE
            else -> Loads.MARGIN
        }
        val stuck = cutOff || notHere.values.any { it == Cell.MISSING } || partsMissing.any { it !in partsLoading }
        return Result(if (stuck) State.MISSING else State.LOADING, lengthOver(line, notHere.keys), partsMissing.isNotEmpty(),
            loadingBytes.coerceAtLeast(0), marginMissing = cutOff || notHere.isNotEmpty(), loads = loads,
            why = why.takeIf { stuck }, missingBytes = missingBytes)
    }

    /**
     * Why the missing areas ([states], null = never asked for) and [ways] do not load: what the user can change first, then what
     * comes by itself. [online]: an area without an answer although there is a connection waits for the server, not for the network.
     */
    fun why(states: Collection<CellState?>, ways: Why?, online: Boolean): Why? = (states.mapNotNull { s -> when (s) {
        null, CellState.None -> Why.ASK
        is CellState.WaitingForWifi -> Why.WIFI
        is CellState.Failed -> Why.FAILED
        is CellState.Offline -> if (s.serverSide || online) Why.SERVER else Why.OFFLINE
        else -> null
    } } + listOfNotNull(ways)).minOrNull()

    /** Metres of [line] whose pieces lie over one of [cells] (a piece counts by its middle). */
    fun lengthOver(line: List<GeoPoint>, cells: Set<CellId>): Double {
        if (cells.isEmpty() || line.size < 2) return 0.0
        var m = 0.0
        for (i in 1 until line.size) {
            val a = line[i - 1]; val b = line[i]
            val mid = CellId.at((a.lat + b.lat) / 2, (a.lon + b.lon) / 2) ?: continue
            if (mid in cells) m += Geo.distance(a, b)
        }
        return m
    }

    /**
     * The pill's text after "PLANEN · " by [state] (owner, was "Ohne Netz"): „Offline verfügbar“, „Offline:
     * lädt …“, „Offline: unvollständig“ – the sign comes as an icon beside it.
     */
    fun pillWord(state: State): String = Txt.s(when (state) {
        State.READY -> Res.string.plan_offline_pill
        State.LOADING -> Res.string.plan_offline_pill_loading
        State.MISSING -> Res.string.plan_offline_pill_missing
    })

    /** The line a tap on the pill shows (plain words, what the code can tell: km of missing map, MB, why it does not load). */
    fun explain(r: Result): String = when (r.state) {
        State.READY -> Txt.s(Res.string.plan_offline_ready)
        State.LOADING -> if (r.loadingBytes > 0) Txt.s(Res.string.plan_offline_loading_mb, mb(r.loadingBytes))
            else Txt.s(Res.string.plan_offline_loading)
        State.MISSING -> listOfNotNull(
            if (r.missingMapM >= SHOWN_M) Format.distance(r.missingMapM).let { km -> if (r.missingBytes > 0) Txt.s(Res.string.plan_offline_missing_map_mb, km, mb(r.missingBytes))
                else Txt.s(Res.string.plan_offline_missing_map, km) }
            else if (r.marginMissing) Txt.s(Res.string.plan_maps_not_all)
            else Txt.s(Res.string.plan_offline_missing_ways),
            when (r.why) {
                Why.WIFI -> Txt.s(Res.string.plan_offline_why_wifi)
                Why.FAILED -> Txt.s(Res.string.plan_offline_why_failed)
                Why.OFFLINE -> Txt.s(Res.string.plan_offline_why_offline)
                Why.SERVER -> Txt.s(Res.string.plan_offline_why_server)
                Why.ASK, null -> null
            }).joinToString(" ")
    }

    /** The button under that line: what gets the missing map now; null = it comes by itself, or nothing is missing. */
    fun button(r: Result): String? = when (r.why) {
        Why.ASK -> Txt.s(Res.string.maps_btn_load)
        Why.WIFI -> Txt.s(Res.string.maps_load_on_mobile)
        Why.FAILED -> Txt.s(Res.string.common_try_again)
        Why.OFFLINE, Why.SERVER, null -> null
    }

    private fun mb(bytes: Long): String = "${((bytes + 1_048_575) / 1_048_576).coerceAtLeast(1)} MB" // rounded up like every size of a load (LoadAmount)
}
