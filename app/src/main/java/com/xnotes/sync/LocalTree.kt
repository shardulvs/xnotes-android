package com.xnotes.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.xnotes.platform.PdfExports
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream

/**
 * The notes folder as sync sees it: a recursive SAF walk of the granted tree, which is the same
 * DocumentsContract conversation the explorer has in `browseChildren`, held to a stricter
 * standard. The explorer may shrug at a folder it cannot list and show it empty; sync may not,
 * because an empty folder and a folder whose permission was lost decide very differently —
 * one is a library somebody cleared out, the other is a library still sitting there, and a
 * plan made from the second read as the first deletes it from Drive. So every failure here is
 * a [LocalScanException] and no failure is an empty list: a query that answers nothing, a row
 * with no name or no type, a file that will not open, a name that cannot be one segment of a
 * path, two files claiming one path. An empty scan means the folder was asked and is empty.
 *
 * Paths are built from display names, never from document ids: an id is a path in the app's own
 * provider and an opaque row number in others, and the same library granted through another
 * provider must still be the same paths. The ids and URIs a scan met are kept beside each file
 * all the same, because the executor that follows will need to open, replace and delete what
 * the scan found, and the folder ids to put a download where it belongs without walking the
 * tree again. They are as of the scan and no fresher, so anything written through them is
 * checked against the hash first — that discipline is the executor's, and the reason a file
 * carries its hash out of here rather than only its name.
 *
 * Snapshot and write-back are at the end of this file, held to the same standard: a file that
 * lands under another name than the one agreed is taken back and refused, never quietly kept.
 */

/** A scan that could not be believed whole. The message names the folder or file it stopped at. */
class LocalScanException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * One syncable file as the scan found it. [size] and [hash] always describe the same bytes: the
 * ones read, or the ones the cache was taken from at exactly this size and modified time.
 * [cache] is what the ledger may remember for next time, and is null where remembering would
 * be a guess — no modified time to match against, or a file that changed size between being
 * listed and being read, so its listed time belongs to other bytes.
 */
data class ScannedFile(
    val path: String,
    val documentUri: String,
    val documentId: String,
    val parentDocumentId: String,
    val size: Long,
    val modified: Long,
    val hash: String,
    val hashFromCache: Boolean,
    val cache: HashCacheEntry?,
) {
    fun toLocalEntry(): LocalEntry = LocalEntry(path, hash, size)
}

/**
 * A whole notes folder, asked and answered. [folders] is every folder walked by path — the root
 * is `""` — to its document id. [ignored] counts what was left alone where it stood: stray
 * files, and hidden folders counted once rather than by their unopened contents.
 */
data class LocalScan(
    val files: List<ScannedFile>,
    val folders: Map<String, String> = emptyMap(),
    val ignored: Int = 0,
) {
    val bytes: Long get() = files.sumOf { it.size }
}

/** What a scan does with one child of a folder. */
enum class ChildKind { DESCEND, INCLUDE, IGNORE }

/** [name] under [parent], the root being `""`. */
fun childPath(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"

/**
 * Whether a display name can be one segment of a sync path at all. A slash in a name — a cloud
 * provider can hold one — would make one file read as a folder and a file, and `.` and `..`
 * are not names but directions. Such a child stops the scan rather than being skipped: a
 * syncable note skipped in silence is a note the planner is told was deleted.
 */
fun isUsableSegment(name: String): Boolean =
    name.isNotEmpty() && name != "." && name != ".." && '/' !in name

/**
 * Whether the folder or file at [path] is walked, taken, or left alone, agreeing with
 * [isSyncablePath] about where the line falls: documents and everything inside a `.xnote`
 * sidecar, hidden folders inside the sidecar included, since the trash and the templates live
 * there. A `.xnote` buried in somebody else's hidden folder is theirs and stays unopened.
 */
fun classifyChild(path: String, isDirectory: Boolean): ChildKind {
    if (!isDirectory) return if (isSyncablePath(path)) ChildKind.INCLUDE else ChildKind.IGNORE
    val segments = path.split('/')
    val sidecar = segments.indexOf(".xnote")
    if (sidecar >= 0 && segments.take(sidecar).none { it.startsWith(".") }) return ChildKind.DESCEND
    return if (segments.any { it.startsWith(".") }) ChildKind.IGNORE else ChildKind.DESCEND
}

/**
 * The cached hash, if the file still lists at exactly the size and modified time it was read
 * at. Both, exactly: an edit can keep a size, and a coarse clock can keep a time. A file the
 * provider gives no time for ([modified] 0) or no size for ([size] negative) is read again
 * every time, because there is nothing to match it against, and [fullRescan] — the setting
 * for the medium whose clock is too coarse to notice an edit at all — reads everything again.
 */
fun reusableHash(cache: HashCacheEntry?, size: Long, modified: Long, fullRescan: Boolean): String? =
    cache?.takeIf { !fullRescan && size >= 0L && modified > 0L && it.size == size && it.modified == modified }?.hash

/**
 * Why [paths] cannot be one library, or null if they can. A provider may hold two files of one
 * name, or a file and a folder of one name with notes inside the folder; Drive's mirror of the
 * tree can hold neither, and picking one of the two to believe would plan the other away.
 */
fun pathConflict(paths: Collection<String>): String? {
    val seen = HashSet<String>()
    for (path in paths) if (!seen.add(path)) return "two files are both $path"
    for (path in paths) {
        var slash = path.indexOf('/')
        while (slash >= 0) {
            val folder = path.substring(0, slash)
            if (folder in seen) return "$folder is both a file and the folder holding $path"
            slash = path.indexOf('/', slash + 1)
        }
    }
    return null
}

/**
 * A walk of the tree at [treeUri] — a folder the user granted, or the app's own storage, which
 * answers the same calls. IO throughout, and a first scan reads every byte of the library, so
 * call it off the main thread and expect it to take as long as the library is large.
 */
class LocalTree(private val resolver: ContentResolver, private val treeUri: String) {

    private data class Child(
        val name: String,
        val documentId: String,
        val isDirectory: Boolean,
        val size: Long,
        val modified: Long,
    )

    /**
     * Every syncable file under the root, hashed. [cache] is the ledger's, by path;
     * [fullRescan] ignores it. [onProgress] is told how many files have been taken so far, on
     * this thread, for a settings screen with a large library to sit through.
     */
    @Throws(LocalScanException::class)
    fun scan(
        cache: Map<String, HashCacheEntry> = emptyMap(),
        fullRescan: Boolean = false,
        onProgress: (Int) -> Unit = {},
    ): LocalScan {
        val tree = Uri.parse(treeUri)
        val rootId = try {
            DocumentsContract.getTreeDocumentId(tree)
        } catch (e: Exception) {
            throw LocalScanException("the notes folder is not a folder this device still knows", e)
        }
        val files = ArrayList<ScannedFile>()
        val folders = LinkedHashMap<String, String>()
        // One document reached twice is a cycle or an alias; walked again it would either never
        // finish or put one note at two paths, and neither is a library to plan from.
        val walked = HashSet<String>()
        var ignored = 0

        fun walk(path: String, documentId: String) {
            if (!walked.add(documentId)) {
                throw LocalScanException("${path.ifEmpty { "the notes folder" }} leads back to a folder already walked")
            }
            folders[path] = documentId
            for (child in children(tree, path, documentId)) {
                if (!isUsableSegment(child.name)) {
                    throw LocalScanException("a name in ${path.ifEmpty { "the notes folder" }} cannot be part of a sync path: ${child.name}")
                }
                val at = childPath(path, child.name)
                when (classifyChild(at, child.isDirectory)) {
                    ChildKind.DESCEND -> walk(at, child.documentId)
                    ChildKind.IGNORE -> ignored++
                    ChildKind.INCLUDE -> {
                        files.add(read(tree, at, child, documentId, cache[at], fullRescan))
                        onProgress(files.size)
                    }
                }
            }
        }

        walk("", rootId)
        pathConflict(files.map { it.path })?.let { throw LocalScanException(it) }
        return LocalScan(files.sortedBy { it.path }, folders, ignored)
    }

    /** One folder's children, whole or not at all. */
    private fun children(tree: Uri, path: String, documentId: String): List<Child> {
        val where = path.ifEmpty { "the notes folder" }
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val cursor = try {
            resolver.query(
                uri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
                null, null, null,
            )
        } catch (e: Exception) {
            // A lost grant arrives here as a SecurityException, which is the case this whole
            // file is strict for: the folder is not empty, it is unreachable.
            throw LocalScanException("$where could not be listed (${e.message ?: e.javaClass.simpleName})", e)
        } ?: throw LocalScanException("$where could not be listed")
        return cursor.use { c ->
            fun column(name: String): Int = c.getColumnIndex(name).also {
                if (it < 0) throw LocalScanException("$where was listed without $name")
            }
            val nameAt = column(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val idAt = column(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val typeAt = column(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeAt = column(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedAt = column(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val out = ArrayList<Child>()
            while (c.moveToNext()) {
                val name = c.getString(nameAt)
                    ?: throw LocalScanException("something in $where was listed with no name")
                val id = c.getString(idAt)
                    ?: throw LocalScanException("$name in $where was listed with no document")
                // A folder taken for a stray file takes its whole contents out of the scan,
                // which the planner would hear as those notes being deleted.
                val type = c.getString(typeAt)
                    ?: throw LocalScanException("$name in $where was listed with no type")
                out.add(
                    Child(
                        name = name,
                        documentId = id,
                        isDirectory = type == DocumentsContract.Document.MIME_TYPE_DIR,
                        // Unreported is kept apart from zero: a note of no bytes and a note of
                        // unknown bytes are hashed alike and cached very differently.
                        size = if (c.isNull(sizeAt)) -1L else c.getLong(sizeAt).coerceAtLeast(-1L),
                        modified = if (c.isNull(modifiedAt)) 0L else c.getLong(modifiedAt).coerceAtLeast(0L),
                    ),
                )
            }
            out
        }
    }

    /** One file, from the cache where the cache can be believed and from its bytes otherwise. */
    private fun read(
        tree: Uri,
        path: String,
        child: Child,
        parentDocumentId: String,
        cached: HashCacheEntry?,
        fullRescan: Boolean,
    ): ScannedFile {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, child.documentId)
        val reused = reusableHash(cached, child.size, child.modified, fullRescan)
        if (reused != null) {
            return ScannedFile(path, uri.toString(), child.documentId, parentDocumentId,
                child.size, child.modified, reused, hashFromCache = true, cache = cached)
        }
        val counting = try {
            val input = resolver.openInputStream(uri)
                ?: throw LocalScanException("$path would not open")
            CountingInputStream(input)
        } catch (e: LocalScanException) {
            throw e
        } catch (e: Exception) {
            throw LocalScanException("$path would not open (${e.message ?: e.javaClass.simpleName})", e)
        }
        val hash = try {
            counting.use { ContentHash.of(it) }
        } catch (e: Exception) {
            throw LocalScanException("$path could not be read through (${e.message ?: e.javaClass.simpleName})", e)
        }
        // The bytes read are the size, not the bytes listed: the two are a listing apart, and a
        // note being saved in between is ordinary. Where they disagree the hash still stands —
        // it is of what was read — but nothing is cached, because the listed time belongs to
        // the listed bytes. The executor's snapshot check is what catches a file still moving.
        val size = counting.count
        val cache = if (child.modified > 0L && child.size == size) HashCacheEntry(size, child.modified, hash) else null
        return ScannedFile(path, uri.toString(), child.documentId, parentDocumentId,
            size, child.modified, hash, hashFromCache = false, cache = cache)
    }

    /** How many bytes went through, so a hash and a size can be of the same reading. */
    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) count += it }
    }
}

/**
 * The notes folder as the sync engine is allowed to touch it. An interface for the same reason
 * Drive is one: the engine can be held by tests against a folder made of a map, and the SAF
 * conversation below — providers that rename what they are given, moves some of them refuse —
 * stays in one place with the scan that already speaks it.
 *
 * Every method either does the whole thing or throws with words the user can be shown beside a
 * file name. Nothing here decides anything: whether a file may be overwritten, deleted or
 * moved at all was settled by the planner and re-checked by the engine before the call.
 */
interface LocalFiles {
    fun scan(cache: Map<String, HashCacheEntry>, fullRescan: Boolean, onProgress: (Int) -> Unit): LocalScan

    /** A scanned file's identity in the terms the editor names open documents by. */
    fun documentKey(file: ScannedFile): String

    /** The file's bytes into [dest], whole. The engine hashes the copy before believing it. */
    fun copyOut(file: ScannedFile, dest: File)

    /** The hash of the file as it is now, for asking whether it moved since the scan. */
    fun hashNow(file: ScannedFile): String

    /**
     * [source]'s bytes at [path]: over [existing] where the scan found one, and as a new file —
     * folders made on the way — where it did not. A new file that lands under any other name
     * than [path]'s is taken back and refused, because a provider that quietly made
     * `note (1).xnote` was saying something already stood there.
     */
    fun install(path: String, source: File, existing: ScannedFile?)

    fun delete(file: ScannedFile)

    /** The file at [toPath], by moving it where the provider allows and by a verified copy where it does not. */
    fun move(file: ScannedFile, toPath: String)
}

/** A local write that would not happen whole. The message is for the user, beside the file's name. */
class LocalWriteException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * [LocalFiles] over the granted tree, or the app's own storage answering the same calls. The
 * folder ids a scan walked are kept and grown as folders are made, so putting a term of
 * downloads into one new folder asks the provider for that folder once.
 *
 * A PDF is read and written under the same lock its page export holds ([PdfExports.locked]):
 * a note closed a minute ago may still be having its pages drawn again, and a snapshot taken
 * through the middle of that, or a download laid over it, is exactly the torn file both sides
 * of this app are careful never to make. The lock is taken for every document rather than PDFs
 * alone — it costs a map look-up, and a rule with no exceptions is the one that stays true.
 */
class SafLocalFiles(private val resolver: ContentResolver, private val treeUri: String) : LocalFiles {

    private val tree: Uri get() = Uri.parse(treeUri)

    /** Folder path to document id, the root being `""`: the scan's, then this sync's additions. */
    private val folders = LinkedHashMap<String, String>()

    override fun scan(cache: Map<String, HashCacheEntry>, fullRescan: Boolean, onProgress: (Int) -> Unit): LocalScan =
        LocalTree(resolver, treeUri).scan(cache, fullRescan, onProgress).also {
            folders.clear()
            folders.putAll(it.folders)
        }

    override fun documentKey(file: ScannedFile): String = PdfExports.keyOf(file.documentUri)

    override fun copyOut(file: ScannedFile, dest: File) {
        dest.parentFile?.mkdirs()
        PdfExports.locked(file.documentUri) {
            val input = try {
                resolver.openInputStream(Uri.parse(file.documentUri))
            } catch (e: Exception) {
                throw LocalWriteException("${file.path} would not open (${e.message ?: e.javaClass.simpleName})", e)
            } ?: throw LocalWriteException("${file.path} would not open")
            try {
                input.use { held -> FileOutputStream(dest).use { held.copyTo(it) } }
            } catch (e: Exception) {
                throw LocalWriteException("${file.path} could not be read whole (${e.message ?: e.javaClass.simpleName})", e)
            }
        }
    }

    override fun hashNow(file: ScannedFile): String = PdfExports.locked(file.documentUri) {
        val input = try {
            resolver.openInputStream(Uri.parse(file.documentUri))
        } catch (e: Exception) {
            throw LocalWriteException("${file.path} would not open again (${e.message ?: e.javaClass.simpleName})", e)
        } ?: throw LocalWriteException("${file.path} would not open again")
        input.use { ContentHash.of(it) }
    }

    override fun install(path: String, source: File, existing: ScannedFile?) {
        if (existing != null) {
            PdfExports.locked(existing.documentUri) {
                writeOver(Uri.parse(existing.documentUri), source, path)
            }
            return
        }
        val parent = ensureFolder(parentPath(path))
        val name = path.substringAfterLast('/')
        val created = try {
            DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, parent),
                // What the notes folder already writes these as (see mimeTypeForPath): a type a
                // provider feels entitled to correct the extension for is a rename by another door.
                if (name.lowercase().endsWith(".pdf")) "application/pdf" else "application/octet-stream",
                name,
            )
        } catch (e: Exception) {
            throw LocalWriteException("$path could not be created (${e.message ?: e.javaClass.simpleName})", e)
        } ?: throw LocalWriteException("$path could not be created")
        val landed = displayName(created)
        if (landed != name) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw LocalWriteException(
                "$path could not be created under its own name" +
                    (landed?.let { " (the folder called it $it, so something already stands there)" } ?: ""),
            )
        }
        try {
            writeOver(created, source, path)
        } catch (e: Exception) {
            // Half a download left standing would be scanned next time as a local edit and
            // argued with; taken back, the next sync simply brings the file again.
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw e
        }
    }

    override fun delete(file: ScannedFile) {
        PdfExports.locked(file.documentUri) {
            val gone = try {
                DocumentsContract.deleteDocument(resolver, Uri.parse(file.documentUri))
            } catch (e: Exception) {
                throw LocalWriteException("${file.path} could not be deleted (${e.message ?: e.javaClass.simpleName})", e)
            }
            if (!gone) throw LocalWriteException("${file.path} could not be deleted")
        }
    }

    /**
     * A move the provider will do is a move: the file keeps its identity, its times and its
     * bytes, and a large PDF note trashed on another device does not travel through a copy here
     * either. Where the provider refuses — some do, and the app's own storage is not one of
     * them — the file is copied, the copy is hashed against what the scan read, and only a copy
     * that matches is allowed to stand in for the original, which goes last. A rename that
     * lands under another name is put back and refused, as a creation is.
     */
    override fun move(file: ScannedFile, toPath: String) {
        val toParent = ensureFolder(parentPath(toPath))
        val toName = toPath.substringAfterLast('/')
        val fromName = file.path.substringAfterLast('/')
        PdfExports.locked(file.documentUri) {
            var uri = Uri.parse(file.documentUri)
            if (file.parentDocumentId != toParent) {
                val moved = runCatching {
                    DocumentsContract.moveDocument(
                        resolver,
                        uri,
                        DocumentsContract.buildDocumentUriUsingTree(tree, file.parentDocumentId),
                        DocumentsContract.buildDocumentUriUsingTree(tree, toParent),
                    )
                }.getOrNull()
                if (moved == null) {
                    copyAside(file, toPath)
                    return@locked
                }
                uri = moved
                val landed = displayName(uri)
                if (landed != fromName && landed != toName) {
                    // The provider moved it and named it something of its own, which means the
                    // name was taken there. It is moved back rather than left as a stranger.
                    runCatching {
                        DocumentsContract.moveDocument(
                            resolver,
                            uri,
                            DocumentsContract.buildDocumentUriUsingTree(tree, toParent),
                            DocumentsContract.buildDocumentUriUsingTree(tree, file.parentDocumentId),
                        )
                    }
                    throw LocalWriteException("$toPath is already taken in that folder")
                }
            }
            if (displayName(uri) != toName) {
                // A rename that fails after the file crossed folders must not strand it
                // there under its old name: it is carried back first, and only then is
                // the move refused, so what stands on disk is what the ledger says.
                val putBack = {
                    if (file.parentDocumentId != toParent) {
                        runCatching {
                            DocumentsContract.moveDocument(
                                resolver,
                                uri,
                                DocumentsContract.buildDocumentUriUsingTree(tree, toParent),
                                DocumentsContract.buildDocumentUriUsingTree(tree, file.parentDocumentId),
                            )
                        }
                        Unit
                    }
                }
                val renamed = runCatching { DocumentsContract.renameDocument(resolver, uri, toName) }.getOrNull()
                if (renamed == null) {
                    putBack()
                    throw LocalWriteException("${file.path} could not be renamed to $toName")
                }
                if (displayName(renamed) != toName) {
                    runCatching { DocumentsContract.renameDocument(resolver, renamed, fromName) }
                    putBack()
                    throw LocalWriteException("$toPath is already taken in that folder")
                }
            }
        }
    }

    /** The move a provider would not do: a copy, verified byte for byte, and the original let go last. */
    private fun copyAside(file: ScannedFile, toPath: String) {
        val held = File.createTempFile("xnotes-move-", ".part")
        try {
            val input = resolver.openInputStream(Uri.parse(file.documentUri))
                ?: throw LocalWriteException("${file.path} would not open to be moved")
            input.use { from -> FileOutputStream(held).use { from.copyTo(it) } }
            if (held.inputStream().use { ContentHash.of(it) } != file.hash) {
                throw LocalWriteException("${file.path} changed while it was being moved")
            }
            install(toPath, held, existing = null)
            val gone = runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(file.documentUri)) }.getOrDefault(false)
            if (!gone) {
                // Both copies standing is a duplicate the next sync can see and settle; the
                // original deleted on a hope would not be. Said plainly either way.
                throw LocalWriteException("${file.path} was copied to $toPath but the original could not be removed")
            }
        } finally {
            held.delete()
        }
    }

    private fun writeOver(uri: Uri, source: File, path: String) {
        // Writing over truncates first, so the bytes standing there are copied aside
        // before a finger is laid on them: a write that fails halfway — no room, an
        // error, the process killed — puts them back rather than leaving a stump
        // where a note was, for the next scan to read as an edit.
        val backup = File.createTempFile("xnotes-overwrite-", ".part")
        try {
            val input = resolver.openInputStream(uri)
                ?: throw LocalWriteException("$path would not open for reading")
            input.use { held -> backup.outputStream().use { held.copyTo(it) } }
            try {
                val out = resolver.openOutputStream(uri, "wt")
                    ?: throw LocalWriteException("$path would not open for writing")
                out.use { held -> source.inputStream().use { it.copyTo(held) } }
            } catch (e: Exception) {
                runCatching {
                    val out = resolver.openOutputStream(uri, "wt")
                    out?.use { held -> backup.inputStream().use { it.copyTo(held) } }
                }
                throw e
            }
        } catch (e: LocalWriteException) {
            throw e
        } catch (e: Exception) {
            throw LocalWriteException("$path could not be written whole (${e.message ?: e.javaClass.simpleName})", e)
        } finally {
            backup.delete()
        }
    }

    /**
     * The document id of the folder at [path], making what is missing on the way down. A folder
     * a provider names something else was not made — a file of that name is standing there, most
     * likely — and is taken back rather than filled with notes at paths no scan will ever read
     * as the ones the ledger agreed.
     */
    private fun ensureFolder(path: String): String {
        folders[path]?.let { return it }
        val root = folders[""] ?: run {
            val held = try {
                DocumentsContract.getTreeDocumentId(tree)
            } catch (e: Exception) {
                throw LocalWriteException("the notes folder is not a folder this device still knows", e)
            }
            held.also { folders[""] = it }
        }
        if (path.isEmpty()) return root
        var parent = root
        var at = ""
        for (segment in path.split('/')) {
            at = childPath(at, segment)
            parent = folders[at] ?: run {
                val created = try {
                    DocumentsContract.createDocument(
                        resolver,
                        DocumentsContract.buildDocumentUriUsingTree(tree, parent),
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        segment,
                    )
                } catch (e: Exception) {
                    throw LocalWriteException("the folder $at could not be made (${e.message ?: e.javaClass.simpleName})", e)
                } ?: throw LocalWriteException("the folder $at could not be made")
                if (displayName(created) != segment) {
                    runCatching { DocumentsContract.deleteDocument(resolver, created) }
                    throw LocalWriteException("$at is already taken by something that is not that folder")
                }
                DocumentsContract.getDocumentId(created).also { folders[at] = it }
            }
        }
        return parent
    }

    private fun displayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}

/** The folder a path lives in, the root being `""`. */
fun parentPath(path: String): String = path.substringBeforeLast('/', "")
