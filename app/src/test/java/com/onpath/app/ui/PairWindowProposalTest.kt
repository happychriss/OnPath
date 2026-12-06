package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/*
 * POC only (branch poc/pair-window-two-steps, Chriss 2026-12-06 09:01: „nicht zwei Schritte, nur die Beschreibung“):
 * two proposals for the not-paired pairing window – the planner's address big, then one short factual description of
 * what pairing does. Test sources only: nothing changes for users. The proposal texts live here (DE/EN) until the owner
 * picks one; then they move into strings_sync.xml and SyncSection.
 */

private val de get() = Locale.getDefault().language == "de"

/** Proposal texts (new = proposal; the unchanged ones come from the strings). */
private object Proposal {
    val label get() = if (de) "Am Computer öffnen" else "Open on your computer"
    val then get() = if (de) "Dort auf „Handy verbinden“ klicken und den Code mit der Kamera scannen."
        else "Click “Connect phone” there and scan the code with the camera."
    /** Proposal 1: one paragraph. */
    val about get() = if (de)
        "Das Handy zeigt dann sechs Ziffern – stimmen sie mit dem Browser überein, tippe auf „Verbinden“. " +
            "Danach gleichen sich geplante Touren, importierte GPX-Tracks und Favoriten verschlüsselt ab, solange OnPath offen ist. " +
            "Aufgezeichnete Touren bleiben nur auf dem Handy."
    else "Your phone then shows six digits – if they match the browser, tap “Connect”. " +
        "After that, planned tours, imported GPX tracks and favourites sync, encrypted, while OnPath is open. " +
        "Recorded tours stay on the phone only."
    /** Proposal 2: four fact lines. */
    val facts: List<Pair<ImageVector, String>> get() = if (de) listOf(
        Icons.Outlined.Pin to "Handy und Browser zeigen dieselben sechs Ziffern – erst „Verbinden“ verbindet.",
        Icons.Outlined.Sync to "Geplante Touren, GPX-Tracks und Favoriten gleichen sich ab, verschlüsselt.",
        Icons.Outlined.Lock to "Aufgezeichnete Touren bleiben nur auf dem Handy.",
        Icons.Outlined.Devices to "Ein zweiter Browser kommt dazu, nichts wird ersetzt. Trennen geht jederzeit hier.",
    ) else listOf(
        Icons.Outlined.Pin to "Phone and browser show the same six digits – only “Connect” pairs them.",
        Icons.Outlined.Sync to "Planned tours, GPX tracks and favourites sync, encrypted.",
        Icons.Outlined.Lock to "Recorded tours stay on the phone only.",
        Icons.Outlined.Devices to "A second browser joins in, nothing is replaced. Unpair here any time.",
    )
}

/** The window's frame as SettingsScreen draws it (back arrow + title on the settings ground). */
@Composable
private fun Frame(content: @Composable () -> Unit) {
    OnPathTheme {
        Surface(Modifier.fillMaxSize(), color = SettingsGround) {
            Column {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {}, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                    Text(pairWindowTitle(SyncUi()), style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                    CompositionLocalProvider(LocalSectionTitle provides false) {
                        Section(SettingsPage.SYNC.title) { content() }
                    }
                }
            }
        }
    }
}

/** The address as people type it, big ([SyncStatusText.plannerHost] = PlanLinks.HOST – the one place). */
@Composable
private fun Address(big: Boolean) {
    Text(SyncStatusText.plannerHost,
        style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
}

@Composable
private fun CameraButton() =
    Button(onClick = {}, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.sync_open_camera)) }

/** Proposal 1: compact – the address, the hint, Kamera öffnen, one paragraph, the fallback line. */
@Composable
internal fun PairProposal1() = Frame {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(Proposal.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Address(big = false)
        Text(Proposal.then, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.size(2.dp))
        CameraButton()
        Spacer(Modifier.size(2.dp))
        Text(Proposal.about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(str(Res.string.sync_window_fallback), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Proposal 2: the address as a tonal block on top, the hint + Kamera öffnen, four short fact lines with signs. */
@Composable
internal fun PairProposal2() = Frame {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().background(OnPathColors.PaperDim, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Proposal.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(4.dp))
            Address(big = true)
        }
        Text(Proposal.then, style = MaterialTheme.typography.bodyMedium)
        CameraButton()
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        for ((icon, line) in Proposal.facts) Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = OnPathColors.Green, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(line, style = MaterialTheme.typography.bodyMedium)
        }
        Text(str(Res.string.sync_window_fallback), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

abstract class PairProposalShots(private val locale: Locale, fontScale: Float) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)

    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    @Test fun proposal1() = paparazzi.snapshot { PairProposal1() }
    @Test fun proposal2() = paparazzi.snapshot { PairProposal2() }
}

class PairProposalGermanTest : PairProposalShots(Locale.GERMANY, 1.0f)
class PairProposalGermanLargeFontTest : PairProposalShots(Locale.GERMANY, 1.3f)
class PairProposalGermanLargestFontTest : PairProposalShots(Locale.GERMANY, 2.0f)
class PairProposalEnglishTest : PairProposalShots(Locale.UK, 1.0f)
