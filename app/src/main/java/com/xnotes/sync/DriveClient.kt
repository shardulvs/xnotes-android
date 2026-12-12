package com.xnotes.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

/**
 * Google Drive as sync needs it, and no more of it: list, get, create a folder, trash, move,
 * download, and a resumable upload, spoken as REST over [HttpURLConnection] with `org.json`.
 * The generated Google API client would carry a whole HTTP stack, an auth stack and several
 * thousand classes for these eight calls, and the app already has an opinion about dependencies
 * it does not need. Nothing here knows about Android, either, so the protocol — the queries, the
 * JSON, the chunk ranges, the backoff — is held by ordinary unit tests against a transport that
 * never opens a socket, and only [HttpUrlConnectionTransport] has ever met a network.
 *
 * Three rules run through it, all from the design and all load-bearing:
 *
 *  - The scope is `drive.file` and only that (see DriveAuth), so a list here is a list of what
 *    this app put in Drive. Files somebody dropped into the sync folder by hand in Drive's web
 *    UI are not hidden by a filter below; Google never shows them to this token at all.
 *  - A deletion is `trashed: true`, never a hard delete. Drive keeps a trashed file restorable
 *    for thirty days, which is the difference between a sync mistake and a lost note.
 *  - Every upload is resumable, a two-hundred-byte `colors.json` included. One path for every
 *    size means the large one — a note carrying a lecture recording, a PDF with a term of ink
 *    on it — is the path that runs every day rather than the one nobody tested, and a chunk
 *    lost to a train tunnel is asked after and resumed instead of sent again from the start.
 *
 * The token is held in memory for one sync and written nowhere. When Drive answers 401 the
 * caller is asked once to clear it and fetch another; a second 401 is not a stale cache but a
 * grant that is gone, and it stops the sync as [DriveAuthException] rather than failing every
 * file in the library one at a time.
 */

/** A Drive call that failed in a way worth telling the user about, in words they can be shown. */
open class DriveException(message: String, val status: Int? = null, cause: Throwable? = null) :
    Exception(message, cause)

/** The grant is gone or was never finished: stop, and ask the user to connect again. */
class DriveAuthException(message: String) : DriveException(message, status = 401)

/** One file or folder as Drive lists it. [md5] and [size] are absent for folders, and only folders. */
data class DriveFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val parents: List<String> = emptyList(),
    val md5: String? = null,
    val size: Long? = null,
    val trashed: Boolean = false,
    val createdTime: String? = null,
    val modifiedTime: String? = null,
    val appProperties: Map<String, String> = emptyMap(),
) {
    val isFolder: Boolean get() = mimeType == DRIVE_FOLDER_MIME
}

const val DRIVE_FOLDER_MIME = "application/vnd.google-apps.folder"

/** The appProperty that marks the one folder this app syncs into, found by it and never by name. */
const val DRIVE_ROOT_PROPERTY = "xnotes_root"

/** What that folder is called when it is first made. The user may rename it; the property stays. */
const val DRIVE_ROOT_NAME = "XNotes"

/**
 * Drive, as the sync engine is allowed to use it. An interface so the engine's decisions about
 * conflicts, guards and half-failed syncs can be tested against a Drive made of a map, with no
 * network and nobody's notes anywhere near it.
 */
interface DriveRemote {
    /** Every untrashed file this app can see. Personal-library scale, so all of it, every sync. */
    fun listAll(): List<DriveFile>

    /** One file by id, or null where Drive says there is no such file for this token. */
    fun file(id: String): DriveFile?

    /** Folders carrying [DRIVE_ROOT_PROPERTY], oldest first. More than one is possible; see DriveAuth's caller. */
    fun findRoots(): List<DriveFile>

    fun createRoot(): DriveFile

    fun createFolder(name: String, parentId: String): DriveFile

    /** Into Drive's trash, restorable there. There is deliberately no hard delete beside this. */
    fun trash(id: String)

    /** Rename and/or reparent in one call. [removeParent] is where the scan found it, if it moves. */
    fun move(id: String, newName: String, addParent: String, removeParent: String?)

    /** The file's bytes into [dest], resuming a partial download where Drive allows it. */
    fun download(id: String, dest: File, expectedSize: Long? = null)

    fun uploadNew(source: File, name: String, parentId: String, mimeType: String): DriveFile

    /** New bytes for a file that keeps its id, its name and its place. */
    fun uploadUpdate(id: String, source: File, mimeType: String): DriveFile
}

// --- the wire, kept apart from the protocol so the protocol can be tested without it ---

/** A request body: a little JSON, or one slice of a file too large to hold in memory to send. */
sealed interface DriveBody {
    val length: Long

    class Bytes(val bytes: ByteArray, val contentType: String) : DriveBody {
        override val length: Long get() = bytes.size.toLong()
    }

    class Slice(val file: File, val offset: Long, override val length: Long) : DriveBody
}

data class DriveHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: DriveBody? = null,
)

/** One answer, its body still a stream: a downloaded recording is not read into memory to be written out. */
class DriveHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    /** The whole body as text. For JSON and errors, never for a file. */
    fun text(): String = body.readBytes().toString(Charsets.UTF_8)

    override fun close() {
        runCatching { body.close() }
        onClose()
    }
}

fun interface DriveTransport {
    @Throws(IOException::class)
    fun execute(request: DriveHttpRequest): DriveHttpResponse
}

/**
 * The one transport that opens sockets. Redirects are followed for GET alone: a download is
 * handed off to a signed address on another host, which the platform follows while dropping the
 * Authorization header, where a resumable upload's 308 is an answer in its own right — "this
 * much arrived, send the rest" — and following it anywhere would lose the upload.
 */
class HttpUrlConnectionTransport : DriveTransport {
    override fun execute(request: DriveHttpRequest): DriveHttpResponse {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        connection.requestMethod = request.method
        connection.connectTimeout = 30_000
        // Generous, because it also bounds waiting for the answer to an 8 MiB chunk sent over
        // whatever a lecture hall calls a network. A dead connection still ends the file, and
        // the engine carries on with the rest of the library.
        connection.readTimeout = 180_000
        connection.instanceFollowRedirects = request.method == "GET"
        connection.setRequestProperty("Accept", "application/json")
        for ((name, value) in request.headers) connection.setRequestProperty(name, value)
        val body = request.body
        if (body != null) {
            connection.doOutput = true
            if (body is DriveBody.Bytes) connection.setRequestProperty("Content-Type", body.contentType)
            connection.setFixedLengthStreamingMode(body.length)
            connection.outputStream.use { out ->
                when (body) {
                    is DriveBody.Bytes -> out.write(body.bytes)
                    is DriveBody.Slice -> FileInputStream(body.file).use { input ->
                        var skipped = 0L
                        while (skipped < body.offset) {
                            val n = input.skip(body.offset - skipped)
                            if (n <= 0L) throw IOException("the file to upload shrank while it was being sent")
                            skipped += n
                        }
                        val buffer = ByteArray(256 * 1024)
                        var left = body.length
                        while (left > 0L) {
                            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                            if (n < 0) throw IOException("the file to upload shrank while it was being sent")
                            out.write(buffer, 0, n)
                            left -= n
                        }
                    }
                }
            }
        }
        val status = connection.responseCode
        val headers = connection.headerFields.entries
            .mapNotNull { (name, values) -> name?.let { it to values.joinToString(", ") } }
            .toMap()
        val stream = if (status >= 400) {
            connection.errorStream ?: ByteArrayInputStream(ByteArray(0))
        } else {
            // A 308 or a 204 may carry no body at all, and asking for one is an exception on
            // some stacks rather than an empty stream.
            runCatching { connection.inputStream }.getOrElse { ByteArrayInputStream(ByteArray(0)) }
        }
        return DriveHttpResponse(status, headers, stream) { connection.disconnect() }
    }
}

// --- the protocol in the open, where a test can hold it ---

private const val DRIVE_API = "https://www.googleapis.com/drive/v3"
private const val DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3"

/** Everything sync reads of a file, asked for by name: Drive's default answer omits the hash. */
const val DRIVE_FILE_FIELDS =
    "id,name,mimeType,parents,md5Checksum,size,trashed,createdTime,modifiedTime,appProperties"

fun driveUrlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

/** One path segment. A Drive id needs none of this today; an id is still not a URL until it is encoded. */
fun drivePathSegment(value: String): String = driveUrlEncode(value).replace("+", "%20")

/** A value inside a Drive query's single quotes, where a quote or a backslash would end it early. */
fun escapeDriveQueryValue(value: String): String =
    value.replace("\\", "\\\\").replace("'", "\\'")

fun driveListUrl(query: String, pageToken: String? = null): String {
    val url = StringBuilder("$DRIVE_API/files")
        .append("?q=").append(driveUrlEncode(query))
        .append("&spaces=drive&pageSize=1000")
        .append("&fields=").append(driveUrlEncode("nextPageToken,incompleteSearch,files($DRIVE_FILE_FIELDS)"))
    if (pageToken != null) url.append("&pageToken=").append(driveUrlEncode(pageToken))
    return url.toString()
}

fun driveFileUrl(id: String): String =
    "$DRIVE_API/files/${drivePathSegment(id)}?fields=${driveUrlEncode(DRIVE_FILE_FIELDS)}"

/** The sync folder, asked for by the property only this app could have set, never by its name. */
fun driveRootQuery(): String =
    "appProperties has { key='${escapeDriveQueryValue(DRIVE_ROOT_PROPERTY)}' and value='1' }" +
        " and mimeType = '$DRIVE_FOLDER_MIME' and trashed = false"

/**
 * One file out of Drive's JSON. Strict about identity — a file with no id, name or type is not a
 * file sync can plan around, and skipping it in silence would read as a deletion — and literal
 * about the rest: `size` arrives as a string because Drive's JSON says so, and a folder simply
 * has no hash to give.
 */
fun parseDriveFile(obj: JSONObject): DriveFile {
    fun required(name: String): String {
        val value = if (obj.has(name) && !obj.isNull(name)) obj.optString(name) else ""
        if (value.isEmpty()) throw DriveException("Drive listed a file with no $name")
        return value
    }
    val parents = obj.optJSONArray("parents")?.let { list ->
        (0 until list.length()).mapNotNull { list.optString(it).ifEmpty { null } }
    } ?: emptyList()
    val properties = obj.optJSONObject("appProperties")?.let { held ->
        held.keys().asSequence().associateWith { held.optString(it) }
    } ?: emptyMap()
    return DriveFile(
        id = required("id"),
        name = required("name"),
        mimeType = required("mimeType"),
        parents = parents,
        md5 = obj.optString("md5Checksum").ifEmpty { null }?.lowercase(),
        size = if (obj.has("size") && !obj.isNull("size")) {
            obj.optString("size").toLongOrNull()
                ?: throw DriveException("Drive listed ${obj.optString("name")} with a size that is not a number")
        } else {
            null
        },
        trashed = obj.optBoolean("trashed", false),
        createdTime = obj.optString("createdTime").ifEmpty { null },
        modifiedTime = obj.optString("modifiedTime").ifEmpty { null },
        appProperties = properties,
    )
}

/** One page of a list, and the token for the next where there is one. Strict, like
 *  [parseDriveFile]: a page with no files array at all — a blank answer dressed as JSON, a
 *  middlebox's idea of one — is not an empty Drive folder, and reading it as one would plan
 *  the deletion of everything sync holds. An incomplete search is refused the same way. */
fun parseDriveFileList(obj: JSONObject): Pair<List<DriveFile>, String?> {
    if (obj.optBoolean("incompleteSearch", false)) {
        throw DriveException("Drive could not search the whole folder; nothing was taken from an incomplete listing")
    }
    val files = obj.optJSONArray("files")
        ?: throw DriveException("Drive's answer listed no files at all; nothing was taken from it")
    val out = ArrayList<DriveFile>(files.length())
    for (i in 0 until files.length()) {
        val held = files.optJSONObject(i) ?: throw DriveException("Drive listed something that is not a file")
        out.add(parseDriveFile(held))
    }
    return out to obj.optString("nextPageToken").ifEmpty { null }
}

/** The metadata an upload or a creation carries. Absent parts stay absent: an update renames nothing. */
fun driveMetadataJson(
    name: String? = null,
    parentId: String? = null,
    mimeType: String? = null,
    appProperties: Map<String, String> = emptyMap(),
): JSONObject {
    val obj = JSONObject()
    name?.let { obj.put("name", it) }
    mimeType?.let { obj.put("mimeType", it) }
    parentId?.let { obj.put("parents", JSONArray().put(it)) }
    if (appProperties.isNotEmpty()) {
        val held = JSONObject()
        for ((key, value) in appProperties) held.put(key, value)
        obj.put("appProperties", held)
    }
    return obj
}

/**
 * What a synced path is called on the wire. A note is a ZIP, but it is not offered to Drive as
 * one: Drive keeps the name either way, and `application/octet-stream` is what the notes folder
 * itself already writes them as, so nothing on either side is tempted to unpack or re-extend it.
 */
fun mimeTypeForPath(path: String): String = when {
    path.lowercase().endsWith(".pdf") -> "application/pdf"
    path.lowercase().endsWith(".json") -> "application/json"
    else -> "application/octet-stream"
}

/** The reasons inside Drive's error JSON, which are what tell a rate limit from a refusal. */
fun driveErrorReasons(body: String): Set<String> = try {
    val errors = JSONObject(body).optJSONObject("error")?.optJSONArray("errors") ?: JSONArray()
    (0 until errors.length()).mapNotNull { errors.optJSONObject(it)?.optString("reason")?.ifEmpty { null } }.toSet()
} catch (_: Exception) {
    emptySet()
}

/** Drive's own words for a failure, where it gave any, kept short enough to show beside a file name. */
fun driveErrorMessage(body: String): String? = try {
    JSONObject(body).optJSONObject("error")?.optString("message")?.ifEmpty { null }?.take(240)
} catch (_: Exception) {
    null
}

/**
 * Whether asking again could answer differently. A 403 is two different things wearing one
 * number — a rate limit, which passes, and a refusal, which does not — and only the reasons
 * inside tell them apart, so a bare 403 is believed the first time.
 */
fun isRetryableDriveStatus(status: Int, reasons: Set<String>): Boolean = when {
    status == 429 -> true
    status in 500..599 -> true
    status == 403 -> reasons.any {
        it == "rateLimitExceeded" || it == "userRateLimitExceeded" || it == "backendError" || it == "sharingRateLimitExceeded"
    }
    else -> false
}

/**
 * How long to wait before attempt [attempt] (1 for the first retry): Drive's own `Retry-After`
 * where it sent one, held to a minute so a sync cannot be parked for an afternoon, and otherwise
 * a second doubling to half a minute. Jitter is added by the caller, so this stays a table a
 * test can read.
 */
fun driveRetryDelayMs(attempt: Int, retryAfterSeconds: Long? = null): Long {
    retryAfterSeconds?.let { return (it * 1000L).coerceIn(0L, 60_000L) }
    val steps = (attempt - 1).coerceIn(0, 5)
    return (1000L shl steps).coerceAtMost(32_000L)
}

/** A resumable chunk: a multiple of 256 KiB, as Drive requires of every chunk but the last. */
const val DRIVE_CHUNK_BYTES: Long = 8L * 1024 * 1024

fun uploadChunkLength(offset: Long, total: Long, chunk: Long = DRIVE_CHUNK_BYTES): Long =
    minOf(chunk, (total - offset).coerceAtLeast(0L))

/** `Content-Range` for one chunk, and for the empty file, which is a range of nothing Drive still wants told. */
fun uploadContentRange(offset: Long, length: Long, total: Long): String =
    if (total == 0L || length == 0L) "bytes */$total" else "bytes $offset-${offset + length - 1}/$total"

/**
 * How much of an upload Drive says it holds, out of a 308's `Range: bytes=0-262143` — one past
 * the last byte, so it is where the next chunk starts. Absent or unreadable means nothing is
 * known to have arrived, and the caller decides what that costs.
 */
fun parseUploadRange(header: String?): Long? {
    val held = header?.trim() ?: return null
    val match = Regex("""bytes=0-(\d+)""").matchEntire(held) ?: return null
    return match.groupValues[1].toLongOrNull()?.plus(1L)
}

// --- the client ---

/**
 * One sync's worth of Drive. [reauthorize] is asked, at most once, for a fresh token in place of
 * the one Drive just refused — clearing the platform's cache first is the caller's half of that
 * (see DriveAuth) — and answers null where getting one would need the user, which ends the sync
 * as a request to connect again rather than as a library of failures.
 */
class DriveClient(
    initialToken: String,
    private val reauthorize: (stale: String) -> String?,
    private val transport: DriveTransport = HttpUrlConnectionTransport(),
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val jitterMs: () -> Long = { Random.nextLong(0L, 501L) },
) : DriveRemote {

    private var token: String = initialToken
    private var reauthorized = false

    override fun listAll(): List<DriveFile> = list("trashed = false")

    override fun findRoots(): List<DriveFile> =
        list(driveRootQuery()).filter { it.isFolder && !it.trashed }
            // RFC 3339 in UTC, so the text sorts as the time does; the id only breaks a tie the
            // same way on every device, which is the point — two devices must pick one folder.
            .sortedWith(compareBy({ it.createdTime ?: "" }, { it.id }))

    private fun list(query: String): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        var page: String? = null
        do {
            val (files, next) = json("GET", driveListUrl(query, page)).let { parseDriveFileList(it) }
            out.addAll(files)
            page = next
        } while (page != null)
        return out
    }

    override fun file(id: String): DriveFile? =
        request("GET", driveFileUrl(id)).use { answer ->
            when (answer.status) {
                200 -> parseDriveFile(JSONObject(answer.text()))
                404 -> null
                else -> throw failure("asking Drive about a file", answer)
            }
        }

    override fun createRoot(): DriveFile = create(
        driveMetadataJson(
            name = DRIVE_ROOT_NAME,
            mimeType = DRIVE_FOLDER_MIME,
            appProperties = mapOf(DRIVE_ROOT_PROPERTY to "1"),
        ),
    )

    override fun createFolder(name: String, parentId: String): DriveFile =
        create(driveMetadataJson(name = name, parentId = parentId, mimeType = DRIVE_FOLDER_MIME))

    private fun create(metadata: JSONObject): DriveFile =
        parseDriveFile(
            json("POST", "$DRIVE_API/files?fields=${driveUrlEncode(DRIVE_FILE_FIELDS)}", body = jsonBody(metadata), creates = true),
        )

    override fun trash(id: String) {
        json("PATCH", driveFileUrl(id), body = jsonBody(JSONObject().put("trashed", true)))
    }

    override fun move(id: String, newName: String, addParent: String, removeParent: String?) {
        val url = StringBuilder(driveFileUrl(id))
        if (removeParent != null && removeParent != addParent) {
            url.append("&addParents=").append(driveUrlEncode(addParent))
            url.append("&removeParents=").append(driveUrlEncode(removeParent))
        }
        json("PATCH", url.toString(), body = jsonBody(JSONObject().put("name", newName)))
    }

    /**
     * A file's bytes, with the partial download kept across a dropped connection: Drive answers
     * a `Range` request with the rest, so a recording interrupted at forty megabytes costs the
     * remainder and not the whole lecture again. A server that ignores the range and answers
     * 200 is believed instead — the file starts over — because appending a whole file to half
     * of itself is the one outcome worse than sending it twice. Whether the bytes are the right
     * bytes is the engine's hash check, not this method's word.
     */
    override fun download(id: String, dest: File, expectedSize: Long?) {
        dest.parentFile?.mkdirs()
        if (!dest.exists()) dest.createNewFile()
        var attempt = 0
        while (true) {
            attempt++
            val held = dest.length()
            if (expectedSize != null && held == expectedSize && attempt > 1) return
            if (expectedSize != null && held > expectedSize) FileOutputStream(dest).close()
            val from = dest.length()
            val headers = if (from > 0L) mapOf("Range" to "bytes=$from-") else emptyMap()
            try {
                request("GET", "$DRIVE_API/files/${drivePathSegment(id)}?alt=media", headers = headers).use { answer ->
                    when (answer.status) {
                        200 -> FileOutputStream(dest).use { answer.body.copyTo(it) }
                        206 -> FileOutputStream(dest, true).use { answer.body.copyTo(it) }
                        416 -> {
                            // Asked past the end: either it all arrived, or what is held is not
                            // this file's beginning and only starting over is honest.
                            if (expectedSize == null || dest.length() != expectedSize) FileOutputStream(dest).close()
                            else return
                        }
                        404 -> throw DriveException("the file is no longer in Drive", status = 404)
                        else -> throw failure("downloading from Drive", answer)
                    }
                }
                if (expectedSize == null || dest.length() == expectedSize) return
                if (attempt >= MAX_ATTEMPTS) {
                    throw DriveException("the download stopped at ${dest.length()} of $expectedSize bytes")
                }
            } catch (e: IOException) {
                if (attempt >= MAX_ATTEMPTS) throw DriveException("the download was interrupted (${e.message ?: "network"})", cause = e)
            }
            sleeper(driveRetryDelayMs(attempt) + jitterMs())
        }
    }

    override fun uploadNew(source: File, name: String, parentId: String, mimeType: String): DriveFile =
        resumable(
            method = "POST",
            url = "$DRIVE_UPLOAD/files?uploadType=resumable&fields=${driveUrlEncode(DRIVE_FILE_FIELDS)}",
            metadata = driveMetadataJson(name = name, parentId = parentId, mimeType = mimeType),
            source = source,
            mimeType = mimeType,
        )

    override fun uploadUpdate(id: String, source: File, mimeType: String): DriveFile =
        resumable(
            method = "PATCH",
            url = "$DRIVE_UPLOAD/files/${drivePathSegment(id)}?uploadType=resumable&fields=${driveUrlEncode(DRIVE_FILE_FIELDS)}",
            // No name and no parents: new bytes for the file that is already there, and nothing
            // about where it lives is this call's to change.
            metadata = JSONObject(),
            source = source,
            mimeType = mimeType,
        )

    /**
     * One resumable upload, whole: a session, then chunks, and after any interruption a question
     * — how much do you hold? — rather than a guess. Drive's answer to that question is the only
     * offset ever resumed from, because a chunk whose answer was lost may have landed whole, in
     * part, or not at all, and the three look identical from here. A session Drive has forgotten
     * (404, a week on or cancelled) ends this file; the next sync starts it cleanly, which is a
     * better answer than quietly beginning again inside a sync the user is watching.
     */
    private fun resumable(method: String, url: String, metadata: JSONObject, source: File, mimeType: String): DriveFile {
        val total = source.length()
        val session = request(
            method,
            url,
            headers = mapOf(
                "X-Upload-Content-Type" to mimeType,
                "X-Upload-Content-Length" to total.toString(),
            ),
            body = jsonBody(metadata),
        ).use { answer ->
            if (answer.status !in 200..299) throw failure("starting an upload to Drive", answer)
            answer.header("Location") ?: throw DriveException("Drive started an upload without saying where to send it")
        }

        var offset = 0L
        var failures = 0
        while (true) {
            val length = uploadChunkLength(offset, total)
            val answer = try {
                request(
                    "PUT",
                    session,
                    headers = mapOf(
                        "Content-Range" to uploadContentRange(offset, length, total),
                        "Content-Type" to mimeType,
                    ),
                    body = if (length == 0L) DriveBody.Bytes(ByteArray(0), mimeType) else DriveBody.Slice(source, offset, length),
                    retryTransient = false,
                )
            } catch (e: IOException) {
                failures++
                if (failures >= MAX_ATTEMPTS) throw DriveException("the upload was interrupted (${e.message ?: "network"})", cause = e)
                sleeper(driveRetryDelayMs(failures) + jitterMs())
                heldByDrive(session, total)?.let { held ->
                    held.file?.let { return it }
                    offset = held.offset
                }
                continue
            }
            answer.use {
                when {
                    it.status in 200..299 -> return parseDriveFile(JSONObject(it.text()))
                    it.status == 308 -> {
                        // What arrived, by Drive's count. No Range at all means none of it did,
                        // and a chunk that lands nothing five times is a connection to give up
                        // on for this file rather than a loop to sit in.
                        val arrived = parseUploadRange(it.header("Range")) ?: 0L
                        if (arrived > offset) {
                            failures = 0
                        } else {
                            failures++
                            if (failures >= MAX_ATTEMPTS) {
                                throw DriveException("the upload stopped making progress at $offset of $total bytes")
                            }
                            sleeper(driveRetryDelayMs(failures) + jitterMs())
                        }
                        offset = arrived
                    }
                    it.status == 404 -> throw DriveException("Drive no longer knows this upload; the next sync will start it again", status = 404)
                    else -> {
                        // Read once, here: the reasons that say whether waiting helps and the
                        // words shown where it would not are in the same body.
                        val said = runCatching { it.text() }.getOrDefault("")
                        if (!isRetryableDriveStatus(it.status, driveErrorReasons(said))) {
                            throw failure("uploading to Drive", it.status, said)
                        }
                        failures++
                        if (failures >= MAX_ATTEMPTS) throw DriveException("Drive kept asking to wait (HTTP ${it.status})", status = it.status)
                        sleeper(driveRetryDelayMs(failures, it.header("Retry-After")?.toLongOrNull()) + jitterMs())
                        heldByDrive(session, total)?.let { held ->
                            held.file?.let { return it }
                            offset = held.offset
                        }
                    }
                }
            }
            if (offset > total) throw DriveException("Drive says it holds more of the upload than the file has")
        }
    }

    /** What Drive holds of a session, and the finished file where the session is done. */
    private data class HeldUpload(val offset: Long, val file: DriveFile?)

    /**
     * How much of a session Drive holds, asked with an empty PUT at `bytes * / total`. Null where
     * the question itself went unanswered, so the caller keeps the offset it had rather than
     * inventing one. A finished upload answers with the file itself, and that answer is the
     * result — asking a finalized session to take another empty PUT can only fail it.
     */
    private fun heldByDrive(session: String, total: Long): HeldUpload? = try {
        request(
            "PUT",
            session,
            headers = mapOf("Content-Range" to "bytes */$total"),
            body = DriveBody.Bytes(ByteArray(0), "application/octet-stream"),
            retryTransient = false,
        ).use { answer ->
            when {
                answer.status == 308 -> HeldUpload(parseUploadRange(answer.header("Range")) ?: 0L, null)
                answer.status in 200..299 -> HeldUpload(total, parseDriveFile(JSONObject(answer.text())))
                else -> null
            }
        }
    } catch (_: IOException) {
        null
    }

    private fun jsonBody(obj: JSONObject): DriveBody.Bytes =
        DriveBody.Bytes(obj.toString().toByteArray(Charsets.UTF_8), "application/json; charset=UTF-8")

    /** A call whose answer is JSON, or a [DriveException] carrying Drive's own words for why not. */
    private fun json(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: DriveBody? = null,
        creates: Boolean = false,
    ): JSONObject =
        request(method, url, headers, body, creates = creates).use { answer ->
            if (answer.status !in 200..299) throw failure("talking to Drive", answer)
            val text = answer.text()
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }

    private fun failure(what: String, answer: DriveHttpResponse): DriveException =
        failure(what, answer.status, runCatching { answer.text() }.getOrDefault(""))

    private fun failure(what: String, status: Int, body: String): DriveException {
        val said = driveErrorMessage(body)
        return DriveException(
            if (said != null) "$what failed: $said (HTTP $status)" else "$what failed (HTTP $status)",
            status = status,
        )
    }

    /**
     * One request, with the token on it, a single fresh token where Drive refuses the old one,
     * and backoff where waiting could help. [retryTransient] is off only for upload chunks, which
     * have a better question to ask after a failure than "again?".
     *
     * A network failure is retried here only for calls that change nothing or change it to a
     * state rather than by an amount — a list, a get, a trash, a move. Creating is not retried
     * on a lost answer, because the folder may well have been created and a second one of the
     * same name is a library with two of everything; the file fails, and the next sync sees
     * whichever folder is actually there.
     */
    private fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: DriveBody? = null,
        retryTransient: Boolean = true,
        creates: Boolean = false,
    ): DriveHttpResponse {
        var attempt = 0
        while (true) {
            attempt++
            val answer = try {
                transport.execute(
                    DriveHttpRequest(method, url, headers + ("Authorization" to "Bearer $token"), body),
                )
            } catch (e: IOException) {
                if (!retryTransient || creates || attempt >= MAX_ATTEMPTS) throw e
                sleeper(driveRetryDelayMs(attempt) + jitterMs())
                continue
            }
            if (answer.status == 401) {
                answer.close()
                if (reauthorized) throw DriveAuthException("Google Drive access needs to be granted again")
                // Marked only once a fresh token is actually in hand: a transient failure
                // fetching one throws as itself, and must not spend the one reauthorization
                // a later file in this same sync may still need.
                token = reauthorize(token)
                    ?: throw DriveAuthException("Google Drive access needs to be granted again")
                reauthorized = true
                continue
            }
            if (retryTransient && attempt < MAX_ATTEMPTS && answer.status >= 400) {
                // The reasons live in the body, so a refusal is read before it is decided; one
                // that turns out not to be retryable is handed back with its body put back.
                val held = runCatching { answer.body.readBytes() }.getOrDefault(ByteArray(0))
                val status = answer.status
                val answerHeaders = answer.headers
                answer.close()
                // A rate limit created nothing and is worth waiting out even here; a 5xx may
                // have created the folder and lost the answer, which is the ambiguous case.
                if (isRetryableDriveStatus(status, driveErrorReasons(held.toString(Charsets.UTF_8))) && !(creates && status >= 500)) {
                    sleeper(
                        driveRetryDelayMs(
                            attempt,
                            answerHeaders.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.toLongOrNull(),
                        ) + jitterMs(),
                    )
                    continue
                }
                return DriveHttpResponse(status, answerHeaders, held.inputStream())
            }
            return answer
        }
    }

    private companion object {
        /** Tries at one call before the file is left for the next sync. Backoff makes this minutes, not a burst. */
        const val MAX_ATTEMPTS = 5
    }
}
