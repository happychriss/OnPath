package com.onpath.app.cells

/**
 * „Abbrechen“ at a searched or tapped place: of its [areas] only those nothing else needs stop. What a browser tour, an opened
 * trip or the plan's corridor needs loads on as theirs – no longer the place's request, which would go with the search and load on
 * mobile data unasked; what [here] says the own position needs stays as it is. Returns the areas that load on.
 */
fun MapCells.cancelPlace(areas: Set<CellId>, here: (CellId) -> Boolean): Set<CellId> {
    cancel(areas) // RED PROOF: as before
    return emptySet()
}
