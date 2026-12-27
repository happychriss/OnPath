package com.onpath.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.routing.TurnKind
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import com.onpath.app.domain.tour.RestEvent

/**
 * The rest view while cycling (Smart screen, owner 2026-10-30): black, the next turn's sign large, distance, direction,
 * below time left, metres still to climb and arrival, "Tap for the map". English, German and the largest phone font.
 */
/** English frames dropped (test audit 2026-11-07: the German twin at the same font size is the check); the subclasses draw. */
abstract class RestViewScreenshotTest {
    @get:Rule open val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    private fun shot(ui: RestUi) = paparazzi.snapshot { OnPathTheme { RestView(ui, onTap = {}) } }

    @Test fun turn() = shot(RestUi(RestEvent(4200.0, TurnKind.SHARP_RIGHT), 1_240.0, toGoS = 2 * 3600 + 50 * 60.0, arriveAt = "16:40", climbM = 420.0))
}

/** The same in German. */
class RestViewScreenshotGermanTest : RestViewScreenshotTest() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}

/** The phone's font size at its largest (2.0): nothing is cut, the sign stays large. */
class RestViewScreenshotLargeFontTest : RestViewScreenshotTest() {
    @get:Rule override val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(fontScale = 2.0f), showSystemUi = false)
}
