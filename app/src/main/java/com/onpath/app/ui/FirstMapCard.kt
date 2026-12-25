package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellWhy

/**
 * The first map of the user's area (owner, sketch A2; „ich muss warten“ = form A): after the
 * phone setup the map for here may still be loading – then the wait window shows ([MapLoadModal], its content was this
 * card's) – or it cannot load without network: then this small ANZEIGE card on the map beside the activity button
 * (docs/design/ui-style.md) – no button, goes by itself when the map is there. While it shows, the grey offline pill,
 * the "Overview only" pill and the sign beside say nothing of their own (they would say the same).
 */
object FirstMapCard {
    sealed interface Ui {
        /** The map for here loads: the wait window shows it ([waits]). */
        data object Loading : Ui
        data object Offline : Ui
    }

    /**
     * Shows while the map for here ([CellWhy.HERE], the app opened at a position – the first start too) is not there,
     * the view has no detailed map ([viewWithoutDetail]), the phone setup is closed, in Plan, with downloads in this
     * build. Nothing when its areas wait for Wi-Fi / the mobile-data question or all failed (those boxes ask). Pure,
     * unit-tested.
     */
    fun of(
        job: CellJob?, states: Map<CellId, CellState>, sizes: Map<CellId, Long>,
        viewWithoutDetail: Boolean, setupOpen: Boolean, plan: Boolean, available: Boolean,
    ): Ui? {
        if (!plan || setupOpen || !available || !viewWithoutDetail) return null
        if (job == null || job.why != CellWhy.HERE || job.cells.isEmpty()) return null
        fun st(c: CellId): CellState = CellCards.areaState(states[c], c in sizes)
        fun ready(s: CellState) = s is CellState.Ready || s == CellState.Downloaded
        val s = job.cells.associateWith(::st)
        val open = job.cells.filter { !ready(s[it]!!) }
        if (open.isEmpty()) return null // the map is there: the card goes by itself
        val going = open.filter { s[it] !is CellState.Failed }
        if (going.isEmpty()) return null // all failed: the HINWEIS box with Try again
        // "loads when you are online" only when the phone is offline – a busy server says so in the pill (serverSide)
        if (going.all { (s[it] as? CellState.Offline)?.serverSide == false }) return Ui.Offline
        if (going.all { s[it] is CellState.WaitingForWifi || s[it] is CellState.Offline }) return null // the Wi-Fi question / note
        return Ui.Loading
    }

    /**
     * The wait window waits for [job] – the first map of the area loads ([of] = [Ui.Loading]; the setup is the window's
     * caller's) – until its own area, the first, is on the map; the neighbours come behind it (owner 2026-12-25); [why]: the phone's very first map, its window also says offline that the map comes with the network.
     */
    fun waits(job: CellJob, states: Map<CellId, CellState>, sizes: Map<CellId, Long>, viewWithoutDetail: Boolean, available: Boolean,
              hidden: Set<CellId> = emptySet(), why: Boolean = false): Boolean {
        if (hidden.containsAll(job.cells)) return false
        if (job.cells.firstOrNull()?.let { CellCards.areaState(states[it], it in sizes) } is CellState.Ready) return false
        val ui = of(job, states, sizes, viewWithoutDetail, setupOpen = false, plan = true, available = available)
        return ui == Ui.Loading || why && ui == Ui.Offline
    }
}

/**
 * Whether the wait for the first map is the sheet that also says why it loads ([com.onpath.app.ui.progress.FirstMapWhy]): only
 * for the phone's very first map ([noMapYet]) and until „Weitermachen“ or „Abbrechen“ closed it once ([closed], kept in
 * [prefs]). After „Abbrechen“ ([stop]) no map for here comes by itself, also after a restart, until the user asks for a map
 * ([asked]: the pill „Detailkarte laden“, a point, a route, a search). Main thread.
 */
class FirstMapReason(private val noMapYet: () -> Boolean, private val prefs: com.onpath.app.data.Prefs) {
    /** The first map's areas – kept while the first of them are joined already. */
    private var areas = emptySet<CellId>()

    /** The user stopped the first map. Compose state: the pill shows from farther away then ([OverviewHintRule.near]). */
    var stopped by mutableStateOf(prefs.firstMapStopped); private set

    fun of(job: CellJob?): Boolean {
        if (job?.why != CellWhy.HERE) return false
        if (noMapYet() && !prefs.firstMapWhySeen) areas = job.cells.toSet()
        return job.cells.any { it in areas }
    }

    fun closed() { if (areas.isNotEmpty()) { areas = emptySet(); prefs.firstMapWhySeen = true } }

    fun stop() { closed(); stopped = true; prefs.firstMapStopped = true }

    /** The user asked for a map ([why]) – or cleared all maps (null: as on a new install). */
    fun asked(why: CellWhy? = null) {
        if (stopped && why != CellWhy.HERE && why != CellWhy.UPDATE) { stopped = false; prefs.firstMapStopped = false }
    }

    companion object {
        /** What „Abbrechen“ drops of [job]: its areas not on the phone, and the region packages only they need. */
        fun dropped(job: CellJob, installed: Set<CellId>, others: Set<CellId>): List<CellId> {
            val areas = job.cells.filter { it !in installed }
            return areas + (CellId.packagesFor(areas) - CellId.packagesFor((installed + others - areas.toSet()).filter { !it.isPackage }).toSet())
        }
    }
}

/** At this font scale and above the card may be wider (no map controls beside it then). */
const val FIRST_MAP_CARD_LARGE_FONT = 1.5f

/** The card while the first map cannot load (offline): cloud crossed, "No map yet", "Loads once you're online". */
@Composable
fun FirstMapCardView(ui: FirstMapCard.Ui, modifier: Modifier = Modifier) {
    if (ui != FirstMapCard.Ui.Offline) return
    val large = LocalDensity.current.fontScale >= FIRST_MAP_CARD_LARGE_FONT
    val title = str(Res.string.maps_first_offline)
    val detail = str(Res.string.maps_first_offline_line)
    // over the map: paper (owner); narrow at normal font, wider at a large font
    Surface(shape = OnPathShapes.Card, color = OnPathColors.Paper.copy(alpha = 0.97f),
        modifier = modifier.widthIn(max = if (large) 320.dp else 220.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $detail" }
            .warmShadow(OnPathShadow.LOW, OnPathShapes.Card)) {
        Row(Modifier.padding(start = 12.dp, end = 14.dp, top = if (large) 6.dp else 10.dp, bottom = if (large) 6.dp else 10.dp)) {
            Icon(Icons.Outlined.CloudOff, null, tint = OnPathColors.InkMuted, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(if (large) 2.dp else 6.dp)) {
                Text(title, style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = OnPathColors.Ink)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = OnPathColors.InkMuted)
            }
        }
    }
}
