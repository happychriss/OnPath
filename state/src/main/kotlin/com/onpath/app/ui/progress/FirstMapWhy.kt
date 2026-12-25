package com.onpath.app.ui.progress

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The first start's map window (owner 2026-12-25): once the location is allowed and the setup is closed, the wait window for
 * the phone's very first map ([MapLoadUi.firstMap]) says why OnPath loads a map and what is sent for it – no extra page, the
 * download runs behind it. Its first sentence follows what really happens: loading now, offline, or the server builds the map.
 * The size in the last sentence is the smallest area one request can reveal (the first map asks for CellId.nearBox).
 */
object FirstMapWhy {
    /** [m]'s window with the reason as its text; a failure and a wait for Wi-Fi or the server keep their own words. */
    fun window(m: MapLoadUi): WaitWindowUi {
        val w = m.window
        val offline = m.kind == MapLoadUi.Kind.OFFLINE
        if (m.kind == MapLoadUi.Kind.FAILED || m.paused && !offline) return w
        val now = when {
            offline -> Txt.s(Res.string.maps_first_why_offline)
            m.newBuild -> MapLoadUi.BUILD_NEW_TEXT
            else -> Txt.s(Res.string.maps_first_why_loading)
        }
        return w.copy(title = m.title, note = now + " " + Txt.s(Res.string.maps_first_why_sent),
            // offline the text says why it waits: not a second time under the bar
            line = w.line.takeIf { !offline }, steps = emptyList())
    }
}
