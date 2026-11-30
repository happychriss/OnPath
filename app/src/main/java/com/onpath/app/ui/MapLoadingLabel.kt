package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.progress.WaitMotion

/** PICTURE BRANCH, proposals only (Chriss 2026-11-30): a map the user sent to the background, at the place of „Offline verfügbar“. */
enum class MapLoadingLook(val bg: Color, val ink: Color) {
    GREY(Color(0xB3FFFFFF), Color(0xFF333333)),
    BLUE(OnPathColors.TagContainer, OnPathColors.TagInk),
    GREEN(Color(0xFFDDEBCF), OnPathColors.Green),
    /** A route is affected: the trip label's orange. */
    ORANGE(OnPathColors.TripLoading, OnPathColors.Ink),
}

/** [done]: the map is there – a tick instead of the turning sign. [still]: the ring for screenshots. */
@Composable
fun MapLoadingLabel(text: String, look: MapLoadingLook, done: Boolean = false, still: Float? = null) {
    Row(Modifier.padding(bottom = 4.dp).clip(OnPathShapes.Small).background(look.bg).padding(horizontal = 5.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (done) Icon(Icons.Filled.Check, null, tint = look.ink, modifier = Modifier.size(12.dp))
        else if (still != null) CircularProgressIndicator(progress = { still }, modifier = Modifier.size(12.dp), color = look.ink, strokeWidth = 2.dp)
        else if (WaitMotion.othersMove()) CircularProgressIndicator(Modifier.size(12.dp), color = look.ink, strokeWidth = 2.dp)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = look.ink, maxLines = 1,
            fontWeight = if (look == MapLoadingLook.GREY) FontWeight.Normal else FontWeight.SemiBold)
    }
}
