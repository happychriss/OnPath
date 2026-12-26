package com.onpath.app.e2e

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Prefs
import com.onpath.app.setup.LocationGrant
import com.onpath.app.setup.PhoneState
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_bar_go
import com.onpath.strings.setup_first_loc_why
import com.onpath.strings.setup_later
import com.onpath.strings.setup_loc_title
import com.onpath.strings.setup_some_later_title
import com.onpath.strings.setup_step_of
import com.onpath.strings.welcome_yours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first start: the welcome page once (Chriss 2026-12-25), then the first missing step; nothing missing, no page.
 * The test app has the location (Android's dialog cannot be answered), so the phone's state is told to the guide.
 */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
class FirstStartE2ETest : E2EBase() {
    private val prefs get() = Prefs(InstrumentationRegistry.getInstrumentation().targetContext)
    private fun phone(f: (PhoneState) -> PhoneState) = scenario.onActivity { vm(it).setup.updatePhone(f(vm(it).setup.phone)) }
    private fun open(): Boolean { var o = false; scenario.onActivity { o = vm(it).setup.setupOpen }; return o }

    @Test fun nothingMissingShowsNoPage() {
        launch { prefs.setupWelcomeSeen = false }
        assertFalse("the location is allowed: no page", open())
        var seen = false
        scenario.onActivity { seen = vm(it).prefs.setupWelcomeSeen }
        assertTrue("asked once", seen)
    }

    @Test fun theFirstPageIsTheLocationAndLaterGoesOn() {
        launch { prefs.setupWelcomeSeen = false }
        scenario.onActivity { vm(it).prefs.setupWelcomeSeen = false; vm(it).prefs.welcomePageSeen = false }
        phone { it.copy(location = LocationGrant.NONE, locationAskBlocked = false) }
        scenario.onActivity { vm(it).setup.firstStart() }
        waitUntil("the welcome page", 5_000) { device.findObject(By.text(Txt.s(Res.string.welcome_yours))) != null }
        assertTrue("the location page waits behind it", device.findObject(By.text(Txt.s(Res.string.setup_loc_title))) == null)
        shot("welcome-page")
        device.findObject(By.text(Txt.s(Res.string.plan_bar_go))).click()
        waitUntil("the location page", 5_000) { device.findObject(By.text(Txt.s(Res.string.setup_first_loc_why))) != null }
        assertTrue(device.findObject(By.text(Txt.s(Res.string.setup_loc_title))) != null)
        assertTrue("one step: no counter", device.findObject(By.textStartsWith(Txt.s(Res.string.setup_step_of, 1, 2).substringBefore("1"))) == null)
        shot("first-start")
        device.findObject(By.text(Txt.s(Res.string.setup_later))).click()
        waitUntil("the end page", 5_000) { device.findObject(By.text(Txt.s(Res.string.setup_some_later_title))) != null }
        var seen = false
        scenario.onActivity { seen = vm(it).prefs.setupWelcomeSeen }
        assertEquals("once", true, seen)
        // the next start with nothing answered but „Los geht's“: the welcome does not come again
        scenario.onActivity { vm(it).setup.closeSetup(); vm(it).prefs.setupWelcomeSeen = false; vm(it).setup.firstStart(); seen = vm(it).setup.welcomeOpen }
        assertFalse("the welcome page is shown once", seen)
    }
}
