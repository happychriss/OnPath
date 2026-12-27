package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.cells.CellState
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.OfflineReady
import com.onpath.app.ui.progress.BuildTitle
import com.onpath.app.ui.progress.WaitButton
import com.onpath.app.ui.progress.WaitMotion
import com.onpath.app.ui.progress.WaitWindowDialog
import com.onpath.strings.*
import kotlinx.coroutines.flow.first

/** The sign at the place of „Offline verfügbar“. [still]: the ring for screenshots. */
@Composable
fun MapBackgroundLabel(ui: MapBackground.Label, onOpen: () -> Unit, still: Float? = null) {
    val orange = ui.look == MapBackground.Look.ORANGE
    val (ground, ink) = when (ui.look) {
        MapBackground.Look.ORANGE -> OnPathColors.TripLoading to OnPathColors.Ink
        MapBackground.Look.GREEN -> OnPathColors.Green to Color.White
        MapBackground.Look.GREY -> Color(0xB3FFFFFF) to Color(0xFF333333)
    }
    val tap = if (ui.opens) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier
    Row(Modifier.padding(bottom = 4.dp).clip(OnPathShapes.Small).then(tap).background(ground)
        .padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        val m = Modifier.size(12.dp)
        when {
            ui.turning && still != null -> CircularProgressIndicator(progress = { still }, modifier = m, color = ink, strokeWidth = 2.dp)
            ui.turning && WaitMotion.mapFlies -> Spacer(m) // the map moves: the ring's place stays, so the words do not jump
            ui.turning && WaitMotion.othersMove() -> CircularProgressIndicator(m, color = ink, strokeWidth = 2.dp) // one thing moves
            !orange && !ui.turning -> Icon(Icons.Filled.Check, null, tint = ink, modifier = m)
        }
        if (ui.turning || !orange) Spacer(Modifier.width(4.dp))
        // a second line begins with the amount, never in the middle of it
        Text(ui.text.substringBefore(" · ") + ui.text.substringAfter(" · ", "").let { if (it.isEmpty()) "" else " · " + it.replace(' ', '\u00A0') }, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = CreditPlace.SIGN_LINES, fontWeight = if (ui.look != MapBackground.Look.GREY) FontWeight.SemiBold else null)
    }
}

/** The sign for what loads now, as [MapCreditTop] draws it; null = the route's or the trip's own label. */
@Composable
internal fun mapBackgroundLabel(vm: AppViewModel): (@Composable () -> Unit)? {
    val data = vm.mapData
    val route = vm.offlineReady?.state
    val trip = vm.multiDay.tripMaps != null
    val maps by rememberDerived(vm.cells.states, vm.cells.installed) { s, i ->
        val here = i.mapTo(HashSet()) { it.id }
        MapBackground.sign(data.background.areas, { s[it] ?: CellState.None }, { it in here })
    }
    val sign = MapBackground.withRouting(maps, data.background.routing)
    // all that is asked for (what the window behind the sign shows): held by the server or without a connection, nothing runs
    val holding by rememberDerived(vm.cells.states, vm.cells.installed) { s, i ->
        MapBackground.holding(MapBackground.loading(s, i.mapTo(HashSet()) { it.id }, vm.cells.holdUpdates).mapNotNull { s[it] })
    }
    val held = holding.takeIf { !data.routingLoading }
    val loading = route == OfflineReady.State.LOADING && held == null || sign == MapBackground.Sign.LOADING
    val done = !loading && (route == OfflineReady.State.READY || route == null && sign == MapBackground.Sign.DONE)
    var green by remember { mutableStateOf(false) }
    LaunchedEffect(loading, done) {
        if (done || sign == null && route == null) data.background.rest()
        val d = data.background.done
        d.seen(loading, done, android.os.SystemClock.uptimeMillis())
        green = d.green(android.os.SystemClock.uptimeMillis())
        while (green) { kotlinx.coroutines.delay(500); green = d.green(android.os.SystemClock.uptimeMillis()) }
    }
    val loads = vm.offlineReady?.loads
    // one sum of the whole load: „Route lädt“ turns into „Umgebung lädt“, its number goes on (captain 2026-12-27)
    var amount by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(loading) {
        while (loading) {
            amount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { data.background.amount()?.signText }
            kotlinx.coroutines.delay(1_000)
        }
        amount = null
    }
    // the box before „Los geht’s“ shows the loading itself (owner, V1A): never two wait signs at once
    if (vm.tourSession.startBox != null) return null
    val label = MapBackground.label(route, sign, trip, data.topBoxShown || com.onpath.app.ui.common.Floats.asks, green, held, loads ?: data.background.around, amount) ?: return null
    return { MapBackgroundLabel(label, { data.background.tapped("Plan") }) }
}

/** Navigate: the Plan's offline sign over the scale (owner, place A) – the one wait sign there (no ring under the card); null in Plan. */
@Composable
internal fun navOfflineSign(vm: AppViewModel, mode: AppMode): (@Composable () -> Unit)? {
    if (mode != AppMode.NAVIGATE) return null
    val sign = mapBackgroundLabel(vm)
    return { OfflineSignSlot(vm.offlineReady?.state, { vm.mapData.background.tapped("Navigate") }, vm.multiDay.tripMaps, { loadTripOnMobile(vm) }, sign) }
}

/** The sign tapped: the same wait window with where the loading stands; „OK“ closes it, the loading goes on. */
@Composable
internal fun MapBackgroundWindow(vm: AppViewModel, blocked: Boolean) {
    val data = vm.mapData
    // drawn once for Plan and Navigate (MapScreen); a switch of the mode closes it – never one tapped open in the other mode
    val mode = vm.tourSession.mode
    val seenMode = remember { arrayOf(mode) }
    if (seenMode[0] != mode) { seenMode[0] = mode; LaunchedEffect(mode) { data.background.modeChanged() } }
    if (!data.background.open) return
    if (blocked) { LaunchedEffect(Unit) { data.background.open = false }; return }
    var ui by remember { mutableStateOf<MapLoadUi?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            ui = data.background.windowUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis())
            if (ui == null) { data.background.open = false; break }
            kotlinx.coroutines.delay(1000)
        }
    }
    val title = remember { BuildTitle() } // as long as the window is open: one window, one title
    val shown = ui ?: return
    WaitWindowDialog(shown.window.copy(title = title.of(shown)), backgroundButtons(shown, onOk = { data.background.open = false }, onRetry = data.background::retry,
        onLoadOnMobile = data.background::onMobile, onStop = { data.background.open = false; data.stopMap(first = false) }.takeIf { mode == AppMode.PLAN && MapLoadWait.stoppable(null, shown.newMap, true, vm.recState.value != null) }), onSetting = { data.background.open = false; vm.settingsSlice.openSettings(SettingsPage.OFFLINE_MAPS) })
}

/** OK; at a new map „Abbrechen“ ([onStop]); waiting for Wi-Fi also „Jetzt über Mobilfunk laden“, failed „Erneut versuchen“. */
@Composable
internal fun backgroundButtons(ui: MapLoadUi, onOk: () -> Unit, onRetry: () -> Unit, onLoadOnMobile: () -> Unit, onStop: (() -> Unit)? = null): List<WaitButton> = listOfNotNull(
    WaitButton(str(Res.string.common_ok), main = !(ui.kind == MapLoadUi.Kind.FAILED && ui.retryable), onClick = onOk),
    if (ui.kind == MapLoadUi.Kind.WIFI) WaitButton(MapLoadUi.LOAD_ON_MOBILE, main = false, onClick = onLoadOnMobile) else null,
    if (ui.kind == MapLoadUi.Kind.FAILED && ui.retryable) WaitButton(str(Res.string.common_try_again), onClick = onRetry) else null,
    if (onStop != null && ui.kind != MapLoadUi.Kind.FAILED) WaitButton(str(Res.string.common_cancel), main = false, onClick = onStop) else null)

/**
 * "Offline verfügbar / lädt / unvollständig" (owner): recomputed off the main thread when the line changes, every 3 s while
 * loading or explained ([AppViewModel.offlineInfo]: at once when it opens), else every 20 s (a map region joined, the network back) – file checks only, no downloads. In Plan and in Navigate (Samsung,
 * 0.18.18: computed only in Plan, the Navigate sign stood at the last Plan answer): Navigate counts the followed line (the day it
 * follows), and shows no trip line.
 */
@Composable
internal fun OfflineStateLoop(vm: AppViewModel) {
    val nav = vm.tourSession.mode == AppMode.NAVIGATE
    val line = if (nav) vm.tourFollow.followLine ?: vm.route?.points else vm.route?.points
    LaunchedEffect(line, nav) {
        vm.offlineInfo = false
        var last: OfflineReady.State? = null
        while (true) {
            val r = line?.let { l -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.computeOfflineReady(l) } }
            if (r?.state != last) {
                Problems.trace("cells", "Offline state of the ${if (nav) "followed line" else "route"}: ${last ?: "-"} → ${r?.state ?: "-"}")
                last = r?.state
            }
            vm.offlineReady = r
            vm.multiDay.tripMaps = if (nav) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tripMapsUi(vm) }
            val read = vm.offlineInfo
            val pace = if (read || r?.state == OfflineReady.State.LOADING || r?.loads != null || vm.multiDay.tripMaps != null) 3_000 else 20_000
            kotlinx.coroutines.withTimeoutOrNull(pace.toLong()) {
                androidx.compose.runtime.snapshotFlow { vm.offlineInfo }.first { it && !read }
            }
        }
    }
}
