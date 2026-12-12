package com.onpath.app.update

import android.app.Activity
import android.app.Application
import android.provider.Settings
import com.onpath.app.data.Prefs
import com.onpath.app.ui.AppUpdates
import com.onpath.app.ui.AppViewModel.UpdateState
import com.onpath.app.ui.NoticeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * Install tapped without Android's install permission: OnPath opens the permission screen, and when the user comes
 * back with it granted the download starts once by itself. Back without it: nothing, no second hint. The request is
 * used up either way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // native SQLite would load a native runtime that breaks Paparazzi (layoutlib) in the same test JVM
class UpdateContinuesAfterPermissionTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Job())
    private var allowed = false
    private val said = mutableListOf<String>()
    private val unsaid = mutableListOf<String>()
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val rel = AppUpdater.Release("9.9.9", "", "https://invalid.invalid/onpath.apk", 1, "")

    private fun updates() = AppUpdates(app, scope, Prefs(app), recording = { false },
        say = { text, _: NoticeKind -> said += text },
        unsay = { unsaid += it }, canInstall = { allowed }).also { it.update = UpdateState.Available(rel) }

    @After fun stop() = scope.cancel()

    private fun tapInstallWithoutPermission(u: AppUpdates) {
        u.install(from = activity)
        assertEquals("one hint", 1, said.size)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, shadowOf(activity).nextStartedActivity.action)
        assertEquals("nothing downloads yet", UpdateState.Available(rel), u.update)
    }

    @Test
    fun backWithThePermissionTheDownloadStartsByItself() {
        val u = updates()
        tapInstallWithoutPermission(u)
        allowed = true
        u.backFromPermission(activity)
        assertTrue("the download started by itself", u.update is UpdateState.Downloading)
        assertEquals("no second hint", 1, said.size)
        assertEquals("the hint goes, the progress shows instead", said, unsaid)
    }

    @Test
    fun backWithoutThePermissionNothingHappensAndTheRequestIsUsedUp() {
        val u = updates()
        tapInstallWithoutPermission(u)
        u.backFromPermission(activity)
        assertEquals(UpdateState.Available(rel), u.update)
        assertEquals("no second hint", 1, said.size)
        assertTrue("the hint stays: it is still true", unsaid.isEmpty())
        allowed = true // granted later from Android's settings: the next return does not start it by itself
        u.backFromPermission(activity)
        assertEquals(UpdateState.Available(rel), u.update)
    }

    @Test
    fun aReturnWithoutARequestDoesNothing() {
        allowed = true
        val u = updates()
        u.backFromPermission(activity)
        assertEquals(UpdateState.Available(rel), u.update)
        assertTrue(said.isEmpty())
    }
}
