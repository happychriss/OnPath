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
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.ui.progress.WaitButton
import com.onpath.app.ui.progress.WaitMotion
import com.onpath.app.ui.progress.WaitWindowDialog
import com.onpath.strings.*

/** The areas the user sent to the background (F-PLAN-33), and whether their progress window is open. Main thread. */
class MapBackgroundState {
    /** Waited for in a window that the user hid; also what still loaded when the app was closed. */
    var areas by mutableStateOf(emptySet<CellId>()); private set
    var open by mutableStateOf(false)
    private var doneAt = -1L

    fun hide(cells: Collection<CellId>) { areas = areas + cells; doneAt = -1L }
    fun clear() { areas = emptySet(); open = false; doneAt = -1L }
    /** [now]: uptime ms; what the sign says is followed about every second. */
    fun seen(sign: MapBackground.Sign?, now: Long) { doneAt = if (sign != MapBackground.Sign.DONE) -1L else if (doneAt < 0) now else doneAt }
    /** The user touched the map: the grey „Karte geladen“ goes. */
    fun touched(now: Long) { if (MapBackground.mayGo(doneAt, now)) clear() }
}

/** The sign at the place of „Offline verfügbar“. [still]: the ring for screenshots. */
@Composable
fun MapBackgroundLabel(ui: MapBackground.Label, onOpen: () -> Unit, still: Float? = null) {
    val orange = ui.look == MapBackground.Look.ORANGE
    val ink = if (orange) OnPathColors.Ink else Color(0xFF333333)
    val tap = if (ui.opens) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier
    Row(Modifier.padding(bottom = 4.dp).clip(OnPathShapes.Small).then(tap).background(if (orange) OnPathColors.TripLoading else Color(0xB3FFFFFF))
        .padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        val m = Modifier.size(12.dp)
        when {
            ui.turning && still != null -> CircularProgressIndicator(progress = { still }, modifier = m, color = ink, strokeWidth = 2.dp)
            ui.turning && WaitMotion.othersMove() -> CircularProgressIndicator(m, color = ink, strokeWidth = 2.dp) // one thing moves
            ui.look == MapBackground.Look.GREY -> Icon(Icons.Filled.Check, null, tint = ink, modifier = m)
        }
        if (ui.turning || !orange) Spacer(Modifier.width(4.dp))
        Text(ui.text, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1, fontWeight = if (orange) FontWeight.SemiBold else null)
    }
}

/** The sign for what loads now, as [MapCreditTop] draws it; null = the route's or the trip's own label. */
@Composable
internal fun mapBackgroundLabel(vm: AppViewModel): (@Composable () -> Unit)? {
    val data = vm.mapData
    val route = vm.offlineReady?.state
    val trip = vm.multiDay.tripMaps != null
    val sign by rememberDerived(vm.cells.states, vm.cells.installed) { s, i ->
        val here = i.mapTo(HashSet()) { it.id }
        MapBackground.sign(data.background.areas, { s[it] ?: CellState.None }, { it in here })
    }
    LaunchedEffect(sign) { data.background.seen(sign, android.os.SystemClock.uptimeMillis()) }
    val label = MapBackground.label(route, sign, trip, data.topBoxShown) ?: return null
    return { MapBackgroundLabel(label, { data.background.open = true }) }
}

/** The sign tapped: the same wait window with where the loading stands; „OK“ closes it, the loading goes on. */
@Composable
internal fun MapBackgroundWindow(vm: AppViewModel, blocked: Boolean) {
    val data = vm.mapData
    if (!data.background.open) return
    if (blocked) { LaunchedEffect(Unit) { data.background.open = false }; return }
    var ui by remember { mutableStateOf<MapLoadUi?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            ui = data.backgroundWindowUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis())
            if (ui == null) { data.background.open = false; break }
            kotlinx.coroutines.delay(1000)
        }
    }
    val shown = ui ?: return
    WaitWindowDialog(shown.window, backgroundButtons(shown, onOk = { data.background.open = false }, onRetry = data::retryBackground,
        onLoadOnMobile = data::backgroundOnMobile), onSetting = { data.background.open = false; vm.settingsSlice.openSettings(SettingsPage.OFFLINE_MAPS) })
}

/** OK; waiting for Wi-Fi also „Jetzt über Mobilfunk laden“, failed „Erneut versuchen“. */
@Composable
internal fun backgroundButtons(ui: MapLoadUi, onOk: () -> Unit, onRetry: () -> Unit, onLoadOnMobile: () -> Unit): List<WaitButton> = listOfNotNull(
    WaitButton(str(Res.string.common_ok), onOk),
    if (ui.kind == MapLoadUi.Kind.WIFI) WaitButton(MapLoadUi.LOAD_ON_MOBILE, onLoadOnMobile) else null,
    if (ui.kind == MapLoadUi.Kind.FAILED && ui.retryable) WaitButton(str(Res.string.common_try_again), onRetry) else null)
