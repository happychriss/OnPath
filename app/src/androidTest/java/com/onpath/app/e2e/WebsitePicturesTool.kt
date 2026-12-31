package com.onpath.app.e2e

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.MainActivity
import com.onpath.app.data.AppLanguage
import com.onpath.app.data.Geo
import com.onpath.app.data.LanguageChoice
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.RoutesTab
import com.onpath.app.e2e.suite.PreparedTourSteps
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.rides.RideDetector
import com.onpath.app.rides.RideView
import com.onpath.app.ui.EndAsk
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavText
import com.onpath.app.plansync.PlanSync
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanLinks
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.PlanSize
import com.onpath.app.ui.SettingsPage
import com.onpath.app.ui.TestPill
import com.onpath.app.ui.suggest.SuggestPhase
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_ok
import com.onpath.strings.live_share
import com.onpath.strings.nav_action_pause
import com.onpath.strings.multiday_maps_missing
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_keep_recording
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_add_as_stop
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_hint_first_point_question
import com.onpath.strings.plan_offline_pill
import com.onpath.strings.plan_search_hint
import com.onpath.strings.plan_start_here
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_unfinished_title
import com.onpath.strings.setup_continue
import com.onpath.strings.setup_loc_title
import com.onpath.strings.suggest_ui_from_here
import com.onpath.strings.suggest_ui_time_more
import com.onpath.strings.sync_pair
import org.junit.After
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * The website's phone pictures (docs/design/website-screens.md), taken on an emulator with the real TEST maps. A tool, not a test:
 * it checks nothing, runs in no suite (@OwnJob) and does not count as a test.
 * One method per flow group, each picture a step of its own; a step that fails leaves `fail-<step>` and the next one goes on.
 * The phone itself speaks the picture language and stands near Vellau (system locale, `adb emu geo fix`).
 * Arguments: `pics_lang` = de | en, `pics` = steps to take, comma list (all when empty). Files: /sdcard/pics/<file>-<lang>.png.
 */
@OwnJob
@RunWith(AndroidJUnit4::class)
class WebsitePicturesTool : E2EBase() {
    /** Nothing granted: the first start shows its location page (A05). */
    override val permissions: TestRule = RuleChain.emptyRuleChain()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val lang: String by lazy { InstrumentationRegistry.getArguments().getString("pics_lang") ?: "de" }
    private val only: Set<String> by lazy { InstrumentationRegistry.getArguments().getString("pics").orEmpty().split(',', '+').filter { it.isNotBlank() }.toSet() }
    private val n by lazy { NewcomerSteps(hands, VELLAU) }
    private val p by lazy { PreparedTourSteps(hands, n, "pics") }
    private val db get() = TourDb.get(ctx)

    private fun <T> read(f: (AppViewModel) -> T): T = hands.read(f)
    private fun act(f: (AppViewModel) -> Unit) = scenario.onActivity { f(vm(it)) }
    private fun rec() = RecordingService.state.value
    private fun nav() = rec()?.nav

    // ------------------------------------------------------------------------------------------------ the groups

    /** A05, A06, D, I04, J, K01, N: at home in Plan, status bar 9:30. */
    @Test fun plan() {
        firstStart()
        step("D01") { camera(GeoPoint(46.6950, 11.1090), 13.8); pic("D01-handy-leerer-plan") }
        step("D03") {
            camera(GeoPoint(46.6975, 11.1090), 14.0)
            val (w, h) = mapSize()
            hold(w * 0.33f, h * 0.30f, takeAddMenu = false)
            waitUntil("the first point's menu") { read { it.placeAdd.firstPointMenu } != null }
            pic("D03-handy-karte-halten-hierhin")
        }
        step("D04") {
            if (read { it.placeAdd.firstPointMenu } == null) { val (w, h) = mapSize(); hold(w * 0.33f, h * 0.30f, takeAddMenu = false) }
            clickText(Txt.s(Res.string.plan_start_here))
            waitUntil("the start") { waypointCount() == 1 }
            pause(2_500, "the start settles on its way")
            pic("D04-handy-start-gesetzt")
        }
        step("D05") { openPlan(HIKE); size(PlanSize.COMPACT); pic("D05-handy-route-fertig-los-gehts") }
        step("D06") { openPlan(HIKE); size(PlanSize.MINI); pic("D06-handy-plan-wandern-t2") }
        step("D07") {
            openPlan(HIKE); size(PlanSize.COMPACT)
            clickText(read { it.planRoute.warningLineText() } ?: error("no hint line"))
            pic("D07-handy-hinweise-steil"); device.pressBack()
        }
        step("D08") { openPlan(HIKE); size(PlanSize.MINI); camera(GeoPoint(46.6985, 11.1105), 14.6); pic("D08-handy-t-band-t3") }
        step("D09") {
            openPlan(HIKE); size(PlanSize.MINI)
            val s = poi("Kienegg")
            hold(s.first, s.second, takeAddMenu = false)
            waitUntil("the place's menu") { read { it.placeMenus.mapOverlayOpen } }
            pic("D09-handy-ort-halten-als-zwischenstopp"); act { it.placeMenus.closeMapOverlays("picture taken") }
        }
        step("D12") {
            openPlan(HIKE); size(PlanSize.MINI)
            (findFresh(By.textContains(Txt.s(Res.string.plan_offline_pill)), 60_000) ?: findFresh(By.descContains(Txt.s(Res.string.plan_offline_pill)), 5_000)
                ?: error("no „${Txt.s(Res.string.plan_offline_pill)}“")).click()
            pic("D12-handy-ohne-netz-erklaert")
        }
        step("D10") { openPlan(HIKE.copy(sac = 1)); size(PlanSize.MINI); pic("D10-handy-erreichbar-ab-t2") }
        step("D11") { openPlan(WATERFALL); size(PlanSize.FULL); pic("D11-handy-punkteliste") }
        step("K01") { openPlan(RIDE); mapsHere(); size(PlanSize.COMPACT); fit(); pic("K01-handy-plan-ebike") }
        step("I04") {
            openPlan(HIKE)
            val line = read { it.route!!.points }
            newPlan()
            val f = File(ctx.cacheDir, "Vellau - Leiteralm.gpx")
            f.writeText("""<?xml version="1.0"?><gpx version="1.1" creator="GPX"><trk><name>Vellau - Leiteralm</name><type>hiking</type><trkseg>""" +
                line.joinToString("") { """<trkpt lat="${it.lat}" lon="${it.lon}"><ele>${it.ele ?: 900.0}</ele></trkpt>""" } + "</trkseg></trk></gpx>")
            act { it.importExport.importGpx(Uri.fromFile(f)) }
            pause(6_000, "the track is read and shown")
            pic("I04-handy-gpx-als-plan"); device.pressBack()
        }
        step("J02") {
            newPlan(); share("Gasthof Hochmuth\n39019 Dorf Tirol\nhttps://maps.google.com/?q=${INN.lat},${INN.lon}")
            waitUntil("the shared place's menu", 45_000) { read { it.placeMenus.poiMenu } != null }
            pause(3_000, "the map flies there"); pic("J02-handy-ort-aus-google")
        }
        step("J03") {
            if (read { it.placeMenus.poiMenu } == null) { share("Gasthof Hochmuth\n39019 Dorf Tirol\nhttps://maps.google.com/?q=${INN.lat},${INN.lon}"); waitUntil("the shared place's menu", 45_000) { read { it.placeMenus.poiMenu } != null } }
            clickText(Txt.s(Res.string.plan_go_here)); routed(2); size(PlanSize.MINI); fit(); pic("J03-handy-route-zum-ort")
        }
        step("N03") {
            newPlan(); search("Algund"); firstHit("Algund")
            waitUntil("the place's menu", 20_000) { read { it.placeMenus.poiMenu } != null }
            pause(3_000, "the map flies there"); pic("N03-handy-rundtour-von-hier")
        }
        step("N04") {
            if (read { it.placeMenus.poiMenu } == null) { newPlan(); search("Algund"); firstHit("Algund"); waitUntil("the place's menu", 20_000) { read { it.placeMenus.poiMenu } != null } }
            clickText(Txt.s(Res.string.suggest_ui_from_here))
            waitUntil("the wish") { read { it.suggest.wishOpen } }
            repeat(12) { if (read { (it.suggest.wish?.hours ?: 0.0) < 3.0 }) { findFresh(By.desc(Txt.s(Res.string.suggest_ui_time_more)), 5_000)!!.click(); pause(400, "the step counts") } }
            clickText(Txt.s(Res.string.common_ok))
            waitUntil("the cards", 6 * 60_000L, onTimeout = { "notes ${read { it.suggest.notes }}" }) { read { it.suggest.phase } == SuggestPhase.CARDS }
            pause(3_000, "the loop is drawn"); pic("N04-handy-rundtour-kartenreihe")
            device.pressBack()
        }
    }

    /** A02, C05–C09, E07, L02, L03, M04, M05, P18: settings, the browser, My tours; status bar 9:30. */
    @Test fun lists() {
        firstStart()
        step("A02") { page(SettingsPage.PHONE, "A02-handy-einrichten") }
        step("E07") { page(SettingsPage.NAVIGATION, "E07-einstellungen-hinweise-stimme") }
        step("P18-datenschutz") { page(SettingsPage.PRIVACY, "P18-datenschutz-taetigkeit") }
        step("save") {
            fun missing() = SAVED.filter { t -> db.listTours().none { it.name == t.title } }
            // a slow map download can outlast one save
            for (i in 1..4) for (t in missing()) runCatching { p.saveLinkPlan(t) }.onFailure {
                Log.i(TAG, "save again: ${t.title} ${it.message?.take(200)}"); raw("fail-save$i")
                device.pressBack(); pause(1_500, "a keyboard or a menu closes"); newPlan(); pause(20_000, "the maps load on")
            }
            check(missing().isEmpty()) { "not saved: ${missing().map { it.title }}" }
        }
        step("trip") {
            runCatching { p.saveLinkPlan(TRIP) }.onFailure { device.pressBack(); waitUntil("the day sheet closed", 15_000) { read { it.dayPick.ui == null } } }
            val id = db.listTours().first { it.name == TRIP.title }.id
            act { it.toursMapCount.load(id) } // "Load maps" in its row
        }
        step("L03") { page(SettingsPage.BACKUP, "L03-einstellungen-sicherung") }
        val mailbox = RundgangMailbox()
        val secret = ByteArray(PairCode.SECRET_BYTES) { (it * 7 + 3).toByte() }
        val keys = SyncKeys(secret)
        val browser = SyncLedger.empty()
        val web = SyncFormat.newDevice(ByteArray(8) { 8 })
        val no = java.util.concurrent.atomic.AtomicInteger()
        fun round() = SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (no.incrementAndGet() and 0x7f).toByte() } }).run(browser)
        step("C05") {
            openPlan(HIKE); size(PlanSize.MINI)
            PlanSync.mailboxForTests = { mailbox.box(it) }
            browser.hello(web, "Chrome", System.currentTimeMillis(), SyncItem.ROLE_BROWSER); round()
            p.openLink(PairCode.link(PlanLinks.LINK_BASE, secret))
            findFresh(By.textContains(keys.check.take(3)), 20_000) ?: error("no check digits")
            clickText(Txt.s(Res.string.sync_pair))
            waitUntil("paired", 30_000) { read { it.sync.state.value.paired } }
            pause(2_500, "the note on the map"); pic("C05-handy-verbunden")
        }
        step("C07") {
            browser.save(SyncFormat.newId(ByteArray(16) { (3 + it).toByte() }), PlanCode.encode(HIKE), if (lang == "de") "Wanderung zur Leiteralm" else "Hike to the Leiteralm", System.currentTimeMillis(), web); round()
            tours(); pause(30_000, "the browser's tour arrives"); pic("C07-handy-plan-aus-browser"); act { it.routes.open = false }
        }
        step("C08") { page(SettingsPage.SYNC, "C08-handy-trennen") }
        // the lists without a browser come last: by now the trip has its maps
        run { val done = CountDownLatch(1); act { it.sync.unpair { done.countDown() } }; done.await(10, TimeUnit.SECONDS) }
        newPlan()
        step("C09") { tours(); pic("C09-handy-meine-touren-browser-verbinden"); pic("M04-handy-reise-in-meine-touren"); act { it.routes.open = false } }
        step("M05") {
            val t = db.listTours().first { it.name == TRIP.title }
            tours(); act { it.dayPick.open(t.uuid) }
            waitUntil("the days", 30_000) { read { it.dayPick.ui?.rows?.size == 5 } }
            pause(45_000, "the days' numbers and the map picture come"); pic("M05-handy-reise-tage")
            device.pressBack(); pause(1_000, "back in My tours"); act { it.routes.open = false }
        }
        step("P18-entwurf") { openPlan(DRAFT); tours(); pic("P18-meine-touren-entwurf"); act { it.routes.open = false } }
        step("L02") {
            openPlan(HIKE)
            val part = read { it.route!!.points }.let { l -> val c = Geo.cumulative(l); l.filterIndexed { i, _ -> c[i] < 1_900 } }
            newPlan(); scenario.close()
            val t0 = System.currentTimeMillis() - 58 * 60_000L
            db.insertTour(TourKind.RECORDED, "Tour", Activity.HIKE.name, 2, 1_900.0, 270.0, 0.0, 55 * 60.0,
                listOf(part.mapIndexed { i, q -> TrackPoint(q.lat, q.lon, q.ele, t0 + i * 55 * 60_000L / part.size) }), state = "active")
            scenario = ActivityScenario.launch(MainActivity::class.java); waitForMap()
            findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 20_000) ?: error("no question")
            pic("L02-handy-unterbrochene-tour")
        }
    }

    /** E, F, G, H01, H02, H04: the hike in flight mode, the real status bar. */
    @Test fun walk() {
        firstStart(demo = false)
        openPlan(HIKE); mapsHere(); n.network(false); start()
        step("E01") { walkUntil { along() > 60 && turnM() in 80..130 }; pic("E01-handy-navigation-gesperrt") }
        step("F02") { toPlan(); search("Hochmuth"); pic("F02-handy-suche-einkehr-offline") }
        step("F03") {
            if (!read { it.searchFlow.searchOpen }) search("Hochmuth")
            device.pressBack(); firstHit("Gasthof Hochmuth")
            waitUntil("the inn's menu", 20_000) { read { it.placeMenus.poiMenu } != null }
            pause(3_000, "the map flies there"); pic("F03-handy-pin-karte-einkehr")
        }
        step("F04") {
            clickText(Txt.s(Res.string.plan_add_as_stop)); routed(3); size(PlanSize.MINI); fit()
            pic("F04-handy-neue-route-mit-einkehr"); pic("X01-handy-karte-einkehr", sheet = false)
        }
        step("F05") { act { it.tourSession.continueNavigation(force = true) }; pause(12_000, "the new route is followed"); walkUntil { turnM() in 50..90 }; pic("F05-handy-weiter-gehts") }
        step("E03") { walkUntil { turnM() in 10..40 }; pic("E03-handy-abzweigung-ankunft") }
        step("back") {
            toPlan(); act { it.planEdit.undoStep() }; waitUntil("without the inn", 10_000) { waypointCount() == 2 }; routed(2)
            act { it.tourSession.continueNavigation(force = true) }; pause(8_000, "the first route again")
        }
        step("G01") {
            val at = along() + 900; walkUntil(40 * 60_000L) { along() > at }
            val here = n.fix
            for (i in 1..45) { n.fix = GeoPoint(here.lat - i * 0.00003, here.lon + i * 0.00002); pause(1_000, "walking away from the route")
                if (i > 15 && nav()?.shownAlongM == null && !shown.contains("G01")) { shown += "G01"; pic("G01-handy-abseits-der-route") } }
        }
        step("G02") {
            waitUntil("the question", 120_000) { nav()?.prompt is NavPrompt.Question }
            pause(2_000, "the map shows both"); pic("G02-handy-neue-route-frage"); clickText(NavText.KEEP)
        }
        step("H01") {
            val line = nav()!!.line
            val near = line.minByOrNull { Geo.distance(it, n.fix) }!!
            val from = n.fix
            for (i in 1..60) { n.fix = GeoPoint(from.lat + (near.lat - from.lat) * i / 60, from.lon + (near.lon - from.lon) * i / 60); pause(1_000, "back to the route") }
            walkUntil(50 * 60_000L, mps = 3.0) { read { it.tour.arrivalAsk } }
            pause(1_500, "the sheet stands"); pic("H01-handy-angekommen")
        }
        step("H02") {
            if (along() < 500 && !read { it.tour.arrivalAsk }) walkUntil(50 * 60_000L, mps = 3.0) { read { it.tour.arrivalAsk } } // a round of its own
            clickText(Txt.s(Res.string.nav_keep_recording)); pause(2_000, "the sheet goes")
            val end = By.text(Txt.s(Res.string.nav_end_tour))
            for (i in 1..3) if (!device.hasObject(end)) { runCatching { holdButton(Txt.s(Res.string.nav_action_pause)) }; findFresh(end, 5_000) }
            clickText(Txt.s(Res.string.nav_end_tour))
            pause(1_500, "the sheet stands"); pic("H02-handy-tour-beenden")
        }
        step("H04") {
            clickText(Txt.s(Res.string.nav_save_recording)); waitUntil("saved", 30_000) { rec() == null }
            n.network(true); pause(15_000, "the tour's name settles")
            clickText(Txt.s(Res.string.routes_saved_open)); pause(8_000, "the row's map picture"); pic("H04-handy-gemacht-gerade-gespeichert")
            act { it.routes.open = false }
        }
        step("K02") {
            if (rec() != null) { act { it.tourEnd.endTourAndDelete() }; waitUntil("no tour", 20_000) { rec() == null }; n.network(true) }
            openPlan(RIDE); mapsHere(); n.fix = read { it.plan.points.first() }; pause(4_000, "the phone is at the station"); n.network(false); start()
            walkUntil(15 * 60_000L, mps = 5.5) { read { it.screenRest } && along() > 400 }
            pic("K02-handy-ruheanzeige")
        }
        step("E06") {
            act { it.tourEnd.endTourAndDelete() }; waitUntil("no tour", 20_000) { rec() == null }; n.network(true)
            openPlan(HIKE); mapsHere(); n.fix = read { it.plan.points.first() }; pause(4_000, "the phone is at the start"); n.network(false); start()
            walkUntil { along() > 60 }
            val end = By.text(Txt.s(Res.string.nav_end_tour))
            for (i in 1..3) if (!device.hasObject(end)) { runCatching { holdButton(Txt.s(Res.string.nav_action_pause)) }; findFresh(end, 5_000) }
            check(device.hasObject(end)) { "not paused" }; pause(1_500, "the pause stands"); pic("E06-handy-pause")
        }
    }

    /** O01–O03, O05, O06: sharing on the way; H03: a lift journey. */
    @Test fun share() {
        firstStart(demo = false)
        openPlan(HIKE); mapsHere(); start()
        val word = Txt.s(Res.string.live_share)
        step("O01") { walkUntil { along() > 40 }; pic("O01-handy-tour-bubble-teilen") }
        step("O02") {
            act { com.onpath.app.ui.LiveShares.of(it)!!.run { share(); if (askName) nameGiven("Anna") } }
            pause(9_000, "Android's share sheet opens"); pic("O02-handy-standort-teilen-link"); device.pressBack(); pause(1_500, "back in Navigate")
        }
        step("O03") { walkUntil { along() > 90 }; pic("O03-handy-teilen-aktiv") }
        step("O05") { n.network(false); walkUntil(16 * 60_000L, mps = 0.4) { com.onpath.app.ui.live.LiveSign.WAITING == read { com.onpath.app.ui.LiveShares.of(it)!!.sign } }; pic("O05-handy-wartet-auf-netz"); n.network(true) }
        step("O06") {
            pause(10_000, "the network is back"); act { com.onpath.app.ui.LiveShares.of(it)!!.stop() }; pause(3_000, "the sharing ends")
            act { it.settingsSlice.openSettingsOnTheWay() }; pause(2_000, "the page"); pic("O06-handy-teilen-beendet")
            device.pressBack(); Log.i(TAG, "shared as „$word“")
        }
        step("H03") {
            act { it.tourEnd.endTourAndDelete() }; waitUntil("no tour", 20_000) { rec() == null }; newPlan()
            n.fix = GeoPoint(LIFT_FROM.lat - 0.0008, LIFT_FROM.lon + 0.0030); pause(4_000, "a place beside the lift")
            act { it.tourSession.startNavigation(force = true, recordOnly = true) }; waitUntil("recording", 30_000) { rec() != null }
            pause(5_000, "the recording runs")
            // the test GPS has no height, and the ride check needs it: the same walk and lift as points with height
            val id = rec()!!.tourId
            val pts = ArrayList<TrackPoint>(); var t = System.currentTimeMillis() - 14 * 60_000L
            fun leg(a: GeoPoint, b: GeoPoint, eleA: Double, eleB: Double, mps: Double) {
                val steps = (Geo.distance(a, b) / mps / 2).toInt()
                for (i in 0..steps) { val f = i.toDouble() / steps; t += 2_000; pts += TrackPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f, eleA + (eleB - eleA) * f, t) }
            }
            val mid = GeoPoint(LIFT_FROM.lat - 0.0004, LIFT_FROM.lon + 0.0014)
            leg(n.fix, mid, 948.0, 957.0, 1.3); leg(mid, LIFT_FROM, 957.0, 965.0, 1.3)
            leg(LIFT_FROM, LIFT_TO, 965.0, 1_518.0, 3.0)
            leg(LIFT_TO, GeoPoint(LIFT_TO.lat + 0.0005, LIFT_TO.lon + 0.0006), 1_518.0, 1_522.0, 1.2)
            val segs = listOf<List<TrackPoint>>(pts)
            val sum = RideView.summary(segs, RideDetector.detect(segs, Activity.HIKE), onFoot = true) ?: error("no ride found")
            act { it.tour.endAsk = EndAsk.Rides(id, sum) }
            pause(2_500, "the sheet stands"); pic("H03-handy-liftfahrt-erkannt")
        }
    }

    // ------------------------------------------------------------------------------------------------ steps

    private val shown = mutableSetOf<String>()

    private fun step(name: String, block: () -> Unit) {
        if (only.isNotEmpty() && name !in only && name !in SETUP) return
        val t0 = System.currentTimeMillis()
        try {
            if (scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED) { scenario = ActivityScenario.launch(MainActivity::class.java); waitForMap() } // a Back left the app
            block(); Log.i(TAG, "PICSTEP $name ok ${(System.currentTimeMillis() - t0) / 1000} s")
        } catch (e: Throwable) {
            Log.i(TAG, "PICSTEP $name FAILED ${e.javaClass.simpleName} ${e.message?.take(700)?.replace('\n', ' ')}")
            runCatching { raw("fail-$name") }
            runCatching { act { it.placeMenus.closeMapOverlays("a picture step failed"); it.settingsSlice.showSettings = false; it.routes.open = false } }
        }
    }

    private fun raw(name: String) { device.executeShellCommand("mkdir -p /sdcard/pics"); device.executeShellCommand("screencap -p /sdcard/pics/$name-$lang.png") }

    /** The screen as it is once the map is drawn; [sheet] = false: only the open map matters (a crop later). */
    @Suppress("UNUSED_PARAMETER")
    private fun pic(file: String, sheet: Boolean = true) {
        val end = System.currentTimeMillis() + 120_000 // the pill „Umgebung lädt“ is gone
        while (System.currentTimeMillis() < end && device.hasObject(By.text(LOADING))) pause(2_000, "maps still load")
        pause(3_500, "the map and its signs are drawn, the sheet stands")
        if (onTheWay) { statusBar(null); pause(700, "the status bar is drawn") }
        raw(file)
        Log.i(TAG, "PIC $file-$lang")
    }

    /** The app's first start: its pages (A06, A05), the first map; no „Test“ pill, the language, the status bar at 9:30 ([demo]). */
    private fun firstStart(demo: Boolean = true) {
        AppLanguage.set(ctx, if (lang == "de") LanguageChoice.GERMAN else LanguageChoice.ENGLISH)
        ctx.filesDir.mkdirs(); File(ctx.filesDir, TestPill.HIDE).createNewFile()
        statusBar(if (demo) "0930" else null)
        n.freshStart()
        // a second round on the same phone: location is allowed already, no start pages
        if (findFresh(By.text(Txt.s(Res.string.plan_bar_go)), 30_000) != null) {
            pic("A06-handy-startseite")
            clickText(Txt.s(Res.string.plan_bar_go))
            findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000)
            pic("A05-handy-erster-start-erster-schritt")
            clickText(Txt.s(Res.string.setup_continue))
            n.permissionDialog("permission_allow_foreground_only_button", "dialog-allow")
            pause(2_000, "the guide goes on")
        }
        n.closeGuide()
        for (perm in listOf("POST_NOTIFICATIONS")) device.executeShellCommand("pm grant ${ctx.packageName} android.permission.$perm")
        waitUntil("the first map", 10 * 60_000L) { n.loadUi() == null && read { it.cells.installed.value.isNotEmpty() } }
        waitForMap()
    }

    /** A clean status bar at [time]; null = on the way: the real clock (it fits the arrival), no network. */
    private fun statusBar(time: String?) {
        onTheWay = time == null
        device.executeShellCommand("settings put global sysui_demo_allowed 1")
        val clock = time ?: java.text.SimpleDateFormat("HHmm", java.util.Locale.ROOT).format(java.util.Date())
        for (c in listOf("enter", "clock -e hhmm $clock", "network -e airplane hide -e mobile hide", if (time == null) "network -e wifi hide" else "network -e wifi show -e level 4 -e fully true",
            "status -e location hide", "battery -e level 100 -e plugged false", "notifications -e visible false"))
            device.executeShellCommand("am broadcast -a com.android.systemui.demo -e command $c")
    }
    private var onTheWay = false

    private fun camera(c: GeoPoint, zoom: Double) {
        act { it.map.followMe = false }
        onMap { m -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(c.lat, c.lon), zoom)) }
        pause(1_500, "the camera move lands")
    }

    /** The whole route in the open map, as the app's own button does. */
    private fun fit() { act { it.map.showWholeRoute() }; pause(2_500, "the camera moves") }

    private fun size(s: PlanSize) { act { it.planEdit.planSize = s }; pause(1_000, "the sheet stands"); fit() }

    private fun newPlan() {
        act { it.placeMenus.closeMapOverlays("a new picture"); it.placeMenus.removePin("a new picture"); it.searchFlow.searchOpen = false; if (it.plan.points.isNotEmpty()) it.planEdit.clearPlanKeptByTour() }
        waitUntil("an empty plan", 10_000) { waypointCount() == 0 }
    }

    private fun routed(points: Int) {
        waitUntil("the route of $points points", 4 * 60_000L) { read { v -> v.plan.points.size == points && !v.planRun.routing && v.route != null } }
        hands.waitNoLoadModal(4 * 60_000L)
        pause(1_500, "the camera settles")
    }

    private fun openPlan(plan: SharedPlan) {
        val same = read { v -> v.plan.points.size == plan.points.size && v.route != null && v.planRoute.sac == plan.sac && Geo.distance(v.plan.points.first(), plan.points.first()) < 60 && Geo.distance(v.plan.points.last(), plan.points.last()) < 60 }
        if (same) return
        newPlan()
        p.openLink(PlanLinks.link(plan.copy(title = null)))
        routed(plan.points.size)
    }

    /** Every map of the route is on the phone. */
    private fun mapsHere() = waitUntil("the route's maps", 6 * 60_000L) { !p.routeMapsMissing() }

    private fun page(page: SettingsPage, file: String) {
        act { it.settingsSlice.openSettings(page) }; pause(2_000, "the page"); pic(file)
        act { it.settingsSlice.showSettings = false }; pause(800, "back")
    }

    private fun tours() { act { it.routes.tab = RoutesTab.PLANNED; it.routesGo.openRoutes() }; pause(12_000, "the rows' map pictures are made")
        waitUntil("every tour has its maps", 8 * 60_000L) { !device.hasObject(By.textContains(Txt.s(Res.string.multiday_maps_missing))) }; pause(2_000, "the rows stand") }

    private fun share(text: String) = scenario.onActivity { a ->
        a.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The search page with [text]; the keyboard stays. */
    private fun search(text: String) {
        val any = Pattern.compile(listOf(Res.string.plan_hint_first_point_question, Res.string.plan_search_hint).joinToString("|") { Pattern.quote(Txt.s(it)) })
        (findFresh(By.desc(any), 5_000) ?: findFresh(By.text(any), 5_000))?.click() ?: act { it.searchFlow.searchOpen = true }
        val field = findFresh(By.clazz("android.widget.EditText"), 10_000) ?: error("no search field")
        field.text = text
        waitUntil("the search ended", 40_000) { read { v -> v.search.ui.let { it.query == text && !it.searching } } }
        pause(1_500, "the hits stand")
    }

    private fun firstHit(name: String) {
        // in English a place carries both names: "Algund - Lagundo"
        fun rows() = device.findObjects(By.textStartsWith(name)).filter { it.className != "android.widget.EditText" && (it.text == name || it.text.startsWith("$name - ")) }
        waitUntil("the hit „$name“", 15_000) { rows().isNotEmpty() }
        pause(1_000, "the list stands")
        val row = rows().minByOrNull { it.visibleBounds.top } ?: error("no hit „$name“")
        row.click(); pause(1_500, "the hit is taken")
    }

    /** The drawn sign of the place whose name holds [name]: its spot on the screen. */
    private fun poi(name: String): Pair<Float, Float> {
        var at: Pair<Float, Float>? = null
        waitUntil("the sign of $name", 20_000) {
            val done = CountDownLatch(1)
            scenario.onActivity { a ->
                val mv = mapView(a)!!
                val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
                mv.getMapAsync { m ->
                    val f = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, mv.width.toFloat(), mv.height * 0.6f)).firstOrNull { x ->
                        x.geometry() is org.maplibre.geojson.Point && x.properties()?.entrySet()?.any { e -> e.value.isJsonPrimitive && name in e.value.asString } == true }
                    (f?.geometry() as? org.maplibre.geojson.Point)?.let { g -> m.projection.toScreenLocation(LatLng(g.latitude(), g.longitude())).let { s -> at = (loc[0] + s.x) to (loc[1] + s.y) } }
                    done.countDown()
                }
            }
            done.await(5, TimeUnit.SECONDS); at != null
        }
        return at!!
    }

    // ------------------------------------------------------------------------------------------------ on the way

    private fun start() {
        n.feedGps()
        act { it.tourSession.startNavigation(force = true) }
        waitUntil("Navigate", 30_000) { read { it.tourSession.mode } == AppMode.NAVIGATE && nav() != null }
        pause(3_000, "the map turns to the walk")
    }

    private fun toPlan() { act { it.tourSession.switchToPlan() }; waitUntil("Plan during the tour", 10_000) { read { it.tourSession.mode } == AppMode.PLAN }; pause(2_000, "Plan's camera") }

    private fun along(): Double = nav()?.progressM ?: 0.0

    /** The metres of the green turn card – it is one spoken text ("In 190 m links"); a large number when it shows none. */
    private fun turnM(): Int {
        val m = Pattern.compile("\\D*(\\d+)[\\s\\u00a0\\u202f]*m\\b.*", Pattern.DOTALL)
        return runCatching {
            device.findObjects(By.desc(m)).filter { it.visibleBounds.top < device.displayHeight / 7 }.minByOrNull { it.visibleBounds.top }
                ?.contentDescription?.let { t -> m.matcher(t).takeIf { it.matches() }?.group(1)?.toInt() }
        }.getOrNull() ?: 9_999
    }

    /** Walks on along the followed line at [mps] until [until]. */
    private fun walkUntil(maxMs: Long = 12 * 60_000L, mps: Double = 2.0, until: () -> Boolean) {
        val end = System.currentTimeMillis() + maxMs
        var line = nav()!!.line
        var cum = Geo.cumulative(line)
        fun nearest(): Double = line.indices.filter { cum[it] >= along() - 150 }.minByOrNull { Geo.distance(line[it], n.fix) }?.let { cum[it] } ?: 0.0
        var d = nearest()
        var last = System.currentTimeMillis()
        while (!until()) {
            if (System.currentTimeMillis() > end) error("walked $maxMs ms, along ${along()}, turn ${turnM()} – ${state()}")
            nav()?.line?.let { if (it !== line && it != line) { line = it; cum = Geo.cumulative(it); d = nearest() } }
            val now = System.currentTimeMillis()
            d = minOf(cum.last(), d + mps * (now - last) / 1000.0); last = now
            n.fix = at(line, cum, d)
            pause(500, "walking")
        }
    }

    private fun at(line: List<GeoPoint>, cum: DoubleArray, d: Double): GeoPoint {
        val i = cum.indexOfLast { it <= d }.coerceIn(0, line.size - 2)
        val f = if (cum[i + 1] > cum[i]) ((d - cum[i]) / (cum[i + 1] - cum[i])).coerceIn(0.0, 1.0) else 0.0
        return GeoPoint(line[i].lat + (line[i + 1].lat - line[i].lat) * f, line[i].lon + (line[i + 1].lon - line[i].lon) * f)
    }

    private fun go(line: List<GeoPoint>, mps: Double) {
        val cum = Geo.cumulative(line)
        val t0 = System.currentTimeMillis()
        while (true) { val d = mps * (System.currentTimeMillis() - t0) / 1000.0; n.fix = at(line, cum, d); if (d >= cum.last()) return; pause(500, "on the way") }
    }

    @After fun tidy() {
        n.stopGps(); PlanSync.mailboxForTests = null
        runCatching { if (launched && rec() != null) act { it.tourEnd.endTourAndDelete() } }
        runCatching { n.network(true) }
    }

    private companion object {
        const val TAG = "WebsitePictures"
        val LOADING: Pattern = Pattern.compile(".*(lädt|[Ll]oading).*(MB|…|\\.\\.).*")
        val SETUP = setOf("save", "trip", "back")
        fun plan(code: String): SharedPlan = PlanCode.decode(code) ?: error("plan code")
        /** Vellau Korblift → Leiteralm, Hike T2. */
        val HIKE = plan("AQUCAvCBugSuzocBqhD8AgMCHQBWZWxsYXUgS29yYmxpZnQgKFRhbHN0YXRpb24pAgoBTGVpdGVyYWxt")
        val VELLAU = GeoPoint(46.6955, 11.1094)
        /** Partschins → Partschinser Wasserfall → Tablander Alm, Hike T2. */
        val WATERFALL = plan("AQUCA-DvuQSQl4cBhA-tJtYSug4AAgsAUGFydHNjaGlucwIYAVBhcnRzY2hpbnNlciBXYXNzZXJmYWxsAg4CVGFibGFuZGVyIEFsbQ")
        val WAAL = plan("AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU")
        /** The Meraner Höhenweg, a ring of ~94 km in 5 days; its first point is the Gasthof Hochmuth. */
        val RING = plan("AQUDDPiLugSE8YcBogbZH94K8yedLO898Q7VHK0ZuUWwL99M6GK6N7AHsFyWPLJgDOyUAauSAdlUAAABEU1lcmFuZXIgSMO2aGVud2VnAhEAR2FzdGhvZiBIb2NobXV0aAIKAUxlaXRlcmFsbQINAkhvY2hnYW5naGF1cwILA0dpZ2dlbGJlcmcCCgRIb2NoZm9yY2gCCwVVbnRlcnN0ZWxsAg4GS2F0aGFyaW5hYmVyZwIHB0Vpc2hvZgIRCFN0ZXR0aW5lciBIw7x0dGUCCQlQZmVsZGVycwIGClVsZmFzAhELR2FzdGhvZiBIb2NobXV0aA")
        val TRIP = RING.copy(title = "Meraner Höhenweg", days = 5)
        val INN: GeoPoint = RING.points.first()
        /** Meran station → Naturns station by e-bike. */
        val RIDE = SharedPlan(listOf(GeoPoint(46.6733, 11.1497), GeoPoint(46.6480, 11.0040)), Activity.EBIKE, 2, names = mapOf(1 to "Bahnhof Naturns"))
        val SAVED = listOf(RIDE.copy(title = "Etschradweg Meran – Naturns"), WATERFALL.copy(title = "Partschinser Wasserfall"), WAAL.copy(title = "Waalweg Algund"), HIKE.copy(title = "Vellau – Leiteralm"))
        val DRAFT = SharedPlan(listOf(GeoPoint(46.6817, 11.1236), GeoPoint(46.6712, 11.1600)), Activity.HIKE, 2, names = mapOf(0 to "Algund", 1 to "Meran"))
        /** The basket lift Vellau → Leiteralm. */
        val LIFT_FROM = GeoPoint(46.69560, 11.10935)
        val LIFT_TO = GeoPoint(46.70471, 11.10837)
    }
}
