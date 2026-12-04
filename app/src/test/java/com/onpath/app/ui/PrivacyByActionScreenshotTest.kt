package com.onpath.app.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Settings → Privacy by activity (captain 2026-12-04, design round): the whole page closed and with every row open, in
 * German, English and German at font size 2.0 – in phone-sized pieces from the top ([SettingsScreenshotTest.privacyByActionPart]).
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
    protected fun closed(part: Int, height: Int) = shots().privacyByActionPart(open = false, height = height, part = part, fontScale = fontScale)
    protected fun open(part: Int, height: Int) = shots().privacyByActionPart(open = true, height = height, part = part, fontScale = fontScale)
}

abstract class PrivacyByActionNormalShots(locale: Locale) : PrivacyByActionShots(locale, 1f) {
    @Test fun closed0() = closed(0, 3400)
    @Test fun closed1() = closed(1, 3400)
    @Test fun open0() = open(0, 8800)
    @Test fun open1() = open(1, 8800)
    @Test fun open2() = open(2, 8800)
    @Test fun open3() = open(3, 8800)
}

class PrivacyByActionGermanTest : PrivacyByActionNormalShots(Locale.GERMANY)
class PrivacyByActionEnglishTest : PrivacyByActionNormalShots(Locale.UK)

class PrivacyByActionGermanLargeFontTest : PrivacyByActionShots(Locale.GERMANY, 2f) {
    @Test fun closed0() = closed(0, 8800)
    @Test fun closed1() = closed(1, 8800)
    @Test fun closed2() = closed(2, 8800)
    @Test fun closed3() = closed(3, 8800)
    @Test fun open0() = open(0, 27400)
    @Test fun open1() = open(1, 27400)
    @Test fun open2() = open(2, 27400)
    @Test fun open3() = open(3, 27400)
    @Test fun open4() = open(4, 27400)
    @Test fun open5() = open(5, 27400)
    @Test fun open6() = open(6, 27400)
    @Test fun open7() = open(7, 27400)
    @Test fun open8() = open(8, 27400)
    @Test fun open9() = open(9, 27400)
    @Test fun open10() = open(10, 27400)
    @Test fun open11() = open(11, 27400)
    @Test fun open12() = open(12, 27400)
}
