package com.onpath.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A-003 – the Google Play build (build type "play"): no own updater (Play forbids an app that updates itself past the
 * store), no REQUEST_INSTALL_PACKAGES, no GitHub update row in Settings → Privacy. The GitHub build (debug, what
 * release.yml publishes as the APK) stays as it is. tools/dev/play_bundle.sh checks the built bundle too.
 */
class PlayBuildTest {
    private fun src(p: String) = File(p).readText()
    private val gradle = src("build.gradle.kts")

    @Test fun theGithubBuildKeepsItsUpdater() {
        // the unit tests run the debug variant = the GitHub APK
        assertEquals(true, com.onpath.app.BuildConfig.SELF_UPDATE)
        assertTrue(gradle.contains("buildConfigField(\"boolean\", \"SELF_UPDATE\", \"true\")"))
        assertTrue(src("src/main/AndroidManifest.xml").contains("android.permission.REQUEST_INSTALL_PACKAGES"))
    }

    @Test fun thePlayBuildHasNoUpdaterAndNoInstallPermission() {
        val play = gradle.substringAfter("create(\"play\") {").substringBefore("\n        }\n")
        assertTrue(play, play.contains("buildConfigField(\"boolean\", \"SELF_UPDATE\", \"false\")"))
        assertTrue(play, play.contains("isDebuggable = false"))
        val manifest = src("src/play/AndroidManifest.xml")
        assertTrue(manifest, Regex("""android\.permission\.REQUEST_INSTALL_PACKAGES"\s+tools:node="remove"""").containsMatchIn(manifest))
    }

    @Test fun theTestAppLivesNextToThePlayApp() {
        // the unit tests run debug = „OnPath Test“; the Play app keeps com.onpath.app (an id at Google Play never changes)
        assertEquals("com.onpath.app.test", com.onpath.app.BuildConfig.APPLICATION_ID)
        assertEquals("OnPath Test", com.onpath.app.BuildConfig.BACKUP_FOLDER)
        assertEquals("plan-test.onpath.earth", com.onpath.app.BuildConfig.PLANNER_HOST)
        assertTrue(gradle.contains("applicationId = \"com.onpath.app\""))
        val play = gradle.substringAfter("create(\"play\") {").substringBefore("\n        }\n")
        assertTrue(play, "applicationIdSuffix" !in play && "BACKUP_FOLDER" !in play && "plannerHost" !in play)
        val defaults = gradle.substringAfter("defaultConfig {").substringBefore("\n    }")
        assertTrue(defaults.contains("resValue(\"string\", \"app_name\", \"OnPath\")"))
        assertTrue(defaults.contains("buildConfigField(\"String\", \"BACKUP_FOLDER\", quoted(\"OnPath\"))"))
        assertTrue(defaults.contains("buildConfigField(\"String\", \"PLANNER_HOST\", quoted(\"plan.onpath.earth\"))"))
    }

    @Test fun playUsesTheProductionMapServerAndDebugStaysOnTest() {
        val play = gradle.substringAfter("create(\"play\") {").substringBefore("\n        }\n")
        assertTrue(play, play.contains("MAP_SERVER_ENV\", quoted(\"production\")"))
        assertTrue(play, play.contains("onpath.mapServer.production"))
        assertTrue(gradle.contains("mapSetting(\"onpath.mapKey.production\""))
        assertFalse(play, play.contains("onpath.mapKey.test") || play.contains("quoted(\"test\")"))
        val debug = gradle.substringAfter("debug {").substringBefore("\n        }\n")
        assertTrue(debug, debug.contains("MAP_SERVER_ENV\", quoted(\"test\")"))
        assertTrue(debug, debug.contains("onpath.mapKey.test"))
        // a play task without the key must fail
        assertTrue(gradle.contains("generatePlayBuildConfig") && gradle.contains("key.isBlank()"))
    }

    @Test fun everyUpdaterPathAsksSelfUpdate() {
        // check, download, install and Settings → Updates all hang on updatesEnabled
        val updates = src("src/main/java/com/onpath/app/ui/AppUpdates.kt")
        assertTrue(updates.contains("com.onpath.app.BuildConfig.SELF_UPDATE && !com.onpath.app.update.AppUpdater.installedFromPlay(app)"))
        assertTrue(updates.contains("if (!updatesEnabled ||"))
        assertTrue(src("src/main/java/com/onpath/app/MainActivity.kt").contains("update = vm.updates.update.takeIf { vm.updates.updatesEnabled }"))
        // the privacy list names GitHub only where the updater exists
        val privacy = src("src/main/java/com/onpath/app/ui/PrivacyByAction.kt").substringAfter("val PRIVACY_ACTIONS")
        assertTrue(privacy.contains("Txt.s(Res.string.settings_privacy_det_update)).takeIf { com.onpath.app.BuildConfig.SELF_UPDATE }"))
    }

    @Test fun theUploadKeyNeverLivesInTheRepository() {
        // the upload key + its passwords live in .secrets/ on the owner's machine (docs/play-build.md), gitignored
        assertTrue(gradle.contains("System.getenv(\"ONPATH_SECRETS\") ?: \".secrets\""))
        assertTrue(gradle.contains("signingConfig = signingConfigs.findByName(\"upload\")"))
        val ignore = File("../.gitignore").readLines().map { it.trim().removePrefix("/") }
        assertTrue(".secrets/ in .gitignore", ".secrets/" in ignore)
        assertTrue("dist/ in .gitignore", "dist/" in ignore)
        val tracked = File("..").walkTopDown()
            .onEnter { it.name !in setOf("build", ".git", ".gradle", ".claude", ".secrets", "dist", "snapshots", "node_modules") }
            .filter { it.isFile && (it.extension == "jks" || it.extension == "keystore") }.map { it.name }.toList()
        assertEquals("only the test key", listOf("onpath-test.keystore"), tracked.distinct())
    }
}
