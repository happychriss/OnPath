package com.onpath.app.net

import java.io.IOException

/**
 * One HTTP request (port for "network", docs/design/multiplatform.md req. 2). [timeoutMs] is both the connect and the read
 * timeout; [followRedirects] false hands a 3xx back with its `Location`. A [body] is sent as it is (POST / PUT).
 * [readBody] false reads nothing of the answer (only status and headers).
 */
class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val timeoutMs: Int = 6000,
    val followRedirects: Boolean = true,
    val readBody: Boolean = true,
)

/** The answer: status [code], the first value of each header (read case-insensitively by [header]) and the [body] of a 2xx (empty otherwise). */
class HttpResponse(val code: Int, private val headers: Map<String, String>, val body: ByteArray) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    fun text(): String = body.toString(Charsets.UTF_8)
}

interface HttpDriver {
    /** Blocking; throws [IOException] when the server cannot be reached or the answer breaks off. A status other than 2xx is an answer, not an exception. */
    @Throws(IOException::class) fun request(req: HttpRequest): HttpResponse
    /** [loc] (a `Location` header, maybe relative) read against [base]; null when it cannot be parsed. Not network. */
    fun resolve(base: String, loc: String): String?
}

/**
 * The one place the small, non-class-1 requests of :core go out by (search, short-link following). The default driver is
 * [JvmHttp] (HttpURLConnection: the phone, the unit tests); a target without it (iOS) sets its own. The sync, live sharing and
 * map download (class 1) keep HttpURLConnection for now (SharedCoreRuleTest.jvmCallsInCore). Tests keep their own
 * parameter hooks (`fetch`, a base URL on a local server); only the full suite's search step swaps [driver] (SearchPlacesSteps),
 * as nothing may reach the search services from there.
 */
object Http : HttpDriver {
    @Volatile var driver: HttpDriver = JvmHttp

    override fun request(req: HttpRequest) = driver.request(req)
    override fun resolve(base: String, loc: String) = driver.resolve(base, loc)
}
