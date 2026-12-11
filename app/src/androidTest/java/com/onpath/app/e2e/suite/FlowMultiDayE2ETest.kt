package com.onpath.app.e2e.suite

import android.util.Log
import androidx.test.uiautomator.By
import com.onpath.app.data.Geo
import com.onpath.app.data.TourKind
import com.onpath.app.e2e.NewcomerSteps
import com.onpath.app.plansync.RouteItems
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayRowText
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.SharedPlan
import com.onpath.app.ui.routes.DayPickUi
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.daypick_ridden
import com.onpath.strings.multiday_day_of
import com.onpath.strings.routes_tab_planned
import org.junit.After
import java.util.regex.Pattern

/**
 * Flow 4 of the full suite – „Zu Fuß von München nach Venedig“ (Chriss 2026-12-11, docs/team/full-suite.md), a multi-day
 * tour. Browser steps 1, 2 and 4 are tools/test/suite/ablauf4-browser.mjs; these are the phone's:
 *  - `pair` (only when the runner passes the browser's pairing link, `-e cfg_flow4.pair_link`): the phone's side of step 1
 *  - 3 `day-one`: the trip with all its days in My tours; Tag 1, „Los geht's“, the day's maps load in the background,
 *    walking the day to its overnight, the end: the recording shows distance, time and climb, the day is ticked (✓)
 *  - 4 `day-two-from-overnight`: the next morning Tag 2 starts at the overnight; walking a piece, nothing changed on the
 *    phone; the trip's plan is unchanged and no recording is among the plan sync's items (the browser checks its side)
 * Without the browser before it, step 3 seeds the trip itself ([PreparedTourSteps.seedByLink]): a fresh app at
 * `flow4.home`, then the planner's plan link of `flow4.points` with its days opened as the camera opens it – the app saves
 * a link with days as a trip. Its nights: every inner point an overnight, the point nearest `flow4.hotel_at` a hotel.
 */
class FlowMultiDayE2ETest : SuiteFlow() {
    override val flow = "flow4"
    override val keepTestGps = true

    private val points by lazy { cfg("flow4.points").split(';').map { it.trim().split(',').map { v -> v.trim().toDouble() } }.map { GeoPoint(it[0], it[1]) } }
    private val n by lazy { NewcomerSteps(hands, points.first()) }
    private val p by lazy { PreparedTourSteps(hands, n, flow) }
    private val tourName by lazy { cfg("flow4.tour_name") }
    private fun rec() = RecordingService.state.value
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T = hands.read(f)

    override fun steps() = listOfNotNull(
        hands.arg("cfg_flow4.pair_link")?.let { link ->
            step("pair", "Der QR-Link des Browsers am Handy geöffnet, „Verbinden“: verbunden, die Prüfziffern gleich", startsItself = true) {
                n.fix = cfgPoint("flow4.home"); n.feedGps()
                if (!launched) attach()
                p.settle()
                p.pairWithBrowser(link)
            }
        },
        step("day-one", "Die Tour erscheint mit allen Tagen; Tag 1, „Los geht's“, die Karten des Tages laden im Hintergrund, ich gehe und beende den Tag: Strecke, Zeit und Höhenmeter, der Tag ist abgehakt", startsItself = true) {
            dayOne()
        },
        step("day-two-from-overnight", "Am nächsten Morgen startet Tag 2 an der Übernachtung; ich ändere nichts, der Plan bleibt unverändert, keine Aufnahme geht in den Abgleich") {
            dayTwo()
        },
    )

    /** The trip the link would carry: every inner point an overnight, the one nearest `flow4.hotel_at` a hotel. */
    private fun seedPlan(): SharedPlan {
        val hotelAt = cfgPoint("flow4.hotel_at")
        val hotel = (1 until points.lastIndex).minByOrNull { Geo.distance(points[it], hotelAt) }!!
        val nights = (1 until points.lastIndex).associateWith { if (it == hotel) NightMark(Hotel(name = cfg("flow4.hotel_name"))) else NightMark.OVERNIGHT }
        return SharedPlan(points, Activity.HIKE, 2, title = tourName, days = points.size - 1, nights = nights)
    }

    private fun dayOne() {
        p.memo { it.clear() }
        val fromBrowser = hands.arg("cfg_flow4.pair_link") != null || hands.arg("cfg_flow4.from_browser") == "1"
        val trip = if (fromBrowser) {
            if (!launched) attach()
            p.waitForTour(tourName, cfgSeconds("flow4.tour_arrives_s") * 1000)
        } else p.seedByLink(cfgPoint("flow4.home"), seedPlan())
        val days = trip.days?.days ?: throw AssertionError("„$tourName“ arrived without days")
        hands.arg("cfg_flow4.tour_days")?.toIntOrNull()?.let { want ->
            if (days != want) throw AssertionError("„$tourName“ has $days days on the phone, the browser saved $want")
        }
        p.memo { it["trip"] = trip.uuid; it["plan"] = RouteItems.planOf(trip) ?: "" ; it["points"] = trip.waypoints.joinToString(";") { w -> "${w.lat},${w.lon}" } }
        // at München: the trip's start
        n.fix = trip.waypoints.first().let { GeoPoint(it.lat, it.lon) }; n.feedGps()
        val sheet = daySheet(trip.name)
        if (sheet.rows.size != days) throw AssertionError("the day sheet shows ${sheet.rows.size} days, the trip has $days")
        hands.findFresh(By.text(DayRowText.day(1)), 5_000) ?: throw AssertionError("„${DayRowText.day(1)}“ not in the day sheet – ${p.seenTexts()}")
        hands.shot("flow4-3-days")
        // day 1 is short (captain 2026-12-11): a day is ticked only when walked to its goal (MD-5) – the browser's trip sets
        // its first overnight after ≤ flow4.day1_max_m (handoff/ablauf4-tour.json day1M); a long day 1 is red, never 3 h walked
        val maxM = cfg("flow4.day1_max_m").toDouble()
        val sheetM = sheet.rows.first().distanceM.takeIf { sheet.rows.first().known }
        hands.arg("cfg_flow4.browser_day1_m")?.toDoubleOrNull()?.let { said ->
            if (said > maxM) throw AssertionError("the browser's trip has a day 1 of ${"%.1f".format(said / 1000)} km (handoff day1M) – it must end at an overnight after ≤ ${"%.1f".format(maxM / 1000)} km, so the phone can walk it to its goal (MD-5)")
        }
        if (sheetM != null && sheetM > maxM) throw AssertionError("day 1 of „$tourName“ is ${"%.1f".format(sheetM / 1000)} km in the day sheet – it must end at an overnight after ≤ ${"%.1f".format(maxM / 1000)} km (MD-5: a day is ticked only at its goal)")
        pickDay(1)
        val routedM = read { it.route?.distanceM } ?: 0.0
        if (routedM > maxM) throw AssertionError("day 1 of „$tourName“ is routed ${"%.1f".format(routedM / 1000)} km – it must end at an overnight after ≤ ${"%.1f".format(maxM / 1000)} km (MD-5: a day is ticked only at its goal)")
        p.goAsAPerson()
        Log.i(PreparedTourSteps.TAG, "flow4 day 1: maps of the day missing at the start ${p.sawWarning}, map wait to the background ${p.tappedBackground}")
        val tourId = rec()!!.tourId
        hands.shot("flow4-3-navigate")
        // the day's maps load in the background while walking
        p.walkOn(cfg("flow4.walk_m").toDouble())
        hands.waitProgressing("the day's maps all loaded in the background", { hands.mapLoadProgress() }, hardMs = 900_000L, expectedMs = cfgSeconds("flow4.maps_s") * 1000, onTimeout = { "still loading: ${p.routeMapsStillLoading()}" }) { p.routeMapsStillLoading() == null }
        // on to the overnight
        p.walkOn(0.0, toEnd = true)
        hands.waitUntil("arrived at the day's end", 15_000L, { hands.state() }) { read { it.tour.arrivalAsk } }
        if (rec()?.tourId != tourId) throw AssertionError("the day's recording did not go on in one tour")
        val saved = p.endAndSave()
        p.memo { it["rec1"] = saved.id.toString() }
        if (saved.kind != TourKind.RECORDED) throw AssertionError("the day saved as ${saved.kind}")
        p.doneRowShowsNumbers(saved)
        // the day ticked off in the trip's day sheet
        val after = daySheet(trip.name)
        if (after.rows.first().riddenMs == null) throw AssertionError("day 1 not ticked off (✓) – started ${after.rows.first().startedMs}, ${p.seenTexts()}")
        val tick = Txt.s(Res.string.daypick_ridden, "").trim()
        hands.findFresh(By.text(Pattern.compile("^" + Pattern.quote(tick) + ".*")), 5_000) ?: throw AssertionError("„$tick …“ not shown in the day sheet – ${p.seenTexts()}")
        hands.shot("flow4-3-ticked")
        hands.device.pressBack()
    }

    private fun dayTwo() {
        val m = p.memo()
        val uuid = m.getProperty("trip") ?: throw AssertionError("no trip of step day-one (run flow4 from its start)")
        val trip = p.db.listTours().firstOrNull { it.uuid == uuid } ?: throw AssertionError("the trip $uuid is gone")
        val sheet = daySheet(trip.name)
        if (sheet.next != 2) throw AssertionError("the next day is ${sheet.next}, not 2 – rows ${sheet.rows.map { "${it.n}: ✓${it.riddenMs != null}" }}")
        // the overnight: where day 1 ends in the sheet
        val night = sheet.rows.first().endPoint ?: trip.waypoints[1].let { GeoPoint(it.lat, it.lon) }
        n.fix = p.lastPlace(night); n.feedGps()
        pickDay(2)
        val first = read { it.plan.points.first() }
        if (Geo.distance(first, night) > 50.0) throw AssertionError("day 2 starts ${"%.0f".format(Geo.distance(first, night))} m from the overnight ($first vs $night)")
        val label = Txt.s(Res.string.multiday_day_of, "2", sheet.rows.size.toString())
        if (read { it.multiDay.dayLabel() } != label) throw AssertionError("the day is „${read { it.multiDay.dayLabel() }}“, not „$label“")
        hands.shot("flow4-4-day-two")
        p.goAsAPerson()
        hands.findFresh(By.textContains(label), 10_000) ?: hands.findFresh(By.descContains(label), 3_000)
            ?: throw AssertionError("Navigate does not say „$label“ – ${p.seenTexts()}")
        p.walkOn(cfg("flow4.day2_walk_m").toDouble())
        val saved = p.endAndSave()
        // nothing changed on the phone: the trip's points and its plan as the browser has it
        val now = p.db.getTour(trip.id) ?: throw AssertionError("the trip is gone after day 2")
        val pts = now.waypoints.joinToString(";") { w -> "${w.lat},${w.lon}" }
        if (pts != m.getProperty("points")) throw AssertionError("the trip's points changed: ${m.getProperty("points")} → $pts")
        if (!RouteItems.samePlan(RouteItems.planOf(now), m.getProperty("plan"))) throw AssertionError("the trip's plan code changed after the days")
        val recs = listOfNotNull(m.getProperty("rec1")?.toLongOrNull()?.let { p.db.getTour(it) }, saved)
        p.noRecordingInSync(recs)
        p.handoff("days-done", "{\"recordings\":[${recs.joinToString(",") { "\"" + it.name.replace("\"", "\\\"") + "\"" }}]}")
    }

    /** My tours → Planned → the trip's row: its day sheet, its days worked out. */
    private fun daySheet(name: String): DayPickUi {
        p.openMyTours(Res.string.routes_tab_planned)
        (hands.findFresh(By.text(name), 15_000) ?: throw AssertionError("„$name“ not in My tours → Planned – ${p.seenTexts()}")).click()
        hands.waitUntil("the trip's day sheet", 15_000, { p.seenTexts().toString() }) { read { it.dayPick.ui } != null }
        // drawn: the callers look for its rows by findFresh (was a fixed 1 s pause)
        return read { it.dayPick.ui }!!
    }

    /** „Tag [d]“ tapped in the open day sheet: that day is the plan, routed. */
    private fun pickDay(d: Int) {
        (hands.findFresh(By.text(DayRowText.day(d)), 8_000) ?: throw AssertionError("„${DayRowText.day(d)}“ not in the day sheet – ${p.seenTexts()}")).click()
        hands.waitUntil("day $d is the plan", 15_000, { "day ${read { it.multiDay.flow.day?.part }}, following ${read { it.multiDay.flow.following }} – ${hands.state()}" }) { read { it.multiDay.flow.following && it.multiDay.flow.day?.part?.first == d } }
        hands.waitUntil("day $d routed – ${hands.state()}", 15_000L) { read { v -> !v.planRun.routing && v.route != null && v.route!!.legs.size >= v.plan.points.size - 1 } }
    }

    /** A step alone: the phone where the flow left it, the fake GPS on, before the app starts again. */
    override fun beforeAttach() { n.fix = p.lastPlace(points.first()); n.feedGps() }

    @After fun back() { n.stopGps(); runCatching { n.network(true) } }
}
