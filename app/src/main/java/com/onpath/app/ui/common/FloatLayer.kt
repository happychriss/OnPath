package com.onpath.app.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.progress.PressBlocker
import com.onpath.app.ui.warmShadow
import kotlin.math.roundToInt

/**
 * The floating cards over the map (owner 2026-12-26): at most one card at the lower edge. The newest one takes the place of
 * the plan's (or the tour's) card and grows out of it: the paper stays, the old content fades, the top edge glides to the new
 * height, the new content comes; back the same way. That card is only covered ([UnderFloat]): it stays composed as it is, so its
 * points, its scroll and its open row are there again. Without a card there it slides up from below. Animations off on the
 * phone: it changes at once. Main thread, one screen.
 */
object Floats {
    /**
     * One card: [blocks] = the map and all else take no tap and no Back while it is up. [onAway] = a question: Back and a tap
     * beside it are its safe way out ([onBack]: where Back does something else), a light veil lies behind it, and no wait takes
     * its place while it is open. [middle] = what cannot be taken back: it fades in in the middle, the card under it stays.
     */
    class Card internal constructor(val blocks: Boolean, internal val onAway: State<(() -> Unit)?>, internal val onBack: State<(() -> Unit)?>, internal val middle: Boolean,
                                    internal val content: State<@Composable () -> Unit>) {
        internal val asks = onAway.value != null

        /** Since when it stands still (uptime ms); it still moves: never. */
        var stillSinceMs = Long.MAX_VALUE
            internal set
    }

    internal val open = mutableStateListOf<Card>()
    /** The one to show: a question before a wait, else the newest. */
    internal val top: Card? get() = open.lastOrNull { it.asks } ?: open.lastOrNull()
    /** The card on screen, also while it goes. */
    internal var drawn by mutableStateOf<Card?>(null)
    /** 0 = not there yet, 1 = at its place. */
    internal var progress by mutableFloatStateOf(0f)
    /** It took over from another floating card, whose edges were these. */
    internal var takesOver by mutableStateOf<Rect?>(null)
    /** The place of the card under it, its margins included, and whose it is; null = none. */
    internal var under: Pair<Any, Rect>? = null

    /** Nothing else on screen answers now. */
    val blocks: Boolean by derivedStateOf { drawn?.blocks == true }
    /** A question is up. */
    val asks: Boolean by derivedStateOf { drawn?.asks == true }
    /** On what lies behind the cards: while one [blocks], TalkBack reads and taps nothing there either. */
    fun Modifier.quietBehind(): Modifier = if (blocks) clearAndSetSemantics {} else this
    /** The card under it is hidden: from the moment the paper over it is opaque. */
    internal val covers: Boolean by derivedStateOf { drawn?.middle == false && (takesOver != null || progress >= FADE) }

    /** The part of the way in which the old content goes. */
    internal const val FADE = 0.3f
    internal const val MS = 250
}

/** The floating card this is drawn in; null = a plain drawing (screenshot tests). */
internal val LocalFloat = compositionLocalOf<Floats.Card?> { null }

/** While this is composed, its [content] ([FloatCardContent]) stands in the floating card ([FloatLayer] draws it). [onAway]: see [Floats.Card]. */
@Composable
fun FloatOver(blocks: Boolean, onAway: (() -> Unit)? = null, onBack: (() -> Unit)? = onAway, middle: Boolean = false, content: @Composable () -> Unit) {
    val now = rememberUpdatedState(content)
    val away = rememberUpdatedState(onAway)
    val back = rememberUpdatedState(onBack)
    DisposableEffect(blocks, middle) {
        val card = Floats.Card(blocks, away, back, middle, now)
        Floats.open += card
        onDispose { Floats.open -= card }
    }
}

/** The card at the lower edge that floating cards take the place of: under one it is not drawn, takes no tap and is not read out, but stays as it is. */
@Composable
fun UnderFloat(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val me = remember { Any() }
    DisposableEffect(me) { onDispose { if (Floats.under?.first === me) Floats.under = null } } // Plan → Navigate: the other one's may be there already
    Layout(content, modifier.onGloballyPositioned { Floats.under = me to it.boundsInRoot() }) { items, c ->
        val placed = items.map { it.measure(c) }
        layout(placed.maxOfOrNull { it.width } ?: c.minWidth, placed.maxOfOrNull { it.height } ?: c.minHeight) {
            if (!Floats.covers) placed.forEach { it.place(0, 0) }
        }
    }
}

/** Draws the newest floating card; once, over every page. */
@Composable
fun FloatLayer() {
    val top = Floats.top
    val way = remember { Animatable(0f) }
    val last = remember { arrayOfNulls<Rect>(1) } // its edges as drawn now
    LaunchedEffect(top) {
        if (top == null && Floats.drawn == null) return@LaunchedEffect
        Floats.drawn?.stillSinceMs = Long.MAX_VALUE
        if (top != null) {
            Floats.takesOver = if (Floats.drawn != null && !top.middle && Floats.drawn?.middle == false) last[0] else null
            way.snapTo(0f); Floats.progress = 0f
            Floats.drawn = top
        } else Floats.takesOver = null
        way.animateTo(if (top != null) 1f else 0f, tween(Floats.MS, easing = LinearEasing)) { Floats.progress = value }
        Floats.progress = way.value
        if (top != null) top.stillSinceMs = android.os.SystemClock.uptimeMillis() else Floats.drawn = null
        Floats.takesOver = null
    }
    DisposableEffect(Unit) { onDispose { Floats.drawn = null; Floats.progress = 0f; Floats.takesOver = null } }
    val card = Floats.drawn ?: return
    if (card.blocks) {
        // no way out by Back or beside it (a wait): its buttons are the ways out; a question that goes already takes nothing more
        val away = { if (Floats.top === card) card.onAway.value?.invoke(); Unit }
        BackHandler { if (Floats.top === card) card.onBack.value?.invoke() }
        if (card.asks) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = FLOAT_VEIL * Floats.progress) }
            .pointerInput(card) { detectTapGestures { away() } })
        else PressBlocker()
    }
    val nav = WindowInsets.navigationBars
    val status = WindowInsets.statusBars
    val keyboard = WindowInsets.ime
    Layout(contents = listOf(
        // the paper takes the taps beside the buttons: none reaches the map under it
        { Box(Modifier.warmShadow(OnPathShadow.HIGH, OnPathShapes.Thumb).background(OnPathColors.Paper, OnPathShapes.Thumb)) { PressBlocker() } },
        { key(card) { CompositionLocalProvider(LocalFloat provides card) { Box { card.content.value() } } } },
    ), modifier = Modifier.fillMaxSize()) { (paper, inside), c ->
        val edge = OnPathShapes.THUMB_EDGE_DP.dp.roundToPx()
        val from = nav.getLeft(this, layoutDirection) + edge
        val to = c.maxWidth - nav.getRight(this, layoutDirection) - edge
        val bottom = c.maxHeight - maxOf(nav.getBottom(this), keyboard.getBottom(this)) - edge // above the keyboard
        val w = (to - from).coerceIn(0, FLOAT_MAX_WIDTH_DP.dp.roundToPx())
        val body = inside.single().measure(Constraints(minWidth = w, maxWidth = w, maxHeight = (bottom - status.getTop(this) - edge).coerceAtLeast(0)))
        val up = if (card.middle) ((bottom - status.getTop(this) - body.height) / 2).coerceAtLeast(0) else 0 // the middle of what is free
        val x = from + (to - from - w) / 2
        val goal = Rect(x.toFloat(), (bottom - up - body.height).toFloat(), (x + w).toFloat(), (bottom - up).toFloat())
        val p = Floats.progress
        // the card under it: its place without the margins
        val under = Floats.under?.second?.let { Rect(from.toFloat(), it.top, to.toFloat(), bottom.toFloat()) }?.takeIf { it.height > 2 * edge }
        val other = Floats.takesOver
        val start = if (card.middle) null else other ?: under
        val afterFade = ((p - Floats.FADE) / (1 - Floats.FADE)).coerceIn(0f, 1f)
        val now = if (start == null) goal else lerp(start, goal, FastOutSlowInEasing.transform(afterFade))
        val below = if (start == null && !card.middle) ((1 - FastOutSlowInEasing.transform(p)) * (c.maxHeight - goal.top)).roundToInt() else 0
        last[0] = now.translate(0f, below.toFloat())
        val sheet = paper.single().measure(Constraints.fixed(now.width.roundToInt().coerceAtLeast(0), now.height.roundToInt().coerceAtLeast(0)))
        val cut = (body.height - now.height).coerceAtLeast(0f)
        layout(c.maxWidth, c.maxHeight) {
            sheet.placeWithLayer(now.left.roundToInt(), now.top.roundToInt() + below) {
                alpha = if (card.middle) p else if (other != null || start == null) 1f else (p / Floats.FADE).coerceAtMost(1f)
            }
            body.placeWithLayer(x, bottom - up - body.height + below) {
                alpha = if (card.middle) p else if (start == null) 1f else afterFade
                if (cut > 0f) { clip = true; shape = FromTop(cut) }
            }
        }
    }
}

/** All but the topmost [cut] px: the content never shows above the paper that still grows. */
private class FromTop(val cut: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rectangle(Rect(0f, cut, size.width, size.height))
}

/** Wider screens (landscape, tablet): the card stays this wide, in the middle. */
internal const val FLOAT_MAX_WIDTH_DP = 480
/** Behind a question; behind a wait the map stays as it is. */
internal const val FLOAT_VEIL = 0.2f
