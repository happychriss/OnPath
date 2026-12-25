package com.onpath.app.e2e

import android.graphics.PointF
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.debug.Problems
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.poi.Poi
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.Place
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.PlanGps
import com.onpath.app.ui.PlanSize
import com.onpath.app.ui.plan.PlaceAddState
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng

/** SURVEY ONLY, never for main: pictures of what can lie over the map at the same time (Chriss 2026-12-25). */
@RunWith(AndroidJUnit4::class)
class OverlaySurveyE2ETest : E2EBase() {
    private fun sh(c: String) = device.executeShellCommand(c)
    private var cfg = ""
    private var n = 0
    @After fun resetScreen() { sh("settings put system font_scale 1.0"); sh("wm size reset"); sh("wm density reset") }

    private fun config(name: String, font: String, size: String?, dens: String?) {
        cfg = name; n = 0
        sh("settings put system font_scale $font")
        if (size != null) { sh("wm size $size"); sh("wm density $dens") }
    }
    private fun on(f: (AppViewModel) -> Unit) = scenario.onActivity { f(vm(it)) }

    private fun clean() = on { v ->
        v.placeMenus.closeMapOverlays("survey"); v.map.planGpsNote = null; v.notices.mapNote = null; v.notices.errorCard = null
        v.searchFlow.sharedUnsure = null; v.searchFlow.sharedLookup = false; v.placeAdd.holdMeasuring = null; v.searchFlow.searchMark = null
        v.activityCheckSlice.closeActivityCheck(); v.planEdit.planSize = PlanSize.MINI; v.selectedPoi = null; v.searchFlow.searchOpen = false
    }

    private fun pic(name: String, wait: Long = 900, set: (AppViewModel) -> Unit) {
        n++
        try {
            on(set); pause(wait, "the state is drawn"); shot("$cfg-%02d-$name".format(n))
        } catch (e: Throwable) { android.util.Log.e("SURVEY", "$cfg $name", e) }
    }

    /** The place on the map at a share of the screen. */
    private fun at(fx: Float, fy: Float): GeoPoint {
        val (w, h) = mapSize(); var p: LatLng? = null
        onMap { m -> p = m.projection.fromScreenLocation(PointF(w * fx, h * fy)) }
        return GeoPoint(p!!.latitude, p!!.longitude)
    }
    private fun mark(p: GeoPoint, name: String = "Hotel Seaview") = Place("s:1", name, "hotel", p.lat, p.lon)
    private fun hut(p: GeoPoint) = Poi("s:hut", "alpine_hut", "Meraner Hütte", p.lat, p.lon)

    private fun planStates() {
        on { v -> v.map.followMe = false }; pause(500, "still map")
        clean()
        val err = "The route could not be calculated. Try again, or move the last point."
        val c = at(0.45f, 0.35f); val right = at(0.80f, 0.45f); val low = at(0.45f, 0.62f); val high = at(0.45f, 0.17f)
        pic("empty") {}
        pic("gps-note") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
        pic("gps-note+box") { it.notices.errorCard = err }
        pic("gps-note+box+hold-menu") { it.placeAdd.firstPointMenu = c }
        clean()
        pic("gps-note+hold-menu-high") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION; it.placeAdd.firstPointMenu = high }
        clean()
        pic("gps-note+wait-pill") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION; it.searchFlow.sharedLookup = true }
        clean()
        pic("chip+gps-note") { it.searchFlow.searchMark = mark(high); it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
        clean()
        pic("chip+box") { it.searchFlow.searchMark = mark(high); it.notices.errorCard = err }
        clean()
        pic("chip+controls") { it.searchFlow.searchMark = mark(right, "Gasthaus zur alten Mühle") }
        clean()
        pic("chip+wait-pill") { it.searchFlow.searchMark = mark(c); it.searchFlow.sharedLookup = true }
        clean()
        pic("chip+menu") { it.searchFlow.searchMark = mark(c); it.placeAdd.firstPointMenu = at0(c, -0.0004) }
        clean()
        pic("menu-low") { it.placeAdd.firstPointMenu = low }
        clean()
        pic("menu-right") { it.placeAdd.firstPointMenu = right }
        clean()
        pic("pin-menu-high", 1500) { it.searchFlow.searchMark = mark(high); it.placeMenus.poiMenu = mark(high).toPoi() }
        pic("pin-menu+box", 1200) { it.notices.errorCard = err }
        pic("pin-menu+gps-note", 1200) { it.notices.errorCard = null; it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
        clean()
    }
    private fun at0(p: GeoPoint, d: Double) = GeoPoint(p.lat + d, p.lon)

    private fun routeStates() {
        clean()
        val err = "The route could not be calculated. Try again, or move the last point."
        val c = at(0.45f, 0.30f); val d = at(0.55f, 0.42f); val high = at(0.45f, 0.17f)
        on { v -> v.map.followMe = false; v.placeAdd.addPoiPoint(hut(c)); }
        pause(1500, "first"); on { v -> v.placeAdd.addPoiPoint(Poi("s:2", "restaurant", "Gasthaus Alpenrose", d.lat, d.lon)) }
        pause(4000, "the route"); clean()
        pic("route") {}
        for (s in listOf(PlanSize.COMPACT, PlanSize.FULL)) {
            pic("route-$s", 1500) { it.planEdit.planSize = s }
            pic("route-$s+gps-note") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
            pic("route-$s+box") { it.map.planGpsNote = null; it.notices.errorCard = err }
            pic("route-$s+map-note") { it.notices.errorCard = null; it.notices.mapNote = com.onpath.app.ui.Notice("Relief off – the map runs smoother", com.onpath.app.ui.NoticeKind.INFO) }
            pic("route-$s+point-menu", 1200) { it.notices.mapNote = null; it.placeMenus.openPointMenu(1) }
            pic("route-$s+wait-pill", 1500) { it.placeMenus.closeMapOverlays("s"); it.searchFlow.sharedLookup = true }
            clean()
        }
        pic("route+hold-add") { it.placeAdd.holdAddMenu = PlaceAddState.HoldAdd(d, PlaceAddMenu.menu(3, true, null), 30.0) }
        pic("route+hold-add+chip") { it.searchFlow.searchMark = mark(d) }
        clean()
        pic("route+offline-info") { it.offlineInfo = true }
        pic("route+suggest-wish", 1500) { it.offlineInfo = false; it.suggest.open(c, it.planRoute.activity, it.planRoute.sac) }
        on { it.suggest.cancelWish() }
        pic("route+search-page", 1500) { it.placeMenus.openPointMenu(1); it.searchFlow.openSearch() }
        clean()
    }

    private fun tourStates() {
        clean()
        val err = "The route could not be calculated. Try again, or move the last point."
        on { it.tourSession.startNavigation(force = true, recordOnly = true) }
        pause(6000, "the tour starts")
        pic("tour") {}
        pic("tour+box", 1500) { it.notices.errorCard = err }
        pic("tour+activity", 1500) { it.activityCheckSlice.openActivityCheck() }
        pic("tour+activity-no-box", 1500) { it.notices.errorCard = null }
        on { it.activityCheckSlice.closeActivityCheck(); it.tourSession.switchToPlan() }; pause(2500, "Plan")
        pic("tour-plan") {}
        val c = at(0.45f, 0.35f)
        pic("tour-plan+menu") { it.placeAdd.firstPointMenu = c }
        pic("tour-plan+menu+activity", 1500) { it.activityCheckSlice.openActivityCheck() }
        on { it.placeMenus.closeMapOverlays("s") }
        pic("tour-plan+activity+gps-note") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
        clean()
        on { it.tourEnd.endTourAndDelete() }; pause(3000, "ended")
    }

    private fun all(name: String, font: String, size: String?, dens: String?) {
        config(name, font, size, dens)
        launch()
        for ((what, f) in listOf<Pair<String, () -> Unit>>("plan" to ::planStates, "route" to ::routeStates, "tour" to ::tourStates))
            try { f() } catch (e: Throwable) { android.util.Log.e("SURVEY", "$name $what", e); Problems.warn("e2e", "survey $name $what", e); shot("$name-$what-broken") }
    }

    @Test fun a() = all("norm", "1.0", null, null)
    @Test fun b() = all("font2", "2.0", null, null)
    @Test fun c() = all("small", "1.0", "720x1280", "320")
    @Test fun d() = all("small13", "1.3", "720x1280", "320")

    /** No detailed map here: the overview pill / the first map card. */
    @Test fun e() = noMap("nomap", "1.0")
    @Test fun f() = noMap("nomap2", "2.0")
    private fun noMap(name: String, font: String) {
        config(name, font, null, null)
        try { launch(extraData = { dir ->
            val e = com.onpath.app.cells.PmTiles.gzip(ByteArray(0))
            com.onpath.app.cells.PmTiles.write(mapOf(Triple(0, 0, 0) to e, Triple(14, 0, 0) to e), java.io.File(dir, "base.pmtiles"))
        }) } catch (e: Throwable) { android.util.Log.e("SURVEY", "launch $name", e); shot("$name-launch") }
        pause(6000, "the overview hint")
        pic("start") {}
        on { it.map.followMe = false }
        val c = at(0.45f, 0.35f); val high = at(0.45f, 0.17f)
        pic("gps-note") { it.map.planGpsNote = PlanGps.Note.ROUTE_BACK_NO_POSITION }
        pic("menu") { it.map.planGpsNote = null; it.placeAdd.firstPointMenu = high }
        clean()
        pic("chip") { it.searchFlow.searchMark = mark(high) }
        clean()
        pic("wait-pill") { it.searchFlow.sharedLookup = true }
        clean()
        pic("box") { it.notices.errorCard = "The route could not be calculated." }
        clean()
        pic("full-sheet", 1500) { it.placeAdd.addPoiPoint(hut(c)); it.planEdit.planSize = PlanSize.FULL }
    }
}
