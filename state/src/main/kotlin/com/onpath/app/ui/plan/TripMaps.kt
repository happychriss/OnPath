package com.onpath.app.ui.plan

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.OfflineReady
import com.onpath.app.ui.MapBackground
import com.onpath.strings.*

/**
 * Which days of the opened multi-day trip have their maps (Chriss 2026-11-29: „Tag 1 bis 3 Karten geladen“, at the place of
 * „Offline verfügbar“, orange, turning while the rest loads – so nobody stands in a hut without tomorrow's map unknowingly).
 * A day counts only when every area of it is in the map ([OfflineReady.cell]). Held by the map server ([MapBackground.holding]) it
 * does not turn and says that it waits. Pure.
 */
object TripMaps {
    /** [loading]: the sign turns; [waitsForWifi]: a tap offers „Jetzt über Mobilfunk laden“. */
    data class Ui(val text: String, val loading: Boolean, val waitsForWifi: Boolean)

    /** Null = every day is there (the normal label), or no trip. */
    fun of(days: List<List<CellId>>, states: Map<CellId, CellState>, onPhone: (CellId) -> Boolean): Ui? {
        if (days.isEmpty()) return null
        val open = days.flatten().distinct().filter { OfflineReady.cell(states[it], onPhone(it)) != OfflineReady.Cell.HERE }
        if (open.isEmpty()) return null
        val done = days.indices.filter { d -> days[d].none { it in open } }.map { it + 1 }
        val held = MapBackground.holding(open.mapNotNull { states[it] })
        val loading = held == null && open.any { OfflineReady.cell(states[it], false) == OfflineReady.Cell.LOADING }
        val wifi = !loading && open.any { states[it] is CellState.WaitingForWifi }
        val base = if (done.isNotEmpty()) Txt.s(Res.string.multiday_maps_days, ranges(done))
            else if (held == MapBackground.Sign.SERVER) MapBackground.waitWord(held)
            else OfflineReady.pillWord(if (loading) OfflineReady.State.LOADING else OfflineReady.State.MISSING)
        val why = if (wifi) Res.string.maps_state_wifi else if (held == MapBackground.Sign.SERVER && done.isNotEmpty()) Res.string.maps_state_waiting else null
        return Ui(if (why != null) base + " · " + Txt.s(why) else base, loading, wifi)
    }

    /** "1 bis 3" / "1, 3 bis 4". */
    private fun ranges(days: List<Int>): String {
        val runs = ArrayList<IntArray>()
        for (d in days) if (runs.isNotEmpty() && runs.last()[1] == d - 1) runs.last()[1] = d else runs += intArrayOf(d, d)
        return runs.joinToString { (a, b) -> if (a == b) "$a" else Txt.s(Res.string.multiday_days_to, a, b) }
    }

    /** For a restart: "uuid|10-1-1,10-1-2;10-1-3". */
    fun encode(uuid: String, days: List<List<CellId>>): String = uuid + "|" + days.joinToString(";") { d -> d.joinToString(",") { it.id } }

    /** What [encode] wrote; null for anything else. */
    fun decode(s: String?): Pair<String, List<List<CellId>>>? {
        val uuid = s?.substringBefore('|', "")?.takeIf { it.isNotEmpty() } ?: return null
        val days = s.substringAfter('|').split(';').map { d -> d.split(',').map { CellId.parse(it) ?: return null } }
        return uuid to days
    }
}
