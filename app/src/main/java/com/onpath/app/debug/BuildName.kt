package com.onpath.app.debug

import com.onpath.app.BuildConfig

/**
 * Which app this is, in one line (Chriss 2026-12-12: the closed test's app and „OnPath Test“ stand side by side on one
 * phone, and a problem report must say where it comes from). First line of `diagnostics.json` ([Diagnostics.export]).
 */
object BuildName {
    /** The debug build's id ends in this (app/build.gradle.kts, buildTypes.debug). */
    const val TEST_SUFFIX = ".test"

    /** True in „OnPath Test“ only. */
    val isTest: Boolean get() = isTest(BuildConfig.APPLICATION_ID)

    fun isTest(applicationId: String): Boolean = applicationId.endsWith(TEST_SUFFIX)

    fun line(): String = line(BuildConfig.APPLICATION_ID, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
        BuildConfig.GIT_HASH, BuildConfig.MAP_SERVER_ENV)

    /** „OnPath Test · com.onpath.app.test · 0.18.20 (1820) · git 9122904cd · maps: test“. Pure. */
    fun line(applicationId: String, versionName: String, versionCode: Int, gitHash: String, maps: String): String =
        "${if (isTest(applicationId)) "OnPath Test" else "OnPath"} · $applicationId · $versionName ($versionCode) · git $gitHash · maps: $maps"
}
