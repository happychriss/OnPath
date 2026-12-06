package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.plansync.BrowserLink
import com.onpath.app.plansync.PlanSync
import com.onpath.strings.*
import kotlinx.coroutines.delay
import com.onpath.app.plansync.SyncState
import com.onpath.app.plansync.SyncProblem

/** Settings → Browser sync (plan sync with the web planner, A-007): what the page shows. */
data class SyncUi(
    val paired: Boolean = false,
    /** The browser's name ("Chrome on Linux"); null = it has not said it yet. */
    val peer: String? = null,
    val lastOkMs: Long = 0,
    val problem: SyncProblem? = null,
    /** A scanned pairing code waits for Pair / Cancel: its six check digits ("395 514"). */
    val askCheck: String? = null,
    /** Pair was tapped for another browser while paired (A-017) and its one write runs: a spinner instead of the buttons. */
    val joining: Boolean = false,
    /** Paired: a browser at the other end? [BrowserLink.UNPAIRED] = unpaired in the browser (grey line, pair again). */
    val browser: BrowserLink = BrowserLink.CONNECTED,
    /** A tour is recording: the routes sync after it (grey line; the pairing handshake ran). */
    val afterTour: Boolean = false,
    /** When the pairing was made (ms; 0 = unknown): "Verbunden seit 3 Tagen" ([SyncStatusText.since]). */
    val sinceMs: Long = 0,
) {
    /** Paired here, but the browser unpaired itself (owner 2026-10-31): not "connected", a grey line, the camera again. */
    val unpairedInBrowser: Boolean get() = paired && browser == BrowserLink.UNPAIRED

    /** Paired, the scanned browser has not said hello yet (field bug 2026-10-31): grey "Waiting for the browser …". */
    val waiting: Boolean get() = paired && browser == BrowserLink.WAITING

    companion object {
        fun of(s: SyncState, askCheck: String?, joining: Boolean = false) =
            SyncUi(s.paired, s.peer, s.lastOkMs, s.problem, askCheck, joining = joining && askCheck != null, browser = s.browser,
                afterTour = s.paired && s.afterTour, sinceMs = if (s.paired) s.sinceMs else 0)
    }
}

/** How a tapped Pair ended on the phone. */
enum class PairResult {
    /** The first pairing was stored. */
    PAIRED,
    /** Another browser joined this phone's mailbox (A-017). */
    JOINED,
    /** The scanned code is the browser this phone is paired with already (no question was asked). */
    ALREADY,
    /** The pairing could not be stored (the page shows the storage problem). */
    NOT_STORED,
    /** Joining failed: offline, code used / ended, refused – a red line on the pairing step. */
    JOIN_FAILED,
}

/**
 * Where the app goes after Pair / Unpair (owner 2026-10-30: unpairing as simple as pairing): a pairing made (first
 * browser or another one) or ended → straight back to the Plan screen (Settings and My routes closed) with its strip and
 * OK at the top of the map, until OK; anything else stays where it is, without a strip. Started from the row in Meine Touren
 * (Chriss 2026-11-30 21:15) and that page still open: back there, where the tours arrive.
 */
object PairLanding {
    data class Screens(val settingsOpen: Boolean, val settingsPage: SettingsPage?, val routesOpen: Boolean, val note: SyncNote?)

    fun after(result: PairResult, now: Screens, fromRoutes: Boolean = false): Screens = when (result) {
        PairResult.PAIRED, PairResult.JOINED -> land(SyncNote.PAIRED, fromRoutes && now.routesOpen)
        else -> now.copy(note = null)
    }

    /**
     * Unpair ended with the mailbox's [status] ([PlanSync.unpair]): ended (200) or gone already (404 / 410) → Plan +
     * "Unpaired. …"; not reached (offline, other answers – unpaired on the phone anyway) → Plan + the sentence to
     * unpair the browser too; not stored here (-2) → stay on Browser sync (its red line), no strip.
     */
    fun afterUnpair(status: Int, now: Screens, fromRoutes: Boolean = false): Screens = when (status) {
        200, 404, 410 -> land(SyncNote.UNPAIRED, fromRoutes && now.routesOpen)
        UNPAIR_NOT_STORED -> now.copy(note = null)
        else -> land(SyncNote.UNPAIRED_OFFLINE, fromRoutes && now.routesOpen)
    }

    /** [PlanSync.unpair]'s status when the phone could not forget the pairing (storage). */
    const val UNPAIR_NOT_STORED = -2

    private fun land(note: SyncNote, inRoutes: Boolean) = Screens(settingsOpen = false, settingsPage = null, routesOpen = inRoutes, note = note)
}

/** The text of a [SyncNote] strip. */
fun syncNoteText(note: SyncNote): String = Txt.s(when (note) {
    SyncNote.PAIRED -> Res.string.sync_paired_plan
    SyncNote.UNPAIRED -> Res.string.sync_unpaired_plan
    SyncNote.UNPAIRED_OFFLINE -> Res.string.sync_unpaired_plan_offline
})

/**
 * A pairing just made or ended, at the top of the Plan map (owner 2026-10-30): what it means + OK – a HINWEIS box
 * ("Paired." + what it means). Stays until OK (never by itself); the map below stays usable.
 */
@Composable
fun syncNoteMessage(note: SyncNote, onOk: () -> Unit): Message {
    val (title, detail) = Messages.split(syncNoteText(note))
    return Message(MessageKind.HINWEIS, title, detail, listOf(MessageButton(str(Res.string.common_ok), onOk)))
}

/** The phone's camera reads the pairing code; the `#pair=` link comes back through PlanLinks. Pure, unit-tested. */
object PairEntry {
    /** `MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA`: the camera app in photo mode (Google / Samsung read QR codes there). */
    const val CAMERA_ACTION = "android.media.action.STILL_IMAGE_CAMERA"

    /**
     * Opens the camera through [start] (startActivity of [CAMERA_ACTION]); no camera app (it throws) → [fallback].
     * True = the camera opened.
     */
    fun openCamera(start: (action: String) -> Unit, fallback: (Exception) -> Unit): Boolean = try {
        start(CAMERA_ACTION); true
    } catch (e: Exception) {
        // expected on phones without a camera app (ActivityNotFoundException) – the caller logs it and falls back
        fallback(e); false
    }
}

class SyncCallbacks(
    val onOpenCamera: () -> Unit = {},
    val onPair: () -> Unit = {},
    val onCancelPair: () -> Unit = {},
    /** After the question (it can lose something: the browser stops getting the routes). */
    val onUnpair: () -> Unit = {},
)

/** Why the browser sync needs a look (owner 2026-10-30): only what needs the user – never plain offline. */
enum class SyncAttention { FULL, REFUSED, STORAGE, ENDED, STALE }

/** The rule for the amber browser row in Meine Touren (Chriss 2026-11-30; before that the dot on ☰) and its reason. */
object SyncTrouble {
    /** Paired and online, passes run, but none ended well for this long: worth a look. */
    const val STALE_MS = 6 * 3_600_000L

    /**
     * Mailbox full, server refused, sync files not written, the pairing ended in the
     * browser (until Browser sync is opened), or paired and online with no good pass for > [STALE_MS]: the last pass
     * (not offline) ended more than that after the last good one (or the pairing). No pass meanwhile – the app in
     * the background, a tour – is no reason. Never for offline, never when not paired (apart from "ended").
     */
    fun attention(s: SyncState): SyncAttention? {
        if (!s.paired) return if (s.ended) SyncAttention.ENDED else null
        return when (val p = s.problem) {
            SyncProblem.Offline -> null
            is SyncProblem.Refused -> if (p.status == 507) SyncAttention.FULL else SyncAttention.REFUSED
            SyncProblem.Storage -> SyncAttention.STORAGE
            else -> if (s.checkedMs - maxOf(s.lastOkMs, s.sinceMs) > STALE_MS) SyncAttention.STALE else null
        }
    }

    fun reason(a: SyncAttention): String = Txt.s(when (a) {
        SyncAttention.FULL -> Res.string.sync_menu_full
        SyncAttention.REFUSED -> Res.string.sync_menu_refused
        SyncAttention.STORAGE -> Res.string.sync_menu_storage
        SyncAttention.ENDED -> Res.string.sync_menu_ended
        SyncAttention.STALE -> Res.string.sync_menu_stale
    })
}

private fun peerLine(ui: SyncUi) = ui.peer?.let { Txt.s(Res.string.sync_paired_with, it) } ?: Txt.s(Res.string.sync_paired_browser)

/** The status line of the last pass: grey (offline), amber ⚠ (server refused, newer app, not saved), red (storage). */
fun syncProblemText(p: SyncProblem): Pair<String, NoticeKind?> = when (p) {
    SyncProblem.Offline -> Txt.s(Res.string.sync_offline) to NoticeKind.INFO
    is SyncProblem.Refused -> (if (p.status == 507) Txt.s(Res.string.sync_full)
        else Txt.s(Res.string.sync_refused, "HTTP ${p.status}" + (p.error?.let { " – $it" } ?: ""))) to null
    is SyncProblem.NewerApp -> Txt.p(Res.plurals.sync_newer_app, p.count, p.count) to null
    is SyncProblem.NotSaved -> Txt.p(Res.plurals.sync_not_saved, p.count, p.count) to null
    SyncProblem.Storage -> Txt.s(Res.string.sync_storage) to NoticeKind.ERROR
    is SyncProblem.Stuck -> Txt.p(Res.plurals.sync_stuck, p.count, p.count) to null
}

/** When the last good pass was: "just now", "5 min ago", then "today 18:40" / "yesterday 09:12" / "21 Oct 18:40". */
fun syncAgo(lastMs: Long, now: Long): String {
    val min = (now - lastMs).coerceAtLeast(0) / 60_000
    return when {
        min < 1 -> Txt.s(Res.string.sync_ago_now)
        min < 60 -> Txt.s(Res.string.sync_ago_min, min.toInt())
        else -> SettingsSummary.whenText(lastMs, now)
    }
}

/**
 * The paired status block on Browser sync (owner 2026-11-07: "wie lange man mit dem Browser verbunden ist"): since when
 * ("seit heute 09:12", "seit gestern 09:12", "seit 3 Tagen") and the last good pass as a clock time ("10:12",
 * "gestern 09:12", "21. Okt. 18:40"). Calendar days in [zone]. Pure, unit-tested.
 */
object SyncStatusText {
    sealed interface Since {
        data class Today(val time: String) : Since
        data class Yesterday(val time: String) : Since
        data class Days(val days: Int) : Since
    }

    /** Null = unknown (0) or not paired. A pairing time after [now] (clock moved) counts as today. */
    fun since(sinceMs: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Since? {
        if (sinceMs <= 0) return null
        val z = zone.toZoneId()
        val then = java.time.Instant.ofEpochMilli(sinceMs).atZone(z)
        val days = java.time.temporal.ChronoUnit.DAYS.between(then.toLocalDate(), java.time.Instant.ofEpochMilli(now).atZone(z).toLocalDate())
        val time = "%02d:%02d".format(java.util.Locale.ROOT, then.hour, then.minute)
        return when {
            days <= 0 -> Since.Today(time)
            days == 1L -> Since.Yesterday(time)
            else -> Since.Days(days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }

    fun sinceText(s: Since): String = when (s) {
        is Since.Today -> Txt.s(Res.string.sync_since_today, s.time)
        is Since.Yesterday -> Txt.s(Res.string.sync_since_yesterday, s.time)
        is Since.Days -> Txt.p(Res.plurals.sync_since_days, s.days, s.days)
    }

    /** "10:12" today, else "gestern 09:12" / "21. Okt. 18:40" ([SettingsSummary.whenText]); "noch nie" before the first pass. */
    fun last(lastOkMs: Long, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        if (lastOkMs <= 0) return Txt.s(Res.string.sync_last_never)
        val z = zone.toZoneId()
        val then = java.time.Instant.ofEpochMilli(lastOkMs).atZone(z)
        val sameDay = then.toLocalDate() == java.time.Instant.ofEpochMilli(now).atZone(z).toLocalDate()
        return if (sameDay) "%02d:%02d".format(java.util.Locale.ROOT, then.hour, then.minute)
        else SettingsSummary.whenText(lastOkMs, now, zone)
    }

    /** The planner's address as people type it ("plan.onpath.earth"). */
    val plannerHost: String get() = com.onpath.app.routing.PlanLinks.HOST
}

/**
 * Settings → Browser sync. No "Sync now" (owner 2026-10-30: automatic like WhatsApp Web – the app syncs about every
 * 15 s while it is open, plansync/SyncPoll); the status line "Last synced: 1 min ago" moves on by itself.
 */
@Composable
fun SyncSection(ui: SyncUi, cb: SyncCallbacks, now: Long = System.currentTimeMillis()) {
    var askUnpair by remember { mutableStateOf(false) }
    // the relative time moves on while the page is open ([now] + the time since; screenshots keep [now])
    val shownNow by produceState(now, now) {
        val start = System.currentTimeMillis()
        while (true) { delay(AGO_TICK_MS); value = now + (System.currentTimeMillis() - start) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(SettingsPage.SYNC.title) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    ui.askCheck != null -> {
                        // a scanned pairing code: the check digits, then Pair / Cancel (nothing is stored before Pair)
                        Text(str(Res.string.sync_ask_title), style = MaterialTheme.typography.titleMedium)
                        Text(str(Res.string.sync_ask_check, ui.askCheck), style = MaterialTheme.typography.bodyLarge)
                        if (ui.joining) {
                            // another browser is being sent into this phone's mailbox (A-017): one write, then "Paired – …"
                            Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = cb.onPair, Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.sync_pair)) }
                            TextButton(onClick = cb.onCancelPair, Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.common_cancel)) }
                        }
                    }
                    !ui.paired -> PairSteps(cb.onOpenCamera)
                    ui.unpairedInBrowser -> {
                        // the browser unpaired itself (owner 2026-10-31): a grey line, pair again (a scanned code joins this
                        // phone's mailbox, A-017), and the normal Unpair – no "Last synced" (no browser at the other end)
                        SyncStatusLine(str(Res.string.sync_menu_unpaired_browser) to NoticeKind.INFO)
                        PairSteps(cb.onOpenCamera)
                        ui.problem?.takeIf { it != SyncProblem.Offline }?.let { p -> SyncStatusLine(syncProblemText(p)) }
                        UnpairButton { askUnpair = true }
                    }
                    else -> {
                        // the status block (owner 2026-11-07): with whom, since when, last pass, the planner – then Trennen
                        Text(peerLine(ui), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        SyncStatusText.since(ui.sinceMs, shownNow)?.let {
                            Text(SyncStatusText.sinceText(it), style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // ANZEIGE lines while the state holds (field bug 2026-10-31): the browser not seen yet; a tour defers the routes
                        if (ui.waiting) SyncStatusLine(str(Res.string.sync_waiting_browser) to NoticeKind.INFO)
                        if (ui.afterTour) SyncStatusLine(str(Res.string.sync_during_tour) to NoticeKind.INFO)
                        ui.problem?.let { p -> SyncStatusLine(syncProblemText(p)) }
                    }
                }
            }
            if (ui.askCheck == null && ui.paired && !ui.unpairedInBrowser) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SyncInfoRow(str(Res.string.sync_last_label), SyncStatusText.last(ui.lastOkMs, shownNow))
                SyncInfoRow(str(Res.string.sync_planner_label), SyncStatusText.plannerHost)
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { UnpairButton { askUnpair = true } }
            }
        }
        if (ui.askCheck == null && !ui.paired) PairInfoBox()
    }
    if (askUnpair) AlertDialog(
        onDismissRequest = { askUnpair = false },
        title = { Text(str(Res.string.sync_unpair_title)) },
        text = { DialogText(str(Res.string.sync_unpair_text)) },
        confirmButton = { TextButton(onClick = { askUnpair = false; cb.onUnpair() }, Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.sync_unpair)) } },
        dismissButton = { TextButton(onClick = { askUnpair = false }, Modifier.heightIn(min = 48.dp)) { Text(str(Res.string.common_cancel)) } },
    )
}

private const val AGO_TICK_MS = 20_000L

/**
 * Not paired (and unpaired in the browser): three numbered steps (owner 2026-12-06 13:12, „Kurz, Knopfname berichtigt“,
 * picture verbinden-vorschlag-3) – the planner's address large, its header button by name, Kamera öffnen under step 3.
 */
@Composable
private fun PairSteps(onOpenCamera: () -> Unit) {
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        PairStep(1, str(Res.string.sync_step_open)) {
            // the address as people type it: PlanLinks.HOST via SyncStatusText.plannerHost (the one place)
            Text(SyncStatusText.plannerHost, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
        }
        // the planner's button, by the same words as the planner (web_to_phone; PairWindowTextTest keeps them equal)
        PairStep(2, str(Res.string.sync_step_planner, str(Res.string.sync_planner_to_phone)))
        PairStep(3, str(Res.string.sync_step_scan)) {
            Button(onClick = onOpenCamera, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(str(Res.string.sync_open_camera)) }
        }
    }
}

/** One step: a filled green circle with the number, the text beside it, [below] under the text. */
@Composable
private fun PairStep(n: Int, text: String, below: @Composable () -> Unit = {}) {
    val number = MaterialTheme.typography.titleSmall
    // 28 dp, larger with the font (2× = 44 dp) so the number is never cut
    val circle = maxOf(28.dp, with(androidx.compose.ui.platform.LocalDensity.current) { number.lineHeight.toDp() } + 4.dp)
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(circle).background(OnPathColors.Green, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = number, color = OnPathColors.CardPaper)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            below()
        }
    }
}

/** „Deine Daten gehören dir“ under the steps: quieter (the sage ground), a shield + heading, two points. */
@Composable
private fun PairInfoBox() {
    Column(Modifier.fillMaxWidth().background(OnPathColors.PaperDim, OnPathShapes.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Shield, null, tint = OnPathColors.Green, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(str(Res.string.sync_info_title), style = MaterialTheme.typography.titleSmall, color = OnPathColors.Green)
        }
        for ((icon, line) in listOf(Icons.Outlined.Pin to Res.string.sync_info_check, Icons.Outlined.Lock to Res.string.sync_info_encrypted)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp).size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(str(line), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A value row like the settings pages' (title left, the value in Walnuss right) – information only, no tap. */
@Composable
private fun SyncInfoRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
    }
}

/** "Trennen": neutral (owner 2026-11-07 – no red, it loses nothing: the plans stay), outlined Walnuss; asks first. */
@Composable
private fun UnpairButton(onClick: () -> Unit) =
    OutlinedButton(onClick = onClick, Modifier.heightIn(min = 48.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, OnPathColors.Green),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.Green)) {
        Text(str(Res.string.sync_unpair))
    }

/** Grey ⓘ (INFO), amber ⚠ (null = WARNING) or red ⚠ (ERROR) – the Messages rules (CLAUDE.md). */
@Composable
private fun SyncStatusLine(line: Pair<String, NoticeKind?>) {
    val (text, kind) = line
    val colour = when (kind) {
        NoticeKind.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
        NoticeKind.ERROR -> OnPathColors.Error
        null -> OnPathColors.Warn
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (kind == NoticeKind.INFO) Icons.Outlined.Info else Icons.Outlined.Warning, null, tint = colour, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = colour)
    }
}
