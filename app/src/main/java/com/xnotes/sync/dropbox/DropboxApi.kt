package com.xnotes.sync.dropbox

import android.util.Base64
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** Dropbox API v2 calls for one account. The short-lived access token is fetched from the refresh token when needed. */
class DropboxApi(private val refreshToken: String, private var access: String? = null) {

    fun rpc(endpoint: String, args: JSONObject?): JSONObject = call {
        Request.Builder().url("$API/2/$endpoint").post((args?.toString() ?: "null").toRequestBody(JSON))
    }.use { JSONObject(it.body!!.string()) }

    /** Returns the uploaded file's metadata. */
    fun upload(arg: JSONObject, file: File): JSONObject = call {
        Request.Builder().url("$CONTENT/2/files/upload").header("Dropbox-API-Arg", asciiJson(arg)).post(file.asRequestBody(OCTET))
    }.use { JSONObject(it.body!!.string()) }

    fun download(path: String, to: File) {
        call {
            Request.Builder().url("$CONTENT/2/files/download").header("Dropbox-API-Arg", asciiJson(JSONObject().put("path", path))).post(ByteArray(0).toRequestBody(null))
        }.use { r -> to.outputStream().use { r.body!!.byteStream().copyTo(it) } }
    }

    private fun token(): String = access ?: token(FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refreshToken))
        .getString("access_token").also { access = it }

    private fun call(make: () -> Request.Builder): Response {
        for (attempt in 0..3) {
            val r = http.newCall(make().header("Authorization", "Bearer ${token()}").build()).execute()
            if (r.isSuccessful) return r
            val body = r.body?.string().orEmpty()
            r.close()
            when {
                r.code == 401 && attempt == 0 -> access = null
                (r.code == 429 || r.code >= 500) && attempt < 3 -> Thread.sleep(1000L * ((r.header("Retry-After")?.toLongOrNull() ?: (1L shl attempt)).coerceAtMost(60)))
                else -> throw failure(r.code, body)
            }
        }
        throw IOException("Dropbox keeps refusing, try again later")
    }

    companion object {
        // Public by design: a PKCE app has no secret, every installed copy carries the key.
        const val APP_KEY = "wxm9zzic71kq0yl"

        private const val API = "https://api.dropboxapi.com"
        private const val CONTENT = "https://content.dropboxapi.com"
        private val http = OkHttpClient.Builder().readTimeout(2, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()
        private val JSON = "application/json".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        private const val BLOCK = 4 * 1024 * 1024

        fun newVerifier(): String = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })

        /** Without a redirect URI Dropbox shows the code on its page and the user pastes it back. */
        fun authorizeUrl(verifier: String): String =
            "https://www.dropbox.com/oauth2/authorize?client_id=$APP_KEY&response_type=code&token_access_type=offline" +
                "&code_challenge_method=S256&code_challenge=" + b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

        /** Trades the pasted code for a refresh token. */
        fun exchange(code: String, verifier: String): JSONObject =
            token(FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("code_verifier", verifier))

        private fun token(form: FormBody.Builder): JSONObject {
            val r = http.newCall(Request.Builder().url("$API/oauth2/token").post(form.add("client_id", APP_KEY).build()).build()).execute()
            return r.use {
                val body = it.body!!.string()
                if (!it.isSuccessful) throw IOException(if (it.code == 400) "Dropbox sign-in expired or the code is wrong, sign in again" else "Dropbox answered HTTP ${it.code}")
                JSONObject(body)
            }
        }

        private fun failure(code: Int, body: String) = IOException(when (code) {
            401 -> summary(body).let { if ("access_token" in it) "Dropbox sign-in expired, sign in again" else "Dropbox: $it" }
            409 -> summary(body).let {
                if ("conflict" in it || "parent_rev" in it) "Changed in the cloud meanwhile, it syncs again on the next run" else "Dropbox: $it"
            }
            else -> "Dropbox answered HTTP $code ${body.take(200)}"
        })

        private fun summary(body: String) = runCatching { JSONObject(body).getString("error_summary") }.getOrDefault(body)

        private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

        /** HTTP headers must be ASCII, so Dropbox wants non-ASCII characters in its JSON header escaped. */
        fun asciiJson(o: JSONObject): String = asciiEscape(o.toString())

        fun asciiEscape(json: String): String = buildString {
            json.forEach { if (it.code < 0x7f) append(it) else append("\\u%04x".format(it.code)) }
        }

        /** Dropbox's content_hash: SHA-256 over the SHA-256 of each 4 MiB block, as lowercase hex. */
        fun contentHash(input: InputStream): String {
            val overall = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(BLOCK)
            while (true) {
                var n = 0
                while (n < BLOCK) {
                    val read = input.read(buf, n, BLOCK - n)
                    if (read < 0) break
                    n += read
                }
                if (n == 0) break
                overall.update(MessageDigest.getInstance("SHA-256").apply { update(buf, 0, n) }.digest())
                if (n < BLOCK) break
            }
            return overall.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
