package com.onpath.app.debug

import android.Manifest
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.onpath.app.BuildConfig
import com.onpath.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/** The Play app as it is built (testPlayUnitTest, docs/play-build.md): no way to send a diagnosis, no updater, its own names. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class PlayVariantTest {
    @Test fun thePlayAppSendsNoDiagnosisAndUpdatesOnlyThroughPlay() {
        val app: Application = RuntimeEnvironment.getApplication()
        // the lookup sees the Play app's own share target, so „none“ below means none
        assertEquals(listOf(MainActivity::class.java.name), DiagnosisEntries.shareTargets(app, "application/gpx+xml"))
        assertEquals("no share target for a screenshot", emptyList<String>(), DiagnosisEntries.shareTargets(app, "image/png"))
        assertFalse("nothing at the app's icon", DiagnosisEntries.shortcuts(app))

        assertFalse(BuildConfig.SELF_UPDATE)
        assertFalse(BuildConfig.DEBUG)
        assertEquals("not debuggable", 0, app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertFalse(asked.toString(), Manifest.permission.REQUEST_INSTALL_PACKAGES in asked)

        assertEquals("com.onpath.app", BuildConfig.APPLICATION_ID)
        assertEquals("OnPath", BuildConfig.BACKUP_FOLDER)
        assertEquals("plan.onpath.earth", BuildConfig.PLANNER_HOST)
        assertEquals("https://plan.onpath.earth/segments/", com.onpath.app.data.SegmentDownloader.BASE_URL)
        assertEquals("production", BuildConfig.MAP_SERVER_ENV)
        // OnPath's own search is on trial in „OnPath Test“ only: this app asks Photon alone, as before
        assertEquals(null, com.onpath.app.search.OwnSearch.url())
        assertTrue(com.onpath.app.search.OnlineServices.main("x", com.onpath.app.search.OwnSearch.url()) is com.onpath.app.search.PhotonProvider)
    }
}
