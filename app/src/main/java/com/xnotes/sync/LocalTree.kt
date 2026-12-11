package com.xnotes.sync

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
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
 * Snapshot and write-back are not here yet; this slice only reads.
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
