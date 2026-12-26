package com.onpath.app.ui

import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.onpath.app.debug.Problems
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.ui.common.FloatCardContent
import com.onpath.app.ui.common.FloatCardUi
import com.onpath.app.ui.common.FloatOver
import com.onpath.app.ui.common.FloatTone
import com.onpath.app.domain.SaveAsk
import com.onpath.strings.*
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Dialogs of saving / loading routes, drawn above every screen (map, My routes): Save's name dialog, "Discard
 * changes?", "Replace current plan?", the box before the start ([StartBoxHost]) – a save problem goes to the red box ([NoticeBoard.errorCard]). None of them closes by itself.
 */
@Composable
fun RouteDialogs(vm: AppViewModel) {
    vm.save.ask?.let { ask -> SaveNameDialog(ask.kind, ask.name, onSave = vm.save::confirm, onCancel = vm.save::cancel) }
    StartBoxHost(vm)
    // a save problem is a HINWEIS, not a decision: the red box (⚠, OK) of the screen shown, the text as it is (captain, ui-style.md)
    vm.save.problem?.let { msg -> LaunchedEffect(msg) { vm.notices.errorCard = msg; vm.save.problem = null } }
}

/**
 * Save's name dialog (owner: every Save asks): the name prefilled – the proposal, the saved route's name, or
 * "<name> (2)" for Save as copy – and fully selected, so typing replaces it; Save / Enter saves ([onSave] with the field,
 * a blank one keeps [name]), Cancel / Back / a tap outside saves nothing. A later proposal ([name] changes while the
 * dialog is open: the place name after the date name) replaces the field until the user types.
 */
@Composable
fun SaveNameDialog(kind: SaveAsk.Kind, name: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val cancel = { keyboard?.hide(); onCancel() } // the keyboard goes with the card, not after it
    FloatOver(blocks = true, onAway = cancel) { SaveNameCard(kind, name, { keyboard?.hide(); onSave(it) }, cancel) }
}

/** What stands in the floating card (the screenshot tests draw it without the layer). */
@Composable
fun SaveNameCard(kind: SaveAsk.Kind, name: String, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(name, TextRange(0, name.length))) }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(name) { if (!typed) text = TextFieldValue(name, TextRange(0, name.length)) }
    val focus = remember { FocusRequester() }
    FloatCardContent(
        FloatCardUi(str(if (kind == SaveAsk.Kind.COPY) Res.string.plan_save_as_copy else Res.string.plan_save_route)),
        listOf(FloatButton(str(Res.string.common_cancel), FloatTone.WAY_OUT, onClick = onCancel), FloatButton(str(Res.string.common_save), FloatTone.PLAN) { onSave(text.text) }),
        field = {
            OutlinedTextField(
                value = text, onValueChange = { if (it.text != text.text) typed = true; text = it }, singleLine = true,
                label = { Text(str(Res.string.routes_name_label)) }, shape = OnPathShapes.Small,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            // a screenshot (inspection mode) never asks for the focus: whether it came before the picture was a matter of timing
            if (!androidx.compose.ui.platform.LocalInspectionMode.current) LaunchedEffect(Unit) {
                // expected: the field may not be attached yet – it is shown without the keyboard then
                try { focus.requestFocus() } catch (e: IllegalStateException) { Problems.trace("ui", "Save dialog: no focus ($e)") }
            }
        },
    )
}

/** When the dialog's actions fit in one row (dp). */
object DecisionLayout {
    fun oneRow(needDp: Float, widthDp: Float): Boolean = needDp <= widthDp
}

/**
 * "Planning a route from the track…" (owner): a modal box while TrackToPlan runs – nothing else at the same
 * time, one way out: Cancel (nothing changes). Not closed by a tap outside or Back.
 */
@Composable
fun PlanFromTrackDialog(onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = false),
        title = { Text(str(Res.string.plan_from_track_busy_title)) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp); Spacer(Modifier.width(12.dp))
                Text(str(Res.string.plan_from_track_busy_text))
            }
        },
        confirmButton = { TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.common_cancel)) } },
    )
}
