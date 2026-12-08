package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.domain.RoutesTab
import com.onpath.app.plansync.BrowserLink
import com.onpath.app.plansync.SyncProblem
import com.onpath.app.plansync.SyncState
import com.onpath.strings.*
import kotlinx.coroutines.delay

/**
 * The browser in Meine Touren → Geplant (Chriss 2026-11-30 14:09, picture V1; F-PLAN-28): the first row of the list, it
 * scrolls away with it. Not connected: the light green card „Am Computer planen · Browser verbinden“. Connected: a quiet
 * row. A problem that once made the amber dot on ☰ ([SyncTrouble.attention]): the same row in amber with its reason. A tap
 * opens the pairing window; its card in Settings stays. Never in Gemacht: import and sync only bring planned tours.
 * Paired (Chriss 2026-12-06, „Ja, so, vor dem Release“): a ⟳ beside › syncs now – what pull to refresh does ([sync]); grey
 * while offline or while the server asked for quiet, on during a tour (the half pass). Changes of the phone not in the
 * mailbox yet: the line says how many („1 Änderung noch nicht im Browser“).
 */
data class BrowserRowUi(val kind: Kind, val title: String, val line: String?, val sync: Sync = Sync.NONE) {
    enum class Kind { OFFER, CONNECTED, PROBLEM }
    /** The ⟳: none (not paired), on, or grey – offline (TalkBack says sync_offline, captain 2026-12-06) or the server's quiet; a tap could not reach it. */
    enum class Sync { NONE, ON, OFFLINE, QUIET }

    companion object {
        fun shows(tab: RoutesTab) = tab == RoutesTab.PLANNED

        /** [quiet] = the server asked for quiet ([com.onpath.app.ui.sync.SyncDriver.quiet]): the ⟳ is grey. */
        fun of(s: SyncState, now: Long, arriving: Boolean = false, quiet: Boolean = false): BrowserRowUi {
            val sync = when {
                !s.paired -> Sync.NONE
                s.problem == SyncProblem.Offline -> Sync.OFFLINE
                quiet -> Sync.QUIET
                else -> Sync.ON
            }
            SyncTrouble.attention(s)?.let { return BrowserRowUi(Kind.PROBLEM, Txt.s(Res.string.sync_menu_paired), SyncTrouble.reason(it), sync) }
            if (!s.paired || s.browser == BrowserLink.UNPAIRED)
                return BrowserRowUi(Kind.OFFER, Txt.s(Res.string.routes_browser_plan), Txt.s(Res.string.routes_browser_connect))
            // not seen yet: never „connected“ before its hello
            if (s.browser == BrowserLink.WAITING)
                return BrowserRowUi(Kind.CONNECTED, Txt.s(Res.string.sync_menu_paired), Txt.s(Res.string.sync_waiting_browser), sync)
            return BrowserRowUi(Kind.CONNECTED, Txt.s(Res.string.routes_browser_connected), when {
                s.afterTour -> Txt.s(Res.string.sync_during_tour)
                arriving -> Txt.s(Res.string.sync_plans_coming)
                s.unsent > 0 -> Txt.p(Res.plurals.sync_unsent, s.unsent, s.unsent)
                s.lastOkMs > 0 -> Txt.s(Res.string.sync_menu_synced, syncAgo(s.lastOkMs, now))
                else -> null
            }, sync)
        }
    }
}

/** The sync state and what a tap does; null = no browser row (screenshots of other things). [now] fixed = screenshots. */
class BrowserEntry(val state: SyncState, val now: Long? = null, val landed: SyncNote? = null, val onLanded: () -> Unit = {},
    /** Just paired, the browser's plans not here yet (captain 2026-12-03, variant B): „Geplante Touren werden geladen …“ beside the ring. */
    val arriving: Boolean = false,
    /** The server asked for quiet: the ⟳ is grey. */
    val quiet: Boolean = false,
    /** The ⟳: what pull to refresh does ([com.onpath.app.ui.sync.SyncDriver.pull]). */
    val onSync: () -> Unit = {}, val onOpen: () -> Unit)

val LocalBrowserEntry = compositionLocalOf<BrowserEntry?> { null }

/**
 * The app's entry: a tap opens the pairing window over Meine Touren. After pairing or disconnecting back here (Chriss
 * 2026-11-30 21:15): everything shows – Geplant, no filter that could hide a new tour – and the spinner waits for the first.
 */
@Composable
fun browserEntry(vm: AppViewModel) = BrowserEntry(vm.sync.state.collectAsState().value, landed = vm.pairing.landed,
    onLanded = { if (vm.pairing.landed == SyncNote.PAIRED) vm.syncDriver.awaitFirst(); vm.pairing.landedShown() },
    arriving = vm.syncDriver.awaitingTours, quiet = vm.syncDriver.quiet(), onSync = vm.syncDriver::pull, onOpen = vm.pairing::openFromRoutes)

/** Just back in Meine Touren after pairing: [show] the whole list. */
@Composable
fun BrowserLanded(show: () -> Unit) {
    val e = LocalBrowserEntry.current ?: return
    LaunchedEffect(e.landed) { if (e.landed != null) { show(); e.onLanded() } }
}

/**
 * The row for [tab], nothing where it does not show. [busy] = the pass after pairing (or a pull / the ⟳) runs: its one sign
 * turns in the row in place of the ⟳ (captain 2026-12-02, variant A: it moves nothing and covers nothing – the pull's ring
 * covered the row and the first tour).
 */
@Composable
fun BrowserRow(tab: RoutesTab, modifier: Modifier = Modifier, busy: Boolean = false) {
    val e = LocalBrowserEntry.current?.takeIf { BrowserRowUi.shows(tab) } ?: return
    // „vor 3 min“ moves on while the list is open
    val now by produceState(e.now ?: System.currentTimeMillis(), e.now, e.state) {
        while (e.now == null) { value = System.currentTimeMillis(); delay(30_000) }
    }
    val ui = BrowserRowUi.of(e.state, now, e.arriving, e.quiet)
    if (ui.kind == BrowserRowUi.Kind.OFFER) Offer(ui, e.onOpen, modifier) else State(ui, e.onOpen, e.onSync, modifier, busy, still = e.now != null)
}

/** Turning; in a picture ([still], Paparazzi draws an indeterminate ring as a dot) a ring a third full, so it can be judged. */
@Composable
private fun Spinner(sizeDp: Int, still: Boolean) = if (still)
    androidx.compose.material3.CircularProgressIndicator({ 0.33f }, Modifier.size(sizeDp.dp), strokeWidth = 2.5.dp)
    else androidx.compose.material3.CircularProgressIndicator(Modifier.size(sizeDp.dp), strokeWidth = 2.5.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Offer(ui: BrowserRowUi, onOpen: () -> Unit, modifier: Modifier) =
    Surface(onClick = onOpen, shape = OnPathShapes.Card, color = OnPathColors.GreenLight, modifier = modifier.fillMaxWidth()) {
        // a large font: the action goes under the words, aligned with them
        FlowRow(Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(OnPathColors.Paper, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.DesktopWindows, null, tint = OnPathColors.Green, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(ui.title, style = MaterialTheme.typography.titleSmall, color = OnPathColors.Ink)
            }
            Box(Modifier.heightIn(min = 48.dp).padding(start = 4.dp), contentAlignment = Alignment.Center) {
                Text(ui.line.orEmpty(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = OnPathColors.Green)
            }
        }
    }

@Composable
private fun State(ui: BrowserRowUi, onOpen: () -> Unit, onSync: () -> Unit, modifier: Modifier, busy: Boolean, still: Boolean) {
    val problem = ui.kind == BrowserRowUi.Kind.PROBLEM
    val colour = if (problem) OnPathColors.Warn else OnPathColors.Green
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onOpen).padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(if (problem) Icons.Outlined.WarningAmber else Icons.Outlined.Computer, null, tint = colour, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ui.title, style = MaterialTheme.typography.labelLarge, color = OnPathColors.Ink)
            ui.line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colour) }
        }
        val turning = heldForOneTurn(busy) && com.onpath.app.ui.progress.WaitMotion.othersMove()
        // the ⟳ (Chriss 2026-12-06): its own 48 dp target beside ›, the rest of the row opens the window; while a pass runs its ring
        val arrow = @Composable { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (ui.sync == BrowserRowUi.Sync.NONE) {
            if (turning) Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { Spinner(20, still) } else arrow()
            return@Row
        }
        if (turning) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Spinner(20, still) }
        // greyed 38 % when a tap could not reach the server (ui-style: buttons that cannot be used)
        else IconButton(onClick = onSync, enabled = ui.sync == BrowserRowUi.Sync.ON, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Sync, str(if (ui.sync == BrowserRowUi.Sync.OFFLINE) Res.string.sync_offline else Res.string.sync_now), modifier = Modifier.size(22.dp),
                tint = if (ui.sync == BrowserRowUi.Sync.ON) colour else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
        }
        arrow()
    }
}
