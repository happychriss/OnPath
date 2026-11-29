package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onpath.strings.*

/** The row in the empty My routes; null = none (nothing found, or put away for good). */
val LocalRestoreRow = compositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * „OnPath-Sicherung gefunden“ in the empty My routes (Chriss 2026-11-29 18:34 / 18:40, A): why Android asks stands where one
 * taps; „Wiederherstellen“ opens Android's folder window, × puts the row away for good (Settings → Backup stays). Never at the
 * start and never over another window; shown as [RestoreOfferRule.offer] says.
 */
object RestoreRow {
    fun of(offer: Boolean, onRestore: () -> Unit, onHide: () -> Unit): (@Composable () -> Unit)? =
        if (offer) ({ RestoreRowCard(onRestore, onHide) }) else null
}

@Composable
fun RestoreRowCard(onRestore: () -> Unit, onHide: () -> Unit) {
    Surface(shape = OnPathShapes.Card, color = OnPathColors.Paper, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(str(Res.string.backup_offer_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onHide) { Icon(Icons.Filled.Close, str(Res.string.backup_row_hide)) }
            }
            Text(str(Res.string.backup_row_line), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onRestore, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.backup_offer_restore)) }
            }
        }
    }
}
