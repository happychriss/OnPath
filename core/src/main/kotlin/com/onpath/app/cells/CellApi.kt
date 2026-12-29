package com.onpath.app.cells

import com.onpath.app.net.HttpDownload
import com.onpath.app.net.UserAgent
import com.onpath.strings.*
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Client of the doorman API (docs/design/map-cells.md, docs/design/map-hosting.md): request, status, manifest,
 * file download with HTTP Range resume. Plain HttpURLConnection like AppUpdater / SegmentDownloader – no extra
 * dependency. Blocking: call from a background thread. Every failure is an [ApiException] with a plain message.
 */
class CellApi(
    /** "https://maps-test.free-your-pictures.org/v1" */
    private val apiUrl: String,
    private val appKey: String,
    private val appVersion: String,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) {
    /** One cell in a request / status answer. [state]: none, queued, building, ready, failed. */
    data class CellStatus(
        val id: String, val state: String,
        val step: String? = null, val progress: Double? = null, val etaS: Int? = null, val position: Int? = null,
        val version: String? = null, val osmDate: String? = null, val size: Long? = null, val reason: String? = null,
        /** "ready" while a newer version is being built (the app keeps asking instead of stopping). */
        val updating: Boolean = false,
        /**
         * A queued cell a limit holds (map-hosting.md „Why a queued cell waits“): "hour", "day", "off"; null = none
         * (or an older doorman). At "day" / "off" the server sends no eta_s.
         */
        val wait: String? = null,
        /** When the limit makes room (the doorman's `retry_at`, epoch ms); null = not known. */
        val retryAtMs: Long? = null,
    )

    data class StatusAnswer(val cells: List<CellStatus>, val pollS: Int)

    enum class Failure { OFFLINE, UNREACHABLE, REFUSED, BUSY, NOT_READY, SERVER, BAD_ANSWER }

    class ApiException(val failure: Failure, message: String, val retryAfterS: Int? = null, cause: Throwable? = null) :
        IOException(message, cause) {
        /** The server answered (busy or its own error): the phone is online – never shown as "no internet". */
        val answered: Boolean get() = failure == Failure.BUSY || failure == Failure.SERVER
    }

    /** POST /cells/request – ask for cells ([reason]: point, near, corridor, refresh). */
    fun request(ids: List<String>, reason: String, formats: List<Int> = listOf(FORMAT)): StatusAnswer {
        val body = JSONObject().put("cells", JSONArray(ids)).put("reason", reason).put("formats", JSONArray(formats))
        return parseStatus(call("POST", "$apiUrl/cells/request", body.toString()))
    }

    /** GET /cells/status?ids=… */
    fun status(ids: List<String>, format: Int = FORMAT): StatusAnswer =
        parseStatus(call("GET", "$apiUrl/cells/status?ids=${ids.joinToString(",")}&format=$format", null))

    /** GET /cells/z/x/y/manifest – the current manifest, [Failure.NOT_READY] when the cell is not built yet. */
    fun manifest(cell: CellId, format: Int = FORMAT): CellManifest {
        val text = call("GET", "$apiUrl/cells/${cell.path}/manifest?format=$format", null)
        return try { CellManifest.parse(text) } catch (e: Exception) {
            throw ApiException(Failure.BAD_ANSWER, Txt.s(Res.string.maps_err_bad_list), cause = e)
        }
    }

    /**
     * The version of [cell] that lies finished on the server (its `current.json`, a plain file: the doorman is not asked and builds
     * nothing), null = none there.
     */
    fun published(cell: CellId, format: Int = FORMAT): String? {
        val conn = open("GET", "$apiUrl/files/cells/f$format/${cell.path}/current.json")
        try {
            val text = guard {
                when (val code = conn.responseCode) {
                    200 -> conn.inputStream.bufferedReader().use { it.readText() }
                    404 -> return null
                    else -> throw failureFor(code, conn)
                }
            }
            return try { JSONObject(text).getString("version") } catch (e: Exception) {
                throw ApiException(Failure.BAD_ANSWER, Txt.s(Res.string.maps_err_bad_list), cause = e)
            }
        } finally { conn.disconnect() }
    }

    /**
     * Downloads manifest file [f] to [part], resuming from its current length (Range). Checks size and sha256 at the
     * end: on a mismatch [part] is deleted and [ChecksumException] thrown. [onBytes] gets the bytes of this file so far.
     * The caller renames [part] when it returns.
     */
    fun download(f: CellManifest.File, part: File, onBytes: (Long) -> Unit = {}) {
        // the one resumable download (net/HttpDownload): resume, https-only redirects, fsync, size + sha256
        guard {
            try {
                HttpDownload.resume("$apiUrl/files/${f.url}", part, f.size, f.sha256,
                    open = { u -> open("GET", u.toString()) },
                    failure = { code, conn -> failureFor(code, conn) },
                    onBytes = { done, _ -> onBytes(done) },
                    allowHttp = apiUrl.startsWith("http://"), // a local test server only
                )
            } catch (e: HttpDownload.Restart) {
                // our part is not a prefix of the server's file: deleted, start over
                throw ApiException(Failure.BAD_ANSWER, Txt.s(Res.string.maps_err_restart, f.name), cause = e)
            } catch (e: HttpDownload.Incomplete) {
                throw ApiException(Failure.UNREACHABLE, Txt.s(Res.string.maps_err_stopped_at, e.have * 100 / maxOf(1, f.size)), cause = e)
            } catch (e: HttpDownload.ChecksumMismatch) {
                throw ChecksumException(Txt.s(Res.string.maps_err_checksum))
            }
        }
    }

    class ChecksumException(message: String) : IOException(message)

    // ------------------------------------------------------------------------------------------- HTTP

    private fun open(method: String, url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs; readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            setRequestProperty("X-OnPath-Key", appKey)
            setRequestProperty("X-OnPath-App", appVersion)
            setRequestProperty("User-Agent", UserAgent.of(appVersion))
            setRequestProperty("Accept", "application/json")
        }

    private fun call(method: String, url: String, body: String?): String {
        val conn = open(method, url)
        try {
            return guard {
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                if (code != 200) throw failureFor(code, conn)
                conn.inputStream.bufferedReader().use { it.readText() }
            }
        } finally { conn.disconnect() }
    }

    private fun failureFor(code: Int, conn: HttpURLConnection): ApiException {
        val body = try { conn.errorStream?.bufferedReader()?.use { it.readText() } } catch (e: IOException) {
            null // expected: no error body – the status code says enough
        }
        val detail = try { body?.let { JSONObject(it).optString("error") } } catch (e: Exception) {
            null // expected: error body not JSON – the status code says enough
        }
        val retry = conn.getHeaderField("Retry-After")?.trim()?.toIntOrNull()
        return when {
            code == 401 || code == 403 -> ApiException(Failure.REFUSED, Txt.s(Res.string.maps_err_refused))
            code == 429 -> ApiException(Failure.BUSY, busyText(body, retry), retry ?: 60, technical(code, detail))
            code == 404 && detail == "not ready" -> ApiException(Failure.NOT_READY, Txt.s(Res.string.maps_err_not_ready))
            code >= 500 -> ApiException(Failure.SERVER, Txt.s(Res.string.maps_err_unreachable), retry)
            else -> ApiException(Failure.BAD_ANSWER, Txt.s(Res.string.maps_err_unexpected), cause = technical(code, detail))
        }
    }

    /** The server's code and error text: for the problem log (the cause of an [ApiException]), never shown to the user. */
    private fun technical(code: Int, detail: String?) = IOException("HTTP $code${detail?.let { ": $it" } ?: ""}")

    /** Network exceptions → [ApiException] (offline / unreachable). */
    private inline fun <T> guard(block: () -> T): T = try { block() } catch (e: ApiException) { throw e } catch (e: ChecksumException) { throw e } catch (e: IOException) {
        throw when (e) {
            is UnknownHostException -> ApiException(Failure.OFFLINE, Txt.s(Res.string.maps_err_no_connection), cause = e)
            is ConnectException, is SocketTimeoutException, is SSLException -> ApiException(Failure.UNREACHABLE, Txt.s(Res.string.maps_err_unreachable), cause = e)
            else -> ApiException(Failure.UNREACHABLE, Txt.s(Res.string.maps_err_broke), cause = e)
        }
    }

    companion object {
        /** Map package format this app understands for cells (map-cells.md Q11: format 2 only). */
        const val FORMAT = 2

        /**
         * Content schema this app's style needs (tools/cells/cells.py CELL_SCHEMA): 2 = overlays layer "streets"
         * (small streets at z13+), 3 = router classes per way, blocking barriers, SAC on hiking route pieces
         * (docs/design/map-style.md §40–44). Installed cells of an older schema are requested again
         * (MapCells.outdated); until then the style draws them with the tag rules. Schema 4 (POI priority "pr") is not
         * required: s3 cells only place same-kind POIs in tile order and get s4 on the normal refresh; newer schemas are
         * accepted as any version. Cells whose router classes come from other routing profiles than the app's are found
         * by their manifest hash instead ([RouterClassCheck]).
         */
        const val CELL_SCHEMA = 3

        /** "2026-10-20-s2" → 2; versions named by the OSM date alone are schema 1. */
        fun schemaOf(version: String?): Int = Regex("""-s(\d+)$""").find(version.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: 1

        /**
         * A cell built on a developer PC and pushed onto the phone by tools/dev/push_cell.sh
         * ("2026-10-25-dev10261201-s6", docs/design/map-hosting.md) – never the name of a server version.
         */
        fun isDevVersion(version: String?): Boolean = Regex("""-dev\d+(-s\d+)?$""").containsMatchIn(version.orEmpty())

        /**
         * The text for a 429 (owner, choices 1B / 2B / 3A – never "the server is busy" when it is a limit):
         * the doorman's `code` says which limit – "rate" (calls a minute of the network), "ip-day" (new map areas a
         * day, with `limit` and `retry_at`, shown as the local clock time), "queue" (build queue full); Retry-After
         * gives the minutes. A doorman without `code`: its queue answer by its error text, everything else a pause.
         */
        fun busyText(body: String?, retryAfterS: Int?, zone: ZoneId = ZoneId.systemDefault()): String {
            val o = try { body?.let { JSONObject(it) } } catch (e: Exception) {
                null // expected: no JSON body (a proxy, an older server) – the pause text
            }
            val code = o?.optString("code").orEmpty()
            val minutes = (((retryAfterS ?: 60) + 59) / 60).coerceAtLeast(1)
            val until = o?.optString("retry_at").orEmpty().takeIf { it.isNotBlank() }?.let {
                try { Instant.parse(it) } catch (e: Exception) { null } // expected: a malformed time – the pause text
            }
            val limit = o?.optInt("limit", 0) ?: 0
            return when {
                code == "ip-day" && until != null && limit > 0 ->
                    Txt.s(Res.string.maps_err_quota_day, limit, until.atZone(zone).format(DateTimeFormatter.ofPattern("H:mm")))
                code == "queue" || (code.isEmpty() && o?.optString("error").orEmpty().startsWith("The map server is busy")) ->
                    Txt.p(Res.plurals.maps_err_queue_full, minutes, minutes)
                else -> Txt.p(Res.plurals.maps_err_pause, minutes, minutes)
            }
        }

        fun parseStatus(json: String): StatusAnswer = try {
            val o = JSONObject(json)
            val a = o.optJSONArray("cells") ?: JSONArray()
            StatusAnswer((0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                fun s(k: String) = c.optString(k).ifBlank { null }
                CellStatus(c.getString("id"), c.optString("state", "none"), s("step"),
                    if (c.has("progress")) c.optDouble("progress") else null,
                    if (c.has("eta_s")) c.optInt("eta_s") else null, if (c.has("position")) c.optInt("position") else null,
                    s("version"), s("osm_date"), if (c.has("size")) c.optLong("size") else null, s("reason"),
                    c.optBoolean("updating", false), s("wait"),
                    s("retry_at")?.let { at ->
                        try { Instant.parse(at).toEpochMilli() } catch (e: Exception) { null } // expected: a malformed time is no time
                    })
            }, o.optInt("poll_s", 30).coerceIn(5, 600))
        } catch (e: Exception) {
            throw ApiException(Failure.BAD_ANSWER, Txt.s(Res.string.maps_err_bad_answer), cause = e)
        }
    }
}
