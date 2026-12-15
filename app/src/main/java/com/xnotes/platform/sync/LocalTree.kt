package com.xnotes.platform.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.xnotes.core.sync.LocalItem
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.util.DocumentKind
import com.xnotes.core.util.FileStamp
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The folder the explorer browses, as sync reads and writes it: through the Storage Access Framework,
 * by paths relative to its top. The ids a scan meets are kept, so later calls find a path at once.
 */
class LocalTree(context: Context, val root: String) {

    private val resolver = context.contentResolver
    val tree: Uri = Uri.parse(root)
    val rootId: String = DocumentsContract.getTreeDocumentId(tree)

    private val ids = ConcurrentHashMap<String, String>()

    /** The path each id met was at, as written there: [ids] keys fold case. */
    private val paths = ConcurrentHashMap<String, String>()

    private fun learn(path: String, id: String) {
        ids[SyncPaths.key(path)] = id
        paths[id] = path
    }

    /** What a scan found, and the folders it could not read: what is missing under those is not known to be gone. [empty]: the top folder listed nothing at all. */
    class Scan(val items: List<LocalItem>, val unread: List<String>, val empty: Boolean = false) {
        val byKey: Map<String, LocalItem> = items.associateBy { SyncPaths.key(it.path) }
    }

    /** A file copied aside before it is sent, with the hash of exactly those bytes. */
    class Snap(val file: File, val md5: String, val size: Long, val modified: Long)

    /** Everything sync cares about under the top folder. One query per folder; IO. */
    fun scan(): Scan {
        ids.clear()
        paths.clear()
        val items = ArrayList<LocalItem>()
        val unread = ArrayList<String>()
        val stack = ArrayDeque<Pair<String, String>>().apply { addLast(rootId to "") }
        val seen = HashSet<String>()
        var empty = false
        while (stack.isNotEmpty()) {
            val (id, path) = stack.removeLast()
            if (!seen.add(id)) continue
            val rows = children(id)
            if (rows == null) {
                unread += path
                continue
            }
            if (id == rootId && rows.isEmpty()) empty = true
            for (row in rows) {
                val p = SyncPaths.join(path, row.name)
                val kind = SyncPaths.kind(p, row.dir)
                if (!SyncPaths.synced(kind)) continue
                learn(p, row.id)
                items += LocalItem(p, row.dir, row.size, row.modified)
                if (row.dir) stack.addLast(row.id to p)
            }
        }
        return Scan(items, unread, empty)
    }

    private class Row(val id: String, val name: String, val dir: Boolean, val size: Long, val modified: Long)

    /** [id]'s children, or null when they could not be listed. */
    private fun children(id: String): List<Row>? = runCatching {
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
            null, null, null,
        )?.use { c ->
            val out = ArrayList<Row>()
            while (c.moveToNext()) {
                val childId = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                out += Row(childId, name, c.getString(2) == Document.MIME_TYPE_DIR, if (c.isNull(3)) 0L else c.getLong(3), if (c.isNull(4)) 0L else c.getLong(4))
            }
            out
        }
    }.getOrNull()

    // --- paths and ids ---

    fun docUri(id: String): String = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString()

    /** The document id at [path], from the last scan or by walking down to it; null when there is none. */
    fun idOf(path: String): String? {
        if (path.isEmpty()) return rootId
        ids[SyncPaths.key(path)]?.let { return it }
        var at = rootId
        var walked = ""
        for (name in path.split('/')) {
            walked = SyncPaths.join(walked, name)
            val row = children(at)?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
            walked = SyncPaths.join(SyncPaths.parent(walked), row.name)
            at = row.id
            learn(walked, at)
        }
        return at
    }

    fun uriOf(path: String): String? = idOf(path)?.let(::docUri)

    /** Where the document at [uri] lies under the top folder; null outside it. */
    fun pathOf(uri: String): String? {
        val u = Uri.parse(uri)
        if (u.authority != tree.authority) return null
        val id = runCatching { DocumentsContract.getDocumentId(u) }.getOrNull() ?: return null
        if (id == rootId) return ""
        // Path-like ids (the device's storage, the app's own) carry the path; others are looked up.
        val prefix = if (rootId.endsWith(":") || rootId.endsWith("/")) rootId else "$rootId/"
        if (id.startsWith(prefix)) return id.substring(prefix.length)
        return paths[id]
    }

    // --- reading ---

    fun stamp(path: String): FileStamp? {
        val uri = uriOf(path) ?: return null
        return runCatching {
            resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else FileStamp(if (c.isNull(0)) -1L else c.getLong(0), if (c.isNull(1)) -1L else c.getLong(1))
            }
        }.getOrNull()
    }

    fun md5(path: String): String? {
        val uri = uriOf(path) ?: return null
        return runCatching {
            resolver.openInputStream(Uri.parse(uri))?.use { input ->
                val md = MessageDigest.getInstance("MD5")
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
                hex(md.digest())
            }
        }.getOrNull()
    }

    fun readText(path: String): String? = uriOf(path)?.let { uri ->
        runCatching { resolver.openInputStream(Uri.parse(uri))?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }

    /**
     * Copies the file at [path] into [to], hashing it on the way. Null when it could not be read, or
     * changed while it was copied (an autosave landing), or a note's copy is not a whole zip.
     */
    fun snapshot(path: String, to: File): Snap? {
        val uri = uriOf(path) ?: return null
        val before = stamp(path) ?: return null
        val md5 = runCatching {
            resolver.openInputStream(Uri.parse(uri))?.use { input ->
                FileOutputStream(to).use { out ->
                    val md = MessageDigest.getInstance("MD5")
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    hex(md.digest())
                }
            }
        }.getOrNull() ?: return null.also { to.delete() }
        val after = stamp(path)
        if (after != before) return null.also { to.delete() }
        val kind = DocumentKind.ofName(SyncPaths.name(path))
        if (kind == DocumentKind.NOTE || kind == DocumentKind.CANVAS) {
            val whole = runCatching { FileInputStream(to).use { com.xnotes.format.ZipTail.read(it.channel) } != null }.getOrDefault(false)
            if (!whole) return null.also { to.delete() }
        }
        return Snap(to, md5, before.size, before.modified)
    }

    // --- writing ---

    /** The folder at [path], made with any missing above it; its id, or null. */
    fun ensureFolder(path: String): String? {
        if (path.isEmpty()) return rootId
        idOf(path)?.let { return it }
        val parent = ensureFolder(SyncPaths.parent(path)) ?: return null
        val made = runCatching {
            DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), Document.MIME_TYPE_DIR, SyncPaths.name(path))
        }.getOrNull() ?: return null
        val id = DocumentsContract.getDocumentId(made)
        learn(path, id)
        return id
    }

    /**
     * A new file at [path] holding [from]. The provider may pick a name of its own when that one is
     * taken, so the path it landed at comes back with its uri; null when it could not be made.
     */
    fun create(path: String, from: File): Pair<String, String>? {
        val parent = ensureFolder(SyncPaths.parent(path)) ?: return null
        val name = SyncPaths.name(path)
        val mime = if (DocumentKind.ofName(name) == DocumentKind.PDF) "application/pdf" else "application/octet-stream"
        val made = runCatching {
            DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), mime, name)
        }.getOrNull() ?: return null
        val ok = runCatching { com.xnotes.core.util.copyOver(from, COPY_BUFFER) { resolver.openOutputStream(made, "wt") } }.getOrDefault(false)
        if (!ok) {
            runCatching { DocumentsContract.deleteDocument(resolver, made) }
            return null
        }
        val landed = displayName(made.toString()) ?: name
        val landedPath = SyncPaths.join(SyncPaths.parent(path), landed)
        learn(landedPath, DocumentsContract.getDocumentId(made))
        return made.toString() to landedPath
    }

    /** Puts [from]'s bytes in place of the file at [path]. */
    fun overwrite(path: String, from: File): Boolean {
        val uri = uriOf(path) ?: return false
        return runCatching { com.xnotes.core.util.copyOver(from, COPY_BUFFER) { resolver.openOutputStream(Uri.parse(uri), "wt") } }.getOrDefault(false)
    }

    /** Moves the item at [from] to [to], renaming and changing folder as needed; its new uri, or null. */
    fun move(from: String, to: String): String? {
        val id = idOf(from) ?: return null
        var uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val fromParent = SyncPaths.parent(from)
        val toParent = SyncPaths.parent(to)
        val newName = SyncPaths.name(to)
        return runCatching {
            if (SyncPaths.name(from) != newName) uri = DocumentsContract.renameDocument(resolver, uri, newName) ?: return null
            if (!fromParent.equals(toParent, ignoreCase = true)) {
                val src = idOf(fromParent) ?: return null
                val dst = ensureFolder(toParent) ?: return null
                uri = DocumentsContract.moveDocument(
                    resolver, uri, DocumentsContract.buildDocumentUriUsingTree(tree, src), DocumentsContract.buildDocumentUriUsingTree(tree, dst),
                ) ?: return null
            }
            forget(from)
            learn(to, DocumentsContract.getDocumentId(uri))
            uri.toString()
        }.getOrNull()
    }

    fun delete(path: String): Boolean {
        val uri = uriOf(path) ?: return true
        val ok = runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(uri)) }.getOrDefault(false)
        if (ok) forget(path)
        return ok
    }

    /** Deletes the folder at [path] when no file at all is left inside it, at any depth; true when it went or was gone. */
    fun removeIfEmpty(path: String): Boolean {
        if (path.isEmpty()) return false
        val id = idOf(path) ?: return true
        if (holdsFiles(id)) return false
        val ok = runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }.getOrDefault(false)
        if (ok) forget(path)
        return ok
    }

    /** Whether a file of any kind lies under the folder [id]; one that cannot be listed is taken to hold some. */
    private fun holdsFiles(id: String): Boolean {
        val stack = ArrayDeque<String>().apply { addLast(id) }
        while (stack.isNotEmpty()) {
            val rows = children(stack.removeLast()) ?: return true
            for (row in rows) if (row.dir) stack.addLast(row.id) else return true
        }
        return false
    }

    /** Whether a folder at the top is named [name], as Syncthing's marker is. */
    fun hasTopFolder(name: String): Boolean = children(rootId)?.any { it.dir && it.name == name } == true

    fun displayName(uri: String): String? = runCatching {
        resolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** Forgets the ids at or under [path], after something else moved or deleted it. */
    fun forget(path: String) {
        for (k in ids.keys.filter { SyncPaths.within(it, path) }) ids.remove(k)?.let { paths.remove(it) }
    }

    companion object {
        private const val COPY_BUFFER = 1024 * 1024

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

        fun md5(file: File): String = FileInputStream(file).use { input ->
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
            hex(md.digest())
        }
    }
}
