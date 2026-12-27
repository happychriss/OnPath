package com.onpath.app.ui

import com.onpath.strings.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Format
import com.onpath.app.routing.Activity
import com.onpath.app.routing.PlannedRoute

/**
 * Route details: opened by tapping the profile or the difficulty badge in the plan sheet – the
 * summary with difficulty, the large elevation profile and the way types / surfaces. Read-only, Back closes it.
 */
@Composable
fun RouteDetailsScreen(route: PlannedRoute, activity: Activity, onBack: () -> Unit, points: List<com.onpath.app.routing.PlanPointRow> = emptyList()) {
    val rating = rememberRating(route, activity)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, str(Res.string.common_back)) }
                Text(str(Res.string.plan_route_details), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(instrument(Format.duration(route.durationS), MaterialTheme.typography.titleLarge), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.width(8.dp))
                    Text(instrument(Format.distance(route.distanceM), MaterialTheme.typography.titleMedium), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val top = route.points.mapNotNull { it.ele }.maxOrNull()
                    Text(instrument("↑ ${Format.meters(route.ascentM)}  ↓ ${Format.meters(route.descentM)}" +
                        (top?.let { "  ·  " + str(Res.string.plan_max_height, Format.meters(it)) } ?: ""), MaterialTheme.typography.bodyMedium),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    DifficultyBadge(rating)
                }
                rating.because?.let { why ->
                    // INFO: why the label is higher than distance and ascent alone give
                    Text(why,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column {
                    ElevationProfile(route.points, height = 140.dp, gradient = true, marks = remember(points) { profileMarks(points) })
                    GradientLegend()
                }
                RouteBreakdown(route.wayTypes, route.surfaces, initiallyExpanded = true)
            }
        }
    }
}
