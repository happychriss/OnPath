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
import com.onpath.app.ui.LoadAmount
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

/** The first start's map sheet ([FirstMapSheetView], owner 2026-12-25): loading (German, English), folded out while the server builds, slow, offline. */
abstract class FirstMapWhyShots(fontScale: Float) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val mb = 1_048_576L

    @Test fun window() {
        shot("loading", MapLoadUi(MapLoadUi.Kind.LOADING, 34, 40, regions = 1, amount = LoadAmount(24 * mb, 8 * mb), asked = true))
        shot("offline", MapLoadUi(MapLoadUi.Kind.OFFLINE, 0, null, regions = 1, amount = LoadAmount(0, unknownAreas = 1), asked = true))
        shot("building", unfolded = true, m = MapLoadUi(MapLoadUi.Kind.PREPARING, 12, 300, regions = 1, amount = LoadAmount(0, unknownAreas = 1), asked = true, building = true))
        shot("slow", unfolded = true, m = MapLoadUi(MapLoadUi.Kind.LOADING, 60, null, regions = 1, amount = LoadAmount(24 * mb, 8 * mb), asked = true, late = true))
        Locale.setDefault(Locale.UK)
        shot("english", unfolded = true, m = MapLoadUi(MapLoadUi.Kind.LOADING, 34, 40, regions = 1, amount = LoadAmount(24 * mb, 8 * mb), asked = true))
    }

    private fun shot(name: String, m: MapLoadUi, unfolded: Boolean = false) = paparazzi.snapshot(name) {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.2f)))
                Box(Modifier.fillMaxSize().padding(top = 24.dp), contentAlignment = Alignment.BottomCenter) {
                    FirstMapSheetView(FirstMapWhy.window(m), mapLoadButtons(m.copy(firstMap = true), MapLoadCallbacks()), unfolded = unfolded)
                }
            }
        }
    }
}

class FirstMapWhyGermanTest : FirstMapWhyShots(1f)
class FirstMapWhyLargeFontGermanTest : FirstMapWhyShots(2f)
