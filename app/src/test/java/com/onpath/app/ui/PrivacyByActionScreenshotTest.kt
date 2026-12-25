package com.onpath.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Settings → Privacy by what the user does (owner 2026-12-25): the whole page in German and its top at font size 2.0, in
 * phone-sized pieces from the top ([SettingsScreenshotTest.privacyByActionPart]).
 */
abstract class PrivacyByActionShots(private val locale: Locale, private val fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private fun shots() = SettingsScreenshotTest().also {
        it.javaClass.getDeclaredField("paparazzi").apply { isAccessible = true }.set(it, paparazzi)
        it.utc()
    }
    protected fun piece(part: Int, height: Int) = shots().privacyByActionPart(height = height, part = part, fontScale = fontScale)
}

class PrivacyByActionGermanTest : PrivacyByActionShots(Locale.GERMANY, 1f) {
    @Test fun top() = piece(0, 4400)
    @Test fun bottom() = piece(1, 4400)
}

class PrivacyByActionGermanLargeFontTest : PrivacyByActionShots(Locale.GERMANY, 2f) {
    @Test fun top() = piece(0, 10000)
}

class PrivacyByActionEnglishTest : PrivacyByActionShots(Locale.US, 1f) {
    @Test fun top() = piece(0, 4400)
    @Test fun bottom() = piece(1, 4400)
}
