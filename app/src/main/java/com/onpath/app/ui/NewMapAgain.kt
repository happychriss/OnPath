package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState

/**
 * Back at a map the server still builds or has yet to build (Chriss 2026-12-27: with the sign top right alone it looked stopped): after „OK“ its window
 * comes again when the map left its areas and comes back to one still being built – once each time; after „OK“ there not again while
 * the map stays. Waiting for Wi-Fi, without a connection or only loading: the sign alone (the planner shows its window there too). What counts is the area under the map's centre. The planner's is areas.ts `cameBack`. Main thread.
 */
class NewMapAgain {
    /** One hidden window: what it [waited] for, the areas [beside] them, and the [place]'s own load (empty = a plan's). */
    class Load(val waited: Set<CellId>, val beside: Set<CellId>, val place: Set<CellId>) { internal var away = false }

    private var loads = emptyList<Load>()

    /** „OK“: the window of [load] goes. */
    fun hidden(load: Load) { loads = loads.filterNot { it.waited == load.waited } + load }

    /** The map rests, [centre] is the area in its middle: the load whose window comes again now, null = none. */
    fun rests(centre: CellId?, state: (CellId) -> CellState): Load? {
        fun builds(c: CellId) = state(c).let { it == CellState.Requested || it is CellState.Queued || it is CellState.Building }
        // without a connection for a moment: not forgotten, its window comes when the server is there again
        loads = loads.filter { l -> (l.waited + l.beside).any { builds(it) || state(it) is CellState.Offline } }
        for (l in loads) if (centre !in l.waited && centre !in l.beside) l.away = true
        val back = centre?.takeIf(::builds)?.let { c -> loads.firstOrNull { it.away && (c in it.waited || c in it.beside) } } ?: return null
        loads = loads - back // its „OK“ brings it here again
        return Load(back.waited.filterTo(HashSet(), ::builds).ifEmpty { setOf(centre) }, back.beside + back.waited, back.place)
    }
}
