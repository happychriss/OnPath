package com.onpath.app.e2e.suite

import androidx.test.uiautomator.By
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.data.LastActivity
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanReach
import com.onpath.app.ui.SacScale
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_save
import com.onpath.strings.plan_activity_chip_desc
import com.onpath.strings.plan_add_as_stop
import com.onpath.strings.plan_changed_not_saved
import com.onpath.strings.plan_close_plan
import com.onpath.strings.plan_make_destination
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_menu_my_routes
import com.onpath.strings.plan_reach_level
import com.onpath.strings.plan_reach_level_detour
import com.onpath.strings.plan_save_route
import com.onpath.strings.plan_saved_as
import com.onpath.strings.plan_start_here
import com.onpath.strings.routes_overview_plan
import com.onpath.strings.routes_sac_button_desc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng

/**
 * Scenario H6, the app side (Chriss 2026-12-11): hiking at T1, a point put on a T2 path is not reached – the route stays on
 * T1 ways and goes around, the point stays where it was put, and the red line says „② erst ab T2 erreichbar“ (with a detour:
 * „Umweg … notwendig, ② erst ab Wandern T2 erreichbar“, PlanGaps.reachText). T2 chosen → the path is taken, the red line
 * is gone, the saved tour counts as changed; saved and opened again → the same state.
 *
 * Places (tools/test/suite-config.properties): `flow1.t1_start` Vellau, `flow1.t2_point` Mutkopf (only a T2 path goes up –
 * the owner's Pixel case 2026-11-07), `flow1.t1_goal` Dorf Tirol. On E10_N45.rd5 (JVM, PlanResult + PlanReach + PlanDetour):
 * T1 22.5 km, ② 552 m short, reached from T2, 2.8 km detour; T2 16.4 km over the Mutkopf, no gap.
 *
 * Real taps / holds for the points, the activity sheet and Save / My tours; the view model is only read, to wait and check.
 */
class TrailLevelSteps(private val h: com.onpath.app.e2e.E2EBase.Hands) {
    private val start get() = h.cfgPoint("flow1.t1_start")
    private val t2 get() = h.cfgPoint("flow1.t2_point")
    private val goal get() = h.cfgPoint("flow1.t1_goal")

    /** The plan's name once [saveByTaps] saved it (null = not yet). */
    var name: String? = null
        private set
    /** Where the T2 point was put (the plan's point after the hold). */
    private var put: GeoPoint? = null

    // ------------------------------------------------------------------------------------------------ steps

    /** Activity chip → Hike → T1, as a person chooses it. */
    fun setT1() = chooseLevel(1)

    /**
     * A hold each, in a person's order: the start, ② on the T2 path, the goal beyond it: the route at T1
     * never comes near ② (it goes around), ② stays where it was put, and the red line in the sheet says T2 reaches it.
     */
    fun pointOnT2PathIsNotReached() {
        if (h.waypointCount() == 0) {
            holdAt(start)
            h.clickText(Txt.s(Res.string.plan_start_here))
            h.waitUntil("the start is set – ${h.state()}", 10_000) { h.waypointCount() == 1 }
        }
        assertEquals("T1 before the T2 point", 1 to Activity.HIKE, read { it.planRoute.sac to it.planRoute.activity })
        // ② on the T2 path, then the goal beyond it: each hold makes the plan's new goal, as a person plans it in order
        holdAt(t2)
        takeAddRow(Txt.s(Res.string.plan_make_destination))
        h.waitUntil("the point on the T2 path is in the plan – ${h.state()}", 10_000) { h.waypointCount() == 2 }
        put = read { it.plan.points[1] }
        assertTrue("② is the held point ($put, cfg $t2)", Geo.distance(put!!, t2) < 60)
        waitRouted("start → ② at T1")
        holdAt(goal)
        takeAddRow(Txt.s(Res.string.plan_make_destination))
        h.waitUntil("the goal is set – ${h.state()}", 10_000) { h.waypointCount() == 3 }
        val pts = read { it.plan.points.toList() }
        assertTrue("the goal is the plan's last point (${pts[2]}, cfg $goal) and ② stays second ($pts)",
            Geo.distance(pts[2], goal) < 60 && Geo.distance(pts[1], t2) < 60)
        waitRouted("the plan with ② at T1")
        val sign = PlanGaps.pointSign(1)
        var said: String? = null
        var want: String? = null
        // the place makes the T1 route go around (JVM: 2.8 km): the line first says „② only from T2“, then – once the
        // background detour check is done – „Umweg … notwendig, ② erst ab Wandern T2 erreichbar“; that final line is checked
        h.waitProgressing("the red line names the detour, ② and T2", { h.mapLoadProgress() to (said to read { it.planRecalc.detours() }.map { it.index to it.extraM.toInt() }) }, hardMs = 180_000, expectedMs = 90_000, onTimeout = { "last seen „$said“, reach ${read { it.planReach }?.fix}, detours ${read { it.planRecalc.detours() }.map { it.index to it.extraM.toInt() }}" }) {
            h.onActivity { a ->
                val v = h.vm(a)
                said = v.planGapText()
                val reach = v.planReach
                val detours = v.planRecalc.detours()
                want = if (reach?.index == 1 && reach.fix == PlanReach.Fix.Level(2) && detours.any { it.index == 1 }) expectedReach(detours, sign) else null
            }
            want != null && said == want
        }
        android.util.Log.i(SuiteFlow.TAG, "h6 red line at T1: $said")
        assertNotNull("„$said“ in the plan sheet", h.findFresh(By.text(said!!), 10_000))
        val now = read { it.plan.points.toList() }
        assertEquals("② stays where it was put (nothing moved silently)", put, now[1])
        val line = read { it.route!!.points.toList() }
        val near = line.minOf { Geo.distance(it, put!!) }
        assertTrue("the T1 route stays on T1 ways – it never reaches ② (closest %.0f m)".format(near), near >= PlanGaps.FAR_M)
        h.shot("h6-t1-not-reached")
    }

    /**
     * T2 chosen in the activity sheet: the path to ② is taken, the red line is gone, ② is still the point that was put, and
     * the saved tour counts as changed („“name” · changed, not saved“). Saves the T1 plan first when it was not saved yet.
     */
    fun setT2TakesThePath() {
        if (read { it.plan.savedName } == null) saveByTaps("H6 T1/T2 ${System.currentTimeMillis() % 100_000}")
        val n = name ?: read { it.plan.savedName }!!
        chooseLevel(2)
        waitRouted("the plan at T2")
        h.waitUntil("the red line is gone at T2", 60_000) { read { it.planGapText() } == null && read { it.planGaps.isEmpty() } }
        val line = read { it.route!!.points.toList() }
        val p = put ?: read { it.plan.points[1] }
        assertEquals("② stays where it was put", p, read { it.plan.points[1] })
        val near = line.minOf { Geo.distance(it, p) }
        assertTrue("the T2 route takes the path to ② (closest %.0f m)".format(near), near < PlanGaps.FAR_M)
        h.waitUntil("the tour counts as changed", 10_000) { read { it.plan.unsaved } }
        assertNotNull("„${Txt.s(Res.string.plan_changed_not_saved, n)}“ in the sheet",
            h.findFresh(By.text(Txt.s(Res.string.plan_changed_not_saved, n)), 10_000))
        h.shot("h6-t2-taken")
    }

    /** Save (☰ → Save plan), a new plan, My tours → the tour → Plan: the same points, T2, the same line, no red line. */
    fun saveAndReopenSame() {
        val n = name ?: read { it.plan.savedName } ?: "H6 T1/T2 ${System.currentTimeMillis() % 100_000}"
        saveByTaps(n)
        val pts = read { it.plan.points.toList() }
        val line = read { it.route!!.points.toList() }
        h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
        h.clickText(Txt.s(Res.string.plan_close_plan))
        h.waitUntil("the plan is closed – ${h.state()}", 10_000) { h.waypointCount() == 0 }
        h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
        h.clickText(Txt.s(Res.string.plan_menu_my_routes))
        val row = h.findFresh(By.text(n), 10_000)
        assertNotNull("„$n“ in My tours", row)
        row!!.click()
        val plan = h.findFresh(By.text(Txt.s(Res.string.routes_overview_plan)), 10_000)
        assertNotNull("the overview's „${Txt.s(Res.string.routes_overview_plan)}“", plan)
        plan!!.click()
        h.waitUntil("the tour is open again – ${h.state()}", 60_000) {
            read { v -> v.plan.points.size == pts.size && !v.planRun.routing && v.route != null }
        }
        assertEquals("the same points", pts, read { it.plan.points.toList() })
        assertEquals("Hike T2 again", Activity.HIKE to 2, read { it.planRoute.activity to it.planRoute.sac })
        assertEquals("the same line", line, read { it.route!!.points.toList() })
        h.waitUntil("no red line after opening", 30_000) { read { it.planGapText() } == null }
        assertTrue("saved, not changed", !read { it.plan.unsaved })
        assertNotNull("„${Txt.s(Res.string.plan_saved_as, n)}“ in the sheet", h.findFresh(By.text(Txt.s(Res.string.plan_saved_as, n)), 10_000))
        h.shot("h6-reopened")
    }

    // ------------------------------------------------------------------------------------------------ hands

    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: Result<T>? = null
        h.onActivity { a -> r = runCatching { f(h.vm(a)) } }
        return r!!.getOrThrow()
    }

    /** The red line of ② reached from T2 – with the detour the T1 route makes, when the app found one. */
    private fun expectedReach(detours: List<com.onpath.app.routing.PlanDetour>, sign: String): String =
        (detours.firstOrNull { it.index == 1 }
            ?.let { Txt.s(Res.string.plan_reach_level_detour, Format.distance(it.extraM), sign, LastActivity.name(Activity.HIKE, 2)) }
            ?: Txt.s(Res.string.plan_reach_level, sign, 2)).replaceFirstChar { it.uppercase() }

    /** The activity chip → Hike → T[level]; the sheet closes with the choice. */
    private fun chooseLevel(level: Int) {
        val chip = read { Txt.s(Res.string.plan_activity_chip_desc, LastActivity.chipText(it.planRoute.activity, it.planRoute.sac)) }
        val c = h.findFresh(By.desc(chip), 10_000)
        assertNotNull("the activity chip „$chip“ – ${h.seenDescriptions()}", c)
        h.quickTap(c)
        val hike = h.findFresh(By.text(Activity.HIKE.label), 10_000)
        assertNotNull("„${Activity.HIKE.label}“ in the activity sheet", hike)
        hike!!.click()
        val card = Txt.s(Res.string.routes_sac_button_desc, level, SacScale.of(level).name)
        val t = h.findFresh(By.desc(card), 10_000)
        assertNotNull("the card „$card“ – ${h.seenDescriptions()}", t)
        t!!.click()
        h.waitUntil("Hike T$level chosen – ${h.state()}", 10_000) { read { it.planRoute.activity == Activity.HIKE && it.planRoute.sac == level } }
        h.waitUntil("the activity sheet is closed", 5_000) { h.device.findObject(By.desc(card)) == null }
    }

    /** ☰ → Save plan → the name → Save; waits until it is saved. */
    private fun saveByTaps(n: String) {
        h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
        h.clickText(Txt.s(Res.string.plan_save_route))
        val field = h.findFresh(By.clazz("android.widget.EditText"), 5_000)
        assertNotNull("the name field of Save", field)
        field!!.text = n
        h.clickText(Txt.s(Res.string.common_save))
        h.waitUntil("„$n“ is saved – ${h.state()}", 15_000) { read { !it.plan.unsaved && it.plan.savedName == n } }
        name = n
    }

    /** A hold where [p] is: the map moved there (the open map above the sheet), then a finger rests on it. */
    private fun holdAt(p: GeoPoint) {
        h.onActivity { h.vm(it).map.followMe = false }
        h.onMap { m -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.0)) }
        h.pause(800, "the camera move lands")
        val (w, hh) = h.mapSize()
        h.onMap { m -> m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { s -> m.scrollBy(w * 0.5f - s.x, hh * 0.30f - s.y) } }
        h.pause(800, "the camera move lands")
        var at = 0f to 0f
        val done = java.util.concurrent.CountDownLatch(1)
        h.onActivity { a ->
            val mv = h.mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m -> m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { s -> at = (loc[0] + s.x) to (loc[1] + s.y) }; done.countDown() }
        }
        done.await(5, java.util.concurrent.TimeUnit.SECONDS)
        h.hold(at.first, at.second, takeAddMenu = false)
    }

    /** A hold beside a plan in doubt asks „Set as stop“ / „Set as destination“: take [row]; no menu = the app decided. */
    private fun takeAddRow(row: String) {
        if (read { it.placeAdd.holdAddMenu } == null) return
        val r = h.findFresh(By.text(row), 5_000)
        assertNotNull("„$row“ in the hold menu – ${h.state()}", r)
        r!!.click()
    }

    private fun waitRouted(what: String) =
        h.waitProgressing("$what is routed – ${h.state()}", { h.mapLoadProgress() to read { it.planRun.routing } }, hardMs = 180_000, expectedMs = 90_000) { read { v -> !v.planRun.routing && v.route != null && v.route!!.legs.none { it.straight && !it.noWay } } }
}
