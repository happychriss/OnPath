package com.onpath.app.cells

/**
 * Browser tours' areas in [MapCells] ([CellSource.browserTours], their background queue [BrowserToursLoad], owner 2026-12-06):
 * [keep] = the areas the queue asked for – kept beside the plan's corridor like a trip's ([MapCells.tourCells]); of those the
 * ones of a large tour the user did not tap load only on Wi-Fi ([heldToWifi]), also when the setting allows mobile data.
 */
internal class BrowserTourCells(private val wake: () -> Unit) {
    @Volatile var keep: Set<CellId> = emptySet()
        private set
    @Volatile private var wifi: Set<CellId> = emptySet()

    fun set(keep: Set<CellId>, wifiOnly: Set<CellId>) { this.keep = keep; wifi = wifiOnly; wake() }

    /** [id] waits for Wi-Fi: a large tour's corridor area – unless the plan's corridor ([plan]), a trip ([trip]) or a point (its reason) asked for it too. */
    fun heldToWifi(id: CellId, reason: CellReason, plan: Set<CellId>?, trip: Set<CellId>): Boolean =
        reason == CellReason.CORRIDOR && id in wifi && plan?.contains(id) != true && id !in trip
}
