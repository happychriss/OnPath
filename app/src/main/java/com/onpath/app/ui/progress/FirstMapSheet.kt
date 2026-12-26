package com.onpath.app.ui.progress

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import com.onpath.app.ui.BottomSheetWindow
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.fadeAtEdges
import com.onpath.app.ui.warmShadow
import com.onpath.strings.*

/**
 * The first start's map sheet (owner 2026-12-25): it slides up from the bottom over the plan's card, the map above stays
 * free. Back and a tap beside it do nothing – „Weitermachen“ and „Abbrechen“ are the ways out.
 */
@Composable
fun FirstMapSheet(ui: WaitWindowUi, buttons: List<WaitButton>, onSetting: () -> Unit = {}) {
    // the one thing that moves while it is up (WaitMotion), like the wait window
    DisposableEffect(Unit) { WaitMotion.opened(); onDispose { WaitMotion.closed() } }
    val up = remember { MutableTransitionState(false).apply { targetState = true } }
    BottomSheetWindow(onDismiss = {}) {
        // only a light veil: the map stays to be seen, its buttons do not answer now
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        DisposableEffect(window) { window?.setDimAmount(DIM); onDispose { } }
        AnimatedVisibility(up, enter = slideInVertically(tween(SLIDE_MS, easing = LinearOutSlowInEasing)) { it }) {
            // the paper goes on under the navigation bar: no strip of the map below the sheet
            FirstMapSheetView(ui, buttons, Modifier.drawWithContent {
                // over the sheet's own shadow, from inside its empty lower edge
                drawContent(); drawRect(OnPathColors.Paper, Offset(0f, size.height - 8.dp.toPx()), Size(size.width, UNDER_BAR_DP.dp.toPx()))
            }, onSetting = onSetting)
        }
    }
}

private const val SLIDE_MS = 400
private const val DIM = 0.2f
private const val UNDER_BAR_DP = 96

/** The sheet's content (also drawn by the screenshot tests, which cannot show a Dialog window). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirstMapSheetView(ui: WaitWindowUi, buttons: List<WaitButton>, modifier: Modifier = Modifier, onSetting: () -> Unit = {},
    unfolded: Boolean = false, scroll: ScrollState = rememberScrollState()) {
    var open by rememberSaveable { mutableStateOf(unfolded) }
    val shape = RoundedCornerShape(topStart = OnPathShapes.SHEET_DP.dp, topEnd = OnPathShapes.SHEET_DP.dp)
    val type = MaterialTheme.typography
    Surface(shape = shape, color = OnPathColors.Paper, modifier = modifier.fillMaxWidth().warmShadow(OnPathShadow.HIGH, shape)) {
        // what it says scrolls when it is taller than the screen (largest font, folded out); the buttons are never cut
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp)) {
            Column(Modifier.weight(1f, fill = false).fadeAtEdges(scroll, OnPathColors.Paper, above = false).verticalScroll(scroll)) {
                Text(ui.title, style = type.titleLarge, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink, modifier = Modifier.semantics { heading() })
                ui.note?.let { Text(it, style = type.bodyLarge, color = OnPathColors.Ink, modifier = Modifier.padding(top = 4.dp)) }
                if (ui.bar) LinearProgressIndicator(progress = { ui.percent / 100f },
                    color = if (ui.paused) OnPathColors.InkMuted else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 20.dp).fillMaxWidth().clip(CircleShape).semantics {
                        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(ui.percent / 100f, 0f..1f)
                    })
                if (ui.count != null || ui.barLabel != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(ui.count ?: "", style = type.bodyMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink, modifier = Modifier.weight(1f))
                    ui.barLabel?.let { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp)) }
                }
                listOfNotNull(ui.hint, ui.line).forEach { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.padding(top = 8.dp)) }
                ui.mobileLine?.let { l ->
                    FlowRow(Modifier.padding(top = 4.dp)) {
                        Text(l, style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.align(Alignment.CenterVertically))
                        TextButton(onClick = onSetting, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.maps_change_setting), color = OnPathColors.ActionEdit) }
                    }
                }
                ui.question?.let { q ->
                    Row(Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }
                        .semantics { if (open) collapse { open = false; true } else expand { open = true; true } },
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(q, style = type.bodyLarge, color = OnPathColors.Green, modifier = Modifier.weight(1f, fill = false))
                        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = OnPathColors.Green, modifier = Modifier.padding(start = 6.dp).size(24.dp))
                    }
                    if (open) ui.answer?.let { Text(it, style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.padding(bottom = 4.dp)) }
                }
            }
            ui.goesOn?.let { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }
            SheetButtons(buttons, Modifier.padding(top = 12.dp))
        }
    }
}

/** The first of [buttons] is the main one. Side by side when every label fits on one line, else under each other. */
@Composable
private fun SheetButtons(buttons: List<WaitButton>, modifier: Modifier) {
    Layout(content = {
        buttons.forEachIndexed { i, b ->
            val label = @Composable { Text(b.label, textAlign = TextAlign.Center) }
            if (i == 0) Button(onClick = b.onClick, modifier = Modifier.heightIn(min = 56.dp)) { label() }
            else TextButton(onClick = b.onClick, modifier = Modifier.heightIn(min = 56.dp)) { label() }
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
