package com.onpath.app.cells

import com.onpath.app.debug.Problems

/**
 * The server's first estimate against the real build time of each area (captain, after 525 s said and 390 s
 * taken): from the first Queued / Building with an estimate to the moment the area leaves the server's hands (it loads,
 * is joined or is there). [seen] returns the one line for the trace when a build ends; null otherwise. A failed build
 * ends without a line. Pure, one owner (MapCells calls it under its state lock).
 */
class BuildTimes {
    private class Start(val at: Long, var firstEtaS: Int?)
    private val started = HashMap<CellId, Start>()

    fun seen(cell: CellId, state: CellState, now: Long): String? {
        val eta = (state as? CellState.Queued)?.etaS ?: (state as? CellState.Building)?.etaS
        if (state is CellState.Queued || state is CellState.Building) {
            val s = started.getOrPut(cell) { Start(now, eta) }
            if (s.firstEtaS == null) s.firstEtaS = eta
            return null
        }
        val s = started.remove(cell) ?: return null
        if (state is CellState.Failed || state is CellState.None) return null
        return "build ${cell}: first estimate ${s.firstEtaS?.let { "$it s" } ?: "none"}, took ${(now - s.at + 500) / 1000} s"
    }

    /** Every area whose state changed from [before] to [after]: a finished build's line goes to the trace (Problems.trace). */
    fun trace(before: Map<CellId, CellState>, after: Map<CellId, CellState>, now: Long) {
        for ((c, st) in after) if (before[c] != st) seen(c, st, now)?.let { Problems.trace("cells", it) }
    }
}
