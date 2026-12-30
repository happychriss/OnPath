package com.onpath.app.ui.progress

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.common.FloatBar
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.ui.common.FloatCard
import com.onpath.app.ui.common.FloatCardContent
import com.onpath.app.ui.common.FloatCardUi
import com.onpath.app.ui.common.FloatOver
import com.onpath.app.ui.common.FloatTone

/** The wait window as the common floating card says it ([FloatCard]). */
private fun card(window: WaitWindowUi): FloatCardUi {
    val ui = FirstMapWhy.folded(window)
    return FloatCardUi(ui.title,
        // a sign only where something is wrong; the title says the rest
        sign = when (ui.sign) {
            WaitSign.OFFLINE -> Icons.Outlined.CloudOff to OnPathColors.InkMuted
            WaitSign.FAILED -> Icons.Outlined.Warning to OnPathColors.Warn
            else -> null
        },
        time = ui.barLabel,
        bar = if (ui.bar) FloatBar(ui.percent, ui.paused, ui.shownPieces, ui.filledPieces, ui.runningPiece) else null,
        status = ui.status, network = ui.mobileLine, texts = listOfNotNull(ui.note, ui.hint, ui.line),
        question = ui.question, answer = ui.answer, hint = ui.goesOn, busy = ui.busy)
}

private fun List<WaitButton>.float() = map { FloatButton(it.label, if (it.main) FloatTone.GO else FloatTone.WAY_OUT, onClick = it.onClick) }

/** The window as it stands (the screenshot tests). [unfolded]: its question starts open. */
@Composable
fun WaitWindowView(window: WaitWindowUi, buttons: List<WaitButton>, modifier: Modifier = Modifier.padding(OnPathShapes.THUMB_EDGE_DP.dp), onSetting: () -> Unit = {},
    scroll: ScrollState = rememberScrollState(), unfolded: Boolean = false) =
    FloatCard(card(window), buttons.float(), modifier, onSetting.takeIf { window.mobileLine != null }, scroll, unfolded)

/**
 * Every wait window of the app (owner 2026-12-25 for the first map, 2026-12-26 for all): the floating card in the place of the
 * plan's ([com.onpath.app.ui.common.FloatLayer]), the map above stays bright. Back and a tap beside it do nothing – its
 * buttons are the ways out.
 */
@Composable
fun WaitWindowDialog(ui: WaitWindowUi, buttons: List<WaitButton>, onSetting: () -> Unit = {}) {
    // the one thing that moves while it is up (WaitMotion): every other busy sign stands still meanwhile
    DisposableEffect(Unit) { WaitMotion.opened(); onDispose { WaitMotion.closed() } }
    FloatOver(blocks = true) { FloatCardContent(card(ui), buttons.float(), onSetting.takeIf { ui.mobileLine != null }) }
}
