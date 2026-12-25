package com.onpath.app.ui.progress

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The first start's map window (owner 2026-12-25): right after the location was allowed, the wait window for the map of the
 * user's area also says why OnPath loads a map and what is sent for it – no extra page, the download runs behind it.
 * The middle sentence follows what really happens: loading now, waiting for the network or Wi-Fi, the server builds or holds.
 * The size in the last sentence is the smallest area one request can reveal (the neighbours asked for along, CellId.near).
 */
object FirstMapWhy {
    /** [m]'s window with the reason as its text; a failure keeps its own face. */
    fun window(m: MapLoadUi): WaitWindowUi {
        val w = m.window
        if (m.kind == MapLoadUi.Kind.FAILED) return w
        val now = when {
            m.kind == MapLoadUi.Kind.OFFLINE -> Txt.s(Res.string.maps_first_why_offline)
            m.newBuild -> w.note
            m.paused -> w.line
            else -> Txt.s(Res.string.maps_first_why_loading)
        }
        return w.copy(title = m.title, note = listOfNotNull(Txt.s(Res.string.maps_first_why), now, Txt.s(Res.string.maps_first_why_sent)).joinToString(" "),
            // the text says why it waits: not a second time under the bar
            line = w.line.takeIf { !m.paused }, steps = emptyList())
    }
}
