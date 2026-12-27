package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.onpath.strings.*

class CellCardCallbacks(
    val onMobileYes: () -> Unit = {},
    /** Overlay "Cancel": stop loading these areas (installed ones stay; the next point set there asks again). */
    val onCancel: () -> Unit = {},
    val onWifiOnly: () -> Unit = {},
    val onRetry: () -> Unit = {},
    /** OK on "Map ready", Not now on a failure, OK on "not available", × while loading (downloads go on). */
    val onClose: () -> Unit = {},
    /** "Allow location" on the first-start card (system permission dialog). */
    val onAllowLocation: () -> Unit = {},
)

/**
 * „Karte hier laden?“: a small floating box with the amount beside it and two buttons, top centre at a fixed place
 * ([OverviewPillPlace]; Chriss 2026-12-27: the pill in one line looked like a note, not like a question). „Laden“ loads the
 * map centre's area at once ([onLoad]; owner, 2b), [amount] = how much that is (unknown: nothing). „Nicht jetzt“ ([onClose])
 * puts it away for this area ([OverviewClosed]). Persistent while the view has no detailed map.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewPill(onLoad: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, amount: LoadAmount? = null) {
    val type = MaterialTheme.typography
    Surface(shape = OnPathShapes.Thumb, color = OnPathColors.Paper,
        modifier = modifier.widthIn(max = OverviewPillPlace.MAX_WIDTH_DP.dp).fillMaxWidth().warmShadow(OnPathShadow.HIGH, OnPathShapes.Thumb)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            // the amount goes under the question when both do not fit on one line
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(Res.string.maps_overview_load), style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink,
                    modifier = Modifier.padding(end = 12.dp).semantics { heading() })
                amount?.text?.let { Text(it.replace(' ', '\u00A0'), style = type.bodyMedium, color = OnPathColors.InkMuted, modifier = Modifier.align(Alignment.CenterVertically)) }
            }
            // equally wide, and equally high where a large font wraps a label
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val button = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                val pad = PaddingValues(horizontal = 4.dp, vertical = 8.dp) // „Laden“ in one piece at the largest font on a small phone
                OutlinedButton(onClick = onClose, modifier = button, contentPadding = pad, colors = ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.Ink)) {
                    Text(str(Res.string.common_not_now), textAlign = TextAlign.Center)
                }
                Button(onClick = onLoad, modifier = button, contentPadding = pad,
                    colors = ButtonDefaults.buttonColors(containerColor = OnPathColors.ActionGo, contentColor = Color.White)) {
                    Text(str(Res.string.maps_btn_load), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The room left and right of [OverviewPill] for the phone's font size ([OverviewPillPlace.boxEndDp]). */
@Composable
internal fun Modifier.overviewBoxSides(): Modifier = LocalDensity.current.fontScale.let {
    padding(start = OverviewPillPlace.boxStartDp(it).dp, end = OverviewPillPlace.boxEndDp(it).dp)
}

/** A large part of the visible box has no detailed map ([OverviewHintRule], any zoom): its areas; null = no. */
internal fun MapDataFlow.overviewOnly(south: Double, west: Double, north: Double, east: Double) =
    OverviewHintRule.without(south, west, north, east, cells::hasDetailedMap)

/** How much [MapDataFlow.loadArea] would load at [at] – the amount of „Karte hier laden?“, once the map stands still; null = nothing to load there, or it cannot tell. */
internal suspend fun MapDataFlow.areaAmount(at: com.onpath.app.routing.GeoPoint?): LoadAmount? {
    kotlinx.coroutines.delay(300)
    val want = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { at?.let(cellTriggers::preview).orEmpty() } catch (e: Exception) {
        com.onpath.app.debug.Problems.warn("cells", "Size of the detailed map here unknown; the hint offers it without", e); emptyList() } }
    return if (at == null || want.isEmpty()) null else sizeAsk.amount(at, want, SizeAsk.OFFER_MS)
}

/**
 * The quiet pill under the search bar: a status with nothing to decide ("No detailed map – loads when online",
 * "Waiting for GPS …"). An ANZEIGE (docs/design/ui-style.md): no button, no ×
 * – it goes when the state goes. Anything that needs an OK is a [MessageCard] instead.
 */
@Composable
fun QuietPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier) {
    // the card corners (20 dp): on one line they are clamped to half the height – a pill; a text that wraps (large
    // font, a two-sentence note) gets a rounded box instead of an oval that cut off the first and last letters
    Surface(shape = OnPathShapes.Card,
        color = OnPathColors.Paper.copy(alpha = 0.94f), // over the map: paper (owner)
        modifier = modifier.androidxSemantics(text).warmShadow(OnPathShadow.LOW, OnPathShapes.Card)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f, fill = false))
        }
    }
}

private fun Modifier.androidxSemantics(text: String) =
    this.then(Modifier.semantics(mergeDescendants = true) { contentDescription = text })

