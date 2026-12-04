package com.onpath.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.onpath.strings.*

/**
 * Settings → Privacy by what the user does (captain 2026-12-04, design round „Datenschutz nach Tätigkeit“): three
 * sentences, then „Automatically“ and „Only when you start it“, one row per activity (title + what leaves, to whom);
 * a tap opens today's details (the former flow rows and paragraphs, nothing left out). Below: device backup, IP
 * address and time, the full notice on the website. Checked against the code's network calls: CellApi (map server),
 * RoutingDataLoader / SegmentDownloader / Rd5PartStore (brouter.de), AppUpdater (GitHub, not in the Play build),
 * OnlineSearch (Photon), SharedPlace / ShortLinkResolver + AndroidPlaceGeocoder, plansync/HttpMailbox, live/HttpLiveBox,
 * link-outs, diagnostics share. Says the same as onpath.earth/datenschutz – keep in step.
 */
@Composable
internal fun PrivacySection(openAll: Boolean = false) {
    val actions = PRIVACY_ACTIONS
    Section(SettingsPage.PRIVACY.title) {
        Text(str(Res.string.settings_privacy_intro), style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        PrivacyGroup(str(Res.string.settings_privacy_auto), actions.filter { it.automatic }, openAll)
        PrivacyGroup(str(Res.string.settings_privacy_yours), actions.filterNot { it.automatic }, openAll)
        SubHeader(str(Res.string.settings_privacy_more))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(str(Res.string.settings_privacy_device_backup), style = MaterialTheme.typography.bodyMedium)
            Text(str(Res.string.settings_privacy_ip), style = MaterialTheme.typography.bodyMedium)
        }
        PrivacyNoticeLink()
    }
}

@Composable
private fun SubHeader(text: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, color = OnPathColors.Green,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
}

@Composable
private fun PrivacyGroup(title: String, rows: List<PrivacyAction>, openAll: Boolean) {
    if (rows.isEmpty()) return
    SubHeader(title)
    rows.forEachIndexed { i, a ->
        if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
        PrivacyActionRow(a, openAll)
    }
}

/** One activity: a list row (title, what leaves → to whom, chevron); open: the details as today. */
@Composable
private fun PrivacyActionRow(a: PrivacyAction, openAll: Boolean) {
    var open by remember { mutableStateOf(openAll) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { open = !open }
        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(a.title, style = MaterialTheme.typography.bodyLarge)
            Text(a.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        a.flows.forEach { f ->
            Column {
                Text(f.what, style = MaterialTheme.typography.bodyMedium)
                Text("→ ${f.to} · ${f.whenText}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        a.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** One thing that leaves the phone: what, to whom, when. */
data class PrivacyFlow(val what: String, val to: String, val whenText: String)

/** One activity of the user and what it sends: [flows] in detail, [notes] the longer paragraphs. */
data class PrivacyAction(val title: String, val summary: String, val automatic: Boolean,
                         val flows: List<PrivacyFlow>, val notes: List<String> = emptyList())

/** In the app's language (strings_settings.xml); service names stay as they are. */
val PRIVACY_ACTIONS: List<PrivacyAction> get() {
    val search = PrivacyFlow(Txt.s(Res.string.settings_privacy_search_what), Txt.s(Res.string.settings_privacy_search_to, "komoot"),
        Txt.s(Res.string.settings_privacy_search_when))
    return listOfNotNull(
        // cells/CellApi: the map areas around a point, the own position, a route corridor; region packages and newer versions
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_maps), Txt.s(Res.string.settings_privacy_act_maps_sum), true,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_maps_what), Txt.s(Res.string.settings_privacy_maps_to),
                Txt.s(Res.string.settings_privacy_when_maps)))),
        // data/RoutingDataLoader → SegmentDownloader / Rd5PartStore: rd5 tiles straight from brouter.de, with the maps
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_routing), Txt.s(Res.string.settings_privacy_act_routing_sum), true,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_routing_what), "brouter.de", Txt.s(Res.string.settings_privacy_when_maps)))),
        // update/AppUpdater – the Play build (A-003) has no own updater: no row there
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_update), Txt.s(Res.string.settings_privacy_act_update_sum), true,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_update_what), "GitHub", Txt.s(Res.string.settings_privacy_update_when))))
            .takeIf { com.onpath.app.BuildConfig.SELF_UPDATE },
        // search/OnlineSearch → Photon
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_search), Txt.s(Res.string.settings_privacy_act_search_sum), false,
            listOf(search)),
        // plan sync with the web planner (plansync/HttpMailbox → plan.onpath.earth/sync/v1, only when paired)
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_sync), Txt.s(Res.string.settings_privacy_act_sync_sum), false,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_sync_what), Txt.s(Res.string.settings_privacy_sync_to),
                Txt.s(Res.string.settings_privacy_sync_when))),
            listOf(Txt.s(Res.string.settings_privacy_tracks), Txt.s(Res.string.settings_privacy_sync_text))),
        // live sharing (live/HttpLiveBox → the OnPath server, only while a tour is shared)
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_live), Txt.s(Res.string.settings_privacy_act_live_sum), false,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_live_what), Txt.s(Res.string.settings_privacy_live_to),
                Txt.s(Res.string.settings_privacy_live_when))),
            listOf(Txt.s(Res.string.settings_privacy_live_text))),
        // a shared place (A-020): search/ShortLinkResolver (redirects only), Photon, last AndroidPlaceGeocoder
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_shared), Txt.s(Res.string.settings_privacy_act_shared_sum), false,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_link_what), "Google", Txt.s(Res.string.settings_privacy_link_when)),
                search,
                PrivacyFlow(Txt.s(Res.string.settings_privacy_geocoder_what), Txt.s(Res.string.settings_privacy_geocoder_to),
                    Txt.s(Res.string.settings_privacy_geocoder_when))),
            listOf(Txt.s(Res.string.settings_privacy_google))),
        // link-outs: Google Maps ↗ on a place, a place's website / Wikipedia
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_link), Txt.s(Res.string.settings_privacy_act_link_sum), false,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_tap_what), "Google Maps", Txt.s(Res.string.settings_privacy_tap_when)),
                PrivacyFlow(Txt.s(Res.string.settings_privacy_web_what), Txt.s(Res.string.settings_privacy_web_to),
                    Txt.s(Res.string.settings_privacy_web_when)))),
        PrivacyAction(Txt.s(Res.string.settings_privacy_act_diag), Txt.s(Res.string.settings_privacy_act_diag_sum), false,
            listOf(PrivacyFlow(Txt.s(Res.string.settings_privacy_diag_what), Txt.s(Res.string.settings_privacy_diag_to),
                Txt.s(Res.string.settings_privacy_diag_when)))),
    )
}
