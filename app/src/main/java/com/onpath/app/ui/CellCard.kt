package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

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
 * "Detailkarte laden · unter 60 MB" ×: one paper button in one line, top centre at a fixed place ([OverviewPillPlace]; Chriss
 * 2026-12-26: two lines looked half sign, half button; the paler map says itself that it is only an overview). A tap loads the
 * map centre's area at once ([onLoad]; owner, 2b), [amount] = how much that is. × ([onClose]) puts it away for this
 * area ([OverviewClosed]). Persistent while the view has no detailed map.
 */
@Composable
fun OverviewPill(onLoad: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, amount: LoadAmount? = null) {
    val text = amount?.text?.let { str(Res.string.maps_overview_load_size, it.replace(' ', '\u00A0')) } ?: str(Res.string.maps_overview_load)
    // more lines at a large font: a rounded box, an oval cuts off the letters (as [QuietPill])
    val shape = RoundedCornerShape((OverviewPillPlace.HEIGHT_DP / 2).dp)
    Surface(shape = shape, color = OnPathColors.Paper, modifier = modifier.warmShadow(OnPathShadow.LOW, shape)) {
        Row(Modifier.heightIn(min = OverviewPillPlace.HEIGHT_DP.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).heightIn(min = OverviewPillPlace.HEIGHT_DP.dp).clickable(role = Role.Button, onClick = onLoad)
                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Download, null, tint = OnPathColors.ActionEdit, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(text, style = MaterialTheme.typography.labelLarge, color = OnPathColors.ActionEdit)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Close, str(Res.string.common_close), tint = OnPathColors.Walnut, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** A large part of the visible box has no detailed map ([OverviewHintRule], any zoom): its areas; null = no. */
internal fun MapDataFlow.overviewOnly(south: Double, west: Double, north: Double, east: Double) =
    OverviewHintRule.without(south, west, north, east, cells::hasDetailedMap)

/** How much [MapDataFlow.loadArea] would load at [at] – the pill's amount; null = nothing to load there, or it cannot tell. Off the main thread. */
internal fun MapDataFlow.areaAmount(at: com.onpath.app.routing.GeoPoint?): LoadAmount? = try {
    at?.let { p -> cellTriggers.preview(p).takeIf { it.isNotEmpty() }?.let { MapBeside.amountFor(p, it, cells, routingData) } }
} catch (e: Exception) {
    com.onpath.app.debug.Problems.warn("cells", "Size of the detailed map here unknown; the hint offers it without", e); null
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

