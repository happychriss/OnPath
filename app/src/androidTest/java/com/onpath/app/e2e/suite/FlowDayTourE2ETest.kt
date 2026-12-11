package com.onpath.app.e2e.suite

import android.util.Log
import com.onpath.app.data.Geo
import com.onpath.app.data.TourKind
import com.onpath.app.e2e.NewcomerSteps
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.SharedPlan
import org.junit.After

/**
 * Flow 2 of the full suite – „Am Laptop vorbereitet, mit dem Handy unterwegs“ (Chriss 2026-12-11, docs/team/full-suite.md),
 * a day tour. Browser steps 1–4 and 7 are tools/test/suite/ablauf2-browser.mjs; these are the phone's:
 *  - `pair` (only when the runner passes the browser's pairing link, `-e cfg_flow2.pair_link`): the phone's side of step 4
 *  - 5 `open-and-go-background`: at the place the tour opened from My tours, „Los geht's“; the maps load, „Im Hintergrund
 *    laden“, the warning „not all maps“, going anyway; walking, the maps load on until all are there
 *  - 6 `offline-end-save`: airplane mode – map, route and navigation go on; End tour + Save; My tours shows distance, time
 *    and climb
 * Without the browser before it, step 5 seeds the tour itself ([PreparedTourSteps.seedByLink]): a fresh app at
 * `flow2.home` (the person at home), the planner's plan link of `flow2.start` → `flow2.goal` opened as the camera opens it
 * and saved as `flow2.tour_name`; then the person travels to the start (the GPS) – the maps there are not on the phone yet.
 */
class FlowDayTourE2ETest : SuiteFlow() {
    override val flow = "flow2"
    override val keepTestGps = true

    private val start by lazy { cfgPoint("flow2.start") }
    private val n by lazy { NewcomerSteps(hands, start) }
    private val p by lazy { PreparedTourSteps(hands, n, flow) }
    private val tourName by lazy { cfg("flow2.tour_name") }
    private fun rec() = RecordingService.state.value

    override fun steps() = listOfNotNull(
        hands.arg("cfg_flow2.pair_link")?.let { link ->
            step("pair", "Der QR-Link des Browsers am Handy geöffnet, „Verbinden“: verbunden, die Prüfziffern gleich", startsItself = true) {
                n.fix = cfgPoint("flow2.home"); n.feedGps()
                if (!launched) attach()
                p.settle()
                p.pairWithBrowser(link)
                // the day tour saved in the browser's step 3 arrives now – before Ablauf 4's browser pairs the phone anew
                p.waitForTour(tourName, cfgSeconds("flow2.tour_arrives_s") * 1000)
            }
        },
        step("open-and-go-background", "Am Ort: die Tour aus Meine Touren geöffnet, „Los geht's“; die Karten laden, „Im Hintergrund“, die Warnung erscheint, ich gehe los; die Karten laden weiter bis fertig", startsItself = true) {
            openAndGo()
        },
        step("offline-end-save", "Im Flugmodus gehen Karte, Route und Navigation weiter; Tour beenden und speichern; Meine Touren zeigt Strecke, Zeit und Höhenmeter") {
            offlineEndSave()
        },
        // browser step 7 pressed „Trennen“: the phone saves something new – nothing of it may reach the browser (its check)
        hands.arg("cfg_flow2.after_unpair")?.takeIf { it == "1" }?.let {
            step("after-unpair", "Nach dem Trennen speichert das Handy einen neuen Plan; im Browser kommt nichts an (prüft der Browser)", startsItself = true) {
                n.fix = p.lastPlace(start); n.feedGps()
                if (!launched) attach()
                p.settle()
                p.saveLinkPlan(SharedPlan(listOf(cfgPoint("flow2.goal"), start), Activity.HIKE, 2, title = cfg("flow2.after_unpair_name")))
                p.handoff("phone-after-unpair", "{}")
            }
        },
    )

    private fun openAndGo() {
        p.memo { it.clear() }
        val fromBrowser = hands.arg("cfg_flow2.pair_link") != null || hands.arg("cfg_flow2.from_browser") == "1"
        val tour = if (fromBrowser) {
            if (!launched) attach()
            p.waitForTour(tourName, cfgSeconds("flow2.tour_arrives_s") * 1000)
        } else {
            p.seedByLink(cfgPoint("flow2.home"), SharedPlan(listOf(start, cfgPoint("flow2.goal")), Activity.HIKE, 2, title = tourName))
        }
        // at the place: the tour's start – the person travelled there with the app closed and opens it there; the maps of
        // the place are not on the phone yet: they load („Im Hintergrund laden“)
        val at = tour.waypoints.firstOrNull()?.let { GeoPoint(it.lat, it.lon) } ?: start
        scenario.close()
        n.fix = at; n.feedGps()
        // the place for [beforeAttach] too: it put the GPS back to flow2.start (Meran) while the browser's tour lies in New
        // Zealand – the tour's first point was 18272 km away, every later fix a GPS jump, 0 m recorded (run 20261211-222729)
        p.memo { it["lat"] = at.lat.toString(); it["lon"] = at.lon.toString() }
        attach()
        p.mapWaitToBackground(30_000)
        p.openPlannedTour(tourName)
        hands.shot("flow2-5-tour-open")
        p.goAsAPerson()
        val tourId = rec()!!.tourId
        p.memo { it["tourId"] = tourId.toString() }
        // the warning comes when the route's maps are not all there at „Los geht's“ (Chriss 2026-11-29); all there = none
        if (p.missingAtGo && !p.sawWarning) throw AssertionError("maps of the route missing at „Los geht's“, but no warning „not all maps“ – the tour started silently")
        // the TEST server on a fast line: the maps may be there before a person taps (captain 2026-12-11: accepted) – said
        if (!p.missingAtGo) note("open-and-go-background", "Karten schon vor dem Tippen da: ${if (p.tappedBackground) "„Im Hintergrund“ getippt" else "kein Warte-Fenster"}, keine Warnung (Abweichung 2, angenommen)")
        hands.shot("flow2-5-navigate")
        // walking on while the maps load to the end
        p.walkOn(cfg("flow2.walk_m").toDouble())
        hands.waitProgressing("all maps of the route loaded while walking", { hands.mapLoadProgress() }, hardMs = 900_000L, expectedMs = cfgSeconds("flow2.maps_s") * 1000, onTimeout = { "recording ${rec()?.distanceM} m, still loading: ${p.routeMapsStillLoading()}" }) {
            p.routeMapsStillLoading() == null
        }
        if (rec()?.tourId != tourId) throw AssertionError("the recording did not go on in the same tour")
        // a walk that records nothing is red here, not a step later (run 20261211-222729: green with 0.0 m)
        val walked = cfg("flow2.walk_m").toDouble()
        if ((rec()?.distanceM ?: 0.0) < walked / 2) throw AssertionError("walked $walked m, recorded only ${rec()?.distanceM} m – ${hands.state()}")
        Log.i(PreparedTourSteps.TAG, "flow2 maps loaded while walking; recorded ${rec()?.distanceM} m")
        hands.shot("flow2-5-maps-loaded")
    }

    private fun offlineEndSave() {
        p.tourRuns()
        n.network(false)
        val d = rec()!!.distanceM
        val line = rec()!!.nav?.line ?: throw AssertionError("no route followed before airplane mode")
        p.walkOn(cfg("flow2.offline_walk_m").toDouble())
        hands.waitUntil("the recording counts on offline", 60_000, { "recording ${rec()?.distanceM} m, $d m before – ${hands.state()}" }) { (rec()?.distanceM ?: 0.0) > d + 50 }
        val nav = rec()?.nav ?: throw AssertionError("navigation stopped in airplane mode")
        if (nav.line.isEmpty() || Geo.distance(nav.line.last(), line.last()) > 50) throw AssertionError("the route changed offline: goal ${nav.line.lastOrNull()} vs ${line.last()}")
        if (nav.shownAlongM == null) throw AssertionError("navigation shows no position on the route offline – ${hands.state()}")
        val drawn = p.mapDraws()
        if (drawn < 50) throw AssertionError("the map draws $drawn features offline")
        hands.shot("flow2-6-offline")
        val saved = p.endAndSave()
        if (saved.kind != TourKind.RECORDED || saved.distanceM < 100) throw AssertionError("saved: ${saved.kind} ${saved.distanceM} m")
        p.doneRowShowsNumbers(saved)
        p.handoff("day-done", "{\"recording\":\"${saved.name.replace("\"", "\\\"")}\"}")
    }

    /** A line for the report beside the step's own (`<flow> <step> note | …` → „Hinweis“). */
    private fun note(step: String, text: String) = Log.i(TAG, "$flow $step note | $text")

    /** A step alone: the phone where the flow left it (the tour's start), the fake GPS on, before the app starts again. */
    override fun beforeAttach() { n.fix = p.lastPlace(start); n.feedGps() }

    @After fun back() { n.stopGps(); runCatching { n.network(true) } }
}
