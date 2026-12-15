package com.onpath.app.net

import java.net.HttpURLConnection
import java.net.URL

/** [Http]'s JVM driver: HttpURLConnection, as the search code used it before the port (same timeouts, headers, no body read on a non-2xx). */
object JvmHttp : HttpDriver {
    override fun request(req: HttpRequest): HttpResponse {
        val c = URL(req.url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = req.method
            c.instanceFollowRedirects = req.followRedirects
            c.connectTimeout = req.timeoutMs; c.readTimeout = req.timeoutMs
            for ((k, v) in req.headers) c.setRequestProperty(k, v)
            req.body?.let { b -> c.doOutput = true; c.outputStream.use { it.write(b) } }
            val code = c.responseCode
            val headers = LinkedHashMap<String, String>()
            for ((k, v) in c.headerFields) if (k != null && v.isNotEmpty()) headers[k] = v.first()
            val body = if (req.readBody && code in 200..299) c.inputStream.use { it.readBytes() } else ByteArray(0)
            return HttpResponse(code, headers, body)
        } finally {
            c.disconnect()
        }
    }

    override fun resolve(base: String, loc: String): String? = try { URL(URL(base), loc).toString() } catch (e: Exception) {
        null // expected: not a parsable URL – the caller uses the text as it is
    }
}
