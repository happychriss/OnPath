package com.onpath.app.update

import com.onpath.app.debug.Problems
import org.json.JSONArray
import org.json.JSONException

/**
 * Which release the updater offers – the one decision for the automatic (24 h) and the manual check
 * (Developer tools → „Interne Updates“, captain). Pure: the two GitHub reads come in as functions, so the
 * JVM tests drive every case without a network.
 *
 * - Switch OFF: exactly the old path – `/releases/latest`, offered iff [AppVersions.isNewer]; its errors go up as before.
 * - Switch ON: `/releases?per_page=10`, the newest entry by `published_at` that is no draft and has an APK asset:
 *   - tag `v…`: offered iff newer by the normal compare;
 *   - tag `test-…`: offered only if (a) published later than the running APK's install time + [INSTALL_GRACE_MS],
 *     (c) its text carries `base: <versionName> (<versionCode>)`
 *     with a versionCode ≥ the app's own;
 *   - nothing offered from the list (unfit test build, list error, unreadable answer, no entry): the OFF path
 *     still runs, so an unfit test build never hides a real release;
 *   - the list not read and no newer release: the list's error goes up – a newer test build may exist, so the answer is
 *     never "up to date".
 * Known limit (docs/team/release-cycle.md): (a) compares times, not commits.
 */
object UpdateChoice {
    /** The running app: its version, its versionCode and when its APK was installed (null = unknown). */
    data class Running(
        val versionName: String,
        val versionCode: Int,
        val installedAtMs: Long?,
    )

    /** Time after the install in which a test build counts as "the same build" (CI publishes a few seconds to a minute after the APK). */
    const val INSTALL_GRACE_MS = 2 * 60 * 1000L

    const val TEST_PREFIX = "test-"

    private val BASE_LINE = Regex("""(?m)^\s*base:\s*(\S+)\s*\((\d+)\)\s*$""")

    /**
     * The release to offer, or null. [fetchLatest] = `/releases/latest` (null = none with an APK; throws on network
     * errors – the caller reports those as today), [fetchList] = the JSON text of `/releases?per_page=10`. Null = up to
     * date; throws when that is not known.
     */
    fun choose(
        internal: Boolean,
        running: Running,
        fetchLatest: () -> AppUpdater.Release?,
        fetchList: () -> String,
    ): AppUpdater.Release? {
        var listError: Exception? = null
        if (internal) {
            val fromList = try {
                fromList(fetchList(), running)
            } catch (e: Exception) {
                Problems.warn("update", "Internal updates: release list not read; checking the latest release instead", e)
                listError = if (e is JSONException) AppUpdater.ServerBusy("GitHub's release list was not readable", e) else e
                null
            }
            if (fromList != null) return fromList
        }
        latestIfNewer(fetchLatest(), running)?.let { return it }
        listError?.let { throw it }
        return null
    }

    /** The OFF path's compare (unchanged): the latest release iff its version is newer. */
    fun latestIfNewer(latest: AppUpdater.Release?, running: Running): AppUpdater.Release? =
        latest?.takeIf { AppVersions.isNewer(it.version, running.versionName) }

    /** The list rule (switch ON); null = nothing offered from the list. Throws on JSON that is no release list. */
    fun fromList(json: String, running: Running): AppUpdater.Release? {
        val arr = JSONArray(json)
        var best: Pair<Long, org.json.JSONObject>? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("draft")) continue
            if (AppUpdater.parseRelease(o) == null) continue // no APK asset
            val at = publishedMs(o.optString("published_at")) ?: continue
            if (best == null || at > best.first) best = at to o
        }
        val (at, o) = best ?: return null
        val tag = o.optString("tag_name")
        val rel = AppUpdater.parseRelease(o) ?: return null
        return when {
            tag.startsWith("v") -> rel.takeIf { AppVersions.isNewer(it.version, running.versionName) }
            tag.startsWith(TEST_PREFIX) -> rel.takeIf { testFits(tag, at, o.optString("body"), running) }
            else -> null
        }
    }

    /**
     * Rules (a) and (c) for a `test-…` release published at [publishedAtMs] with the release text [body]. No tag is
     * remembered at the tap: an update stopped in Android's dialogs (Play Protect, Cancel) is offered again, and after a
     * real install (a) alone keeps the same build from coming back (captain, Pixel 7 test-725c9f7c2).
     */
    fun testFits(tag: String, publishedAtMs: Long, body: String, running: Running): Boolean {
        val installed = running.installedAtMs ?: return false
        if (publishedAtMs <= installed + INSTALL_GRACE_MS) return false        // (a) not after this APK
        val base = baseVersionCode(body)                                       // (c) never older than the app
        if (base == null) {
            Problems.warn("update", "Internal updates: $tag has no readable 'base: <versionName> (<versionCode>)' line; not offered")
            return false
        }
        return base >= running.versionCode
    }

    /** The versionCode of the `base: 0.18.19 (77)` line, or null when there is none. */
    fun baseVersionCode(body: String): Int? = BASE_LINE.find(body)?.groupValues?.get(2)?.toIntOrNull()

    /** GitHub's `published_at` (":00Z") in ms; null when missing or unreadable. */
    fun publishedMs(s: String?): Long? =
        if (s.isNullOrBlank() || s == "null") null
        else try { java.time.Instant.parse(s).toEpochMilli() } catch (e: java.time.format.DateTimeParseException) {
            Problems.warn("update", "Internal updates: release date '$s' not readable; entry skipped", e); null
        }
}
