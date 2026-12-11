package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.onpath.app.data.AppSettings
import com.onpath.app.routing.Activity

/**
 * ⚙ on the way, variant V1 (Chriss 2026-11-28 10:59: „V1 ist prima, und man kann ja immer noch in die anderen
 * Einstellungen“; item 2026-11-28-settings-on-the-way): without scrolling – Akku sparen · Hinweise entlang der Route
 * (Hinweise an Abzweigungen + Warnung abseits der Route, one group since Chriss 2026-12-10) · the screen row of the tour's
 * activity only; „Handy einrichten“ on top only while something is missing. The rows are the Navigation page's own (no
 * text changed); everything else of that page – Stimme testen, Automatisch neu planen, the other activity's screen row,
 * Position auf der Route, Knöpfe während der Tour halten – stays on it, reached through „Alle Einstellungen“ ([NavigationSection]).
 */
/** The screen row ⚙ on the way shows: exactly one, the tour's activity's (on foot: keep the screen on; any bike: the bike screen). */
enum class ScreenRow { HIKE, BIKE;
    companion object { fun of(activity: Activity): ScreenRow = if (activity == Activity.HIKE) HIKE else BIKE }
}

/**
 * The activity Settings show during a tour – the same as Navigate's card: the followed route's ([navActivity]), else the
 * app's ([planActivity]), which a recording without a route was started with and which its activity switch changes too.
 */
fun tourActivity(navActivity: Activity?, planActivity: Activity): Activity = navActivity ?: planActivity

@Composable
internal fun OnTheWaySection(settings: AppSettings, onChange: (AppSettings) -> Unit, activity: Activity, onPhoneSetup: () -> Unit,
                             phoneChecks: List<com.onpath.app.setup.Check>? = null,
                             phone: com.onpath.app.setup.PhoneState = com.onpath.app.setup.PhoneState(sdk = 35)) {
    val place = SettingRows.phoneRow(phoneChecks)
    val missing = SettingRows.missing(phoneChecks).map { com.onpath.app.ui.setup.checkTitle(it, phone, row = true) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (place != SettingRows.PhoneRow.LAST) SettingsCard { PhoneSetupRow(place, missing, onPhoneSetup) }
        SettingsGroupHeader(str(Res.string.settings_group_battery))
        SettingsCard {
            BatterySaveSwitch()
        }
        // „Hinweise entlang der Route“ (Chriss 2026-12-10): junctions and the off-route warning in one group
        SettingsGroupHeader(str(Res.string.settings_group_along_route))
        SettingsCard {
            JunctionGuideRow(settings, onChange)
            SwitchRow(str(Res.string.settings_nav_offroute), null, settings.offRouteWarning) { onChange(settings.copy(offRouteWarning = it)) }
        }
        SettingsGroupHeader(str(Res.string.settings_group_screen))
        SettingsCard {
            if (ScreenRow.of(activity) == ScreenRow.HIKE) SwitchRow(str(Res.string.settings_nav_screen_on), str(Res.string.settings_nav_screen_on_sub), settings.keepScreenOn) {
                onChange(settings.copy(keepScreenOn = it))
            } else BikeScreenRow(settings, onChange)
        }
    }
}
