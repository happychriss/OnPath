package com.onpath.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.onpath.app.ui.common.FloatBar
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.ui.common.FloatCardContent
import com.onpath.app.ui.common.FloatCardUi
import com.onpath.app.ui.common.FloatOver
import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.tour.StartBox
import com.onpath.app.ui.tour.StartBoxLoad
import com.onpath.strings.*
import kotlinx.coroutines.delay

/** A question before the start: the floating card's words and its buttons, the way out first. */
class StartCard(val ui: FloatCardUi, val buttons: List<FloatButton>)

/**
 * The ONE box before a tour starts (owner): maps of the route or its margin missing, straight parts in
 * it, or both. „Los geht’s“ yellow with ⚠ goes anyway, „Abbrechen“ stays in Plan; the loading goes on by itself. Everything
 * came while it was open: the box goes and the tour starts, without a second tap, also behind the lock screen ([com.onpath.app.ui.tour.TourSession]).
 */
fun startCard(box: StartBox, onGo: () -> Unit, onCancel: () -> Unit, load: StartBoxLoad? = null, ready: Boolean = true): StartCard {
    val go = Txt.s(Res.string.plan_bar_go)
    val cancel = FloatButton(Txt.s(Res.string.common_cancel), FloatTone.WAY_OUT, onClick = onCancel)
    // the route changed while the start waits: what is recorded stays in sight, the start is the user's (its button waits for the new route)
    if (!box.straight && !box.mapsMissing) return StartCard(FloatCardUi(Txt.s(Res.string.nav_notif_wait_title)),
        listOf(cancel, FloatButton(go, FloatTone.GO, busy = !ready, onClick = onGo)))
    val now = load.takeIf { box.mapsMissing }
    // they load: how far, why, and that the start waits for nothing; stopped, failed or nothing known: only that some are missing
    val loads = now?.loading == true && now.offlineTitle == null
    val missing = if (!box.mapsMissing) null else now?.offlineTitle ?: Txt.s(if (loads) Res.string.plan_maps_loading else Res.string.plan_maps_not_all)
    return StartCard(FloatCardUi(
        title = if (box.straight) Txt.s(Res.string.plan_straight_title) else if (loads) Txt.s(Res.string.plan_maps_box_title) else missing ?: "",
        time = now?.barLabel, bar = now?.let { if (it.running) FloatBar(0, pieces = 1, running = 0) else FloatBar(it.percent, it.paused) }, status = now?.line, network = now?.network,
        texts = if (box.straight) listOfNotNull(Txt.s(Res.string.plan_straight_text), missing) else emptyList(),
        question = if (loads) Txt.s(Res.string.maps_ask_why_many) else null, answer = if (loads) Txt.s(Res.string.plan_maps_loading_why) else null,
        hint = if (loads) Txt.s(Res.string.plan_start_goes_on) else null,
    ), listOf(cancel, FloatButton(go, FloatTone.WARN, Icons.Filled.Warning, onClick = onGo)))
}

/** From 300 MB of missing maps (owner): asked once per route – planned: at the top like every question there ([routeAskMessage]), at the start: in the start's card. */
private fun askText(bytes: Long) = Txt.s(Res.string.plan_maps_ask_text, "${(bytes + 524_288) / 1_048_576} MB")

fun routeAskCard(bytes: Long, onLoad: () -> Unit, onLater: () -> Unit) = StartCard(FloatCardUi(Txt.s(Res.string.plan_maps_ask_title), texts = listOf(askText(bytes))),
    listOf(FloatButton(Txt.s(Res.string.setup_later), FloatTone.WAY_OUT, onClick = onLater), FloatButton(Txt.s(Res.string.maps_btn_load), FloatTone.PLAN, onClick = onLoad)))

fun routeAskMessage(bytes: Long, onLoad: () -> Unit, onLater: () -> Unit): Message =
    Message(MessageKind.FRAGE, Txt.s(Res.string.plan_maps_ask_title), askText(bytes),
        listOf(MessageButton(Txt.s(Res.string.setup_later), onLater), MessageButton(Txt.s(Res.string.maps_btn_load), onLoad)), tone = ButtonTone.EDIT)

internal fun boxLoad(vm: AppViewModel): StartBoxLoad? =
    StartBoxLoad.of(vm.mapData.background.windowUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis()))

/**
 * The box in the place of the card „Los geht’s“ was tapped on, above whatever page it was. Its buttons lie where that finger
 * still is: they take no tap before the card stands still for half a second ([FloatCardContent] guarded).
 */
@Composable
fun StartBoxHost(vm: AppViewModel) {
    val about = vm.tourSession.startAbout
    LaunchedEffect(about) { vm.tourSession.aboutChanged() }
    val box = vm.tourSession.startBox ?: return
    BackHandler(enabled = !vm.tourSession.waiting) { vm.tourSession.startCancelled() } // a track is dropped only by „Abbrechen“ itself
    // the progress of the map wait, every second while the maps are missing (the sign on the map hides meanwhile)
    val load by produceState(if (box.mapsMissing) boxLoad(vm) else null, box.mapsMissing) {
        while (box.mapsMissing) {
            value = boxLoad(vm); delay(1_000)
        }
        value = null
    }
    // a large track's question comes first, in the same place ([MapDataFlow.routeAsk]); a route's was asked when it was planned
    val ask = vm.mapData.routeAsk
    val card = if (ask != null) routeAskCard(ask.bytes, { vm.mapData.answerRouteAsk(true) }, { vm.mapData.answerRouteAsk(false) })
        else startCard(box, vm.tourSession::startConfirmed, vm.tourSession::startCancelled, load, vm.tourSession.startBoxGoes)
    key(ask != null) { FloatOver(blocks = false) { FloatCardContent(card.ui, card.buttons, guarded = true) } }
}
