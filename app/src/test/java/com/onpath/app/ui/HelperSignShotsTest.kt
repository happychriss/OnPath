package com.onpath.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.domain.OfflineReady
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** HELPER BRANCH ONLY – pictures of the loading sign for the owner, never to main. */
class HelperSignShotsTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = cfg(1f), showSystemUi = false)
    private fun cfg(f: Float) = DeviceConfig.PIXEL_5.copy(screenWidth = 1080, screenHeight = 1440, xdpi = 480, ydpi = 480,
        density = com.android.resources.Density.XXHIGH, fontScale = f)

    private fun shot(l: Locale, f: Float, loads: OfflineReady.Loads?, overview: Boolean = false, demo: Boolean = false) {
        val before = Locale.getDefault(); Locale.setDefault(l)
        try {
            paparazzi.unsafeUpdateConfig(deviceConfig = cfg(f))
            val mb = 1_048_576L
            val amount = (if (loads == OfflineReady.Loads.ROUTE) LoadAmount(23 * mb, 8 * mb) else LoadAmount(12 * mb, 4 * mb)).signText
            paparazzi.snapshot {
                OnPathTheme {
                    Box(Modifier.fillMaxSize()) {
                        MapPlaceholder(Modifier.fillMaxSize())
                        val cam = androidx.compose.runtime.remember { MapCameraState().apply { scale = "500 m" to 64.dp } }
                        MapCreditTop(cam, demo, {}, modifier = Modifier.align(Alignment.TopCenter).padding(top = CreditPlace.TOP_DP.dp, start = 12.dp, end = 12.dp),
                            label = if (overview) null else ({ MapBackgroundLabel(MapBackground.label(if (loads == null) null else OfflineReady.State.LOADING,
                                if (loads == null) MapBackground.Sign.LOADING else null, false, false, loads = loads, amount = amount)!!, {}, still = 0.35f) }))
                        Box(Modifier.align(Alignment.TopCenter).padding(horizontal = OverviewPillPlace.SIDE_DP.dp).padding(top = MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp()).dp)) {
                            OverviewPill({}, amount = LoadAmount(0, unknownAreas = 1))
                        }
                    }
                }
            }
        } finally { Locale.setDefault(before) }
    }

    @Test fun deRoute() = shot(Locale.GERMANY, 1f, OfflineReady.Loads.ROUTE)
    @Test fun deMargin() = shot(Locale.GERMANY, 1f, OfflineReady.Loads.MARGIN, demo = true)
    @Test fun deMap() = shot(Locale.GERMANY, 1.3f, null, demo = true)
    @Test fun deLarge() = shot(Locale.GERMANY, 2f, OfflineReady.Loads.MARGIN)
    @Test fun enRoute() = shot(Locale.US, 1f, OfflineReady.Loads.ROUTE)
    @Test fun enMargin13() = shot(Locale.US, 1.3f, OfflineReady.Loads.MARGIN)
    @Test fun enLarge() = shot(Locale.US, 2f, OfflineReady.Loads.MARGIN, demo = true)
}
