package com.xnotes.sync.dropbox

import android.content.Context
import com.xnotes.sync.CloudService
import com.xnotes.sync.CloudStorage
import com.xnotes.sync.SecureBlob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.Normalizer
import java.time.Instant

/** Dropbox over its HTTP API, signed in with OAuth PKCE. Only the refresh token is kept, in a [SecureBlob]. */
object DropboxService : CloudService {
    override val id = "dropbox"
    override val displayName = "Dropbox"

    private class Login(val refreshToken: String, val account: String)

    private fun blob(context: Context) = SecureBlob(context, "dropbox_secure", "n_notes_dropbox_key")

    private fun login(context: Context): Login? = runCatching {
        val j = JSONObject(blob(context).load() ?: return null)
        Login(j.getString("refreshToken"), j.getString("account"))
    }.getOrNull()

    override fun account(context: Context): String? = login(context)?.account

    suspend fun signIn(context: Context, code: String, verifier: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tokens = DropboxApi.exchange(code.trim(), verifier)
            val refresh = tokens.getString("refresh_token")
            val account = DropboxApi(refresh, tokens.getString("access_token")).rpc("users/get_current_account", null).getString("email")
            blob(context).save(JSONObject().put("refreshToken", refresh).put("account", account).toString())
        }
    }

    override fun signOut(context: Context) = blob(context).clear()

    override fun rootFolderId(context: Context): String = "/"

    override fun storage(context: Context): CloudStorage =
        DropboxStorage(DropboxApi(login(context)?.refreshToken ?: throw IllegalStateException("Not signed in to Dropbox")))
}

/** Folder ids are display paths ("/" is the root); a file id is its lower-case path plus the rev it was listed with. */
private class DropboxStorage(private val api: DropboxApi) : CloudStorage {
    class File(val path: String, val rev: String, override val name: String, override val size: Long, override val lastModified: Long, override val hash: String?) :
        CloudStorage.RemoteFile {
        override val id get() = "$path#$rev"
    }

    /** Overwriting keeps the path, so the engine's "trash the old version" after an upload must not delete the new one. */
    private val uploaded = HashSet<String>()

    override fun list(folderId: String): CloudStorage.Listing {
        val folders = ArrayList<CloudStorage.RemoteFolder>()
        val files = ArrayList<CloudStorage.RemoteFile>()
        var page = api.rpc("files/list_folder", JSONObject().put("path", apiPath(folderId)).put("limit", 2000))
        while (true) {
            val entries = page.getJSONArray("entries")
            for (i in 0 until entries.length()) {
                val e = entries.getJSONObject(i)
                when (e.getString(".tag")) {
                    "folder" -> folders.add(CloudStorage.RemoteFolder(e.getString("path_display"), e.getString("name")))
                    "file" -> files.add(file(e))
                }
            }
            if (!page.getBoolean("has_more")) break
            page = api.rpc("files/list_folder/continue", JSONObject().put("cursor", page.getString("cursor")))
        }
        return CloudStorage.Listing(folders, files)
    }

    override fun createFolder(parentId: String, name: String): String =
        api.rpc("files/create_folder_v2", JSONObject().put("path", child(parentId, name)).put("autorename", false))
            .getJSONObject("metadata").getString("path_display")

    override fun ensureFolderPath(parentId: String, segments: List<String>): String = segments.fold(parentId) { current, seg ->
        find(current, seg) ?: runCatching { createFolder(current, seg) }.getOrElse { find(current, seg) ?: throw it }
    }

    // Another device may create the same folder between the list and the create.
    private fun find(parentId: String, name: String) = list(parentId).folders.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id

    // shortcut: single-request upload is capped at 150 MB, switch to upload sessions if notes ever get that big.
    override fun upload(parentId: String, name: String, file: java.io.File, lastModified: Long, replacing: CloudStorage.RemoteFile?, onlyIfNew: Boolean): CloudStorage.Uploaded {
        val path = child(parentId, name)
        // Dropbox paths ignore case, so a replaced file at the same path in any case is the precondition.
        val rev = (replacing as? File)?.takeIf { nfc(it.path) == nfc(path.lowercase()) }?.rev
        val mode: Any = when {
            rev != null -> JSONObject().put(".tag", "update").put("update", rev)
            onlyIfNew -> "add"
            else -> "overwrite"
        }
        val arg = JSONObject().put("path", path).put("mode", mode).put("autorename", false).put("mute", true)
            .put("client_modified", Instant.ofEpochSecond(lastModified / 1000).toString())
        val sent = file(api.upload(arg, file))
        uploaded.add(sent.path)
        return CloudStorage.Uploaded(sent.id, sent.lastModified)
    }

    override fun download(file: CloudStorage.RemoteFile, to: java.io.File) = api.download("rev:${(file as File).rev}", to)

    override fun trashFile(id: String) {
        val path = id.substringBeforeLast('#')
        if (path in uploaded) return
        api.rpc("files/delete_v2", JSONObject().put("path", path).put("parent_rev", id.substringAfterLast('#')))
    }

    override fun trashFolder(id: String) {
        api.rpc("files/delete_v2", JSONObject().put("path", id))
    }

    override fun hash(file: java.io.File): String = file.inputStream().use { DropboxApi.contentHash(it) }

    private fun file(e: JSONObject) = File(
        e.getString("path_lower"), e.getString("rev"), e.getString("name"), e.getLong("size"),
        Instant.parse(e.getString("client_modified")).toEpochMilli(), e.optString("content_hash").ifEmpty { null },
    )

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    private fun apiPath(folderId: String) = folderId.trimEnd('/')

    private fun child(parentId: String, name: String) = apiPath(parentId) + "/" + name
}
