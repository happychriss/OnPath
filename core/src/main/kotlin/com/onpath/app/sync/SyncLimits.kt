package com.onpath.app.sync

/**
 * How many tours phone and browser keep together (owner 2026-11-07: 250; 2026-12-06 13:21: **500**, hard, for phone and
 * browser – planned + imported tours, recorded ones never count) – the one place for the number,
 * shared by the app and the web planner (web-sync.md "Limits"). A tour = a saved plan or an imported track that exists;
 * deleted ones (tombstones) and the history of copies do not count. Saving a NEW tour beyond [MAX_TOURS] is refused on
 * both sides; changing, renaming or deleting an existing one always works. The mail host's own cap (web/host sync.js
 * LIMITS.items) is only a safety net above this, with room for tombstones.
 */
object SyncLimits {
    /** Tours of phone + browser together (the app has no lock yet – only the planner checks [canAdd]). */
    const val MAX_TOURS = 500

    /** From here the fill shows amber (80 %). */
    const val WARN_TOURS = MAX_TOURS * 4 / 5

    /** True = one more NEW tour may be saved while [tours] exist. */
    fun canAdd(tours: Int): Boolean = tours < MAX_TOURS

    /** True = the fill is shown amber. */
    fun nearlyFull(tours: Int): Boolean = tours >= WARN_TOURS
}
