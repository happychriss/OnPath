package com.onpath.app.ui.tour

import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * What the box before „Los geht’s“ shows while the route's maps load (owner, variant 1A): the bar and
 * the count of the map wait behind the orange sign ([MapLoadUi]), the time left at the bar's
 * right end only when it is known (not while a step is late), without a network a grey bar and [offlineTitle] in place of the box's sentence.
 */
data class StartBoxLoad(val percent: Int, val line: String?, val paused: Boolean, val offlineTitle: String?,
                        /** The time left at the bar's right end, „7 Min.“ (owner, Fassung C) – never in [line]. */
                        val barLabel: String? = null,
                        /** „Mobilfunk“ beside the amount; null = not on it. */
                        val network: String? = null,
                        /** The maps are on their way now, none of them failed: only then the box says they load. */
                        val loading: Boolean = !paused,
                        /** They wait for Wi-Fi: the box offers mobile data. */
                        val waitsForWifi: Boolean = false) {
    companion object {
        fun of(ui: MapLoadUi?): StartBoxLoad? {
            ui ?: return null
            // the bar says what the line under it says: „117 von 242 MB“ is not quite half (the wait window's own bar is time over three
            // steps, shown there with its rows)
            val percent = ui.amount?.percent ?: ui.percent
            if (ui.kind == MapLoadUi.Kind.OFFLINE) return StartBoxLoad(percent, null, true,
                Txt.s(Res.string.plan_maps_offline_count, ui.regionsDone.coerceIn(0, ui.regions), ui.regions))
            val paused = ui.paused || ui.kind == MapLoadUi.Kind.FAILED
            return StartBoxLoad(percent, ui.count ?: ui.reason.takeIf { ui.kind == MapLoadUi.Kind.FAILED }, paused, null, barLabel = ui.barLabel, network = ui.window.mobileLine, loading = !paused && ui.failed == 0,
                waitsForWifi = ui.kind == MapLoadUi.Kind.WIFI)
        }
    }
}
