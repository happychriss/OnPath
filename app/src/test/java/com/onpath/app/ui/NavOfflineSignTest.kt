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
 * PICTURES ONLY (captain 2026-12-03, Chriss 22:02–22:06 „ein Zeichen überall … damit das Navigationsmenü ruhig aussieht“):
 * the Plan's offline sign in the navigation, three places for Chriss to choose. A: bottom left over
 * „© OpenStreetMap · OpenMapTiles“. B: one small line in the status card. C: like A, but only when it is not
 * „Offline verfügbar“ (loading / incomplete) – nothing in the good case. Each in the states ready / loading / incomplete,
 * and with the card's bar open and paused. Today's navigation shows only the download ring under the status card
 * ([BackgroundDownloadChip]); it is left out here (the sign replaces it).
 */
abstract class NavOfflineSignShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private val walking = NavUi(toGo = ToGo(7_420.0, 512.0, 2.9 * 3600, 12.0, descentM = 310.0), recordedM = 5_320.0,
        elapsedS = 5025, activity = Activity.HIKE, arriveAt = "16:40")

    @Composable private fun Sign(st: OfflineReady.State) = when (st) {
        OfflineReady.State.LOADING -> MapBackgroundLabel(MapBackground.Label(OfflineReady.pillWord(st), MapBackground.Look.ORANGE, turning = true, opens = true), {}, still = 0.35f)
        else -> OfflineStateLabel(st) {}
    }

    private fun shot(st: OfflineReady.State, place: Char, nav: NavUi = walking, open: Boolean = false) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                val inA = place == 'A' || place == 'C' && st != OfflineReady.State.READY
                val shown = if (place == 'B') nav.copy(routeNote = OfflineReady.pillWord(st)) else nav
                Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                    NavigateOverlay(shown, actionsOpen = open, onSlideToPlan = {}, footer = {
                        MapFooter("200 m" to 60.dp, fabsLift = NAV_FABS_LIFT, above = if (inA) ({ Sign(st) }) else null) {}
                    })
                }
            }
        }
    }

    @Test fun aReady() = shot(OfflineReady.State.READY, 'A')
    @Test fun aLoading() = shot(OfflineReady.State.LOADING, 'A')
    @Test fun aMissing() = shot(OfflineReady.State.MISSING, 'A')
    @Test fun aLoadingOpen() = shot(OfflineReady.State.LOADING, 'A', open = true)
    @Test fun aLoadingPaused() = shot(OfflineReady.State.LOADING, 'A', walking.copy(paused = true))
    @Test fun aLoadingSaving() = shot(OfflineReady.State.LOADING, 'A', walking.copy(batterySaving = true))
    @Test fun bReady() = shot(OfflineReady.State.READY, 'B')
    @Test fun bLoading() = shot(OfflineReady.State.LOADING, 'B')
    @Test fun bMissing() = shot(OfflineReady.State.MISSING, 'B')
    @Test fun bLoadingOpen() = shot(OfflineReady.State.LOADING, 'B', open = true)
    @Test fun bLoadingPaused() = shot(OfflineReady.State.LOADING, 'B', walking.copy(paused = true))
    @Test fun cReady() = shot(OfflineReady.State.READY, 'C')
    @Test fun cLoading() = shot(OfflineReady.State.LOADING, 'C')
    @Test fun cMissing() = shot(OfflineReady.State.MISSING, 'C')
    @Test fun cLoadingOpen() = shot(OfflineReady.State.LOADING, 'C', open = true)
    @Test fun cLoadingPaused() = shot(OfflineReady.State.LOADING, 'C', walking.copy(paused = true))
}

class NavOfflineSignGermanTest : NavOfflineSignShots(Locale.GERMANY, 1f)
class NavOfflineSignEnglishTest : NavOfflineSignShots(Locale.UK, 1f)
class NavOfflineSignGermanLargeFontTest : NavOfflineSignShots(Locale.GERMANY, 2f)
