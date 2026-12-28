package com.onpath.app.e2e

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.cells.*
import com.onpath.app.data.DataFiles
import com.onpath.app.routing.OfflineCorridor
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.MapBackground
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** REPRO ONLY: margin maps of the followed route finish loading during a tour. */
@RunWith(AndroidJUnit4::class)
class HeldSignRepro : E2EBase() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var before: Any? = null
    private var server: FakeDoorman? = null
    private val field by lazy { AppCells::class.java.getDeclaredField("instance").apply { isAccessible = true } }
    @After fun restore() { scope.cancel(); server?.close(); before?.let { field.set(AppCells, it) } }
    private fun log(s: String) = android.util.Log.i("HELDSIGN", s)

    @Test fun marginFinishesDuringTheTour() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val c = CellId.at(49.45, 11.08)!!
        val bb = c.bbox /* w s e n */; val line = listOf(GeoPoint(bb[3] - 0.03, bb[2] - 0.05), GeoPoint(bb[3] - 0.02, bb[2] - 0.03))
        val all = CellId.alongLine(line, OfflineCorridor.MAX_M)
        val root = File(ctx.cacheDir, "doorman").apply { deleteRecursively(); mkdirs() }
        val srv = FakeDoorman(root, buildPolls = 0).also { server = it }
        all.forEach { srv.publish(it, "2026-12-01") }
        all.filter { it != c }.forEach { srv.held[it.id] = "hour" to null }
        lateinit var mc: MapCells
        launch(extraData = { dir ->
            java.io.RandomAccessFile(File(dir, "base.pmtiles"), "rw").use { f ->
                f.seek(102)
                val b = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                for (v in listOf(MERAN_LON - 1, MERAN_LAT - 1, MERAN_LON + 1, MERAN_LAT + 1)) b.putInt((v * 1e7).toInt())
                f.write(b.array())
            }
        }, beforeLaunch = {
            before = field.get(AppCells)
            val net = object : NetworkStatus { override fun connected() = true; override fun unmetered() = true }
            mc = MapCells(CellStore(DataFiles(ctx).dir), CellApi(srv.url, srv.key, "9.9.9", 5000, 5000), net, scope, "9.9.9", pollDelayMs = { 1000L }, regionPackages = false).also { it.start() }
            field.set(AppCells, mc)
        })
        val t0 = SystemClock.uptimeMillis()
        fun look(what: String) = scenario.onActivity { a ->
            val v = vm(a); val r = v.offlineReady
            val here = mc.installed.value.map { it.id }.toSet()
            val sign = MapBackground.sign(v.mapData.background.areas, { mc.state(it) }, { it in here })
            log("$what +${(SystemClock.uptimeMillis() - t0) / 1000}s mode=${v.tourSession.mode} route=${r?.state}/${r?.loads} sign=$sign amount=${v.mapData.background.amount()?.signText} " +
                "window=${v.mapData.background.windowUi(mc.states.value, SystemClock.uptimeMillis()) != null} routing=${v.mapData.routingLoading} " +
                "states=${mc.states.value.values.groupingBy { it.javaClass.simpleName }.eachCount()} installed=${here.size}")
        }
        scenario.onActivity { vm(it).placeAdd.addPoint(line[0]); vm(it).placeAdd.addPoint(line[1]) }
        waitUntil("line's own area in the map", 90_000) { look("plan"); mc.state(c) is CellState.Ready }
        waitUntil("routed", 60_000) { var ok = false; scenario.onActivity { ok = !vm(it).planRun.routing && vm(it).route != null }; ok }
        pause(4_000, "settle"); look("before-start"); shot("held-1-plan")
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("tour", 20_000) { var ok = false; scenario.onActivity { ok = vm(it).tourSession.mode == com.onpath.app.domain.AppMode.NAVIGATE && vm(it).tourFollow.followLine != null }; ok }
        pause(4_000, "settle"); look("tour, margin still built"); shot("held-2-tour-loading")
        srv.held.clear()
        for (i in 1..18) { pause(10_000, "watch"); look("tour, margin released") }
        shot("held-3-tour-after-3min")
        mc.holdUpdates = false // what the tour's end does
        pause(12_000, "join"); look("hold off"); shot("held-4-joined")
    }
}
