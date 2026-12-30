package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.data.AppSettings
import com.onpath.app.routing.Activity
import com.onpath.app.routing.MarkedTrails
import com.onpath.app.routing.WayChoice
import com.onpath.app.time.Pace
import com.onpath.app.time.TimeEstimate
import com.onpath.app.time.TourTimes
import com.onpath.strings.*

/**
 * Settings → "Your pace" (docs/design/time-estimate.md R11–R14, five levels): one level for hiking and one
 * for cycling, a factor on the times only (the route stays the same). Under each level what it means: hiking from the
 * DIN 33466 rule (Average = 4 km/h · 300 m up per hour), cycling from the bike model of [activity] (the current one;
 * a trekking bike while hiking). Every plan and every tour starts from it; during a tour the arrival adapts to today's
 * pace (learning per tour only – nothing is carried to the next tour). The two rows only (owner: no intro, no note).
 */
@Composable
internal fun PaceSection(settings: AppSettings, onChange: (AppSettings) -> Unit, activity: Activity = Activity.HIKE) {
    val bike = if (TimeEstimate.isBike(activity)) activity else Activity.BIKE_TREKKING
    Section(SettingsPage.PACE.title) {
        PaceGroup(str(Res.string.settings_pace_hiking), Activity.HIKE, settings.hikePace) { onChange(settings.copy(hikePace = it)) }
        PaceGroup(str(Res.string.settings_pace_cycling, bike.navName), bike, settings.bikePace) { onChange(settings.copy(bikePace = it)) }
    }
}

/**
 * One activity as a value row (owner, value rows on every settings page): the chosen level and what it
 * means under the title; the sheet shows the five levels, each with its meaning ("about 4 km/h · 300 m up per hour").
 */
@Composable
private fun PaceGroup(title: String, activity: Activity, selected: Pace, onPick: (Pace) -> Unit) =
    ChoiceRow(title, selected.meaning(activity), Pace.entries.map { Choice(it, it.label, it.meaning(activity)) }, selected, onPick)

/**
 * After a tour: "On the way 4:05 (10:12–14:17) · moving 2:52 · breaks 1:13" (older tours: "Moving 2:52 · breaks 0:41")
 * and "On the route: planned 3:10 – you needed 2:52".
 */
@Composable
internal fun TourTimesText(t: TourTimes) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(t.summaryLine ?: t.movingLine, style = MaterialTheme.typography.bodyMedium)
        t.planLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/**
 * Plan → "Follow marked trails" (owner): a value row, Weniger · Standard · Mehr in its menu; stored in
 * [AppSettings.markedTrails], every routing engine follows it (routing/MarkedTrails).
 */
@Composable
internal fun MarkedTrailsRow(settings: AppSettings, onChange: (AppSettings) -> Unit, activity: Activity = Activity.HIKE) {
    val levels = listOf(AppSettings.MARKED_TRAILS_LESS, AppSettings.MARKED_TRAILS_STANDARD, AppSettings.MARKED_TRAILS_MORE)
    ChoiceRow(SettingsSummary.markedTrailsTitle(activity), null, levels.map { Choice(it, SettingsSummary.markedTrailsLabel(it)) },
        AppSettings.markedTrailsOf(settings.markedTrails), onPick = { onChange(settings.copy(markedTrails = it)) })
}

/** The open plan's „Wegwahl“ ([WayChoice]): its routing value [trails] and where a pick goes (ui/plan/PlanRouteSlice). */
data class PlanWays(val trails: Int, val onAsphalt: (Int) -> Unit = {}, val onNature: (Boolean) -> Unit = {})

/** Plan → „Wegwahl“ → asphalt and nature of the open plan (owner 2026-12-30): only the choices that do something for [activity]. */
@Composable
internal fun WayChoiceRows(ways: PlanWays, activity: Activity) {
    val levels = listOfNotNull(MarkedTrails.LESS.takeIf { WayChoice.offered(activity, WayChoice.LESS_ASPHALT) }, MarkedTrails.STANDARD,
        MarkedTrails.MORE.takeIf { WayChoice.offered(activity, WayChoice.MORE_ASPHALT) })
    // a level kept from another activity that does nothing here shows as Standard
    if (levels.size > 1) ChoiceRow(str(Res.string.settings_ways_asphalt), null, levels.map { Choice(it, SettingsSummary.markedTrailsLabel(it)) },
        WayChoice.asphalt(ways.trails).takeIf { it in levels } ?: MarkedTrails.STANDARD, onPick = ways.onAsphalt)
    if (WayChoice.offered(activity, WayChoice.NATURE))
        SwitchRow(str(Res.string.settings_ways_nature), str(Res.string.settings_ways_nature_text), WayChoice.nature(ways.trails), onChange = ways.onNature)
}
