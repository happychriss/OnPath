package com.onpath.app.ui

import com.onpath.strings.*

import android.location.Location
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.JunctionCue
import kotlinx.coroutines.delay
import com.onpath.app.domain.tour.RestEvent
import com.onpath.app.domain.tour.RestTarget
import com.onpath.app.domain.tour.SmartScreen

/** What the rest view shows: the next turn / roundabout / destination, the distance to it, time left and arrival. */
data class RestUi(
    val event: RestEvent,
    val distanceM: Double,
    /** Time to go (s) of the whole route; null = not known. */
    val toGoS: Double? = null,
    /** Arrival clock "16:40"; null = none. */
    val arriveAt: String? = null,
    /** Metres still to climb on the route; null = not known. */
    val climbM: Double? = null,
)

/**
 * The rest view while cycling (owner, Settings → Navigation → Screen while cycling: Smart): far from the next
 * turn the map gives way to a black screen (OLED: black pixels are off) with the next turn's sign, the distance to it,
 * time left, metres still to climb and arrival – light grey, readable at a glance in the sun. A tap anywhere brings the full map ([SmartScreen.TAP_MS]).
 * The screen stays on (a tap must work); the map below draws nothing meanwhile (MapController.setQuiet).
 */
@Composable
fun RestView(ui: RestUi, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val label = restLabel(ui.event)
    val distance = restDistance(ui.distanceM)
    val tapLabel = str(Res.string.nav_rest_tap)
    val description = str(Res.string.nav_rest_cd, label, distance)
    Box(modifier.fillMaxSize().background(OnPathColors.RestBackground)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap)
        .clearAndSetSemantics { contentDescription = description; onClick(tapLabel) { onTap(); true } }
        .statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // the middle takes what the bottom leaves; the sign gives way first (landscape, the largest font)
            Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CompositionLocalProvider(LocalContentColor provides OnPathColors.RestInk) {
                    RestSign(ui.event, Modifier.weight(1f, fill = false).sizeIn(maxWidth = SIGN, maxHeight = SIGN).aspectRatio(1f))
                }
                val big = restSize(OnPathRestType.distance)
                Text(instrument(distance, big), style = big, color = OnPathColors.RestInk, maxLines = 1)
                Text(label, style = OnPathRestType.word, color = OnPathColors.RestDim, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                ui.toGoS?.let { RestValue(Format.durationShort(it), str(Res.string.nav_rest_time)) }
                // nothing left to climb: no field
                ui.climbM?.takeIf { Math.round(it) > 0 }?.let { RestValue("↑ ${Format.meters(it)}", str(Res.string.nav_rest_climb)) }
                ui.arriveAt?.let { RestValue(it, str(Res.string.nav_arrive)) }
            }
            Text(tapLabel, Modifier.padding(bottom = 28.dp), style = MaterialTheme.typography.bodyMedium, color = OnPathColors.RestHint)
        }
    }
}

private val SIGN = 200.dp

/** A number with its word under it: "40 min" / "noch"; the row's numbers share one baseline (the "↑" is a taller glyph). */
@Composable
private fun RowScope.RestValue(value: String, word: String) = Column(Modifier.alignByBaseline(), horizontalAlignment = Alignment.CenterHorizontally) {
    val st = restSize(OnPathRestType.value)
    Text(instrument(value, st), style = st, color = OnPathColors.RestInk, maxLines = 1)
    Text(word, style = MaterialTheme.typography.bodyMedium, color = OnPathColors.RestHint, maxLines = 1)
}

/** The big numbers grow with the phone's font setting up to 1.3 times; beyond that they would not fit in one line. */
@Composable
private fun restSize(t: TextStyle): TextStyle {
    val k = minOf(1f, 1.3f / LocalDensity.current.fontScale)
    return t.copy(fontSize = t.fontSize * k, lineHeight = t.lineHeight * k)
}

/** The turn card's sign, large: roundabout drawing, turn arrow, or a flag for the destination (colour from LocalContentColor). */
@Composable
private fun RestSign(e: RestEvent, modifier: Modifier) = when {
    e.roundabout != null -> RoundaboutSign(e.roundabout!!, e.angle, modifier)  // RestEvent is in :core: no smart cast
    e.kind != null -> Icon(turnIcon(e.kind!!), null, modifier = modifier)
    else -> Icon(Icons.Filled.Flag, null, modifier = modifier)
}

/** "Right", "Roundabout · exit 2", "Destination". */
internal fun restLabel(e: RestEvent): String = when {
    e.roundabout != null -> JunctionCue.ROUNDABOUT.text(e.roundabout!!)
    e.kind != null -> e.kind!!.label
    else -> Txt.s(Res.string.nav_rest_destination)
}

/** Like the turn card below 1 km ("450 m"), then "2.4 km". */
internal fun restDistance(m: Double): String = if (m < 995) turnDistance(m) else Format.distance(m)

/**
 * Last finger-down anywhere on the app's screen (MainActivity.dispatchTouchEvent; uptime ms): any touch keeps the full
 * map for [SmartScreen.TAP_MS] – a tap on the rest view, a pan, a button.
 */
object ScreenTouch {
    var lastMs by mutableLongStateOf(0L)
        private set

    fun note() { lastMs = SystemClock.uptimeMillis() }
}

/**
 * Something needs the user (owner: then the full map) – a dialog, sheet or the error box over Navigate. The
 * navigation states (off route, arrival question, GPS) are added by NavigateMode.
 */
internal fun AppViewModel.restBlocked(): Boolean = tour.arrivalAsk || tour.endAsk != null || planEdit.routeBackAsk || planRun.longRouteAsk != null ||
    selectedPoi != null || activityCheckSlice.activityCheck != null || errorCard != null ||
    updates.askUpdateDuringTour || tour.unfinished != null || tour.finishedTour != null || setup.setupOpen || settingsSlice.showSettings || routes.open ||
    planRoute.timeDetails != null

/**
 * The rest view decision for this Navigate screen ([SmartScreen], re-checked on every input change and when a hold
 * ends). [on] = allowed now (ScreenPolicy.rest and a tour follows a line); [fix] = the latest position (its speed).
 */
@Composable
internal fun rememberRest(on: Boolean, attention: Boolean, target: RestTarget?, fix: Location?): Boolean {
    val gate = remember { SmartScreen() }
    LaunchedEffect(fix) {
        gate.noteSpeed(fix?.takeIf { it.hasSpeed() }?.speed?.toDouble(), SystemClock.uptimeMillis())
    }
    val input = SmartScreen.In(on, attention, target?.key, target?.distanceM, if (on) ScreenTouch.lastMs else 0L)
    var rest by remember { mutableStateOf(false) }
    LaunchedEffect(input) {
        while (true) {
            val now = SystemClock.uptimeMillis()
            rest = gate.rest(input, now)
            delay(gate.recheckInMs(now).coerceIn(50L, 1_000L))
        }
    }
    return rest && on
}

/** The rest view over Navigate: fades in calmly, away quickly (the map is ready underneath). */
@Composable
internal fun RestLayer(ui: RestUi?, onTap: () -> Unit) {
    var last by remember { mutableStateOf(ui) }
    if (ui != null) last = ui
    AnimatedVisibility(visible = ui != null, enter = fadeIn(tween(400)), exit = fadeOut(tween(120))) {
        last?.let { RestView(it, onTap) }
    }
}
