package com.onpath.app.map

import android.app.ActivityManager
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.ImageView
import com.onpath.app.debug.Problems
import com.onpath.app.domain.FlightLook
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import kotlin.math.abs

/**
 * A still picture of the map, laid over it while the map changes below, then faded out: the end of a far flight
 * ([SoftDetail]) and a freshly loaded detailed map (MapHost). What changes the map ([lay]'s under) always runs, exactly
 * once, also when no picture comes or a finger ends it.
 */
internal class StillPicture(private val map: MapLibreMap, private val view: MapView) {
    private inner class Laid(var under: () -> Unit) {
        var image: ImageView? = null
        var still: Bitmap? = null
        var idle: MapView.OnDidBecomeIdleListener? = null
        var frame: MapView.OnDidFinishRenderingFrameListener? = null
        var frames = 0
        var watch: MapLibreMap.OnCameraMoveListener? = null
        /** Starts the fade; null until the change is made ([fadeWhenDrawn]). */
        var fade: (() -> Unit)? = null
        var changed = false
        var fading = false
        /** The app zoomed last (uptime): the map below is not where it will stay until this is a while ago. */
        var zoomedAt = 0L
        fun change() { if (!changed) { changed = true; under() } }
    }

    private var laid: Laid? = null

    /** A phone with little memory gets no picture as large as its screen: the change is there at once. */
    private val littleMemory by lazy { littleMemory(view.context) }

    /** Lays the picture, then runs [under]; one that still waits for its map stays and serves this change too. */
    fun lay(under: () -> Unit) {
        laid?.let { l ->
            if (l.image == null) { l.under = under; return }
            if (!l.fading) { under(); return }
            end()
        }
        if (littleMemory) { under(); return }
        val l = Laid(under)
        laid = l
        view.postDelayed({ if (laid === l && l.image == null) end() }, PICTURE_MS)
        view.postDelayed({ if (laid === l) end() }, MAX_MS) // the new map never came: the picture must not stay
        try {
            map.snapshot { bitmap ->
                if (laid !== l || l.image != null) { bitmap.recycle(); return@snapshot }
                l.still = bitmap
                try { // called later by the map: the view may be gone
                    val p = ImageView(view.context).apply {
                        setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_XY
                        importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    l.image = p
                    view.addView(p, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    follow(l, p)
                    l.change()
                } catch (e: Exception) { failed(l, e) }
            }
        } catch (e: Exception) { failed(l, e) }
    }

    /**
     * The change is made: the picture fades once the map has drawn it, at the latest after [FlightLook.WAIT_MS]. While the app
     * still zooms (the first map of a place: from the far view to the normal zoom) it waits – else it was gone before the
     * map was there, and the map jumped in.
     */
    fun fadeWhenDrawn() {
        val l = laid ?: return
        val p = l.image ?: return
        if (l.fade != null) return
        val fade = {
            if (laid === l && !l.fading) {
                l.fading = true
                p.animate().alpha(0f).setDuration(FlightLook.FADE_MS.toLong()).withEndAction { if (laid === l) end() }.start()
            }
        }
        l.fade = fade
        l.frame = MapView.OnDidFinishRenderingFrameListener { _, _, _ -> l.frames++ }.also { view.addOnDidFinishRenderingFrameListener(it) }
        l.idle = MapView.OnDidBecomeIdleListener {
            val at = l.frames
            view.postDelayed({ if (l.frames == at) fade() }, REST_MS)
        }.also { view.addOnDidBecomeIdleListener(it) }
        val since = SystemClock.uptimeMillis()
        fun late() {
            val left = maxOf(since, l.zoomedAt) + FlightLook.WAIT_MS - SystemClock.uptimeMillis()
            if (left <= 0) fade() else if (laid === l) view.postDelayed(::late, left)
        }
        late()
    }

    /** The map as it is, at once (a finger, another move, the map's end). */
    fun end() {
        val l = laid ?: return
        laid = null
        l.idle?.let { view.removeOnDidBecomeIdleListener(it) }
        l.frame?.let { view.removeOnDidFinishRenderingFrameListener(it) }
        l.watch?.let { map.removeOnCameraMoveListener(it) }
        l.image?.let { it.animate().cancel(); view.removeView(it); it.setImageDrawable(null) }
        l.still?.recycle() // as large as the screen: freed now, not at the next garbage collection
        l.change()
    }

    private fun failed(l: Laid, e: Exception) {
        Problems.warn("map", "Detailed map not faded in, there at once", e)
        if (laid === l) end()
    }

    /** The app moves the map (room for the place's menu): the picture goes along. A zoom (nearer once the map is there) is made below it: it stands still. */
    private fun follow(l: Laid, picture: ImageView) {
        val was = map.cameraPosition
        val at = was.target ?: return
        val from = map.projection.toScreenLocation(at)
        picture.pivotX = from.x
        picture.pivotY = from.y
        var zoom = was.zoom
        val w = MapLibreMap.OnCameraMoveListener {
            val now = map.cameraPosition
            if (abs(now.zoom - zoom) > 0.001) { zoom = now.zoom; l.zoomedAt = SystemClock.uptimeMillis() }
            if (abs(now.zoom - was.zoom) > 0.01) return@OnCameraMoveListener
            val p = map.projection.toScreenLocation(at)
            picture.translationX = p.x - from.x
            picture.translationY = p.y - from.y
            picture.rotation = (was.bearing - now.bearing).toFloat()
        }
        l.watch = w
        map.addOnCameraMoveListener(w)
    }

    companion object {
        const val PICTURE_MS = 500L
        /** The map is at rest when no frame follows an idle for this long: a new style is idle once before its tiles are asked for, a zoom between two steps. */
        private const val REST_MS = 150L
        /** [ActivityManager.getMemoryClass] (MB an app may use) of small phones; larger ones have 192 and more. */
        const val LITTLE_MB = 128

        /** A phone with little memory: no still picture, no region map past zoom 9 ([RegionView]). */
        internal fun littleMemory(context: android.content.Context): Boolean =
            context.getSystemService(ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass <= LITTLE_MB } == true
        const val MAX_MS = 6_000L
    }
}
