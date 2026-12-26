package com.onpath.app.ui.progress

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.BottomSheetWindow
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.fadeAtEdges
import com.onpath.app.ui.warmShadow
import com.onpath.strings.*

/** At this font scale and above the step rows take their short labels. */
const val WAIT_WINDOW_LARGE_FONT = 1.5f

/**
 * The window's content, a sheet for the screen's lower edge (also drawn by the screenshot tests, which cannot show a
 * Dialog window). [unfolded]: its question starts open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaitWindowView(window: WaitWindowUi, buttons: List<WaitButton>, modifier: Modifier = Modifier, onSetting: () -> Unit = {},
    scroll: ScrollState = rememberScrollState(), unfolded: Boolean = false) {
    val ui = FirstMapWhy.folded(window)
    var open by rememberSaveable { mutableStateOf(unfolded) }
    val large = LocalDensity.current.fontScale >= WAIT_WINDOW_LARGE_FONT
    val shape = RoundedCornerShape(topStart = OnPathShapes.SHEET_DP.dp, topEnd = OnPathShapes.SHEET_DP.dp)
    val type = MaterialTheme.typography
    Surface(shape = shape, color = OnPathColors.Paper, modifier = modifier.fillMaxWidth().warmShadow(OnPathShadow.HIGH, shape)) {
        // what it says scrolls when it is taller than the screen (S10, largest font), a fade while more follows; the buttons are never cut
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
            Column(Modifier.weight(1f, fill = false).fadeAtEdges(scroll, OnPathColors.Paper, above = false).verticalScroll(scroll)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // a sign only where something is wrong; the title says the rest
                    when (ui.sign) {
                        WaitSign.OFFLINE -> Icons.Outlined.CloudOff to OnPathColors.InkMuted
                        WaitSign.FAILED -> Icons.Outlined.Warning to OnPathColors.Warn
                        else -> null
                    }?.let { (icon, tint) -> Icon(icon, null, tint = tint, modifier = Modifier.padding(end = 10.dp).size(24.dp)) }
                    Text(ui.title, style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink, modifier = Modifier.semantics { heading() })
                }
                ui.note?.let { Text(it, style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.padding(top = 2.dp)) }
                // no percent beside the map's bar (VISION: never a made-up percent – the share mixes the server's build
                // estimate and learned step shares); TalkBack hears the range
                if (ui.bar && ui.shownPieces > 0) PieceBar(ui, Modifier.padding(top = 12.dp))
                else if (ui.bar) LinearProgressIndicator(progress = { ui.percent / 100f },
                    color = if (ui.paused) OnPathColors.InkMuted else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(CircleShape).semantics {
                        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(ui.percent / 100f, 0f..1f)
                    })
                // how much it is, and the time left at the bar's right end – no sentence carries it (owner, Fassung C)
                if (ui.count != null || ui.barLabel != null) Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(ui.count ?: "", style = type.bodyMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink, modifier = Modifier.weight(1f))
                    ui.barLabel?.let { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp)) }
                }
                // one step alone says what the title says
                if (ui.steps.size > 1) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    WaitSteps.shown(ui.steps).forEach { StepRow(it, large) }
                }
                listOfNotNull(ui.hint, ui.line).forEach { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.padding(top = 6.dp)) }
                // „Lädt über Mobilfunk. Einstellung ändern“ (owner): only on mobile data
                ui.mobileLine?.let { l ->
                    FlowRow {
                        Text(l, style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.align(Alignment.CenterVertically))
                        TextButton(onClick = onSetting, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.maps_change_setting), color = OnPathColors.ActionEdit) }
                    }
                }
                ui.question?.let { q ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }
                        .semantics { if (open) collapse { open = false; true } else expand { open = true; true } },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(q, style = type.bodyMedium, color = OnPathColors.Green, modifier = Modifier.weight(1f, fill = false))
                        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = OnPathColors.Green, modifier = Modifier.padding(start = 6.dp).size(24.dp))
                    }
                    if (open) ui.answer?.let { Text(it, style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.padding(bottom = 4.dp)) }
                }
            }
            ui.goesOn?.let { Text(it, style = type.bodySmall, color = OnPathColors.InkMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) }
            SheetButtons(buttons, Modifier.padding(top = if (ui.goesOn != null || ui.question != null || ui.mobileLine != null) 4.dp else 12.dp))
        }
    }
}

/** The main one ([WaitButton.main]) stands at the right, filled. Side by side when every label fits on one line, else under each other. */
@Composable
private fun SheetButtons(all: List<WaitButton>, modifier: Modifier) {
    val buttons = all.sortedByDescending { it.main }
    // only a way out („Abbrechen“ of a route): no filled button asks for it
    val filled = buttons.any { it.main }
    Layout(content = {
        buttons.forEachIndexed { i, b ->
            val label = @Composable { Text(b.label, textAlign = TextAlign.Center) }
            if (i == 0 && filled) Button(onClick = b.onClick, modifier = Modifier.heightIn(min = 48.dp)) { label() }
            else TextButton(onClick = b.onClick, modifier = Modifier.heightIn(min = 48.dp)) { label() }
        }
    }, modifier = modifier.fillMaxWidth()) { items, c ->
        val gap = 8.dp.roundToPx()
        val wide = items.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val rest = c.maxWidth - wide.drop(1).sum() - gap * (items.size - 1)
        if (items.isNotEmpty() && rest >= wide[0]) {
            // the main one at the right, where the thumb is; it takes the room that is left
            val placed = items.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(if (i == 0) rest else wide[i])) }
            val h = placed.maxOf { it.height }
            layout(c.maxWidth, h) {
                var x = 0
                (placed.drop(1) + placed[0]).forEach { p -> p.placeRelative(x, (h - p.height) / 2); x += p.width + gap }
            }
        } else {
            val placed = items.map { it.measure(Constraints.fixedWidth(c.maxWidth)) }
            val between = 4.dp.roundToPx()
            layout(c.maxWidth, placed.sumOf { it.height } + between * (placed.size - 1).coerceAtLeast(0)) {
                var y = 0
                placed.forEach { p -> p.placeRelative(0, y); y += p.height + between }
            }
        }
    }
}

/**
 * The route's bar in pieces (owner): one piece per leg routed, 3 dp apart, rounded; the finished ones
 * green; the running one filled by the router's search share, or – when the router reports none – Android's calm
 * indeterminate bar (captain / VISION: never a made-up progress, no creep). No number – TalkBack hears the range.
 */
@Composable
private fun PieceBar(ui: WaitWindowUi, modifier: Modifier) {
    val n = ui.shownPieces
    val filled = ui.filledPieces
    val on = if (ui.paused) OnPathColors.InkMuted else OnPathColors.Green
    Row(modifier.fillMaxWidth().height(8.dp).semantics(mergeDescendants = true) {
        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(if (n > 0) filled / n else 0f, 0f..1f)
    }, horizontalArrangement = Arrangement.spacedBy(if (n > 1) 3.dp else 0.dp)) {
        for (k in 0 until n) {
            val part = (filled - k).coerceIn(0f, 1f)
            Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(OnPathColors.PaperDeep)) {
                // the router says nothing for the running piece: Android's own calm indeterminate bar in it, no creep
                if (k == ui.runningPiece) LinearProgressIndicator(color = on, trackColor = OnPathColors.PaperDeep,
                    modifier = Modifier.fillMaxSize().clip(CircleShape))
                else if (part > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(CircleShape).background(on))
            }
        }
    }
}

@Composable
private fun StepRow(step: WaitStep, large: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        // the sign as tall as the text (grows with the phone's font size)
        val h = with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.fontSize.toDp() } + 2.dp
        Box(Modifier.size(h), contentAlignment = Alignment.Center) {
            when (step.state) {
                WaitStepState.DONE -> Icon(Icons.Filled.Check, null, tint = OnPathColors.Green, modifier = Modifier.size(h))
                WaitStepState.NOW -> Box(Modifier.size(h * 0.6f).background(OnPathColors.Green, CircleShape))
                WaitStepState.LATER -> Box(Modifier.size(h * 0.6f).border(1.5.dp, OnPathColors.InkMuted.copy(alpha = 0.5f), CircleShape))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(if (large) step.short ?: step.label else step.label, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (step.state == WaitStepState.NOW) FontWeight.SemiBold else FontWeight.Normal,
            color = when (step.state) {
                WaitStepState.NOW -> OnPathColors.Ink
                WaitStepState.DONE -> OnPathColors.InkMuted
                WaitStepState.LATER -> OnPathColors.InkMuted.copy(alpha = 0.75f)
            })
    }
}

/**
 * Every wait window of the app (owner 2026-12-25 for the first map, 2026-12-26 for all): it slides up from the bottom over
 * the plan's card, the map above stays free. Back and a tap beside it do nothing – its buttons are the ways out.
 */
@Composable
fun WaitWindowDialog(ui: WaitWindowUi, buttons: List<WaitButton>, onSetting: () -> Unit = {}) {
    // the one thing that moves while it is up (WaitMotion): every other busy sign stands still meanwhile
    DisposableEffect(Unit) { WaitMotion.opened(); onDispose { WaitMotion.closed() } }
    val up = remember { MutableTransitionState(false).apply { targetState = true } }
    BottomSheetWindow(onDismiss = {}) {
        // only a light veil: the map stays to be seen, its buttons do not answer now
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) { window?.setDimAmount(DIM); onDispose { } }
        AnimatedVisibility(up, enter = slideInVertically(tween(SLIDE_MS, easing = LinearOutSlowInEasing)) { it }) {
            // the paper goes on under the navigation bar: no strip of the map below the sheet
            WaitWindowView(ui, buttons, Modifier.drawWithContent {
                // over the sheet's own shadow, from inside its empty lower edge
                drawContent(); drawRect(OnPathColors.Paper, Offset(0f, size.height - 8.dp.toPx()), Size(size.width, UNDER_BAR_DP.dp.toPx()))
            }, onSetting = onSetting)
        }
    }
}

private const val SLIDE_MS = 400
private const val DIM = 0.2f
private const val UNDER_BAR_DP = 96
