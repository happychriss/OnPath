package com.onpath.app.ui

import androidx.compose.runtime.Composable
import com.onpath.app.ui.common.FloatDialog
import com.onpath.app.ui.common.FloatAway
import com.onpath.app.data.Format
import com.onpath.app.data.Tour
import com.onpath.strings.*

/**
 * A recording was interrupted (app or phone restarted without the service): Delete · Continue · Save, like End tour.
 * Delete asks once more, then the tour goes to the recycle bin. Stays until answered.
 */
@Composable
fun UnfinishedDialog(t: Tour, onContinue: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit) {
    FloatDialog(str(Res.string.routes_unfinished_title), emptyList(), onDismiss = {}, away = FloatAway.NEVER,
        texts = listOf(str(Res.string.routes_unfinished_text, Format.distance(t.distanceM), Format.duration(t.durationS))),
        foot = { DeleteApartButtons(onDelete, str(Res.string.routes_unfinished_continue), onContinue, str(Res.string.common_save), onSave) })
}
