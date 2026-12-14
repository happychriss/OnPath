package com.onpath.app.ui.progress

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.mapLoadButtons
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The fullest map window at the largest font on a Samsung S10 (360 dp): taller than the screen, „Im Hintergrund laden“ was cut
 * off or gone (donald 2026-12-05). What it says scrolls – a fade at the lower edge while more follows –, every button stands whole under it – upright and on its side.
 */
abstract class WaitWindowLargestFontShots(private val widthPx: Int, private val heightPx: Int) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = widthPx, screenHeight = heightPx, xdpi = 480, ydpi = 480,
            density = Density.create(480), fontScale = 2f, orientation = if (widthPx > heightPx) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val mb = 1_048_576L
    private val full get() = MapLoadUi(MapLoadUi.Kind.LOADING, 34, 600, regions = 9, bytes = 80 * mb, routing = true, regionsDone = 2, gotBytes = 30 * mb,
        failed = 1, here = false, route = true, multiDay = true, asked = true, mobile = true)

    /** The server's day limit on mobile data: its sentence, the hint and „Einstellung ändern“ above one button. */
    @Test fun dayLimit() = shot(full.copy(serverWait = "off"))
    /** The same scrolled to its end: the last lines, the fade at the lower edge gone. */
    @Test fun dayLimitAtTheEnd() = shot(full.copy(serverWait = "off"), ScrollState(Int.MAX_VALUE))
    /** Waiting for Wi-Fi: two long buttons. */
    @Test fun wifiTwoButtons() = shot(full.copy(kind = MapLoadUi.Kind.WIFI))

    private fun shot(m: MapLoadUi, scroll: ScrollState = ScrollState(0)) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
                    WaitWindowView(m.window, mapLoadButtons(m, MapLoadCallbacks()), scroll = scroll)
                }
            }
        }
    }
}

class WaitWindowLargestFontUprightTest : WaitWindowLargestFontShots(1080, 2280)
class WaitWindowLargestFontSideTest : WaitWindowLargestFontShots(2280, 1080)
