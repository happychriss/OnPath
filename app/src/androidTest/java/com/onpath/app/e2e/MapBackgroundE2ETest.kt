package com.onpath.app.e2e

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.onpath.app.cells.AppCells
import com.onpath.app.cells.CellApi
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellStore
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.data.DataFiles
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_ok
import com.onpath.strings.maps_bg_areas_count
import com.onpath.strings.maps_sign_loading
import com.onpath.strings.maps_to_background
import com.onpath.strings.plan_maps_ask_title
import com.onpath.strings.setup_later
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler

/**
 * F-PLAN-33 end to end (Chriss 2026-11-30): a place whose map the server must build first → the wait window → „Im
 * Hintergrund laden“ → the window goes, the area loads on and is not dropped with the plan's point → the orange sign top
 * right → a tap shows the window with where it stands → „OK“ closes it, the sign stays. The map server is a fake in this process
 * (no map key needed): every area is being built.
 */
@RunWith(AndroidJUnit4::class)
class MapBackgroundE2ETest : E2EBase() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var before: Any? = null
    private val field by lazy { AppCells::class.java.getDeclaredField("instance").apply { isAccessible = true } }

    /** Answers the doorman's status / request calls: all areas "building", 14 minutes. */
    private class Fake(url: URL) : HttpURLConnection(url) {
        private val out = ByteArrayOutputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getOutputStream() = out
        override fun getResponseCode() = 200
        override fun getInputStream(): java.io.InputStream {
            asked.incrementAndGet()
            val ids = url.query?.substringAfter("ids=", "")?.substringBefore('&')?.split(',')?.filter { it.isNotEmpty() }
                ?: Regex("\\d+-\\d+-\\d+").findAll(out.toString("UTF-8")).map { it.value }.toList()
            val cells = JSONArray(ids.map { JSONObject().put("id", it).put("state", "building").put("step", "base").put("progress", 0.1).put("eta_s", 840) })
            return ByteArrayInputStream(JSONObject().put("cells", cells).put("poll_s", 5).toString().toByteArray())
        }
    }

    private fun fakeServer(): CellApi {
        // a protocol of its own: no other address of the app goes through it
        if (!factorySet) {
            URL.setURLStreamHandlerFactory { p -> if (p != "onpathfake") null else object : URLStreamHandler() {
                override fun openConnection(u: URL): URLConnection = Fake(u)
            } }
            factorySet = true
        }
        return CellApi("onpathfake://map/v1", "e2e-key-e2e-key", "0.0.0")
    }

    @After fun restore() { scope.cancel(); before?.let { field.set(AppCells, it) } }

    @Test fun hideSignTapOk() {
        launch(extraData = { dir ->
            // the tiny package says it covers the world (PMTiles v3 header, bounds at byte 102): only around Meran here
            java.io.RandomAccessFile(java.io.File(dir, "base.pmtiles"), "rw").use { f ->
                f.seek(102)
                val b = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (v in listOf(MERAN_LON - 2, MERAN_LAT - 2, MERAN_LON + 2, MERAN_LAT + 2)) b.putInt((v * 1e7).toInt())
                f.write(b.array())
            }
        }, beforeLaunch = {
            before = field.get(AppCells)
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            val net = object : NetworkStatus { override fun connected() = true; override fun unmetered() = true }
            field.set(AppCells, MapCells(CellStore(DataFiles(ctx).dir), fakeServer(), net, scope, "0.0.0").also { it.start() })
        })
        val sign = Txt.s(Res.string.maps_sign_loading) // its amount or „ …“ follows
        // far from the tiny package and the position: an area the server has to build
        val moscow = GeoPoint(55.7520, 37.6175)
        val area = CellId.at(moscow)!!
        fun areaState(): CellState { var s: CellState = CellState.None; scenario.onActivity { s = vm(it).cells.state(area) }; return s }
        scenario.onActivity { vm(it).searchFlow.flyToPlace(com.onpath.app.search.Place("e2e:moscow", "Moskau", "place", moscow.lat, moscow.lon, sub = "city")) }
        val button = device.wait(Until.findObject(By.text(Txt.s(Res.string.maps_to_background))), 20_000)
        // no detailed map there: the place from farther away, with coast and place names (FarView)
        var zoom = 0.0
        waitUntil("the found place from farther away", 5_000, { "zoom $zoom" }) {
            onMap { m -> zoom = m.cameraPosition.zoom }; kotlin.math.abs(zoom - com.onpath.app.domain.FarView.ZOOM) < 0.05
        }
        shot("window")
        assertNotNull("the wait window with its button – ${areaState()} ${state()}", button)
        // the search opened meanwhile (Chriss 2026-12-28, field): the window never lies over it, the area loads on, and after the search it is back
        scenario.onActivity { vm(it).searchFlow.openSearch() }
        assertTrue("no wait window over the open search", device.wait(Until.gone(By.text(Txt.s(Res.string.maps_to_background))), 5_000))
        assertNotNull("the search with its last row", device.wait(Until.findObject(By.textStartsWith("Google Maps")), 5_000))
        shot("search-open")
        val askedThen = asked.get()
        waitUntil("the map loads on behind the search", 15_000, { "server asked $askedThen → ${asked.get()}, ${areaState()}" }) { asked.get() > askedThen && areaState() is CellState.Building }
        assertTrue("still none", !device.hasObject(By.text(Txt.s(Res.string.maps_to_background))))
        scenario.onActivity { vm(it).searchFlow.closeSearch() }
        assertNotNull("after the search: the window again", device.wait(Until.findObject(By.text(Txt.s(Res.string.maps_to_background))), 5_000))
        // a large route's question (Chriss: „Doppelt?“) waits behind the window, comes after its „OK“ and asks once
        val ask = By.text(Txt.s(Res.string.plan_maps_ask_title))
        val far = (0..60).map { GeoPoint(50.5 - it * 0.045, 8.8 - it * 0.01) }
        scenario.onActivity { vm(it).mapData.routeComputed(far, null, far.last(), com.onpath.app.routing.Activity.HIKE) }
        scenario.onActivity { assertNotNull("the question is open", vm(it).mapData.routeAsk) }
        assertTrue("never beside the window", !device.wait(Until.hasObject(ask), 3_000))
        shot("question-waits")
        device.findObject(By.text(Txt.s(Res.string.maps_to_background))).click()
        assertTrue("the window goes", device.wait(Until.gone(By.text(Txt.s(Res.string.maps_to_background))), 5_000))
        assertTrue("now it asks", device.wait(Until.hasObject(ask), 5_000))
        shot("question")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the card ignores a press in its first half second (a person looks first)")
        device.findObject(By.text(Txt.s(Res.string.setup_later))).click()
        assertTrue("answered: gone", device.wait(Until.gone(ask), 5_000))
        val label = device.wait(Until.findObject(By.textStartsWith(sign)), 10_000)
        shot("sign")
        assertNotNull("the green sign top right – ${areaState()} ${state()}", label)
        assertTrue("loads on: ${areaState()}", areaState() is CellState.Building)

        label.click()
        val ok = device.wait(Until.findObject(By.text(Txt.s(Res.string.common_ok))), 5_000)
        shot("progress")
        assertNotNull("the window with where it stands", ok)
        // the notification counts the window's areas (Pixel 7, 2026-12-05: „0 of 13“ there, „4 of 17“ here)
        var window = ""; var note = ""
        waitUntil("the notification says the window's count", 10_000, { "window „$window“, notification „$note“" }) {
            scenario.onActivity { a -> window = vm(a).mapData.background.let { b -> b.windowUi(vm(a).cells.states.value, SystemClock.uptimeMillis())?.let { "${it.regionsDone}/${it.regions - it.failed}" } ?: "" } }
            note = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.app.NotificationManager::class.java)
                .activeNotifications.firstOrNull { it.id == com.onpath.app.cells.MapLoadService.NOTE_ID }?.notification?.extras
                ?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
            val (d, a) = window.split('/').takeIf { it.size == 2 } ?: return@waitUntil false
            note.substringBefore(" · ") == Txt.s(com.onpath.strings.Res.string.maps_bg_areas_count, d.toInt(), a.toInt()) // how much it is follows
        }
        android.util.Log.i("ONPATH_COUNT", "window $window, notification $note")
        // a switch of the mode closes the window; the sign is there in Navigate too and its tap opens the window there
        val okText = Txt.s(Res.string.common_ok)
        scenario.onActivity { vm(it).tourSession.enter(com.onpath.app.domain.AppMode.NAVIGATE) }
        assertTrue("Plan → Navigate closes the window", device.wait(Until.gone(By.text(okText)), 5_000))
        val navSign = device.wait(Until.findObject(By.textStartsWith(sign)), 5_000)
        assertNotNull("the sign in Navigate", navSign)
        navSign.click()
        assertNotNull("its tap opens the window in Navigate", device.wait(Until.findObject(By.text(okText)), 5_000))
        scenario.onActivity { vm(it).tourSession.enter(com.onpath.app.domain.AppMode.PLAN) }
        assertTrue("Navigate → Plan closes it", device.wait(Until.gone(By.text(okText)), 5_000))
        device.wait(Until.findObject(By.textStartsWith(sign)), 5_000)!!.click()
        device.wait(Until.findObject(By.text(okText)), 5_000)!!.click()
        assertTrue("OK closes it", device.wait(Until.gone(By.text(Txt.s(Res.string.common_ok))), 5_000))
        assertNotNull("the sign stays", device.wait(Until.findObject(By.textStartsWith(sign)), 5_000))
        // nothing of the search left: the map the user sent to the background is still theirs
        scenario.onActivity { vm(it).planEdit.clearPlan() }
        val end = SystemClock.uptimeMillis() + 12_000
        while (SystemClock.uptimeMillis() < end) { assertTrue("still loading: ${areaState()}", areaState() is CellState.Building); pause(1_000, "two server polls") }
        shot("still-loading")
        // the map leaves the area and comes back while the server still builds it: its window again (Chriss 2026-12-27)
        fun show(p: GeoPoint) = onMap { it.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(org.maplibre.android.geometry.LatLng(p.lat, p.lon), 11.0)) }
        show(GeoPoint(MERAN_LAT, MERAN_LON)); pause(2_000, "the map rests there")
        assertTrue("no window away from it", !device.hasObject(By.text(Txt.s(Res.string.maps_to_background))))
        show(moscow)
        assertNotNull("back: its window", device.wait(Until.findObject(By.text(Txt.s(Res.string.maps_to_background))), 10_000))
        pause(1_000, "the picture"); shot("back-again")
    }

    private companion object { var factorySet = false; val asked = java.util.concurrent.atomic.AtomicInteger() }
}
