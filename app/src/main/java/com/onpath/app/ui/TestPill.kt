package com.onpath.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.onpath.app.debug.BuildName
import java.io.File

/**
 * „Test“ on every page of „OnPath Test“, also in its screenshots (Chriss 2026-12-12, picture A „oben rechts“): the lower
 * edge of the status bar, right – under Android's signs, over the app's first element, so it covers nothing and stands at
 * the same place in Plan, Navigate and Meine Touren. Never in the release or the Play app ([BuildName.isTest]). It takes
 * no touch and is silent for TalkBack.
 *
 * Pictures for the website and Google Play come from this same build: `tools/dev/website_shot.sh setup` puts [HIDE] there.
 */
object TestPill {
    /** Marker in the app's files: no pill (read when the screen opens). */
    const val HIDE = "debug-no-test-pill"

    /** The orange of the app icon's „T“ (app/src/debug/res). */
    val ORANGE = Color(0xFFE8590C)

    fun shows(test: Boolean, hidden: Boolean): Boolean = test && !hidden

    fun shows(context: Context): Boolean = BuildName.isTest && shows(true, File(context.filesDir, HIDE).exists())
}

@Composable
fun TestPillLayer(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (!remember { TestPill.shows(context) }) return
    Box(modifier.heightIn(min = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()).padding(end = 12.dp), Alignment.BottomEnd) {
        // map furniture: it must fit the strip under Android's signs, so it does not grow with the phone's font
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
            Text("Test", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {}.clip(CircleShape).background(TestPill.ORANGE).padding(horizontal = 8.dp))
        }
    }
}
