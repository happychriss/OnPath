package com.onpath.app.map

import android.os.Handler
import android.os.Looper
import com.onpath.app.debug.Problems
import com.onpath.app.domain.FlightLook
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.HeatmapLayer
import org.maplibre.android.style.layers.HillshadeLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer

/**
 * The detailed map during a far flight ([FlightLook]): its layers step back (their zoom range, so the activity look and the
 * settings, which use the visibility, stay untouched), and at the end they come in softly: a still picture of the map as it
 * is lies over it, the detailed map is drawn below, then the picture fades out. The route, the points and the position
 * are in both, at the same place – they never fade. One picture instead of the opacity of some 200 layers: hill shading
 * has none, and roads would show their casing while half drawn.
 */
internal class SoftDetail(private val map: MapLibreMap, private val style: Style) {
    /** The view the picture is laid on (MapHost); without it the detailed map comes at once. */
    var view: MapView? = null
        set(v) { field = v; picture = v?.let { StillPicture(map, it) } }
    private var picture: StillPicture? = null
    /** Layer → its own lowest zoom, while they are away. */
    private var away: List<Pair<Layer, Float>> = emptyList()
    private var watch: MapLibreMap.OnCameraMoveListener? = null
    private val clock = Handler(Looper.getMainLooper())
    private val stepBack = FlightLook.StepBack(later = { ms, run -> clock.postDelayed(run, ms.toLong()) }) { unwatch(); hide() }

    /** A far flight starts: above [FlightLook.HIDE_BELOW_ZOOM] the overview goes on alone; [aboveMs] = when that is by the flight's clock. */
    fun flightStarts(aboveMs: Int?) {
        now(keepAway = true)
        val l = MapLibreMap.OnCameraMoveListener { stepBack.camera(map.cameraPosition.zoom) }
        watch = l
        map.addOnCameraMoveListener(l)
        stepBack.starts(aboveMs)
    }

    private fun unwatch() { stepBack.ends(); watch?.let { map.removeOnCameraMoveListener(it) }; watch = null }

    private fun hide() {
        if (away.isNotEmpty() || !style.isFullyLoaded) return
        guarded("not left out of the flight") {
            val layers = style.layers
            if (layers.none { sourceOf(it)?.startsWith("overview") == true }) return@guarded // no overview in this build: never an empty map
            away = layers.filter { sourceOf(it) in FlightLook.DETAIL_SOURCES }.map { it to it.minZoom }
            away.forEach { (l, _) -> l.minZoom = NEVER }
        }
    }

    /** The detailed map at once (a finger, another move, no animations); [keepAway] = only a running fade ends. */
    fun now(keepAway: Boolean = false) {
        unwatch()
        picture?.end()
        if (!keepAway) show()
    }

    private fun show() {
        val back = away
        away = emptyList()
        // a newer style or the map's end: these layers are gone in MapLibre, touching them would crash natively
        if (back.isNotEmpty() && style.isFullyLoaded) guarded("not back after the flight") { back.forEach { (l, min) -> l.minZoom = min } }
    }

    /** The flight arrived: the detailed map comes in softly; [soft] false = at once. */
    fun arrive(soft: Boolean) {
        unwatch()
        val p = picture
        if (away.isEmpty() || !soft || p == null) return now()
        p.lay { show(); p.fadeWhenDrawn() }
    }

    private inline fun guarded(what: String, block: () -> Unit) = try { block() } catch (e: Exception) {
        Problems.warn("map", "Detailed map $what", e)
    }

    private fun sourceOf(l: Layer): String? = when (l) {
        is FillLayer -> l.sourceId
        is LineLayer -> l.sourceId
        is SymbolLayer -> l.sourceId
        is HillshadeLayer -> l.sourceId
        is RasterLayer -> l.sourceId
        is CircleLayer -> l.sourceId
        is FillExtrusionLayer -> l.sourceId
        is HeatmapLayer -> l.sourceId
        else -> null
    }

    private companion object {
        /** Above every zoom of the map (18). */
        const val NEVER = 24f
    }
}
