package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.MainActivity
import com.onpath.app.cells.CellId
import com.onpath.app.data.Geo
import com.onpath.app.data.Prefs
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.RouteDifference
import com.onpath.app.recording.DemoLocation
import com.onpath.app.recording.DemoPath
import com.onpath.app.routing.Activity
import com.onpath.app.routing.BRouterEngine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.domain.AppMode
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.QuestionViewDraft
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/** DRAFT: pictures for „the map shows the difference while the question is open“. Real map, demo place Meran. Never for main. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class QuestionViewDraftShots : E2EBase() {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val args get() = InstrumentationRegistry.getArguments()
    private fun log(s: String) { android.util.Log.i("QDRAFT", s) }
    private fun pts(s: String) = s.split("_").map { it.split(",").let { (a, b) -> GeoPoint(a.toDouble(), b.toDouble()) } }
    private fun <T> read(f: (AppViewModel) -> T): T { var r: Any? = null; scenario.onActivity { r = f(vm(it)) }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun onMain(b: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(b)
    private fun nav() = com.onpath.app.recording.RecordingService.state.value?.nav
    private fun at(p: GeoPoint) = onMain { DemoLocation.jumpTo(p.lat, p.lon, null, "draft") }

    private fun start(plan: List<GeoPoint>, a: Activity) {
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        Prefs(ctx).apply { setupWelcomeSeen = true; welcomePageSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES; activity = a; planWaypoints = plan }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        val seg = File(dataDir, "segments").apply { mkdirs() }
        if (!File(seg, "E10_N45.rd5").isFile) device.executeShellCommand("cp /data/local/tmp/E10_N45.rd5 ${seg.absolutePath}/E10_N45.rd5")
        val p = plan.firstOrNull() ?: GeoPoint(46.6702, 11.1600)
        gpsAt(p.lat, p.lon); at(p)
        wakeScreen(); dismissSystemDialogs()
        scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen(); waitForMap(); dismissSystemDialogs()
    }

    /** Which activity change changes the way how much. */
    @Test fun a_probe() {
        start(emptyList(), Activity.BIKE_TOURING)
        val e = BRouterEngine(ctx, File(dataDir, "segments"))
        val plans = args.getString("plans")!!.split(";", ":")
        for (p in plans) {
            val r = Activity.entries.associateWith { a -> e.route(pts(p), a, 2).points.takeIf { it.size > 2 } }
            for ((a, la) in r) for ((b, lb) in r) if (a != b && la != null && lb != null) {
                val d = RouteDifference.of(la, lb)
                log("PROBE $p $a>$b ${Geo.length(la).toInt()} ${Geo.length(lb).toInt()} differ ${d.fresh.map { Geo.length(it).toInt() }}")
            }
        }
    }

    /** The real detailed map of the areas along the plans. */
    @Test fun b_maps() {
        start(emptyList(), Activity.BIKE_TOURING)
        for (p in pts(args.getString("areas")!!)) {
            val id = CellId.at(p)!!
            fun there() = read { it.cells.hasDetailedMap(p) }
            if (!there()) scenario.onActivity { vm(it).mapData.loadArea(p) }
            val end = System.currentTimeMillis() + 180_000
            while (!there() && System.currentTimeMillis() < end) pause(2_000, "the area loads")
            log("AREA $p $id ${there()}")
        }
    }

    private fun shots(name: String) {
        pause(6_000, "map drawn"); shot("$name-today")
        for ((n, room) in listOf("draft" to 2.0, "draft-less" to 1.4)) {
            onMain { QuestionViewDraft.room = room; QuestionViewDraft.on = true }
            pause(7_000, "the camera moves, the map draws"); shot("$name-$n")
        }
        scenario.onActivity { vm(it).recState.value?.nav?.prompt?.let { q -> log("QUESTION $name ${(q as? NavPrompt.Question)?.extraM} zoom") } }
    }

    private fun tour(plan: List<GeoPoint>, a: Activity) {
        onMain { QuestionViewDraft.on = false }
        start(plan, a)
        waitUntil("routed", 90_000) { read { !it.planRun.routing && it.route != null } }
        pause(2_000, "snapped")
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate", 30_000) { read { it.tourSession.mode } == AppMode.NAVIGATE && nav() != null }
        waitUntil("on the route", 40_000) { nav()?.shownAlongM != null }
    }

    private fun ride(m: Double, speed: Double = 8.0, factor: Int = 5) {
        val line = nav()!!.line; val cum = Geo.cumulative(line)
        val part = line.filterIndexed { i, _ -> cum[i] <= m }
        onMain { DemoLocation.startRide(DemoPath.constant(part, speed)!!, "draft", factor) }
        waitUntil("ridden $m m", 120_000) { (nav()?.shownAlongM ?: 0.0) >= m * 0.8 }
        pause(4_000, "standing")
    }

    private fun end() { scenario.onActivity { vm(it).tourEnd.stopRecording() }; pause(3_000, "ended") }

    private fun switchCase(name: String) {
        val (p, from, to, ride) = args.getString(name)!!.split("|")
        tour(pts(p), Activity.valueOf(from))
        ride(ride.toDouble())
        scenario.onActivity { vm(it).activityCheckSlice.openActivityCheck() }
        pause(1_500, "sheet")
        scenario.onActivity { vm(it).activityCheckSlice.chooseActivity(Activity.valueOf(to)) }
        waitUntil("the question", 90_000) { nav()?.prompt is NavPrompt.Question }
        log("PIECES $name ${RouteDifference.of(nav()!!.line, (nav()!!.prompt as NavPrompt.Question).line).fresh.map { "${it.first().lat},${it.first().lon} ${Geo.length(it).toInt()} m" }}")
        shots(name); end()
    }

    @Test fun c_case1() = switchCase("case1")
    @Test fun d_case2() = switchCase("case2")

    @Test fun e_case3() {
        val (p, a, m, off) = args.getString("case3")!!.split("|")
        tour(pts(p), Activity.valueOf(a))
        val line = nav()!!.line; val cum = Geo.cumulative(line)
        val part = line.filterIndexed { i, _ -> cum[i] <= m.toDouble() }
        onMain { DemoLocation.startRide(DemoPath.constant(part + pts(off).map { if (it.lat < 1) GeoPoint(part.last().lat + it.lat, part.last().lon + it.lon) else it }, 5.0)!!, "draft off", 4) }
        waitUntil("the question", 180_000) { nav()?.prompt is NavPrompt.Question }
        shots("case3"); end()
    }
}
