package com.onpath.app.ui.progress

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The first start's map sheet (owner): once the location is allowed and the setup is closed, the wait for the
 * phone's very first map ([MapLoadUi.firstMap]) comes up from the bottom – title, the bar, how much it is, and one line that
 * folds out why OnPath loads a map, what is sent for it and that it works offline afterwards. The line asks what the
 * user wonders about now: why at all, or why it takes longer (the server builds the map; the data comes slowly – whether
 * the phone's network or the server is slow is not known, so it blames neither).
 * The sentence on what is sent holds for the maps and the search: a map request names areas of about 25 km, the first one tells no more
 * than a box of about 5 × 5 km (CellId.nearBox); the own search gets the place on a grid of at least 3 × 3 km (OwnSearchProvider.coarseLon).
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
        return w.copy(title = if (m.newBuild) MapLoadUi.BUILD_TITLE else m.title, steps = emptyList(),
            note = null,
            line = w.line.takeIf { !slow },
            question = Txt.s(if (!offline && (m.newBuild || slow)) Res.string.maps_first_ask_longer else Res.string.maps_first_ask_why),
            // offline the line under the bar says when it comes, and nothing loads that could go on
            answer = listOfNotNull(why, Txt.s(Res.string.maps_first_why_sent), if (offline) null else Txt.s(Res.string.maps_first_note)).joinToString(" "),
            goesOn = if (offline) null else Txt.s(Res.string.maps_first_goes_on))
    }

    /** Any other wait window that loads (owner): why folds out, its notes with it; while the server builds the map, why it takes longer. */
    fun folded(w: WaitWindowUi): WaitWindowUi {
        val loads = w.loads
        if (w.question != null || loads == null) return w
        val builds = w.note == MapLoadUi.BUILD_NEW_TEXT
        return w.copy(note = null, question = if (builds) Txt.s(Res.string.maps_first_ask_longer) else loads.ask,
            answer = if (builds) w.note else listOfNotNull(loads.why, w.note).joinToString(" "),
            goesOn = if (w.paused || !w.loading) null else loads.goesOn)
    }
}
