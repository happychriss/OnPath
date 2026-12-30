package com.onpath.app.domain

import java.util.Locale

/**
 * Google Maps place → go there (owner): a place shared into OnPath gets the candidate marker and, once the map
 * has flown there, the ring's own hold menu ([PoiMenu]: "Start here · Go here" on an empty plan, else "Set as
 * destination" / "Add as stop N" / "Add as new destination", plus "Open in Google Maps") opens by itself – the very menu
 * a hold on the ring opens, under the same rules (Plan, no shown track: [AppViewModel.canEditMap]). (owner) A picked search result does the same ([SearchFlow.pickSearchResult]); where the menu goes: [PinMenuPlace].
 *
 * Every share opens it, the same place shared again too (field bug; a re-delivered intent never gets here –
 * MainActivity's IncomingIntent handles each share once). The menu does not open
 * when the user went on meanwhile – moved the map by hand, opened another menu or screen, the ring is gone.
 * Pure state; AppViewModel holds one, MapScreen asks [check] whenever the camera stops.
 */
class SharedPlaceMenu {
    enum class Step { NONE, WAIT, OPEN, DROP }

    /** Key of the shared place whose menu waits for the camera; null = nothing waits. */
    var waiting: String? = null
        private set
    /**
     * The pin's name waits: the menu, with the name on top, is about to open by itself, so the flight shows the pin alone.
     * It ends with the wait, or once the map stands still and the menu cannot open yet: the name is then the way to it.
     */
    var nameHeld: Boolean = false
        private set
    /** A shared place is shown: its menu waits for the camera. Always true (kept for the caller's trace). */
    fun arrived(key: String): Boolean {
        waiting = key; nameHeld = true
        return true
    }

    /** The user does something else (moved the map by hand …): the menu no longer opens by itself. */
    fun cancel(): Boolean = (waiting != null).also { waiting = null; nameHeld = false }

    /**
     * The camera stopped (or a screen state changed) – what to do with the waiting menu.
     * @param markKey key of the ring shown now (null: no ring – added, closed or replaced by a search)
     * @param offPx distance camera centre ↔ ring in pixels (null: unknown)
     * @param arrivedPx at most this far off counts as "the camera is there"
     * @param canEdit the map can be edited ([AppViewModel.canEditMap]); hold menus work only then
     * @param elsewhere another menu, the search, My routes or Settings is open – the user went on
     * @param loading the map of the place loads, is drawn, or its window still stands: wait until it is gone
     * @param flying the map is still on its way, there or nearer to it: an open menu would move with the pin
     */
    fun check(markKey: String?, offPx: Double?, arrivedPx: Double, canEdit: Boolean, elsewhere: Boolean, loading: Boolean,
              flying: Boolean = false): Step {
        val w = waiting ?: return Step.NONE
        val step = when {
            markKey != w || !canEdit || elsewhere -> Step.DROP
            loading || flying || offPx == null || offPx > arrivedPx -> Step.WAIT
            else -> Step.OPEN
        }
        if (step != Step.WAIT) waiting = null
        if (step != Step.WAIT || !flying) nameHeld = false
        return step
    }

    companion object {
        /** Camera centre within this of the ring = the flight arrived (flyTo centres exactly on it). */
        const val ARRIVED_DP = 24f
        /** Wait after a camera stop before checking: a follow-up move (fly after the cell modal) may start. */
        const val SETTLE_MS = 150L

        /**
         * A camera stop matters only while the menu waits for the flight to arrive. MapLibre reports a stop on every frame
         * while the map follows the position: counting those recomposed the map's layer sync every frame.
         */
        fun idleCounts(menuWaiting: Boolean): Boolean = menuWaiting

        /** One shared place: position (~1 m) + name. */
        fun key(lat: Double, lon: Double, name: String?): String =
            String.format(Locale.ROOT, "%.5f,%.5f|%s", lat, lon, name ?: "")
    }
}
