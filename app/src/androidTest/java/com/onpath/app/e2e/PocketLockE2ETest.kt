package com.onpath.app.e2e

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.domain.AppMode
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.SettingsPage
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A hand near the phone must not turn the screen off while a tour on foot runs and the user taps about: the proximity lock
 * ("OnPath:pocket" in Android's power service) is not held by an uncovered phone in the hand –
 *  - on OnPath's own „Standort teilen“ page (Chriss on the Pixel 8, 2026-11-29 21:17: held there, two hands of 0.7 s = black),
 *  - under Android's share sheet (owner's Pixel 2026-11-28, 0c50fdd6d).
 */
@RunWith(AndroidJUnit4::class)
class PocketLockE2ETest : E2EBase() {
    private val meran = GeoPoint(46.67135, 11.16464)

    @Before fun setUp() { device.executeShellCommand("appops set com.android.shell android:mock_location allow") }
    @After fun stopRecording() {
        try { scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
    }

    private fun locked() = Regex("PROXIMITY_SCREEN_OFF_WAKE_LOCK\\s+'OnPath:pocket'").containsMatchIn(device.executeShellCommand("dumpsys power"))

    private fun hikeFollowed() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("no proximity sensor here", ctx.getSystemService(PowerManager::class.java).isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) &&
            (ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_PROXIMITY) != null)
        launch()
        scenario.onActivity { val v = vm(it); v.placeAdd.addPoint(meran); v.placeAdd.addPoint(GeoPoint(meran.lat + 0.004, meran.lon + 0.004)) }
        waitUntil("the plan has a line", 60_000) { var ok = false; scenario.onActivity { ok = !vm(it).planRun.routing && vm(it).route != null }; ok }
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("a route is followed in Navigate", 30_000) { var ok = false
            scenario.onActivity { val v = vm(it); ok = v.tourSession.mode == AppMode.NAVIGATE && v.tourFollow.followLine != null && v.recState.value != null }; ok }
        scenario.onActivity { org.junit.Assert.assertEquals("on foot", Activity.HIKE, vm(it).planRoute.activity) }
        pause(1_500, "the pocket guard starts")
    }

    @Test fun theSharePageOfTheAppHoldsNoLock() {
        hikeFollowed()
        scenario.onActivity { vm(it).settingsSlice.settingsPage = SettingsPage.LIVE; vm(it).settingsSlice.showSettings = true }
        pause(2_000, "the page is in front")
        assertFalse("„Standort teilen“: an uncovered phone holds the proximity lock", locked())
    }

    @Test fun androidsShareSheetHoldsNoLock() {
        hikeFollowed()
        scenario.onActivity { it.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "x"), "x")) }
        pause(3_000, "the share sheet is in front")
        assertFalse("the share sheet: the proximity lock is held", locked())
        device.pressBack()
    }
}
