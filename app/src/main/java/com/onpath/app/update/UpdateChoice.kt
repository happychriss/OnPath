package com.onpath.app.update

import com.onpath.app.debug.Problems
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Which release the updater offers – the one decision for the automatic (24 h) and the manual check. Pure: the two
 * GitHub reads come in as functions, so the JVM tests drive every case without a network.
 *
 * - A release with „Interne Updates“ (Developer tools, captain) OFF: `/releases/latest`, offered iff [AppVersions.isNewer].
 * - A release with the switch ON, and a test build always (Chriss): the release list. The app finds its own tag in it; every entry
 *   published after that one is newer, whenever the app was installed. The newest that fits is offered, one that does
 *   not fit is passed over:
 *   - tag `v…`: newer by the normal compare;
 *   - tag `test-…`: its text carries `base: <versionName> (<versionCode>)` (the emulator probe is green) with a
 *     versionCode ≥ the app's own.
 *   The own tag is not in the list (deleted, too old): the newest that fits.
 * - Nothing offered from the list: `/releases/latest` is still compared. The list not read, empty or with an unreadable
 *   entry and no newer release: the error goes up – a newer test build may exist, so the answer is never "up to date".
 */
object UpdateChoice {
    /** The running app; [testTag] = its own tag in a test build („test-b3b00d6d8“, debug/BuildName), null in a release. */
    data class Running(
        val versionName: String,
        val versionCode: Int,
        val testTag: String?,
    )

    const val TEST_PREFIX = "test-"

    private val BASE_LINE = Regex("""(?m)^\s*base:\s*(\S+)\s*\((\d+)\)\s*$""")

    /**
     * The release to offer, or null. [fetchLatest] = `/releases/latest` (null = none with an APK; throws on network
     * errors – the caller reports those as today), [fetchList] = the JSON text of the release list. Null = up to
     * date; throws when that is not known.
     */
    fun choose(
        internal: Boolean,
        running: Running,
        fetchLatest: () -> AppUpdater.Release?,
        fetchList: () -> String,
    ): AppUpdater.Release? {
        var listError: Exception? = null
        if (internal || running.testTag != null) {
            val fromList = try {
                fromList(fetchList(), running)
            } catch (e: Exception) {
                Problems.warn("update", "Test builds: release list not read; checking the latest release instead", e)
                listError = if (e is JSONException) AppUpdater.ServerBusy("GitHub's release list was not readable", e) else e
                null
            }
            if (fromList != null) return fromList
        }
        latestIfNewer(fetchLatest(), running)?.let { return it }
        listError?.let { throw it }
        return null
    }

    /** The latest release iff its version is newer. */
    fun latestIfNewer(latest: AppUpdater.Release?, running: Running): AppUpdater.Release? =
        latest?.takeIf { AppVersions.isNewer(it.version, running.versionName) }

    /**
     * The list rule; null = nothing offered from the list. The order is `published_at` – GitHub sorts the list by the
     * commit's day and then by name. Throws [JSONException] when the list does not tell whether there is something newer.
     */
    fun fromList(json: String, running: Running): AppUpdater.Release? {
        val arr = JSONArray(json)
        var unreadable = arr.length() == 0
        val entries = ArrayList<Pair<Long, JSONObject>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o?.optBoolean("draft") == true) continue
            val at = publishedMs(o?.optString("published_at"))
            if (o == null || at == null) { unreadable = true; continue }
            entries += at to o
        }
        val ownTag = running.testTag ?: "v${running.versionName}"
        val ownAt = entries.firstOrNull { (_, o) -> o.optString("tag_name") == ownTag }?.first
        for ((at, o) in entries.sortedByDescending { it.first }) {
            if (ownAt != null && at <= ownAt) break
            val tag = o.optString("tag_name")
            if (tag == ownTag) continue
            val rel = AppUpdater.parseRelease(o) ?: continue // no APK asset
            if (when {
                    tag.startsWith("v") -> AppVersions.isNewer(rel.version, running.versionName)
                    tag.startsWith(TEST_PREFIX) -> testFits(tag, o.optString("body"), running)
                    else -> false
                }) return rel
        }
        if (unreadable) throw JSONException("release list empty or with an unreadable entry")
        return null
    }

    /** A `test-…` release with the text [body]: probed (the `base:` line) and never older than the app. */
    private fun testFits(tag: String, body: String, running: Running): Boolean {
        val base = baseVersionCode(body)
        if (base == null) {
            Problems.warn("update", "Test builds: $tag has no readable 'base: <versionName> (<versionCode>)' line; not offered")
            return false
        }
        return base >= running.versionCode
    }

    /** The versionCode of the `base: 0.18.19 (77)` line, or null when there is none. */
    fun baseVersionCode(body: String): Int? = BASE_LINE.find(body)?.groupValues?.get(2)?.toIntOrNull()

    /** GitHub's `published_at` in ms; null when missing or unreadable. */
    fun publishedMs(s: String?): Long? =
        if (s.isNullOrBlank() || s == "null") null
        else try { java.time.Instant.parse(s).toEpochMilli() } catch (e: java.time.format.DateTimeParseException) {
            Problems.warn("update", "Test builds: release date '$s' not readable; entry skipped", e); null
        }
}
