package com.xnotes.sync.gdrive

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Google Drive REST v3 calls. [token] returns an access token; given the one that just failed, it must return a fresh one. */
class DriveApi(private val token: (stale: String?) -> String) {
    data class Entry(val id: String, val name: String, val isFolder: Boolean, val size: Long, val modified: Long, val md5: String?)

    fun list(folderId: String): List<Entry> {
        val out = ArrayList<Entry>()
        var page: String? = null
        do {
            val url = "$API/files".toHttpUrl().newBuilder()
                .addQueryParameter("q", "'$folderId' in parents and trashed = false")
                .addQueryParameter("fields", "nextPageToken,files($FIELDS)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val j = json(call { it.url(url) })
            out += parseFiles(j.getJSONArray("files"))
            page = j.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    fun createFolder(parentId: String, name: String): String {
        val meta = JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", JSONArray().put(parentId))
        return json(call { it.url(fields("$API/files")).post(meta.toString().toRequestBody(JSON)) }).getString("id")
    }

    /** Resumable upload, so any size streams in two requests. Drive keeps the given modifiedTime to the millisecond. */
    fun upload(parentId: String, name: String, file: File, modified: Long): Entry {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(parentId))
            .put("modifiedTime", Instant.ofEpochMilli(modified).toString())
        val session = call {
            it.url(fields("$UPLOAD/files").newBuilder().addQueryParameter("uploadType", "resumable").build())
                .post(meta.toString().toRequestBody(JSON))
        }.use { it.header("Location") ?: throw IOException("Google Drive gave no upload URL") }
        return parseFile(json(call { it.url(session).put(file.asRequestBody(OCTET)) }))
    }

    fun download(id: String, to: File) {
        call { it.url("$API/files/$id?alt=media") }.use { r -> to.outputStream().use { r.body!!.byteStream().copyTo(it) } }
    }

    /** Moves to the Drive trash, where the user can still restore it for 30 days. */
    fun trash(id: String) =
        call { it.url("$API/files/$id").patch(JSONObject().put("trashed", true).toString().toRequestBody(JSON)) }.close()

    fun email(): String = json(call { it.url("$API/about?fields=user(emailAddress)") }).getJSONObject("user").getString("emailAddress")

    @Volatile private var cached: String? = null

    /** Refreshes the token once on 401 and backs off on rate limits and server errors, as Drive asks clients to. */
    private fun call(build: (Request.Builder) -> Request.Builder): Response {
        var t = cached ?: token(null).also { cached = it }
        var refreshed = false
        var backoff = 1000L
        while (true) {
            val r = http.newCall(build(Request.Builder()).header("Authorization", "Bearer $t").build()).execute()
            if (r.isSuccessful) return r
            val body = r.body?.string().orEmpty().take(300)
            r.close()
            when {
                r.code == 401 && !refreshed -> { refreshed = true; t = token(t).also { cached = it } }
                isRetryable(r.code, body) && backoff <= MAX_BACKOFF -> { Thread.sleep(backoff); backoff *= 2 }
                else -> throw IOException("Google Drive answered HTTP ${r.code}: $body")
            }
        }
    }

    private fun json(r: Response) = r.use { JSONObject(it.body!!.string()) }

    private fun fields(url: String): HttpUrl = url.toHttpUrl().newBuilder().addQueryParameter("fields", FIELDS).build()

    companion object {
        const val ROOT = "root"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FIELDS = "id,name,mimeType,size,modifiedTime,md5Checksum"
        private const val FOLDER = "application/vnd.google-apps.folder"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()
        private const val MAX_BACKOFF = 16_000L
        private val http = OkHttpClient.Builder().readTimeout(2, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()

        fun isRetryable(code: Int, body: String) =
            code == 429 || code >= 500 || (code == 403 && ("rateLimitExceeded" in body || "userRateLimitExceeded" in body))

        fun parseFiles(files: JSONArray): List<Entry> = (0 until files.length()).map { parseFile(files.getJSONObject(it)) }

        fun parseFile(f: JSONObject) = Entry(
            f.getString("id"), f.getString("name"), f.optString("mimeType") == FOLDER,
            f.optString("size").toLongOrNull() ?: 0L, Instant.parse(f.getString("modifiedTime")).toEpochMilli(),
            f.optString("md5Checksum").ifEmpty { null },
        )
    }
}
