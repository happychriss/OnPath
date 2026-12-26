package com.onpath.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.PlannedNumbers
import com.onpath.app.routing.PlannedRoute
import com.onpath.strings.*

/**
 * The plan card's numbers (Chriss 2026-12-26, picture „plankarte-c-mit-abstieg“): one row – time · length · ↑ over ↓. The
 * highest point stays on the profile, one step up. The largest sizes that fit are taken; where none does (a small phone, a
 * large font) the pieces wrap as before, ↓ only where it costs no further line – the card is never taller for it.
 */
internal object PlanFacts {
    /** Room between two pieces (dp). */
    const val GAP = 8f

    /** Index of the first of [rows] (each the widths of its pieces, largest sizes first) that fits [room]; -1 = none. */
    fun pick(rows: List<List<Float>>, room: Float, gap: Float): Int =
        rows.indexOfFirst { it.sum() + gap * (it.size - 1) <= room }

    /** Lines [widths] take when they wrap in [room]. */
    fun lines(widths: List<Float>, room: Float, gap: Float): Int {
        var n = 1; var x = 0f
        for (w in widths) { if (x > 0f && x + gap + w > room) { n++; x = w } else x += (if (x > 0f) gap else 0f) + w }
        return n
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanFactsRow(route: PlannedRoute, onTime: () -> Unit, modifier: Modifier = Modifier, extra: Modifier = Modifier) {
    val type = MaterialTheme.typography
    val time = Format.durationShort(PlannedNumbers.dayTimeS(route.durationS))
    val km = Format.distance(route.distanceM)
    val up = "↑ ${Format.meters(PlannedNumbers.dayAscentM(route.ascentM))}"
    val down = "↓ ${Format.meters(PlannedNumbers.dayAscentM(route.descentM))}"
    val tm = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        fun w(t: String, s: TextStyle) = tm.measure(instrument(t, s), s, maxLines = 1, softWrap = false).size.width.toFloat()
        val room = constraints.maxWidth.toFloat()
        val gap = with(LocalDensity.current) { PlanFacts.GAP.dp.toPx() }
        // time, length, climb – only the type scale's sizes
        val sizes = listOf(listOf(type.titleLarge, type.titleLarge, type.titleMedium), listOf(type.titleLarge, type.titleMedium, type.titleMedium),
            listOf(type.titleLarge, type.titleMedium, type.bodyMedium), listOf(type.titleMedium, type.titleMedium, type.bodyMedium))
        val fit = PlanFacts.pick(sizes.map { (a, b, c) -> listOf(w(time, a), w(km, b), maxOf(w(up, c), w(down, c))) }, room, gap)
        if (fit >= 0) {
            val (a, b, c) = sizes[fit]
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                TimePiece(time, a, route.durationS, onTime, extra)
                Piece(km, b, extra)
                Column(extra) { Piece(up, c); Piece(down, c) }
            }
        } else {
            val a = type.titleLarge; val b = type.titleMedium
            val before = listOf(w(time, a), w(km, b), w(up, b))
            val withDown = PlanFacts.lines(before + w(down, b), room, gap) == PlanFacts.lines(before, room, gap)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PlanFacts.GAP.dp)) {
                TimePiece(time, a, route.durationS, onTime, extra.align(Alignment.CenterVertically))
                Piece(km, b, extra.align(Alignment.CenterVertically))
                Piece(up, b, extra.align(Alignment.CenterVertically))
                if (withDown) Piece(down, b, extra.align(Alignment.CenterVertically))
            }
        }
    }
}

@Composable
private fun Piece(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    Text(instrument(text, style), style = style, color = OnPathColors.Ink, maxLines = 1, softWrap = false, modifier = modifier)

/** The time; a tap = Time details, TalkBack hears the long form „4 h 35 min“. */
@Composable
private fun TimePiece(text: String, style: TextStyle, durationS: Double, onClick: () -> Unit, modifier: Modifier) {
    val long = PlannedNumbers.time(durationS)
    Text(instrument(text, style), style = style, color = OnPathColors.Ink, maxLines = 1, softWrap = false,
        modifier = modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClickLabel = str(Res.string.plan_time_details), onClick = onClick)
            .semantics { contentDescription = long }
            .wrapContentHeight(Alignment.CenterVertically))
}
