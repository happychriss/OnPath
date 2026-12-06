package com.onpath.app.ui.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onpath.app.cells.BrowserToursLoad
import com.onpath.app.cells.BrowserToursLoad.Offline
import com.onpath.app.data.Tour
import com.onpath.app.ui.DialogText
import com.onpath.app.ui.OnPathColors
import com.onpath.strings.Res
import com.onpath.strings.common_cancel
import com.onpath.strings.multiday_maps_missing
import com.onpath.strings.routes_maps_load
import com.onpath.strings.routes_maps_low_storage
import com.onpath.strings.routes_maps_missing_title
import com.onpath.strings.str

/**
 * A tour's maps in My routes (Fassung E, owner 2026-12-06 – sketch `tourenzeile-kompakt-e.png`): the browser tours' background
 * queue ([com.onpath.app.ui.sync.ToursMapCount]) says per tour ✓ there / ⟳ loading / ⚠ missing; [onLoad] = „Karten laden“.
 */
class TourMapsEntry(val maps: Map<Long, BrowserToursLoad.TourMaps>, val onLoad: (Tour) -> Unit)

/** Provided around My routes by the app (MainActivity); none = no signs (other screens, older screenshots). */
val LocalTourMaps = compositionLocalOf<TourMapsEntry?> { null }

/** [t]'s maps: the queue's state, else a multi-day tour's own „maps missing“ ([Tour.mapsMissing]); null = no sign. */
fun tourMapsOf(t: Tour, entry: TourMapsEntry?): BrowserToursLoad.TourMaps? =
    entry?.maps?.get(t.id) ?: if (t.days != null && t.mapsMissing == true) BrowserToursLoad.TourMaps(Offline.MISSING) else null

/**
 * The corner sign at the bottom right of the 60 dp tile, on a white circle: ✓ green 18 dp, ⟳ amber 18 dp, ⚠ red 22 dp.
 * Decorative for TalkBack – the red line says „Karten fehlen“ in words; ✓ / ⟳ need no words of their own.
 */
@Composable
fun TourMapsCorner(m: BrowserToursLoad.TourMaps, modifier: Modifier = Modifier) {
    val (icon, tint, size) = when (m.offline) {
        Offline.READY -> Triple(Icons.Filled.Check, OnPathColors.Good, 18.dp)
        Offline.LOADING -> Triple(Icons.Filled.Sync, OnPathColors.Warn, 18.dp)
        Offline.MISSING -> Triple(Icons.Filled.Warning, OnPathColors.Error, 22.dp)
    }
    Box(modifier.padding(2.dp).size(size).clip(CircleShape).background(OnPathColors.CardWhite).clearAndSetSemantics {},
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size - innerGap(size)))
    }
}

private fun innerGap(size: Dp): Dp = if (size > 20.dp) 6.dp else 5.dp

/**
 * The tappable red line under the facts while maps are missing: „⚠ Karten fehlen“, or – waiting for space – „Zu wenig Speicher. …“.
 * 48 dp high (the touch target); [onTap] opens [TourMapsBox].
 */
@Composable
fun TourMapsLine(m: BrowserToursLoad.TourMaps, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val text = str(if (m.lowStorage) Res.string.routes_maps_low_storage else Res.string.multiday_maps_missing)
    Row(modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onTap)
        .semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        // the sign stays at the first line when the storage sentence wraps
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = OnPathColors.Error, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = OnPathColors.Error)
        }
    }
}

/** The box from the red line (Material 3 standard): „Karten für „Name“ fehlen“, the storage sentence when it waits for space, Abbrechen · Karten laden. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TourMapsBox(name: String, lowStorage: Boolean, onLoad: () -> Unit, onCancel: () -> Unit) {
    androidx.compose.material3.BasicAlertDialog(onDismissRequest = onCancel) { TourMapsBoxContent(name, lowStorage, onLoad, onCancel) }
}

/** The box's surface – the screenshot tests draw it in place (Paparazzi shows no dialog window). Laid out as M3's AlertDialog. */
@Composable
fun TourMapsBoxContent(name: String, lowStorage: Boolean, onLoad: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor,
        tonalElevation = AlertDialogDefaults.TonalElevation) {
        Column(Modifier.padding(24.dp)) {
            Text(str(Res.string.routes_maps_missing_title, name), style = MaterialTheme.typography.headlineSmall,
                color = AlertDialogDefaults.titleContentColor)
            if (lowStorage) Box(Modifier.padding(top = 16.dp)) { DialogText(str(Res.string.routes_maps_low_storage)) }
            val cancel = @Composable { m: Modifier -> TextButton(onClick = onCancel, modifier = m.heightIn(min = 48.dp)) { Text(str(Res.string.common_cancel)) } }
            val load = @Composable { m: Modifier -> TextButton(onClick = onLoad, modifier = m.heightIn(min = 48.dp)) { Text(str(Res.string.routes_maps_load)) } }
            // a large font: full width, one under the other, the action first (M3 – never two ragged words on the right)
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= STACK_FONT_SCALE)
                Column(Modifier.padding(top = 24.dp).fillMaxWidth()) { load(Modifier.fillMaxWidth()); cancel(Modifier.fillMaxWidth()) }
            else Row(Modifier.padding(top = 24.dp).align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                cancel(Modifier); load(Modifier)
            }
        }
    }
}

/** From this font scale the box's two buttons stand full width, one under the other. */
private const val STACK_FONT_SCALE = 1.5f
