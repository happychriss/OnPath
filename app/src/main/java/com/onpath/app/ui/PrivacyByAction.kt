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
 * Settings → Privacy by what the user does (owner „so bauen“): two sentences, then „Automatically“ and
 * „Only when you start it“, one row per activity (title + what leaves, to whom); a tap opens only what the row does not
 * say (to whom exactly, server place, when, storage time). Below: device backup, IP
 * address and time, the full notice on the website. Checked against the code's network calls: CellApi (map server),
 * RoutingDataLoader / SegmentDownloader / Rd5PartStore (our server), AppUpdater (GitHub, not in the Play build),
 * SuggestFetch (map server), OnlineSearch (Photon) + NominatimProvider (fallback), SharedPlace / ShortLinkResolver + AndroidPlaceGeocoder, plansync/HttpMailbox, live/HttpLiveBox,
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
            Text(str(Res.string.settings_privacy_own_backup), style = MaterialTheme.typography.bodyMedium)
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
        a.details.split("\n").forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** One activity of the user: [summary] says what leaves and to whom; [details] only what the summary does not (one paragraph per line). */
data class PrivacyAction(val title: String, val summary: String, val automatic: Boolean, val details: String)

/** In the app's language (strings_settings.xml); checked against the code, see [PrivacySection]. */
val PRIVACY_ACTIONS: List<PrivacyAction> get() = listOfNotNull(
    // cells/CellApi: the map areas around a point, the own position, a route corridor; region packages and newer versions
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_maps), Txt.s(Res.string.settings_privacy_act_maps_sum), true,
        Txt.s(Res.string.settings_privacy_det_maps)),
    // data/RoutingDataLoader → SegmentDownloader / Rd5PartStore: rd5 tiles from our server (web/host/src/segments.js), with the maps;
    // plansync/SyncRouting: a HEAD check for newer tiles when a synced plan opens
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_routing), Txt.s(Res.string.settings_privacy_act_routing_sum), true,
        Txt.s(Res.string.settings_privacy_det_routing)),
    // update/AppUpdater (api.github.com, AppUpdates: once a day) – the Play build (A-003) has no own updater: no row there
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_update), Txt.s(Res.string.settings_privacy_act_update_sum), true,
        Txt.s(Res.string.settings_privacy_det_update)).takeIf { com.onpath.app.BuildConfig.SELF_UPDATE },
    // search/OnlineSearch → photon.komoot.io; a submitted search when Photon is silent → NominatimProvider (nominatim.openstreetmap.org)
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_search), Txt.s(Res.string.settings_privacy_act_search_sum), false,
        Txt.s(Res.string.settings_privacy_det_search)),
    // plansync/HttpMailbox (only when paired): PlanSync.start / changed, SyncPoll (15 s on My tours / Browser sync, 30 s elsewhere while on screen, on open, pull)
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_sync), Txt.s(Res.string.settings_privacy_act_sync_sum), false,
        Txt.s(Res.string.settings_privacy_det_sync)),
    // live/LiveUploader → HttpLiveBox: the head (LiveItem: fix, numbers, battery, name), the track, the followed route
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_live), Txt.s(Res.string.settings_privacy_act_live_sum), false,
        Txt.s(Res.string.settings_privacy_det_live)),
    // a shared place (A-020): search/ShortLinkResolver (redirects only), offline index, Photon, last AndroidPlaceGeocoder
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_shared), Txt.s(Res.string.settings_privacy_act_shared_sum), false,
        Txt.s(Res.string.settings_privacy_det_shared)),
    // link-outs: Google Maps ↗ on a place, a place's website / Wikipedia
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_link), Txt.s(Res.string.settings_privacy_act_link_sum), false,
        Txt.s(Res.string.settings_privacy_det_link)),
    // debug/Diagnostics export: problem log, event log, app state (AppDiagnostics: location, plan)
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_diag), Txt.s(Res.string.settings_privacy_act_diag_sum), false,
        Txt.s(Res.string.settings_privacy_det_diag)),
)
