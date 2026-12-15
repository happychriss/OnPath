package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.cells.CellId
import com.onpath.app.cells.MapCells
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OfflineReady
import com.onpath.app.ui.plan.TripMaps
import com.onpath.app.ui.progress.WaitMotion

/**
 * The trip's label at the place of „Offline verfügbar“ (owner, orange A): „Tag 1 bis 3 Karten geladen“, turning
 * while the rest loads; waiting for Wi-Fi it stands, says so, and a tap offers „Jetzt über Mobilfunk laden“ ([onMobile]).
 */
@Composable
internal fun TripMapsLabel(ui: TripMaps.Ui, onMobile: () -> Unit, onTap: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    Row(Modifier.padding(bottom = 4.dp).clip(OnPathShapes.Small).clickable(role = Role.Button) { if (ui.waitsForWifi) ask = true else onTap() }
        .background(OnPathColors.TripLoading).padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (ui.loading) {
            if (WaitMotion.othersMove()) CircularProgressIndicator(Modifier.size(12.dp), color = OnPathColors.Ink, strokeWidth = 2.dp)
            Spacer(Modifier.width(4.dp))
        }
        Text(ui.text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false }, text = { DialogText(str(Res.string.maps_wifi_text)) },
        confirmButton = { TextButton(onClick = { ask = false; onMobile() }) { Text(str(Res.string.maps_load_on_mobile)) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(str(Res.string.common_cancel)) } })
}

/** What [TripMapsLabel] shows now; null = the route's own label. Blocking (file checks): off the main thread. */
internal fun tripMapsUi(days: List<List<CellId>>?, offlineState: OfflineReady.State?, cells: MapCells): TripMaps.Ui? = try {
    val here = cells.installed.value.map { it.id }.toSet()
    // the day itself not ready: its own label says so first
    if (days == null || offlineState != OfflineReady.State.READY) null
    else TripMaps.of(days, cells.states.value) { it in here || cells.hasDetailedMap(it.center) }
} catch (e: Exception) {
    Problems.warn("cells", "Maps of the trip's days unknown; the route's own label shows", e); null
}

/** „Jetzt über Mobilfunk laden“ for the trip's areas that wait for Wi-Fi (once; the setting stays). */
internal fun loadTripOnMobile(tripDays: List<List<CellId>>?, cells: MapCells) = try {
    val trip = tripDays.orEmpty().flatten().toSet()
    val waiting = cells.waitingForMobileApproval().map { it.first }.filter { it in trip }
    Problems.trace("cells", "Trip: load now over mobile data, ${waiting.size} region(s)")
    cells.approveMobile(waiting)
} catch (e: Exception) { Problems.warn("cells", "Trip maps not released for mobile data", e) }
