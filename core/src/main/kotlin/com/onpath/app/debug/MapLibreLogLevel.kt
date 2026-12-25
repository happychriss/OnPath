package com.onpath.app.debug

/**
 * Which [Problems.Level] a MapLibre log message gets (installed in `OnPathApp.installMapLibreLogger`).
 *
 * MapLibre logs plenty of harmless internal notes through `Logger.e` / `Logger.w` – e.g. "LocationComponent#
 * paddingWhileTracking method call is ignored because the camera mode is transitioning". Announcing those on the map
 * is exactly the disruptive message the owner does not want; only problems that break the map may appear on screen.
 * Everything still goes into the problem log (Settings → Diagnostics, export) – nothing is dropped.
 *
 * - known-harmless notes → INFO (logged, never announced)
 * - errors that break the map (style not loaded, file / source unreadable, native exception) → ERROR (announced once)
 * - every other MapLibre warning or error → WARN (Diagnostics only)
 */
object MapLibreLogLevel {

    enum class Priority { WARN, ERROR }

    /** Internal notes of MapLibre that need no action (lower case, matched as substrings). */
    private val HARMLESS = listOf(
        "is ignored because", "method call is ignored", "camera mode is transitioning", "transitioning",
        "can only be used when a camera mode", // e.g. padding/zoom/tilt while tracking, called with CameraMode.NONE
        "already exists", "already been added", "already added",
        "cancel", // tile / request cancellations ("canceled", "cancelled")
        "offline", "unable to resolve host", "no address associated", "failed to connect", "connection",
        "network", "timeout", "timed out", "unknownhost",
        "deprecated",
        // a route's map picture (MapSnapshotter) is too small for MapLibre's credit line; the app shows the credit itself
        // (MapFooter, Settings → About) – it was a WARN on every picture (E2E first map)
        "could not generate attribution for snapshot",
        // the same picture without any credit in its sources: the app's own credit covers it too
        "attribution string is empty",
    )

    /** MapLibre errors after which (part of) the map is not shown / wrong. */
    private val BREAKING = listOf(
        "failed to load style", "style failed", "failed to parse style", "parse style", "style parse",
        "error loading style", "invalid style",
        "glyph", // missing glyph ranges make MapLibre drop whole tiles
        "unable to open", "unable to read", "could not open", "cannot open", "can't open", "no such file",
        "failed to open", "failed to read", "file not found", "permission denied",
        "sqlite", "database", "pmtiles",
        "source not found", "failed to load source",
        "out of memory", "egl", "opengl", "gl error", "render", "native crash", "abort",
    )

    /** In a tile's line: not the tile, the file it is read from. */
    private val BROKEN_FILE = listOf("pmtiles header", "no such file", "file not found", "permission denied", "unable to open", "could not open", "cannot open", "can't open")

    fun of(priority: Priority, tag: String, message: String, hasThrowable: Boolean = false): Problems.Level {
        val m = message.lowercase()
        if (HARMLESS.any { it in m }) return Problems.Level.INFO
        if (priority == Priority.WARN) return Problems.Level.WARN
        // one tile: the map shows what it has (the coarser tile), never a box
        // – but a line that says the FILE is broken or gone stays an error
        if ("failed to load tile" in m && BROKEN_FILE.none { it in m }) return Problems.Level.WARN
        if (hasThrowable || BREAKING.any { it in m }) return Problems.Level.ERROR
        return Problems.Level.WARN
    }
}
