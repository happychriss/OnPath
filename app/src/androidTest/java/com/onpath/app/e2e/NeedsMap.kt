package com.onpath.app.e2e

/**
 * This test looks at the drawn map (map features, tiles, the overview, a map picture): it draws the map even when the
 * run asks for none (`noMap=true`, the nightly E2E – owner 2026-12-06). Every other test gets the blank map
 * (com.onpath.app.map.MapDrawing): the app's own layers, camera and gestures as always, nothing else to draw.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class NeedsMap

/** Sets the blank map for a test of [cls] before its app starts: asked by the run and [cls] is not [NeedsMap]. */
fun setMapDrawingFor(cls: Class<*>) {
    com.onpath.app.map.MapDrawing.off = androidx.test.platform.app.InstrumentationRegistry.getArguments()
        .getString("noMap") == "true" && !cls.isAnnotationPresent(NeedsMap::class.java)
}
