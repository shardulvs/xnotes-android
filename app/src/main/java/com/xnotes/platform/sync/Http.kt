package com.xnotes.platform.sync

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A request Google answered with an error, sorted by what sync does about it. */
class GoogleException(val code: Int, val reason: String, message: String) : IOException(message) {
    val signedOut: Boolean get() = code == 401 || reason == "invalid_grant"
    val full: Boolean get() = reason == "storageQuotaExceeded" || reason == "quotaExceeded"
    val notFound: Boolean get() = code == 404
    val passing: Boolean get() = code >= 500 || code == 429 || reason == "rateLimitExceeded" || reason == "userRateLimitExceeded"
}

/** The few HTTP calls sync makes, over the platform's own connection: no client library. */
internal object Http {

    private const val CONNECT_MS = 20_000
    private const val READ_MS = 60_000

    class Response(val code: Int, val headers: Map<String, String>, val body: ByteArray) {
        fun json(): JSONObject = JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" })
        fun header(name: String): String? = headers[name.lowercase()]
    }

    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun query(params: Map<String, String?>): String =
        params.entries.filter { it.value != null }.joinToString("&") { "${encode(it.key)}=${encode(it.value!!)}" }

    /**
     * One request. PATCH goes as POST with Google's method override, which the platform's
     * connection needs. [body] is sent as [type]; an error status throws [GoogleException].
     */
    fun call(
        method: String,
        url: String,
        token: String? = null,
        body: ByteArray? = null,
        type: String? = null,
        headers: Map<String, String> = emptyMap(),
        accept: Set<Int> = emptySet(),
    ): Response {
        val c = open(url, method, token, headers)
        try {
            if (body != null) {
                c.doOutput = true
                type?.let { c.setRequestProperty("Content-Type", it) }
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            } else if (method == "POST" || method == "PATCH" || method == "PUT") {
                c.doOutput = true
                c.setFixedLengthStreamingMode(0)
                c.outputStream.close()
            }
            val code = c.responseCode
            val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code >= 400 && code !in accept) throw failure(code, bytes)
            return Response(code, headersOf(c), bytes)
        } finally {
            c.disconnect()
        }
    }

    fun json(method: String, url: String, token: String?, body: JSONObject? = null): JSONObject =
        call(method, url, token, body?.toString()?.toByteArray(Charsets.UTF_8), "application/json; charset=UTF-8").json()

    fun form(url: String, params: Map<String, String?>): JSONObject =
        call("POST", url, body = query(params).toByteArray(Charsets.UTF_8), type = "application/x-www-form-urlencoded").json()

    /** Streams the body of a GET into [out], telling [onBytes] how much has come. */
    fun download(url: String, token: String, out: OutputStream, onBytes: (Long) -> Unit = {}) {
        val c = open(url, "GET", token, emptyMap())
        try {
            val code = c.responseCode
            if (code >= 400) throw failure(code, c.errorStream?.use { it.readBytes() } ?: ByteArray(0))
            c.inputStream.use { copy(it, out, onBytes) }
        } finally {
            c.disconnect()
        }
    }

    /** A PUT of [length] bytes from [input] to an upload session, its range given; answers with the status and body. */
    fun put(url: String, input: InputStream?, length: Long, range: String, onBytes: (Long) -> Unit = {}): Response {
        val c = open(url, "PUT", null, mapOf("Content-Range" to range))
        try {
            c.doOutput = true
            c.setFixedLengthStreamingMode(length)
            c.outputStream.use { out -> if (input != null && length > 0) copyExactly(input, out, length, onBytes) }
            val code = c.responseCode
            val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (code >= 400) throw failure(code, bytes)
            return Response(code, headersOf(c), bytes)
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String, method: String, token: String?, headers: Map<String, String>): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = CONNECT_MS
        c.readTimeout = READ_MS
        c.instanceFollowRedirects = false
        c.useCaches = false
        if (method == "PATCH") {
            c.requestMethod = "POST"
            c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else {
            c.requestMethod = method
        }
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        for ((k, v) in headers) c.setRequestProperty(k, v)
        return c
    }

    private fun headersOf(c: HttpURLConnection): Map<String, String> =
        c.headerFields.entries.filter { it.key != null }.associate { it.key.lowercase() to it.value.joinToString(",") }

    private fun failure(code: Int, body: ByteArray): GoogleException {
        val text = String(body, Charsets.UTF_8)
        val o = runCatching { JSONObject(text) }.getOrNull()
        // Drive's errors are an object; the token endpoint's a bare string beside a description.
        val err = o?.opt("error")
        val reason = when (err) {
            is JSONObject -> err.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
                .ifEmpty { err.optString("status") }
            is String -> err
            else -> ""
        }
        val message = when (err) {
            is JSONObject -> err.optString("message")
            else -> o?.optString("error_description").orEmpty()
        }.ifEmpty { text.take(200) }
        return GoogleException(code, reason, "HTTP $code $reason: $message")
    }

    private fun copy(input: InputStream, out: OutputStream, onBytes: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            onBytes(total)
        }
    }

    private fun copyExactly(input: InputStream, out: OutputStream, length: Long, onBytes: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        var left = length
        var sent = 0L
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("file ended early")
            out.write(buf, 0, n)
            left -= n
            sent += n
            onBytes(sent)
        }
    }
}
