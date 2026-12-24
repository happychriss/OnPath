package com.onpath.app.debug

import android.content.Context
import com.onpath.app.BuildConfig
import java.io.FileNotFoundException

/**
 * Which app this is, in one line (owner: the closed test's app and „OnPath Test“ stand side by side on one
 * phone, and a problem report must say where it comes from). First line of `diagnostics.json` ([Diagnostics.export]).
 */
object BuildName {
    /** The debug build's id ends in this (app/build.gradle.kts, buildTypes.debug). */
    const val TEST_SUFFIX = ".test"

    /** True in „OnPath Test“ only. */
    val isTest: Boolean get() = isTest(BuildConfig.APPLICATION_ID)

    fun isTest(applicationId: String): Boolean = applicationId.endsWith(TEST_SUFFIX)

    /** The commit a test build was made from: prerelease.yml writes it into the debug assets, no other build has the file. */
    const val COMMIT_ASSET = "build.txt"

    /** The test build's tag („test-b3b00d6d8“, as on GitHub) – two test builds carry the same version; null in every other build. */
    fun testTag(context: Context): String? = try {
        testTag(context.assets.open(COMMIT_ASSET).bufferedReader().use { it.readText() })
    } catch (_: FileNotFoundException) {
        null // expected: a release, the Play app, a local build
    } catch (e: Exception) {
        Problems.warn("update", "The test build's commit is not readable", e)
        null
    }

    fun testTag(commit: String): String? = commit.trim().takeIf { COMMIT.matches(it) }?.let { "test-${it.take(9)}" }

    private val COMMIT = Regex("[0-9a-f]{40}")

    /** Settings → About: „0.18.20 (build 1820)“, in a test build with its tag. */
    fun version(context: Context): String = version(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, testTag(context))

    fun version(versionName: String, versionCode: Int, testTag: String?): String =
        "$versionName (build $versionCode)" + (testTag?.let { " · $it" } ?: "")

    fun line(context: Context): String =
        line(BuildConfig.APPLICATION_ID, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.MAP_SERVER_ENV, testTag(context))

    /** „OnPath Test · com.onpath.app.test · 0.18.20 (1820) · maps: test · test-b3b00d6d8“. Pure. */
    fun line(applicationId: String, versionName: String, versionCode: Int, maps: String, testTag: String? = null): String =
        "${if (isTest(applicationId)) "OnPath Test" else "OnPath"} · $applicationId · $versionName ($versionCode) · maps: $maps" +
            (testTag?.let { " · $it" } ?: "")
}
