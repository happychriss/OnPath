package com.onpath.app.ui.search

import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.OnPathShadow
import com.onpath.app.ui.warmShadow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onpath.app.search.SearchKinds
import com.onpath.strings.*
import com.onpath.app.ui.ActionButtons

data class PlaceCardActions(
    val onAdd: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onDestination: () -> Unit = {},
    val onGoogle: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * The one place card for search results and POIs tapped on the map while planning:
 * name, kind / address, elevation, opening hours, ONE primary button that says what it will do
 * ("Set as destination", "Add as stop 2", …), and As start · As destination · Google Maps (a small button that
 * would do the same as the main one is left out). All data is OpenStreetMap.
 */
@Composable
fun PlaceCard(ui: PlaceCardUi, actions: PlaceCardActions, modifier: Modifier = Modifier) {
    val p = ui.place
    val kind = p.kindInfo
    val color = Color(SearchKinds.argb(p.kind))
    val isStop = ui.routeIndex != null
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .warmShadow(OnPathShadow.HIGH, com.onpath.app.ui.OnPathShapes.Thumb),
        shape = com.onpath.app.ui.OnPathShapes.Thumb, color = OnPathColors.Paper, // over the map: paper
    ) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindIcon(p, 36)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.title(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(kind.label + (p.second?.let { " · $it" } ?: "") + (p.ele?.let { " · ${com.onpath.app.data.Format.meters(it.toDouble())}" } ?: "") + (p.municipality?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium,
                        color = color, maxLines = 1)
                }
                IconButton(onClick = actions.onClose, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = str(Res.string.common_close))
                }
            }
            // the note stays on the card, never disappears by itself (owner)
            p.note?.let { n ->
                Row(Modifier.padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Info, contentDescription = null, Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val details = listOfNotNull(p.address) + p.openingHoursLines.take(3).let { h ->
                if (h.isEmpty()) emptyList() else listOf(h.joinToString("\n") + if (p.openingHoursLines.size > 3) " …" else "")
            }
            for (d in details) {
                Text(d, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, end = 8.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.fillMaxWidth().padding(top = 10.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors = ActionButtons.edit(), 
                    onClick = if (isStop) actions.onRemove else actions.onAdd,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Icon(if (isStop) Icons.Filled.Remove else Icons.Filled.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (isStop) str(Res.string.search_card_remove) else ui.addLabel, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (ui.subtitle.isNotEmpty()) Text(ui.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val small = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    val atStart = ui.routeIndex == 0
                    val atEnd = ui.routeIndex != null && ui.routeIndex == ui.waypointCount - 1 && ui.waypointCount > 1
                    if (isStop || !ui.addIsStart) Button(colors = ActionButtons.wayOut(), onClick = actions.onStart, enabled = !atStart, contentPadding = small,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(str(Res.string.search_card_as_start), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    if (isStop || !ui.addIsDestination) Button(colors = ActionButtons.wayOut(), onClick = actions.onDestination, enabled = !atEnd, contentPadding = small,
                        modifier = Modifier.weight(1.25f).heightIn(min = 48.dp)) {
                        Text(str(Res.string.search_card_as_destination), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    Button(colors = ActionButtons.wayOut(), onClick = actions.onGoogle, contentPadding = small,
                        modifier = Modifier.weight(1.2f).heightIn(min = 48.dp)) {
                        // „Google Maps ↗“ like every Google link (owner)
                        Text(str(Res.string.search_google_maps), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
