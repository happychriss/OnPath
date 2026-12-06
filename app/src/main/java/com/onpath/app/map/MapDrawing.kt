package com.onpath.app.map

import com.onpath.app.BuildConfig

/**
 * The emulator tests without map drawing (owner 2026-12-06: „deine Idee ohne Karte laufen lassen“): the map shows only
 * its background – no base map, no hillshade, no overview – so the emulator's software GPU (swiftshader, no GPU on the
 * CI runners) has almost nothing to draw. The app's own layers (route, points) come on top as always.
 *
 * Only the instrumentation tests set [off] (E2EBase, from the runner argument `noMap`, unless the class is
 * annotated `@NeedsMap`); nothing in the app does. It never acts in a build that is not a debug build.
 */
object MapDrawing {
    @Volatile var off: Boolean = false

    /** The blank style is used: asked by a test, and only in a debug build. */
    val blank: Boolean get() = active(off, BuildConfig.DEBUG)

    internal fun active(off: Boolean, debugBuild: Boolean): Boolean = off && debugBuild

    /** A style with only the background: MapLibre loads it like any style (camera, gestures, the app's layers). */
    const val BLANK_STYLE: String = """{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"#f3f1e8"}}]}"""
}
