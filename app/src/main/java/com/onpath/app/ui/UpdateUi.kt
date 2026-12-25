package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.AppViewModel.UpdateState
import com.onpath.strings.*

/** „48 MB“; null = GitHub did not say it. */
private fun sizeOf(r: com.onpath.app.update.AppUpdater.Release): LoadAmount? = r.apkSize.takeIf { it > 0 }?.let { LoadAmount(it) }

/** „Wird geladen… 12 von 48 MB“; the size not known: percent of what the download says. */
@Composable
private fun downloadingText(s: UpdateState.Downloading): String {
    val all = sizeOf(s.release) ?: return str(Res.string.settings_upd_downloading, s.percent)
    return str(Res.string.settings_upd_downloading_mb, all.copy(got = all.known * s.percent / 100).text ?: "")
}

/** A newer version is published (Plan, no tour): the question box at the top – Later / Install. Never blocks the map. */
@Composable
fun updateMessage(version: String, onInstall: () -> Unit, onLater: () -> Unit, size: Long = 0): Message =
    Message(MessageKind.FRAGE, str(Res.string.settings_upd_banner_title, version), listOfNotNull(str(Res.string.settings_upd_kept), size.takeIf { it > 0 }?.let { LoadAmount(it).text }).joinToString(" "),
        listOf(MessageButton(str(Res.string.settings_upd_later), onLater), MessageButton(str(Res.string.settings_upd_install), onInstall)))

/**
 * After Install: the download's progress, a small white card above the plan sheet (a state – no box, no button); the
 * phone's installer follows.
 */
@Composable
fun UpdateDownloadingCard(state: UpdateState, modifier: Modifier = Modifier) {
    val s = state as? UpdateState.Downloading ?: return
    Surface(modifier.fillMaxWidth().warmShadow(OnPathShadow.LOW, OnPathShapes.Card), shape = OnPathShapes.Card, color = OnPathColors.Paper) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.SystemUpdate, null, tint = OnPathColors.Green, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(str(Res.string.settings_upd_banner_title, s.release.version), fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyLarge)
                    Text(downloadingText(s), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LinearProgressIndicator(progress = { s.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}

/**
 * The update check: installed version, state, the one button, where updates come from. [compact] (About OnPath's card,
 * owner): the version is already above it – only the state and the button.
 */
@Composable
fun UpdateSectionContent(state: UpdateState, currentVersion: String, onCheck: () -> Unit, onInstall: () -> Unit,
                         compact: Boolean = false) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!compact) Text(str(Res.string.settings_upd_installed, currentVersion), style = MaterialTheme.typography.bodyMedium)
        when (state) {
            UpdateState.Idle -> {}
            UpdateState.Checking -> Text(str(Res.string.settings_upd_checking), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            UpdateState.UpToDate -> Text(str(Res.string.settings_upd_latest), style = MaterialTheme.typography.bodySmall, color = OnPathColors.Good)
            is UpdateState.Failed -> Text(state.message, style = MaterialTheme.typography.bodySmall, color = OnPathColors.Bad)
            is UpdateState.Available, is UpdateState.Downloading -> {
                val rel = (state as? UpdateState.Available)?.release ?: (state as UpdateState.Downloading).release
                Text(str(Res.string.settings_upd_version_available, rel.version), fontWeight = FontWeight.SemiBold)
                if (rel.notes.isNotBlank()) {
                    Text(rel.notes.lines().take(12).joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state is UpdateState.Downloading) {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(downloadingText(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = OnPathShapes.Pill) {
                        Text(listOfNotNull(str(Res.string.settings_upd_download_install, rel.version), sizeOf(rel)?.text).joinToString(" · "))
                    }
                }
            }
        }
        if (state !is UpdateState.Available && state !is UpdateState.Downloading) {
            OutlinedButton(onClick = onCheck, enabled = state != UpdateState.Checking,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = OnPathShapes.Pill) {
                Text(str(Res.string.settings_upd_check))
            }
        }
        if (!compact) Text(str(Res.string.settings_upd_source),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
