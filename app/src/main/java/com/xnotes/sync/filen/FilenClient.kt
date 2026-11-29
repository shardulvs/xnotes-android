package com.xnotes.sync.filen

import org.json.JSONObject

/** Filen login, folder lookup and whole-file upload and download, on [FilenApi] and [FilenCrypto].
 * Only the v2 data scheme is used. v3 accounts log in, and files round-trip within this app. */
class FilenClient(private val api: FilenApi, private val session: FilenSession) {

    // The current (last) master key encrypts new metadata; all keys are tried when decrypting.
    private val encKey: String get() = session.masterKeys.last()
    private val allKeys: List<String> get() = session.masterKeys

    data class FileMetadata(
        val name: String, val size: Long, val mime: String,
        val key: String, val lastModified: Long, val hash: String?,
    )

    companion object {
        private const val CHUNK_SIZE = 1024 * 1024

        fun login(api: FilenApi, email: String, password: String, twoFactorCode: String): FilenSession {
            val info = api.authInfo(email)
            val derived = FilenCrypto.deriveAuth(password, info.salt, info.authVersion)
            val result = api.login(email, derived.password, twoFactorCode, info.authVersion)
            api.apiKey = result.apiKey
            val keys = LinkedHashSet<String>()
            result.masterKeys?.let { blob ->
                FilenCrypto.decryptMetadata(blob, listOf(derived.masterKey))?.split("|")?.forEach {
                    if (it.isNotBlank()) keys.add(it)
                }
            }
            keys.add(derived.masterKey)
            val base = api.baseFolderUuid()
            return FilenSession(email, result.apiKey, keys.toList(), info.authVersion, base)
        }
    }

    fun listFolders(parentUuid: String): List<Pair<String, FilenApi.RemoteFolder>> =
        api.dirContent(parentUuid).folders.mapNotNull { f ->
            decryptName(f.name)?.let { it to f }
        }

    data class DecryptedContent(
        val folders: List<Pair<String, FilenApi.RemoteFolder>>,
        val files: List<Triple<String, FilenApi.RemoteFile, FileMetadata>>,
    )

    /** One request per folder: decrypted subfolder names and file metadata together. */
    fun listDecrypted(parentUuid: String): DecryptedContent {
        val content = api.dirContent(parentUuid)
        // A name that cannot be decrypted fails the run; dropping it would read as a delete.
        val folders = content.folders.map { f -> (decryptName(f.name) ?: undecryptable(f.uuid)) to f }
        val files = content.files.map { file ->
            val meta = decryptFileMetadata(file.metadata) ?: undecryptable(file.uuid)
            Triple(meta.name, file, meta)
        }
        return DecryptedContent(folders, files)
    }

    /** Resolve (creating as needed) a chain of subfolders under [parentUuid]. Returns the deepest uuid. */
    fun ensureFolderPath(parentUuid: String, segments: List<String>): String {
        var current = parentUuid
        for (seg in segments) {
            val existing = listFolders(current).firstOrNull { it.first.equals(seg, ignoreCase = true) }
            current = existing?.second?.uuid ?: createFolder(current, seg)
        }
        return current
    }

    fun createFolder(parentUuid: String, name: String): String {
        val uuid = FilenCrypto.uuidV4()
        val nameEnc = FilenCrypto.encryptMetadata(JSONObject().put("name", name).toString(), encKey)
        api.createDir(uuid, nameEnc, FilenCrypto.hashFileNameV2(name), parentUuid)
        return uuid
    }

    /** Reads [file] one chunk at a time, so only a chunk is ever in memory. */
    fun uploadFile(parentUuid: String, fileName: String, file: java.io.File, lastModified: Long): String {
        val key = FilenCrypto.generateFileKey()
        val uploadKey = FilenCrypto.randomString(32)
        val rm = FilenCrypto.randomString(32)
        val uuid = FilenCrypto.uuidV4()
        val hash = FilenCrypto.sha512Hex(file)
        var size = 0L
        var chunks = 0
        file.inputStream().use { input ->
            val buf = ByteArray(CHUNK_SIZE)
            while (true) {
                var n = 0
                while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                if (n == 0) break
                api.uploadChunk(uuid, chunks++, parentUuid, uploadKey, FilenCrypto.encryptChunk(buf.copyOf(n), key))
                size += n
                if (n < buf.size) break
            }
        }
        val mime = "application/octet-stream"
        val metadataJson = JSONObject()
            .put("name", fileName).put("size", size).put("mime", mime)
            .put("key", key).put("lastModified", lastModified).put("hash", hash)
            .toString()
        val encryptedName = FilenCrypto.encryptMetadata(fileName, key)
        val nameHashed = FilenCrypto.hashFileNameV2(fileName)
        val encryptedSize = FilenCrypto.encryptMetadata(size.toString(), key)
        val encryptedMime = FilenCrypto.encryptMetadata(mime, key)
        val metadata = FilenCrypto.encryptMetadata(metadataJson, encKey)
        if (chunks == 0) {
            api.uploadEmpty(uuid, encryptedName, nameHashed, encryptedSize, parentUuid, encryptedMime, metadata)
        } else {
            api.uploadDone(uuid, encryptedName, nameHashed, encryptedSize, chunks, encryptedMime, rm, metadata, uploadKey)
        }
        return uuid
    }

    fun downloadFile(file: FilenApi.RemoteFile, meta: FileMetadata, to: java.io.File) {
        to.outputStream().use { out ->
            for (index in 0 until file.chunks) {
                val enc = api.downloadChunk(file.region, file.bucket, file.uuid, index)
                out.write(FilenCrypto.decryptChunk(enc, meta.key))
            }
        }
        if (meta.hash != null && !meta.hash.equals(FilenCrypto.sha512Hex(to), ignoreCase = true)) {
            to.delete()
            throw FilenException("Downloaded ${meta.name} does not match its hash")
        }
    }

    private fun undecryptable(uuid: String): Nothing = throw FilenException("Cannot decrypt the name of $uuid")

    fun trashFile(uuid: String) = api.trashFile(uuid)

    fun trashFolder(uuid: String) = api.trashDir(uuid)

    private fun decryptName(encrypted: String): String? {
        val plain = FilenCrypto.decryptMetadata(encrypted, allKeys) ?: return null
        return try {
            JSONObject(plain).optString("name").ifEmpty { null }
        } catch (e: Exception) {
            plain.ifBlank { null }
        }
    }

    private fun decryptFileMetadata(encrypted: String): FileMetadata? {
        val plain = FilenCrypto.decryptMetadata(encrypted, allKeys) ?: return null
        return try {
            val o = JSONObject(plain)
            val key = o.optString("key").ifEmpty { return null }
            val name = o.optString("name").ifEmpty { return null }
            FileMetadata(name, o.optLong("size"), o.optString("mime", "application/octet-stream"), key, o.optLong("lastModified"), o.optString("hash").ifEmpty { null })
        } catch (e: Exception) {
            null
        }
    }
}

/** Persisted Filen session. Held encrypted at rest by [FilenSecureStore]. */
data class FilenSession(
    val email: String,
    val apiKey: String,
    val masterKeys: List<String>,
    val authVersion: Int,
    val baseFolderUuid: String,
)
