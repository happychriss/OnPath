package com.onpath.app.ui

/**
 * The last moment of a map wait (Chriss 2026-12-03: „auf 100, dann wird der Bildschirm weiß, dann erscheint die
 * Karte“; VISION: nothing blinks). When everything is there the map loads its style again for the new map store, and
 * until it has drawn it the map is white. The wait window stays at 100 until then – [behind]: the map has not drawn
 * the newest map store yet – at most [MAX_MS] (a map that never says it drew is not a window that stays). A wait that
 * failed or was not shown is never held.
 */
class MapReadyHold {
    private var last: MapLoadUi? = null
    private var doneAt = -1L

    fun next(ui: MapLoadUi?, now: Long, behind: Boolean): MapLoadUi? {
        if (ui != null) { last = ui; doneAt = -1L; return ui }
        val shown = last ?: return null
        if (!behind || shown.kind == MapLoadUi.Kind.FAILED) return forget()
        if (doneAt < 0) doneAt = now
        if (now - doneAt >= MAX_MS) return forget()
        return shown.copy(kind = MapLoadUi.Kind.FINISHING, percent = 100, secondsLeft = null, late = false)
    }

    /** The window was closed by the user (Abbrechen / in the background): nothing to hold. */
    fun drop() { forget() }

    private fun forget(): MapLoadUi? { last = null; doneAt = -1L; return null }

    companion object {
        /** The longest the window stays at 100 for the map to draw. */
        const val MAX_MS = 8_000L
    }
}
