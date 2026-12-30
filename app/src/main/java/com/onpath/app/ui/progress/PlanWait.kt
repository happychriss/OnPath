package com.onpath.app.ui.progress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapLoadWait
import com.onpath.app.ui.SettingsPage
import com.onpath.app.ui.mapLoadButtons
import com.onpath.strings.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * What the one owner of the Plan map's wait sign ([OneWait]) decided, for the other places that show waiting: the pill
 * ([WaitPillHost]) takes its words from here, the offline chip top right is silent while [chipSilent]. Compose state, main thread.
 */
object PlanWait {
    var shown by mutableStateOf(OneWait.Shown.NONE); private set
    /** A wait of the plan / day is on: the pill asks [shown], never its own timer. */
    var active by mutableStateOf(false); private set
    /** The chip „Offline: lädt …“ and the trip's / background sign say nothing while the user waits (rule 1). */
    val chipSilent: Boolean get() = shown.chipSilent
    /** [v], or null while the chip is silent. */
    fun <T> quiet(v: T?): T? = if (chipSilent) null else v
    internal fun set(s: OneWait.Shown, on: Boolean) { shown = s; active = on }
}

/**
 * The ONE wait sign while the user waits for a plan or a day (item route-not-ready, rule 3; owner's variant A): the map
 * wait, the measure of a held spot and the route's run feed [OneWait], which alone decides nothing / pill / box; the box is drawn here, once. Its buttons:
 * the flow and the map „OK“ (the box goes, maps and route go on, the chip takes over; Wi-Fi: once over mobile
 * data; failed: Close · Try again), the route alone „Abbrechen“ (it stops the run). The phone's first map
 * a new map and a place's have „Abbrechen“ too, it stops the load ([com.onpath.app.ui.MapLoadWait.stoppable]). Never over the phone setup, Settings or the open search (Chriss 2026-12-28): the load goes on, the box comes after it.
 */
@Composable
fun PlanWaitHost(vm: AppViewModel, labels: List<String>?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val owner = remember { OneWait() }
    val route = remember { RouteWait(com.onpath.app.data.progressMemoryOf(ctx)) }
    // the map wait, about every second (MapWait measures per second); once only the map draws, its end is seen soon
    val loadUi by produceState<MapLoadUi?>(null, vm.mapData.cellJob, vm.tourSession.mode) {
        vm.cells.states.collectLatest { states ->
            while (true) { value = vm.mapData.mapLoadUi(states, android.os.SystemClock.uptimeMillis()); delay(if (value?.drawing == true) 200 else 1000) }
        }
    }
    val why = RouteWhy.text()
    val map by rememberUpdatedState(MapLoadWait.shown(loadUi, false)?.copy(why = why))
    val routing by rememberUpdatedState(vm.planRun.routing)
    val progress by rememberUpdatedState(vm.planRun.routeProgress)
    val share by rememberUpdatedState(vm.planRun.routeShare)
    val legs by rememberUpdatedState(labels)
    val measuring by rememberUpdatedState(vm.placeAdd.holdWaitsForMap || vm.placeAdd.holdMeasuring != null)
    val gen by rememberUpdatedState(vm.planRun.routeRun.gen)
    // the box before the start says itself what loads: no wait window over it, and none after it for the same maps – as after „OK“
    val starts by rememberUpdatedState(vm.tourSession.startBox != null)
    val question by rememberUpdatedState(starts || vm.planRun.slowPlanAsk != null || vm.planRun.longRouteAsk != null || vm.mapData.loadAsk != null)
    val blocked by rememberUpdatedState(vm.setup.setupOpen || vm.settingsSlice.showSettings || vm.searchFlow.searchOpen)
    val day by rememberUpdatedState(vm.multiDay.followedDay()?.second)
    var shown by remember { mutableStateOf(OneWait.Shown.NONE) }
    val on = routing || map != null || measuring
    LaunchedEffect(on) {
        while (true) {
            val now = android.os.SystemClock.uptimeMillis()
            val r = route.update(routing, progress, share, legs, now, gen)
            shown = owner.next(OneWait.In(map, r, measuring, question, day, blocked), now)
            PlanWait.set(shown, owner.busy)
            if (starts && map != null) { owner.toBackground(); vm.mapData.cancelLoadModal() }
            if (!on && !owner.busy) break
            delay(TICK_MS)
        }
    }
    // the host goes (Plan → Navigate, the box still up): its box goes with it – the sign's window is no longer blocked (owner)
    DisposableEffect(Unit) { onDispose { PlanWait.set(OneWait.Shown.NONE, false); MapWaitTitle.now = null; vm.mapData.loadWindowShown = false } }
    // the pill's title for a map (the overview pill steps aside meanwhile, PlanTop); the box's map part keeps the other map notices away
    SideEffect { MapWaitTitle.now = shown.pill?.takeIf { shown.content != OneWait.Content.ROUTE } }
    val mapBox = shown.sign == OneWait.Sign.BOX && shown.content != OneWait.Content.ROUTE
    LaunchedEffect(mapBox) { vm.mapData.loadWindowShown = mapBox }
    val window = shown.window?.takeIf { shown.sign == OneWait.Sign.BOX } ?: return
    // a tap answers at once (the owner's next look would come up to TICK_MS later)
    val toBackground = { owner.toBackground(); shown = OneWait.Shown.NONE; vm.mapData.cancelLoadModal() }
    val stop = { owner.stop(); shown = OneWait.Shown.NONE }
    val onSetting = { vm.settingsSlice.openSettings(SettingsPage.OFFLINE_MAPS) }
    val buttons = when (shown.content) {
        OneWait.Content.ROUTE -> listOf(WaitButton(str(Res.string.common_cancel), main = false) { stop(); vm.planRun.cancelRouting() })
        else -> {
            val m = shown.map
            val cb = MapLoadCallbacks(onCancel = toBackground, onRetry = vm.mapData::cellCardRetry, onClose = { stop(); vm.mapData.hideLoadModal() },
                onLoadOnMobile = vm.mapData::loadModalOnMobile, onStop = { stop(); vm.mapData.stopMap(first = m?.firstMap == true) })
            if (m != null && (shown.content == OneWait.Content.MAP || m.kind == MapLoadUi.Kind.WIFI)) mapLoadButtons(m, cb) else flowButtons(m, cb)
        }
    }
    WaitWindowDialog(window, buttons, onSetting)
}

/** Maps with a route: „OK“; a new map (Chriss 2026-12-27) also „Abbrechen“ – only the map stops, the route has its own window then. */
@Composable
internal fun flowButtons(m: MapLoadUi?, cb: MapLoadCallbacks): List<WaitButton> = listOfNotNull(WaitButton(str(Res.string.maps_to_background), onClick = cb.onCancel),
    if (m?.stoppable == true) WaitButton(str(Res.string.common_cancel), main = false, onClick = cb.onStop) else null)

/** How often the owner looks (the route's bar creeps smoothly between the router's reports). */
private const val TICK_MS = 500L
