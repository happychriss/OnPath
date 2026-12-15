package com.onpath.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    private val json = """
        {"tag_name":"v0.4.1","name":"OnPath 0.4.1","draft":false,"html_url":"https://github.com/happychriss/OnPath/releases/tag/v0.4.1",
         "body":"- Trail names\n- Update button",
         "assets":[{"name":"SHA256SUMS","browser_download_url":"https://x/SHA256SUMS","size":100},
                   {"name":"onpath-0.4.1.apk","browser_download_url":"https://x/onpath-0.4.1.apk","size":32000000}]}
    """.trimIndent()

    @Test fun parsesApkAsset() {
        val r = AppUpdater.parseRelease(json)!!
        assertEquals("0.4.1", r.version)
        assertEquals("https://x/onpath-0.4.1.apk", r.apkUrl)
        assertEquals(32000000L, r.apkSize)
        assertTrue(r.notes.startsWith("- Trail names"))
    }

    /** Review Arch 6: the asset's sha256 (GitHub's `digest`) is checked before the installer; none known = size only. */
    @Test fun apkChecksumFromTheAssetDigest() {
        val h = "ab".repeat(32)
        val withDigest = json.replace(""""size":32000000}""", """"size":32000000,"digest":"sha256:$h"}""")
        assertEquals(h, AppUpdater.parseRelease(withDigest)!!.apkSha256)
        assertNull(AppUpdater.parseRelease(json)!!.apkSha256)
        assertNull(AppUpdater.parseRelease(json.replace(""""size":32000000}""", """"size":32000000,"digest":null}"""))!!.apkSha256)
    }

    /** Field bug 2026-11-08: the API asset address (by the asset's id) is the fallback when the browser address fails. */
    @Test fun apiAssetAddressFromTheAssetId() {
        val api = "https://api.github.com/repos/happychriss/OnPath/releases/assets/722452382"
        val withApi = json.replace(""""size":32000000}""", """"size":32000000,"id":722452382,"url":"$api"}""")
        assertEquals(api, AppUpdater.parseRelease(withApi)!!.apkApiUrl)
        assertEquals(listOf("api", "browser"), AppUpdater.sources(AppUpdater.parseRelease(withApi)!!).map { it.kind })
        assertNull(AppUpdater.parseRelease(json)!!.apkApiUrl)
        // an address that does not belong to the asset's id (or is not the API) is not used
        assertNull(AppUpdater.parseRelease(withApi.replace("\"id\":722452382", "\"id\":1"))!!.apkApiUrl)
        assertNull(AppUpdater.parseRelease(withApi.replace("https://api.github.com/", "https://evil.example/"))!!.apkApiUrl)
        assertEquals(listOf("browser"), AppUpdater.sources(AppUpdater.parseRelease(json)!!).map { it.kind })
    }

    @Test fun releaseWithoutApkIsIgnored() =
        assertNull(AppUpdater.parseRelease("""{"tag_name":"v1.0.0","assets":[{"name":"notes.txt","browser_download_url":"u","size":1}]}"""))

    @Test fun draftIsIgnored() = assertNull(AppUpdater.parseRelease(json.replace("\"draft\":false", "\"draft\":true")))

    @Test fun versionComparison() {
        assertTrue(AppVersions.isNewer("0.4.1", "0.4.0"))
        assertTrue(AppVersions.isNewer("v0.10.0", "0.9.9"))
        assertTrue(AppVersions.isNewer("1.0", "0.9.12"))
        assertFalse(AppVersions.isNewer("0.4.0", "0.4.0"))
        assertFalse(AppVersions.isNewer("0.3.9", "0.4.0"))
        assertFalse(AppVersions.isNewer("0.4.0-beta", "0.4.0"))
    }

    @Test fun autoCheckOncePerDay() {
        val day = 24L * 3600 * 1000
        assertTrue(AppUpdater.dueForAutoCheck(0, day + 1))
        assertFalse(AppUpdater.dueForAutoCheck(day, day + 1000))
    }
}
