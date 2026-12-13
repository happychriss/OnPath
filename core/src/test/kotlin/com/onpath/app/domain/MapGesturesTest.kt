package com.onpath.app.domain

import com.onpath.app.domain.MapGestures.Action
import com.onpath.app.domain.MapGestures.Buzz
import com.onpath.app.domain.MapGestures.PointAction
import com.onpath.app.domain.MapGestures.Press
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGesturesTest {
    private fun plan(press: Press, marker: Int = -1, poi: Boolean = false, menu: Boolean = false, empty: Boolean = false) =
        MapGestures.decide(true, press, menu, marker, poi, empty)

    // --- quick taps never change anything ---
    @Test fun quickTapDoesNothing() {
        assertEquals(Action.None, plan(Press.TAP))
        // UX review 5: a tap on a POI shows its details (read-only) in Plan as in Navigate
        assertEquals(Action.PoiDetails, plan(Press.TAP, poi = true))
        assertEquals(Action.None, plan(Press.TAP, marker = 1))
    }
    @Test fun quickTapClosesAnOpenMenu() {
        assertEquals(Action.CloseMenu, plan(Press.TAP, menu = true))
        assertEquals(Action.CloseMenu, plan(Press.TAP, marker = 2, menu = true))
    }

    /** Owner 2026-11-15 (hike): a tap on a POI shows it in every situation – not only on a calm map. */
    @Test fun quickTapOnAPoiAlwaysShowsItsDetails() {
        // with a menu open: the details at once, no first tap that only closes the menu
        assertEquals(Action.PoiDetails, plan(Press.TAP, poi = true, menu = true))
        // a POI that is the start, a stop or the goal (its marker on top of it)
        assertEquals(Action.PoiDetails, plan(Press.TAP, marker = 0, poi = true))
        assertEquals(Action.PoiDetails, plan(Press.TAP, marker = 2, poi = true, menu = true))
        // holding it is still the route point's menu
        assertEquals(Action.PointMenu(2), plan(Press.HOLD, marker = 2, poi = true))
    }

    // --- the hold menu beside the spot (owner 2026-11-15): never over the spot, not over the right column if it fits ---
    @Test fun theHoldMenuSitsBesideTheSpot() {
        // screen 1080 × 2000 px, menu 500 × 300, column 220 px at the right, gap 40, margins 36
        fun at(x: Float, y: Float) = MapGestures.placeBeside(x, y, 500, 300, 36, 200, 1044, 1500, 40, 220)
        fun covers(p: Pair<Int, Int>, x: Float, y: Float) = x >= p.first && x <= p.first + 500 && y >= p.second && y <= p.second + 300
        val left = at(200f, 800f)
        assertEquals(240, left.first) // right of the spot, clear of the column (240 + 500 ≤ 824)
        assertEquals(650, left.second) // centred on the spot
        val right = at(700f, 800f)
        assertEquals(160, right.first) // would reach the column → left of the spot
        for ((x, y) in listOf(200f to 800f, 700f to 800f, 540f to 220f, 540f to 1480f, 60f to 800f, 1000f to 800f))
            assertFalse("($x, $y) covered", covers(at(x, y), x, y))
    }

    // --- hold ---
    @Test fun holdOnMapOrLineAddsPoint() = assertEquals(Action.AddPoint, plan(Press.HOLD))
    @Test fun holdOnPoiOpensPoiMenu() = assertEquals(Action.PoiMenu, plan(Press.HOLD, poi = true))
    @Test fun holdOnMarkerOpensPointMenu() = assertEquals(Action.PointMenu(1), plan(Press.HOLD, marker = 1))
    @Test fun poiThatIsAStopActsLikeItsMarker() =
        // a POI already on the route has its marker on top of it: never added twice
        assertEquals(Action.PointMenu(2), plan(Press.HOLD, marker = 2, poi = true))

    /** No question next to a point (owner) – a hold beside it is a new point (undo / hold again if wrong). */
    @Test fun noQuestionNextToAPoint() =
        assertEquals(Action.AddPoint, MapGestures.decide(true, Press.HOLD, false, -1, false, false))

    // --- empty plan: the first hold asks how to start ---
    @Test fun firstHoldOnEmptyPlanOpensFirstPointMenu() {
        assertEquals(Action.FirstPointMenu, plan(Press.HOLD, empty = true))
        assertEquals(Action.PoiMenu, plan(Press.HOLD, poi = true, empty = true)) // a POI keeps its own menu
        assertEquals(Action.None, plan(Press.TAP, empty = true))
        assertEquals(Action.CloseMenu, plan(Press.HOLD, menu = true, empty = true)) // dismissing adds nothing
    }
    private fun gps(ageMs: Long = 1_000, acc: Float = 8f) = FromMe.Fix("gps", true, acc, ageMs)
    private fun wifi(ageMs: Long = 1_000, acc: Float = 200f) = FromMe.Fix("network", true, acc, ageMs)
    private val searching = com.onpath.app.recording.GpsStatus.SEARCHING
    private val weak = com.onpath.app.recording.GpsStatus.WEAK
    private val good = com.onpath.app.recording.GpsStatus.GOOD

    @Test fun fromMyLocationNeedsAFreshFix() {
        assertEquals("No location permission", MapGestures.fromMeBlocked(com.onpath.app.recording.GpsStatus.NO_PERMISSION, null))
        assertEquals("No location permission", MapGestures.fromMeBlocked(com.onpath.app.recording.GpsStatus.NO_PERMISSION, wifi()))
        assertEquals("Location off", MapGestures.fromMeBlocked(com.onpath.app.recording.GpsStatus.OFF, gps()))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(searching, gps(ageMs = 25_000)))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(good, null))
        assertEquals(null, MapGestures.fromMeBlocked(weak, gps(acc = 40f)))
        assertEquals(null, MapGestures.fromMeBlocked(good, gps()))
        assertEquals(FromMe.Use(null), FromMe.use(good, gps()))
    }

    /**
     * Field 2026-12-04 (Chriss, S10, 0.18.19, indoors): only a Wi-Fi position ±200 m, no GPS fix → „Als Ziel“ was grey
     * „GPS wird gesucht…“. Owner: „Ja, mit WLAN-Position planen“. Android throttles Wi-Fi scans (4 per 2 min for an app
     * in the foreground), so the network fix is often older than the GPS chip's 20 s and the status says SEARCHING.
     */
    @Test fun wifiPositionPlansFromHere() {
        assertEquals(null, MapGestures.fromMeBlocked(searching, wifi(ageMs = 40_000)))
        assertEquals(null, MapGestures.fromMeBlocked(weak, wifi(ageMs = 2_000)))
        assertEquals(FromMe.Use(200), FromMe.use(searching, wifi(ageMs = 40_000)))
        // fresh: no longer an exact start without a word (it is approximate, the plan says so)
        assertEquals(FromMe.Use(200), FromMe.use(weak, wifi(ageMs = 2_000)))
        // a fused fix is approximate too (it may be Wi-Fi)
        assertEquals(FromMe.Use(35), FromMe.use(searching, FromMe.Fix("fused", true, 35f, 3_000)))
    }

    /** Old or very coarse stays blocked as before (a cell guess, the seed from an hour ago). */
    @Test fun oldOrCoarseWifiStaysBlocked() {
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(searching, wifi(ageMs = FromMe.MAX_AGE_MS + 1)))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(weak, wifi(acc = FromMe.APPROX_MAX_M + 1)))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(searching, wifi(acc = 1500f)))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlocked(searching, FromMe.Fix("network", false, 0f, 1_000)))
        assertEquals(null, MapGestures.fromMeBlocked(searching, wifi(ageMs = FromMe.MAX_AGE_MS, acc = FromMe.APPROX_MAX_M)))
    }

    // --- a menu is open ---
    @Test fun holdOnEmptyMapOnlyClosesTheMenu() = assertEquals(Action.CloseMenu, plan(Press.HOLD, menu = true))
    @Test fun holdOnOtherTargetSwitchesMenu() {
        assertEquals(Action.PointMenu(1), plan(Press.HOLD, marker = 1, menu = true))
        assertEquals(Action.PoiMenu, plan(Press.HOLD, poi = true, menu = true))
    }

    // --- vibration at the moment the hold is recognised (owner: on the press, never after the action) ---
    @Test fun holdVibratesOnceOnMapLineOrPoi() {
        assertEquals(Buzz.ONE, MapGestures.buzz(true, false, -1, false)) // empty map / line → add point, first-point menu
        assertEquals(Buzz.ONE, MapGestures.buzz(true, false, -1, true))  // POI menu
        assertEquals(Buzz.ONE, MapGestures.buzz(true, true, -1, true))   // POI with another menu open
    }
    @Test fun holdOnRoutePointVibratesTwice() {
        assertEquals(Buzz.TWO, MapGestures.buzz(true, false, 0, false))
        assertEquals(Buzz.TWO, MapGestures.buzz(true, false, 0, true))   // a POI that is a stop acts like its marker
        assertEquals(Buzz.TWO, MapGestures.buzz(true, true, 3, false))   // switching from another menu
    }
    @Test fun noRingWhereTheHoldDoesNothing() {
        assertEquals(Buzz.NONE, MapGestures.buzz(true, true, -1, false)) // only closes the menu
        assertEquals(Buzz.NONE, MapGestures.buzz(false, false, 1, true)) // Navigate
    }

    // --- point menu: only sensible options ---
    @Test fun pointMenuOnStart() {
        assertEquals(listOf(PointAction.DELETE), MapGestures.pointMenu(0, 4, isPlace = false))
        assertEquals(listOf(PointAction.GOOGLE, PointAction.DELETE), MapGestures.pointMenu(0, 4, isPlace = true))
    }
    @Test fun pointMenuOnMiddlePoint() = assertEquals(
        listOf(PointAction.MAKE_START, PointAction.GOOGLE, PointAction.DELETE),
        MapGestures.pointMenu(1, 4, isPlace = true))
    @Test fun pointMenuOnDestination() =
        assertEquals(listOf(PointAction.DELETE), MapGestures.pointMenu(3, 4, isPlace = false))
    @Test fun pointMenuRoundTrip() {
        assertEquals(listOf(PointAction.LOOP_START, PointAction.DELETE), MapGestures.pointMenu(2, 5, isPlace = false, roundTrip = true))
        assertEquals(listOf(PointAction.DELETE), MapGestures.pointMenu(0, 5, isPlace = false, roundTrip = true))
        assertEquals(listOf(PointAction.DELETE), MapGestures.pointMenu(4, 5, isPlace = false, roundTrip = true))
    }
    @Test fun pointMenuOnSinglePoint() = assertEquals(listOf(PointAction.DELETE), MapGestures.pointMenu(0, 1, isPlace = false))

    /**
     * The spec's table „Point in the plan“ (owner 2026-11-26, docs/team/items/2026-11-26-context-menus-wording.md): Route
     * (Als Start) | Ort (Merken³ · Google³ – named place / POI only) | Löschen, a thin line between the groups. Start and
     * Ziel get no route row; „Merken“ only where the host can keep places ([keep]).
     */
    @Test fun pointMenuSpecTable() {
        fun m(i: Int, n: Int, place: Boolean, round: Boolean = false) = MapGestures.pointMenu(i, n, place, round, keep = true)
        fun lines(r: List<PointAction>) = r.indices.filter { MapGestures.pointLineBefore(r, it) }
        val (S, L, K, G, D) = listOf(PointAction.MAKE_START, PointAction.LOOP_START, PointAction.KEEP, PointAction.GOOGLE, PointAction.DELETE)
        assertEquals("Start, named", listOf(K, G, D), m(0, 4, true))
        assertEquals("Start, unnamed", listOf(D), m(0, 4, false))
        assertEquals("Stopp, named", listOf(S, K, G, D), m(1, 4, true))
        assertEquals(listOf(1, 3), lines(m(1, 4, true)))
        assertEquals("Stopp, unnamed", listOf(S, D), m(2, 4, false))
        assertEquals(listOf(1), lines(m(2, 4, false)))
        assertEquals("Ziel, named", listOf(K, G, D), m(3, 4, true))
        assertEquals(listOf(2), lines(m(3, 4, true)))
        assertEquals("round-trip start", listOf(K, G, D), m(0, 5, true, round = true))
        assertEquals("round-trip point", listOf(L, K, G, D), m(2, 5, true, round = true))
        // without keep (the planner today) no Merken row – the rest unchanged
        assertEquals(listOf(S, G, D), MapGestures.pointMenu(1, 4, isPlace = true))
    }

    private operator fun <T> List<T>.component5() = this[4]

    // --- Navigate / shown track: read-only ---
    @Test fun navigateIsReadOnly() {
        for (p in Press.entries) {
            assertEquals(Action.None, MapGestures.decide(false, p, false, 1, false, false))
            assertEquals(Action.None, MapGestures.decide(false, p, false, -1, false, true))
        }
        assertEquals(Action.PoiDetails, MapGestures.decide(false, Press.TAP, false, -1, true, false))
        // field bug 2026-11-27 (owner's Pixel, Navigate, paused tour): five holds on a bus stop, each found it, none did
        // anything – a hold on a POI opens its details there like a tap; points still cannot be set
        assertEquals(Action.PoiDetails, MapGestures.decide(false, Press.HOLD, false, -1, true, false))
    }

    // --- nearest marker ---
    @Test fun nearestMarkerWithinRadius() {
        val xs = floatArrayOf(100f, 130f, 400f)
        val ys = floatArrayOf(100f, 100f, 400f)
        assertEquals(1, MapGestures.nearestMarker(xs, ys, 120f, 102f, 30f)) // overlapping: nearest wins
        assertEquals(0, MapGestures.nearestMarker(xs, ys, 105f, 98f, 30f))
        assertEquals(2, MapGestures.nearestMarker(xs, ys, 420f, 410f, 30f))
        assertEquals(-1, MapGestures.nearestMarker(xs, ys, 250f, 250f, 30f))
        assertEquals(-1, MapGestures.nearestMarker(FloatArray(0), FloatArray(0), 0f, 0f, 30f))
    }
    @Test fun sameSpotPicksTopMarker() = assertEquals(1, MapGestures.nearestMarker(floatArrayOf(50f, 50f), floatArrayOf(50f, 50f), 50f, 50f, 30f))
    @Test fun radiusEdgeCounts() = assertEquals(0, MapGestures.nearestMarker(floatArrayOf(0f), floatArrayOf(0f), 30f, 0f, 30f))

    // --- overlay placement ---
    @Test fun overlaySitsCentredAboveAnchor() =
        assertEquals(400 to 340, MapGestures.placeOverlay(500f, 500f, 200, 100, 0, 0, 1000, 2000, 60))
    @Test fun overlayGoesBelowWhenNoRoomAbove() =
        assertEquals(400 to 160, MapGestures.placeOverlay(500f, 100f, 200, 100, 0, 50, 1000, 2000, 60))
    @Test fun overlayKeptInsideHorizontally() {
        assertEquals(16, MapGestures.placeOverlay(10f, 500f, 200, 100, 16, 0, 1000, 2000, 60).first)
        assertEquals(784, MapGestures.placeOverlay(990f, 500f, 200, 100, 16, 0, 984, 2000, 60).first)
    }
    @Test fun overlayClampedWhenNeitherFits() {
        val (_, y) = MapGestures.placeOverlay(500f, 150f, 200, 100, 0, 100, 1000, 260, 60)
        assertTrue(y in 100..160)
    }
    @Test fun anchorVisibility() {
        assertTrue(MapGestures.anchorVisible(10f, 10f, 100, 100))
        assertFalse(MapGestures.anchorVisible(-1f, 10f, 100, 100))
        assertFalse(MapGestures.anchorVisible(10f, 101f, 100, 100))
    }

    @Test fun `finger-down asks for a POI only where the buzz depends on it`() {
        // smooth map 2026-11-08: the POI query waits for the render thread, so a pan must not pay for it at finger-down
        for (edit in listOf(true, false)) for (menu in listOf(true, false)) for (marker in listOf(-1, 0, 3)) {
            val needs = MapGestures.buzzNeedsPoi(edit, menu, marker)
            val differs = MapGestures.buzz(edit, menu, marker, true) != MapGestures.buzz(edit, menu, marker, false)
            assertEquals("edit $edit menu $menu marker $marker", differs, needs)
        }
        assertFalse(MapGestures.buzzNeedsPoi(true, false, -1)) // the usual pan in Plan: no query
        assertTrue(MapGestures.buzzNeedsPoi(true, true, -1))
    }

    // --- a hold that vibrated is never lost (owner's Pixel 2026-11-26: "it vibrates, but nothing happened") ---
    /**
     * Field bug: the ring buzzed at 300 ms, the finger slid past the touch slop before the long-press timeout (400 ms)
     * and before lifting – MapLibre panned and sent neither click nor long click, so the press did nothing.
     */
    @Test fun aHoldThatVibratedAndThenSlidIsPlayedByTheApp() {
        val h = MapGestures.ArmedHold()
        h.down(); h.armed()
        assertTrue("the slide after the buzz must play the hold", h.leftHold())
        // MapLibre's late long click / click of the same press (a bigger slop on some phones) is dropped: one action only
        assertFalse(h.mapEvent())
        assertFalse(h.leftHold())
    }

    @Test fun aHoldMapLibreReportedIsNotPlayedTwice() {
        val h = MapGestures.ArmedHold()
        h.down(); h.armed()
        assertTrue(h.mapEvent()) // the long click at the timeout
        assertFalse("the finger moving on after the long click adds nothing", h.leftHold())
    }

    @Test fun aSlideBeforeTheBuzzIsAPlainPan() {
        val h = MapGestures.ArmedHold()
        h.down()
        assertFalse(h.leftHold()) // no vibration, no promise: a pan
        assertTrue(h.mapEvent()) // taps and holds of a new press still count
        h.down(); h.armed()
        assertTrue("every new press starts afresh", h.leftHold())
    }

    /**
     * Owner 2026-12-13 (tester): a hold with the finger on my own position dot often caught a POI beside it. The order of
     * a hold is route point > my position > POI > map; a quick tap on a POI still shows its details.
     */
    @Test fun holdOnMyPositionWinsOverAPoi() {
        fun hold(marker: Int = -1, poi: Boolean = false, me: Boolean = false, menu: Boolean = false, empty: Boolean = false) =
            MapGestures.decide(true, Press.HOLD, menu, marker, poi, empty, onPosition = me)
        // on my position with a POI under the finger: as on the empty map, never the POI menu
        assertEquals(Action.FirstPointMenu, hold(poi = true, me = true, empty = true))
        assertEquals(Action.AddPoint, hold(poi = true, me = true))
        assertEquals(Action.CloseMenu, hold(poi = true, me = true, menu = true))
        // a route point on my position still wins
        assertEquals(Action.PointMenu(2), hold(marker = 2, poi = true, me = true))
        // off my position nothing changed: point > POI > map
        assertEquals(Action.PoiMenu, hold(poi = true))
        assertEquals(Action.PointMenu(0), hold(marker = 0, poi = true))
        assertEquals(Action.AddPoint, hold())
        // a quick tap on a POI on my position: still its details
        assertEquals(Action.PoiDetails, MapGestures.decide(true, Press.TAP, false, -1, true, false, onPosition = true))
        // read-only (Navigate): a hold on my position opens no POI either, a tap does
        assertEquals(Action.None, MapGestures.decide(false, Press.HOLD, false, -1, true, false, onPosition = true))
        assertEquals(Action.PoiDetails, MapGestures.decide(false, Press.TAP, false, -1, true, false, onPosition = true))
        // the hold feels like what it does: with a menu open it only closes it (no buzz), as on the empty map
        assertEquals(Buzz.NONE, MapGestures.buzz(true, true, -1, poi = true, onPosition = true))
        assertEquals(Buzz.TWO, MapGestures.buzz(true, true, 1, poi = true, onPosition = true))
    }

    @Test fun onMyPositionIsTheFingerOnTheDot() {
        val r = 24f
        assertTrue(MapGestures.onPosition(100f, 100f, 110f, 110f, r))
        assertTrue(MapGestures.onPosition(100f, 100f, 124f, 100f, r))
        assertFalse(MapGestures.onPosition(100f, 100f, 125f, 100f, r))
        assertFalse(MapGestures.onPosition(null, null, 100f, 100f, r)) // no dot on the map
        assertFalse(MapGestures.onPosition(Float.NaN, 100f, 100f, 100f, r))
    }
}
