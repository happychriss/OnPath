package com.onpath.app.ui

import com.onpath.app.domain.LocateDistance
import com.onpath.app.domain.NewPlanNote
import com.onpath.app.domain.NotRouted
import com.onpath.app.domain.OfflineReady
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import com.onpath.app.domain.RouteRules
import com.onpath.app.domain.RouteSpot
import com.onpath.app.domain.RouteWarnings
import com.onpath.app.domain.RoutesTab
import com.onpath.app.domain.SaveAsk
import com.onpath.app.domain.SpotKind
import com.onpath.strings.*
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.data.DataFiles
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.recording.GpsStatus
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.Share
import com.onpath.app.data.AppSettings
import com.onpath.app.poi.PoiGroup
import com.onpath.app.poi.PoiKinds
import org.junit.Rule
import org.junit.Test
import com.onpath.strings.plan_leg_direct
import com.onpath.strings.plan_leg_direct_height
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.sin
import com.onpath.app.domain.plan.LivePlan
import com.onpath.app.domain.plan.LivePlanRows
import com.onpath.app.domain.tour.StopAhead
import com.onpath.app.domain.tour.StopRow

/** JVM screenshots of the non-map UI at 390 dp width (map replaced by a placeholder). */
class ScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420),
        ),
        showSystemUi = false,
    )

    private val routePts = (0..120).map { i ->
        GeoPoint(46.67 + i * 0.0004, 11.16 + i * 0.0003, 350.0 + 600 * sin(i / 38.0) + (i % 7))
    }
    private val route = PlannedRoute(listOf(PlannedLeg(routePts, false)), 12_480.0, 842.0, 310.0, 4.6 * 3600, null,
        wayTypes = listOf(Share("path", 6100.0), Share("track", 3300.0), Share("quiet_road", 2200.0), Share("road", 700.0), Share("steps", 180.0)),
        surfaces = listOf(Share("natural_trail", 5200.0), Share("gravel", 3900.0), Share("asphalt", 3000.0), Share("unknown", 380.0)))
    private fun planUi(n: Int = 3, r: PlannedRoute? = route, routing: Boolean = false, error: String? = null,
                       size: PlanSize = PlanSize.COMPACT, tourRunning: Boolean = false) =
        PlanUi(n, r, routing, error, canUndo = n > 0, canRedo = false, activity = Activity.HIKE, size = size, tourRunning = tourRunning)

    @Composable
    private fun Footer(gps: GpsStatus = GpsStatus.GOOD, following: Boolean = false, compass: CompassSpec? = null,
                       eye: Boolean = false, peeking: Boolean = false, large: Boolean = false,
                       /** whole route: with a line (= the eye) unless a test says otherwise – the greying rule (MapControlsEnabled) */
                       fit: Boolean = eye,
                       plan: Boolean = false) =
        MapFooter("500 m" to 64.dp, fabsLift = NAV_FABS_LIFT) {
            MapControls(compass, showEye = eye, onPeek = {}, gps = gps, following = following, onLocate = {}, peeking = peeking,
                onFitRoute = if (fit) ({}) else null, onSettings = if (large) ({}) else null, plan = plan)
        }

    /**
     * Plan mode: search bar + ☰ menu, footer on the sheet's top edge (SheetWithFooter: never above the top bar), then
     * [bottom]. Top padding stands in for the status bar.
     */
    @Composable
    private fun Frame(gps: GpsStatus = GpsStatus.GOOD, aboveFooter: @Composable () -> Unit = {},
                      top: @Composable () -> Unit = {},
                      /**
                       * The plan has a route (owner 2026-11-06: the pictures show the greying rule): eye, whole route and
                       * undo can act; false = an empty / unrouted plan – they are greyed ([MapControlsEnabled]).
                       */
                      route: Boolean = true,
                      /** Plan's map controls – at their fixed place (onpath.private#43, PlanControlsLayer), not on the sheet's edge. */
                      controls: @Composable () -> Unit = {
                          MapControls(CompassSpec(null, 0f) {}, showEye = route, onPeek = {}, gps = gps, following = false, onLocate = {},
                              onFitRoute = if (route) ({}) else null, plan = true)
                          // undo / redo in their own pill, only while there is something to undo (owner 2026-11-08)
                          if (route) UndoPill(onUndo = {}, onRedo = null)
                      },
                      menu: PlanMenu = PlanMenu(),
                      /** "Plan ändern" during a tour: the mode label (the position is the normal blue dot, owner 2026-11-26). */
                      editing: Boolean = false,
                      /** "Ohne Netz ✓ / ⟳ / ⚠" in the mode pill (owner 2026-11-03). */
                      offline: OfflineReady.State? = null,
                      /** The activity button on the map: activity + T level (the plan's). */
                      act: Activity = Activity.HIKE, sac: Int = 2,
                      bottom: @Composable () -> Unit) {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                // no top band since the Daumen-Karte (owner 2026-11-26): search, ☰ and the activity are in the plan card
                Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                    // as PlanMode: the controls under the sheet and the boxes, the sheet's height read while placing
                    val sheetHeight = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
                    PlanControlsLayer({ sheetHeight.intValue }, creditBlockDp().dp, controls = controls)
                    SheetWithFooter(creditBlockDp().dp, footer = {
                        Column(Modifier.fillMaxWidth()) { aboveFooter(); MapFooter("500 m" to 64.dp, credits = false) {} } // as PlanMode
                    }, sheet = { Column(Modifier.fillMaxWidth().onSizeChanged { sheetHeight.intValue = it.height }) { bottom() } })
                    // as MapScreen in Plan: credit over the scale, top right (owner 2026-11-27, layout 2)
                    val cam = androidx.compose.runtime.remember { MapCameraState().apply { scale = "500 m" to 64.dp } }
                    MapCreditTop(cam, demo = false, onCredits = {}, offline = offline ?: OfflineReady.State.READY, modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = CreditPlace.TOP_DP.dp, end = 12.dp))
                    Box(Modifier.fillMaxWidth().padding(top = MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp()).dp,
                        start = MessagePlacement.GAP_DP.dp, end = MessagePlacement.GAP_DP.dp)) { top() }
                }
            }
        }
    }

    @Composable
    private fun NavFrame(ui: NavUi, slide: Float = 0f, fit: Boolean = false, actions: Boolean = false, lock: Boolean = true,
                         newPlan: NewPlanNote? = null) {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                    // after "Show whole route" following is off: compass needle, locate not filled
                    NavigateOverlay(ui, footer = { Footer(following = !fit, compass = CompassSpec(ui.headingUp.takeUnless { fit }, 0f) {},
                        eye = true, large = true, fit = fit) },
                        onSlideToPlan = {}, slideStartFraction = slide, actionsOpen = actions, lock = lock, newPlan = newPlan)
                }
            }
        }
    }

    /**
     * The stopped frames (owner 2026-11-07, "Anhalten" v5): "Angehalten seit 14:32" (the stop began at 14:32 – unit tests
     * run in UTC) and, as on a phone, a moving time: "Bisher 5,3 km · in Bewegung 1:12".
     */
    private val STOPPED_AT = 1_794_061_920_000L
    private val pausedUi get() = navUi.copy(paused = true, pausedSinceMs = STOPPED_AT, movingS = 4_320.0)

    private val navUi = NavUi(toGo = ToGo(7_420.0, 512.0, 2.9 * 3600, 12.0, descentM = 310.0, profile = routePts),
        recordedM = 5_320.0, elapsedS = 5025, activity = Activity.HIKE)

    /** Navigate: tapped "to go" card – elevation profile of the rest of the route, ↑ and ↓. */
    @Test fun navigateProfile() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.padding(top = 40.dp, start = 12.dp, end = 12.dp)) { NavStatusCard(navUi, onResume = {}, profileOpen = true) }
            }
        }
    }

    /** The opened card with the next stops (owner 2026-11-05): sign, name, distance, arrival; the signs on the profile. */
    fun navigateProfileStops() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.padding(top = 40.dp, start = 12.dp, end = 12.dp)) {
                    NavStatusCard(navUi.copy(toGo = navUi.toGo!!.copy(stops = listOf(
                        StopRow(StopAhead(2, "Leiteralm", false, 1_240.0), "13:05"),
                        StopRow(StopAhead(3, null, false, 3_480.0), "14:20"),
                        StopRow(StopAhead(4, "Gasthof Hochmuth am Tirolersteig", true, 7_420.0), "15:55")),
                        // the whole way (Chriss 2026-12-12): done pale up to the position, the stops at their places on the line
                        doneM = 5_060.0, profileMarks = listOf(com.onpath.app.domain.tour.NavProfile.Mark(6_300.0, 2, false),
                            com.onpath.app.domain.tour.NavProfile.Mark(8_540.0, 3, false), com.onpath.app.domain.tour.NavProfile.Mark(12_480.0, 4, true)))),
                        onResume = {}, profileOpen = true)
                }
            }
        }
    }

    /** Grouped map controls: compass (map turned), eye held (route hidden), locate with GPS dot. */
    @Test fun mapControlsAll() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter)) {
                    Footer(compass = CompassSpec(null, 35f) {}, eye = true, peeking = true)
                }
            }
        }
    }

    /** Plan, map north up: the compass stays in the group (owner: always visible), no eye without a route. */
    @Test fun mapControlsPlanNorth() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter)) { Footer(compass = CompassSpec(null, 0f) {}) }
            }
        }
    }

    /** Settings → Diagnostics → Developer tools → time estimate: slope bands, factors, result, formulas. */
    @Test fun timeDetails() = paparazzi.snapshot {
        OnPathTheme {
            TimeDetailsScreen(TimeDetailsUi(
                com.onpath.app.time.TimeBreakdown.of(routePts.mapIndexed { i, p ->
                    p.copy(way = when {
                        i < 20 -> com.onpath.app.routing.WayAttrs("quiet_road", "asphalt")
                        i < 50 -> com.onpath.app.routing.WayAttrs("track", "gravel")
                        i < 90 -> com.onpath.app.routing.WayAttrs("path", "natural_trail", sac = 2)
                        i < 110 -> com.onpath.app.routing.WayAttrs("path", "alpine", sac = 4)
                        else -> com.onpath.app.routing.WayAttrs("path", "natural_trail", sac = 3, visibility = "bad")
                    })
                }, Activity.HIKE, com.onpath.app.time.Factors(0.95, 1.0, 1.1)),
                "Average", 1.0, technical = true), onBack = {})
        }
    }

    /** Route sheet ⋯ → Time details: only plain lines – moving time, with breaks, pace level. */
    @Test fun timeDetailsPlain() = paparazzi.snapshot {
        OnPathTheme {
            TimeDetailsScreen(TimeDetailsUi(com.onpath.app.time.TimeBreakdown.of(routePts, Activity.HIKE,
                com.onpath.app.time.Factors(1.0, 1.0, 1.0)), "Average", 1.0), onBack = {})
        }
    }

    /** App start without a plan: Plan is home; no points, no primary button (free recording = the green start button, ☰ has no Start recording since 2026-11-02). GPS searching. */
    fun planEmpty() = paparazzi.snapshot {
        Frame(route = false, gps = GpsStatus.SEARCHING) { PlanPanel(planUi(n = 0, r = null), PlanCallbacks()) }
    }

    /** The empty plan rolled up (owner 2026-11-07): as small as before the guide – the title only. */
    fun planEmptyCollapsed() = paparazzi.snapshot {
        Frame(route = false, gps = GpsStatus.GOOD) { PlanPanel(planUi(n = 0, r = null, size = PlanSize.COLLAPSED), PlanCallbacks()) }
    }

    /** The empty plan pulled up (owner 2026-11-07, guide A): the three steps and "Meine Touren öffnen". */
    fun planEmptyFull() = paparazzi.snapshot {
        Frame(route = false, gps = GpsStatus.GOOD) { PlanPanel(planUi(n = 0, r = null, size = PlanSize.FULL), PlanCallbacks()) }
    }

    /** Only a start point (owner 2026-10-30): no line to follow, no "Start navigation" (free recording = the green start button, ☰ has no Start recording since 2026-11-02). */
    fun planOnePoint() = paparazzi.snapshot {
        Frame(route = false) { PlanPanel(planUi(n = 1, r = null), PlanCallbacks()) }
    }

    /** Meran pictures D04: the low (summary) step with one point (its hint line went, owner 2026-11-27). */
    fun planOnePointLow() = paparazzi.snapshot {
        Frame(route = false) { PlanPanel(planUi(n = 1, r = null, size = PlanSize.MINI), PlanCallbacks()) }
    }

    fun plan() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(), PlanCallbacks()) }
    }

    /** Plan far away, my position off the map (owner 2026-11-07, variant 3): the distance under the locate icon. */
    fun planLocateFar() = paparazzi.snapshot {
        Frame(controls = {
            MapControls(CompassSpec(null, 0f) {}, showEye = true, onPeek = {}, gps = GpsStatus.GOOD, following = false, onLocate = {},
                onFitRoute = {}, plan = true, locateLabel = LocateDistance.text(59_200.0))
            UndoPill(onUndo = {}, onRedo = null)
        }) { PlanPanel(planUi(), PlanCallbacks()) }
    }

    /** A tap on the open map (owner 2026-11-03): "Hold to set a point here." in the summary step the sheet opens at. */
    fun planTapHoldHint() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(tapHint = true), PlanCallbacks()) }
    }

    /** Owner 2026-12-05 (picture a): the plan started from a Wi-Fi position ±200 m – „Start ungefähr (±200 m)“ under the facts. */
    fun planStartApprox() = paparazzi.snapshot {
        Frame { PlanPanel(planUi().copy(startApprox = com.onpath.app.domain.FromMe.hint(200)), PlanCallbacks()) }
    }

    /** Owner 2026-11-03: the route works without a network – "PLANEN · Offline verfügbar ✓" (words 2026-11-27), the tap's line in the sheet. */
    fun planOfflineReady() = paparazzi.snapshot {
        val r = OfflineReady.Result(OfflineReady.State.READY, 0.0, false, 0)
        Frame(offline = r.state) { PlanPanel(planUi(size = PlanSize.MINI).copy(offlineInfo = OfflineReady.explain(r), offline = r.state), PlanCallbacks()) }
    }

    /** Still loading: "PLANEN · Offline: lädt … ⟳", "Karte und Wege werden geladen (12 MB)." */
    fun planOfflineLoading() = paparazzi.snapshot {
        val r = OfflineReady.Result(OfflineReady.State.LOADING, 0.0, true, 12L * 1_048_576)
        Frame(offline = r.state) { PlanPanel(planUi(size = PlanSize.MINI).copy(offlineInfo = OfflineReady.explain(r), offline = r.state), PlanCallbacks()) }
    }

    /** Something missing, nothing loading: "PLANEN · Offline: unvollständig ⚠", "Für 3,0 km dieser Route fehlt die Karte …". */
    fun planOfflineMissing() = paparazzi.snapshot {
        val r = OfflineReady.Result(OfflineReady.State.MISSING, 3_000.0, false, 0)
        Frame(offline = r.state) { PlanPanel(planUi(size = PlanSize.MINI).copy(offlineInfo = OfflineReady.explain(r), offline = r.state), PlanCallbacks()) }
    }

    /** A long press on a map control names it (owner 2026-11-03): the eye's tooltip open. */
    fun planMapControlTip() = paparazzi.snapshot {
        Frame(controls = {
            run {
                MapControls(CompassSpec(null, 0f) {}, showEye = true, onPeek = {}, gps = GpsStatus.GOOD, following = false, plan = true,
                    onLocate = {}, onFitRoute = {}, tipShown = 2) // Plan order: compass · locate · eye (2) · …
                UndoPill(onUndo = {}, onRedo = null)
            }
        }) { PlanPanel(planUi(), PlanCallbacks()) }
    }

    /** "Show whole route" (⛶) under the eye: compass · eye · whole route · Undo · locate on the sheet's edge. */
    fun planWholeRoute() = paparazzi.snapshot {
        Frame(controls = {
            run {
                MapControls(CompassSpec(null, 0f) {}, showEye = true, onPeek = {}, gps = GpsStatus.GOOD, following = false, plan = true,
                    onLocate = {}, onFitRoute = {})
                UndoPill(onUndo = {}, onRedo = null)
            }
        }) { PlanPanel(planUi(), PlanCallbacks()) }
    }

    /** Navigate after "Show whole route": the big buttons gear · compass · eye · whole route · locate, following off. */
    fun navigateWholeRoute() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.RIGHT, 120.0)), fit = true)
    }

    // ------------------------------------------------ Points section: three sheet sizes with points
    private val stops = listOf(routePts[0], routePts[40], routePts[80], routePts[120])
    private val stopNames = listOf("Algund", null, "Leiter Alm", "Hochmuth")
    private fun pointRows(plan: List<GeoPoint> = stops, line: List<GeoPoint>? = routePts) =
        com.onpath.app.routing.PlanPoints.rows(plan, line) { stopNames.getOrNull(it) }
    private fun planWithPoints(size: PlanSize, rows: List<com.onpath.app.routing.PlanPointRow> = pointRows(),
                               r: PlannedRoute? = route, routing: Boolean = false, roundTrip: Boolean = false) =
        planUi(n = rows.size, r = r, routing = routing, size = size).copy(points = rows, roundTrip = roundTrip)

    /** The summary line only (+ the primary button). */
    @Test fun planPointsSmall() = planPointsSmallShot()
    /** The summary step – where the plan's first route leaves the sheet (owner 2026-11-08 evening, SheetRise). */
    fun planPointsSmallShot() = paparazzi.snapshot { Frame { PlanPanel(planWithPoints(PlanSize.MINI), PlanCallbacks()) } }

    /** Step 1: summary + the large elevation profile (finger ruler); details via the difficulty badge. */
    @Test fun planPointsHalf() = paparazzi.snapshot { Frame { PlanPanel(planWithPoints(PlanSize.COMPACT), PlanCallbacks()) } }

    /** Step 2 = the point editor: summary, profile, then Points (≡ marker name +distance ✕); no way types. */
    fun planPointsFull() = paparazzi.snapshot { Frame { PlanPanel(planWithPoints(PlanSize.FULL), PlanCallbacks()) } }

    /**
     * The full sheet hides the map's undo pill (no room): undo / redo at the "Points" title's right (owner 2026-11-18,
     * answer 4) – here both can act; [planPointsFull] has Redo greyed.
     */
    @Test fun planPointsFullUndo() = paparazzi.snapshot {
        Frame { PlanPanel(planWithPoints(PlanSize.FULL).copy(canRedo = true), PlanCallbacks()) }
    }

    /**
     * With the points open, all four map controls (compass, eye, undo, locate) do not fit
     * between the top bar and the sheet – they stay below the top bar and fade under the sheet instead of covering ☰.
     */
    @Test fun planPointsFullControlsNeverOverTheTopBar() = paparazzi.snapshot {
        Frame(controls = {
            run {
                MapControls(CompassSpec(null, 0f) {}, showEye = true, onPeek = {}, gps = GpsStatus.GOOD, following = false, plan = true,
                    onLocate = {})
                UndoPill(onUndo = {}, onRedo = null)
            }
        }) { PlanPanel(planWithPoints(PlanSize.FULL), PlanCallbacks()) }
    }

    /** What the app shows with the points open: the controls collapse to Undo + locate (MapScreen), below the sheet's edge. */
    @Test fun planPointsFullCollapsedControls() = paparazzi.snapshot {
        Frame(controls = {
            run {
                MapControls(null, showEye = false, onPeek = {}, gps = GpsStatus.GOOD, following = false, onLocate = {}, plan = true)
                UndoPill(onUndo = {}, onRedo = {})
            }
        }) { PlanPanel(planWithPoints(PlanSize.FULL), PlanCallbacks()) }
    }

    /** A map notice (here: no downloads in this build) sits in the blue strip at the top; the points keep their room. */
    @Test fun planPointsFullWithMapCard() = paparazzi.snapshot {
        CardFrame(CellCardUi.NotAvailable, planWithPoints(PlanSize.FULL))
    }

    /**
     * An unreachable point's red line + the amber warnings line + a map card
     * never squeeze the points away in the point editor.
     */
    @Test fun planPointsFullWithGapAndWarnings() = paparazzi.snapshot {
        Frame { PlanPanel(planWithPoints(PlanSize.FULL, pointRows(plan = stops.take(2))).copy(
            gapText = "Last 180 m to “Taser Alm”: no way for Gravel bike",
            warnText = "1.2 km pushing · steps · 2 steep sections"), PlanCallbacks()) }
    }

    /** Full while the route is calculated: the Points list right away, straight-line distances (~). */
    @Test fun planPointsFullRouting() = paparazzi.snapshot {
        Frame(route = false) { PlanPanel(planWithPoints(PlanSize.FULL, pointRows(line = null), routing = true), PlanCallbacks()) }
    }

    /** A leg that takes long on the phone is asked about before it is routed (owner 2026-11-27): the estimate as a range. */
    @Test fun longRouteQuestion() = paparazzi.snapshot {
        val ask = com.onpath.app.routing.LongAsk(240.0, 0, 210.0)
        OnPathTheme {
            Frame { PlanPanel(planUi(size = PlanSize.COMPACT), PlanCallbacks()) }
            LongRouteDialog(ask.estimateS, com.onpath.app.routing.Activity.HIKE, {}, {}, leg = LongLegNames(ask, "Hilden", "Frankfurt"))
        }
    }

    /** A leg beyond the device's memory: no waiting offered – „Route ist zu lang“, OK (owner 2026-11-29). */
    @Test fun longRouteTooLongForThePhone() = paparazzi.snapshot {
        val ask = com.onpath.app.routing.LongAsk(Double.POSITIVE_INFINITY, 0, 475.0)
        OnPathTheme {
            Frame { PlanPanel(planUi(size = PlanSize.COMPACT), PlanCallbacks()) }
            LongRouteDialog(ask.estimateS, com.onpath.app.routing.Activity.HIKE, {}, {}, leg = LongLegNames(ask, "Hilden", "München"))
        }
    }

    /** The destination deleted during a tour: verb buttons "Route back" / "Just record". */
    @Test fun routeBackQuestion() = paparazzi.snapshot {
        OnPathTheme {
            Frame { PlanPanel(planUi(size = PlanSize.COMPACT), PlanCallbacks()) }
            RouteBackDialog({}, {})
        }
    }

    /**
     * Field bug 0.9.3: Cancel at the long-route question for a plan restored at start left "Calculating the route…"
     * forever. Now: the points stay, a plain notice says the route is not calculated, with "Plan anyway".
     */
    @Test fun planNotRoutedLong() = paparazzi.snapshot {
        Frame(route = false) { PlanPanel(planUi(n = 2, r = null).copy(notRouted = NotRouted.LONG), PlanCallbacks()) }
    }

    /**
     * A goal 11 m from the last point the router has no way to (Chriss 2026-12-05 „nicht heimlich“, „auf höhenmeter achten“): the
     * plan keeps its numbers, the red line asks to check – with the height difference between the leg's ends when known
     * (DirectLegs). Shown in German in [GermanScreenshotTest] (wording released 2026-12-06).
     */
    fun planDirectLeg(height: Boolean) = paparazzi.snapshot {
        val text = if (height) com.onpath.strings.Txt.s(com.onpath.strings.Res.string.plan_leg_direct_height, 3, 4, "11 m", "12 m")
            else com.onpath.strings.Txt.s(com.onpath.strings.Res.string.plan_leg_direct, 3, 4, "11 m")
        Frame { PlanPanel(planUi(size = PlanSize.COMPACT).copy(error = text), PlanCallbacks()) }
    }

    /**
     * Round trip: start = goal shown once with ↺ and the way back; "↻ Rundtour" is on (filled, ✓ – owner 2026-11-06,
     * #40: a switch, a tap takes the way back out).
     */
    @Test fun planPointsRoundTrip() = paparazzi.snapshot {
        val loop = stops.take(3) + stops[0]
        Frame(route = false) { PlanPanel(planWithPoints(PlanSize.FULL, pointRows(loop, null), r = null, roundTrip = true)
            .copy(pointCount = 4), PlanCallbacks()) }
    }

    /** A round trip in the summary step (owner 2026-11-06, #40): "↻ Rundtour" on – filled plan blue with ✓. */
    fun planRoundTripOn() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(roundTrip = true, canRoundTrip = true), PlanCallbacks()) }
    }

    /** Out and back over one point (A → B → A): Rundtour on, "⇅ Umkehren" greyed out – backwards is the same (#40). */
    fun planOutAndBack() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(roundTrip = true, canReverse = false), PlanCallbacks()) }
    }

    /** One point only: Start, Reverse / Round trip disabled. */
    @Test fun planPointsOne() = paparazzi.snapshot {
        Frame(route = false) { PlanPanel(planWithPoints(PlanSize.FULL, pointRows(stops.take(1), null), r = null), PlanCallbacks()) }
    }

    /** Route details (tap the profile or the difficulty badge): summary, large profile, way types / surfaces. */
    @Test fun routeDetails() = paparazzi.snapshot { OnPathTheme { RouteDetailsScreen(route, Activity.HIKE, onBack = {}) } }

    /** A short hike with a T3 section: "Moderate · T3" and why, though 4.2 km / 280 m is Easy. */
    private val t3Route = PlannedRoute(listOf(PlannedLeg(routePts.mapIndexed { i, p ->
        p.copy(way = com.onpath.app.routing.WayAttrs("path", "natural_trail", if (i in 60..64) 3 else 2))
    }, false)), 4_200.0, 280.0, 280.0, 1.6 * 3600, null)

    @Test fun routeDetailsTechnique() = paparazzi.snapshot { OnPathTheme { RouteDetailsScreen(t3Route, Activity.HIKE, onBack = {}) } }

    @Test fun planTechniqueBadge() = paparazzi.snapshot { Frame { PlanPanel(planWithPoints(PlanSize.COMPACT, r = t3Route), PlanCallbacks()) } }

    /**
     * The plan during a tour, profile step (owner 2026-11-05, R5): plan row ✕ Neu planen · ⇅ Umkehren · ↻ Rundtour, the
     * facts, the profile, at the bottom the green "▶ Weiter geht's".
     */
    fun planTourRunning() = paparazzi.snapshot {
        Frame(editing = true) {
            PlanPanel(planUi(size = PlanSize.COMPACT, tourRunning = true).copy(tour = TourState(1_700.0, 878, paused = false)),
                PlanCallbacks())
        }
    }

    /**
     * After "Neu planen" during a tour (owner 2026-11-03): the plan is empty, the recording goes on – the summary step
     * shows how to begin again above "▶ Weiter geht's".
     */
    fun planTourNewPlan() = paparazzi.snapshot {
        Frame(editing = true) {
            PlanPanel(planUi(n = 0, r = null, size = PlanSize.MINI, tourRunning = true)
                .copy(tour = TourState(1_700.0, 878, paused = false, recordOnly = true)), PlanCallbacks())
        }
    }

    /**
     * The plan during a tour rolled up (owner 2026-11-05, R5): one row "4 h 36 min · 12,5 km · ↑842 ↓310" with a compact
     * green "▶ Weiter geht's" – the map almost free.
     */
    fun planTourRolledUp() = paparazzi.snapshot {
        Frame(editing = true) {
            PlanPanel(planUi(size = PlanSize.COLLAPSED, tourRunning = true).copy(tour = TourState(1_700.0, 878, paused = false)),
                PlanCallbacks())
        }
    }

    /**
     * The plan during a tour as it opens (summary step): plan row, facts – and at the bottom, where "Los geht's" is
     * without a tour, the green "● 1,7 km · 0:14  ▲ Navigation ›" back to Navigate (owner 2026-11-06, C; no "←" in the band).
     */
    fun planTourRunningCollapsed() = paparazzi.snapshot {
        Frame(editing = true) {
            PlanPanel(planUi(size = PlanSize.MINI, tourRunning = true).copy(tour = TourState(1_700.0, 878, paused = false)),
                PlanCallbacks())
        }
    }

    @Test fun endTourConfirm() = paparazzi.snapshot {
        OnPathTheme {
            // the sheet opens from Navigate ("Tour beenden" in the unlocked status card)
            NavFrame(navUi, actions = true, lock = true)
            // variant A (owner 2026-11-06): numbers in one line, Save, Weiterfahren | Löschen – no scrolling; nothing about
            // the plan (owner 2026-11-06: the tour and the plan are two things)
            EndTourDialog({}, {}, {}, activity = Activity.HIKE, stats = EndStats(12_480.0, 16_560, 842.0), inline = true)
        }
    }

    /** Navigate: what is left on top, recording chip, slide-to-plan at the bottom. */
    fun navigate() = paparazzi.snapshot { NavFrame(navUi) }

    /** Navigate without a recording (e.g. an unfinished tour being asked about): the slider says only "Change route". */
    fun navigateNotRecording() = paparazzi.snapshot { NavFrame(navUi.copy(recordedM = null)) }

    /** Slider dragged half way (springs back on release). */
    @Test fun navigateSlideHalf() = paparazzi.snapshot { NavFrame(navUi, slide = 0.5f) }

    // --- Re-routing while navigating (owner: ask every time, nothing disappears by itself) ---
    private val hint = com.onpath.app.navigation.RouteHint(120.0, 45.0, GeoPoint(46.68, 11.13))
    private val question = com.onpath.app.navigation.NavPrompt.Question(1, 350.0, 600.0, 20.0, emptyList(), 900.0, 2_000.0, offM = 118.0)

    /** While off route the service says "not on route" (no stale time): the status card keeps only the recording line. */
    private val offUi = navUi.copy(toGo = ToGo(0.0, 0.0, 0.0, 120.0, state = com.onpath.app.time.EstimateState.NOT_ON_ROUTE))

    /** Off route confirmed, the way back is being computed (usually < 1 s): ONE amber card (owner C1). */
    @Test fun navigateOffRouteSearching() = paparazzi.snapshot {
        NavFrame(offUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.Searching, hint, arrowDeg = 45f)))
    }

    /** No fix for 4 min: the amber "No GPS · position 4 min old" line, the time greyed "Time paused". */
    @Test fun navigateNoGps() = paparazzi.snapshot {
        NavFrame(navUi.copy(toGo = navUi.toGo!!.copy(state = com.onpath.app.time.EstimateState.PAUSED,
            pausedBecause = com.onpath.app.time.PauseReason.NO_GPS.text), arriveAt = "16:40", waitingGps = true, fixAgeS = 250))
    }

    /** Tour started indoors: what is left counts from the Wi-Fi fix, the amber line says how rough it is (owner). */
    fun navigateApproximatePosition(fix: com.onpath.app.navigation.Provisional.Fix =
        com.onpath.app.navigation.Provisional.Fix(com.onpath.app.navigation.Provisional.Source.WIFI, 80)) = paparazzi.snapshot {
        NavFrame(navUi.copy(recordedM = 0.0, elapsedS = 40, arriveAt = "16:40", approx = approxLine(fix)))
    }

    /** „Akku reicht wohl nicht bis zum Ziel“ (Chriss 2026-11-28, picture akku-varianten, R-10): [Nein danke] [Sparen]. */
    fun navigateBatteryQuestion() = paparazzi.snapshot { NavFrame(navUi.copy(arriveAt = "16:40", battery = BatteryAskUi("2:54 h", 31, "1:50 h"))) }

    /** The question: stays until answered or back on the route; big buttons in thumb reach above the map controls. */
    fun navigateRerouteQuestion() = paparazzi.snapshot {
        NavFrame(navUi.copy(offRoute = OffRouteUi(question, hint)))
    }

    /** A shorter way back that starts on a way 300 m away. */
    @Test fun navigateRerouteQuestionShorter() = paparazzi.snapshot {
        NavFrame(navUi.copy(offRoute = OffRouteUi(question.copy(extraM = -800.0, rejoinInM = 1_250.0, startOffM = 300.0), hint)))
    }

    /** The way back starts by turning round: U-turn sign + "turn round" in the question. */
    @Test fun navigateRerouteQuestionTurnRound() = paparazzi.snapshot {
        NavFrame(navUi.copy(offRoute = OffRouteUi(question.copy(turnRound = true), hint)))
    }

    /**
     * The next route point now lies behind (StopSkip, borderline): "Off route – re-plan?" · "Via stop 3: +1.4 km" –
     * Yes / Yes, skip stop 3 + Keep original (owner 2026-10-30).
     */
    fun navigateRerouteSkipStop() = paparazzi.snapshot {
        NavFrame(navUi.copy(offRoute = OffRouteUi(question.copy(skipStop = 2, via = question.copy(extraM = question.extraM + 1_400.0)), hint)))
    }

    /** The same for a named stop: "Yes, skip Gasthof Hochmuth" wraps to two lines (at a large font: "stop 3"). */
    fun navigateRerouteSkipStopNamed() = paparazzi.snapshot {
        NavFrame(navUi.copy(offRoute = OffRouteUi(question.copy(skipStop = 2, skipName = "Gasthof Hochmuth",
            via = question.copy(extraM = question.extraM + 1_400.0)), hint)))
    }

    /**
     * Never on the route yet, 31 km from its start (owner 2026-10-31, field: tour started at home): a calm question –
     * no vibration, no off-route card – "Route starts 31 km away" · "south-west (direct) · recording" · Just record / Guide me.
     * The status card says the same number: "Not on the route yet · Start 31 km away" (not the line's nearest 28.4 km).
     */
    private val farUi = navUi.copy(toGo = ToGo(0.0, 0.0, 0.0, 28_400.0, state = com.onpath.app.time.EstimateState.NOT_ON_ROUTE,
        startM = 30_600.0),
        recordedM = 0.0, elapsedS = 40, activity = Activity.BIKE_TOURING)
    private val farHint = com.onpath.app.navigation.RouteHint(30_600.0, 225.0, GeoPoint(46.4, 10.9))

    fun navigateFarStart() = paparazzi.snapshot {
        NavFrame(farUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.FarStart(1, 30_600.0, 225.0), farHint, arrowDeg = -135f)))
    }

    /** Beyond the phone's limit (Chriss 2026-11-29, picture b): why, and only "Go on without a route". */
    @Test fun navigateFarStartTooFar() = paparazzi.snapshot {
        NavFrame(farUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.FarStart(1, 828_000.0, 180.0), farHint, arrowDeg = -135f)))
    }

    /** "Guide me" tapped: the way to the start is being computed (spinner, "Guide me" waits). */
    @Test fun navigateFarStartSearching() = paparazzi.snapshot {
        NavFrame(farUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.FarStart(1, 30_600.0, 225.0, searching = true), farHint, arrowDeg = -135f)))
    }

    /** "Guide me" found no way: the red note with OK where the question was; recording goes on. */
    fun navigateLeadFailed() = paparazzi.snapshot {
        NavFrame(farUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.LeadFailed(2), farHint, arrowDeg = -135f)))
    }

    /** No way back found: arrow + distance to the route (arrow relative to the map). */
    @Test fun navigateOffRouteNoWay() = paparazzi.snapshot {
        NavFrame(offUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.NoWay(com.onpath.app.navigation.Rerouter.Reason.NO_WAY),
            hint, arrowDeg = 45f)))
    }

    /** Outside the routing data (R-12). */
    @Test fun navigateOffRouteNoData() = paparazzi.snapshot {
        NavFrame(offUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.NoWay(com.onpath.app.navigation.Rerouter.Reason.NO_DATA),
            hint.copy(distanceM = 640.0, bearingDeg = 250.0), arrowDeg = -110f)))
    }

    /** "Keep original" chosen: arrow banner, asked again only much later. */
    @Test fun navigateOffRouteKept() = paparazzi.snapshot {
        NavFrame(offUi.copy(offRoute = OffRouteUi(com.onpath.app.navigation.NavPrompt.Kept, hint, arrowDeg = 160f)))
    }

    /** Roundabout with its exit: roundabout sign + "Roundabout · exit 2 in 120 m". */
    @Test fun navigateRoundabout() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.RIGHT, 120.0, roundabout = 2, roundaboutAngle = 5f)))
    }

    /** The drawn roundabout for other exits: 1st right, 3rd left. */
    @Test fun navigateRoundaboutExits() = paparazzi.snapshot {
        androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
            for ((e, a) in listOf(1 to 80f, 2 to 0f, 3 to -85f, 4 to -170f)) RoundaboutSign(e, a, Modifier.size(64.dp))
        }
    }

    /** Next-turn hint above the remaining strip; heading-up orientation button (navigation arrow). */
    @Test fun navigateTurn() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.RIGHT, 120.0)))
    }

    /** The way word the voice says, on the card too (owner idea 2026-11-01): "Left onto the cycle path". */
    fun navigateTurnOnto() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.LEFT, 150.0, onto = com.onpath.app.navigation.WayKind.CYCLEWAY)))
    }

    /** The next stop before the next turn (owner 2026-11-03): "1,2 km · Stopp 2 · Leiteralm" with the stop's sign. */
    fun navigateNextStop() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.SLIGHT_RIGHT, 1_200.0,
            stop = StopAhead(2, "Leiteralm", false, 1_200.0))))
    }

    /** The goal next, named: "Ziel · Gasthof Hochmuth" with the dark red flag sign. */
    fun navigateNextGoal() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.SLIGHT_RIGHT, 650.0,
            stop = StopAhead(4, "Gasthof Hochmuth", true, 650.0))))
    }

    /** North-up orientation button ("N" needle) and a slight-left hint close by. */
    @Test fun navigateNorthUp() = paparazzi.snapshot {
        NavFrame(navUi.copy(turn = TurnHint(com.onpath.app.routing.TurnKind.SLIGHT_LEFT, 40.0), headingUp = false))
    }

    /** Free recording (no route), paused from the notification. */
    /** After the slide (owner 2026-11-02, #17 C): green Pause · blue Change route · red End, ✕ above on the right. */
    /** Unlocked (owner 2026-11-05, Navigate C): Pause / Tour beenden in the status card, "Plan ändern" where the slider was. */
    fun navigateActionsOpen() = paparazzi.snapshot { NavFrame(navUi, actions = true) }

    /**
     * Stopped inside the unlock window (owner 2026-11-07: one held Anhalten opens the bar, 10 s since 2026-11-08): pale =
     * hold, strong = tap – green "▶ Weiter", dark green "■ Tour beenden", blue "✎ Planen", all on a plain tap
     * ([com.onpath.app.domain.tour.UnlockWindow.needsHold]).
     */
    fun navigatePausedOpen() = paparazzi.snapshot { NavFrame(pausedUi, actions = true) }

    /**
     * Locked and stopped (owner 2026-11-07, "Anhalten" variant 5): the card's head "⏸ Angehalten seit 14:32"
     * (no calm line under it, owner 2026-11-18), a thin line, the numbers, "Bisher 5,3 km · in Bewegung 1:12"; at the bottom the
     * pale held buttons "▶ Weiter" (pale green too, owner 2026-11-08) over "■ Tour beenden | ✎ Planen" (EN in one row).
     */
    @Test fun navigatePausedLocked() = paparazzi.snapshot { NavFrame(pausedUi) }
    /** Stopped as on a phone – with the arrival clock ([StatusCardPhoneScreenshotTest]). */
    fun navigatePausedLockedArrive() = paparazzi.snapshot { NavFrame(pausedUi.copy(arriveAt = "16:40")) }
    /** Moving, with the arrival clock ([StatusCardPhoneScreenshotTest]). */
    fun navigateArrive() = paparazzi.snapshot { NavFrame(navUi.copy(arriveAt = "16:40")) }

    /**
     * Locked, right after a short tap on "Anhalten" (owner 2026-11-07, 09:30): "Gedrückt halten" in a strong walnut pill
     * right above the tapped button (+ a tick on the phone). At rest nothing is over the light buttons (the other frames).
     */
    fun navigateLockedHint() = paparazzi.snapshot {
        androidx.compose.runtime.CompositionLocalProvider(LocalHoldHintShown provides true) { NavFrame(navUi) }
    }

    /** Without a recording, unlocked: only "Plan ändern". */
    fun navigateNotRecordingOpen() = paparazzi.snapshot { NavFrame(navUi.copy(recordedM = null), actions = true) }

    /** Settings → Navigation "Sperre beim Navigieren" off (owner 2026-11-05): no slider, the three actions at once. */
    /** The lock off (owner 2026-11-06, variant 2): no buttons in the card, "⏸ Anhalten | ✎ Planen" at the bottom. */
    fun navigateLockOff() = paparazzi.snapshot { NavFrame(navUi, lock = false) }
    /** The lock off, stopped: "▶ Weiter · ■ Tour beenden · ✎ Planen" as plain buttons – ending only out of a stop. */
    fun navigateLockOffPaused() = paparazzi.snapshot { NavFrame(pausedUi, lock = false) }

    /** A free tour stopped: the same head, no route numbers; no moving time → "seit 0:30 h unterwegs". */
    fun navigateFreePaused() = paparazzi.snapshot {
        NavFrame(NavUi(recordedM = 2_150.0, elapsedS = 1820, paused = true, pausedSinceMs = STOPPED_AT))
    }

    /** A tour without a route (owner 2026-11-27, like Komoot / Strava): only time and distance, big – no label. */
    fun navigateFreeTour() = paparazzi.snapshot { NavFrame(NavUi(recordedM = 2_150.0, elapsedS = 1820, paused = false)) }

    /**
     * The empty plan during a tour – only when Planen is tapped in a tour without a route: emptying the plan itself goes
     * back to Navigate (owner 2026-11-27, no „Tour läuft noch“ sheet any more); "Weiter geht's" back to the tour.
     */
    @Test fun planEmptyDuringTour() = paparazzi.snapshot {
        Frame(editing = true, route = false) {
            PlanPanel(PlanUi(0, null, false, null, canUndo = true, canRedo = false, activity = Activity.HIKE, tourRunning = true,
                tour = TourState(1_700.0, 878, paused = false), size = PlanSize.MINI), PlanCallbacks())
        }
    }

    // --- Activity while navigating (owner: a wrong activity is a disaster) ---
    // owner 2026-11-07: nothing is routed before a row is chosen – E-bike tapped (no route found), then MTB (routing)
    private val checkUi = ActivityCheckUi(Activity.HIKE, 3, listOf(
        ActivityRow(Activity.BIKE_TOURING, 3, ActivityRowState.Idle),
        ActivityRow(Activity.BIKE_TREKKING, 3, ActivityRowState.Idle),
        ActivityRow(Activity.EBIKE, 3, ActivityRowState.Failed(Txt.s(Res.string.msg_check_no_route))),
        ActivityRow(Activity.MTB, 3, ActivityRowState.Checking),
        ActivityRow(Activity.EMTB, 3, ActivityRowState.Idle),
    ))

    /** Tap the activity icon, then a row: only the tapped row is routed (spinner); one found no route. */
    fun navigateActivitySheet() = paparazzi.snapshot { NavFrame(navUi.copy(activityCheck = checkUi)) }

    /** Riding a bike during a tour: Hike's T1–T5 under its row (owner 2026-11-06, flow map K1). */
    fun navigateActivitySheetHikeLevels() = paparazzi.snapshot {
        // T3 tapped: the Hike row alone is routed for it
        NavFrame(navUi.copy(activity = Activity.BIKE_TREKKING, activityCheck = ActivityCheckUi(Activity.BIKE_TREKKING, 3, listOf(
            ActivityRow(Activity.BIKE_TOURING, 3, ActivityRowState.Idle),
            ActivityRow(Activity.MTB, 3, ActivityRowState.Idle),
            ActivityRow(Activity.HIKE, 3, ActivityRowState.Checking),
        ))))
    }

    /** Opened a moment ago: nothing routed yet (owner 2026-11-07), every row plain until one is chosen. */
    @Test fun navigateActivitySheetChecking() = paparazzi.snapshot {
        NavFrame(navUi.copy(activity = Activity.BIKE_TREKKING, activityCheck = ActivityCheckUi(Activity.BIKE_TREKKING, 3,
            Activity.entries.filter { it != Activity.BIKE_TREKKING }.map { ActivityRow(it, 3, ActivityRowState.Idle) },
            note = "Waiting for GPS…")))
    }

    /** MTB chosen: the dashed proposal with the usual question (stays until answered). */
    @Test fun navigateActivitySwitchQuestion() = paparazzi.snapshot {
        val proposed = com.onpath.app.navigation.NavSession.start(com.onpath.app.navigation.NavKind.PLAN, "Route", Activity.MTB, 3, routePts)
        val q = question.copy(extraM = 1_200.0, legM = 8_600.0, startOffM = 10.0,
            switch = com.onpath.app.navigation.ActivitySwitch(Activity.MTB, 3, proposed, 38 * 60.0))
        NavFrame(navUi.copy(offRoute = OffRouteUi(q)))
    }

    /** The plan's primary button names the activity. */
    @Test fun planStartTrekking() = paparazzi.snapshot {
        Frame { PlanPanel(planUi().copy(activity = Activity.BIKE_TREKKING), PlanCallbacks()) }
    }

    /**
     * Bike chips show a short name; a long day tour must still show time AND distance in full – with
     * the longest bike name, Gravel bike (its chip says "Gravel" so the distance fits).
     */
    fun planChipLongBikeTour() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(r = route.copy(distanceM = 112_480.0, durationS = 12.6 * 3600))
            .copy(activity = Activity.BIKE_TREKKING), PlanCallbacks()) }
    }

    /**
     * The hiking chip names the activity in every language ("Hike · T3" / "Wandern · T3", owner 2026-10-30) – a long
     * day hike must still show time AND distance in full beside it.
     */
    fun planChipLongHike() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(r = route.copy(distanceM = 28_740.0, durationS = 10.4 * 3600)).copy(sac = 3), PlanCallbacks()) }
    }

    /**
     * "Du bist angekommen." (owner 2026-11-07): the numbers, "Weiter aufzeichnen" | "Tour beenden" in one row (confirm
     * right), the quiet red "Tour löschen" with the bin note under them.
     */
    @Test fun arrival() = paparazzi.snapshot {
        OnPathTheme {
            NavFrame(navUi.copy(toGo = ToGo(30.0, 0.0, 60.0, 5.0)))
            ArrivalDialog({}, {}, {}, activity = Activity.HIKE, stats = EndStats(12_480.0, 16_560, 842.0), inline = true)
        }
    }

    /** Way types & surfaces opened by the user. */
    @Test fun breakdownExpanded() = paparazzi.snapshot {
        Frame { Column(Modifier.padding(16.dp)) { RouteBreakdown(route.wayTypes, route.surfaces, initiallyExpanded = true) } }
    }

    /** Plan panel without breakdown data (older engine / straight lines): bars are not shown. */
    @Test fun planNoBreakdown() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(r = route.copy(wayTypes = emptyList(), surfaces = emptyList())), PlanCallbacks()) }
    }

    @Test fun planError() = paparazzi.snapshot {
        Frame {
            PlanPanel(planUi(2, route.copy(legs = listOf(PlannedLeg(routePts.take(2), true)), wayTypes = emptyList(), surfaces = emptyList()),
                routing = true,
                error = "Point 1 → 2: no path found"),
                PlanCallbacks())
        }
    }

    /**
     * A stretch without a route on the phone's plan sheet, the planner's situations (route-not-ready rule 2, captain 2026-12-04):
     * A the router said there is no way („kein Weg gefunden“, nothing tried again, no button); B not worked out (an engine
     * failure) – tried once more by itself: only the normal calculating state, no line, no numbers (owner 2026-12-05); C not
     * worked out twice – „Route von Punkt 1 bis Punkt 2 konnte nicht berechnet werden.“ with a filled „Route erneut berechnen“
     * (NotRoutedRetry). D, the user's own stop, is [planNotRoutedLong] / [NotRoutedBarTest] („Berechnen“). The leg is drawn
     * straight (dotted).
     */
    private fun planLegLine(error: String?, retryAsk: Boolean = false, routing: Boolean = false) = paparazzi.snapshot {
        Frame {
            PlanPanel(planUi(2, route.copy(legs = listOf(PlannedLeg(routePts.take(2), true)), wayTypes = emptyList(), surfaces = emptyList()),
                routing = routing, error = error).copy(retryAsk = retryAsk), PlanCallbacks())
        }
    }
    fun planLegNoWay() = planLegLine(Txt.s(Res.string.plan_leg_error, 1, 2, Txt.s(Res.string.plan_leg_no_path)))
    fun planLegNotWorkedOut() = planLegLine(null, routing = true)
    @Test fun planLegNotWorkedOutAsk() = planLegLine(Txt.s(Res.string.plan_leg_not_routed, 1, 2), retryAsk = true)
    /** C with two legs not worked out: the first named, „(+1 weitere)“ (PlanGaps.withMore, as for the gaps). */
    fun planLegNotWorkedOutMore() = planLegLine(com.onpath.app.domain.PlanGaps.withMore(Txt.s(Res.string.plan_leg_not_routed, 1, 2), 1), retryAsk = true)

    /** Fresh install: routing data still loading – a plain notice, never a file path. */
    @Test fun planRoutingDataLoading() = paparazzi.snapshot {
        Frame {
            PlanPanel(planUi(2, route.copy(legs = listOf(PlannedLeg(routePts.take(2), true)), wayTypes = emptyList(), surfaces = emptyList()),
                error = com.onpath.app.data.RoutingDataNotice.LOADING), PlanCallbacks())
        }
    }

    /** The summary step (where a plan opens): chip · time · km, the route lines, the icon row, the 48 dp Start. */
    @Test fun planMini() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI), PlanCallbacks()) }
    }

    private val bikeRoute get() = route.copy(distanceM = 94_200.0, durationS = 4 * 3600.0 + 40 * 60)
    private val bikeHints = listOf(RouteSpot(SpotKind.PUSH, 13, 20, 0.0, 210.0), RouteSpot(SpotKind.STEPS, 30, 31, 3000.0, 3010.0),
        RouteSpot(SpotKind.STEPS, 50, 51, 5000.0, 5010.0))
    private fun bikePlan(size: PlanSize) = planUi(r = bikeRoute, size = size).copy(activity = Activity.BIKE_TOURING,
        warnText = RouteWarnings.text(bikeHints, 2), warnCount = RouteWarnings.count(bikeHints))

    /** Owner 2026-10-31: the tightened summary step – icon + word side by side, "Close", Start 48 dp. */
    fun planSummaryBike() = paparazzi.snapshot { Frame { PlanPanel(bikePlan(PlanSize.MINI), PlanCallbacks()) } }

    /** Owner 2026-10-31: rolled up – ONE row "🚲 4 h 40 min · 94.2 km ⚠2 [▶ Start]", the map almost free. */
    fun planCollapsed() = paparazzi.snapshot { Frame { PlanPanel(bikePlan(PlanSize.COLLAPSED), PlanCallbacks()) } }

    /** Rolled up with a point the route does not reach: the red ✕ beside the ⚠ count. */
    @Test fun planCollapsedGap() = paparazzi.snapshot {
        Frame { PlanPanel(bikePlan(PlanSize.COLLAPSED).copy(gapText = "Last 180 m to “Taser Alm”: no way for Bike"), PlanCallbacks()) }
    }

    /** The profile step and the points step of the same bike plan. */
    fun planProfileBike() = paparazzi.snapshot { Frame { PlanPanel(bikePlan(PlanSize.COMPACT), PlanCallbacks()) } }

    /**
     * A point the route does not reach, and what does (owner 2026-11-07, "Meran → Mutkopf" at Hike T1): the red line
     * "② erst ab T2 erreichbar" with a › (tap = the map shows the section), no button. Texts from [PlanGaps.reachText].
     */
    private fun reachPlan(fix: com.onpath.app.routing.PlanReach.Fix, a: Activity, more: Boolean = false, detourM: Double? = null): PlanUi {
        val g = PlanGap(1, GeoPoint(46.71077, 11.13787), GeoPoint(46.7058, 11.1374), 552.0)
        val gaps = if (more) listOf(g, g.copy(index = 2)) else listOf(g)
        return planUi(n = 2, size = PlanSize.MINI).copy(activity = a, sac = 1,
            gapText = PlanGaps.reachText(gaps, com.onpath.app.routing.PlanReach(1, fix, emptyList()),
                listOfNotNull(detourM?.let { com.onpath.app.routing.PlanDetour(1, it, emptyList(), 2) })))
    }
    private fun reachShot(fix: com.onpath.app.routing.PlanReach.Fix, a: Activity, more: Boolean = false, detourM: Double? = null) =
        paparazzi.snapshot { Frame(act = a, sac = 1) { PlanPanel(reachPlan(fix, a, more, detourM), PlanCallbacks()) } }
    /** His Mutkopf plan at T1: not reached, and the level makes the long way; the longest form with a second gap. */
    @Test fun planReachHikeDetour() = reachShot(com.onpath.app.routing.PlanReach.Fix.Level(2), Activity.HIKE, detourM = 17_400.0)
    @Test fun planReachHikeDetourMore() = reachShot(com.onpath.app.routing.PlanReach.Fix.Level(2), Activity.HIKE, more = true, detourM = 17_400.0)
    @Test fun planReachHike() = reachShot(com.onpath.app.routing.PlanReach.Fix.Level(2), Activity.HIKE)
    /** The longest text: a bike plan only walking reaches; with a second gap "(+1 more)". */
    @Test fun planReachOnFoot() = reachShot(com.onpath.app.routing.PlanReach.Fix.OnFoot(2), Activity.MTB, more = true)
    @Test fun planReachBike() = reachShot(com.onpath.app.routing.PlanReach.Fix.Bike(Activity.BIKE_TREKKING), Activity.BIKE_TOURING)

    /**
     * A point the T level sends on a long detour (owner 2026-11-21, his words from the picture, variant A): "② macht 4,2 km
     * Umweg – mit Wandern T2 kürzer" (its reason since 2026-11-24); the longest text with "(+1 weitere)". Texts from [PlanGaps.detourText].
     */
    private fun detourShot(vararg extraM: Double) = paparazzi.snapshot {
        val detours = extraM.mapIndexed { i, m -> com.onpath.app.routing.PlanDetour(i + 1, m, emptyList(), 2) }
        Frame(act = Activity.HIKE, sac = 1) {
            PlanPanel(planUi(n = 3, size = PlanSize.MINI).copy(activity = Activity.HIKE, sac = 1, gapText = PlanGaps.detourText(detours)), PlanCallbacks())
        }
    }
    @Test fun planDetourHike() = detourShot(4200.0)
    @Test fun planDetourHikeMore() = detourShot(12_400.0, 3_100.0)

    /** A point the route does not reach – one red bold line in the small sheet (no message box). */
    @Test fun planGapSmall() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(activity = com.onpath.app.routing.Activity.BIKE_TREKKING,
            gapText = "Last 180 m to “Taser Alm”: no way for Gravel bike"), PlanCallbacks()) }
    }

    /** Route hints: a ferry on the route – amber line first, before the way warnings. */
    fun planFerryHint() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(activity = Activity.BIKE_TOURING,
            warnText = RouteWarnings.text(listOf(RouteSpot(SpotKind.FERRY, 40, 41, 6200.0, 6516.0),
                RouteSpot(SpotKind.FORD, 60, 60, 9100.0, 9100.0)), 3)), PlanCallbacks()) }
    }

    /** The list behind the amber line with the route hints: ferry, construction, ford, stile. */
    fun routeSpotsListHints() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                androidx.compose.material3.Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 1.dp) {
                    Column(Modifier.padding(top = 24.dp)) {
                        RouteSpotsList(listOf(
                            RouteSpot(SpotKind.CONSTRUCTION, 3, 5, 800.0, 840.0),
                            RouteSpot(SpotKind.FERRY, 40, 41, 6200.0, 6516.0),
                            RouteSpot(SpotKind.FORD, 60, 60, 9100.0, 9100.0),
                            RouteSpot(SpotKind.BARRIER, 70, 70, 11_430.0, 11_430.0, RouteWarnings.BARRIERS.indexOf("stile")),
                        ), sac = 2, onShow = {})
                    }
                }
            }
        }
    }

    /** Safety audit batch B: the amber warning line, under the red "not possible" line. */
    @Test fun planWarningsWithGap() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(size = PlanSize.MINI).copy(activity = com.onpath.app.routing.Activity.BIKE_TREKKING,
            gapText = "Last 180 m to “Taser Alm”: no way for Gravel bike",
            warnText = "1.2 km pushing · steps · 2 steep sections"), PlanCallbacks()) }
    }

    /**
     * Owner 2026-11-06 (Pixel): Reverse / Round trip – while the route is calculated the sheet keeps its height: the old
     * profile and the lines stay faded, the bar runs in the plan row's hairline. [planRecalculating] and
     * [planRecalculatingBefore] must have their sheet edge on the same pixel row.
     */
    fun planRecalculatingBefore() = paparazzi.snapshot {
        Frame { PlanPanel(planUi().copy(warnText = "1.2 km pushing · steps",
            changedText = RouteWarnings.changedText(com.onpath.app.routing.Activity.HIKE, 2)), PlanCallbacks()) }
    }
    fun planRecalculating() = paparazzi.snapshot {
        Frame { PlanPanel(planUi(routing = true).copy(warnText = "1.2 km pushing · steps",
            changedText = RouteWarnings.changedText(com.onpath.app.routing.Activity.HIKE, 2)), PlanCallbacks()) }
    }

    /** The grey INFO line after an activity change. */
    @Test fun planRouteChanged() = paparazzi.snapshot {
        Frame { PlanPanel(planUi().copy(activity = com.onpath.app.routing.Activity.BIKE_TREKKING,
            changedText = RouteWarnings.changedText(com.onpath.app.routing.Activity.BIKE_TREKKING, 3)), PlanCallbacks()) }
    }

    /** The list behind the amber line (shown in a bottom sheet over the map). */
    @Test fun routeSpotsList() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                androidx.compose.material3.Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), tonalElevation = 1.dp) {
                    Column(Modifier.padding(top = 24.dp)) {
                        RouteSpotsList(listOf(
                            RouteSpot(SpotKind.PUSH, 13, 20, 0.0, 350.0),
                            // owner #7 A: a paved footway without a bicycle tag
                            RouteSpot(SpotKind.FOOTWAY, 23, 25, 820.0, 980.0),
                            RouteSpot(SpotKind.STEEP, 0, 5, 1200.0, 1350.0, 28),
                            RouteSpot(SpotKind.ABOVE_T, 6, 9, 3420.0, 3640.0, 4),
                            RouteSpot(SpotKind.ABOVE_T, 10, 12, 5100.0, 5180.0, 5),
                            RouteSpot(SpotKind.STEPS, 21, 22, 7020.0, 7060.0),
                        ), sac = 2, onShow = {})
                    }
                }
            }
        }
    }

    /** Map overlay over the plan screen, anchored at a fake marker / POI dot drawn at [anchorDp]. */
    @Composable
    private fun OverlayFrame(dotColor: androidx.compose.ui.graphics.Color?, anchorDp: androidx.compose.ui.unit.DpOffset, empty: Boolean = false,
                             ring: Boolean = false,
                             /** The hold menu of a spot (owner 2026-11-15): its ring and the menu beside it ([HoldAddOverlay]). */
                             beside: Boolean = false,
                             /** The found place's menu (MapOverlayHost → PinMenuOverlay: above the pin, else a card); null = its name chip. */
                             pinMenu: (@Composable (card: Boolean) -> Unit)? = null,
                             content: @Composable () -> Unit = {}) {
        Frame(route = false) { PlanPanel(if (empty) planUi(n = 0, r = null) else planUi(), PlanCallbacks()) }
        val d = androidx.compose.ui.platform.LocalDensity.current
        // the place on the screen; PinMenuOverlay may move the map (its content) to make room above the pin
        var a by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(with(d) { androidx.compose.ui.geometry.Offset(anchorDp.x.toPx(), anchorDp.y.toPx()) })
        }
        if (dotColor != null) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawCircle(androidx.compose.ui.graphics.Color.White, 13.dp.toPx(), a)
            drawCircle(dotColor, 11.dp.toPx(), a)
        }
        val top = with(d) { 160.dp.roundToPx() }
        val bottom = with(d) { 300.dp.roundToPx() }
        // the found place's pin – the map's own drawing (MapController.setSearchMark) – and its name chip or its menu
        // (MapOverlayHost)
        if (ring) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { c ->
                    com.onpath.app.map.CandidateMarker.draw(c.nativeCanvas, a.x, a.y, density,
                        android.graphics.Color.parseColor(com.onpath.app.map.MapController.ROUTE_COLOR))
                }
            }
            if (pinMenu == null) PinChipAt(a, topPx = top, bottomPx = bottom) { PinChip(shared.title(), onClick = {}) }
            else PinMenuOverlay("menu", a, with(d) { com.onpath.app.map.CandidateMarker.PIN_HEIGHT_DP.dp.toPx() }, top, bottom,
                onGone = {}, onPan = { a = a.copy(y = a.y + it) }, content = pinMenu)
        } else if (beside) {
            HoldAddOverlay(a, topPx = top, bottomPx = bottom, content = content)
        } else {
            AnchoredOverlay(a, topPx = top, bottomPx = bottom, content = content)
        }
    }

    /**
     * Hold on a POI in Plan (owner 2026-11-15, variant A; 2026-11-17): in doubt „Insert“ and „New destination“, one line
     * each, the cheaper first and tinted; in a clear case only the matching row ([PlaceAddMenu.planningRows]).
     * Not a test of its own any more (the rows are cells of [PlaceMenusGalleryTest]); drawn by
     * [PlaceAddMenuLargeFontGermanTest] for the placement at the largest font.
     */
    fun placeAddMenu(vararg items: PlaceAddMenu.Item) = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(OnPathColors.Rec, androidx.compose.ui.unit.DpOffset(110.dp, 400.dp)) {
                PoiMenu(com.onpath.app.poi.Poi("n1", "cafe", "Waldcafé", 46.68, 11.25), onAdd = {}, onGoogle = {},
                    menu = PlaceAddMenu.Menu(items.toList()))
            }
        }
    }

    /** In doubt (both about equal), inserting the cheaper: „Insert“ first and tinted, „New destination“ plain under it. */
    fun poiMenu() = placeAddMenu(PlaceAddMenu.Item.ADD_STOP, PlaceAddMenu.Item.NEW_DESTINATION)

    /** A hold on the empty map in doubt (owner 2026-11-15): only the two rows, the likelier first and tinted, no title. */
    fun holdAddMenuShot(stopFirst: Boolean = true) = paparazzi.snapshot {
        OnPathTheme {
            val items = if (stopFirst) listOf(PlaceAddMenu.Item.ADD_STOP, PlaceAddMenu.Item.NEW_DESTINATION)
                else listOf(PlaceAddMenu.Item.NEW_DESTINATION, PlaceAddMenu.Item.ADD_STOP)
            // the spot left of the middle: the menu right of it; the second case right of the middle: left of it
            OverlayFrame(null, androidx.compose.ui.unit.DpOffset(if (stopFirst) 60.dp else 290.dp, 420.dp), beside = true) {
                HoldAddMenu(PlaceAddMenu.Menu(items), onAddStop = {}, onNewDestination = {})
            }
        }
    }

    @Test fun holdAddMenu() = holdAddMenuShot()
    @Test fun holdAddMenuGoalFirst() = holdAddMenuShot(stopFirst = false)

    /** A POI kind's map symbol cut from the bundled sprite, as PoiSprite.badge does on the phone. */
    private fun mapSymbol(kind: String): androidx.compose.ui.graphics.ImageBitmap {
        val json = java.io.File("src/main/assets/${com.onpath.app.poi.PoiSprite.JSON}").readText()
        val r = com.onpath.app.poi.PoiSprite.rect(json, kind)!!
        val png = java.io.File("src/main/assets/${com.onpath.app.poi.PoiSprite.PNG}").readBytes()
        val sheet = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
        return android.graphics.Bitmap.createBitmap(sheet, r.x, r.y, r.w, r.h).asImageBitmap()
    }

    /**
     * The POI details (owner 2026-11-17): the header shows the symbol the map draws (the sprite's burger for a snack bar,
     * not the glyph ♨); the glyph only when the sprite cannot be read.
     */
    @Test fun poiDetailsMapSymbol() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.surface)) {
                com.onpath.app.poi.PoiDetails(
                    com.onpath.app.poi.Poi("n1", "fast_food", "Curry 73", 51.16, 6.94, openingHours = "Mo-Sa 11:00-21:00"),
                    onClose = {}, symbol = com.onpath.app.poi.PoiSymbol(mapSymbol("fast_food"), true))
            }
        }
    }

    @Test fun poiDetailsGlyphWhenTheSpriteIsMissing() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.surface)) {
                com.onpath.app.poi.PoiDetails(
                    com.onpath.app.poi.Poi("n1", "fast_food", "Curry 73", 51.16, 6.94, openingHours = "Mo-Sa 11:00-21:00"),
                    onClose = {}, symbol = com.onpath.app.poi.PoiSymbol(null, true))
            }
        }
    }

    /** A place shared from Google Maps: once the map is there its ring's menu opens by itself (SharedPlaceMenu). */
    private val shared = com.onpath.app.search.Place("shared:46.6712,11.1598", "Gelateria Costantin", "other", 46.6712, 11.1598)
    private val sharedAddress = "Freiheitsstraße 10, 39012 Meran"

    /**
     * The found place's menu frames (owner 2026-11-13, PinMenuOverlay) show the pin where it ends up: in the app the map
     * moves it down so the menu fits above it (PinMenuPlace.panPx), or up above the card – effects do not run in
     * Paparazzi, so the frame starts there. Normal font: low enough for the menu above; the largest font: the card.
     */
    internal companion object {
        const val PIN_MENU_Y = 520
        const val PIN_CARD_Y = 320
    }

    /** Shared place, plan with points: "Add as new destination" (AddPreview.label, like a hold on the ring). */
    fun sharedPlaceMenu(pinY: Int = PIN_MENU_Y) = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(null, androidx.compose.ui.unit.DpOffset(195.dp, pinY.dp), ring = true, pinMenu = { card ->
                PoiMenu(shared.toPoi(), onAdd = {}, onGoogle = {}, onRemovePin = {}, card = card, address = sharedAddress.takeIf { card },
                    modifier = if (card) Modifier.fillMaxWidth() else Modifier,
                    addLabel = com.onpath.app.search.AddPreview.label(
                        com.onpath.app.routing.WaypointInsertion.Decision(3, com.onpath.app.routing.WaypointInsertion.Kind.DESTINATION), 3))
            })
        }
    }

    /** A found place (search hit / shared place, owner 2026-11-02): the blue pin and its name chip "Gelateria Costantin ›". */
    @Test fun foundPlacePin() = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(null, androidx.compose.ui.unit.DpOffset(195.dp, 430.dp), ring = true)
        }
    }

    /** Shared place, empty plan: "Start here · Go here · Open in Google Maps". */
    fun sharedPlaceMenuEmptyPlan(pinY: Int = PIN_MENU_Y) = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(null, androidx.compose.ui.unit.DpOffset(195.dp, pinY.dp), empty = true, ring = true, pinMenu = { card ->
                PoiMenu(shared.toPoi(), onAdd = {}, onGoogle = {}, emptyPlan = true, onRemovePin = {}, card = card,
                    address = sharedAddress.takeIf { card }, modifier = if (card) Modifier.fillMaxWidth() else Modifier)
            })
        }
    }

    /** The loop of a short wait (Chriss 2026-11-29, warten-vorschlag-3.png): the white pill in the middle of the map, nothing else moves. */
    @Test fun planWaitPill() = paparazzi.snapshot {
        OnPathTheme {
            Frame { PlanPanel(planUi(n = 4, routing = true), PlanCallbacks()) }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                com.onpath.app.ui.progress.WaitPill(str(Res.string.wait_title_route), Modifier.padding(bottom = 200.dp), still = 0.3f)
            }
        }
    }

    /** W1 (Pixel 7, 2026-11-30): the pill for the map of a place; the sheet's line and „Offline: loading“ are still words beside it. */
    @Test fun planWaitPillMap() = paparazzi.snapshot {
        OnPathTheme {
            Frame { PlanPanel(planUi(n = 2).copy(error = com.onpath.app.data.RoutingDataNotice.LOADING), PlanCallbacks()) }
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                com.onpath.app.ui.progress.WaitPill(str(Res.string.wait_title_map_place), Modifier.padding(bottom = 200.dp), still = 0.3f)
            }
        }
    }

    /** Hold on a middle point that is a POI (near the right edge): every option. */
    @Test fun pointMenuMiddlePoi() = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(OnPathColors.Route, androidx.compose.ui.unit.DpOffset(340.dp, 470.dp)) {
                PointMenu(1, 4, "Leiter Alm") {}
            }
        }
    }

    /** A round trip's point (owner 2026-11-27): one row „Als Start der Rundtour“, no line under it; „Google Maps ↗“. */
    @Test fun pointMenuRoundTrip() = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(OnPathColors.Route, androidx.compose.ui.unit.DpOffset(200.dp, 470.dp)) {
                PointMenu(2, 4, "Leiter Alm", roundTrip = true) {}
            }
        }
    }

    /** Destination near the top: the menu goes below it; Make starting point + Delete (no End route here). */
    @Test fun pointMenuDestination() = paparazzi.snapshot {
        OnPathTheme {
            OverlayFrame(OnPathColors.Bad, androidx.compose.ui.unit.DpOffset(180.dp, 170.dp)) {
                PointMenu(3, 4, null) {}
            }
        }
    }



    @Test fun track() = paparazzi.snapshot {
        Frame {
            TrackPanel(ShownTrack(1, "Waalweg Algund – Meran", listOf(routePts), emptyList(), 12_480.0, 842.0, 310.0, 4.6 * 3600),
                isFollowed = false, recording = false, activity = Activity.HIKE, {}, {}, onPlan = {}, onHighlight = {})
        }
    }


    /**
     * After "Tour speichern" (owner 2026-11-06, onpath.private#35): the slim box "Tour gespeichert" – name, numbers, moving
     * time / breaks / planned vs. needed, "In Meine Touren ›", OK. No delete, no export.
     */
    fun savedTourBox() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) { MapPlaceholder(Modifier.fillMaxSize()) }
            SavedTourDialog(Tour(2, TourKind.RECORDED, "Algund → Meran", 1_760_200_000_000, "HIKE", 3, 12_800.0, 840.0, 830.0,
                3.55 * 3600, "done", emptyList()),
                com.onpath.app.time.TourTimes(172 * 60.0, 41 * 60.0, 190 * 60.0, 172 * 60.0, startMs = 1_793_527_920_000L,
                    endMs = 1_793_527_920_000L + 245 * 60_000L), {}, {})
        }
    }

    /**
     * A recording that never got away from its start went to the recycle bin at the end (owner 2026-11-12): the sibling
     * of the saved box – "Kurze Aufzeichnung (12 m)", the bin line, Rückgängig · OK.
     */
    @Test fun shortRecordingBox() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) { MapPlaceholder(Modifier.fillMaxSize()) }
            ShortRecordingDialog(Tour(2, TourKind.RECORDED, "Tour 12 Nov 2026, 10:12", 1_760_200_000_000, "HIKE", 2, 12.0, 0.0, 0.0,
                95.0, "done", emptyList()), {}, {})
        }
    }

    /** A recorded tour ended before its first point (owner 2026-10-30): nothing to follow – "Start recording · Hike". */
    fun trackWithoutLine() = paparazzi.snapshot {
        Frame {
            TrackPanel(ShownTrack(1, "Tour 30 Oct, 09:14", emptyList(), emptyList(), 0.0, 0.0, 0.0, 0.0),
                isFollowed = false, recording = false, activity = Activity.HIKE, {}, {}, onHighlight = {})
        }
    }

    /** A Komoot import switched the activity: one grey INFO line says so. */
    @Test fun trackImportedActivityNote() = paparazzi.snapshot {
        Frame {
            TrackPanel(ShownTrack(1, "Komoot – Hirzer Bergtour", listOf(routePts), emptyList(), 12_480.0, 842.0, 310.0, 4.6 * 3600,
                note = "Activity set to Hike T3 from the file"),
                isFollowed = false, recording = false, activity = Activity.HIKE, {}, {}, {})
        }
    }

    private val viaPts = routesFixtureVia
    private val tourList = routesFixtureTours

    /**
     * Lines for My routes' small previews (owner 2026-11-07), put into the cache the rows read: a loop per tour, shaped by
     * its id; tour 4 (a demo without points) keeps the kind's sign – the quiet placeholder.
     */
    private fun previewLines(tours: List<Tour>) = tours.forEach { t ->
        RouteLineCache.put(t, if (t.id == 4L) emptyList() else listOf(sampleLine(t.id)))
    }

    private fun sampleLine(id: Long): List<com.onpath.app.routing.GeoPoint> = (0..80).map { i ->
        val a = i / 80.0 * 1.7 * Math.PI
        val r = 1 + 0.25 * Math.sin(3 * a + id)
        com.onpath.app.routing.GeoPoint(46.67 + 0.012 * r * Math.sin(a) * (1 + id % 3) / 2, 11.16 + 0.016 * r * Math.cos(a))
    }

    /** My routes, tab Planned (default): planned routes + imported GPX, Import GPX, per item ⋮ (Rename, Export GPX, Delete). */
    private val t0Recent = 1_761_000_000_000L

    /** The one plan kept by itself under Zuletzt (owner 2026-11-12: exactly one) – pale route sign, "Plan · date". */
    private val oneDraft = Tour(100L, TourKind.PLANNED, "Algund → Meran", t0Recent, "HIKE", 2, 2_000.0, 40.0, 30.0, 1800.0,
        "done", viaPts, draft = true)

    /**
     * My routes → Planned with "Zuletzt" (owner 2026-11-06 / 2026-11-12: exactly one row there): the plan on the map,
     * "Aktueller Plan · In Bearbeitung" with Speichern (owner 2026-11-06 23:00) – the draft kept before waits behind it,
     * unseen; then "Gespeichert" with one just saved.
     */
    @Test fun toursRecent() = paparazzi.snapshot {
        val live = LivePlan(name = null, points = 3, distanceM = 4_200.0, ascentM = 180.0, durationS = 4_500.0, linkedId = -1L,
            key = listOf(46.67 to 11.16, 46.68 to 11.15, 46.69 to 11.14), unsaved = true)
        previewLines(listOf(oneDraft) + tourList)
        RouteLineCache.put(Tour(LivePlanRows.LIVE_ID, TourKind.PLANNED, "", t0Recent, null, 0, 4_200.0, 180.0, 0.0, 4_500.0, "done",
            emptyList()), listOf(sampleLine(9)))
        OnPathTheme { RoutesScreen(listOf(oneDraft) + tourList, {}, {}, {}, {}, {}, justSavedId = 1L, live = live, liveNowMs = t0Recent,
            recentId = oneDraft.id) }
    }

    /**
     * The map empty: the one plan kept by itself is the Zuletzt row – pale route sign, "Plan · date", Planen · Speichern ·
     * Löschen on the card (owner 2026-11-07); then "Gespeichert".
     */
    @Test fun toursRecentDraft() = paparazzi.snapshot {
        previewLines(listOf(oneDraft) + tourList)
        OnPathTheme { RoutesScreen(listOf(oneDraft) + tourList, {}, {}, {}, {}, {}, recentId = oneDraft.id) }
    }

    /**
     * The map empty and the plan worked on last a saved route (owner 2026-11-12): it is the Zuletzt row with the small
     * "Gespeichert" tag and stays under Gespeichert, where "✓ Gerade gespeichert" says it was just saved from Zuletzt.
     */
    @Test fun toursRecentSaved() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, justSavedId = 1L, recentId = 1L) }
    }

    fun tours() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}) }
    }

    /** Five saved routes that come in a different order for every sort key (RouteSort). */
    private val sortList = listOf(
        Tour(11, TourKind.PLANNED, "Hirzer über Klammeben", 1_760_000_000_000, "HIKE", 3, 14_200.0, 1210.0, 1210.0, 6.1 * 3600, "done", viaPts),
        Tour(12, TourKind.PLANNED, "Ifinger Steig", 1_781_400_000_000, "HIKE", 4, 9_600.0, 1350.0, 1350.0, 5.2 * 3600, "done", viaPts),
        Tour(13, TourKind.PLANNED, "Etschradweg Meran – Bozen", 1_787_200_000_000, "BIKE_TOURING", 2, 31_500.0, 120.0, 330.0, 2.0 * 3600, "done", viaPts),
        Tour(14, TourKind.IMPORTED, "Waalweg Algund", 1_789_800_000_000, "HIKE", 1, 8_100.0, 210.0, 190.0, 2.1 * 3600, "done", emptyList()),
        Tour(15, TourKind.PLANNED, "Vigiljoch MTB-Runde", 1_794_000_000_000, "MTB", 2, 22_400.0, 980.0, 980.0, 3.4 * 3600, "done", viaPts),
    )

    /**
     * My routes sorted (owner 2026-11-12, variant C): the chip row under the search, "Länge ↓" chosen and scrolled into
     * view with "Älteste zuerst" peeking in, the longest route first.
     */
    @Test fun routesSortedByLength() = paparazzi.snapshot {
        previewLines(sortList)
        OnPathTheme { RoutesScreen(sortList, {}, {}, {}, {}, {},
            initialSort = com.onpath.app.domain.routes.RouteSort.Choice(com.onpath.app.domain.routes.RouteSort.Key.LENGTH)) }
    }

    /** The same turned round (a second tap on "Länge"): the shortest first, the arrow up. */
    fun routesSortedShortestFirst() = paparazzi.snapshot {
        previewLines(sortList)
        OnPathTheme { RoutesScreen(sortList, {}, {}, {}, {}, {},
            initialSort = com.onpath.app.domain.routes.RouteSort.Choice(com.onpath.app.domain.routes.RouteSort.Key.LENGTH, biggestFirst = false)) }
    }

    /**
     * L1 map pictures for the screenshots (owner 2026-11-13): crops of the app's own map around Meran, by tour id; Ifinger
     * Steig (12) has none – its row keeps the line on paper, as on a phone whose picture is not made yet.
     */
    private val mapPics: Map<Long, androidx.compose.ui.graphics.ImageBitmap> by lazy {
        mapOf(100L to "sq_100", 11L to "sq_11", 13L to "sq_13", 14L to "sq_14", 15L to "sq_16").mapValues { (_, n) ->
            android.graphics.BitmapFactory.decodeStream(javaClass.getResourceAsStream("/route-thumbs/$n.jpg")).asImageBitmap()
        }
    }
    private val picSource = object : com.onpath.app.ui.routes.RouteThumbSource {
        override fun cached(t: Tour) = mapPics[t.id]
        override suspend fun load(t: Tour) = mapPics[t.id]
    }
    /** [sortList] with uuids (a picture belongs to one), two of them starred. */
    private val favList get() = sortList.map { it.copy(uuid = "u-${it.id}", favourite = it.id == 11L || it.id == 15L,
        // Vigiljoch MTB-Runde: a round trip (its points end at its start) – "· ↻ Rundtour" in its activity line
        waypoints = if (it.id == 15L) loopPts else it.waypoints) }
    private val loopPts = listOf(com.onpath.app.gpx.GpxWaypoint(46.67, 11.16, null), com.onpath.app.gpx.GpxWaypoint(46.70, 11.20, null),
        com.onpath.app.gpx.GpxWaypoint(46.72, 11.14, null), com.onpath.app.gpx.GpxWaypoint(46.67, 11.16, null))

    /**
     * My routes L1 (owner 2026-11-13): a square map picture left (route on the offline map; Ifinger Steig without one: the
     * line on paper), name, activity ("Wandern · T3" with its sign), facts; ⋮ over the star – gold = favourite. The
     * "☆ Favoriten" pill first in the chip row; Zuletzt as before, in the same look.
     */
    @Test fun routesMapRows() = paparazzi.snapshot {
        previewLines(favList + oneDraft.copy(uuid = "u-100"))
        OnPathTheme { RoutesScreen(listOf(oneDraft.copy(uuid = "u-100")) + favList, {}, {}, {}, {}, {}, recentId = 100L, thumbs = picSource) }
    }

    /** A plan from the browser that the phone has not routed yet: its points as its line, 0 m stored (numbers unknown). */
    private val notRouted = Tour(17, TourKind.PLANNED, "Waalweg vom Browser", 1_795_000_000_000, "HIKE", 1, 0.0, 0.0, 0.0, 0.0, "done",
        viaPts, uuid = "u-17")
    private val straightLegs = listOf(com.onpath.app.routing.GeoPoint(46.665, 11.145), com.onpath.app.routing.GeoPoint(46.680, 11.170),
        com.onpath.app.routing.GeoPoint(46.668, 11.190), com.onpath.app.routing.GeoPoint(46.690, 11.205))

    /**
     * Owner 2026-12-06 (route-not-ready rule 2): a plan from the browser not routed on the phone yet – its preview line dotted
     * (straight legs between its points) and no numbers in its row; under it Ifinger Steig, routed, without a map picture
     * yet – its line solid, its numbers shown.
     */
    @Test fun routesNotRoutedYet() = paparazzi.snapshot {
        val routed = sortList[1].copy(uuid = "u-12")
        previewLines(listOf(routed))
        RouteLineCache.put(notRouted, listOf(straightLegs))
        OnPathTheme { RoutesScreen(listOf(notRouted, routed), {}, {}, {}, {}, {}, thumbs = picSource) }
    }

    /** The same plan's overview (owner 2026-12-06): the line dotted, no numbers under the name. */
    @Test fun routesOverviewNotRoutedYet() = paparazzi.snapshot {
        OnPathTheme { RouteOverview(notRouted, listOf(straightLegs), touring = false, snapshot = null, onPrimary = {},
            onCancel = {}, onGo = {}) }
    }

    /**
     * The activity filter (owner 2026-11-13): the L1 list with mixed activities (+ a gravel route; Gemacht: recorded tours
     * of three activities); [act] = the chip's choice (null = "Alle"). The chip's menu itself is a cell of
     * [RoutesMenusGalleryTest].
     */
    fun activityFilter(act: Activity?, tab: RoutesTab = RoutesTab.PLANNED) = paparazzi.snapshot {
        val gravel = Tour(16, TourKind.PLANNED, "Marlinger Waalweg", 1_791_000_000_000, "BIKE_TREKKING", 2, 18_200.0, 260.0, 260.0,
            1.3 * 3600, "done", viaPts, uuid = "u-16")
        val done = listOf(tourList[1].copy(uuid = "u-2"), tourList[3].copy(uuid = "u-4"),
            Tour(7, TourKind.RECORDED, "Hirzer Hütte", 1_760_700_000_000, "HIKE", 3, 11_400.0, 980.0, 980.0, 5.0 * 3600, "done", emptyList(), uuid = "u-7"),
            Tour(8, TourKind.RECORDED, "Etschdamm", 1_760_800_000_000, "BIKE_TOURING", 2, 24_000.0, 60.0, 60.0, 1.4 * 3600, "done", emptyList(), uuid = "u-8"))
        val list = favList + gravel + done
        previewLines(list + oneDraft.copy(uuid = "u-100"))
        Box(Modifier.fillMaxSize()) {
            OnPathTheme { RoutesScreen(listOf(oneDraft.copy(uuid = "u-100")) + list, {}, {}, {}, {}, {}, recentId = 100L, thumbs = picSource,
                initialTab = tab, initialActivity = act) }
        }
    }

    /** The activity filter preset with the planning activity "Wandern": only hikes; Zuletzt shows whatever the filter (owner 2026-11-13). */
    @Test fun routesActivityHike() = activityFilter(Activity.HIKE)
    /** "Fahrrad" shows only Fahrrad (owner 2026-11-13: exactly the chosen activity). */
    @Test fun routesActivityBike() = activityFilter(Activity.BIKE_TOURING)
    /** "Alle": every tour, Zuletzt back. */
    fun routesActivityAll() = activityFilter(null)
    /** Gemacht filtered the same way. */
    fun toursDoneActivityHike() = activityFilter(Activity.HIKE, tab = RoutesTab.DONE)

    /** The pill on (favourites C): only the starred routes, in the chosen order; Zuletzt stays (owner 2026-11-13). */
    @Test fun routesFavouritesOnly() = paparazzi.snapshot {
        previewLines(favList + oneDraft.copy(uuid = "u-100"))
        OnPathTheme { RoutesScreen(listOf(oneDraft.copy(uuid = "u-100")) + favList, {}, {}, {}, {}, {}, recentId = 100L, thumbs = picSource,
            initialFavouritesOnly = true) }
    }

    /** The pill on and nothing starred yet: one grey line says how to star one. */
    @Test fun routesFavouritesNone() = paparazzi.snapshot {
        previewLines(sortList)
        OnPathTheme { RoutesScreen(sortList, {}, {}, {}, {}, {}, initialFavouritesOnly = true) }
    }

    /**
     * A row tapped in My routes (owner 2026-11-07 00:30): the large overview first – name, facts, the route fitted (here
     * the drawn shape; on the phone the map picture under it) – a planned route (owner 2026-11-07): "▶ Los geht's" full
     * width green, under it "Abbrechen" | "Planen".
     */
    @Test fun routesOverview() = paparazzi.snapshot {
        OnPathTheme { RouteOverview(tourList[0], listOf(sampleLine(1)), touring = false, snapshot = null, onPrimary = {},
            onCancel = {}, onGo = {}) }
    }

    /**
     * A recorded tour that followed a plan (owner 2026-11-07): the same foot as a planned route – "▶ Los geht's", under it
     * "Abbrechen" | "Planen" (both load the plan it followed) – and that plan's line thin in plan blue under the green track.
     */
    @Test fun routesOverviewDoneWithPlan() = paparazzi.snapshot {
        val track = sampleLine(2)
        // the plan: the same loop, a detour left out where the track went its own way
        val plan = track.mapIndexed { i, p -> if (i in 30..45) com.onpath.app.routing.GeoPoint(p.lat - 0.004, p.lon + 0.002) else p }
        // its look back (owner 2026-11-15, round 3 of the tour analysis): the sketch's example hike
        OnPathTheme { RouteOverview(reviewTour, listOf(track), touring = false, snapshot = null, onPrimary = {},
            onCancel = {}, onGo = {}, planLine = plan, position = str(Res.string.routes_overview_position, 3, 27), page = 2, pageCount = 27,
            review = sampleReview, onExportTrack = {}, onExportPlan = {}) }
    }

    /** A done tour whose points are still read (or cannot be read): its stored numbers only, nothing made up. */
    @Test fun routesOverviewDoneNoReview() = paparazzi.snapshot {
        OnPathTheme { RouteOverview(tourList[3], listOf(sampleLine(4)), touring = false, snapshot = null, onPrimary = {},
            onCancel = {}, onExportTrack = {}) }
    }

    /**
     * „Mehr ›“ of a done tour (owner 2026-11-19: only what the overview does not show, graphical): the time bar 10:12–14:47
     * with the four pauses as gaps, the descent, bergauf / bergab as two bars, geplant / gebraucht with the difference, and
     * the activity · rank line.
     */
    @Test fun routesOverviewDoneMore() = paparazzi.snapshot {
        OnPathTheme { androidx.compose.material3.Surface(color = OnPathColors.Paper) { MoreContent(More.of(reviewTour, sampleReview)!!) } }
    }

    /** „Mehr ›“ of a done tour without pauses, without a plan and with only the climbing speed known: a whole bar, one rate. */
    @Test fun routesOverviewDoneMoreNoPauses() = paparazzi.snapshot {
        val r = sampleReview.copy(pauseS = 0.0, pauseCount = 0, pauseSpans = emptyList(), downMh = null, plannedS = null,
            neededS = null, planPct = null, rank = null)
        OnPathTheme { androidx.compose.material3.Surface(color = OnPathColors.Paper) { MoreContent(More.of(reviewTour, r)!!) } }
    }

    /** „Mehr ›“ of a planned route never done (owner 2026-11-19): only what makes sense – the descent and the activity. */
    @Test fun routesOverviewPlannedMore() = paparazzi.snapshot {
        OnPathTheme { androidx.compose.material3.Surface(color = OnPathColors.Paper) { MoreContent(More.of(tourList[0], null)!!) } }
    }

    /** The sketch's example hike (round 3): 12,4 km, ↑620 ↓640, 10:12–14:47, followed a plan. */
    private val reviewTour = tourList[1].copy(name = "Leiter Alm Runde", activity = "HIKE", sac = 2, distanceM = 12_400.0,
        ascentM = 620.0, descentM = 640.0, durationS = 4 * 3600.0 + 35 * 60, hasPlan = true)

    private val sampleReview = run {
        val start = 1_763_201_520_000L // 10:12 UTC (unit tests run in UTC)
        val profile = (0..120).map { i ->
            val x = i / 120.0 * 12_400
            val e = if (x <= 6100) 1270 + 620 * (0.5 - 0.5 * Math.cos(Math.PI * x / 6100)) else 1890 - 640 * (0.5 - 0.5 * Math.cos(Math.PI * (x - 6100) / 6300))
            com.onpath.app.time.TourReview.ProfilePoint(x, e + 15 * Math.sin(x / 700))
        }
        com.onpath.app.time.TourReview(totalS = 4 * 3600.0 + 35 * 60, movingS = 3 * 3600.0 + 38 * 60, pauseS = 57 * 60.0, pauseCount = 4,
            startMs = start, endMs = start + (4 * 3600L + 35 * 60) * 1000, avgKmh = 3.4, upMh = 410.0, downMh = 590.0,
            planPct = 12, plannedS = 4 * 3600.0 + 8 * 60, neededS = 3 * 3600.0 + 38 * 60,
            longestPause = com.onpath.app.time.TourReview.AtTrack(25 * 60.0, 6200.0),
            // the four pauses, 57 min together: 10:58–11:06, 12:05–12:30 (the longest), 13:20–13:34, 14:05–14:15
            pauseSpans = listOf(46 to 8, 113 to 25, 188 to 14, 233 to 10).map { (at, len) ->
                com.onpath.app.time.TourReview.Span(start + at * 60_000L, start + (at + len) * 60_000L) },
            highest = com.onpath.app.time.TourReview.AtTrack(1890.0, 6100.0),
            fastestKm = com.onpath.app.time.TourReview.AtTrack(700.0, 9000.0),
            profile = profile, rank = com.onpath.app.time.TourReview.Rank(3, 14))
    }

    /**
     * Swiping through the overviews (owner 2026-11-15, the swipe sketch): the small pill „3 of 27“ top right over the
     * picture – where this tour is in the list My routes shows; the page dots under the picture (owner 2026-11-19), a window of
     * seven with the edge dot smaller where more follow.
     */
    @Test fun routesOverviewSwipe() = paparazzi.snapshot {
        OnPathTheme { RouteOverview(tourList[0], listOf(sampleLine(1)), touring = false, snapshot = null, onPrimary = {},
            onCancel = {}, onGo = {}, position = str(Res.string.routes_overview_position, 3, 27), page = 2, pageCount = 27) }
    }

    /** The same during a tour: "Folgen" (green) – followed at once, the recording goes on (owner 2026-11-06 22:05). */
    fun routesOverviewTouring() = paparazzi.snapshot {
        OnPathTheme { RouteOverview(tourList[2], listOf(sampleLine(3)), touring = true, snapshot = null, onPrimary = {},
            onCancel = {}) }
    }

    /**
     * Planned tab after a sync: a route new from the browser (long name: it ellipsizes, the tag stays whole) and a
     * changed imported track – a "New" / "Changed" tag after the name until opened (RouteTag).
     */
    fun toursFromBrowser() = paparazzi.snapshot {
        val list = tourList.mapIndexed { i, t -> t.copy(uuid = "u-$i") } +
            Tour(5, TourKind.PLANNED, "Meran → Vellau → Leiter Alm → Hochganghaus", 1_760_600_000_000, "MTB", 2, 11_300.0, 690.0, 40.0, 1.9 * 3600, "done", viaPts, uuid = "u-new")
        previewLines(list)
        OnPathTheme {
            RoutesScreen(list.sortedByDescending { it.createdMs }, {}, {}, {}, {}, {},
                marks = mapOf("u-new" to com.onpath.app.plansync.SyncMark.NEW, "u-2" to com.onpath.app.plansync.SyncMark.CHANGED))
        }
    }

    /** My routes, tab Done: recorded tours (a demo tour too); no Import GPX here. */
    fun toursDone() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, initialTab = RoutesTab.DONE) }
    }

    /** Meine Touren with a search (owner 2026-11-06): only the matching tours of the tab. */
    fun routesSearch() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, initialQuery = tourList.first { it.kind != TourKind.RECORDED }.name.take(4)) }
    }

    /** A search that finds nothing: "Nichts mit „…“ hier". */
    fun routesSearchNothing() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, initialQuery = "Zugspitze") }
    }

    /** Planned tab with nothing planned yet (recorded tours exist). */
    fun toursEmptyPlanned() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList.filter { it.kind == TourKind.RECORDED }, {}, {}, {}, {}, {}) }
    }

    /** Done tab with nothing recorded yet. */
    fun toursEmptyDone() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList.filter { it.kind != TourKind.RECORDED }, {}, {}, {}, {}, {}, initialTab = RoutesTab.DONE) }
    }

    /** Recycle bin (C11): deleted entries with days left, Restore / Delete now. */
    @Test fun recycleBin() = paparazzi.snapshot {
        val now = 1_761_000_000_000
        OnPathTheme {
            RecycleBinScreen(listOf(tourList[1].copy(deletedMs = now - 2 * 86_400_000L), tourList[0].copy(deletedMs = now - 29 * 86_400_000L - 1)),
                {}, {}, {}, nowMs = now)
        }
    }

    /** Recycle bin → Delete now asks first. */
    @Test fun recycleBinDeleteAsk() = paparazzi.snapshot {
        OnPathTheme { RecycleBinScreen(listOf(tourList[1].copy(deletedMs = 1_760_900_000_000)), {}, {}, {}, nowMs = 1_761_000_000_000,
            initialConfirm = tourList[1]) }
    }

    /** Settings → Backup: folder, last backup, count, last failure; another folder chosen. */
    @Test fun settingsBackup() = withTimeZone("UTC") { settingsBackupShot() } // owner: tests in UTC (he works from changing places)

    private fun withTimeZone(id: String, block: () -> Unit) {
        val old = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id))
        try { block() } finally { java.util.TimeZone.setDefault(old) }
    }

    private fun settingsBackupShot() = paparazzi.snapshot {
        OnPathTheme {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
              androidx.compose.foundation.layout.Box(Modifier.padding(12.dp)) {
                BackupSection(BackupUi("Nextcloud/OnPath", 1_761_000_000_000, 28, "storage full", custom = true), BackupCallbacks())
              }
            }
        }
    }

    /** „OnPath-Sicherung gefunden“ in the empty My routes (Chriss 2026-11-29). */
    fun restoreRow() = paparazzi.snapshot {
        OnPathTheme { androidx.compose.runtime.CompositionLocalProvider(LocalRestoreRow provides RestoreRow.of(true, {}, {})) {
            RoutesScreen(emptyList(), {}, {}, {}, {}, {}) } }
    }

    /**
     * A plan tapped in My routes during a tour is followed at once (owner 2026-11-06 22:05, no question any more):
     * Navigate says "New plan – your recording goes on" above the bottom bar, "Undo" brings the plan from before.
     */
    fun navigateNewPlan() = paparazzi.snapshot { NavFrame(navUi, newPlan = NewPlanNote(undo = true, id = 1)) }

    /** Settings „Abseits der Route automatisch neu planen“ on (2026-12-10, picture B2): the way back taken without the question. */
    fun navigateAutoReplan() = paparazzi.snapshot {
        NavFrame(navUi.copy(autoLine = 3 to com.onpath.app.navigation.AutoReplan.line(312.0)))
    }


    /** My routes → ⋮ → Rename: name dialog prefilled with the current name. */
    @Test fun routesRename() = paparazzi.snapshot {
        previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, initialRename = tourList[0]) }
    }

    /** Interrupted recording at start: Continue · Delete · Save like End tour. */
    fun unfinishedTour() = paparazzi.snapshot {
        OnPathTheme {
            Frame(route = false) { PlanPanel(planUi(n = 0, r = null), PlanCallbacks()) }
            UnfinishedDialog(tourList[1], {}, {}, {})
        }
    }


    /** The sheet shows the save state instead of a message – a plain line (renamed in Save's dialog / My routes). */
    fun planSaved() = paparazzi.snapshot {
        Frame { PlanPanel(planUi().copy(savedName = "Route Meran – Hirzer"), PlanCallbacks()) }
    }

    /** Save (owner 2026-10-31: always asks): the name dialog over the sheet, the proposal selected – Cancel / Save. */
    fun planSaveDialog() = paparazzi.snapshot {
        OnPathTheme {
            Frame { PlanPanel(planUi().copy(unsaved = true), PlanCallbacks()) }
            SaveNameDialog(SaveAsk.Kind.NEW, "Vellau → Leiteralm", {}, {})
        }
    }

    /** My routes → ⋮ → Save as copy: the same dialog, titled "Save as copy", proposing "<name> (2)". */
    fun planSaveCopyDialog() = paparazzi.snapshot {
        previewLines(tourList) // the rows behind the dialog the same in every test order
        OnPathTheme {
            RoutesScreen(tourList, {}, {}, {}, {}, {})
            SaveNameDialog(SaveAsk.Kind.COPY, "Route Meran – Hirzer (2)", {}, {})
        }
    }

    /**
     * My routes → ⋮ of a planned route (owner 2026-10-31): "Planen" (blue) and "Los geht's" (green) on top (owner
     * 2026-11-07), then Rename, Save as copy, Export GPX, Share plan, Delete.
     */
    @Test fun routesItemMenuPlanned() = paparazzi.snapshot {
        Box(Modifier.fillMaxSize()) {
            previewLines(tourList)
        OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}) }
            OnPathTheme { MenuCard(Modifier.align(Alignment.TopEnd).padding(top = 256.dp, end = 12.dp)) { // under the sort chips
                TourMenuItems(tourList.first { it.kind == com.onpath.app.data.TourKind.PLANNED }, {}, {}, {}, null, {}, {},
                    onPlan = {}, onGo = {}) {}
            } }
        }
    }

    /**
     * Gemacht → ⋮ of a recorded tour that followed a plan (owner 2026-11-07): "Planen" (blue) and "Los geht's" (green) on
     * top as for a saved planned route, then Rename, Export GPX, Edit rides, Delete – no "Als Plan übernehmen".
     */
    @Test fun routesItemMenuDoneWithPlan() = paparazzi.snapshot {
        Box(Modifier.fillMaxSize()) {
            previewLines(tourList)
            OnPathTheme { RoutesScreen(tourList, {}, {}, {}, {}, {}, initialTab = RoutesTab.DONE) }
            OnPathTheme { MenuCard(Modifier.align(Alignment.TopEnd).padding(top = 256.dp, end = 12.dp)) { // under the sort chips
                TourMenuItems(tourList[1].copy(hasPlan = true), {}, {}, {}, onEditRides = {}, onCopy = null, onShare = null,
                    onPlan = {}, onGo = {}) {}
            } }
        }
    }

    /** A new route, not saved yet (owner 2026-10-30): green "Save" beside ⋯ in the sheet's first line. */
    /** Unsaved (owner 2026-11-06, #41 B): "💾 Nicht gespeichert ›" beside "PLANEN · Ohne Netz ✓", no dot on ☰. */
    fun planUnsaved() = paparazzi.snapshot {
        Frame(menu = unsavedMenu, offline = OfflineReady.State.READY) { PlanPanel(planUi().copy(unsaved = true), PlanCallbacks()) }
    }

    /** The unsaved plan's ☰ menu: Save route on top (the sign's tap does the same). */
    private val unsavedMenu get() = PlanMenu(onSaveRoute = {})

    /** A saved route changed since: "Save" beside ⋯ again, "… changed, not saved" below. */
    fun planChangedNotSaved() = paparazzi.snapshot {
        Frame(menu = unsavedMenu) { PlanPanel(planUi().copy(savedName = "Route Meran – Hirzer", unsaved = true), PlanCallbacks()) }
    }

    /** Save beside ⋯ on a long day hike: time and distance still in full (their own line when they do not fit). */
    /** Unpaired, the server not reached: the same strip asks to unpair the browser there too. */
    fun planUnpairedOfflineNote() = paparazzi.snapshot {
        Frame(top = { MessageCard(syncNoteMessage(SyncNote.UNPAIRED_OFFLINE, onOk = {})) }) { PlanPanel(planUi(), PlanCallbacks()) }
    }

    fun planUnsavedLongHike() = paparazzi.snapshot {
        Frame(menu = unsavedMenu, offline = OfflineReady.State.READY) { PlanPanel(planUi(r = route.copy(distanceM = 28_740.0, durationS = 10.4 * 3600)).copy(sac = 3, unsaved = true),
            PlanCallbacks()) }
    }

    @Test fun missingData() = paparazzi.snapshot {
        OnPathTheme {
            MissingDataScreen(
                listOf(
                    DataFiles.Check("base.pmtiles", true, "Base map"),
                    DataFiles.Check("terrain.pmtiles", false, "Relief / elevation"),
                    DataFiles.Check("routes.geojson", true, "Marked route networks"),
                    DataFiles.Check("trails.geojson", false, "Trail difficulty"),
                    DataFiles.Check("segments/*.rd5", false, "Routing data"),
                ),
                "/storage/emulated/0/Android/data/com.onpath.app/files/onpath",
                {}, {}, {},
            )
        }
    }

    private val release = com.onpath.app.update.AppUpdater.Release(
        "0.4.1", "- Trail names along the paths\n- Update button in Settings", "https://x/onpath.apk", 32_000_000, "https://x")

    @Test fun updateSettings() = paparazzi.snapshot {
        Frame { Column(Modifier.padding(16.dp)) { UpdateSectionContent(AppViewModel.UpdateState.Available(release), "0.4.0", {}, {}) } }
    }

    // ---------------- map cells: card in the plan sheet, overview hint, Settings → Offline maps (map-cells.md §9) ----

    private val cOwn = CellCardShots.own
    private val cEast = CellCardShots.east
    private val cNorth = CellCardShots.north
    private val cSouth = CellCardShots.south
    private val cJob = CellCardShots.job
    private val mbB = CellCardShots.mb
    private fun cellCard(states: Map<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>, sizes: Map<com.onpath.app.cells.CellId, Long> = emptyMap(),
                         job: com.onpath.app.cells.CellJob = cJob, declined: Boolean = false, available: Boolean = true,
                         wifiOnly: Boolean = false) =
        CellCardShots.card(states, sizes, job, declined, available, wifiOnly)

    private fun planWithCard(n: Int = 1, r: PlannedRoute? = null, size: PlanSize = PlanSize.COMPACT) = planUi(n = n, r = r, size = size)

    /** What the map needs from the user shows at the top (a box, or the grey pill for a state), not as a card in the sheet. */
    @Composable
    private fun CardFrame(card: CellCardUi?, ui: PlanUi, gps: GpsStatus = GpsStatus.GOOD) =
        Frame(gps = gps, route = ui.route != null, top = {
            mapNotice(card)?.let { n -> mapNoticeMessage(n, CellCardCallbacks())?.let { MessageCard(it) } ?: MapNoticePill(n) }
        }) { PlanPanel(ui, PlanCallbacks()) }

    /**
     * The plan run reached its time limit (owner 2026-11-03, onpath.private#21 B): "This route is long and takes a while.
     * Keep waiting?" – Cancel · **Keep waiting** – the points stay, the line as it was.
     */
    fun planSlowAsk() = paparazzi.snapshot {
        Frame(top = { MessageCard(slowPlanMessage {}) }) { PlanPanel(planUi(4, null), PlanCallbacks()) }
    }

    /** The app opened where there is no detailed map – the box asks, nothing loads by itself. */
    @Test fun hereAsk() = paparazzi.snapshot {
        Frame(route = false, top = { MessageCard(hereAskMessage(21L * 1_048_576, {}, {})) }) { PlanPanel(planWithCard(n = 0), PlanCallbacks()) }
    }

    /** T1: a start point set outside the detailed map – the server builds the cells. */
    @Test fun cellCardPreparing() = paparazzi.snapshot {
        CardFrame(cellCard(mapOf(cOwn to com.onpath.app.cells.CellState.Building("base", 0.4, 300),
                cEast to com.onpath.app.cells.CellState.Queued(2, 360), cNorth to com.onpath.app.cells.CellState.Queued(3, 360),
                cSouth to com.onpath.app.cells.CellState.Requested, com.onpath.app.cells.CellId(544, 360) to com.onpath.app.cells.CellState.Requested)), planWithCard())
    }

    /** Own cell downloading first; the route is a straight line until the routing data is there (existing note). */
    @Test fun cellCardDownloading() = paparazzi.snapshot {
        CardFrame(cellCard(mapOf(cOwn to com.onpath.app.cells.CellState.Ready("2026-10-19"),
                cEast to com.onpath.app.cells.CellState.Downloading(4 * mbB, 10 * mbB), cNorth to com.onpath.app.cells.CellState.Building("overlays", 0.7, 60),
                cSouth to com.onpath.app.cells.CellState.Queued(1, 120), com.onpath.app.cells.CellId(544, 360) to com.onpath.app.cells.CellState.Queued(2, 180)),
                sizes = mapOf(cOwn to 10 * mbB)), planWithCard(n = 2,
                r = route.copy(legs = listOf(PlannedLeg(routePts.take(2), true)), wayTypes = emptyList(), surfaces = emptyList())
                ).copy(error = "Routes can't be calculated right now – straight lines shown."))
    }

    @Test fun cellCardOffline() = paparazzi.snapshot {
        val off = com.onpath.app.cells.CellState.Offline("No connection – the detailed map for this area will load when you are online.")
        CardFrame(cellCard(cJob.cells.associateWith { off }), planWithCard())
    }

    @Test fun cellCardDone() = paparazzi.snapshot {
        CardFrame(cellCard(cJob.cells.associateWith { com.onpath.app.cells.CellState.Ready("v") },
                sizes = cJob.cells.associateWith { 8_600_000L }), planWithCard(n = 3, r = route))
    }

    /** Small sheet: the card is one line; an open question stays visible. */
    @Test fun cellCardMini() = paparazzi.snapshot {
        CardFrame(cellCard(mapOf(cOwn to com.onpath.app.cells.CellState.Ready("v"),
                cEast to com.onpath.app.cells.CellState.Downloading(2 * mbB, 9 * mbB))), planWithCard(n = 3, r = route, size = PlanSize.MINI))
    }

    /** Fresh install, no map yet, location not allowed: the card says what brings the detailed map (no timeout). */
    @Test fun cellCardFirstStart() = paparazzi.snapshot {
        CardFrame(CellCards.firstStart(null, available = true, noDetailedMap = true,
                waitingForPosition = true, hidden = false, permission = false), planWithCard(n = 0), gps = GpsStatus.NO_PERMISSION)
    }

    /** Fresh install, location allowed, waiting for the first fix. */
    @Test fun cellCardFirstStartWaiting() = paparazzi.snapshot {
        CardFrame(CellCardUi.NeedPosition(permission = true), planWithCard(n = 0), gps = GpsStatus.SEARCHING)
    }

    /**
     * Zoomed in (z ≥ 10) where only the overview map exists: the paper pill "Nur Übersichtskarte · Detailkarte laden"
     * top centre, beside the loading sign's place – as MapScreen places it (OverviewPillPlace), covering nothing.
     */
    fun overviewHint() = paparazzi.snapshot {
        Box {
            Frame(route = false, gps = GpsStatus.SEARCHING) { PlanPanel(planUi(n = 0, r = null), PlanCallbacks()) }
            OnPathTheme {
                val rowTop = MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp())
                Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                    OverviewPill({}, Modifier.align(Alignment.TopCenter).padding(horizontal = OverviewPillPlace.SIDE_DP.dp)
                        .padding(top = OverviewPillPlace.topDp(rowTop, null).dp))
                }
            }
        }
    }

    /**
     * The app switched relief off on a slow phone (map/ReliefAuto, owner 2026-11-07): the quiet line on the map
     * (vm.say → NoticeSurface.MAP_LINE), where Plan's GPS note stands – no box, goes by itself.
     */
    @Test fun planReliefOffNote() = planNote(Res.string.maps_relief_auto_off, androidx.compose.material.icons.Icons.Outlined.Info)

    /**
     * Plan's GPS note after a tap on locate without a position (PlanGps): beside the activity button, clear of its T badge
     * (it stood under the row and covered the badge once that grew, 2026-11-07) – the same place as the map's INFO line.
     */
    @Test fun planGpsNote() = planNote(Res.string.plan_searching_gps, androidx.compose.material.icons.Icons.Outlined.LocationSearching)

    /** The longest GPS note (two sentences, an edit during a tour without a position) at the same place. */
    @Test fun planGpsNoteLong() =
        planNote(Res.string.msg_route_back_no_position, androidx.compose.material.icons.Icons.Outlined.LocationSearching)

    /** A quiet note on the Plan map where MapScreen puts it (PlanGps.noteTopDp / noteStartDp), over a Hike T2 plan. */
    private fun planNote(text: org.jetbrains.compose.resources.StringResource, icon: androidx.compose.ui.graphics.vector.ImageVector) =
        paparazzi.snapshot {
            Box {
                Frame { PlanPanel(planUi(), PlanCallbacks()) }
                OnPathTheme {
                    val rowTop = MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp())
                    Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                        QuietPill(str(text), icon, Modifier.padding(top = PlanGps.noteTopDp(rowTop, null).dp,
                            start = PlanGps.noteStartDp(activityButtonShown = true).dp, end = OverviewPillPlace.EDGE_DP.dp))
                    }
                }
            }
        }

    /** Settings → Offline maps: areas with size + date, one asking "Delete?", total, Wi-Fi only, Update now. */
    @Test fun settingsOfflineMaps() = paparazzi.snapshot {
        OnPathTheme {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(12.dp)) {
                    val ui = OfflineMapsUi(true, listOf(
                        OfflineArea("10-543-361", "Meran", 10_400_000, "19 Oct 2026"),
                        OfflineArea("10-544-361", "near Bozen", 12_100_000, "19 Oct 2026", status = "downloading 40 %"),
                        OfflineArea("10-543-362", "46.43° N, 11.07° E", 7_800_000, "12 Oct 2026"),
                    ), wifiOnly = false, loading = 2)
                    OfflineMapsSection(ui, OfflineMapsCallbacks(), initialConfirm = "10-543-362")
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))
                    OfflineMapsSection(OfflineMapsUi(false, emptyList(), wifiOnly = true), OfflineMapsCallbacks())
                }
            }
        }
    }
}
