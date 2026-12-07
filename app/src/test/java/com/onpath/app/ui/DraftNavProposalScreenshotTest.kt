package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.data.AppSettings
import com.onpath.app.routing.TurnKind
import com.onpath.app.routing.Activity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * DRAFT (captain 2026-12-07, UI proposal as pictures, working words – never on main):
 * A) the Navigate ⚙ under the bar's hold rule: locked (pale), held (band half), open (strong), too early (hint);
 * B) Settings → Navigation "Automatisch umrouten" (off by default) and Navigate after an automatic re-route.
 */
class DraftNavProposalScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1080, screenHeight = 2400, xdpi = 420, ydpi = 420, density = Density.create(420)),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val ui = NavUi(toGo = ToGo(18_400.0, 212.0, 3600 + 12 * 60.0, 4.0, descentM = 180.0), recordedM = 5_320.0, elapsedS = 1925,
        arriveAt = "16:40", activity = Activity.BIKE_TOURING, turn = TurnHint(TurnKind.RIGHT, 240.0))

    @Composable
    private fun Nav(gear: GearHoldDraft?, line: Pair<String, String>? = null, shown: NavUi = ui) = OnPathTheme {
        Box(Modifier.fillMaxSize()) {
            MapPlaceholder(Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                NavigateOverlay(shown, footer = {
                    MapFooter("500 m" to 64.dp, fabsLift = NAV_FABS_LIFT) {
                        MapControls(CompassSpec(true, 0f) {}, showEye = true, onPeek = {}, gps = com.onpath.app.recording.GpsStatus.GOOD,
                            following = true, onLocate = {}, onFitRoute = {}, onSettings = {}, gearHold = gear)
                    }
                }, onSlideToPlan = {}, lock = true, draftLine = line)
            }
        }
    }

    @Test fun a1GearLocked() = paparazzi.snapshot { Nav(GearHoldDraft()) }
    @Test fun a2GearHeldHalf() = paparazzi.snapshot { Nav(GearHoldDraft(band = 0.5f)) }
    @Test fun a3GearOpen() = paparazzi.snapshot { Nav(GearHoldDraft(open = true)) }
    @Test fun a4GearTooEarly() = paparazzi.snapshot { Nav(GearHoldDraft(hint = true)) }

    @Test fun b1SettingAutoRerouteOff() = paparazzi.snapshot {
        OnPathTheme {
            CompositionLocalProvider(LocalDraftAutoReroute provides false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
                    NavigationSection(AppSettings(offRouteM = 40), {}, {}, {})
                }
            }
        }
    }

    @Test fun b2AfterAutoReroute() = paparazzi.snapshot {
        Nav(null, "Neue Route" to "Original anzeigen", ui.copy(routeNote = null))
    }
}
