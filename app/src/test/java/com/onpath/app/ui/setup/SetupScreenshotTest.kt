package com.onpath.app.ui.setup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.setup.CheckId
import com.onpath.app.setup.Felt
import com.onpath.app.setup.LocationGrant
import com.onpath.app.setup.LocationSaverMode
import com.onpath.app.setup.PhoneCheck
import com.onpath.app.setup.PhoneState
import com.onpath.app.setup.Purpose
import com.onpath.app.setup.ResetStatus
import com.onpath.app.setup.SetupGuide
import com.onpath.app.setup.Taken
import com.onpath.app.ui.OnPathTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Phone setup (docs/design/onboarding-phone-check.md): the welcome, guide steps and Settings → Phone setup. */
/** English frames dropped (test audit 2026-11-07: the German twin at the same font size is the check); the subclasses draw. */
abstract class SetupScreenshotTest {
    @get:Rule open val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private val fresh = PhoneState(sdk = 35, manufacturer = "Google")
    private val samsung = PhoneState(sdk = 34, manufacturer = "samsung", location = LocationGrant.PRECISE, vibrationFelt = Felt.YES)
    private val located = fresh.copy(location = LocationGrant.PRECISE)

    private fun shot(guide: SetupGuide?, phone: PhoneState = fresh, taken: Map<CheckId, Taken> = emptyMap()) =
        paparazzi.snapshot { OnPathTheme { SetupGuideScreen(guide, phone, taken, SetupCallbacks()) } }

    /** The first start (Chriss 2026-11-30, B): the first missing step is the first page – one step, and a phone with three. */
    @Test fun firstStartOneStep() = shot(SetupGuide.of(Purpose.FIRST_SETUP, fresh))
    @Test fun firstStartThreeSteps() = three.let { shot(SetupGuide.of(Purpose.FIRST_SETUP, it, voiceOn = true), phone = it) }
    private val three get() = fresh.copy(locationOn = false, voice = com.onpath.app.setup.VoiceStatus.MISSING)
    @Test fun locationStep() = shot(SetupGuide.of(Purpose.LOCATE, fresh))
    @Test fun locationRemovedByThePhone() =
        shot(SetupGuide.of(Purpose.BEFORE_TOUR, fresh), taken = mapOf(CheckId.LOCATION to Taken.BY_PHONE))
    @Test fun locationBlocked() =
        shot(SetupGuide.of(Purpose.LOCATE, fresh)!!.denied(CheckId.LOCATION), phone = fresh.copy(locationAskBlocked = true))
    @Test fun preciseStep() {
        val approx = fresh.copy(location = LocationGrant.APPROXIMATE)
        shot(SetupGuide.of(Purpose.BEFORE_TOUR, fresh)!!.refresh(approx), phone = approx)
    }
    // the vibration test is only offered from Settings → Phone setup since the shorter setup (owner 2026-11-26/27)
    @Test fun vibrationQuestion() = shot(SetupGuide.single(CheckId.VIBRATION).vibrationPlayed(), phone = located)
    @Test fun vibrationNotFelt() =
        shot(SetupGuide.single(CheckId.VIBRATION).vibrationPlayed().vibrationAnswer(Felt.NO), phone = located)
    // the brand page comes at the first „Los geht's“, not at the first start
    @Test fun samsungSteps() = brand("samsung")
    /** The other brands' steps stand in the app too (captain 2026-12-12). */
    @Test fun xiaomiSteps() = brand("xiaomi")
    @Test fun huaweiSteps() = brand("huawei")
    @Test fun oneplusSteps() = brand("oneplus")
    private fun brand(maker: String) = samsung.copy(manufacturer = maker).let { shot(SetupGuide.of(Purpose.BEFORE_TOUR, it), phone = it) }
    /** „Später“ at the notifications: one sentence, once, OK goes on (Chriss 2026-11-29). */
    @Test fun notificationsPutOff() {
        val off = located.copy(notificationsOn = false)
        shot(SetupGuide.of(Purpose.BEFORE_TOUR, off)!!.putOff(), phone = off)
    }
    @Test fun endSomeLater() {
        val restricted = located.copy(backgroundRestricted = true)
        shot(SetupGuide.of(Purpose.BEFORE_TOUR, restricted)!!.putOff(), phone = restricted)
    }

    private val settingsPhone = samsung.copy(notificationsOn = false, vibrationFelt = Felt.UNKNOWN, unusedReset = ResetStatus.ON, brandDone = true)
    @Test fun settingsPage() = settings(settingsPhone)
    /** The same page further down (it scrolls): vibration, battery, the brand and the unused-app reset. */
    @Test fun settingsPageLower() = settings(settingsPhone,
        only = setOf(CheckId.VIBRATION, CheckId.BATTERY, CheckId.BRAND, CheckId.UNUSED_RESET))

    /** No vibrator (neutral "Not on this phone") and a battery saver that keeps GPS (its own ✓ text) – those rows only. */
    @Test fun settingsPageNoVibratorSaverOn() =
        settings(located.copy(hasVibrator = false, powerSave = true, locationSaverMode = LocationSaverMode.THROTTLE_SCREEN_OFF),
            only = setOf(CheckId.VIBRATION, CheckId.BATTERY, CheckId.BATTERY_SAVER))

    private fun settings(p: PhoneState, only: Set<CheckId>? = null) = paparazzi.snapshot {
        val checks = PhoneCheck.all(p).filter { only == null || it.id in only }
        OnPathTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(top = 24.dp)) { PhoneSetupSection(checks, p, onFix = {}, onTestVibration = {}) } } }
    }
}

/** The same pages in German. */
class SetupScreenshotGermanTest : SetupScreenshotTest() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}

/** Older users: the phone's font size at its largest (2.0) – the pages scroll, nothing is cut. */
class SetupScreenshotLargeFontTest : SetupScreenshotTest() {
    @get:Rule override val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(fontScale = 2.0f))
}
