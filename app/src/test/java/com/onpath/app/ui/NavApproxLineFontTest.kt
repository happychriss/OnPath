package com.onpath.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.navigation.Provisional
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Navigate's amber position line before the first GPS fix (Chriss 2026-12-04, „ok 1“): „Nur WLAN-Position (±100 m) –
 * Navigation wartet auf GPS“ / „GPS noch schwach (±60 m) – Navigation wartet auf besseres GPS“. Drawn on the Samsung S10's
 * screen (1080 px wide at 420 dpi) at font 1.0 and 2.0: the line is never cut, it wraps to two lines at most.
 * Same picture as [ScreenshotTest.navigateApproximatePosition], drawn with this class's Paparazzi.
 */
abstract class NavApproxLineFontTest(font: Float) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1080, screenHeight = 2280, xdpi = 420, ydpi = 420,
            density = Density.create(420), fontScale = font),
        showSystemUi = false,
    )

    private val shots get() = ScreenshotTest().also {
        it.javaClass.getDeclaredField("paparazzi").apply { isAccessible = true }.set(it, paparazzi)
    }

    @Test fun wifiOnly() = shots.navigateApproximatePosition(Provisional.Fix(Provisional.Source.WIFI, 100))
    @Test fun weakGps() = shots.navigateApproximatePosition(Provisional.Fix(Provisional.Source.WEAK_GPS, 60))
}

abstract class NavApproxLineGermanFontTest(font: Float) : NavApproxLineFontTest(font) {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}

class NavApproxLineGermanTest : NavApproxLineGermanFontTest(1.0f)
class NavApproxLineGermanLargeFontTest : NavApproxLineGermanFontTest(2.0f)
/** English at the largest font: „GPS still weak (±60 m) – navigation waits for a better fix“. */
class NavApproxLineLargeFontTest : NavApproxLineFontTest(2.0f)
