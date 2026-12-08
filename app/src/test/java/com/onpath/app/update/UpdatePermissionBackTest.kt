package com.onpath.app.update

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * Back from Android's „Install unknown apps“ screen returns to OnPath: opened from the Activity, the screen joins
 * OnPath's task (no NEW_TASK). With NEW_TASK it joins the Settings app's task, and Back shows whatever Settings page was
 * open there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // native SQLite would load a native runtime that breaks Paparazzi (layoutlib) in the same test JVM
class UpdatePermissionBackTest {

    @Test
    fun fromTheActivityTheScreenJoinsOnPathsTask() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val i = AppUpdater.permissionIntent(activity)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, i.action)
        assertEquals("package:${activity.packageName}", i.dataString)
        assertEquals("no NEW_TASK: Back returns to OnPath", 0, i.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun withoutAnActivityItStillOpens() {
        val app: Application = RuntimeEnvironment.getApplication()
        assertTrue("a non-Activity context must start it in a task of its own",
            AppUpdater.permissionIntent(app).flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
