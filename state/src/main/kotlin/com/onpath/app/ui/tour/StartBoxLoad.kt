package com.onpath.app.ui.tour

import com.onpath.app.ui.MapLoadUi

/**
 * What the box before „Los geht’s“ shows while the route's maps load (owner, variant 1A): the bar and
 * the count of the map wait behind the orange sign ([MapLoadUi]), the time left at the bar's
 * right end only when it is known (not while a step is late); [offline]: no network, nothing moves – the box says what is missing instead.
 */
data class StartBoxLoad(val percent: Int, val line: String?, val paused: Boolean, val offline: Boolean = false,
                        /** The time left at the bar's right end, „7 Min.“ (owner, Fassung C) – never in [line]. */
                        val barLabel: String? = null,
                        /** „Mobilfunk“ beside the amount; null = not on it. */
                        val network: String? = null,
                        /** The maps are on their way now, none of them failed: only then the box says they load. */
                        val loading: Boolean = !paused) {
    companion object {
        fun of(ui: MapLoadUi?): StartBoxLoad? {
            ui ?: return null
            if (ui.kind == MapLoadUi.Kind.OFFLINE) return StartBoxLoad(ui.percent, null, true, offline = true)
            val paused = ui.paused || ui.kind == MapLoadUi.Kind.FAILED
            return StartBoxLoad(ui.percent, ui.count, paused, barLabel = ui.barLabel, network = ui.window.mobileLine, loading = !paused && ui.failed == 0)
        }
    }
}
