package com.onpath.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The offline sign in the navigation (Chriss 2026-12-04 „offline A ist gewählt“): the Plan's sign ([OfflineSignSlot]) bottom
 * left over the scale and „© OpenStreetMap · OpenMapTiles“, always there – ready (grey ✓), loading (orange with the ring),
 * incomplete (amber); with the card's bar open, paused and „Akku sparen“. The download ring under the status card is gone
 * in the navigation (one wait sign).
 */
abstract class NavOfflineSignShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private val walking = NavUi(toGo = ToGo(7_420.0, 512.0, 2.9 * 3600, 12.0, descentM = 310.0), recordedM = 5_320.0,
        elapsedS = 5025, activity = Activity.HIKE, arriveAt = "16:40")

    @Composable private fun Sign(st: OfflineReady.State) = OfflineSignSlot(st, {}, null, {},
        if (st == OfflineReady.State.LOADING) ({ MapBackgroundLabel(MapBackground.label(st, null, trip = false, notice = false)!!, {}, still = 0.35f) }) else null)

    private fun shot(st: OfflineReady.State, nav: NavUi = walking, open: Boolean = false) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                    NavigateOverlay(nav, actionsOpen = open, onSlideToPlan = {}, footer = {
                        MapFooter("200 m" to 60.dp, fabsLift = NAV_FABS_LIFT, above = { Sign(st) }) {}
                    })
                }
            }
        }
    }

    @Test fun ready() = shot(OfflineReady.State.READY)
    @Test fun loading() = shot(OfflineReady.State.LOADING)
    @Test fun incomplete() = shot(OfflineReady.State.MISSING)
    @Test fun loadingBarOpen() = shot(OfflineReady.State.LOADING, open = true)
    @Test fun loadingPaused() = shot(OfflineReady.State.LOADING, walking.copy(paused = true))
    @Test fun loadingBatterySaving() = shot(OfflineReady.State.LOADING, walking.copy(batterySaving = true))
}

class NavOfflineSignGermanTest : NavOfflineSignShots(Locale.GERMANY, 1f)
class NavOfflineSignEnglishTest : NavOfflineSignShots(Locale.UK, 1f)
class NavOfflineSignGermanLargeFontTest : NavOfflineSignShots(Locale.GERMANY, 2f)
