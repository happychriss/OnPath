package com.onpath.app.ui

import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.common.FloatDialog
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.cells.CellId
import com.onpath.app.data.Format
import com.onpath.app.ui.progress.BesideCount
import com.onpath.app.ui.progress.BesideSign
import com.onpath.strings.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One downloaded map area in Settings → Offline maps (F-OFF-05). */
data class OfflineArea(
    val id: String,
    /** "Meran" / "near Lana" from the offline index, else coordinates. */
    val name: String,
    val bytes: Long,
    /** "19 Oct 2026" – map data date (built), else install date. */
    val date: String,
    /** Plain state line while an update runs ("downloading 40 %"), else null. */
    val status: String? = null,
)

data class OfflineMapsUi(
    /** False: this build has no map server key – downloads are not possible. */
    val available: Boolean,
    val areas: List<OfflineArea>,
    val wifiOnly: Boolean,
    /** Areas still being fetched (not installed yet). */
    val loading: Int = 0,
    /** What waits to download (regions, routing parts); null = nothing. */
    val waiting: WaitingDownloads? = null,
    /** "Delete unused maps" asked: what would go – shown as a question until Delete / Cancel; null = no question. */
    val cleanup: CleanupPreview? = null,
    /** It is being worked out: the button waits. */
    val cleanupWorks: Boolean = false,
    /** What the last button did (update, delete unused maps) – a plain line on the page until it is left ([OfflineResult]). */
    val result: String? = null,
    /** Something loads: the action's ONE percent (the sign beside the map's number); null = nothing loads. */
    val action: Int? = null,
    /** Its map areas (done, all) – the notification's and the window's count ([BackgroundAction.areas]). */
    val actionAreas: Pair<Int, Int> = 0 to 0,
    /** Settings: newer maps come by themselves on Wi-Fi (`AppSettings.mapsKeepFresh`). */
    val keepFresh: Boolean = true,
)

/** The result line of "Delete unused maps": on the page, not a message box on the map. */
object OfflineResult {
    fun removed(areas: Int, bytes: Long, afterTour: Boolean): String =
        listOfNotNull(Txt.p(Res.plurals.maps_result_removed, areas, areas),
            if (bytes > 0) Txt.s(Res.string.maps_result_freed, mbText(bytes)) else null,
            if (afterTour) Txt.s(Res.string.maps_result_after_tour) else null).joinToString(" · ")
}

/** One map "Delete unused maps" would delete. */
data class UnusedMap(val id: CellId, val name: String, val bytes: Long)

/** Offline maps → "Delete unused maps": the maps that would go, by name; empty = none is unused, the window says so. [nearKept]: the position is known, so the maps around it stay. */
data class CleanupPreview(val areas: List<UnusedMap>, val nearKept: Boolean) {
    val bytes: Long get() = areas.sumOf { it.bytes }
    /** "23 unused maps · 410 MB" */
    val title: String get() = if (areas.isEmpty()) Txt.s(Res.string.maps_unused_none) else Txt.p(Res.plurals.maps_unused_title, areas.size, areas.size, mbText(bytes))
    /** Why they are unused – only what [com.onpath.app.cells.MapCleanup] really kept. */
    val why: String get() = Txt.s(when {
        areas.isEmpty() -> Res.string.maps_unused_none_why
        nearKept -> Res.string.maps_unused_why
        else -> Res.string.maps_unused_why_no_position
    })
}

/** Everything still to download: map regions and routing data parts, about [bytes]. */
data class WaitingDownloads(val regions: Int, val routingParts: Int, val bytes: Long) {
    val any: Boolean get() = regions > 0 || routingParts > 0
    /** "Waiting to download: 3 areas · about 85 MB" (route planning data alone is not named: "Waiting to download · about 10 MB"). */
    val line: String get() {
        return when {
            regions > 0 && bytes > 0 -> Txt.p(Res.plurals.maps_waiting_areas_mb, regions, regions, mb(bytes))
            regions > 0 -> Txt.p(Res.plurals.maps_waiting_areas, regions, regions)
            bytes > 0 -> Txt.s(Res.string.maps_waiting_mb, mb(bytes))
            else -> Txt.s(Res.string.maps_waiting)
        }
    }
}

class OfflineMapsCallbacks(
    val onDelete: (String) -> Unit = {},
    val onWifiOnly: (Boolean) -> Unit = {},
    val onKeepFresh: (Boolean) -> Unit = {},
    val onUpdateNow: () -> Unit = {},
    /** Drops every waiting download (installed maps stay). */
    val onCancelAll: () -> Unit = {},
    /** "Delete unused maps": work out what would go ([OfflineMapsUi.cleanup] then shows the question). */
    val onCleanUp: () -> Unit = {},
    val onCleanUpConfirm: () -> Unit = {},
    val onCleanUpCancel: () -> Unit = {},
    /** The sign of what loads tapped: its details (the same sheet as on the map). */
    val onLoads: () -> Unit = {},
)

/** At this font scale and above the waiting line's Cancel all gets its own row. */
const val OFFLINE_LARGE_FONT = 1.5f

/**
 * Settings → Offline maps: the two switches first (mobile data on top – the wait window's „Ändern“ leads here), what loads or
 * waits, then the downloaded maps folded behind their count and size ([initialOpen]: unfolded, screenshots).
 */
@Composable
fun OfflineMapsSection(ui: OfflineMapsUi, cb: OfflineMapsCallbacks, initialConfirm: String? = null, initialOpen: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(initialOpen) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OfflineMapsTop(ui, cb, result = ui.result.takeIf { !open || ui.areas.isEmpty() })
        if (ui.areas.isNotEmpty()) SettingsCard {
            DownloadedMapsRow(ui, if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                str(if (open) Res.string.settings_cd_collapse else Res.string.settings_cd_expand)) { open = !open }
            if (open) DownloadedMaps(ui, cb, initialConfirm)
        }
    }
    ui.cleanup?.let { c ->
        if (c.areas.isEmpty()) FloatDialog(c.title, listOf(FloatButton(str(Res.string.common_ok), FloatTone.GO, onClick = cb.onCleanUpCancel)),
            cb.onCleanUpCancel, texts = listOf(c.why))
        else FloatDialog(c.title, listOf(FloatButton(str(Res.string.common_cancel), FloatTone.WAY_OUT, onClick = cb.onCleanUpCancel),
            FloatButton(plural(Res.plurals.maps_unused_delete, c.areas.size, c.areas.size), FloatTone.DELETE, onClick = cb.onCleanUpConfirm)), cb.onCleanUpCancel,
            texts = listOf(c.why)) { UnusedMaps(c.areas) }
    }
}

/**
 * The switches, then what loads or waits for Wi-Fi (it hangs on the switch above it). [result]: what the last button did,
 * while the maps are folded – unfolded it stands over the buttons ([DownloadedMaps]), never twice.
 */
@Composable
internal fun OfflineMapsTop(ui: OfflineMapsUi, cb: OfflineMapsCallbacks, result: String?) {
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val body = MaterialTheme.typography.bodyLarge
    SettingsCard {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = MobileDataSwitch.shown(ui.wifiOnly), role = Role.Switch, onValueChange = { cb.onWifiOnly(MobileDataSwitch.stored(it)) }).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(str(Res.string.maps_on_mobile), style = body, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            SettingsSwitch(MobileDataSwitch.shown(ui.wifiOnly))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = ui.keepFresh, role = Role.Switch, onValueChange = cb.onKeepFresh).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(str(Res.string.maps_keep_fresh), style = body, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            SettingsSwitch(ui.keepFresh)
        }
        val empty = ui.areas.isEmpty()
        if (!ui.available || ui.action != null || ui.waiting != null || ui.loading > 0 || result != null || empty) Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!ui.available) Text(str(Res.string.maps_not_available), style = small, color = variant)
            // what loads (owner): the same sign and number as in Navigate, tap → its details
            ui.action?.let {
                val (done, all) = ui.actionAreas
                BesideSign(BesideCount.fraction(done, all),
                    BesideCount.line(done, all), cb.onLoads, Modifier.align(Alignment.End))
            }
            result?.let { Text(it, style = body, fontWeight = FontWeight.Medium) }
            if (empty) Text(str(Res.string.maps_no_areas), style = body)
            val w = ui.waiting
            if (w != null) {
                val cancelAll: @Composable () -> Unit = {
                    TextButton(onClick = cb.onCancelAll, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(str(Res.string.common_cancel_all), color = OnPathColors.Bad, fontWeight = FontWeight.SemiBold, softWrap = false)
                    }
                }
                // the line with Cancel all beside it; at a large font the button on its own row (right) – no word broken
                if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= OFFLINE_LARGE_FONT) {
                    Text(w.line, style = small, modifier = Modifier.padding(top = 8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { cancelAll() }
                } else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(w.line, style = small, modifier = Modifier.weight(1f))
                    cancelAll()
                }
            } else if (ui.loading > 0) Text(plural(Res.plurals.maps_more_loading, ui.loading, ui.loading),
                style = small, color = variant)
        }
    }
}

/** The maps that would go with their sizes; the card scrolls, its buttons stand. */
@Composable
private fun UnusedMaps(areas: List<UnusedMap>) {
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        areas.forEach { a ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(a.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 12.dp))
                Text(mbText(a.bytes), style = MaterialTheme.typography.bodySmall, color = variant)
            }
        }
    }
}

/** „Heruntergeladene Karten“ with count and size; [icon] says what the tap does. */
@Composable
internal fun DownloadedMapsRow(ui: OfflineMapsUi, icon: ImageVector, iconText: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(str(Res.string.maps_downloaded), style = MaterialTheme.typography.bodyLarge)
            Text(plural(Res.plurals.maps_total, ui.areas.size, ui.areas.size, mbText(ui.areas.sumOf { it.bytes })),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(icon, iconText, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The downloaded areas (delete asked in place), then what the last button did, update, delete unused maps. */
@Composable
internal fun DownloadedMaps(ui: OfflineMapsUi, cb: OfflineMapsCallbacks, initialConfirm: String? = null) {
    var confirm by remember { mutableStateOf(initialConfirm) }
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val body = MaterialTheme.typography.bodyLarge
    Column(Modifier.padding(vertical = 8.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ui.areas.forEachIndexed { i, a ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 2.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = body)
                        Text("${mbText(a.bytes)} · ${a.date}" + (a.status?.let { " · $it" } ?: ""), style = small, color = variant)
                    }
                    if (confirm != a.id) TextButton(onClick = { confirm = a.id }, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.common_delete)) }
                }
                if (confirm == a.id) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(str(Res.string.maps_delete_question), style = small, modifier = Modifier.weight(1f))
                    TextButton(onClick = { confirm = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.common_cancel)) }
                    TextButton(onClick = { confirm = null; cb.onDelete(a.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(str(Res.string.common_delete), color = OnPathColors.Bad, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        // right where the finger is: the list above can be long
        ui.result?.let { Text(it, style = body, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        if (ui.available && ui.areas.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            OutlinedButton(onClick = cb.onUpdateNow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.maps_update_now)) }
            Text(str(Res.string.maps_update_now_note),
                style = small, color = variant)
        }
        if (ui.areas.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = cb.onCleanUp, enabled = !ui.cleanupWorks, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.maps_clean_up)) }
            Text(str(Res.string.maps_clean_up_note), style = small, color = variant)
        }
    }
}

internal fun mbText(bytes: Long): String =
    if (bytes < 10 * 1_048_576L) Format.number(bytes / 1_048_576.0, 1) + " MB" else "${mb(bytes)} MB"
