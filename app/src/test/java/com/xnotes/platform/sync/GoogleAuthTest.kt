package com.xnotes.platform.sync

import com.xnotes.platform.sync.TestServer.Resp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Sign-in's loopback listener and code exchange, with a local stand-in for Google's token endpoint. */
class GoogleAuthTest {

    private lateinit var server: TestServer
    private lateinit var auth: GoogleAuth
    @Volatile private var form = emptyMap<String, String>()
    @Volatile private var tokenReply = ""

    @Before fun start() {
        server = TestServer { req ->
            form = decode(req.text)
            Resp(200, tokenReply)
        }
        auth = GoogleAuth("client", "", authUrl = "https://accounts.example/auth", tokenUrl = "${server.base}/token")
    }

    @After fun stop() = server.close()

    private fun decode(s: String): Map<String, String> = s.split('&').filter { '=' in it }.associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    private fun params(url: String) = decode(url.substringAfter('?'))

    /** A browser coming back to [url]: the status and the page it shows. */
    private fun visit(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        val code = c.responseCode
        val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        c.disconnect()
        return code to body
    }

    private fun waiting(p: GoogleAuth.Pending): Future<GoogleAuth.Tokens> =
        Executors.newSingleThreadExecutor().submit<GoogleAuth.Tokens> { auth.await(p, { ok -> "page $ok" }, {}) }

    private fun refused(result: Future<GoogleAuth.Tokens>): GoogleAuth.Refused {
        try {
            result.get(10, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            return e.cause as GoogleAuth.Refused
        }
        fail("signed in")
        throw IllegalStateException()
    }

    @Test fun theSignInPageAsksForDriveFilesWithPkce() {
        val p = auth.begin()
        val q = params(p.url)
        assertEquals("client", q["client_id"])
        assertEquals(GoogleAuth.SCOPE, q["scope"])
        assertEquals("S256", q["code_challenge_method"])
        assertEquals("offline", q["access_type"])
        assertTrue(q["redirect_uri"]!!.startsWith("http://127.0.0.1:"))
        p.cancel()
    }

    @Test fun onlyTheAnswerToThisSignInIsTakenAndTradedForTokens() {
        tokenReply = """{"access_token":"at","refresh_token":"rt","expires_in":3600,"scope":"${GoogleAuth.SCOPE}"}"""
        val p = auth.begin()
        val q = params(p.url)
        val redirect = q["redirect_uri"]!!
        val result = waiting(p)
        assertEquals(404, visit("$redirect/favicon.ico").first)
        assertEquals(404, visit("$redirect/?state=forged&code=evil").first)
        val (code, page) = visit("$redirect/?state=${q["state"]}&code=good&scope=x")
        assertEquals(200, code)
        assertEquals("page true", page)
        val tokens = result.get(10, TimeUnit.SECONDS)
        assertEquals("at", tokens.access)
        assertEquals("rt", tokens.refresh)
        assertEquals("good", form["code"])
        assertEquals("authorization_code", form["grant_type"])
        assertEquals(redirect, form["redirect_uri"])
        assertEquals(64, form["code_verifier"]?.length)
        assertTrue("no secret is sent when the client has none", "client_secret" !in form)
    }

    @Test fun drivesBoxLeftUntickedIsRefused() {
        tokenReply = """{"access_token":"at","refresh_token":"rt","expires_in":3600,"scope":"openid"}"""
        val p = auth.begin()
        val q = params(p.url)
        val result = waiting(p)
        visit("${q["redirect_uri"]}/?state=${q["state"]}&code=good")
        assertTrue(refused(result).notGranted)
    }

    @Test fun turningDownConsentIsRefused() {
        val p = auth.begin()
        val q = params(p.url)
        val result = waiting(p)
        assertEquals("page false", visit("${q["redirect_uri"]}/?state=${q["state"]}&error=access_denied").second)
        assertTrue(refused(result).notGranted)
    }

    @Test fun cancellingStopsTheWait() {
        val p = auth.begin()
        val result = waiting(p)
        Thread.sleep(200)
        p.cancel()
        assertTrue(!refused(result).notGranted)
    }

    @Test fun aRefreshSendsTheRefreshToken() {
        tokenReply = """{"access_token":"fresh","expires_in":3600}"""
        val t = auth.refresh("rt")
        assertEquals("fresh", t.access)
        assertEquals("rt", form["refresh_token"])
        assertEquals("refresh_token", form["grant_type"])
    }
}
