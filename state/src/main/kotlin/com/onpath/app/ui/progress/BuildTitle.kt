package com.onpath.app.ui.progress

import com.onpath.app.ui.MapLoadUi

/**
 * One window, one title (Chriss / captain 2026-12-11, 2026-12-13): a map window that said the server builds an area
 * („Detailkarten für diese Gegend“) keeps that title to its end, also while the built area downloads – it never turns into
 * „Karte für deine Gegend“. One rule for the box of a wait ([OneWait]) and the window behind the map's load sign
 * (MapBackgroundWindow); the planner's is loadoverlay.ts buildTitle. Windows with words of their own keep them: a failure, a
 * limit of the map server (nothing is built then, the title is free again), the maps along a route.
 */
class BuildTitle {
    private var said = false

    /** The window's title now; [m] is its newest picture. */
    fun of(m: MapLoadUi): String {
        if (m.kind == MapLoadUi.Kind.FAILED) return m.title
        if (m.newBuild) said = true
        if (m.serverHold != null) said = false
        return if (m.newBuild || said && !(m.route && m.regions > 1)) MapLoadUi.BUILD_TITLE else m.title
    }

    /** The window is gone: the next one starts with its own title. */
    fun end() { said = false }
}
