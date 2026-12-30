package com.onpath.app.ui

import com.onpath.app.domain.tour.BatterySave
import com.onpath.app.recording.RecordingService
import com.onpath.strings.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.onpath.app.recording.BatteryNote
import com.onpath.app.recording.BatteryWatch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp

/** The battery question's numbers: the level now, the time still to go (null = not known), OnPath saves now. */
data class BatteryAskUi(val level: Int, val toGoS: Double?, val saving: Boolean)

/** The battery question for Navigate (owner, R-10): what [BatteryWatch] asks on this tour; null = nothing to ask. */
@Composable
fun batteryAsk(tourId: Long?): BatteryAskUi? {
    val q by BatteryWatch.question.collectAsState()
    return q?.takeIf { it.tourId == tourId }?.let { BatteryAskUi(it.level, it.toGoS, it.saving) }
}

/** The box answered. „Sparen ausschalten“ asks to unlock a locked phone first: a press in the pocket must not end the saving (Chriss 2026-12-30); without the unlock the box stays. */
internal fun answerBattery(activity: android.app.Activity?, tour: Long, saveOff: Boolean) {
    if (saveOff && activity != null) activity.unlockFirst("Sparen ausschalten", evenOnError = false) { BatteryWatch.answer(tour, saveOff = true) }
    else BatteryWatch.answer(tour, saveOff)
}

/**
 * „Akku könnte vor dem Ziel leer sein“ – a Navigate box, [Sparen ausschalten] [OK]; only [OK] when saving is off. It waits for its
 * answer; [onAnswer] true = saving off. Both are held like the bar's
 * buttons: the phone stays on in the pocket while navigating, a press there must not end the saving or take the warning away unseen (Chriss 2026-12-30).
 */
@Composable
internal fun batteryMessage(b: BatteryAskUi, onAnswer: (Boolean) -> Unit): Message =
    Message(MessageKind.FRAGE, str(Res.string.nav_battery_title), BatteryNote.text(b.level, b.toGoS, b.saving),
        listOfNotNull(MessageButton(str(Res.string.nav_battery_save_off)) { onAnswer(true) }.apply { hold = true }.takeIf { b.saving },
            MessageButton(str(Res.string.common_ok)) { onAnswer(false) }.apply { hold = true }),
        icon = Icons.Outlined.BatteryAlert, navigate = true)

/**
 * The „Akku sparen“ switch in ⚙ (Navigation page and on the way): „an“ while it holds for the running tour or waits for the
 * next one; under its name in bold „Gilt nur für die aktuelle Tour“ (owner), then the line what it does.
 */
@Composable
internal fun BatterySaveSwitch() {
    val running by RecordingService.state.collectAsState()
    val mark by BatteryWatch.saveMark.collectAsState()
    val on = BatterySave.effective(mark, running?.tourId)
    androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .toggleable(value = on, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { BatteryWatch.setSaving(it) })
        .padding(start = 16.dp, end = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.weight(1f).padding(vertical = 6.dp)) {
            androidx.compose.material3.Text(str(Res.string.settings_battery_save), style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
            androidx.compose.material3.Text(str(Res.string.settings_battery_save_tour), style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            androidx.compose.material3.Text(str(Res.string.settings_battery_save_sub), style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(12.dp))
        SettingsSwitch(on)
    }
}

/** „Akku sparen an“ in Navigate: saving holds for the running tour (owner). */
@Composable
fun batterySaving(tourId: Long?): Boolean {
    val mark by BatteryWatch.saveMark.collectAsState()
    return tourId != null && BatterySave.effective(mark, tourId)
}
