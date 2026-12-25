package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState

/**
 * Which map areas „x von y Kartenbereichen“ counts – one set for the wait window, the sign's window, the notification and
 * Settings (Pixel 7: „0 von 13“ in the notification, „4 von 17“ in the window). It holds what the user waits for,
 * the areas already on the phone too, and what was seen loading since; it starts afresh when nothing loads any more. One for
 * the app: the window asks on the main thread, the notification's service on its own.
 */
class CountedAreas {
    private var asked = emptySet<CellId>()
    private var window = emptySet<CellId>()
    private var seen = emptySet<CellId>()

    /** The areas sent to the background ([MapBackgroundState.areas]). */
    @Synchronized fun ask(areas: Set<CellId>) { asked = areas }

    /** The wait window stands and waits for [areas]: they alone are counted while one of them loads; empty = no window. */
    @Synchronized fun window(areas: Set<CellId>) { window = areas }

    /**
     * What the sign's window shows now: everything asked for or loading, and what of it is there meanwhile („3 of 9“); what was
     * dropped leaves it. Empty = nothing of the user's loads ([routing]: routing data does, the areas stay).
     */
    @Synchronized fun background(states: Map<CellId, CellState>, installed: Set<CellId>, held: Boolean, routing: Boolean): Set<CellId> {
        val pending = MapBackground.loading(states, installed, held)
        seen = if (!MapBackground.hasWork(pending, routing)) emptySet()
            else MapBackground.kept(seen + asked + pending, { states[it] ?: CellState.None }) { it in installed }
        return seen
    }

    /** (done, all) as the window in front of the user – or the one behind the sign – says it; (0, 0) = none of the user's areas loads. */
    @Synchronized fun count(states: Map<CellId, CellState>, installed: Set<CellId>, held: Boolean, routing: Boolean): Pair<Int, Int> =
        of(waited(states, installed, held, routing), states, installed)

    /** The areas [count] counts. */
    @Synchronized fun waited(states: Map<CellId, CellState>, installed: Set<CellId>, held: Boolean, routing: Boolean): Set<CellId> {
        val all = background(states, installed, held, routing)
        val pending = MapBackground.loading(states, installed, held)
        return window.takeIf { w -> w.any { it in pending } } ?: all
    }

    companion object {
        /**
         * (done, all) of [areas]: an area counts once downloaded – a join of 38 s showed „0 von 5“ (S10, owner) –;
         * one that failed is neither done nor one of all.
         */
        fun of(areas: Collection<CellId>, states: Map<CellId, CellState>, installed: Set<CellId>): Pair<Int, Int> {
            fun st(c: CellId) = CellCards.areaState(states[c], c in installed)
            return areas.count { c -> st(c).let { it is CellState.Ready || it == CellState.Installing || it == CellState.Downloaded } } to
                areas.count { st(it) !is CellState.Failed }
        }
    }
}
