package com.onpath.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.PlannedNumbers
import com.onpath.strings.*

/**
 * The plan sheet's time in the card's top row: „4 h 35 min“, and where that does not fit beside the activity and the two
 * buttons (largest font) Navigate's short form „4:35 h“ – same size, never cut. A tap = Time details.
 */
internal object PlanTime {
    /** Pure rule: the long form while its width [longW] fits the [room] (same unit), else the short one. */
    fun pick(durationS: Double, longW: Float, room: Float): String =
        if (longW <= room) PlannedNumbers.time(durationS) else Format.durationShort(PlannedNumbers.dayTimeS(durationS))
}

@Composable
internal fun PlanTimeText(durationS: Double, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.titleLarge
    val long = PlannedNumbers.time(durationS)
    val tm = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val w = tm.measure(instrument(long, style), style, maxLines = 1, softWrap = false).size.width
        val shown = PlanTime.pick(durationS, w.toFloat(), constraints.maxWidth.toFloat())
        Text(instrument(shown, style), style = style, maxLines = 1, softWrap = false,
            modifier = Modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClickLabel = str(Res.string.plan_time_details), onClick = onClick)
                .then(if (shown == long) Modifier else Modifier.semantics { contentDescription = long })
                .wrapContentHeight(Alignment.CenterVertically))
    }
}
