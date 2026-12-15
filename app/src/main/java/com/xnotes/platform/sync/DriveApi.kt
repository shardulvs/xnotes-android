package com.xnotes.platform.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.time.Instant

/**
 * The Drive REST calls sync makes (v3), with the `drive.file` scope: only files xnotes put on Drive
 * are seen. [token] gives a current access token, refreshing one that ran out.
 */
class DriveApi(
    private val token: () -> String,
    private val api: String = API,
    private val uploads: String = UPLOAD,
    private val chunk: Long = CHUNK,
) {

    /** A Drive file or folder as sync reads it. */
    class Item(
        val id: String,
        val name: String,
        val folder: Boolean,
        val parents: List<String>,
        val md5: String,
        val revision: String,
        val modified: Long,
        val created: Long,
        val size: Long,
        val properties: Map<String, String>,
        val thumbnail: String?,
        val trashed: Boolean,
    )

    class Revision(val id: String, val md5: String, val modified: Long)

    class About(val email: String, val name: String, val limit: Long, val usage: Long)

    fun about(): About {
        val o = Http.json("GET", "$api/about?fields=${Http.encode("user(displayName,emailAddress),storageQuota(limit,usage)")}", token())
        val user = o.optJSONObject("user")
        val quota = o.optJSONObject("storageQuota")
        return About(
            user?.optString("emailAddress").orEmpty(), user?.optString("displayName").orEmpty(),
            quota?.optString("limit")?.toLongOrNull() ?: -1L, quota?.optString("usage")?.toLongOrNull() ?: -1L,
        )
    }

    /** The folder named [name] in [parent] that xnotes made, the earliest when there are several. */
    fun findFolder(name: String, parent: String = "root"): Item? {
        val q = "name = '${name.replace("\\", "\\\\").replace("'", "\\'")}' and mimeType = '$FOLDER' and '$parent' in parents and trashed = false"
        val o = Http.json("GET", "$api/files?q=${Http.encode(q)}&spaces=drive&pageSize=100&fields=${Http.encode("files($FIELDS)")}", token())
        return items(o.optJSONArray("files")).minByOrNull { it.created }
    }

    fun createFolder(name: String, parent: String, properties: Map<String, String> = emptyMap()): Item {
        val body = JSONObject().put("name", name).put("mimeType", FOLDER).put("parents", JSONArray().put(parent))
        if (properties.isNotEmpty()) body.put("properties", JSONObject(properties))
        return item(Http.json("POST", "$api/files?fields=${Http.encode(FIELDS)}", token(), body))
    }

    /** Every file and folder xnotes can see that is not in Drive's trash. */
    fun listAll(): List<Item> {
        val out = ArrayList<Item>()
        var page: String? = null
        do {
            val url = "$api/files?q=${Http.encode("trashed = false")}&spaces=drive&pageSize=1000&fields=${Http.encode("nextPageToken,files($FIELDS)")}" +
                (page?.let { "&pageToken=${Http.encode(it)}" } ?: "")
            val o = Http.json("GET", url, token())
            out += items(o.optJSONArray("files"))
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    fun startPageToken(): String =
        Http.json("GET", "$api/changes/startPageToken", token()).optString("startPageToken")

    /** How many changes came since [pageToken], and the token to ask from next time. */
    fun changes(pageToken: String): Pair<Int, String> {
        var page = pageToken
        var count = 0
        while (true) {
            val o = Http.json(
                "GET",
                "$api/changes?pageToken=${Http.encode(page)}&pageSize=1000&spaces=drive&includeRemoved=true&fields=${Http.encode("nextPageToken,newStartPageToken,changes(fileId)")}",
                token(),
            )
            count += o.optJSONArray("changes")?.length() ?: 0
            val next = o.optString("nextPageToken")
            if (next.isNotEmpty()) {
                page = next
                continue
            }
            return count to o.optString("newStartPageToken").ifEmpty { page }
        }
    }

    /** [id] as it is now, or null when it is gone or in Drive's trash. */
    fun get(id: String): Item? = try {
        item(Http.json("GET", "$api/files/${Http.encode(id)}?fields=${Http.encode(FIELDS)}", token())).takeIf { !it.trashed }
    } catch (e: GoogleException) {
        if (e.notFound) null else throw e
    }

    /** Renames, moves, flags or trashes [id]; a null [properties] value removes that property. */
    fun update(
        id: String,
        name: String? = null,
        addParent: String? = null,
        removeParent: String? = null,
        properties: Map<String, String?>? = null,
        trashed: Boolean? = null,
    ): Item {
        val body = JSONObject()
        name?.let { body.put("name", it) }
        properties?.let { p -> body.put("properties", JSONObject().apply { for ((k, v) in p) put(k, v ?: JSONObject.NULL) }) }
        trashed?.let { body.put("trashed", it) }
        val q = Http.query(mapOf("fields" to FIELDS, "addParents" to addParent, "removeParents" to removeParent))
        return item(Http.json("PATCH", "$api/files/${Http.encode(id)}?$q", token(), body))
    }

    /**
     * Sends [source] as [name] in [parent]: a new file, or a new revision of [id], whose name and
     * folder are left as they are when [name] is null. Resumable, in chunks, so a dropped connection
     * picks up where Drive says it got to. [thumbnail] is a PNG cover Drive shows for a file it
     * cannot draw itself.
     */
    fun upload(
        id: String?,
        name: String?,
        parent: String?,
        mime: String,
        properties: Map<String, String?>,
        thumbnail: ByteArray?,
        source: File,
        onProgress: (Float) -> Unit = {},
        cancelled: () -> Boolean = { false },
    ): Item {
        val meta = JSONObject()
        name?.let { meta.put("name", it) }
        if (id == null) {
            meta.put("mimeType", mime)
            parent?.let { meta.put("parents", JSONArray().put(it)) }
        }
        meta.put("properties", JSONObject().apply { for ((k, v) in properties) put(k, v ?: JSONObject.NULL) })
        thumbnail?.let {
            meta.put(
                "contentHints",
                JSONObject().put("thumbnail", JSONObject().put("image", java.util.Base64.getUrlEncoder().encodeToString(it)).put("mimeType", "image/png")),
            )
        }
        val size = source.length()
        val start = Http.call(
            if (id == null) "POST" else "PATCH",
            if (id == null) "$uploads/files?uploadType=resumable&fields=${Http.encode(FIELDS)}" else "$uploads/files/${Http.encode(id)}?uploadType=resumable&fields=${Http.encode(FIELDS)}",
            token(),
            meta.toString().toByteArray(Charsets.UTF_8),
            "application/json; charset=UTF-8",
            mapOf("X-Upload-Content-Type" to mime, "X-Upload-Content-Length" to size.toString()),
        )
        val session = start.header("location") ?: throw IOException("no upload session")
        if (size == 0L) return item(Http.put(session, null, 0, "bytes */0").json())
        var at = 0L
        var failures = 0
        RandomAccessFile(source, "r").use { raf ->
            while (true) {
                if (cancelled()) throw IOException("cancelled")
                val len = minOf(chunk, size - at)
                val res = try {
                    raf.seek(at)
                    val input = java.nio.channels.Channels.newInputStream(raf.channel)
                    Http.put(session, input, len, "bytes $at-${at + len - 1}/$size") { sent -> onProgress((at + sent).toFloat() / size) }
                } catch (e: IOException) {
                    if (e is GoogleException && !e.passing) throw e
                    if (++failures > RETRIES) throw e
                    Thread.sleep(1000L * failures * failures)
                    // Drive says how much of the file it holds; sending resumes from there.
                    val status = runCatching { Http.put(session, null, 0, "bytes */$size") }.getOrNull() ?: continue
                    if (status.code == 200 || status.code == 201) return item(status.json())
                    at = rangeEnd(status.header("range"))
                    continue
                }
                when (res.code) {
                    200, 201 -> return item(res.json())
                    308 -> {
                        at = rangeEnd(res.header("range"))
                        failures = 0
                    }
                    else -> throw IOException("upload answered ${res.code}")
                }
            }
        }
    }

    /** Writes [id]'s content, or that of its [revision], into [out]. */
    fun download(id: String, out: OutputStream, revision: String? = null, onBytes: (Long) -> Unit = {}) {
        val url = if (revision == null) "$api/files/${Http.encode(id)}?alt=media"
        else "$api/files/${Http.encode(id)}/revisions/${Http.encode(revision)}?alt=media"
        Http.download(url, token(), out, onBytes)
    }

    /** [id]'s revisions, oldest first. */
    fun revisions(id: String): List<Revision> {
        val out = ArrayList<Revision>()
        var page: String? = null
        do {
            val url = "$api/files/${Http.encode(id)}/revisions?pageSize=1000&fields=${Http.encode("nextPageToken,revisions(id,md5Checksum,modifiedTime)")}" +
                (page?.let { "&pageToken=${Http.encode(it)}" } ?: "")
            val o = Http.json("GET", url, token())
            val a = o.optJSONArray("revisions") ?: JSONArray()
            for (i in 0 until a.length()) {
                val r = a.optJSONObject(i) ?: continue
                out += Revision(r.optString("id"), r.optString("md5Checksum"), time(r.optString("modifiedTime")))
            }
            page = o.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    /** Deletes [id] for good, not to Drive's trash; one already gone is fine. */
    fun delete(id: String) {
        Http.call("DELETE", "$api/files/${Http.encode(id)}", token(), accept = setOf(404))
    }

    /** Deletes one of [id]'s older revisions; one already gone is fine. Drive never lets the head go. */
    fun deleteRevision(id: String, revision: String) {
        Http.call("DELETE", "$api/files/${Http.encode(id)}/revisions/${Http.encode(revision)}", token(), accept = setOf(404))
    }

    /** Whether the folder [id] holds anything xnotes can see. */
    fun hasChildren(id: String): Boolean {
        val q = "'${id.replace("'", "\\'")}' in parents and trashed = false"
        val o = Http.json("GET", "$api/files?q=${Http.encode(q)}&spaces=drive&pageSize=1&fields=${Http.encode("files(id)")}", token())
        return (o.optJSONArray("files")?.length() ?: 0) > 0
    }

    /** The cover Drive keeps for a file, from its short-lived [link]. */
    fun thumbnail(link: String): ByteArray? = runCatching {
        val out = java.io.ByteArrayOutputStream()
        Http.download(link, token(), out)
        out.toByteArray()
    }.getOrNull()

    private fun rangeEnd(range: String?): Long =
        range?.substringAfterLast('-')?.trim()?.toLongOrNull()?.plus(1) ?: 0L

    private fun items(a: JSONArray?): List<Item> {
        a ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::item) }
    }

    private fun item(o: JSONObject): Item {
        val parents = o.optJSONArray("parents")?.let { p -> (0 until p.length()).map { p.optString(it) } }.orEmpty()
        val props = o.optJSONObject("properties")?.let { p -> p.keys().asSequence().associateWith { p.optString(it) } }.orEmpty()
        return Item(
            id = o.optString("id"),
            name = o.optString("name"),
            folder = o.optString("mimeType") == FOLDER,
            parents = parents,
            md5 = o.optString("md5Checksum"),
            revision = o.optString("headRevisionId"),
            modified = time(o.optString("modifiedTime")),
            created = time(o.optString("createdTime")),
            size = o.optString("size").toLongOrNull() ?: 0L,
            properties = props,
            thumbnail = o.optString("thumbnailLink").ifEmpty { null },
            trashed = o.optBoolean("trashed", false),
        )
    }

    private fun time(s: String): Long = runCatching { Instant.parse(s).toEpochMilli() }.getOrDefault(0L)

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FIELDS = "id,name,mimeType,parents,md5Checksum,headRevisionId,modifiedTime,createdTime,size,properties,thumbnailLink,trashed"

        /** Upload chunks: a multiple of the 256 KiB Drive asks for. */
        const val CHUNK = 8L * 1024 * 1024
        private const val RETRIES = 5

        /** Properties xnotes keeps on its Drive files. */
        const val PROP_DEVICE = "xnotesDevice"
        const val PROP_ROOT = "xnotesRoot"
    }
}
