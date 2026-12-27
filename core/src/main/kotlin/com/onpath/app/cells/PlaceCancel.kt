package com.onpath.app.cells

/**
 * „Abbrechen“ at a searched or tapped place: of its [areas] only those nothing else needs stop. What a browser tour, an opened
 * trip or the plan's corridor needs loads on as theirs – no longer the place's request, which would go with the search and load on
 * mobile data unasked; what [here] says the own position needs stays as it is. Returns the areas that load on.
 */
fun MapCells.cancelPlace(areas: Set<CellId>, here: (CellId) -> Boolean): Set<CellId> {
    val needed = planCorridor.orEmpty() + tourCells + browser.keep
    val stay = synchronized(queue) {
        val s = areas.filterTo(HashSet()) { it in queue && (here(it) || it in needed) }
        for (c in s) if (!here(c)) queue[c]?.let { queue[c] = it.copy(reason = CellReason.CORRIDOR, ownPoint = false, approvedMobile = false, confirmed = true) }
        saveQueue()
        s
    }
    cancel(areas - stay)
    return stay
}

/**
 * „Abbrechen“ at a new map while a plan is there (Chriss 2026-12-27): [areas] and everything still open of the plan's corridor and
 * the open trip's days stop – never a map that is on the phone, nor what a browser tour needs. Returns the stopped areas; the plan
 * stays, its route says „Offline: unvollständig“ with „Laden“.
 */
fun MapCells.cancelPlan(areas: Set<CellId>): Set<CellId> {
    val all = areas + planCorridor.orEmpty() + tourCells
    val stop = all.filterTo(HashSet()) { it !in browser.keep && state(it) !is CellState.Ready }
    cancel(stop)
    return stop
}
