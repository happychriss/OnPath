package com.onpath.app.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.onpath.app.debug.Problems
import com.onpath.app.domain.tour.EndSheetGuard
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.fadeAtEdges
import com.onpath.app.ui.progress.WaitMotion
import com.onpath.app.ui.warmShadow
import com.onpath.strings.*

/**
 * The floating card's bar: 0..100, or in [pieces] (a route, one per leg): [filled] of them done, [running] the one that shows
 * Android's calm indeterminate bar because nothing is measured in it.
 */
data class FloatBar(val percent: Int, val paused: Boolean = false, val pieces: Int = 0, val filled: Float = 0f, val running: Int? = null)

/**
 * What a floating card says (docs/design/ui-style.md, owner 2026-12-26) – the planner's is web/app/src/floatcard.ts. From the
 * top: [title] with the one number that matters beside it ([time]), [bar], one status line ([status] · [network] „Ändern“),
 * [texts], a [question] that folds out its [answer], and above the buttons a [hint] that says what the main one does.
 */
data class FloatCardUi(
    val title: String,
    /** A sign before the title, only where something is wrong. */
    val sign: Pair<ImageVector, Color>? = null,
    val time: String? = null,
    /** [time] stands at the right end of the status line instead (a long title). */
    val timeBelow: Boolean = false,
    val bar: FloatBar? = null,
    val status: String? = null,
    val network: String? = null,
    val texts: List<String> = emptyList(),
    val question: String? = null,
    val answer: String? = null,
    val hint: String? = null,
    /** A small ring turns before [status]. */
    val busy: Boolean = false,
)

/** A button by what it does: the way out (grey), on (green), plan (blue), on although something is missing (yellow), delete (red). */
enum class FloatTone { WAY_OUT, GO, PLAN, WARN, DELETE }

class FloatButton(val label: String, val tone: FloatTone, val icon: ImageVector? = null, /** Not ready yet: a small ring, no tap. */ val busy: Boolean = false, val onClick: () -> Unit)

/** The card as it stands (the screenshot tests draw this; on screen [FloatLayer] draws the surface and moves it). */
@Composable
fun FloatCard(ui: FloatCardUi, buttons: List<FloatButton>, modifier: Modifier = Modifier, onChange: (() -> Unit)? = null,
              scroll: ScrollState = rememberScrollState(), unfolded: Boolean = false) =
    Surface(shape = OnPathShapes.Thumb, color = OnPathColors.Paper, modifier = modifier.fillMaxWidth().warmShadow(OnPathShadow.HIGH, OnPathShapes.Thumb)) {
        FloatCardContent(ui, buttons, onChange, scroll, unfolded)
    }

/**
 * The card's inside. What it says scrolls when it is taller than the screen, the hint and the buttons always stand.
 * [field]: what one types into, under the texts. [foot]: buttons of its own instead of [buttons]. [guarded]: the buttons take no tap that began before the card stood still for [EndSheetGuard.GUARD_MS].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatCardContent(ui: FloatCardUi, buttons: List<FloatButton>, onChange: (() -> Unit)? = null, scroll: ScrollState = rememberScrollState(),
                     unfolded: Boolean = false, guarded: Boolean = false, field: (@Composable () -> Unit)? = null, foot: (@Composable () -> Unit)? = null) {
    var open by rememberSaveable { mutableStateOf(unfolded) }
    val type = MaterialTheme.typography
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Column(Modifier.weight(1f, fill = false).fadeAtEdges(scroll, OnPathColors.Paper, above = false).verticalScroll(scroll)) {
            val below = ui.timeBelow && ui.status != null
            // the time goes under the title when both do not fit on one line
            if (ui.title.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ui.sign?.let { (icon, tint) -> Icon(icon, null, tint = tint, modifier = Modifier.padding(end = 10.dp).size(24.dp)) }
                    Text(ui.title, style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink, modifier = Modifier.semantics { heading() })
                }
                if (!below) ui.time?.let { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.align(Alignment.CenterVertically)) }
            }
            ui.bar?.let { Bar(it, Modifier.padding(top = 10.dp)) }
            if (ui.status != null || ui.network != null) FlowRow(Modifier.fillMaxWidth().padding(top = if (onChange == null) 8.dp else 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                    // lower than the line: the card keeps its height
                    if (ui.busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(14.dp), color = OnPathColors.Green, strokeWidth = 2.dp)
                    Text(buildAnnotatedString {
                        ui.status?.let { withStyle(SpanStyle(OnPathColors.Ink, fontWeight = FontWeight.SemiBold)) { append(it) } }
                        ui.network?.let { append(if (ui.status == null) it else " · $it") }
                    }, style = type.bodyMedium, color = OnPathColors.InkMuted)
                }
                if (below) ui.time?.let { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.align(Alignment.CenterVertically)) }
                if (onChange != null) TextButton(onClick = onChange, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(str(Res.string.maps_change_setting), color = OnPathColors.ActionEdit)
                }
            }
            ui.texts.forEach { Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.padding(top = 6.dp)) }
            field?.let { Box(Modifier.padding(top = 8.dp)) { it() } }
            ui.question?.let { q ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }
                    .semantics { if (open) collapse { open = false; true } else expand { open = true; true } },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(q, style = type.bodyMedium, fontWeight = FontWeight.Medium, color = OnPathColors.Green, modifier = Modifier.weight(1f))
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = OnPathColors.Green, modifier = Modifier.padding(start = 6.dp).size(24.dp))
                }
                // the card grows upwards, its buttons stand still
                AnimatedVisibility(open, enter = expandVertically(tween(UNFOLD_MS)) + fadeIn(tween(UNFOLD_MS)), exit = shrinkVertically(tween(UNFOLD_MS)) + fadeOut(tween(UNFOLD_MS))) {
                    Text(ui.answer ?: "", style = type.bodyMedium, color = OnPathColors.Ink, modifier = Modifier.padding(bottom = 10.dp))
                }
            }
        }
        ui.hint?.let {
            HorizontalDivider(color = OnPathColors.Line, modifier = Modifier.padding(top = if (ui.question == null) 10.dp else 0.dp))
            Text(it, style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        foot?.let { Box(Modifier.padding(top = 10.dp)) { it() } }
        if (buttons.isNotEmpty()) Buttons(buttons, guarded, Modifier.padding(top = if (ui.hint == null && ui.question != null) 0.dp else 10.dp))
    }
}

/** Every bar in one height; no number beside it – TalkBack hears the range (VISION: never a made-up percent). */
@Composable
private fun Bar(bar: FloatBar, modifier: Modifier) {
    val on = if (bar.paused) OnPathColors.InkMuted else OnPathColors.Green
    val size = modifier.fillMaxWidth().height(BAR_DP.dp)
    if (bar.pieces <= 0) {
        Box(size.clip(CircleShape).background(OnPathColors.PaperDeep).semantics { progressBarRangeInfo = ProgressBarRangeInfo(bar.percent / 100f, 0f..1f) }) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(bar.percent.coerceIn(0, 100) / 100f).clip(CircleShape).background(on))
        }
        return
    }
    // the route's bar in pieces (owner): one per leg routed, the finished ones green, the running one filled by the router's share
    Row(size.semantics(mergeDescendants = true) { progressBarRangeInfo =
        if (bar.running != null && bar.pieces == 1) ProgressBarRangeInfo.Indeterminate else ProgressBarRangeInfo(bar.filled / bar.pieces, 0f..1f) },
        horizontalArrangement = Arrangement.spacedBy(if (bar.pieces > 1) 3.dp else 0.dp)) {
        for (k in 0 until bar.pieces) {
            val part = (bar.filled - k).coerceIn(0f, 1f)
            Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(OnPathColors.PaperDeep)) {
                if (k == bar.running) RunningBar(on)
                else if (part > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(part).clip(CircleShape).background(on))
            }
        }
    }
}

/**
 * Nothing is measured: Android's calm bar. With the phone's animations off it would stand still at any place: then a stripe in
 * the middle, which is neither a beginning nor an end (the planner: style.css, `prefers-reduced-motion`).
 */
@Composable
private fun RunningBar(on: Color) {
    if (android.animation.ValueAnimator.areAnimatorsEnabled())
        LinearProgressIndicator(color = on, trackColor = OnPathColors.PaperDeep, modifier = Modifier.fillMaxSize().clip(CircleShape))
    else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(STILL_STRIPE).clip(CircleShape).background(on))
    }
}

/** The way out left, the main one right, 43 : 57, a longer main label takes from the way out what that does not need; one alone full width; under each other, the main one on top, when a label
 * does not fit its part – [guarded]: at the bottom, so that the way out never lies where „Los geht’s“ was tapped. */
@Composable
private fun Buttons(all: List<FloatButton>, guarded: Boolean, modifier: Modifier) {
    val buttons = all.sortedBy { it.tone != FloatTone.WAY_OUT } // the main one last
    ButtonRow(modifier, guarded) { buttons.forEach { ButtonView(it, guarded) } }
}

/** The row itself, for the message box too: [content] = the buttons, the main one last. */
@Composable
internal fun ButtonRow(modifier: Modifier = Modifier, wayOutBelow: Boolean = false, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { items, c ->
        val gap = 8.dp.roundToPx()
        val share = ((c.maxWidth - gap) * WAY_OUT_SHARE).toInt()
        val left = if (items.size != 2) share else (c.maxWidth - gap - items[1].maxIntrinsicWidth(Constraints.Infinity)).coerceAtMost(share)
        val part = if (items.size == 2) listOf(left, c.maxWidth - gap - left) else listOf(c.maxWidth)
        if (items.size == part.size && items.indices.all { items[it].maxIntrinsicWidth(Constraints.Infinity) <= part[it] } || items.size == 1) {
            val placed = items.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(part[i])) }
            val h = placed.maxOf { it.height }
            layout(c.maxWidth, h) { var x = 0; placed.forEach { p -> p.placeRelative(x, (h - p.height) / 2); x += p.width + gap } }
        } else {
            val placed = (if (wayOutBelow) items else items.reversed()).map { it.measure(Constraints.fixedWidth(c.maxWidth)) }
            layout(c.maxWidth, placed.sumOf { it.height } + gap * (placed.size - 1)) { var y = 0; placed.forEach { p -> p.placeRelative(0, y); y += p.height + gap } }
        }
    }
}

@Composable
private fun ButtonView(b: FloatButton, guarded: Boolean) {
    val (fill, ink) = when (b.tone) {
        FloatTone.WAY_OUT -> OnPathColors.PaperDeep to OnPathColors.Ink
        FloatTone.GO -> OnPathColors.ActionGo to Color.White
        FloatTone.PLAN -> OnPathColors.ActionEdit to Color.White
        FloatTone.DELETE -> OnPathColors.Bad to Color.White
        FloatTone.WARN -> OnPathColors.WarnGo to OnPathColors.OnWarnContainer
    }
    val source = remember { MutableInteractionSource() }
    val stands = LocalFloat.current
    val pressed = remember { longArrayOf(0L) }
    // when the finger went down, by the touch itself: a busy phone hands on the taps of the last second all at once and late, and by
    // the clock of then they came after the guard – „Los geht’s“ tapped three times started the tour (GitHub 2026-12-28)
    val down = if (!guarded) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture { pressed[0] = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).uptimeMillis }
    }
    Button(onClick = {
        // from the press, not the release; TalkBack clicks without one
        val at = pressed[0].takeIf { it > 0 } ?: android.os.SystemClock.uptimeMillis()
        pressed[0] = 0L
        if (guarded && stands != null && !EndSheetGuard.accepts(stands.stillSinceMs, at)) Problems.trace("ui", "Card: ${b.label} ignored – it came up under the finger")
        else b.onClick()
    }, enabled = !b.busy, interactionSource = source, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), modifier = down.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)) {
        if (b.busy && WaitMotion.othersMove()) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OnPathColors.InkMuted)
            Spacer(Modifier.width(10.dp))
        }
        b.icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(b.label, textAlign = TextAlign.Center, fontWeight = if (b.tone == FloatTone.WAY_OUT) FontWeight.Medium else FontWeight.SemiBold)
    }
}

private const val BAR_DP = 5
private const val STILL_STRIPE = 0.3f
private const val WAY_OUT_SHARE = 0.43f
private const val UNFOLD_MS = 180
