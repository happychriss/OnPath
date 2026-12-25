package com.onpath.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.ui.LoadAmount
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Review picture (harness only, 2026-12-05): the day's box „Tag 2 wird vorbereitet“ while the server builds ONE area
 * (12 min), as the app shows it – through [OneWait] with a day, not a hand-built window: the build window as everywhere
 * (Chriss 2026-12-05 16:51). DE, ≈ 390 dp.
 */
class DayWindowPicturesTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 1024 * 2280 / 1080, xdpi = 420, ydpi = 420,
            density = Density.create(420), fontScale = 1f),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    /** Day 2 of a trip, its one area built by the server (eta 720 s), the other days' maps behind the window. */
    private val dayBuild = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, amount = LoadAmount(0, unknownAreas = 1), here = false, building = true,
        buildingAreas = 1, buildEtaS = 720, asked = true, route = true, multiDay = true)

    @Test fun dayTwoOneAreaBuilt() {
        val w = OneWait()
        w.next(OneWait.In(map = dayBuild, day = 2), 0)
        val window = requireNotNull(w.next(OneWait.In(map = dayBuild, day = 2), 1_000).window) { "the box shows" }
        paparazzi.snapshot {
            OnPathTheme {
                Box(Modifier.fillMaxSize()) {
                    MapPlaceholder(Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                        WaitWindowView(window, listOf(WaitButton(str(Res.string.maps_to_background)) {}))
                    }
                }
            }
        }
    }
}
