package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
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
 * POC only (branch poc/pair-window-three-steps, Chriss 2026-12-06 09:46): the not-paired pairing window as three numbered
 * steps – open the planner, its button, scan – and below an info block „Deine Daten gehören dir“ with two points.
 * [Words.OWNER] = his words (spelling corrected), [Words.BACKED] = what the code backs. Test sources only: nothing changes
 * for users; the chosen texts move into strings_sync.xml and SyncSection afterwards.
 */

private class Words(
    val step1: String, val step2: String, val step3: String, val fallback: Boolean,
    val infoTitle: String, val info: List<Pair<ImageVector, String>>,
) {
    companion object {
        private val de get() = Locale.getDefault().language == "de"

        /** His words, spelling corrected only (DE; the EN is a plain translation for comparison). */
        val OWNER get() = if (de) Words(
            "Am Computer öffnen", "Auf „Mein Handy“ gehen", "QR-Code scannen", fallback = false,
            "Deine Daten gehören dir", listOf(
                Icons.Outlined.Pin to "Zur Sicherheit: Nummern vergleichen",
                Icons.Outlined.Lock to "Daten verschlüsselt, Daten werden auf dem Handy gespeichert",
            )) else Words(
            "Open on your computer", "Go to “My phone”", "Scan the QR code", fallback = false,
            "Your data belongs to you", listOf(
                Icons.Outlined.Pin to "For safety: compare the numbers",
                Icons.Outlined.Lock to "Data encrypted, data is stored on the phone",
            ))

        /** What the code backs (planner button „Aufs Handy“, camera app + link, key only on the devices). */
        val BACKED get() = if (de) Words(
            "Am Computer öffnen:", "Dort auf „Aufs Handy“ klicken – ein QR-Code erscheint.",
            "Den Code mit der Kamera scannen und auf den Link tippen – OnPath öffnet sich.", fallback = true,
            "Deine Daten gehören dir", listOf(
                Icons.Outlined.Pin to "Zur Sicherheit: Handy und Browser zeigen dieselben sechs Ziffern – erst dann „Verbinden“ tippen.",
                Icons.Outlined.Lock to "Verschlüsselt: Den Schlüssel haben nur dein Handy und dein Browser, der Server kann nichts lesen. Deine Touren bleiben auf dem Handy gespeichert.",
            )) else Words(
            "Open on your computer:", "Click “To phone” there – a QR code appears.",
            "Scan the code with the camera and tap the link – OnPath opens.", fallback = true,
            "Your data belongs to you", listOf(
                Icons.Outlined.Pin to "For safety: phone and browser show the same six digits – only then tap “Connect”.",
                Icons.Outlined.Lock to "Encrypted: only your phone and your browser hold the key, the server can't read anything. Your tours stay stored on the phone.",
            ))
    }
}

/** A numbered step: a filled green circle with the number, the text beside it, extra content under the text. */
@Composable
private fun Step(n: Int, text: String, below: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(28.dp).background(OnPathColors.Green, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.titleSmall, color = OnPathColors.CardPaper)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            below()
        }
    }
}

@Composable
private fun PairProposal3(w: Words) = OnPathTheme {
    Surface(Modifier.fillMaxSize(), color = SettingsGround) {
        Column {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Text(pairWindowTitle(SyncUi()), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CompositionLocalProvider(LocalSectionTitle provides false) {
                    Section(SettingsPage.SYNC.title) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Step(1, w.step1) {
                                // the address as people type it: PlanLinks.HOST via SyncStatusText.plannerHost (the one place)
                                Text(SyncStatusText.plannerHost, style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
                            }
                            Step(2, w.step2)
                            Step(3, w.step3) {
                                Button(onClick = {}, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.sync_open_camera)) }
                                if (w.fallback) Text(str(Res.string.sync_window_fallback), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    // the info block: quieter – the tonal ground, a shield sign + heading, two points
                    Column(Modifier.fillMaxWidth().background(OnPathColors.PaperDim, RoundedCornerShape(16.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Shield, null, tint = OnPathColors.Green, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(w.infoTitle, style = MaterialTheme.typography.titleSmall, color = OnPathColors.Green)
                        }
                        for ((icon, line) in w.info) Row(verticalAlignment = Alignment.Top) {
                            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp).size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

abstract class PairProposal3Shots(private val locale: Locale, config: DeviceConfig) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = config, showSystemUi = false)

    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    @Test fun owner() = paparazzi.snapshot { PairProposal3(Words.OWNER) }
    @Test fun backed() = paparazzi.snapshot { PairProposal3(Words.BACKED) }
}

class PairProposal3GermanTest : PairProposal3Shots(Locale.GERMANY, DeviceConfig.PIXEL_8)
class PairProposal3EnglishTest : PairProposal3Shots(Locale.UK, DeviceConfig.PIXEL_8)
/** A small display: 320 dp wide (840 px at 420 dpi) and the font at 1.3×. */
class PairProposal3GermanSmallTest : PairProposal3Shots(Locale.GERMANY,
    DeviceConfig.PIXEL_8.copy(screenWidth = 840, screenHeight = 1600, fontScale = 1.3f))
