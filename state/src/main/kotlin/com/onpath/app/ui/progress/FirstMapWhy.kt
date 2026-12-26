package com.onpath.app.ui.progress

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The first start's map sheet (owner 2026-12-25): once the location is allowed and the setup is closed, the wait for the
 * phone's very first map ([MapLoadUi.firstMap]) comes up from the bottom – title, that the map works offline afterwards, the
 * bar, how much it is, and one line that folds out why OnPath loads a map and what is sent for it. The line asks what the
 * user wonders about now: why at all, or why it takes longer (the server builds the map; the data comes slowly – whether
 * the phone's network or the server is slow is not known, so it blames neither).
 * The size in the last sentence is the smallest area one request can reveal (the first map asks for CellId.nearBox).
 */
object FirstMapWhy {
    /** [m]'s window with the reason to fold out; a failure and a wait for Wi-Fi or the server keep their own words. */
    fun window(m: MapLoadUi): WaitWindowUi {
        val w = m.window
        val offline = m.kind == MapLoadUi.Kind.OFFLINE
        if (m.kind == MapLoadUi.Kind.FAILED || m.paused && !offline) return w
        val slow = m.late && m.kind == MapLoadUi.Kind.LOADING
        val why = when {
            offline -> Txt.s(Res.string.maps_first_why_offline)
            m.newBuild -> MapLoadUi.BUILD_NEW_TEXT
            slow -> Txt.s(Res.string.maps_first_why_slow)
            else -> Txt.s(Res.string.maps_first_why_loading)
        }
        return w.copy(title = m.title, steps = emptyList(),
            // offline the line under the bar says when it comes, and nothing loads that could go on
            note = if (offline) null else Txt.s(Res.string.maps_first_note),
            line = w.line.takeIf { !slow },
            question = Txt.s(if (!offline && (m.newBuild || slow)) Res.string.maps_first_ask_longer else Res.string.maps_first_ask_why),
            answer = why + " " + Txt.s(Res.string.maps_first_why_sent),
            goesOn = if (offline) null else Txt.s(Res.string.maps_first_goes_on))
    }

    /** Any wait window while the server builds the map (owner 2026-12-26): why it takes longer folds out here too, the sentence as it is. */
    fun folded(w: WaitWindowUi): WaitWindowUi = if (w.question != null || w.note != MapLoadUi.BUILD_NEW_TEXT) w
        else w.copy(note = null, question = Txt.s(Res.string.maps_first_ask_longer), answer = w.note)
}
