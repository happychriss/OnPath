package com.onpath.app.ui.progress

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.onpath.app.map.MapController
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.warmShadow
import com.onpath.strings.*

/** What the map's wait window will say once it opens ([com.onpath.app.ui.MapLoadModal] sets it while the user waits for a map); null = no map wait. */
object MapWaitTitle {
    var now by mutableStateOf<String?>(null)
    /** How that wait shows now ([WaitForm], set by [WaitPillHost] from the same wait): while it shows, no pill offers that map. */
    var form by mutableStateOf(WaitForm.NOTHING)
}

/** How long [active] has lasted, in the steps the rule needs (0, [WaitForm.LOOP_MS], [WaitForm.BOX_MS]); 0 again when it ends. */
@Composable
fun rememberWaited(active: Boolean): Long {
    var ms by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        ms = 0L
        if (!active) return@LaunchedEffect
        kotlinx.coroutines.delay(WaitForm.LOOP_MS); ms = WaitForm.LOOP_MS
        kotlinx.coroutines.delay(WaitForm.BOX_MS - WaitForm.LOOP_MS); ms = WaitForm.BOX_MS
    }
    return if (active) ms else 0L
}

/** What the user waits for on the Plan map right now, in the words of its box; null = nothing. A plan's / day's wait: [PlanWait] decides alone. */
private fun waitText(vm: AppViewModel): String? = when {
    vm.suggest.searching -> Txt.s(Res.string.wait_title_suggest)
    PlanWait.active -> PlanWait.shown.pill
    vm.searchFlow.sharedLookup -> Txt.s(Res.string.plan_finding_shared_place)
    vm.placeAdd.holdMeasuring != null -> Txt.s(Res.string.wait_title_route)
    else -> null
}

/**
 * The loop (Chriss 2026-11-29, picture warten-vorschlag-3.png): the one white pill with a spinner while the user waits a few
 * seconds on the Plan map ([WaitForm.LOOP]) – for a route, a map, a round trip, a shared place. It goes when the box opens
 * ([WaitMotion]: one thing moves). Not over a menu ([com.onpath.app.ui.plan.PlaceMenusState.mapOverlayOpen]), not beside a
 * question or box ([question]). Place: [WaitPillPlace] between [topPx] and [bottomPx] (the sheet), never over the own position.
 */
@Composable
fun WaitPillHost(vm: AppViewModel, controller: MapController?, cameraTick: () -> Int, topPx: Int, bottomPx: Int, question: Boolean) {
    val text = waitText(vm)
    val waited = rememberWaited(text != null)
    val mapForm = if (MapWaitTitle.now == null) WaitForm.NOTHING else WaitForm.of(waited)
    androidx.compose.runtime.SideEffect { MapWaitTitle.form = mapForm }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MapWaitTitle.form = WaitForm.NOTHING } }
    if (text == null || !WaitMotion.othersMove()) return
    // the plan's / day's wait: its owner (OneWait) already said pill – only a menu or a question stands it aside here
    val own = PlanWait.active && !vm.suggest.searching
    val form = if (own) (if (vm.placeMenus.mapOverlayOpen || question) WaitForm.NOTHING else WaitForm.LOOP)
        else WaitForm.of(minOf(waited, WaitForm.BOX_MS - 1), menu = vm.placeMenus.mapOverlayOpen, question = question)
    if (form != WaitForm.LOOP) return
    cameraTick() // the own position moves with the camera
    val dot = vm.tracker.location.value?.let { controller?.toScreen(GeoPoint(it.latitude, it.longitude)) }?.let { it.x to it.y }
    val gap = with(LocalDensity.current) { DOT_GAP.roundToPx() }
    Layout({ WaitPill(text) }, Modifier.fillMaxSize()) { m, c ->
        val pill = m.single().measure(c.copy(minWidth = 0, minHeight = 0))
        layout(c.maxWidth, c.maxHeight) {
            pill.place((c.maxWidth - pill.width) / 2,
                WaitPillPlace.topPx(topPx, c.maxHeight - bottomPx, c.maxWidth, pill.width, pill.height, dot, gap))
        }
    }
}

/** Clear of the position dot (its ring and the direction arrow). */
private val DOT_GAP = 28.dp

/** The pill itself: white, a spinner, the words of the box that would follow. Not a touch target: gestures pass. [still]: for screenshots. */
@Composable
fun WaitPill(text: String, modifier: Modifier = Modifier, still: Float? = null) {
    Surface(shape = OnPathShapes.Pill, color = OnPathColors.CardWhite, contentColor = OnPathColors.Ink,
        modifier = modifier.padding(horizontal = 80.dp).warmShadow(OnPathShadow.LOW, OnPathShapes.Pill).semantics { liveRegion = LiveRegionMode.Polite }
            .waitTag(WaitTags.PILL)) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val m = Modifier.padding(end = 10.dp).size(20.dp)
            if (still != null) CircularProgressIndicator(progress = { still }, modifier = m, color = OnPathColors.PlanAccent, strokeWidth = 2.5.dp)
            else CircularProgressIndicator(m, color = OnPathColors.PlanAccent, strokeWidth = 2.5.dp)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/**
 * The test names of the wait signs (E2E TourTapAllE2ETest counts them: at most one at a time, Chriss' wait-signs rule):
 * the pill and the box / window. Seen by UiAutomator as their resource id.
 */
object WaitTags {
    const val PILL = "onpath-wait-pill"
    const val WINDOW = "onpath-wait-window"
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.waitTag(tag: String): Modifier = semantics { testTagsAsResourceId = true }.testTag(tag)

/** Takes every press while the round-trip search runs before its box opens: the map gets none (as under the box). */
@Composable
fun PressBlocker() = Box(Modifier.fillMaxSize().pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
})

/** The map wait box's sentence why a route waits – two versions until the owner chose (Developer tools, night answer 2026-11-30). */
object RouteWhy {
    private var saved by mutableStateOf<Boolean?>(null)

    @Composable
    fun long(): Boolean {
        if (androidx.compose.ui.platform.LocalInspectionMode.current) return false
        val ctx = androidx.compose.ui.platform.LocalContext.current
        return saved ?: try { com.onpath.app.data.Prefs(ctx).waitWhyLong } catch (e: Exception) {
            com.onpath.app.debug.Problems.warn("ui", "Wait sentence switch not read – the short one", e); false
        }.also { saved = it }
    }

    fun set(ctx: android.content.Context, on: Boolean) {
        saved = on
        try { com.onpath.app.data.Prefs(ctx).waitWhyLong = on }
        catch (e: Exception) { com.onpath.app.debug.Problems.warn("ui", "Wait sentence switch not kept", e) }
    }

    @Composable
    fun text(): String = str(if (long()) Res.string.wait_why_map_route_long else Res.string.wait_why_map_route)
}
