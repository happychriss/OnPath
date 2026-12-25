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

    @Test fun welcomePage() = paparazzi.snapshot { OnPathTheme { WelcomePage {} } }
    @Test fun firstStartThreeSteps() = three.let { shot(SetupGuide.of(Purpose.FIRST_SETUP, it, voiceOn = true), phone = it) }
    private val three get() = fresh.copy(locationOn = false, voice = com.onpath.app.setup.VoiceStatus.MISSING)
    @Test fun locationBlocked() =
        shot(SetupGuide.of(Purpose.LOCATE, fresh)!!.denied(CheckId.LOCATION), phone = fresh.copy(locationAskBlocked = true))
    // the vibration test is only offered from Settings → Phone setup since the shorter setup (owner 2026-11-26/27)
    @Test fun vibrationQuestion() = shot(SetupGuide.single(CheckId.VIBRATION).vibrationPlayed(), phone = located)
    // the brand page comes at the first „Los geht's“, not at the first start
    @Test fun samsungSteps() = brand("samsung")
    private fun brand(maker: String) = samsung.copy(manufacturer = maker).let { shot(SetupGuide.of(Purpose.BEFORE_TOUR, it), phone = it) }

    private val settingsPhone = samsung.copy(notificationsOn = false, vibrationFelt = Felt.UNKNOWN, unusedReset = ResetStatus.ON, brandDone = true)
    @Test fun settingsPage() = settings(settingsPhone)
    /** The same page further down (it scrolls): vibration, battery, the brand and the unused-app reset. */
    @Test fun settingsPageLower() = settings(settingsPhone,
        only = setOf(CheckId.VIBRATION, CheckId.BATTERY, CheckId.BRAND, CheckId.UNUSED_RESET))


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

class SetupScreenshotEnglishTest : SetupScreenshotTest() {
    @Before fun english() = Locale.setDefault(Locale.US)
}

class SetupScreenshotSmallEnglishTest : SetupScreenshotTest() {
    @get:Rule override val paparazzi = Paparazzi(deviceConfig = DeviceConfig.NEXUS_4)
}
