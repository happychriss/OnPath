package com.onpath.app.ui.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.common.FloatFrame
import com.onpath.app.ui.common.FloatCardUi
import com.onpath.app.ui.common.FloatCardContent
import com.onpath.app.ui.common.FloatButton
import com.onpath.app.cells.BrowserToursLoad
import com.onpath.app.cells.BrowserToursLoad.Offline
import com.onpath.app.data.Tour
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.OnPathColors
import com.onpath.app.ui.mb
import com.onpath.strings.Res
import com.onpath.strings.common_cancel
import com.onpath.strings.maps_about_mb
import com.onpath.strings.maps_state_wifi
import com.onpath.strings.multiday_maps_missing
import com.onpath.strings.routes_maps_load
import com.onpath.strings.routes_maps_low_storage
import com.onpath.strings.routes_maps_missing_title
import com.onpath.strings.str

/**
 * A tour's maps in My routes (Fassung E, owner – sketch `tourenzeile-kompakt-e.png`): the browser tours' background
 * queue ([com.onpath.app.ui.sync.ToursMapCount]) says per tour ✓ there / ⟳ loading / ⚠ missing; [onLoad] = „Karten laden“.
 */
class TourMapsEntry(val maps: Map<Long, BrowserToursLoad.TourMaps>, val onLoad: (Tour) -> Unit)

/** Provided around My routes by the app (MainActivity); none = no signs (other screens, older screenshots). */
val LocalTourMaps = compositionLocalOf<TourMapsEntry?> { null }

/** The app's entry: the browser tours' queue's states, „Karten laden“ = load that tour now. */
fun tourMapsEntry(vm: AppViewModel) = TourMapsEntry(vm.toursMapCount.maps) { vm.toursMapCount.load(it.id) }

/** [t]'s maps: the queue's state, else a multi-day tour's own „maps missing“ ([Tour.mapsMissing]); null = no sign. */
fun tourMapsOf(t: Tour, entry: TourMapsEntry?): BrowserToursLoad.TourMaps? =
    entry?.maps?.get(t.id) ?: if (t.days != null && t.mapsMissing == true) BrowserToursLoad.TourMaps(Offline.MISSING) else null

/** The tile's signs: a multi-day route's „8 Tage“ top left ([DaysBadge]), its maps' [TourMapsCorner] bottom right. */
@Composable
fun TileSigns(t: Tour) = Box(Modifier.fillMaxSize()) {
    DaysBadge(t, Modifier.align(Alignment.TopStart))
    tourMapsOf(t, LocalTourMaps.current)?.let { TourMapsCorner(it, Modifier.align(Alignment.BottomEnd)) }
}

/**
 * The corner sign at the bottom right of the 60 dp tile, on a white circle: ✓ green 18 dp, ⟳ amber 18 dp, ⚠ red 22 dp.
 * Decorative for TalkBack – the red line says „Karten fehlen“ in words; ✓ / ⟳ need no words of their own.
 */
@Composable
fun TourMapsCorner(m: BrowserToursLoad.TourMaps, modifier: Modifier = Modifier) {
    val (icon, tint, size) = when (m.offline) {
        Offline.READY -> Triple(Icons.Filled.Check, OnPathColors.Good, 18.dp)
        Offline.LOADING -> Triple(Icons.Filled.Sync, OnPathColors.Warn, 18.dp)
        Offline.MISSING -> Triple(Icons.Filled.Warning, OnPathColors.Error, 22.dp)
    }
    Box(modifier.padding(2.dp).size(size).clip(CircleShape).background(OnPathColors.CardWhite).clearAndSetSemantics {},
        contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size - innerGap(size)))
    }
}

private fun innerGap(size: Dp): Dp = if (size > 20.dp) 6.dp else 5.dp

/** [t]'s red line while its maps are missing and the box it opens; „Karten laden“ = [TourMapsEntry.onLoad]. */
@Composable
fun TourMapsMissing(t: Tour) {
    val entry = LocalTourMaps.current
    val maps = tourMapsOf(t, entry)
    if (maps?.offline != Offline.MISSING) return
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    TourMapsLine(maps, onTap = { open = true })
    if (open) TourMapsBox(t.name, maps.lowStorage, onLoad = { open = false; entry?.onLoad?.invoke(t) }, onCancel = { open = false },
        waitsWifi = maps.waitsWifi, bytes = maps.bytes)
}

/**
 * The tappable red line under the facts while maps are missing: „⚠ Karten fehlen“, or why it waits: „Zu wenig Speicher. …“ /
 * „wartet auf WLAN“.
 * 48 dp high (the touch target); [onTap] opens [TourMapsBox].
 */
@Composable
fun TourMapsLine(m: BrowserToursLoad.TourMaps, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val text = str(when {
        m.lowStorage -> Res.string.routes_maps_low_storage
        m.waitsWifi -> Res.string.maps_state_wifi
        else -> Res.string.multiday_maps_missing
    })
    Row(modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onTap)
        .semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        // the sign stays at the first line when the storage sentence wraps
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = OnPathColors.Error, modifier = Modifier.padding(top = 1.dp).size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = OnPathColors.Error)
        }
    }
}

/**
 * The box from the red line (Material 3 standard): „Karten für „Name“ fehlen“, why it waits (no space / „wartet auf WLAN“),
 * Abbrechen · Karten laden – under „nur WLAN“ a tap marks the tour to load as soon as Wi-Fi comes.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TourMapsBox(name: String, lowStorage: Boolean, onLoad: () -> Unit, onCancel: () -> Unit, waitsWifi: Boolean = false, bytes: Long = 0) {
    FloatFrame(onCancel) { TourMapsBoxContent(name, lowStorage, onLoad, onCancel, waitsWifi = waitsWifi, bytes = bytes) }
}

/** What stands in the floating card (the screenshot tests draw it without the layer). */
@Composable
fun TourMapsBoxContent(name: String, lowStorage: Boolean, onLoad: () -> Unit, onCancel: () -> Unit, waitsWifi: Boolean = false, bytes: Long = 0) =
    FloatCardContent(FloatCardUi(str(Res.string.routes_maps_missing_title, name), texts = listOfNotNull(
        if (lowStorage) str(Res.string.routes_maps_low_storage) else if (waitsWifi) str(Res.string.maps_state_wifi) else null,
        if (bytes > 0) str(Res.string.maps_about_mb, mb(bytes).toInt()).replaceFirstChar { it.uppercase() } else null)),
        listOf(FloatButton(str(Res.string.common_cancel), FloatTone.WAY_OUT, onClick = onCancel), FloatButton(str(Res.string.routes_maps_load), FloatTone.PLAN, onClick = onLoad)))
