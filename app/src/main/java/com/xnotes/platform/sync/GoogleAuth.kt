package com.xnotes.platform.sync

import com.xnotes.core.sync.Pkce
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder

/**
 * Signing in to Google without its SDK: the browser shows Google's own page, and its answer comes
 * back to a one-time listener on this device's loopback address, which only this sign-in knows the
 * port of. PKCE keeps a code caught on the way useless to anyone else, and [Pending.state] ties the
 * answer to the request.
 */
class GoogleAuth(
    private val clientId: String,
    private val clientSecret: String,
    private val authUrl: String = AUTH,
    private val tokenUrl: String = TOKEN,
    private val revokeUrl: String = REVOKE,
) {

    class Tokens(val access: String, val refresh: String?, val expiresAt: Long)

    /** The user left sign-in, or turned down what xnotes asked for. */
    class Refused(val notGranted: Boolean) : IOException("sign-in refused")

    /** A sign-in waiting on the browser; [url] is the page to open. */
    class Pending internal constructor(
        val url: String,
        internal val server: ServerSocket,
        internal val redirect: String,
        internal val verifier: String,
        internal val state: String,
    ) {
        @Volatile internal var cancelled = false

        fun cancel() {
            cancelled = true
            runCatching { server.close() }
        }
    }

    fun begin(): Pending {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val redirect = "http://127.0.0.1:${server.localPort}"
        val verifier = Pkce.verifier()
        val state = Pkce.state()
        val url = authUrl + "?" + Http.query(
            mapOf(
                "client_id" to clientId,
                "redirect_uri" to redirect,
                "response_type" to "code",
                "scope" to SCOPE,
                "code_challenge" to Pkce.challenge(verifier),
                "code_challenge_method" to "S256",
                "state" to state,
                "access_type" to "offline",
                "prompt" to "consent",
            ),
        )
        return Pending(url, server, redirect, verifier, state)
    }

    /** [awaitCode] and [exchange] in one, for a caller that is sure to be on screen when the answer comes. Blocks; IO. */
    fun await(p: Pending, page: (Boolean) -> String, onAnswered: () -> Unit): Tokens =
        exchange(p, awaitCode(p, page, onAnswered))

    /**
     * Waits for the browser to come back to [p]'s listener with its answer, and gives the code in it.
     * [page] gives the page the browser shows then, for a sign-in that went through or not;
     * [onAnswered] runs as soon as the answer is in. Blocks; IO.
     */
    fun awaitCode(p: Pending, page: (Boolean) -> String, onAnswered: () -> Unit): String {
        val deadline = System.currentTimeMillis() + WAIT_MS
        try {
            while (true) {
                if (p.cancelled) throw Refused(notGranted = false)
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) throw Refused(notGranted = false)
                p.server.soTimeout = left.toInt()
                val socket = try {
                    p.server.accept()
                } catch (e: SocketTimeoutException) {
                    throw Refused(notGranted = false)
                } catch (e: IOException) {
                    if (p.cancelled) throw Refused(notGranted = false) else throw e
                }
                val answer = socket.use { answer(it, p, page) } ?: continue
                onAnswered()
                return answer["code"] ?: throw Refused(notGranted = answer["error"] == "access_denied")
            }
        } finally {
            runCatching { p.server.close() }
        }
    }

    /** Trades [code], the answer to [p], for tokens. IO. */
    fun exchange(p: Pending, code: String): Tokens {
        val tokens = Http.form(
            tokenUrl,
            mapOf(
                "code" to code,
                "client_id" to clientId,
                "client_secret" to clientSecret.ifBlank { null },
                "redirect_uri" to p.redirect,
                "grant_type" to "authorization_code",
                "code_verifier" to p.verifier,
            ),
        )
        // Google lets the user untick what was asked for: without Drive there is nothing to sync with.
        if (!tokens.optString("scope").split(' ').contains(SCOPE)) throw Refused(notGranted = true)
        return tokensOf(tokens)
    }

    /** A fresh access token for [refresh]. IO. */
    fun refresh(refresh: String): Tokens = tokensOf(
        Http.form(
            tokenUrl,
            mapOf(
                "client_id" to clientId,
                "client_secret" to clientSecret.ifBlank { null },
                "refresh_token" to refresh,
                "grant_type" to "refresh_token",
            ),
        ),
    )

    /** Tells Google this device's access is given up. IO; failure ignored. */
    fun revoke(token: String) {
        runCatching { Http.call("POST", "$revokeUrl?token=${Http.encode(token)}", type = "application/x-www-form-urlencoded", accept = setOf(400)) }
    }

    /** The answer [socket] carries for [p], answered with [page]; null for any other request, which gets a 404. */
    private fun answer(socket: Socket, p: Pending, page: (Boolean) -> String): Map<String, String>? {
        socket.soTimeout = 10_000
        val line = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII)).readLine().orEmpty()
        val target = line.split(' ').getOrNull(1).orEmpty()
        val params = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val ours = params["state"] == p.state && ("code" in params || "error" in params)
        val body = if (ours) page("code" in params) else "Not found"
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\n" +
            "Content-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        runCatching {
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                write(bytes)
                flush()
            }
        }
        return params.takeIf { ours }
    }

    private fun tokensOf(o: org.json.JSONObject): Tokens {
        val access = o.optString("access_token").ifEmpty { throw IOException("no access token") }
        val expires = o.optLong("expires_in", 3600L)
        return Tokens(access, o.optString("refresh_token").ifEmpty { null }, System.currentTimeMillis() + (expires - 60).coerceAtLeast(30) * 1000)
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val AUTH = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN = "https://oauth2.googleapis.com/token"
        private const val REVOKE = "https://oauth2.googleapis.com/revoke"

        /** How long a sign-in waits for the browser before giving up. */
        private const val WAIT_MS = 10L * 60 * 1000
    }
}
