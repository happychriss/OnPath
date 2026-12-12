package com.onpath.app.ui.tour

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * What the box before „Los geht’s“ shows while the route's maps load (Chriss 2026-12-03 22:50, variant 1A): the bar and
 * the count of the map wait behind the orange sign ([MapLoadUi], never a number of its own), the time left at the bar's
 * right end only when it is known (not while a step is late), without a network a grey bar and [offlineTitle] in place of the box's sentence.
 */
data class StartBoxLoad(val percent: Int, val line: String?, val paused: Boolean, val offlineTitle: String?,
                        /** The time left at the bar's right end, „7 Min.“ (Chriss 2026-12-06, Fassung C) – never in [line]. */
                        val barLabel: String? = null) {
    companion object {
        fun of(ui: MapLoadUi?): StartBoxLoad? {
            ui ?: return null
            if (ui.kind == MapLoadUi.Kind.OFFLINE) return StartBoxLoad(ui.percent, null, true,
                Txt.s(Res.string.plan_maps_offline_count, ui.regionsDone.coerceIn(0, ui.regions), ui.regions))
            val paused = ui.kind == MapLoadUi.Kind.WIFI || ui.kind == MapLoadUi.Kind.SERVER || ui.kind == MapLoadUi.Kind.FAILED
            return StartBoxLoad(ui.percent, ui.count, paused, null, barLabel = ui.barLabel)
        }
    }
}
