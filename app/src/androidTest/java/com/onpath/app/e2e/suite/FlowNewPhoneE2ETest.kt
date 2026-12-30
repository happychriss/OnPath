package com.onpath.app.e2e.suite

import com.onpath.app.e2e.NewcomerSteps
import com.onpath.app.e2e.PlanTapSteps
import org.junit.After
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/**
 * Flow 1 of the full suite – „Neues Handy, ich will einfach los“ (Chriss 2026-12-11, docs/team/full-suite.md): a fresh
 * install, the first map from the TEST map server and the zoom levels, the place search with its service down (local answers, nothing
 * goes out), wild taps (a goal without a way), a POI to Google
 * Maps and back and as a stop, a place shared from Google Maps, T1 vs a T2 path, a round trip from here, a point removed on
 * the way, the end. Places from tools/test/suite-config.properties (`-e cfg_flow1.…`). Emulator only: the first step wipes
 * the app's data ([NewcomerSteps.freshStart]); location is NOT granted beforehand – the person meets Android's dialog.
 */
class FlowNewPhoneE2ETest : SuiteFlow() {
    override val permissions: TestRule = RuleChain.emptyRuleChain()
    override val flow = "flow1"

    private val here by lazy { hands.cfgPoint("flow1.here") }
    private val n by lazy { NewcomerSteps(hands, here) }
    private val taps by lazy { PlanTapSteps(hands) }
    private val trail by lazy { TrailLevelSteps(hands) }
    private val tour by lazy { TourSteps(hands, n) }

    override fun steps() = listOf(
        step("first-start", "Nach der Installation: Standort erlauben, die erste Karte lädt, Welt → Region → Detail zeigen jeweils Karte") {
            n.freshStart()
            n.firstStartLocationAllowed()
            n.firstMapLoads(stallMs = 30_000L, expectedMs = cfgSeconds("flow1.first_map_s") * 1000)
            n.zoomLevelsDraw()
        },
        step("search-places", "Suche mit gestörtem Suchdienst: „Meran“ und „Bozen“ stehen als Ort oben, die Adresse „Laurinstraße 5“ auch; danach „Restaurant Olive Hilden“ oben") {
            SearchPlacesSteps(hands).townsAndRestaurantOnTop()
        },
        step("no-way", "Start in Meran, Ziel ohne Weg: das letzte Stück rot gestrichelt, die rote Zeile nennt das Ziel") {
            n.feedGps()
            taps.startByHold(here)
            taps.noWayGoal(hands.cfgPoint("flow1.noway_goal"), routeTimeoutMs = 6 * 60_000L, expectedMs = 130_000L)
        },
        step("google-maps", "POI → Google Maps → zurück, der POI als Stopp, ein aus Google Maps geteilter Ort landet in der Route") {
            if (taps.start == null) taps.start = taps.points().first()
            if (taps.goal == null) taps.goal = taps.points().last()
            val poi = taps.drawnPoiNear(here)
            taps.poiToGoogleMapsAndBack(poi)
            taps.poiAsStop(poi)
            taps.sharedPlaceIntoRoute(hands.cfgPoint("flow1.shared_place"))
            taps.nothingLost()
        },
        step("trail-level", "Wandern T1: ② auf dem T2-Weg wird nicht erreicht (rote Zeile), mit T2 wird der Weg genommen; gespeichert und wieder geöffnet gleich") {
            tour.newPlan()
            trail.setT1()
            trail.pointOnT2PathIsNotReached()
            trail.setT2TakesThePath()
            trail.saveAndReopenSame()
        },
        step("round-trip", "Neuer Plan, Rundtour von hier: ein Vorschlag mit Länge und Höhenprofil, „Los geht's“ startet die Tour") {
            n.feedGps()
            tour.roundTripFromHere(here)
        },
        step("remove-on-the-way", "Unterwegs einen Punkt voraus löschen: keine Frage, die Route geht von hier zum Rest, die Aufzeichnung läuft weiter") {
            tour.removePointOnTheWay()
        },
        step("end-save", "Tour beenden und speichern: gespeichert, kein Punkt verloren, kein Absturz, keine Warnung im Problem-Log") {
            tour.endAndSave()
        },
    )

    /** A step alone: the phone is where the flow is (the test GPS) before the app starts again. */
    override fun beforeAttach() = n.feedGps()

    @After fun stopGps() = n.stopGps()
}
