package com.onpath.app.e2e.suite

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Format
import com.onpath.app.data.Tour
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.e2e.E2EBase
import com.onpath.app.e2e.NewcomerSteps
import com.onpath.app.plansync.RouteItems
import com.onpath.app.plansync.SyncFiles
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanLinks
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_save
import com.onpath.strings.maps_to_background
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_close_plan
import com.onpath.strings.plan_maps_all_here
import com.onpath.strings.plan_maps_not_all
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_menu_my_routes
import com.onpath.strings.plan_save_route
import com.onpath.strings.routes_overview_plan
import com.onpath.strings.routes_tab_done
import com.onpath.strings.routes_tab_planned
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_track_saved
import com.onpath.strings.routes_unfinished_continue
import com.onpath.strings.routes_unfinished_title
import com.onpath.strings.setup_continue
import com.onpath.strings.sync_pair
import java.io.File
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * A tour prepared in the browser and gone on the phone (flows 2 and 4 of the full suite, Chriss 2026-12-11): the phone's
 * side of the pairing link, the seed when no browser ran before (a real plan link opened as the camera opens it),
 * My tours by taps, „Los geht's“ as a person answers what comes (the map wait „Im Hintergrund laden“, the box „not all
 * maps“, the setup guide), the end by taps, the row's numbers, the plan sync's own items. Real taps; the view model and
 * the database only read, to wait and to check. The GPS from [n]'s feeder ([NewcomerSteps.fix]).
 */
class PreparedTourSteps(private val h: E2EBase.Hands, val n: NewcomerSteps, private val flow: String) {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    val db: TourDb get() = TourDb.get(ctx)
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T = h.read(f)
    private fun rec() = RecordingService.state.value

    /** What the start showed: the map wait's „Im Hintergrund laden“ tapped, the box „not all maps“ seen. */
    var tappedBackground = false; private set
    var sawWarning = false; private set
    /** The route's maps were not all on the phone when „Los geht's“ was tapped (asked as the start asks). */
    var missingAtGo = false; private set

    // ------------------------------------------------------------------------------------------------ the browser's side

    /**
     * The pairing link the browser shows as its QR code ([link], from the runner) opened as the camera opens it, „Connect“;
     * the check digits on the phone handed to the browser (logcat tag [HANDOFF]: `<flow> paired {"check":…}`).
     */
    fun pairWithBrowser(link: String) {
        val secret = PairCode.parse(link.substringAfter('#')) ?: red("not a pairing link: $link")
        val check = SyncKeys(secret).check
        openLink(link)
        if (h.findFresh(By.textContains(check.take(3)), 20_000) == null) { h.shot("$flow-pair-no-digits"); red("the check digits $check not shown after the pairing link – ${h.state()}") }
        h.clickText(Txt.s(Res.string.sync_pair))
        h.waitUntil("paired", 60_000) { read { it.sync.state.value.paired } }
        handoff("paired", "{\"check\":\"$check\"}")
        h.shot("$flow-paired")
    }

    /** A planned tour named [name] arrives (from the browser by the plan sync): My tours open, it polls every 15 s. */
    fun waitForTour(name: String, timeoutMs: Long): Tour {
        openMyTours(Res.string.routes_tab_planned)
        var t: Tour? = null
        h.waitUntil("„$name“ arrives from the browser", timeoutMs, { "tours: ${db.listTours().map { it.name }}" }) {
            t = db.listTours().firstOrNull { it.name == name && it.kind == TourKind.PLANNED }; t != null
        }
        return t!!
    }

    /** One line for the runner's hand-over files (`<out>/handoff/<prefix>-<what>.json`). */
    fun handoff(what: String, json: String) = Log.i(HANDOFF, "$flow $what $json")

    // ------------------------------------------------------------------------------------------------ the seed

    /**
     * No browser ran before: a fresh app at [home] (the person at home; its first map may load meanwhile), then the plan
     * link the browser would share opened as the camera opens it – the app's own link of [plan]. A plan without days lands
     * in the plan and is saved by taps (☰ → Save plan) as [SharedPlan.title], then closed; one with days is saved by the
     * app itself (a trip, its day sheet opens – closed again). Returns the saved tour.
     */
    fun seedByLink(home: GeoPoint, plan: SharedPlan): Tour {
        val name = plan.title ?: error("the seed plan needs a title")
        // the fresh start at home: its own steps at [home] (NewcomerSteps.freshStart puts the GPS at its own place)
        NewcomerSteps(h, home).apply { freshStart(); stopGps() }
        n.fix = home; n.feedGps()
        settle()
        val before = db.listTours().map { it.id }.toSet()
        saveLinkPlan(plan)
        val t = db.listTours().firstOrNull { it.id !in before && it.name == name && it.kind == TourKind.PLANNED }
            ?: red("the link's plan not saved as „$name“ – tours ${db.listTours().map { it.name }}")
        Log.i(TAG, "$flow seed: „$name“ saved from its plan link (${plan.points.size} points${plan.days?.let { ", $it days" } ?: ""})")
        return t
    }

    /**
     * The plan link of [plan] opened as the camera opens it; without days it lands in the plan and is saved by taps
     * (☰ → Save plan, the name [SharedPlan.title]) and closed; with days the app saves it as a trip itself (its day sheet
     * opens – closed again).
     */
    fun saveLinkPlan(plan: SharedPlan) {
        val name = plan.title ?: error("the plan needs a title")
        openLink(PlanLinks.link(plan))
        if (plan.days == null) {
            h.waitUntil("the link's plan is open and routed – ${h.state()}", 25_000L) {
                read { v -> v.plan.points.size == plan.points.size && !v.planRun.routing && v.route != null }
            }
            h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
            h.clickText(Txt.s(Res.string.plan_save_route))
            val field = h.findFresh(By.clazz("android.widget.EditText"), 5_000) ?: red("the name field of Save – ${h.state()}")
            field.text = name
            h.clickText(Txt.s(Res.string.common_save))
            h.waitUntil("„$name“ saved", 15_000) { read { !it.plan.unsaved && it.plan.savedName == name } }
            h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
            h.clickText(Txt.s(Res.string.plan_close_plan))
            h.waitUntil("the plan is closed", 10_000) { h.waypointCount() == 0 }
        } else {
            h.waitUntil("the trip of the link saved, its day sheet open", 20_000) { read { it.dayPick.ui != null } }
            h.device.pressBack()
            h.waitUntil("the day sheet closed", 15_000) { read { it.dayPick.ui == null } }
        }
    }

    /** What a fresh start may show first: the setup guide closed, a map wait put to the background. */
    fun settle() {
        if (read { it.setup.setupOpen }) n.closeGuide()
        // the phone's very first map has „Weiter“ on its window, every other map wait „Im Hintergrund laden“
        val button = By.text(Pattern.compile(listOf(Res.string.maps_to_background, Res.string.setup_continue).joinToString("|") { Pattern.quote(Txt.s(it)) }))
        h.findFresh(button, 3_000)?.let { it.click(); if (!h.goneFresh(button, 15_000)) red("the map wait's window stays – ${seenTexts()}") }
    }

    /** VIEW with [link] to OnPath, as the camera / a tapped link does (singleTask → onNewIntent of the running app). */
    fun openLink(link: String) {
        h.onActivity { a ->
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } // no pause: every caller waits for the link's own result (its plan, its day sheet, the check digits)
    }

    // ------------------------------------------------------------------------------------------------ My tours

    /** ☰ → My tours, on [tab] (null = as it opens). */
    fun openMyTours(tab: org.jetbrains.compose.resources.StringResource?) {
        // the box „Tour saved“ still open: its „In My tours ›“, as a person goes on from there
        if (!read { it.routes.open }) h.device.findObject(By.text(Txt.s(Res.string.routes_saved_open)))?.let { it.click(); h.waitUntil("My tours open", 10_000) { read { v -> v.routes.open } } }
        if (!read { it.routes.open }) {
            h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 10_000) ?: red("☰ not shown – ${seenTexts()}"))
            h.clickText(Txt.s(Res.string.plan_menu_my_routes))
            h.waitUntil("My tours open", 10_000) { read { it.routes.open } }
        }
        tab?.let { tab(it) }
    }

    /** A tab of My tours: its label, maybe with its count („Done 1“). */
    fun tab(label: org.jetbrains.compose.resources.StringResource) {
        val t = Pattern.compile("^" + Pattern.quote(Txt.s(label)) + "(\\s+\\d+)?$")
        (h.findFresh(By.text(t), 5_000) ?: h.findFresh(By.desc(Pattern.compile("^" + Pattern.quote(Txt.s(label)) + ".*")), 3_000)
            ?: red("the tab „${Txt.s(label)}“ not shown – ${seenTexts()}")).click()
        h.pause(600, "the tab changes")
    }

    /** My tours → Planned → the row [name] → „Plan“: the tour is the plan, routed. */
    fun openPlannedTour(name: String) {
        openMyTours(Res.string.routes_tab_planned)
        (h.findFresh(By.text(name), 15_000) ?: red("„$name“ not in My tours → Planned – ${seenTexts()}")).click()
        (h.findFresh(By.text(Txt.s(Res.string.routes_overview_plan)), 10_000) ?: red("the overview's „${Txt.s(Res.string.routes_overview_plan)}“ – ${seenTexts()}")).click()
        h.waitUntil("the tour is the plan, routed – ${h.state()}", 15_000L) { read { v -> v.plan.points.size >= 2 && !v.planRun.routing && v.route != null } }
    }

    /** The row of the saved tour [t] in My tours → Done shows its distance, its climb and its time (the spaces aside). */
    fun doneRowShowsNumbers(t: Tour) {
        openMyTours(Res.string.routes_tab_done)
        h.findFresh(By.text(t.name), 10_000) ?: red("„${t.name}“ not in My tours → Done – ${seenTexts()}")
        fun bare(s: String) = s.filterNot { it.isWhitespace() || it == ' ' || it == ' ' }
        val shown = bare(seenTexts().joinToString("") + h.device.findObjects(By.desc(Pattern.compile(".+"))).joinToString("") { runCatching { it.contentDescription }.getOrNull() ?: "" })
        val want = listOf(Format.distance(t.distanceM), "↑${Format.meters(t.ascentM)}", Format.duration(t.durationS))
        val missing = want.filter { bare(it) !in shown }
        if (missing.isNotEmpty()) { h.shot("$flow-done-row"); red("the row of „${t.name}“ in My tours → Done without $missing (want $want) – ${seenTexts()}") }
        h.shot("$flow-done-row")
    }

    // ------------------------------------------------------------------------------------------------ the tour

    /**
     * „Los geht's“ in the plan sheet, then as a person answers what comes until Navigate records: the map wait →
     * „Im Hintergrund laden“ ([tappedBackground]); the box „not all maps loaded“ ([sawWarning]) → its ⚠ „Los geht's“; all
     * maps came meanwhile → its „Los geht's“; the setup guide before a tour → answered as a newcomer.
     */
    fun goAsAPerson() {
        // opening a tour / a day: its maps load in a wait box over the plan („Preparing day 1“) – to the background first
        mapWaitToBackground(5_000)
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = h.findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: h.findFresh(By.desc(Pattern.compile(goWord)), 10_000)
            ?: red("„${Txt.s(Res.string.plan_bar_go)}“ not shown – ${h.state()}")
        missingAtGo = routeMapsMissing()
        go.click()
        val background = Txt.s(Res.string.maps_to_background)
        val notAll = Txt.s(Res.string.plan_maps_not_all)
        val allHere = Txt.s(Res.string.plan_maps_all_here)
        val end = System.currentTimeMillis() + 20_000L // measured ≤ 9 s from the tap to Navigate (runs 20261211-193212/-194151) × 2
        var taps = 0
        h.pause(1_500, "the guide, a box or Navigate comes after the tap")
        while (!(read { it.tourSession.mode == AppMode.NAVIGATE } && rec() != null)) {
            if (System.currentTimeMillis() > end) { h.shot("$flow-no-navigate"); red("no tour 20 s after „Los geht's“ – ${h.state()} – ${seenTexts()}") }
            val boxOpen = read { v -> v.tourSession.startBox != null }
            when {
                read { it.setup.setupOpen } -> n.answerGuideBeforeTour()
                h.device.findObject(By.text(background)) != null -> {
                    h.shot("$flow-map-wait"); tappedBackground = true
                    h.device.findObject(By.text(background))?.click(); h.pause(1_000, "the window goes")
                }
                h.device.findObject(By.text(allHere)) != null -> {
                    if (taps++ > 3) { h.shot("$flow-box-go-nothing"); red("„Los geht's“ in „$allHere“ starts nothing – ${h.state()}") }
                    h.device.findObjects(By.text(Txt.s(Res.string.plan_bar_go))).minByOrNull { it.visibleBounds.top }?.click()
                    h.pause(1_500, "the tour starts after the tap")
                }
                boxOpen -> {
                    // the box before the start: maps missing (its sentence, or the offline one) – ⚠ „Los geht's“ goes anyway
                    if (!sawWarning) { sawWarning = true; h.shot("$flow-start-warning"); Log.i(TAG, "$flow start box: ${seenTexts()}") }
                    if (taps++ > 3) { h.shot("$flow-box-go-nothing"); red("⚠ „Los geht's“ in the box „$notAll“ starts nothing – ${h.state()}") }
                    h.device.findObjects(By.text(Txt.s(Res.string.plan_bar_go))).minByOrNull { it.visibleBounds.top }?.click()
                    h.pause(1_500, "the tour starts after the tap")
                }
                else -> h.pause(500, "poll until Navigate")
            }
        }
        h.waitUntil("the route followed", 30_000) { rec()?.nav != null }
        Log.i(TAG, "$flow go: map wait to the background $tappedBackground, maps missing at the tap $missingAtGo, box „not all maps“ $sawWarning")
    }

    /**
     * Walks on along the followed route (else the plan's) from the point nearest the GPS fix, [metres] at ~2 m a second
     * (a brisk walk, below a ride's 12 km/h); [toEnd] = to the route's end.
     */
    fun walkOn(metres: Double, toEnd: Boolean = false) {
        n.feedGps()
        val line = rec()?.nav?.line ?: read { v -> v.route?.legs?.flatMap { it.points } }.orEmpty()
        if (line.size < 2) red("no route to walk – ${h.state()}")
        val cum = com.onpath.app.data.Geo.cumulative(line)
        val from = cum[line.indices.minByOrNull { com.onpath.app.data.Geo.distance(line[it], n.fix) }!!]
        val until = if (toEnd) cum.last() else minOf(cum.last(), from + metres)
        var d = from
        while (d <= until) {
            val i = cum.indexOfLast { it <= d }.coerceAtMost(line.size - 2)
            val f = if (cum[i + 1] > cum[i]) (d - cum[i]) / (cum[i + 1] - cum[i]) else 0.0
            n.fix = GeoPoint(line[i].lat + (line[i + 1].lat - line[i].lat) * f, line[i].lon + (line[i + 1].lon - line[i].lon) * f)
            d += 2.0
            h.pause(1_000, "walking pace: 2 m a second")
        }
        if (toEnd) n.fix = line.last()
        memo { it["lat"] = n.fix.lat.toString(); it["lon"] = n.fix.lon.toString() }
    }

    /**
     * A tour runs: as the earlier step left it, or – a step run alone in a new process – the box „Interrupted tour“ answered
     * with „Continue“, as a person does; then Navigate.
     */
    fun tourRuns() {
        n.feedGps()
        if (rec() == null) {
            h.findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 15_000)
                ?: red("no tour runs and no „${Txt.s(Res.string.routes_unfinished_title)}“ box – ${h.state()}")
            h.clickText(Txt.s(Res.string.routes_unfinished_continue))
            h.waitUntil("the tour runs again", 20_000) { rec() != null }
        }
        h.waitUntil("Navigate", 20_000) { read { it.tourSession.mode } == AppMode.NAVIGATE }
    }

    /** Where the last walk of this flow ended (the memo), else [or]. */
    fun lastPlace(or: GeoPoint): GeoPoint = memo().let { m -> m.getProperty("lat")?.let { GeoPoint(it.toDouble(), m.getProperty("lon").toDouble()) } ?: or }

    /** The map wait's „Im Hintergrund laden“ when it shows within [ms]: tapped ([tappedBackground]); rc = it showed. */
    fun mapWaitToBackground(ms: Long): Boolean {
        val b = h.findFresh(By.text(Txt.s(Res.string.maps_to_background)), ms) ?: return false
        h.shot("$flow-map-wait"); tappedBackground = true
        Log.i(TAG, "$flow map wait: ${seenTexts()}")
        b.click(); windowGone()
        return true
    }

    /** The map wait's window leaves the screen after „Im Hintergrund laden“ (was a fixed pause). */
    private fun windowGone() {
        if (!h.goneFresh(By.text(Txt.s(Res.string.maps_to_background)), 15_000)) red("the map wait's window stays after „${Txt.s(Res.string.maps_to_background)}“ – ${seenTexts()}")
    }

    /** The maps (map and ways) of the followed route are all on the phone – asked as the start asks it (fresh). */
    fun routeMapsMissing(): Boolean {
        val line = rec()?.nav?.line ?: read { it.route?.points } ?: return true
        val activity = read { it.planRoute.activity }
        var missing = true
        val done = CountDownLatch(1)
        h.onActivity { a -> h.vm(a).mapData.mapsMissing(line, activity, fresh = true) { m -> missing = m; done.countDown() } }
        done.await(60, TimeUnit.SECONDS)
        return missing
    }

    /**
     * During the tour: every map area under the followed route is on the phone – joined ([CellState.Ready] / installed) or
     * downloaded and waiting for the tour's end ([CellState.Downloaded]: the app joins maps loaded during a tour only after
     * it, so [routeMapsMissing] stays true until then). Null = done, else the areas still loading with their state.
     */
    fun routeMapsStillLoading(): String? {
        val line = rec()?.nav?.line ?: read { it.route?.points } ?: return "no route"
        val ids = line.mapNotNull { com.onpath.app.cells.CellId.at(it) }.toSet()
        val open = read { v ->
            val installed = v.cells.installed.value.map { it.id }.toSet()
            ids.mapNotNull { id ->
                val st = v.cells.states.value[id]?.takeIf { it != com.onpath.app.cells.CellState.None }
                    ?: if (id in installed) com.onpath.app.cells.CellState.Ready("") else com.onpath.app.cells.CellState.None
                if (st is com.onpath.app.cells.CellState.Ready || st == com.onpath.app.cells.CellState.Downloaded) null else "$id $st"
            }
        }
        return open.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /** The map draws: features rendered on the screen (not only the world overview). */
    fun mapDraws(): Int {
        var count = 0
        val done = CountDownLatch(1)
        h.onActivity { a -> h.mapView(a)!!.getMapAsync { m -> count = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, 10_000f, 10_000f)).size; done.countDown() } }
        done.await(10, TimeUnit.SECONDS)
        return count
    }

    /**
     * The end by taps: arrived → the box's „End tour“; else Stop held → „End tour“; then „End tour?“ → „Save tour“. Waits until
     * the tour is saved („Tour saved“); returns it as saved.
     */
    fun endAndSave(): Tour {
        val id = rec()?.tourId ?: red("no tour runs – ${h.state()}")
        if (read { it.tour.arrivalAsk }) {
            h.pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the box ignores a press in its first half second")
            h.clickText(Txt.s(Res.string.nav_end_tour))
        } else {
            h.holdButton(Txt.s(Res.string.nav_action_pause))
            (h.findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 10_000) ?: red("no „End tour“ after holding Stop – ${h.state()}")).click()
        }
        if (h.findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 8_000) != null) {
            h.pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second")
            h.clickText(Txt.s(Res.string.nav_save_recording))
        }
        h.waitUntil("the tour saved", 15_000, { seenTexts().toString() }) { rec() == null && db.getTour(id)?.state == "done" }
        h.findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000) ?: red("„${Txt.s(Res.string.routes_track_saved)}“ not shown – ${seenTexts()}")
        h.shot("$flow-saved")
        h.pause(2_000, "the name of the place settles")
        return db.getTour(id)!!
    }

    // ------------------------------------------------------------------------------------------------ the plan sync's side

    /**
     * Nothing recorded goes to the browser: no recorded tour counts as a sync item ([RouteItems.synced]), and the phone's
     * sync ledger holds no track and no item named like [recordings].
     */
    fun noRecordingInSync(recordings: List<Tour>) {
        val synced = db.listTours().filter { RouteItems.synced(it) && it.kind == TourKind.RECORDED }
        if (synced.isNotEmpty()) red("recorded tours counted as sync items: ${synced.map { it.name }}")
        val ledger = SyncFiles(File(ctx.filesDir, SyncFiles.DIR)).ledger()
        val items = ledger.plans() + ledger.tracks()
        val bad = items.filter { !it.deleted && (it.kind == SyncItem.TRACK || recordings.any { r -> r.name == it.title }) }
        if (bad.isNotEmpty()) red("the sync ledger holds a recording: ${bad.map { "${it.kind}:${it.title}" }}")
        Log.i(TAG, "$flow sync: ${items.size} items (${items.map { it.title }}), none of ${recordings.map { it.name }}")
    }

    fun seenTexts(): List<String> = h.device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }.take(30)

    // ------------------------------------------------------------------------------------------------ memo between processes

    private val memoFile get() = File(ctx.filesDir, "suite-$flow.properties")
    fun memo(): Properties = Properties().also { p -> if (memoFile.isFile) memoFile.inputStream().use { p.load(it) } }
    fun memo(change: (Properties) -> Unit) { val p = memo(); change(p); memoFile.outputStream().use { p.store(it, flow) } }

    private fun red(message: String): Nothing = throw AssertionError(message)

    companion object {
        const val TAG = "OnPathSuite"
        /** The runner's hand-over lines (tools/test/flow2.sh, flow4.sh). */
        const val HANDOFF = "ONPATH_HANDOFF"
    }
}
