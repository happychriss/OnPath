package com.onpath.app.flows

import com.onpath.app.data.Geo
import com.onpath.app.domain.FromMe
import com.onpath.app.domain.MapGestures
import com.onpath.app.domain.NotRouted
import com.onpath.app.domain.PlanStatus
import com.onpath.app.domain.plan.RunCause
import com.onpath.app.navigation.TourSplit
import com.onpath.app.poi.Poi
import com.onpath.app.recording.GpsStatus
import com.onpath.app.recording.useNetworkFix
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Planner
import com.onpath.app.routing.RouteCancel
import com.onpath.app.search.Place
import com.onpath.app.testkit.OwnComposeSnapshot
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.RealLife
import com.onpath.app.ui.plan.AddRole
import com.onpath.app.ui.plan.HoldRouter
import com.onpath.app.ui.plan.PlaceAddHost
import com.onpath.app.ui.plan.PlaceAddSlice
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.app.ui.plan.PlanEditHost
import com.onpath.app.ui.plan.PlanEditSlice
import com.onpath.app.ui.plan.PlanRunHost
import com.onpath.app.ui.plan.PlanRunSlice
import com.onpath.app.ui.plan.PlanStore
import com.onpath.app.ui.plan.PointNames
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_searching_gps
import com.onpath.strings.plan_start_approx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Flow 2 of the test review 2026-12-05 („Tests auf das Wesentliche“ (b)): indoors, no GPS fix, the user sets a goal. The phone
 * has only the network's position ([com.onpath.app.testkit.NetworkOnlyLocation], ±200 m) – or none at all, or it comes later.
 * The user holds the empty map (the first-point menu „Als Start“ · „Als Ziel“) or picks a found place's „Als Ziel“. Checked is
 * only what he gets: **a route, or a clear sentence with a way on – never a grey „Als Ziel“ that waits for a GPS fix that does
 * not come indoors.** Field case 04.12. (owner's S10, 0.18.19, indoors, Wi-Fi position ±200 m): „Als Ziel“ was grey „GPS wird
 * gesucht…“, no way „from here to Benrath“; owner's card 04.12. 22:04: „Ja, mit WLAN-Position planen“ (board, ab9cdb53f).
 *
 * Real: the first-point menu's decision ([MapGestures.decide], [MapGestures.fromMeBlocked], [MapGestures.offersStartHere] –
 * what the menu row shows: enabled, or disabled with that line under it), the add itself ([PlaceAddSlice] on a real
 * [PlanEditSlice] / [PlanRunSlice] / [PlanDocument]), the network-fix rule of the tracker ([FromMe.network] over [useNetworkFix]) and the planner on
 * the real-life router ([RealLife]). Stand-in: the Android tracker's GPS status (LocationTracker.status, :app): no position or a
 * position older than 20 s → SEARCHING, worse than ±25 m → WEAK, else GOOD; the map polls it every second (MapScreen), so the
 * open menu reads the status of the moment. The start the menu and the add use is the tracker's one call
 * (LocationTracker.fromMeStart = [FromMe.start] over the published fix [Phone.shown] and the plan-only fix [Phone.planApprox]).
 * Made-up coordinates near Düsseldorf, none of the owner's places.
 */
class NoGpsFixFlowTest {
    @get:Rule val problems = ProblemsRule()
    @get:Rule val composeState = OwnComposeSnapshot()

    /** Where the phone really is (indoors) and the spot the user holds, ~1.6 km away. */
    private val home = GeoPoint(51.2000, 6.8000)
    private val goal = GeoPoint(51.2100, 6.8150)
    private val searching = Txt.s(Res.string.plan_searching_gps)

    /** The phone: its position as the tracker publishes it, its GPS status, and the plan slices. */
    private inner class Phone {
        val life = RealLife()
        val clock get() = life.clock
        /** The tracker's position (what the map's dot and `gpsPoint()` are): lat/lon, accuracy, when it came, its provider. */
        var shown: Shown? = null
        private var lastGpsMs = 0L
        private var lastGpsAcc = 0f

        init { clock.advance(3_600_000) } // an hour after boot: time 0 means "GPS never seen" in useNetworkFix

        inner class Shown(val p: GeoPoint, val accuracyM: Float, val atMs: Long, val provider: String)

        /** A Wi-Fi fix the tracker did not show (LocationTracker.planApprox): a plan start only, never the dot. */
        var planApprox: Shown? = null

        private fun seen(s: Shown?) = s?.let { FromMe.Seen(it.p, FromMe.Fix(it.provider, true, it.accuracyM, clock.now - it.atMs)) }

        /** The app's one call for menu and add (LocationTracker.fromMeStart, :app). */
        fun start(): FromMe.Start? = FromMe.start(status(), seen(shown), seen(planApprox))

        /** The network gives a position near [p] ([NetworkOnlyLocation]); the tracker routes it by its rule ([FromMe.network]). */
        fun network(p: GeoPoint, accuracyM: Float = 200f) {
            val f = life.location.at(p.lat, p.lon, accuracyM)
            check(!life.location.gpsFix)
            when (FromMe.network(lastGpsMs, clock.now, true, f.accuracyM, lastGpsAcc)) {
                FromMe.Route.PUBLISH -> { shown = Shown(p, f.accuracyM, f.atMs, "network"); planApprox = null }
                FromMe.Route.PLAN_ONLY -> planApprox = Shown(p, f.accuracyM, f.atMs, "network")
                FromMe.Route.DROP -> Unit
            }
        }

        /** A GPS fix (outdoors, before he went in). */
        fun gps(p: GeoPoint, accuracyM: Float = 8f) {
            lastGpsMs = clock.now; lastGpsAcc = accuracyM
            shown = Shown(p, accuracyM, clock.now, "gps"); planApprox = null
        }

        /** Stand-in for LocationTracker.status (:app). */
        fun status(): GpsStatus {
            val s = shown ?: return GpsStatus.SEARCHING
            val ageS = (clock.now - s.atMs) / 1000
            return when {
                ageS > 20 -> GpsStatus.SEARCHING
                s.accuracyM > 25f -> GpsStatus.WEAK
                else -> GpsStatus.GOOD
            }
        }

        // ---------------- the plan ----------------

        val plan = PlanDocument(object : PlanStore {
            override var points: List<GeoPoint> = emptyList(); override var pinned: Set<GeoPoint> = emptySet()
            override var savedName: String? = null; override var savedId: Long = -1L; override var savedPoints: List<GeoPoint>? = null
        })
        val causes = RunCause()
        /** How often the plan asked for a route run (the view model's recalc). */
        var recalcs = 0
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        lateinit var edit: PlanEditSlice
        val run: PlanRunSlice = PlanRunSlice(causes, object : PlanRunHost {
            override fun points() = plan.points.toList()
            override fun clearRoute() = Unit
            override fun noCorridor() = Unit
            override fun loadDeferredMaps(before: List<GeoPoint>) = Unit
            override fun recalc() { recalcs++ }
            override fun cancelRun(why: NotRouted) { edit.cancelRun(why) }
        })
        lateinit var add: PlaceAddSlice

        init {
            edit = PlanEditSlice(plan, run, causes, object : PlanEditHost {
                override fun cancelHoldMeasure(why: String) { add.cancelHoldMeasure(why) }
                override fun stopFollowingWhenMapTurns() = Unit
                override fun closePointMenu(why: String) = Unit
                override fun clearFirstPointMenu() { add.firstPointMenu = null }
                override fun clearHoldAddMenu() { add.holdAddMenu = null }
                override fun clearHighlight() = Unit
                override fun removePin(why: String) = Unit
                override fun menuAction(what: String): Int? = null
                override fun setRoutingSpot(spot: GeoPoint?) = Unit
                override fun loadMapsForNewPoints(before: List<GeoPoint>) = Unit
                override fun keepAsDraft(why: String) = Unit
                override fun routeLine(): List<GeoPoint>? = null
                override fun recalc() { recalcs++ }
                override fun restoreActivity(c: PlanStatus.Cause.ActivityChange) = Unit
                override fun planChanged() = Unit
                override fun myPosition(): GeoPoint? = shown?.p
                override fun touring() = false
                override fun following() = false
                override fun followIsTrack() = false
                override fun followsLine(line: List<GeoPoint>) = false
                override fun followFromPlan() = false
                override fun splitOf(before: List<GeoPoint>, after: List<GeoPoint>): TourSplit.Outcome? = null
                override fun sayNoDestination() = Unit
                override fun oneLeftGoesFromHere(before: List<GeoPoint>, mayEmpty: Boolean) = Unit
                override fun endGuidanceIfPlanEmpty() = Unit
                override fun clearFollow() = Unit
                override fun guidanceEndedByEmptyPlan() = Unit
                override fun stopName(p: GeoPoint): String? = null
                override suspend fun pointNames(): PointNames = PointNames { null }
                override var searchMark: Place? = null
            }, scope, Dispatchers.Unconfined)
            add = PlaceAddSlice(plan, edit, run, object : PlaceAddHost {
                override fun closeMapOverlays(why: String) { add.firstPointMenu = null; add.holdAddMenu = null }
                override fun openPointMenu(index: Int, via: String) = Unit
                override fun closePlaceCard() = Unit
                override fun planMode() = true
                override fun canEditMap() = true
                override fun activity() = Activity.HIKE
                override fun sac() = 2
                override fun routeLine(): List<GeoPoint>? = null
                override fun touring() = false
                override fun myPosition(): GeoPoint? = shown?.p
                override fun tourPassed(plan: List<GeoPoint>): Set<Int> = emptySet()
                override fun followLine(): List<GeoPoint>? = null
                override fun wayThereFrom(): GeoPoint? = null
                // the view model: tracker.fromMeStart() – the menus' rule
                override fun fromMeStart(): FromMe.Start? = start()
                override fun searchMark(): Place? = null
                override fun takePin(lat: Double, lon: Double): Place? = null
                override fun isCandidate(poi: Poi): Boolean = false
                override fun rememberPlaceName(p: GeoPoint, name: String) = Unit
                override fun rememberPoiKind(p: GeoPoint, kind: String?) = Unit
                override fun stopIndexAt(lat: Double, lon: Double): Int = plan.points.indexOfFirst { it.lat == lat && it.lon == lon }
                override fun routeIndexOf(place: Place): Int? = stopIndexAt(place.lat, place.lon).takeIf { it >= 0 }
            }, HoldRouter { a, b, act, level, cancel -> Planner(life.router, cancel).plan(listOf(a, b), act, level).distanceM },
                Dispatchers.Unconfined, scope)
        }

        // ---------------- what the user does and sees ----------------

        /** The first-point menu as drawn (MapOverlays.FirstPointMenu): „Als Ziel“ enabled or with its line, „Als Start“ shown. */
        inner class FirstMenu(val goalLine: String?, val startShown: Boolean) {
            val goalEnabled get() = goalLine == null
            override fun toString() = "„Als Ziel“ ${if (goalEnabled) "enabled" else "disabled: „$goalLine“"}, „Als Start“ ${if (startShown) "shown" else "not shown"}" +
                " (status ${status()}, position ${shown?.let { "±${it.accuracyM.toInt()} m, ${(clock.now - it.atMs) / 1000} s old" } ?: "none"}${planApprox?.let { ", plan-only Wi-Fi ±${it.accuracyM.toInt()} m, ${(clock.now - it.atMs) / 1000} s old" } ?: ""})"
        }

        /** The menu of the moment, while it is open (the map reads the status every second). */
        fun menu(): FirstMenu {
            assertNotNull("the first-point menu is open", add.firstPointMenu)
            return FirstMenu(MapGestures.fromMeBlockedAt(status(), start()), MapGestures.offersStartHere(touring = false))
        }

        /** He holds the empty map at [p]: what the gesture decides, then the menu opens. */
        fun hold(p: GeoPoint) {
            val a = MapGestures.decide(editable = true, press = MapGestures.Press.HOLD, menuOpen = add.firstPointMenu != null,
                marker = -1, poi = false, planEmpty = plan.points.isEmpty())
            when (a) {
                MapGestures.Action.FirstPointMenu -> add.openFirstPointMenu(p)
                MapGestures.Action.AddPoint -> add.holdOnMap(p, 30.0)
                else -> error("a hold on the empty map did $a")
            }
        }

        /** He taps „Als Ziel“ – only an enabled row does something. */
        fun tapGoal(m: FirstMenu) { if (m.goalEnabled) add.routeFromMyLocation(add.firstPointMenu!!) }

        /** He taps „Als Start“. */
        fun tapStart() { add.startHere(add.firstPointMenu!!) }

        /** The route run the plan asked for (the view model's recalc → the planner on the router); null = no run / no plan. */
        fun route(): PlannedRoute? {
            if (recalcs == 0 || plan.points.size < 2) return null
            return Planner(life.router, RouteCancel()).plan(plan.points.toList(), Activity.HIKE, 2)
        }
    }

    /** The user's result: a real route from [from] (when given) to [to], every leg routed. */
    private fun assertRoute(phone: Phone, from: GeoPoint?, to: GeoPoint, what: String) {
        val r = phone.route()
        assertNotNull("$what: no route – plan ${phone.plan.points}", r)
        assertTrue("$what: a straight leg / error „${r!!.error}“", r.legs.none { it.straight } && r.error == null)
        if (from != null) assertTrue("$what: the route starts ${Geo.distance(r.legs.first().points.first(), from).toInt()} m from the position",
            Geo.distance(r.legs.first().points.first(), from) < 1.0)
        assertTrue("$what: the route ends at the goal", Geo.distance(r.legs.last().points.last(), to) < 1.0)
    }

    // ---------------- the flows ----------------

    /** Indoors, the network's position has just come (±200 m, 3 s old): „Als Ziel“ is enabled and gives the route from there. */
    @Test fun aFreshWifiPositionSetsTheGoalFromHere() {
        val phone = Phone()
        phone.network(home)
        phone.clock.advance(3_000)
        phone.hold(goal)
        val m = phone.menu()
        assertTrue("$m", m.goalEnabled)
        phone.tapGoal(m)
        assertNull("the menu closed", phone.add.firstPointMenu)
        assertRoute(phone, home, goal, "„Als Ziel“ with a fresh Wi-Fi position")
    }

    /**
     * The field case 04.12.: indoors the phone has a Wi-Fi position, but Android lets an app scan Wi-Fi only a few times in two
     * minutes – the network's position comes every ~30 s. He sat there a while (the dot is on the map) and holds 25 s after the
     * last one. Owner 04.12. 22:04: „Ja, mit WLAN-Position planen“ – a route from the Wi-Fi position, not „GPS wird gesucht…“
     * for a GPS fix that does not come indoors.
     */
    @Test fun aWifiPositionBetweenTwoScansStillSetsTheGoal() {
        val phone = Phone()
        repeat(4) { phone.network(home); phone.clock.advance(30_000) } // two minutes of Wi-Fi positions, every 30 s
        phone.network(home)
        phone.clock.advance(25_000)
        assertNotNull("set-up: the phone has a position (the dot on the map)", phone.shown)
        phone.hold(goal)
        val m = phone.menu()
        assertTrue("indoors with a Wi-Fi position 25 s old the user gets no way from here: $m", m.goalEnabled)
        phone.tapGoal(m)
        assertRoute(phone, home, goal, "„Als Ziel“ with a Wi-Fi position between two scans")
    }

    /** The same moment through the search: a found place's „Als Ziel“ (place card) routes from the same Wi-Fi position. */
    @Test fun theSearchCardsGoalRoutesFromTheWifiPosition() {
        val phone = Phone()
        phone.network(home)
        phone.clock.advance(25_000)
        phone.add.addPlace(Place("p1", "Café", "cafe", goal.lat, goal.lon), AddRole.DESTINATION)
        assertRoute(phone, home, goal, "the search card's „Als Ziel“ with a Wi-Fi position 25 s old")
    }

    /**
     * He came in from outside: a GPS fix at the door, then indoors only the network's ±200 m every 30 s. Two minutes later he
     * holds the map. A route (from the Wi-Fi position or the door), or a sentence that is true indoors – not „GPS wird gesucht…“
     * for ever while the phone knows where it is.
     */
    @Test fun cameInFromOutsideTheWifiPositionStillSetsTheGoal() {
        val phone = Phone()
        val door = GeoPoint(home.lat + Geo.degLat(40.0), home.lon)
        phone.gps(door)
        repeat(4) { phone.clock.advance(30_000); phone.network(home) } // GPS silent indoors, Wi-Fi every 30 s
        phone.clock.advance(5_000)
        phone.hold(goal)
        val m = phone.menu()
        assertTrue("indoors after a GPS fix at the door, with Wi-Fi positions ±200 m, the user gets no way from here: $m", m.goalEnabled)
        phone.tapGoal(m)
        assertRoute(phone, null, goal, "„Als Ziel“ indoors after a GPS fix at the door")
    }

    /**
     * No position at all (the network says nothing): „Als Ziel“ cannot start from here – the row says why (the strings' line)
     * and „Als Start“ in the same menu is the way on: start held, a second hold sets the goal, a route.
     */
    @Test fun withoutAnyPositionTheMenuSaysWhyAndStartIsTheWayOn() {
        val phone = Phone()
        phone.clock.advance(60_000)
        phone.hold(home)
        val m = phone.menu()
        assertEquals("$m", searching, m.goalLine)
        assertTrue("a disabled „Als Ziel“ has a way on in the same menu: $m", m.startShown)
        phone.tapStart()
        assertEquals(listOf(home), phone.plan.points)
        phone.hold(goal)
        assertRoute(phone, home, goal, "„Als Start“, then a hold for the goal, without any position")
    }

    /** The position comes later: the menu opened without one, the network's position arrives while it is open → „Als Ziel“ works. */
    @Test fun thePositionComesLaterAndTheOpenMenuTakesIt() {
        val phone = Phone()
        phone.hold(goal)
        val before = phone.menu()
        assertEquals("$before", searching, before.goalLine)
        phone.clock.advance(8_000)
        phone.network(home)
        phone.clock.advance(1_000) // the map's next status poll
        val after = phone.menu()
        assertTrue("the position came, the open menu still refuses: $after", after.goalEnabled)
        phone.tapGoal(after)
        assertRoute(phone, home, goal, "„Als Ziel“ once the position came")
    }

    /** A coarse cell position (±1500 m, fresh): a route from there, or a line that says why – never a silent grey row. */
    @Test fun aCoarseCellPositionGivesARouteOrSaysWhy() {
        val phone = Phone()
        phone.network(home, accuracyM = 1500f)
        phone.clock.advance(2_000)
        phone.hold(goal)
        val m = phone.menu()
        if (m.goalEnabled) { phone.tapGoal(m); assertRoute(phone, home, goal, "„Als Ziel“ with a cell position") }
        else assertTrue("a disabled „Als Ziel“ says why and has „Als Start“: $m", !m.goalLine.isNullOrBlank() && m.startShown)
    }

    /**
     * The menu and the place card decide by the same rule (LocationTracker.fromMeStart): where the menu's „Als Ziel“ is
     * enabled, the card's „Als Ziel“ routes from the same start; where it is grey, the card adds only the goal – never a
     * route from an old or coarse position (a Wi-Fi fix that aged out, a cell guess).
     */
    @Test fun theMenuAndThePlaceCardDecideAlike() {
        val door = GeoPoint(home.lat + Geo.degLat(40.0), home.lon)
        val situations: List<Pair<String, (Phone) -> Unit>> = listOf(
            "fresh Wi-Fi" to { p -> p.network(home); p.clock.advance(3_000) },
            "Wi-Fi between two scans" to { p -> p.network(home); p.clock.advance(25_000) },
            "door, then Wi-Fi" to { p -> p.gps(door); repeat(4) { p.clock.advance(30_000); p.network(home) }; p.clock.advance(5_000) },
            "door, then a Wi-Fi fix that aged out" to { p -> p.gps(door); p.clock.advance(30_000); p.network(home); p.clock.advance(130_000) },
            "cell ±1500 m" to { p -> p.network(home, accuracyM = 1500f); p.clock.advance(2_000) },
            "no position" to { p -> p.clock.advance(60_000) },
        )
        for ((what, setUp) in situations) {
            val menuPhone = Phone().also(setUp)
            menuPhone.hold(goal)
            val m = menuPhone.menu()
            val cardPhone = Phone().also(setUp)
            cardPhone.add.addPlace(Place("p1", "Café", "cafe", goal.lat, goal.lon), AddRole.DESTINATION)
            val routedFrom = cardPhone.plan.points.takeIf { it.size == 2 }?.first()
            assertEquals("$what: menu $m, card plan ${cardPhone.plan.points}", m.goalEnabled, routedFrom != null)
            if (m.goalEnabled) {
                menuPhone.tapGoal(m)
                assertEquals("$what: the same start", menuPhone.plan.points.first(), routedFrom)
            }
        }
    }

    /**
     * Owner 2026-12-05 („Start ungefähr (±%d m)“): „Als Ziel“ from a Wi-Fi position ±200 m – the sheet says the start is
     * approximate, with the position's accuracy; the line goes as soon as the user moves the start, and it never comes with
     * an exact GPS start. The start does not move to a later GPS fix by itself.
     */
    @Test fun anApproximateStartSaysSoUntilTheUserMovesIt() {
        val phone = Phone()
        phone.network(home)
        phone.clock.advance(25_000)
        phone.hold(goal)
        phone.tapGoal(phone.menu())
        assertEquals("the sheet's hint after „Als Ziel“ from Wi-Fi ±200 m", 200, phone.plan.approxStartM)
        assertEquals(Txt.s(Res.string.plan_start_approx, 200), FromMe.hint(phone.plan.approxStartM))
        // a GPS fix comes: the start stays where it is (and so does the line)
        phone.gps(GeoPoint(home.lat + Geo.degLat(30.0), home.lon))
        assertEquals(home, phone.plan.points.first())
        assertEquals(200, phone.plan.approxStartM)
        // he moves the start (drags it): his start, no line
        val moved = GeoPoint(home.lat, home.lon + 0.001)
        phone.edit.change { set(0, moved) }
        assertNull("the start was moved: no hint", phone.plan.approxStartM)
        assertNull(FromMe.hint(phone.plan.approxStartM))

        // with a current GPS fix ±8 m the start is exact: no line
        val gpsPhone = Phone()
        gpsPhone.gps(home)
        gpsPhone.clock.advance(2_000)
        gpsPhone.hold(goal)
        gpsPhone.tapGoal(gpsPhone.menu())
        assertEquals(listOf(home, goal), gpsPhone.plan.points.toList())
        assertNull("an exact GPS start: no hint", gpsPhone.plan.approxStartM)

        // the place card's „Als Ziel“ the same; reversing makes the start his too; opening a plan drops it (not stored)
        val card = Phone()
        card.network(home)
        card.clock.advance(3_000)
        card.add.addPlace(Place("p1", "Café", "cafe", goal.lat, goal.lon), AddRole.DESTINATION)
        assertEquals(200, card.plan.approxStartM)
        card.edit.reverseRoute()
        assertNull("reversed: the start is the goal now", card.plan.approxStartM)
        card.edit.reverseRoute()
        card.plan.forgetHistory()
        assertNull("another plan opened: no hint", card.plan.approxStartM)
    }
}
