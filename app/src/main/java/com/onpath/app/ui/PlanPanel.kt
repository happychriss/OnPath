package com.onpath.app.ui

import androidx.compose.material.icons.outlined.MyLocation
import com.onpath.app.domain.FromMe
import com.onpath.app.domain.NotRouted
import com.onpath.app.domain.PlanStart
import com.onpath.app.domain.PlanStatus
import com.onpath.app.domain.RouteRules
import com.onpath.strings.*
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import com.onpath.app.data.RoutingDataNotice
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.PlanPointRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration

/** Everything the plan panel can ask for; defaults keep previews and tests short. */
class PlanCallbacks(
    /** Undo / redo of the plan's history: the map's [UndoPill] and, in the full sheet, the same pill at "Punkte". */
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    /** ✕ "Close plan" in the sheet's action row: the plan leaves the screen (asks first with unsaved changes). */
    val onClear: () -> Unit = {},
    /** Primary action: follow the route (free recording is in the ⋮ menu). */
    val onStartNavigation: () -> Unit = {},
    /** Primary action while a tour records: re-route from here and go back to Navigate. */
    val onContinue: () -> Unit = {},
    val onReverse: () -> Unit = {},
    val onRoundTrip: () -> Unit = {},
    /** Activity icon at the start of the sheet: opens the activity picker. */
    val onActivity: () -> Unit = {},
    /** Profile or difficulty badge tapped: route details (way types, surfaces, difficulty, large profile). */
    val onDetails: () -> Unit = {},
    /** Tap on time + distance: Time details (how the time was calculated). */
    val onTimeDetails: () -> Unit = {},
    /** Points section (full sheet): row [from] dropped at row [to] (hold ≡ and drag). */
    val onMovePoint: (from: Int, to: Int) -> Unit = { _, _ -> },
    /** Points section: ✕ of a row – deleted at once, Undo brings it back. */
    val onDeletePoint: (row: Int) -> Unit = {},
    /** Points section: row tapped – the map shows that point. */
    val onShowPoint: (row: Int) -> Unit = {},
    val onHighlight: (GeoPoint?) -> Unit = {},
    /** The sheet is being dragged (true) / let go (false) – map regions wait to join meanwhile. */
    val onSheetDrag: (Boolean) -> Unit = {},
    /** "Plan anyway" / "Calculate" of the not-routed notice. */
    val onPlanAnyway: () -> Unit = {},
    /** "Show" of the unreachable-point line: the map moves to the missing piece. */
    val onShowGap: () -> Unit = {},
    /** „Route erneut berechnen“ of the red line of legs not worked out twice ([PlanUi.retryAsk], NotRoutedRetry.userAsked). */
    val onRetry: () -> Unit = {},
    /** Tap on the amber warning line: the list of spots (or the whole route when there are none). */
    val onWarnings: () -> Unit = {},
    /** Tap on the grey "New route for …" line: it goes, the map shows the route. */
    val onRouteChanged: () -> Unit = {},
    val onResize: (PlanSize) -> Unit = {},
    /** Tour controls at the top of the sheet (only while a tour records). */
    val onPause: (Boolean) -> Unit = {},
    val onEndTour: () -> Unit = {},
    /** Opens the search. */
    val onSearch: () -> Unit = {},
    /** The empty sheet's guide, "Meine Touren öffnen". */
    val onMyRoutes: () -> Unit = {},
    /** The ☰ app menu in the card's top row (Daumen-Karte, owner 2026-11-26: it moved down from the top band). */
    val menu: PlanMenu = PlanMenu(),
    /** A tap on the PLANEN tab with a route: the offline state explained in one line. */
    val onOffline: () -> Unit = {},
)

/** Recording status shown at the top of the plan sheet during a tour. */
/** [recordOnly]: the route guidance was ended during the tour – the status line says "Recording only". */
data class TourState(val distanceM: Double, val elapsedS: Long, val paused: Boolean, val recordOnly: Boolean = false)

data class PlanUi(
    val pointCount: Int,
    val route: PlannedRoute?,
    val routing: Boolean,
    val error: String?,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val activity: Activity,
    val size: PlanSize = PlanSize.COMPACT,
    /** Hiking level (SAC T1–T5): the activity chip shows "Hike · T2". */
    val sac: Int = com.onpath.app.data.LastActivity.DEFAULT_SAC,
    /** A tour records: the primary action is "Continue navigation" instead of Start; Clear ends the route guidance. */
    val tourRunning: Boolean = false,
    /** Name the plan was last saved or loaded as (null = never). */
    val savedName: String? = null,
    /** The plan differs from [savedName]'s points (RouteRules.isUnsaved). */
    val unsaved: Boolean = false,
    /**
     * The plan is a round trip: "↻ Rundtour" shows on (filled, ✓) and a tap takes the way back out again (owner
     * 2026-11-06, onpath.private#40 – a switch, not a greyed-out button).
     */
    val roundTrip: Boolean = false,
    /** "↻ Rundtour" can be switched now (on: ≥ 2 points not ending at the start; off: [roundTrip]). */
    val canRoundTrip: Boolean = true,
    /** "⇅ Umkehren" changes the plan – false for an out-and-back over one point (A → B → A): greyed out (#40). */
    val canReverse: Boolean = true,
    /** A tour records: its status + Continue / Pause / End sit at the top of this sheet (one surface). */
    val tour: TourState? = null,
    /** Rows of the Points section (full sheet), see PlanPoints.rows. */
    val points: List<PlanPointRow> = emptyList(),
    /** The plan is left without a route on purpose (Cancel with nothing to take back): notice + "Plan anyway". */
    val notRouted: NotRouted? = null,
    /** A plan point the route does not reach (PlanGaps.text): one red line + "Show", while it holds. */
    val gapText: String? = null,
    /**
     * Legs not worked out (an engine failure, never a real „no way“), tried once more by itself and failed again (the shared
     * NotRoutedRetry, route-not-ready rule 2): the red line of [error] offers „Route erneut berechnen“ – as the planner's
     * #notice. The silent try before it is no line at all: [routing] true, [error] null (PlanRecalcSlice.retrying).
     */
    val retryAsk: Boolean = false,
    /** Something to know about the way (RouteWarnings: pushing, steps, steep): one amber line. */
    val warnText: String? = null,
    /** How many route hints [warnText] sums up (RouteWarnings.count): the ⚠ badge of the rolled-up row. */
    val warnCount: Int = 0,
    /** "New route for … – check it" after an activity change: one grey INFO line (not a warning). */
    val changedText: String? = null,
    /** A tap on the open map: "Gedrückt halten, um hier einen Punkt zu setzen." in the summary step (owner 2026-11-03). */
    val tapHint: Boolean = false,
    /** A tap on the plan's mode pill: the offline state explained in one line ([OfflineReady.explain]); null = none. */
    val offlineInfo: String? = null,
    /** A followed day of a multi-day tour ("Tag 4 von 6"); null otherwise. */
    val dayHead: DayHeadUi? = null,
    /** The route's offline state on the PLANEN tab ("Ohne Netz ✓ / ⟳ / ⚠"); null = no route. */
    val offline: com.onpath.app.domain.OfflineReady.State? = null,
    /** „Los geht's“ checks the route's maps first: a spinner in the button. */
    val starting: Boolean = false,
    /** [route] was worked out for exactly these points (TourSession.startReady); false while a run goes – the start waits for it. */
    val routeFits: Boolean = true,
    /** „Start ungefähr (±200 m)“ ([FromMe.hint], owner 2026-12-05): the start is an approximate position; null = exact / the user's. */
    val startApprox: String? = null,
) {
    /** What Start does (the shown track has its own panel): navigate the line, wait for it, or only record. */
    val start: PlanStart get() = PlanStart.of(trackPoints = null, hasRoute = route != null && routeFits, pointCount = pointCount)
    /** Without a point / with one point Start only records; while a route is being computed, wait for it. */
    val canStart: Boolean get() = start != PlanStart.WAIT_FOR_ROUTE
    /** The step the sheet shows – during a tour too it rolls up to one row (owner 2026-11-05). */
    val shownSize: PlanSize get() = size
    /** Rolled up to its one row. */
    val collapsed: Boolean get() = shownSize == PlanSize.COLLAPSED
    /**
     * Only a routed stretch has numbers (route-not-ready rule 2, captain 2026-12-04): with a leg drawn straight (no way, not
     * worked out, not routed) the sheet shows no time, km, ↑ or difficulty – nothing, no 0, no number over the straight line;
     * the red line names the leg. As the planner's summary (main.ts render: `straight`). A trip day's stand-in without day
     * numbers ([PlannedRoute.numbersKnown], field S10 2026-12-05) neither, until its route is computed.
     */
    val numbers: Boolean get() = route != null && route.numbersKnown && route.legs.none { it.straight }
}

/**
 * The plan bottom sheet, four steps of ONE body (StepSheet: composed once, a step is only how much
 * shows – dragging never rebuilds it): rolled up = one row (activity icon · time · distance · ⚠ count · small Start),
 * laid over the summary's first line; summary = activity · time + distance, the route lines and the action row; profile
 * = + ascent / descent, difficulty badge (→ route details) and the large elevation profile (slide a finger: the dot runs
 * along the route on the map); points = + the Points list (≡ drag, ✕ delete, tap → map). Way types and surfaces are in
 * the route details only. The ONE filled primary button rides on the sheet's bottom edge from the summary step on.
 */
@Composable
fun PlanPanel(ui: PlanUi, cb: PlanCallbacks, sheetState: StepSheetState? = null, modifier: Modifier = Modifier) {
    val state = sheetState ?: rememberStepSheetState(PlanSize.entries.size, ui.shownSize.step)
    val scroll = rememberScrollState()
    val size = ui.shownSize
    val full = size == PlanSize.FULL
    // leaving the points: the list goes back to its top, so the profile is what the smaller steps show
    LaunchedEffect(full) { if (!full && scroll.value > 0) scroll.animateScrollTo(0) }
    StepSheet(
        step = size.step,
        onStep = { cb.onResize(PlanSize.ofStep(it)) },
        onHandleTap = { cb.onResize(size.tapped()) },
        handleLabel = str(if (ExpandGesture.handleGrows(size)) Res.string.plan_sheet_bigger else Res.string.plan_sheet_smaller),
        state = state,
        onDragging = cb.onSheetDrag,
        // the green button is in the foot (every step); the bar below the body is only air
        barFrom = PlanSize.MINI.step,
        // Plan is blue (owner 2026-11-03): a light blue sheet with a blue handle and top edge – also during a tour
        surfaceColor = OnPathColors.PlanTint, accent = OnPathColors.PlanAccent,
        // the ONE plan-blue button in the sheet's foot (start / back to Navigate), full width, in every step – also rolled up (owner 2026-11-07, A: "Los
        // geht's" was small at the edge): "▶ Los geht's" from two points, during a tour "▲ Weiter geht's" (2026-11-06, C)
        foot = when (PlanFoot.of(ui)) {
            PlanFoot.Kind.BACK -> ({ BackToNavigationButton({ goClick(ui, cb) }) })
            PlanFoot.Kind.GO -> ({ GoButton(ui, cb) })
            PlanFoot.Kind.NONE -> null
        },
        bottomBar = { PlanBar() },
        // the Daumen-Karte (owner 2026-11-26): the sheet floats 12 dp over the bottom edge, PLANEN on its top edge
        floating = true,
        // 8 dp air above the tab, left on one line with the content (owner 2026-12-13, tester feedback punkt 12)
        handleStart = { PlanModeLabel(editing = ui.tourRunning, recElapsedS = ui.tour?.takeIf { !it.paused }?.elapsedS, onEnd = cb.onEndTour, modifier = Modifier.padding(top = PlanSpacing.ABOVE_TAB)) },
        modifier = modifier.navigationBarsPadding()
            .padding(start = OnPathShapes.THUMB_EDGE_DP.dp, end = OnPathShapes.THUMB_EDGE_DP.dp, bottom = OnPathShapes.THUMB_EDGE_DP.dp),
    ) {
        // the pulled-up sheet has ONE fixed height (owner): deleting / adding / moving points (or the routing
        // bar) never makes its top edge jump; the scrolling area takes what is left
        val bodyH = (LocalConfiguration.current.screenHeightDp * FULL_SHEET_FRACTION).dp - PRIMARY_BAR
        val sheet = this
        Column(Modifier.fillMaxWidth().height(bodyH)) { PlanBody(sheet, ui, cb, scroll, state::barShown) }
    }
}

/**
 * The plan row's pills: the deeper sage [OnPathColors.PaperDeep] (palette D, owner 2026-11-12), ink blue words (owner
 * 2026-11-06 variant C – no light blue; 5.7:1).
 */
internal val PillBlueLight = OnPathColors.PaperDeep
internal val PillBlueInk = OnPathColors.ActionEdit

@Composable
private fun pillFill(enabled: Boolean): Color = PillBlueLight.copy(alpha = if (enabled) 1f else 0.5f)

private fun pillInk(enabled: Boolean): Color = if (enabled) PillBlueInk else PillBlueInk.copy(alpha = 0.38f)

@Composable
private fun PlanAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit,
                       on: Boolean = false, onDesc: String? = null) {
    val tint = if (on) OnPathColors.CardWhite else pillInk(enabled)
    // icon and word side by side (owner 2026-10-31: the stacked label made the row twice as high); a light pill so it
    // reads as a button, calm like the activity field (owner 2026-11-01); 40 dp to see, 48 dp to touch. [on]: a switch
    // that is on (Material 3 filter chip: filled, the sign becomes ✓) – "↻ Rundtour" on a round trip (#40)
    Row(Modifier.heightIn(min = 48.dp).padding(vertical = 4.dp).clip(CircleShape)
        .background(if (on) OnPathColors.PlanAccent else pillFill(enabled))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (on && onDesc != null) Modifier.clearAndSetSemantics {
            contentDescription = onDesc; role = Role.Button; selected = true; onClick { onClick(); true }
        } else Modifier)
        .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) Icons.Filled.Check else icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1,
            modifier = Modifier.padding(start = 6.dp))
    }
}

/** Share of the screen height the pulled-up plan sheet always takes (below the grab handle). */
internal const val FULL_SHEET_FRACTION = 0.62f
/** Height of the bottom row at the sheet's bottom (4 dp gap + 48 dp button), with and without a tour. */
private val PRIMARY_BAR = 52.dp
@Composable
private fun ColumnScope.PlanBody(sheet: StepSheetScope, ui: PlanUi, cb: PlanCallbacks, scroll: ScrollState,
                                 barShown: () -> Float) {
    val route = ui.route
    val full = ui.shownSize == PlanSize.FULL
    // What the rolled-up step hides is not for TalkBack / tests (it lies under the sheet's bottom edge)
    val belowStep = if (ui.collapsed) Modifier.clearAndSetSemantics { } else Modifier
    // the card's top row (Daumen-Karte, owner 2026-11-26, [ThumbHead]): empty – search field + ☰ + chips; with a plan –
    // activity · time · km · ↑↓ + 🔍 + ☰ in the same row. The rolled-up step is this row (over the foot's button)
    Spacer(Modifier.height(PlanSpacing.UNDER_TAB)) // room under the PLANEN tab (owner 2026-11-27, PlanSpacing)
    ThumbHead(ui, cb)
    Spacer(with(sheet) { Modifier.stepEnd(PlanSize.COLLAPSED.step) })
    // „Berechnen“ / „Trotzdem planen“ tapped (owner 2026-11-27): only that button spins while its run goes, no sentence
    var calcAsked by remember { mutableStateOf<NotRouted?>(null) }
    if (!ui.routing && calcAsked != null) androidx.compose.runtime.SideEffect { calcAsked = null }
    Column(Modifier.fillMaxWidth().then(belowStep)) {
        ui.startApprox?.let { StartApproxLine(it) }
        SummaryLines(ui, cb, calcAsked) { calcAsked = it }
    }
    // no step guide any more (owner 2026-11-26: the search card says how to begin)
    val guide = false
    // an empty plan during a tour shows no „Tour läuft noch“ sheet: emptying it goes back to Navigate (owner 2026-11-27)
    // a tap on the open map (hold-only): the same hand says how to set a point – in the step the sheet opens at
    if (ui.tapHint) Box(Modifier.fillMaxWidth().padding(top = 6.dp).then(belowStep)) { TapHoldHint() }
    // without a route, the calculation's state belongs to the summary step too – below it, the low sheet hid it behind
    // its foot (the navigation bar; Meran pictures D04)
    if (route == null && !(ui.routing && calcAsked != null)) Box(Modifier.fillMaxWidth().then(belowStep)) { SubLine(ui, route) }
    // a followed day of a multi-day tour: „Tag 4 von 6“ (MD-2: another day via Meine Touren; no whole trip here, MD-1)
    if (ui.dayHead != null) Box(Modifier.fillMaxWidth().then(belowStep)) { DayHeadLine(ui.dayHead) }
    if (ui.offlineInfo != null && ui.pointCount > 0)
        Box(Modifier.fillMaxWidth().padding(top = 6.dp).then(belowStep)) { OfflineInfoLine(ui.offlineInfo, ui.offline) }
    // the summary step ends under the summary lines
    Spacer(with(sheet) { Modifier.stepEnd(PlanSize.MINI.step) })
    var viewport by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    Column(Modifier.fillMaxWidth().weight(1f).onGloballyPositioned { viewport = it }.then(belowStep)
        .verticalScroll(scroll, enabled = full)) {
        if (route != null) SavedLine(ui)
        // while a route is calculated the old profile stays where it is, faded and still (owner 2026-11-06: the sheet
        // went down and up on Reverse / Round trip – the profile, the badge and the lines vanished and came back)
        if (route != null) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp).calculating(ui.routing)
                .semantics { contentDescription = Txt.s(Res.string.plan_elevation_profile) }) {
                // stable callbacks: a new PlanCallbacks (every sheet recomposition) must not recompose the profile
                val highlight = cb.onHighlight
                // the gradient legend lives on Route details only
                Box {
                    ElevationProfile(route.points, height = PROFILE_HEIGHT, gradient = true,
                        onHighlight = highlight, onRelease = remember(highlight) { { highlight(null) } })
                    // the difficulty sits on the profile's top right (the facts are in the card's top row)
                    if (ui.numbers) DifficultyBadge(rememberRating(route, ui.activity),
                        Modifier.align(Alignment.TopEnd)
                            .clickable(enabled = !ui.routing, role = Role.Button, onClickLabel = str(Res.string.plan_show_route_details), onClick = cb.onDetails))
                }
            }
        }
        Spacer(with(sheet) { Modifier.height(4.dp).stepEnd(PlanSize.COMPACT.step) { scroll.value.toFloat() } })
        // below the profile step the list is hidden behind the button: not for touch, not for TalkBack / tests
        if (!guide) Box(if (full) Modifier else Modifier.clearAndSetSemantics { }) {
            PointsSection(
                ui.points,
                onMove = cb.onMovePoint, onDelete = cb.onDeletePoint, onShow = cb.onShowPoint,
                modifier = Modifier.padding(top = 4.dp),
                scroll = scroll, viewport = { viewport },
                // the full sheet hides the map's undo pill (no room): the same undo / redo at the "Punkte" title (owner
                // 2026-11-18, answer 4); only in the full step – below it the map's pill is there
                onUndo = if (full && ui.canUndo) cb.onUndo else null,
                onRedo = if (full && ui.canRedo) cb.onRedo else null,
            )
        }
    }
}

/** The plan head ([PlanHead]: plan row · facts), then the route state lines under it (ERROR, WARNING, INFO). */
@Composable
private fun SummaryLines(ui: PlanUi, cb: PlanCallbacks, calcAsked: NotRouted? = null, onCalcAsked: (NotRouted) -> Unit = {}) {
    val route = ui.route
    PlanHead(ui, cb)
    // a long calculation: the wait window over the map (form A, owner 2026-11-19 – progress/PlanWait.kt, one owner OneWait) with Cancel
    val notRouted = if (ui.routing) calcAsked else ui.notRouted
    if (route == null && ui.pointCount >= 2 && notRouted != null)
        NotRoutedBar(notRouted, busy = ui.routing) { onCalcAsked(notRouted); cb.onPlanAnyway() }
    // route state, one line per kind: ERROR, WARNING, INFO
    val loadingNotice = RoutingDataNotice.isNotice(ui.error)
    val routeError = ui.error?.takeIf { !loadingNotice }
    when {
        // an unreachable point and a failed leg are the same kind: one red line (+N more) – the gap line has the failed
        // legs in it already (AppViewModel.planGapText → PlanGapLine, as the planner)
        ui.gapText != null -> ErrorLine(ui.gapText,
            onShow = cb.onShowGap, retry = if (PlanFoot.retryShown(ui)) cb.onRetry else null)
        routeError != null -> ErrorLine(routeError, retry = if (PlanFoot.retryShown(ui)) cb.onRetry else null)
    }
    ui.warnText?.let { Box(Modifier.calculating(ui.routing)) { WarnLine(it, cb.onWarnings) } }
    if (loadingNotice) InfoLine(ui.error!!)
    ui.changedText?.let { Box(Modifier.calculating(ui.routing)) { InfoLine(it, onTap = cb.onRouteChanged) } }
}

/**
 * The plan head (owner 2026-11-05, R5): the plan row [✕ Neu planen] [⇅ Umkehren] [↻ Rundtour] as light blue pills with
 * words (signs only when the words do not fit; from one point on), a hairline, then the route's facts: time (big, tap =
 * Time details) · km · ↑ ↓ – the difficulty on the profile's top right while the facts keep one line, else at the end of
 * their second line, never on the curve. The activity is a chip in the card's top row ([ThumbHead]); Save is in ☰.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PlanHead(ui: PlanUi, cb: PlanCallbacks) {
    val canClear = RouteRules.canClear(ui.pointCount)
    val clear = str(Res.string.plan_close_plan)
    val rev = str(Res.string.plan_reverse)
    val loop = str(Res.string.plan_round_trip)
    val loopOn = str(Res.string.plan_round_trip_on_desc)
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = MaterialTheme.typography.labelMedium
    // a pill that cannot act is not there (owner 2026-11-27: „Was man nicht braucht, ist auch nicht sichtbar“)
    val pills = PlanRow.pills(ui.pointCount, ui.canReverse, ui.roundTrip, ui.canRoundTrip, multiDay = ui.dayHead != null)
    if (pills.isNotEmpty()) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(top = PlanSpacing.ABOVE_PILLS)) {
        fun word(p: PlanRow.Pill) = when (p) { PlanRow.Pill.CLEAR -> clear; PlanRow.Pill.REVERSE -> rev; PlanRow.Pill.LOOP -> loop }
        val wordW = with(density) { pills.sumOf { tm.measure(word(it), style).size.width }.toDp() }
        // the pills (12 + 20 + 6 + word + 12 each) + room between
        val words = PlanRow.wordsFit(wordW.value, maxWidth.value, pills.size)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = when {
                !words -> Arrangement.SpaceEvenly
                pills.size == 3 -> Arrangement.SpaceBetween
                else -> Arrangement.spacedBy(8.dp)
            }, verticalAlignment = Alignment.CenterVertically) {
            for (p in pills) when (p) {
                PlanRow.Pill.CLEAR -> if (words) PlanAction(Icons.Filled.Close, clear, canClear, cb.onClear)
                    else PlanIconPill(Icons.Filled.Close, clear, canClear, cb.onClear)
                PlanRow.Pill.REVERSE -> if (words) PlanAction(Icons.Outlined.SwapVert, rev, true, cb.onReverse)
                    else PlanIconPill(Icons.Outlined.SwapVert, rev, true, cb.onReverse)
                PlanRow.Pill.LOOP -> if (words) PlanAction(Icons.Outlined.Loop, loop, true, cb.onRoundTrip, on = ui.roundTrip, onDesc = loopOn)
                    else PlanIconPill(Icons.Outlined.Loop, if (ui.roundTrip) loopOn else loop, true, cb.onRoundTrip, on = ui.roundTrip)
            }
        }
    }
    // the hairline under the plan row (a route being calculated: the pill on the map, then the box – WaitForm)
    if (ui.pointCount >= 1) Box(Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 1.dp).height(3.dp), contentAlignment = Alignment.Center) {
        HorizontalDivider(thickness = 1.dp, color = OnPathColors.PlanAccent.copy(alpha = 0.18f))
    }
}

/**
 * The Daumen-Karte's top row (owner 2026-11-26, picture page B1): one fixed row in the thumb's reach. Empty plan: the
 * search field "Wohin soll’s gehen?" + ☰, under it the activity and "Meine Touren" as chips; only the start: [ThumbGoalRow].
 * With a route: the activity, the facts (time · km · ↑ ↓; a tap on the time = Time details) + 🔍 (add a goal) + ☰.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ThumbHead(ui: PlanUi, cb: PlanCallbacks) {
    if (ui.pointCount == 0) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ThumbSearchField(cb.onSearch, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            AppMenuButton(cb.menu, square = true)
        }
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ThumbActivityChip(ui.activity, ui.sac, cb.onActivity, words = true)
            ThumbChip(Icons.Outlined.FolderOpen, str(Res.string.plan_menu_my_routes), cb.onMyRoutes)
        }
        return
    }
    val route = ui.route; if (ui.pointCount == 1 && route == null) return ThumbGoalRow(ui.activity, ui.sac, cb.onActivity, cb.onSearch) { AppMenuButton(cb.menu, square = true) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ThumbActivityChip(ui.activity, ui.sac, cb.onActivity, words = false)
        Spacer(Modifier.width(8.dp))
        androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // no title (owner 2026-11-26: „Neuer Plan“ goes); a leg not routed: no numbers either (rule 2, [PlanUi.numbers])
            if (route == null || !ui.numbers) Spacer(Modifier.height(40.dp))
            // with a route: time · km · ↑ as pieces that wrap between them, never "…" (a tap on the time = Time details)
            else {
                Text(instrument(com.onpath.app.routing.PlannedNumbers.time(route.durationS), MaterialTheme.typography.titleLarge),
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false,
                    modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClickLabel = str(Res.string.plan_time_details), onClick = cb.onTimeDetails)
                        .wrapContentHeight(Alignment.CenterVertically).calculating(ui.routing))
                Text(instrument(Format.distance(route.distanceM), MaterialTheme.typography.titleMedium),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    softWrap = false, modifier = Modifier.align(Alignment.CenterVertically).calculating(ui.routing))
            }
            if (route != null && ui.numbers) Text(instrument("↑${Format.meters(com.onpath.app.routing.PlannedNumbers.dayAscentM(route.ascentM))}", MaterialTheme.typography.bodyLarge),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                softWrap = false, modifier = Modifier.align(Alignment.CenterVertically).calculating(ui.routing))
            // rolled up the warning line is hidden: its ⚠ count stays in the row
            if (ui.collapsed && !ui.routing && ui.warnText != null && ui.warnCount > 0) Row(Modifier.align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Warning, null, tint = OnPathColors.Amber, modifier = Modifier.size(20.dp))
                Text("${ui.warnCount}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = OnPathColors.Amber, modifier = Modifier.padding(start = 2.dp))
            }
        }
        Spacer(Modifier.width(8.dp))
        ThumbSquare(Icons.Outlined.Search, str(Res.string.plan_search_hint), cb.onSearch)
        Spacer(Modifier.width(8.dp))
        AppMenuButton(cb.menu, square = true)
    }
}

/**
 * While a route is calculated the sheet keeps its height (owner 2026-11-06, Pixel: on Reverse / Round trip the sheet went
 * down and up): what is there stays, faded and not touchable; the bar runs in the plan row's hairline. The slow case
 * (after seconds) is the wait window over the map – the sheet takes no room for it.
 */
object PlanCalculating {
    const val FADED = 0.4f
}

/** Faded and not touchable while a route is calculated ([PlanCalculating]); the layout stays the same. */
private fun Modifier.calculating(on: Boolean): Modifier = if (!on) this else this
    .graphicsLayer { alpha = PlanCalculating.FADED }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

/** The plan row's sign-only buttons (a large font): a light blue circle (40 dp) in a 48 dp touch target, TalkBack names it. */
@Composable
private fun PlanIconPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit,
                         on: Boolean = false) {
    Box(Modifier.size(48.dp).clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
        .semantics { contentDescription = label; if (on) selected = true }, contentAlignment = Alignment.Center) {
        // a switch that is on: filled plan blue, white sign (the round trip sign stays – a ✓ alone would not say what)
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (on) OnPathColors.PlanAccent else pillFill(enabled)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (on) OnPathColors.CardWhite else pillInk(enabled), modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The one full-width start button "▶ Los geht's" – in the plan ink blue [OnPathColors.PlanGo], white words (owner 2026-11-12,
 * variant F: "blue = planning, green = on the way"; like "Weiter geht's" back to Navigate, Navigate's own green stays);
 * TalkBack hears the full label with the activity.
 */
@Composable
private fun GoButton(ui: PlanUi, cb: PlanCallbacks) {
    val full = primaryLabel(ui)
    val outlined = PlanFoot.goOutlined(ui)
    val enabled = ui.tourRunning || ui.canStart
    val modifier = Modifier.fillMaxWidth().heightIn(min = PlanFoot.HEIGHT).semantics { contentDescription = full }
    val content: @Composable RowScope.() -> Unit = {
        // the map check before the start runs (Pixel 7, 2026-12-04: a tap must never look like nothing)
        if (ui.starting) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp),
            color = if (outlined) OnPathColors.PlanGo else androidx.compose.ui.graphics.Color.White, strokeWidth = 2.5.dp)
        else Icon(goIcon(ui), null, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(goLabel(ui), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false,
            modifier = Modifier.clearAndSetSemantics { })
    }
    // the red line with „Route erneut berechnen“ is in the sheet: that is the one filled button, „Los geht's“ only outlined –
    // starting works as ever (owner 2026-12-05 10:39: „‚Los geht's' abschwächen“)
    if (outlined) androidx.compose.material3.OutlinedButton(onClick = { goClick(ui, cb) }, enabled = enabled, modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.PlanGo),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, if (enabled) OnPathColors.PlanGo else OnPathColors.PlanGo.copy(alpha = 0.38f)),
        content = content)
    else Button(colors = ActionButtons.planGo(), onClick = { goClick(ui, cb) }, enabled = enabled, modifier = modifier, content = content)
}

/** The large profile of the profile step. */
private val PROFILE_HEIGHT = 120.dp

/** Below the body: only air – the ONE green button is in the sheet's foot ([PlanFoot], every step). */
@Composable
private fun ColumnScope.PlanBar() {
    Spacer(Modifier.height(8.dp))
}

/** Start, or back to the navigation during a tour (also resumes a paused recording). */
private fun goClick(ui: PlanUi, cb: PlanCallbacks) {
    val tour = ui.tour
    if (tour != null) { if (tour.paused) cb.onPause(false); cb.onContinue() }
    else if (ui.tourRunning) cb.onContinue() else cb.onStartNavigation()
}

/** What the sheet's foot carries – ONE full-width green button, in every step (pure). */
object PlanFoot {
    enum class Kind { NONE, GO, BACK }

    /**
     * During a tour "▲ Weiter geht's" back to Navigate (owner 2026-11-06, C); without one "▶ Los geht's" from two points
     * (owner 2026-11-07, A: big and centred, also rolled up); else nothing – a plain recording without a plan is ☰ →
     * "Nur aufzeichnen" (owner 2026-11-06: "Los geht's ohne Route" in the sheet was confusing).
     */
    fun of(ui: PlanUi): Kind = when {
        ui.tour != null || ui.tourRunning -> Kind.BACK
        ui.pointCount >= 2 -> Kind.GO
        else -> Kind.NONE
    }

    /** The red line of legs not worked out twice carries „Route erneut berechnen“ ([PlanUi.retryAsk]; not while calculating). */
    fun retryShown(ui: PlanUi): Boolean =
        ui.retryAsk && !ui.routing && ui.error != null && !RoutingDataNotice.isNotice(ui.error)

    /** „Los geht's“ only outlined while [retryShown]: „Route erneut berechnen“ is then the one filled button (owner 2026-12-05). */
    fun goOutlined(ui: PlanUi): Boolean = of(ui) == Kind.GO && retryShown(ui)

    /** The button's height – the one primary action of the sheet. */
    val HEIGHT = 56.dp
}

/**
 * ERROR line: the route does not do what was asked – a plan point it does not reach ("② erst ab T2 erreichbar") or a
 * leg the router could not do ("Point 1 → 2: no path found"). Red ⚠ + bold red text, in the summary (visible in the
 * small step), no OK and never self-dismissing – it goes when the plan changes. With [onShow] the whole line is the
 * tap target with a › like the amber line (owner 2026-11-07): the map shows the section.
 */
@Composable
private fun ErrorLine(text: String, onShow: (() -> Unit)? = null, retry: (() -> Unit)? = null) {
    val red = OnPathColors.Error
    // legs not worked out twice: the line with a clear filled „Route erneut berechnen“ under it (owner 2026-12-05: „Dazu ein
    // deutlicher Knopf“) – the theme's filled primary button (ui-style: Buttons), the planner's #notice button
    if (retry != null) return Column(Modifier.fillMaxWidth()) {
        ErrorLine(text, onShow)
        androidx.compose.material3.Button(onClick = retry, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp)) {
            Text(str(Res.string.plan_route_again), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp).clip(MaterialTheme.shapes.small)
        .then(if (onShow != null) Modifier.clickable(role = Role.Button, onClickLabel = str(Res.string.common_show)) { onShow() } else Modifier)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // the warning triangle in red (Chriss 2026-12-06: the ✕ „sieht immer aus wie etwas, das sich zumachen kann“) – the planner's red ⚠
        Icon(Icons.Outlined.Warning, null, tint = red, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold,
            color = red, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onShow != null) Icon(Icons.Filled.ChevronRight, null, tint = red, modifier = Modifier.size(20.dp))
    }
}

/**
 * INFO line: good to know, nothing to do – grey text, no box. Tappable when
 * [onTap] is set (then a ›).
 */
@Composable
internal fun InfoLine(text: String, onTap: (() -> Unit)? = null, maxLines: Int = 2) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(MaterialTheme.shapes.small)
        .then(if (onTap != null) Modifier.clickable(role = Role.Button) { onTap() } else Modifier)
        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Info, null, tint = grey, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = grey,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (onTap != null) Icon(Icons.Filled.ChevronRight, null, tint = grey, modifier = Modifier.size(20.dp))
    }
}

/**
 * WARNING line: ONE amber line when the route has something to know ("1.2 km pushing ·
 * steps · 2 sections above T2") or changed with the activity. The whole line is the tap target (→ list of spots).
 */
@Composable
internal fun WarnLine(text: String, onTap: () -> Unit) {
    val amber = OnPathColors.Amber
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
        .clickable(role = Role.Button, onClickLabel = str(Res.string.plan_warn_show_spots)) { onTap() }
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Warning, null, tint = amber, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = amber,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = amber, modifier = Modifier.size(20.dp))
    }
}

/**
 * Visible save state instead of a message: "Saved as “Name”", or "“Name” · changed, not saved". Only a line (ANZEIGE):
 * the name is changed in Save's dialog or My routes → ⋮ → Rename (owner 2026-10-31, no rename in place).
 */
@Composable
private fun SavedLine(ui: PlanUi) {
    val name = ui.savedName ?: return
    val saved = !ui.unsaved
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (saved) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
            tint = if (saved) OnPathColors.Good else grey, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (saved) str(Res.string.plan_saved_as, name) else str(Res.string.plan_changed_not_saved, name),
            style = MaterialTheme.typography.bodySmall, color = grey,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** First line: time + distance (or "Plan a route"); a tap on them = Time details (how the time was calculated). */
@Composable
private fun Title(ui: PlanUi, route: PlannedRoute?, onTimeDetails: () -> Unit) {
    if (route == null) {
        Text(str(EmptyPlanTitle.of(ui)), style = MaterialTheme.typography.titleLarge, maxLines = 1)
        return
    }
    Row(Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
        .clickable(role = Role.Button, onClickLabel = str(Res.string.plan_time_details), onClick = onTimeDetails),
        verticalAlignment = Alignment.CenterVertically) {
        Text(instrument(com.onpath.app.routing.PlannedNumbers.time(route.durationS), MaterialTheme.typography.titleLarge),
            style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Text(instrument(Format.distance(route.distanceM), MaterialTheme.typography.titleMedium),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 1.dp))
    }
}

/**
 * The title of a plan without a route (owner 2026-11-06, start screen): an empty plan with no tour asks
 * "Wohin soll’s gehen?" – the question is the title, "Neuer Plan" was a label nobody needed; otherwise (one point,
 * during a tour) "Neuer Plan" as before.
 */
internal object EmptyPlanTitle {
    fun asks(pointCount: Int, touring: Boolean): Boolean = pointCount == 0 && !touring
    fun of(ui: PlanUi) = if (asks(ui.pointCount, ui.tour != null || ui.tourRunning)) Res.string.plan_hint_first_point_question
        else Res.string.plan_plan_a_route
}

/**
 * A tap on the open map in Plan sets nothing (hold-only gestures, owner): ✋ "Gedrückt halten, um hier einen Punkt zu
 * setzen." (owner 2026-11-03, novice fix) – an ANZEIGE line, it stays until the user acts ([AppViewModel.tapHoldHint]).
 */
@Composable
private fun TapHoldHint() {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Icon(Icons.Filled.TouchApp, null, tint = OnPathColors.PlanAccent, modifier = Modifier.padding(top = 1.dp).size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(str(Res.string.plan_hint_tap_hold), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * The plan's mode pill was tapped (owner 2026-11-03, "Ohne Netz ✓ / ⟳ / ⚠"): what it means for this route, in one calm
 * ANZEIGE line – it stays until the plan changes, the pill is tapped again or the mode changes ([AppViewModel.offlineInfo]).
 */
@Composable
private fun OfflineInfoLine(text: String, state: com.onpath.app.domain.OfflineReady.State?) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        // the sign says what the line says – the pill's own ⚠ / ⟳ (Pixel 7, 2026-11-30: a cloud with a tick beside „nicht alle Karten“)
        Icon(OfflineSign.of(state) ?: Icons.Filled.CloudDone, null, tint = if (state == com.onpath.app.domain.OfflineReady.State.MISSING) OnPathColors.Warn else OnPathColors.PlanAccent, modifier = Modifier.padding(top = 1.dp).size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** „Start ungefähr (±200 m)“ (owner 2026-12-05, picture a): small my-location sign, grey words, under the facts row. */
@Composable
private fun StartApproxLine(text: String) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.MyLocation, null, tint = grey, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = grey, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Without a route: what to do next or that it is being calculated (the facts of a route are in [PlanHead]). */
@Composable
private fun SubLine(ui: PlanUi, route: PlannedRoute?) {
    if (route != null) return
    if (ui.notRouted != null && !ui.routing && ui.pointCount >= 2) return // the not-routed notice says it
    // "Calculating the route…" only while a request runs (not after Cancel); no line with 0 / 1 point (owner 2026-11-27)
    val line = PlanStatus.noRouteLine(ui.pointCount, ui.routing, ui.notRouted) ?: return
    Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

internal fun stopColor(i: Int, count: Int): Color = when {
    i == 0 -> OnPathColors.Good
    i == count - 1 && count > 1 -> OnPathColors.Bad
    else -> OnPathColors.Route
}

/** The green button's word: "Los geht's" / during a tour "Navigation" (owner 2026-11-05, F). */
internal fun goLabel(ui: PlanUi): String = Txt.s(if (ui.tourRunning) Res.string.plan_bar_carry_on else Res.string.plan_bar_go)

/** ‹ back to the navigation during a tour, ▶ to start, ● when it only records (no line to follow). */
private fun goIcon(ui: PlanUi): androidx.compose.ui.graphics.vector.ImageVector = when {
    ui.start == PlanStart.RECORD_ONLY -> Icons.Filled.FiberManualRecord
    else -> Icons.Filled.PlayArrow
}

/**
 * TalkBack's words for the green button: "Los geht's · Schloss Nordkirchen" (owner 2026-11-02, onpath.private#16: the
 * destination's name; unnamed destination or a round trip: the activity, "Los geht's · Wandern") / "Weiter · Gravelbike";
 * no point or only one: "Los geht’s · ohne Route" (owner 2026-11-03, fewer terms: Planen / Unterwegs, Route / Tour).
 */
internal fun primaryLabel(ui: PlanUi): String = when {
    ui.tourRunning -> Txt.s(Res.string.plan_carry_on_for, ui.activity.navName)
    ui.start == PlanStart.RECORD_ONLY -> Txt.s(Res.string.plan_start_recording_for)
    else -> Txt.s(Res.string.plan_start_navigation_for, destinationName(ui.points) ?: ui.activity.navName)
}

/** The destination's own name (a place, a search result), or null when it has none (then "Ziel") or the plan is a loop. */
internal fun destinationName(points: List<com.onpath.app.routing.PlanPointRow>): String? {
    val goal = points.lastOrNull()?.takeIf { it.role == com.onpath.app.routing.PointRole.GOAL && !it.loop } ?: return null
    return goal.name.takeIf { it.isNotBlank() && it != Txt.s(Res.string.plan_point_destination) }
}

