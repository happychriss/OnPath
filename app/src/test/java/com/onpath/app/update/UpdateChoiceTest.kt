package com.onpath.app.update

import com.onpath.app.debug.Problems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant

/**
 * Developer tools → „Interne Updates“ (captain 2026-12-05): which release the automatic and the manual check offer.
 * Switch OFF = the old path unchanged; ON = the newest release of the list, test builds only under rules (a)–(c),
 * and the OFF path as fallback whenever the list offers nothing.
 */
class UpdateChoiceTest {
    private val installed = Instant.parse("2026-12-05T10:00:00Z").toEpochMilli()
    private val running = UpdateChoice.Running("0.18.19", 77, installedAtMs = installed)

    @Before fun clean() = Problems.clear()

    private fun entry(tag: String, published: String, body: String = "", draft: Boolean = false, apk: Boolean = true) = """
        {"tag_name":"$tag","draft":$draft,"prerelease":${tag.startsWith("test-")},"published_at":${if (published == "null") "null" else "\"$published\""},
         "html_url":"https://github.com/o/r/releases/tag/$tag","body":${org.json.JSONObject.quote(body)},
         "assets":[${if (apk) """{"name":"onpath-$tag.apk","browser_download_url":"https://x/$tag.apk","size":1000}""" else
                     """{"name":"SHA256SUMS","browser_download_url":"https://x/s","size":10}"""}]}
    """.trimIndent()

    private fun list(vararg e: String) = "[${e.joinToString(",")}]"
    private fun release(tag: String) = AppUpdater.parseRelease(entry(tag, "2026-12-01T00:00:00Z"))!!

    /** A fetchLatest that must not be called. */
    private val noLatest: () -> AppUpdater.Release? = { fail("latest must not be read"); null }
    private val goodBase = "Test build\nbase: 0.18.19 (77)\n"

    private fun on(listJson: String, r: UpdateChoice.Running = running, latest: () -> AppUpdater.Release? = { null }) =
        UpdateChoice.choose(true, r, latest, { listJson })

    private fun warned(part: String) = Problems.snapshot().any { it.level == Problems.Level.WARN && it.area == "update" && part in it.message }

    // ------------------------------------------------------------------ switch OFF: today's path

    /** OFF reads only /releases/latest and compares versions exactly as the old AppUpdates code did. */
    @Test fun offOnlyReadsLatestWithTheOldCompare() {
        var listRead = false
        val cases = listOf("v0.18.20" to true, "v0.18.19" to false, "v0.18.18" to false)
        for ((tag, offered) in cases) {
            val r = release(tag)
            val got = UpdateChoice.choose(false, running, { r }, { listRead = true; "[]" })
            val old = if (AppVersions.isNewer(r.version, running.versionName)) r else null // the old code's line
            assertEquals(old, got)
            assertEquals(tag, offered, got != null)
        }
        assertNull(UpdateChoice.choose(false, running, { null }, { listRead = true; "[]" }))
        assertTrue("OFF must never read the release list", !listRead)
    }

    /** OFF: network errors still go up to the caller (manual check shows „failed“), as before. */
    @Test fun offNetworkErrorGoesUpAsBefore() {
        try {
            UpdateChoice.choose(false, running, { throw java.io.IOException("offline") }, { "[]" }); fail()
        } catch (e: java.io.IOException) { /* expected: the old path threw too */ }
    }

    /** OFF never offers a test build, even one that is newest (v0.18.19 has the same versionCode). */
    @Test fun offOffersNoTestBuild() {
        assertNull(UpdateChoice.choose(false, running, { release("v0.18.19") }, { list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)) }))
    }

    // ------------------------------------------------------------------ switch ON

    @Test fun onTestBuildPublishedAfterInstallIsOffered() {
        assertEquals("test-abc", on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)), latest = noLatest)?.version)
    }

    /** (a) by time: published before the install, or within the 2 minutes after it → not offered. */
    @Test fun onTestBuildOlderThanInstallIsNotOffered() {
        assertNull(on(list(entry("test-abc", "2026-12-05T09:00:00Z", goodBase))))
        assertNull(on(list(entry("test-abc", "2026-12-05T10:01:59Z", goodBase))))
        assertEquals("test-abc", on(list(entry("test-abc", "2026-12-05T10:02:01Z", goodBase)))?.version)
        assertNull("install time unknown", on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)), running.copy(installedAtMs = null)))
    }

    /** After a real install of a test build, (a) alone keeps it from being offered again (rule b dropped 2026-12-06). */
    @Test fun onSameTestBuildAfterItsInstallIsNotOffered() {
        val afterInstall = running.copy(installedAtMs = Instant.parse("2026-12-05T12:00:30Z").toEpochMilli())
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)), afterInstall))
    }

    /**
     * Pixel 7 2026-12-06 (test-725c9f7c2): the update was handed to Android, then stopped at Play Protect („Nicht
     * installieren“). The app still runs the older APK, so the same test build is offered again on the next check.
     */
    @Test fun onUpdateHandedToAndroidButNotInstalledIsOfferedAgain() {
        assertEquals("test-abc", on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)), running)?.version)
    }

    /** (c) without a readable base line: not offered + a warning in Problems. */
    @Test fun onMissingBaseLineIsNotOfferedAndWarns() {
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", "Test build, no base"))))
        assertTrue(warned("base"))
        Problems.clear()
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", "base: 0.18.19 (seventy)"))))
        assertTrue(warned("base"))
    }

    /**
     * The texts prerelease.yml writes: while the emulator probe runs, and after a red probe, the release has no base line
     * and is not offered; after a green probe it has one and is.
     */
    @Test fun aTestBuildIsOfferedOnlyAfterItsEmulatorProbeIsGreen() {
        val notes = "Internal test build of main abc for the owner's end-to-end test.\n\nChanges since test-xyz:\n- a fix"
        val probing = "Offered to phones with „Internal updates“ once the emulator probe is green.\n\n$notes"
        val red = "⚠ Emulator probe failure (start test, one plan) – not offered to phones: https://example/run\n\n$notes"
        val green = "Emulator probe green (start test, one plan): https://example/run\n\nbase: 0.18.19 (77)\n\n$notes"
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", probing))))
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", red))))
        assertEquals("test-abc", on(list(entry("test-abc", "2026-12-05T12:00:00Z", green)))?.version)
    }

    /** (c) a base versionCode below the app's own → not offered (never a downgrade); equal or higher → offered. */
    @Test fun onBaseVersionCodeLowerIsNotOffered() {
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", "base: 0.18.18 (76)"))))
        assertEquals("test-abc", on(list(entry("test-abc", "2026-12-05T12:00:00Z", "base: 0.18.20 (78)")))?.version)
        assertEquals(78, UpdateChoice.baseVersionCode("notes\r\nbase: 0.18.20 (78)\r\nmore"))
    }

    /** A v-release newer (published later) than a test build: the v-release is the newest entry, normal compare. */
    @Test fun onVReleaseNewerThanTestWinsByNormalCompare() {
        val l = list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase), entry("v0.18.20", "2026-12-05T13:00:00Z"))
        assertEquals("0.18.20", on(l, latest = noLatest)?.version)
        // the same v-release not newer than the app: nothing from the list, and the latest path agrees
        val same = list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase), entry("v0.18.19", "2026-12-05T13:00:00Z"))
        assertNull(on(same, latest = { release("v0.18.19") }))
    }

    /** Captain 1: an unfit newest test build never hides a real release – the latest v-release is still compared. */
    @Test fun onUnfitTestBuildFallsBackToLatestRelease() {
        val unfit = list(entry("test-abc", "2026-12-05T12:00:00Z", "no base line"), entry("v0.18.20", "2026-12-04T00:00:00Z"))
        assertEquals("0.18.20", on(unfit, latest = { release("v0.18.20") })?.version)
        assertEquals("0.18.20", on(list(entry("test-abc", "2026-12-05T09:00:00Z", goodBase)), latest = { release("v0.18.20") })?.version)
        val afterInstall = running.copy(installedAtMs = Instant.parse("2026-12-05T12:00:30Z").toEpochMilli())
        assertEquals("0.18.20", on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)),
            afterInstall, latest = { release("v0.18.20") })?.version)
        assertNull(on(unfit, latest = { release("v0.18.19") }))
    }

    /** Only drafts or no APK asset → nothing from the list. */
    @Test fun onOnlyDraftsOrNoApkOffersNothing() {
        assertNull(UpdateChoice.fromList(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase, draft = true),
            entry("v0.18.20", "null", draft = true)), running))
        assertNull(UpdateChoice.fromList(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase, apk = false),
            entry("v0.18.20", "2026-12-05T13:00:00Z", apk = false)), running))
        assertNull(UpdateChoice.fromList("[]", running))
        // a newer entry without an APK does not hide an older one with an APK
        assertEquals("test-abc", UpdateChoice.fromList(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase),
            entry("v0.18.20", "2026-12-05T13:00:00Z", apk = false)), running)?.version)
        // any other tag → nothing
        assertNull(UpdateChoice.fromList(list(entry("nightly-1", "2026-12-05T12:00:00Z", goodBase)), running))
    }

    /** Captain 3: malformed JSON or a network error → nothing from the list, a warning, then still the latest path; nothing newer there = not known, never „up to date“. */
    @Test fun onMalformedJsonOrNetworkErrorWarnsAndFallsBack() {
        assertEquals("0.18.20", on("{not json", latest = { release("v0.18.20") })?.version)
        assertTrue(warned("release list"))
        Problems.clear()
        assertEquals("0.18.20", on("""{"message":"API rate limit exceeded"}""", latest = { release("v0.18.20") })?.version)
        assertTrue(warned("release list"))
        Problems.clear()
        try {
            UpdateChoice.choose(true, running, { release("v0.18.19") }, { throw java.io.IOException("offline") }); fail()
        } catch (e: java.io.IOException) { assertEquals("offline", e.message) }
        assertTrue(warned("release list"))
    }

    // RED
    private val probing = "Offered to phones with „Internal updates“ once the emulator probe is green.\n\nnotes"
    @Test fun redA() {
        val l = list(entry("test-a", "2026-12-05T09:58:00Z", goodBase), entry("test-c", "2026-12-05T14:00:00Z", probing), entry("test-b", "2026-12-05T12:00:00Z", goodBase))
        assertEquals("test-b", on(l)?.version)
    }
    @Test fun redB() { // test-b published 12:00, its base line 12:19; test-a installed in between, 12:10
        val r = running.copy(installedAtMs = Instant.parse("2026-12-05T12:10:00Z").toEpochMilli())
        assertEquals("test-b", on(list(entry("test-a", "2026-12-05T09:58:00Z", goodBase), entry("test-b", "2026-12-05T12:00:00Z", goodBase)), r)?.version)
    }
    @Test fun redRealCase() {
        val l = list(entry("test-582b68f8a", "2026-12-25T05:27:22Z", "base: 0.18.24 (1824)"), entry("test-50ae6d481", "2026-12-25T17:26:39Z", "base: 0.18.24 (1824)"))
        val r = UpdateChoice.Running("0.18.24", 1824, installedAtMs = Instant.parse("2026-12-25T05:41:00Z").toEpochMilli())
        assertEquals("switch on", "test-50ae6d481", UpdateChoice.choose(true, r, { release("v0.18.24") }, { l })?.version)
        assertEquals("switch off", "test-50ae6d481", UpdateChoice.choose(false, r, { release("v0.18.24") }, { l })?.version)
    }
}
