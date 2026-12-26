package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onpath.strings.*

/**
 * Settings → Privacy by what the user does (owner 2026-12-25): per action what you do and which data that needs, short and
 * flat – nothing opens. What holds for every row (IP address, Cloudflare, backup) stands once at the end, then the full
 * notice on the website. Checked against the code's network calls, named at each row in [PRIVACY_ACTIONS]. Must not
 * contradict onpath.earth/datenschutz.
 */
@Composable
internal fun PrivacySection() {
    Section(SettingsPage.PRIVACY.title) {
        Text(str(Res.string.settings_privacy_intro), style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        SubHeader(str(Res.string.settings_privacy_yours))
        PRIVACY_ACTIONS.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
            PrivacyActionRow(a)
        }
        SubHeader(str(Res.string.settings_privacy_all))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(str(Res.string.settings_privacy_ip), style = MaterialTheme.typography.bodyMedium)
            Text(str(Res.string.settings_privacy_backup), style = MaterialTheme.typography.bodyMedium)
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
private fun PrivacyActionRow(a: PrivacyAction) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(a.title, style = MaterialTheme.typography.bodyLarge)
        Text(a.needs, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One thing the user does ([title]) and which data it needs, who gets it ([needs]). */
data class PrivacyAction(val title: String, val needs: String)

/** In the app's language (strings_settings.xml); checked against the code, see [PrivacySection]. */
val PRIVACY_ACTIONS: List<PrivacyAction> get() = listOfNotNull(
    // cells/CellApi: the map areas around a point, the own position, a route corridor; region packages, newer versions, tour
    // suggestions (SuggestFetch). data/RoutingDataLoader → SegmentDownloader / Rd5PartStore: rd5 tiles from our server
    // (web/host/src/segments.js); plansync/SyncRouting: a HEAD check for newer tiles when a synced plan opens
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_maps), Txt.s(Res.string.settings_privacy_act_maps_sum)),
    // search/OnlineSearch → photon.komoot.io, the text and the language only; a submitted search when Photon is silent → NominatimProvider (nominatim.openstreetmap.org), the same;
    // „OnPath Test“ alone asks OnPath's own search first (search/OwnSearch): the text must name it before a release does
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_search), Txt.s(Res.string.settings_privacy_act_search_sum)),
    // plansync/HttpMailbox (only when paired): PlanSync.start / changed, SyncPoll; the camera only reads the pairing QR code
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_sync), Txt.s(Res.string.settings_privacy_act_sync_sum)),
    // live/LiveUploader → HttpLiveBox: the head (LiveItem: fix, numbers, battery, name), the track, the followed route;
    // web/host/src/live.js keeps it readable for 12 hours after the end
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_live), Txt.s(Res.string.settings_privacy_act_live_sum)),
    // the share sheet: a route link (the route stands behind the #, which no server gets) or a GPX file
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_send), Txt.s(Res.string.settings_privacy_act_send_sum)),
    // a shared place (A-020): search/ShortLinkResolver (redirects only), offline index, online search, last AndroidPlaceGeocoder
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_shared), Txt.s(Res.string.settings_privacy_act_shared_sum)),
    // link-outs: Google Maps ↗ on a place, a place's website / Wikipedia
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_link), Txt.s(Res.string.settings_privacy_act_link_sum)),
    // debug/Diagnostics export: problem log, event log, app state (AppDiagnostics: location, plan)
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_diag), Txt.s(Res.string.settings_privacy_act_diag_sum)),
    // update/AppUpdater (api.github.com, AppUpdates: once a day) – the Play build (A-003) has no own updater: no row there
    PrivacyAction(Txt.s(Res.string.settings_privacy_act_update), Txt.s(Res.string.settings_privacy_act_update_sum))
        .takeIf { com.onpath.app.BuildConfig.SELF_UPDATE },
)
