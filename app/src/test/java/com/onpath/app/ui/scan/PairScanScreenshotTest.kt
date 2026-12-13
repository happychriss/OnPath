package com.onpath.app.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.ui.OnPathTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** The pairing scanner's page (the camera picture as a grey ground): the hint, and the line after a code that is not OnPath's. */
abstract class PairScanShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)

    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private fun page(foreign: Boolean) = paparazzi.snapshot {
        OnPathTheme { PairScanScreen(foreign, {}) { Box(Modifier.fillMaxSize().background(Color.Gray)) } }
    }

    @Test fun hint() = page(false)
    @Test fun foreign() = page(true)
}

class PairScanGermanTest : PairScanShots(Locale.GERMANY, 1.0f)
class PairScanGermanLargestFontTest : PairScanShots(Locale.GERMANY, 2.0f)
class PairScanEnglishTest : PairScanShots(Locale.UK, 1.0f)
