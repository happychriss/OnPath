package com.onpath.app.e2e

import android.graphics.Bitmap
import android.graphics.PointF
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.style.layers.PropertyFactory
import java.io.File
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/**
 * PROBE ONLY, never for main: does the relief show a pale line on the edges of the height tiles (z13)? Real heights of
 * the map area east of Meran, empty base map, only background + relief drawn. Each picture is kept for measuring; the
 * test logs "EDGE|…" lines and fails only when it could not measure.
 */
@RunWith(AndroidJUnit4::class)
class HillshadeEdgesProbe : E2EBase() {
    private val z13 = 8192.0
    private fun lonOf(x: Double) = x / z13 * 360 - 180
    private fun latOf(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / z13))))
    // the corner of four z13 tiles in the middle of the screen
    private val cx = 4351.0
    private val cy = 2890.0
    private val corner = LatLng(latOf(cy), lonOf(cx))

    private fun heights(dir: File) {
        val cell = "https://plan-test.onpath.earth/data/cells/f2/10/543/361"
        val version = JSONObject(URL("$cell/current.json").readText()).getString("version")
        val f = File(dir, "terrain.pmtiles")
        URL("$cell/$version/terrain.pmtiles").openStream().use { i -> f.outputStream().use { i.copyTo(it) } }
        Log.i(TAG, "EDGE|heights|$version|${f.length()}")
    }

    @Test fun reliefOnTileEdges() {
        val version = runCatching { Class.forName("org.maplibre.android.BuildConfig").getField("MAPLIBRE_VERSION_STRING").get(null) }
        Log.i(TAG, "EDGE|maplibre|${version.getOrElse { "not readable: $it" }}")
        launch(extraData = ::heights)
        scenario.onActivity { a -> vm(a).map.followMe = false; vm(a).planRoute.selectActivity(com.onpath.app.routing.Activity.BIKE_TOURING) }
        // the map tests' default place first, then the jump: the four tiles come in while the map is shown
        onMap { it.moveCamera(CameraUpdateFactory.newLatLngZoom(corner, 12.3)) }
        look("jump")
        onMap { it.moveCamera(CameraUpdateFactory.newLatLngZoom(corner, 10.2)) }
        pause(4_000, "the wide view's tiles")
        onMap { it.animateCamera(CameraUpdateFactory.newLatLngZoom(corner, 12.3), 2_500) }
        pause(3_000, "the zoom lands")
        look("zoomed-in")
        // the neighbours come in later: from one and a third tiles west, north of it, then to the corner (without the wide view's tiles)
        for ((dx, dy) in listOf(-1.3 to 0.0, -1.3 to -1.3, 0.0 to -1.6, 0.0 to 0.0)) {
            onMap { it.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(latOf(cy + dy), lonOf(cx + dx)), 12.3)) }
            pause(4_000, "the tiles of this step")
        }
        look("panned")
    }

    private fun look(name: String) {
        onMap { m ->
            m.style?.layers?.forEach { l ->
                if (!l.id.startsWith("hillshade") && l.id != "background") l.setProperties(PropertyFactory.visibility("none"))
            }
        }
        pause(9_000, "the height tiles load and the relief is drawn")
        var pic: Bitmap? = null
        val v = DoubleArray(3); val h = DoubleArray(3)
        val got = CountDownLatch(1)
        onMap { m ->
            fun at(x: Double, y: Double): PointF = m.projection.toScreenLocation(LatLng(latOf(y), lonOf(x)))
            // the tile edge, and two lines inside the tiles as a control (a quarter tile to each side)
            listOf(0.0, -0.25, 0.25).forEachIndexed { i, d -> v[i] = at(cx + d, cy).x.toDouble(); h[i] = at(cx, cy + d).y.toDouble() }
            m.snapshot { b -> pic = b; got.countDown() }
        }
        check(got.await(20, TimeUnit.SECONDS)) { "no picture of the map ($name)" }
        val b = pic!!
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        fun grey(x: Int, y: Int) = px[y * b.width + x].let { ((it shr 16 and 255) + (it shr 8 and 255) + (it and 255)) / 3.0 }
        /** Brightness on the line (4 px) against 10–13 px to both sides, along the whole line: mean, median, mean of the absolute values. */
        fun lift(across: Double, vertical: Boolean): String {
            val c = Math.round(across).toInt()
            val n = if (vertical) b.height else b.width
            val g = { o: Int, i: Int -> if (vertical) grey(c + o, i) else grey(i, c + o) }
            val d = (0 until n).map { i ->
                (-2..1).map { g(it, i) }.average() - ((-13..-10).map { g(it, i) }.average() + (10..13).map { g(it, i) }.average()) / 2
            }
            return "%.2f|%.2f|%.2f".format(java.util.Locale.US, d.average(), d.sorted()[d.size / 2], d.map { Math.abs(it) }.average())
        }
        Log.i(TAG, "EDGE|size|$name|${b.width}x${b.height}|v ${v.joinToString()}|h ${h.joinToString()}")
        for ((i, what) in listOf("edge", "control-", "control+").withIndex()) {
            Log.i(TAG, "EDGE|$name|vertical|$what|${lift(v[i], true)}")
            Log.i(TAG, "EDGE|$name|horizontal|$what|${lift(h[i], false)}")
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val f = File(ctx.getExternalFilesDir(null), "edges-$name.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        device.executeShellCommand("mkdir -p /sdcard/e2e")
        device.executeShellCommand("cp ${f.absolutePath} /sdcard/e2e/edges-$name.png")
        f.delete()
    }

    private companion object { const val TAG = "ONPATH_EDGES" }
}
