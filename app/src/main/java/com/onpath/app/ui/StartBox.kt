package com.onpath.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.onpath.app.ui.tour.StartBox
import com.onpath.app.ui.tour.StartBoxLoad
import androidx.compose.runtime.getValue
import com.onpath.strings.*
import kotlinx.coroutines.delay

/**
 * The ONE box before a tour starts (owner): maps of the route or its margin missing, straight parts in
 * it, or both. „Los geht’s“ yellow with ⚠ goes anyway, „Abbrechen“ stays in Plan; the loading goes on by itself. Everything
 * came while it was open: the box goes and the tour starts, without a second tap, also behind the lock screen ([com.onpath.app.ui.tour.TourSession]).
 */
fun startMessage(box: StartBox, onGo: () -> Unit, onCancel: () -> Unit, load: StartBoxLoad? = null, ready: Boolean = true): Message {
    val go = Txt.s(Res.string.plan_bar_go)
    // the route changed while the start waits: what is recorded stays in sight, the start is the user's (its button waits for the new route)
    if (!box.straight && !box.mapsMissing) return Message(MessageKind.FRAGE, Txt.s(Res.string.nav_notif_wait_title), null,
        listOf(MessageButton(Txt.s(Res.string.common_cancel), onCancel), MessageButton(go, onGo).apply { busy = !ready }), tone = ButtonTone.GO)
    val missing = box.mapsMissing
    // the maps load (variant 1A): the bar and line of the map wait behind the orange sign; without a network its own sentence
    // they load: what and why (owner); stopped, failed or nothing known: only that some are missing
    val loads = missing && load?.loading == true && load.offlineTitle == null
    val maps = if (missing) load?.offlineTitle ?: Txt.s(if (loads) Res.string.plan_maps_loading else Res.string.plan_maps_not_all) else null
    val why = if (loads) Txt.s(Res.string.plan_maps_loading_why) else null
    val progress = load?.takeIf { missing }?.let { MessageProgress(it.percent, it.line, it.paused, it.barLabel) }
    val buttons = listOf(MessageButton(Txt.s(Res.string.common_cancel), onCancel), MessageButton(go, onGo).apply { icon = Icons.Filled.Warning })
    return if (!box.straight) Message(MessageKind.FRAGE, maps ?: "", why, buttons = buttons, tone = ButtonTone.WARN, progress = progress)
    else Message(MessageKind.FRAGE, Txt.s(Res.string.plan_straight_title), listOfNotNull(Txt.s(Res.string.plan_straight_text), maps).joinToString("\n"),
        buttons, tone = ButtonTone.WARN, progress = progress)
}

/** From 300 MB of missing maps (owner): asked once per route. */
fun routeAskMessage(bytes: Long, onLoad: () -> Unit, onLater: () -> Unit): Message =
    Message(MessageKind.FRAGE, Txt.s(Res.string.plan_maps_ask_title), Txt.s(Res.string.plan_maps_ask_text, "${(bytes + 524_288) / 1_048_576} MB"),
        listOf(MessageButton(Txt.s(Res.string.setup_later), onLater), MessageButton(Txt.s(Res.string.maps_btn_load), onLoad)), tone = ButtonTone.EDIT)

internal fun boxLoad(vm: AppViewModel): StartBoxLoad? =
    StartBoxLoad.of(vm.mapData.background.windowUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis()))

/** The box where every Plan box stands, above whatever page „Los geht’s“ was tapped on. */
@Composable
fun StartBoxHost(vm: AppViewModel) {
    val about = vm.tourSession.startAbout
    LaunchedEffect(about) { vm.tourSession.aboutChanged() }
    val box = vm.tourSession.startBox ?: return
    BackHandler(enabled = !vm.tourSession.waiting) { vm.tourSession.startCancelled() } // a track is dropped only by „Abbrechen“ itself
    // the progress of the map wait behind the orange sign, every second while the maps are missing (the sign itself hides meanwhile)
    val load by androidx.compose.runtime.produceState(if (box.mapsMissing) boxLoad(vm) else null, box.mapsMissing) {
        while (box.mapsMissing) {
            value = boxLoad(vm); delay(1_000)
        }
        value = null
    }
    Box(Modifier.fillMaxSize()) {
        // a large track's question comes first, in the same place ([MapDataFlow.routeAsk]); a route's was asked when it was planned
        val ask = vm.mapData.routeAsk
        MessageSlot(if (ask != null) routeAskMessage(ask.bytes, { vm.mapData.answerRouteAsk(true) }, { vm.mapData.answerRouteAsk(false) }) else startMessage(box, vm.tourSession::startConfirmed, vm.tourSession::startCancelled, load, vm.tourSession.startBoxGoes),
            MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp()), Modifier.modeEdge(ModeEdge.TOP), onBottomDp = { vm.mapData.backgroundStripBottomDp = it })
    }
}
