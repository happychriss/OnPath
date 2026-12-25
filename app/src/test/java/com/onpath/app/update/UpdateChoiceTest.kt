package com.onpath.app.update

import com.onpath.app.debug.Problems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * Developer tools → „Interne Updates“ (captain 2026-12-05): which release the automatic and the manual check offer.
 * A release with the switch OFF = only the latest release; with it ON, and a test build always = the newest entry of the list after the own one
 * that fits, and the latest release as fallback whenever the list offers nothing.
 */
class UpdateChoiceTest {
    private val running = UpdateChoice.Running("0.18.19", 77, testTag = null)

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

    /**
     * Field bug Chriss 2026-12-25: „OnPath Test“ was test-582b68f8a and said „neueste Version“ while test-50ae6d481 was
     * out. A test build looks for the next one whatever the switch says (the list in GitHub's order: by name, not by time).
     */
    @Test fun aTestBuildFindsTheNextOneWithoutTheSwitch() {
        fun e(tag: String, at: String) = entry(tag, at, "base: 0.18.24 (1824)")
        val l = list(e("test-780b10d59", "2026-12-25T16:35:52Z"), e("test-582b68f8a", "2026-12-25T05:27:22Z"),
            e("test-50ae6d481", "2026-12-25T17:26:39Z"), e("test-0a2ff185b", "2026-12-25T10:11:34Z"), entry("v0.18.24", "2026-12-24T08:58:00Z"))
        fun offered(own: String?) = UpdateChoice.choose(false, UpdateChoice.Running("0.18.24", 1824, own), { release("v0.18.24") }, { l })?.version
        assertEquals("test-50ae6d481", offered("test-582b68f8a"))
        assertNull("the newest itself", offered("test-50ae6d481"))
        assertEquals("the own one is gone from the list", "test-50ae6d481", offered("test-123456789"))
        assertNull("a release with the switch off", offered(null))
    }

    /** test-c on top is still in its emulator probe: passed over, test-b behind it is offered; older ones never are. */
    @Test fun aBuildStillInItsProbeDoesNotHideTheOneBefore() {
        val a = entry("test-a", "2026-12-05T10:00:00Z", goodBase)
        val c = entry("test-c", "2026-12-05T14:00:00Z", "probe running")
        val own = running.copy(testTag = "test-a")
        assertEquals("test-b", on(list(c, entry("test-b", "2026-12-05T12:00:00Z", goodBase), a), own, noLatest)?.version)
        assertNull(on(list(c, a, entry("test-0", "2026-12-05T09:00:00Z", goodBase)), own))
    }

    /** The base line comes about 20 minutes after `published_at`: who installs test-a in between is still offered test-b. */
    @Test fun aBuildInstalledBeforeTheNextOnesBaseLineIsStillOfferedIt() {
        val own = running.copy(testTag = "test-a")
        fun l(aBody: String, bBody: String) = list(entry("test-b", "2026-12-05T12:00:00Z", bBody), entry("test-a", "2026-12-05T10:00:00Z", aBody))
        assertNull("not probed yet", on(l(goodBase, "probe running"), own))
        assertEquals("test-b", on(l(goodBase, goodBase), own, noLatest)?.version)
        assertEquals("the own one never got its line", "test-b", on(l("no line", goodBase), own, noLatest)?.version)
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
        assertEquals("0.18.20", on(list(entry("test-abc", "2026-12-05T09:00:00Z", "base: 0.18.18 (76)")), latest = { release("v0.18.20") })?.version)
        assertEquals("0.18.20", on(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase)),
            running.copy(testTag = "test-abc"), latest = { release("v0.18.20") })?.version)
        assertEquals("the release is offered from the list itself", "0.18.20", on(unfit, latest = noLatest)?.version)
        assertNull(on(list(entry("test-abc", "2026-12-05T12:00:00Z", "no base line")), latest = { release("v0.18.19") }))
    }

    /** Only drafts or no APK asset → nothing from the list. */
    @Test fun onOnlyDraftsOrNoApkOffersNothing() {
        assertNull(UpdateChoice.fromList(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase, draft = true),
            entry("v0.18.20", "null", draft = true)), running))
        assertNull(UpdateChoice.fromList(list(entry("test-abc", "2026-12-05T12:00:00Z", goodBase, apk = false),
            entry("v0.18.20", "2026-12-05T13:00:00Z", apk = false)), running))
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
        // an empty list or an entry without a readable date does not tell either – but a newer build beside it is offered
        val noDate = entry("test-xyz", "soon", goodBase)
        for (l in listOf("[]", "[null]", list(noDate))) {
            Problems.clear()
            try { on(l, latest = { release("v0.18.19") }); fail(l) } catch (e: AppUpdater.ServerBusy) { assertTrue(warned("release list")) }
        }
        assertEquals("test-abc", on(list(noDate, entry("test-abc", "2026-12-05T12:00:00Z", goodBase)), latest = noLatest)?.version)
    }
}
