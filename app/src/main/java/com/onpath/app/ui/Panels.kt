package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.domain.tour.TrackLine

// ------------------------------------------------------------------ shared pieces

/**
 * Rounded bottom sheet look used for the fixed bottom panels (shown track, place card). The plan sheet, which can be
 * dragged between steps, is a StepSheet.
 */
@Composable
fun BottomPanel(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth().warmShadow(OnPathShadow.HIGH, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        // the light sage over the map like the plan sheet (owner 2026-11-13: the track sheet was still paper)
        color = OnPathColors.MapGround) {
        Column(Modifier.animateContentSize().navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            // Material drag handle (32 × 4 dp)
            Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(32.dp).height(4.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)))
            }
            content()
        }
    }
}
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, big: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val st = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge
        Text(instrument(value, st), style = st, maxLines = 1)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Distance · ascent · descent · time; in a 2 × 2 grid when there is not room for four columns (dialogs). */
@Composable
fun StatsRow(distance: Double, ascent: Double, descent: Double, durationS: Double) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stats = listOf(Format.distance(distance) to str(Res.string.plan_stat_distance),
            "↑ " + Format.meters(ascent) to str(Res.string.plan_stat_ascent),
            "↓ " + Format.meters(descent) to str(Res.string.plan_stat_descent), Format.duration(durationS) to str(Res.string.plan_stat_time))
        val perRow = if (maxWidth < 340.dp) 2 else 4
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth()) { row.forEach { (v, l) -> Stat(v, l, Modifier.weight(1f)) } }
            }
        }
    }
}

// ------------------------------------------------------------------ planning: see PlanPanel.kt

@Composable
fun ActionButtonSmall(icon: ImageVector, desc: String, onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { Icon(icon, desc) }
}

// ------------------------------------------------------------------ shown track

@Composable
fun TrackPanel(
    track: ShownTrack,
    isFollowed: Boolean,
    recording: Boolean,
    /** The activity the track is navigated with (named on the button). */
    activity: com.onpath.app.routing.Activity,
    onFollow: () -> Unit,
    onClose: () -> Unit,
    onHighlight: (GeoPoint?) -> Unit,
    /** "Plan from it": the track as a plannable route with few points; null = not offered. */
    onPlan: (() -> Unit)? = null,
    planBusy: Boolean = false,
    /**
     * During a tour (owner 2026-11-06, F1 + C): the green "Navigation ›" under the two buttons – the way back to Navigate
     * (no status card with Weiter / Pause / Beenden over the panel any more); null = no tour.
     */
    backToNavigation: (@Composable () -> Unit)? = null,
) {
    BottomPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(track.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            ActionButtonSmall(Icons.Filled.Close, str(Res.string.plan_close_track), onClose)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(instrument(Format.distance(track.distanceM), MaterialTheme.typography.titleLarge), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(8.dp))
            Text(instrument(Format.duration(track.durationS), MaterialTheme.typography.titleMedium), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 1.dp))
        }
        Text(instrument("↑ ${Format.meters(track.ascentM)}  ↓ ${Format.meters(track.descentM)}", MaterialTheme.typography.bodyMedium),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        // "Activity set to MTB from the file": an import changed the activity – said, never silent
        track.note?.let { InfoLine(it) }
        track.skippedNote?.let { InfoLine(it) }
        // a tour without a line (field bug 2026-11-06 22:30: 0 m, "welche Route? Es ist ja gar keine Route da"): one quiet
        // line instead of the profile, and nothing to make a plan of
        val line = TrackLine.has(track.points.size, track.distanceM)
        if (line) {
            Spacer(Modifier.height(8.dp))
            ElevationProfile(track.points, color = OnPathColors.Gpx, onHighlight = onHighlight)
        } else InfoLine(str(Res.string.plan_no_track_recorded))
        Spacer(Modifier.height(12.dp))
        // no export here, it lives in My routes (owner); the two ways to use a track: follow it as it is (filled plan blue
        // since 2026-11-12 – every big go button in Plan is blue, ActionButtons.planGo), or make a plan of it to edit
        // (outlined blue – owner's colour rule, 2026-11-06 F1)
        if (onPlan != null && line) {
            OutlinedButton(onClick = onPlan, enabled = !planBusy, modifier = Modifier.fillMaxWidth().height(48.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, if (planBusy) OnPathColors.ActionEdit.copy(alpha = 0.38f) else OnPathColors.ActionEdit),
                colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = OnPathColors.ActionEdit)) {
                if (planBusy && com.onpath.app.ui.progress.WaitMotion.othersMove()) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Edit, null)
                Spacer(Modifier.width(8.dp))
                Text(str(Res.string.plan_from_track), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // a track without a line (an empty recording, one point) has nothing to follow: Start only records
            // ("Los geht’s · ohne Route", owner 2026-11-03), during a tour there is nothing to switch to (PlanStart –
            // two points, as the start decides; a few metres can still be followed)
            val follow = track.points.size >= 2
            Button(colors = ActionButtons.planGo(), onClick = onFollow, enabled = (!isFollowed || !recording) && (follow || !recording),
                modifier = Modifier.weight(1f).height(56.dp)) {
                Icon(if (follow || recording) Icons.Filled.Navigation else Icons.Filled.FiberManualRecord, null)
                Spacer(Modifier.width(8.dp))
                Text(trackFollowLabel(recording, activity, follow, track.imported), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (backToNavigation != null) {
            Spacer(Modifier.height(8.dp))
            backToNavigation()
        }
    }
}

/**
 * "Start navigation · Hike" / "Navigate this track · MTB": the button names the activity it navigates with; a track
 * without a line ([line] false) only records: "Start recording · Hike".
 */
internal fun trackFollowLabel(recording: Boolean, activity: com.onpath.app.routing.Activity, line: Boolean = true, imported: Boolean = false): String =
    // without a line: "Los geht’s · ohne Route" (owner 2026-11-03, no activity in it)
    if (!line && !recording) Txt.s(Res.string.plan_start_recording_for)
    // during a tour: a done tour is followed as a tour, an imported GPX file as a track (Chriss 2026-12-04)
    else Txt.s(if (!recording) Res.string.plan_start_navigation_for else if (imported) Res.string.plan_navigate_gpx_for else Res.string.plan_navigate_track_for, activity.navName)

