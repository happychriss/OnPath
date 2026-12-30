package com.onpath.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.warmShadow

/** What closes a question without its buttons – per window as it always was (Part 2 changes only the place and the form). */
data class FloatAway(val dismissOnBackPress: Boolean = true, val dismissOnClickOutside: Boolean = true) {
    companion object { val NEVER = FloatAway(dismissOnBackPress = false, dismissOnClickOutside = false) }
}

/**
 * A question on the floating card (owner 2026-12-26, ui-style.md rule 20), in the place of Android's dialog: from below, what
 * one types into stands above the keyboard. [middle]: in the middle – only for what cannot be taken back (a red button), and the ride question.
 * [field]: its own content under the [texts]; [foot]: buttons of its own that always stand (the end of a tour).
 */
@Composable
fun FloatDialog(title: String, buttons: List<FloatButton>, onDismiss: () -> Unit, away: FloatAway = FloatAway(), sign: Pair<ImageVector, Color>? = null,
                texts: List<String> = emptyList(), middle: Boolean = false, foot: (@Composable () -> Unit)? = null, field: (@Composable () -> Unit)? = null) =
    FloatFrame(onDismiss, away, middle) { FloatCardContent(FloatCardUi(title, sign = sign, texts = texts), buttons, field = field, foot = foot) }

/** True inside the app's window, where [FloatLayer] draws the cards. */
val LocalFloatLayer = staticCompositionLocalOf { false }

/** The floating card with any content; [onBack]: Back when it is a step of its own. */
@Composable
fun FloatFrame(onDismiss: () -> Unit, away: FloatAway = FloatAway(), middle: Boolean = false, onBack: () -> Unit = onDismiss, content: @Composable () -> Unit) {
    // no [FloatLayer] on this screen (a picture test): the same card at its place in a window of its own
    if (!LocalFloatLayer.current) return Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        // a new window gives its text field the focus, and that opens the keyboard: not in a picture
        LocalView.current.isFocusable = false
        Box(Modifier.fillMaxSize().padding(OnPathShapes.THUMB_EDGE_DP.dp), contentAlignment = if (middle) Alignment.Center else Alignment.BottomCenter) {
            Surface(shape = OnPathShapes.Thumb, color = OnPathColors.Paper, modifier = Modifier.widthIn(max = FLOAT_MAX_WIDTH_DP.dp).fillMaxWidth()) { content() }
        }
    }
    FloatOver(blocks = true, onAway = { if (away.dismissOnClickOutside) onDismiss() }, onBack = { if (away.dismissOnBackPress) onBack() }, middle = middle, content = content)
}

/** A sheet from below that floats: Android's bottom sheet as it is (drag down, Back, a tap beside it close it), on the card's surface. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatSheet(onDismiss: () -> Unit, state: SheetState = rememberModalBottomSheetState(), content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Color.Transparent, dragHandle = null, scrimColor = Color.Black.copy(alpha = FLOAT_VEIL),
        contentWindowInsets = { WindowInsets(0) }) { FloatSheetSurface(content = content) }

/** The sheet's paper with its grip, 12 dp from the edges. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloatSheetSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Surface(shape = OnPathShapes.Thumb, color = OnPathColors.Paper, modifier = modifier.navigationBarsPadding().padding(OnPathShapes.THUMB_EDGE_DP.dp).fillMaxWidth()
        .warmShadow(OnPathShadow.HIGH, OnPathShapes.Thumb)) {
        Column {
            BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
            content()
        }
    }
