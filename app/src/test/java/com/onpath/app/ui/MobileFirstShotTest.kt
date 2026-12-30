package com.onpath.app.ui

import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.common.FloatDialog
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.cells.CellId
import com.onpath.app.data.Format
import com.onpath.app.ui.progress.BesideCount
import com.onpath.app.ui.progress.BesideSign
import com.onpath.strings.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

@Composable
private fun Heute(ui: OfflineMapsUi, cb: OfflineMapsCallbacks, initialConfirm: String? = null,
                       initialClearAll: Boolean = false) {
    var confirm by remember { mutableStateOf(initialConfirm) }
    var askClearAll by remember { mutableStateOf(initialClearAll) }
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val body = MaterialTheme.typography.bodyLarge
    Section(str(Res.string.maps_offline_title)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // no intro: the page shows what is there
            if (!ui.available) Text(str(Res.string.maps_not_available), style = small, color = variant)
            ui.result?.let { Text(it, style = body, fontWeight = FontWeight.Medium) }
            // what loads (owner): the same sign and number as in Navigate, tap → its details
            ui.action?.let {
                val (done, all) = ui.actionAreas
                BesideSign(BesideCount.fraction(done, all),
                    BesideCount.line(done, all), cb.onLoads, Modifier.align(Alignment.End))
            }
            if (ui.areas.isEmpty()) Text(str(Res.string.maps_no_areas), style = body)
            ui.areas.forEach { a ->
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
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
            if (ui.areas.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
                Text(plural(Res.plurals.maps_total, ui.areas.size, ui.areas.size, mbText(ui.areas.sumOf { it.bytes })),
                    style = small, fontWeight = FontWeight.SemiBold)
            }
            val w = ui.waiting
            if (w != null) {
                HorizontalDivider(Modifier.padding(vertical = 2.dp))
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
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = MobileDataSwitch.shown(ui.wifiOnly), role = Role.Switch, onValueChange = { cb.onWifiOnly(MobileDataSwitch.stored(it)) }).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(str(Res.string.maps_on_mobile), style = body, modifier = Modifier.weight(1f))
            SettingsSwitch(MobileDataSwitch.shown(ui.wifiOnly))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = ui.keepFresh, role = Role.Switch, onValueChange = cb.onKeepFresh).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(str(Res.string.maps_keep_fresh), style = body, modifier = Modifier.weight(1f))
            SettingsSwitch(ui.keepFresh)
        }
        if (ui.available && ui.areas.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            OutlinedButton(onClick = cb.onUpdateNow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.maps_update_now)) }
            Text(str(Res.string.maps_update_now_note),
                style = small, color = variant)
        }
        if (ui.areas.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HorizontalDivider(Modifier.padding(vertical = 2.dp))
            OutlinedButton(onClick = cb.onCleanUp, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.maps_clean_up)) }
            Text(str(Res.string.maps_clean_up_note), style = small, color = variant)
            OutlinedButton(onClick = { askClearAll = true }, enabled = ui.clearAllBlocked == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.Bad)) {
                Text(str(Res.string.common_clear_all), fontWeight = FontWeight.SemiBold)
            }
            Text(ui.clearAllBlocked ?: str(Res.string.maps_clear_all_note),
                style = small, color = variant)
        }
    }
}

/** Helper pictures for the owner's choice – never on main. */
class MobileFirstShotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 2220, xdpi = 428, ydpi = 428,
        density = com.android.resources.Density.create(420)), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val names = listOf("Meran", "bei Bozen", "Ulten", "Schlanders", "Sterzing", "Wolkenstein", "Brixen", "Hilden", "Gruiten", "Köln", "Innsbruck", "Zermatt")
    private val areas = names.mapIndexed { i, n -> OfflineArea("$i", n, 36_000_000L + i * 1_900_000L, "${10 + i}. Dez. 2026") }
    private val full = OfflineMapsUi(true, areas, wifiOnly = true)
    private val waits = full.copy(waiting = WaitingDownloads(2, 0, 60L * 1_048_576))
    private val cb = OfflineMapsCallbacks()

    private fun shot(title: String = "Offline-Karten", font: Float = 1f, content: @Composable () -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font), LocalSectionTitle provides false) {
            OnPathTheme { Surface(Modifier.fillMaxSize(), color = SettingsGround) { Column {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.padding(16.dp).size(24.dp))
                    Text(title, style = MaterialTheme.typography.titleLarge)
                }
                androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) { item { content() } }
            } } }
        }
    }

    @Test fun s1Heute() = shot { Heute(full, cb) }
    @Test fun s2Zu() = shot { OfflineMapsSection(full, cb) }
    @Test fun s3Offen() = shot { OfflineMapsSection(full, cb, initialOpen = true) }
    @Test fun s4SeiteZu() = shot {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OfflineMapsTop(full, cb)
            SettingsCard { DownloadedMapsRow(full, Icons.AutoMirrored.Filled.KeyboardArrowRight, null) {} }
        }
    }
    @Test fun s5SeiteOffen() = shot("Heruntergeladene Karten") { SettingsCard { DownloadedMaps(full, cb) {} } }
    @Test fun s6Wartet() = shot { OfflineMapsSection(waits, cb) }
    @Test fun s7Gross() = shot(font = 2f) { OfflineMapsSection(waits, cb) }
    @Test fun s8Leer() = shot { OfflineMapsSection(OfflineMapsUi(true, emptyList(), wifiOnly = false), cb) }
    @Test fun s9English() { Locale.setDefault(Locale.ENGLISH); shot("Offline maps") { OfflineMapsSection(waits, cb) } }
}
