package com.onpath.app.ui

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
import com.onpath.app.ui.progress.WaitWindowView
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** The offline sign's window over Navigate (Samsung, Chriss 2026-12-04): the stand of the loading, „OK“; German, normal and largest font. */
abstract class NavSignWindowShots(font: Float) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1080, screenHeight = 2280, xdpi = 420, ydpi = 420,
        density = Density.create(420), fontScale = font), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    @Test fun window() = paparazzi.snapshot {
        val ui = MapLoadUi(MapLoadUi.Kind.LOADING, 38, 130, regions = 41, bytes = 520L * 1_048_576, gotBytes = 180L * 1_048_576,
            regionsDone = 12, here = false, route = true)
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Box(Modifier.padding(24.dp)) { WaitWindowView(ui.window, backgroundButtons(ui, {}, {}, {})) }
                }
            }
        }
    }
}

class NavSignWindowTest : NavSignWindowShots(1f)
class NavSignWindowLargeFontTest : NavSignWindowShots(2f)
