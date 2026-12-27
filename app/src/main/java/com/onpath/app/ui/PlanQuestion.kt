package com.onpath.app.ui

import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.tour.EndSheetGuard
import com.onpath.app.recording.RecState
import com.onpath.app.ui.common.FloatAway
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.ui.common.FloatCard
import com.onpath.app.ui.common.FloatCardContent
import com.onpath.app.ui.common.FloatCardUi
import com.onpath.app.ui.common.FloatFrame
import com.onpath.app.ui.common.FloatTone

/** Something lies over Plan's map, or the box before the start stands: a question of Plan waits (the floating cards are drawn over every page). */
internal fun planCovered(vm: AppViewModel): Boolean = vm.tourSession.mode != AppMode.PLAN || vm.searchFlow.searchOpen || vm.tourSession.startBox != null || vm.routes.open || vm.settingsSlice.showSettings ||
    vm.setup.setupOpen || vm.planRoute.timeDetails != null || vm.planEdit.routeDetailsOpen || vm.recent.bin != null

// Plan's own questions (the route is long, map over mobile data, map for here, maps for the route, new version) on the
// floating card in the plan card's place (Chriss 2026-12-27, ui-style.md rule 20); the notes with one button stay at the top (MessageCard).

/**
 * The question Plan asks now, with its number; null = none. One at a time, in this order; the others wait in their state. [mapBox]: the map
 * notice as a message; [covered]: another window is up – what can wait comes after it.
 */
@Composable
internal fun planAsks(vm: AppViewModel, rec: RecState?, mapBox: Message?, covered: Boolean): IndexedValue<Message>? {
    if (planCovered(vm)) return null
    val here = vm.mapData.hereAsk.takeIf { !covered }
    val upd = (vm.updates.update as? AppViewModel.UpdateState.Available)?.release
    return listOf(
        // stay until answered: the plan run reached its time limit (owner)
        vm.planRun.slowPlanAsk?.let { slowPlanMessage(onAnswer = vm.planRun::answerSlowPlan) },
        mapBox?.takeIf { it.kind == MessageKind.FRAGE },
        // „Auf Karten warten“ was tapped before the start: they are all here
        if (vm.tourSession.mapsComplete && !covered) mapsCompleteMessage({ vm.tourSession.mapsCompleteAnswered(true) }, { vm.tourSession.mapsCompleteAnswered(false) }) else null,
        // opening the app asks for the map of here, it never loads by itself, e.g. in a car (owner)
        here?.let { hereAskMessage(it.amount, onLoad = { vm.mapData.answerHereAsk(true) }, onNotNow = { vm.mapData.answerHereAsk(false) }, mustBuild = it.mustBuild) },
        PlanTop.routeAsk(vm.mapData.routeAsk, vm.tourSession.startBox != null, com.onpath.app.ui.progress.PlanWait.chipSilent, vm.mapData.background.open)?.let { routeAskMessage(it.bytes, { vm.mapData.answerRouteAsk(true) }, { vm.mapData.answerRouteAsk(false) }) },
        upd?.takeIf { !covered && rec == null && it.version != vm.updates.updateDismissed }?.let { r ->
            updateMessage(r.version, onInstall = LocalContext.current.let { c -> { vm.updates.install(from = c) } }, onLater = { vm.updates.updateDismissed = r.version }, size = r.apkSize)
        },
    ).withIndex().firstNotNullOfOrNull { (i, m) -> m?.let { IndexedValue(i, it) } }
}

/** What the question [m] says on the floating card. */
private fun ui(m: Message) = FloatCardUi(m.title, texts = listOfNotNull(m.detail))

/** Its answers: the last is the main one, in the box's colour. */
private fun buttons(m: Message): List<FloatButton> = m.buttons.mapIndexed { i, b ->
    FloatButton(b.label, when {
        i < m.buttons.lastIndex -> FloatTone.WAY_OUT
        m.tone == ButtonTone.EDIT -> FloatTone.PLAN
        m.tone == ButtonTone.WARN -> FloatTone.WARN
        else -> FloatTone.GO
    }, icon = b.icon, busy = b.busy, onClick = b.onClick)
}

/**
 * The question [m] in the plan card's place, which is only covered. It comes by itself: a tap already on its way to the map
 * answers nothing. Back and a tap beside it are its first answer, the way out – with [mustAnswer] only its buttons answer.
 */
@Composable
internal fun PlanQuestion(m: Message, mustAnswer: Boolean = false) {
    val since = remember { SystemClock.uptimeMillis() }
    FloatFrame({ if (EndSheetGuard.accepts(since, SystemClock.uptimeMillis())) m.buttons.first().onClick() },
        if (mustAnswer) FloatAway.NEVER else FloatAway()) { FloatCardContent(ui(m), buttons(m), guarded = true) }
}

/** The question as it stands there (the screenshot tests). */
@Composable
internal fun PlanQuestionCard(m: Message, modifier: Modifier = Modifier, scroll: ScrollState = rememberScrollState()) =
    FloatCard(ui(m), buttons(m), modifier.heightIn(max = 800.dp), scroll = scroll) // a gallery has no height of its own
