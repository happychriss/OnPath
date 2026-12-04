package com.onpath.app.ui.routes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.onpath.app.data.Tour
import com.onpath.strings.*

/**
 * „Kartenbilder © OpenStreetMap“ at the end of Meine Touren (Chriss 2026-12-04 „1“): the rows' small map pictures are too small
 * for MapLibre's own credit (it leaves it out under 200 px), so the list says it once – grey and small like the map's credit
 * (MapFooter), only while a row shows a map picture. The large overview picture carries the credit itself.
 */
fun mapPicturesCredit(scope: LazyListScope, tours: List<Tour>, source: RouteThumbSource?, version: Int) {
    if (source == null || tours.isEmpty()) return
    scope.item(key = "map-pictures-credit") {
        @Suppress("UNUSED_EXPRESSION") version // a picture made since: read again
        if (tours.none { source.cached(it) != null }) return@item
        Text(str(Res.string.routes_map_pictures_credit), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 8.dp, end = 8.dp))
    }
}
