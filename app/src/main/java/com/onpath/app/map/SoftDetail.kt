package com.onpath.app.map

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.ImageView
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
    /** Layer → its own lowest zoom, while they are away. */
    private var away: List<Pair<Layer, Float>> = emptyList()
    /** Ends the picture that lies over the map, if any. */
    private var endPicture: (() -> Unit)? = null
    private var watch: MapLibreMap.OnCameraMoveListener? = null

    /** A far flight starts: above [FlightLook.HIDE_BELOW_ZOOM] the overview goes on alone. */
    fun flightStarts() {
        now(keepAway = true)
        val l = MapLibreMap.OnCameraMoveListener { if (map.cameraPosition.zoom < FlightLook.HIDE_BELOW_ZOOM) { unwatch(); hide() } }
        watch = l
        map.addOnCameraMoveListener(l)
    }

    private fun unwatch() { watch?.let { map.removeOnCameraMoveListener(it) }; watch = null }

    private fun hide() {
        if (off) return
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
        endPicture?.invoke()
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
        val v = view
        if (away.isEmpty() || !soft || v == null || littleMemory(v.context)) return now()
        endPicture?.invoke()
        var picture: ImageView? = null
        var still: Bitmap? = null
        var idle: MapView.OnDidBecomeIdleListener? = null
        var over = false
        val end = {
            if (!over) {
                over = true
                unwatch()
                endPicture = null
                idle?.let { v.removeOnDidBecomeIdleListener(it) }
                picture?.let { it.animate().cancel(); v.removeView(it); it.setImageDrawable(null) }
                still?.recycle() // as large as the screen: freed now, not at the next garbage collection
                show()
            }
        }
        endPicture = end
        v.postDelayed({ if (picture == null) end() }, PICTURE_MS) // no picture came: the map must not stay without its details
        val failed = { e: Exception -> Problems.warn("map", "Detailed map not faded in, there at once", e); end() }
        try {
            map.snapshot { bitmap: Bitmap ->
                if (over) { bitmap.recycle(); return@snapshot }
                still = bitmap
                try { // called later by the map: the view may be gone, the style another one
                    val p = ImageView(v.context).apply {
                        setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_XY
                        importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    picture = p
                    v.addView(p, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    show()
                    follow(p)
                    var fading = false
                    val fade = { if (!fading && !over) { fading = true; p.animate().alpha(0f).setDuration(FlightLook.FADE_MS.toLong()).withEndAction { end() }.start() } }
                    val l = MapView.OnDidBecomeIdleListener { fade() }
                    idle = l
                    v.addOnDidBecomeIdleListener(l)
                    v.postDelayed({ fade() }, FlightLook.WAIT_MS.toLong())
                } catch (e: Exception) { failed(e) }
            }
        } catch (e: Exception) { failed(e) }
    }

    /** The app pans a little (room for the place's menu): the picture goes along; another zoom: it no longer fits. */
    private fun follow(picture: ImageView) {
        val at = map.cameraPosition.target ?: return
        val zoom = map.cameraPosition.zoom
        val from = map.projection.toScreenLocation(at)
        val l = MapLibreMap.OnCameraMoveListener {
            if (kotlin.math.abs(map.cameraPosition.zoom - zoom) > 0.01) now() else map.projection.toScreenLocation(at).let {
                picture.translationX = it.x - from.x; picture.translationY = it.y - from.y
            }
        }
        watch = l
        map.addOnCameraMoveListener(l)
    }

    /** A phone with little memory gets no picture as large as its screen: the detailed map is there at once. */
    private fun littleMemory(context: Context): Boolean {
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        return am.isLowRamDevice || am.memoryClass <= LITTLE_MB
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

    companion object {
        @Volatile var off = false
        /** Above every zoom of the map (18). */
        private const val NEVER = 24f
        const val PICTURE_MS = 500L
        /** [ActivityManager.getMemoryClass] (MB an app may use) of small phones; larger ones have 192 and more. */
        const val LITTLE_MB = 128
    }
}
