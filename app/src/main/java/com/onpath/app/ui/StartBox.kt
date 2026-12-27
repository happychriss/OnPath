package com.onpath.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.onpath.app.data.Format
import com.onpath.app.domain.OfflineReady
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
 * it, or both. The yellow ⚠ button goes anyway – with maps missing it says so: „Mit Kartenlücken los“ (Chriss 2026-12-26). The
 * way out stays in Plan, the loading goes on by itself; it is named after what comes (Chriss 2026-12-27): maps loading „Auf Karten
 * warten“ ([onWait]: Plan says when they are all here, [mapsCompleteMessage]), nothing loading „Zurück zum Plan“, no map missing „Abbrechen“. [known]: what [OfflineReady] says of the route, null = it cannot tell. Everything
 * came while it was open: the box goes and the tour starts, without a second tap, also behind the lock screen ([com.onpath.app.ui.tour.TourSession]).
 */
fun startCard(box: StartBox, onGo: () -> Unit, onCancel: () -> Unit, load: StartBoxLoad? = null, ready: Boolean = true,
              known: OfflineReady.Result? = null, onWait: () -> Unit = onCancel): StartCard {
    val go = Txt.s(Res.string.plan_bar_go)
    val cancel = FloatButton(Txt.s(Res.string.common_cancel), FloatTone.WAY_OUT, onClick = onCancel)
    // the route changed while the start waits: what is recorded stays in sight, the start is the user's (its button waits for the new route)
    if (!box.straight && !box.mapsMissing) return StartCard(FloatCardUi(Txt.s(Res.string.nav_notif_wait_title)),
        listOf(cancel, FloatButton(go, FloatTone.GO, busy = !ready, onClick = onGo)))
    val now = load.takeIf { box.mapsMissing }
    // they load: how far, why, and that the start waits for nothing; else: for how much of the route the map is missing, and why nothing loads
    val loads = now?.loading == true && !now.offline
    // asked for a moment ago: the load has no progress yet, but the route's state knows of it
    val comes = loads || now == null && known?.state == OfflineReady.State.LOADING
    val wayOut = when {
        !box.mapsMissing -> cancel
        comes -> FloatButton(Txt.s(Res.string.plan_wait_maps), FloatTone.WAY_OUT, onClick = onWait)
        else -> FloatButton(Txt.s(Res.string.plan_back_to_plan), FloatTone.WAY_OUT, onClick = onCancel)
    }
    val gap = known?.missingMapM?.takeIf { box.mapsMissing && !loads && it >= OfflineReady.SHOWN_M }
    val title = gap?.let { Txt.s(Res.string.plan_maps_missing_km, Format.distance(it)) } ?: Txt.s(Res.string.plan_maps_box_title)
    val texts = if (!box.mapsMissing) emptyList() else if (loads) listOf(Txt.s(Res.string.plan_maps_loading)).filter { box.straight }
        else listOfNotNull(if (!box.straight) null else gap?.let { "$title." } ?: Txt.s(Res.string.plan_maps_not_all), stopped(now?.offline == true, known, gap != null))
    return StartCard(FloatCardUi(
        title = if (box.straight) Txt.s(Res.string.plan_straight_title) else title,
        time = now?.barLabel, timeBelow = true, status = now?.line, network = now?.network,
        bar = now?.takeIf { !it.offline }?.let { FloatBar(it.percent, it.paused) },
        texts = if (box.straight) listOf(Txt.s(Res.string.plan_straight_text)) + texts else texts,
        question = if (loads) Txt.s(Res.string.maps_ask_why_many) else null, answer = if (loads) Txt.s(Res.string.plan_maps_loading_why) else null,
        hint = if (loads) Txt.s(Res.string.plan_start_goes_on) else null,
    ), listOf(wayOut, FloatButton(if (box.mapsMissing) Txt.s(Res.string.plan_go_with_gaps) else go, FloatTone.WARN, Icons.Filled.Warning, onClick = onGo)))
}

/** Nothing loads: why, and what is there on the stretch without a map ([gap]: the route itself has such a stretch, not only its margin). */
private fun stopped(offline: Boolean, known: OfflineReady.Result?, gap: Boolean): String? = listOfNotNull(
    if (offline) Txt.s(Res.string.plan_start_no_network) else when (known?.why) {
        OfflineReady.Why.OFFLINE -> Txt.s(Res.string.plan_start_no_network)
        OfflineReady.Why.WIFI -> Txt.s(Res.string.plan_offline_why_wifi)
        OfflineReady.Why.SERVER -> Txt.s(Res.string.plan_offline_why_server)
        OfflineReady.Why.FAILED -> Txt.s(Res.string.plan_offline_why_failed)
        OfflineReady.Why.ASK, null -> null
    },
    if (gap) Txt.s(Res.string.plan_start_sees_route) else null).joinToString(" ").ifEmpty { null }

/** From 300 MB of missing maps (owner): asked once per route – planned: in the plan card's place like every question there ([routeAskMessage]), at the start: in the start's card. */
private fun askText(bytes: Long) = Txt.s(Res.string.plan_maps_ask_text, "${LoadAmount.up(bytes)} MB")

fun routeAskCard(bytes: Long, onLoad: () -> Unit, onLater: () -> Unit) = StartCard(FloatCardUi(Txt.s(Res.string.plan_maps_ask_title), texts = listOf(askText(bytes))),
    listOf(FloatButton(Txt.s(Res.string.setup_later), FloatTone.WAY_OUT, onClick = onLater), FloatButton(Txt.s(Res.string.maps_btn_load), FloatTone.PLAN, onClick = onLoad)))

fun routeAskMessage(bytes: Long, onLoad: () -> Unit, onLater: () -> Unit): Message =
    Message(MessageKind.FRAGE, Txt.s(Res.string.plan_maps_ask_title), askText(bytes),
        listOf(MessageButton(Txt.s(Res.string.setup_later), onLater), MessageButton(Txt.s(Res.string.maps_btn_load), onLoad)), tone = ButtonTone.EDIT)

/** The maps the user waited for („Auf Karten warten“) are all here: the start is the user's (Chriss 2026-12-27). */
fun mapsCompleteMessage(onGo: () -> Unit, onLater: () -> Unit): Message = Message(MessageKind.FRAGE, Txt.s(Res.string.plan_maps_complete), null,
    listOf(MessageButton(Txt.s(Res.string.setup_later), onLater), MessageButton(Txt.s(Res.string.plan_bar_go), onGo)))

internal fun boxLoad(vm: AppViewModel): StartBoxLoad? =
    StartBoxLoad.of(vm.mapData.background.windowUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis()))

/** The last answer about exactly the line the start is for (looked up again with every look of the waiting start). */
private fun boxKnown(vm: AppViewModel): OfflineReady.Result? = (vm.routesFlow.shown?.points ?: vm.route?.points)?.let { vm.mapData.knownOffline(it, vm.planRoute.activity) }

/**
 * The box in the place of the card „Los geht’s“ was tapped on, above whatever page it was. Its buttons lie where that finger
 * still is: they take no tap before the card stands still for half a second ([FloatCardContent] guarded).
 */
@Composable
fun StartBoxHost(vm: AppViewModel) {
    val about = vm.tourSession.startAbout
    LaunchedEffect(about) { vm.tourSession.aboutChanged() }
    val box = vm.tourSession.startBox ?: return
    BackHandler(enabled = !vm.tourSession.waiting) { vm.tourSession.startCancelled() } // a track is dropped only by the way out itself
    // the progress of the map wait, every second while the maps are missing (the sign on the map hides meanwhile)
    val load by produceState(if (box.mapsMissing) boxLoad(vm) to boxKnown(vm) else null, box.mapsMissing) {
        while (box.mapsMissing) {
            value = boxLoad(vm) to boxKnown(vm); delay(1_000)
        }
        value = null
    }
    // a large track's question comes first, in the same place ([MapDataFlow.routeAsk]); a route's was asked when it was planned
    val ask = vm.mapData.routeAsk
    val card = if (ask != null) routeAskCard(ask.bytes, { vm.mapData.answerRouteAsk(true) }, { vm.mapData.answerRouteAsk(false) })
        else startCard(box, vm.tourSession::startConfirmed, vm.tourSession::startCancelled, load?.first, vm.tourSession.startBoxGoes, load?.second, vm.tourSession::waitForMaps)
    key(ask != null) { FloatOver(blocks = false) { FloatCardContent(card.ui, card.buttons, guarded = true) } }
}
