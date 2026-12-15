package com.xnotes.platform.sync

import com.xnotes.core.sync.Folder
import com.xnotes.core.sync.LocalItem
import com.xnotes.core.sync.SyncPaths
import com.xnotes.core.util.DocumentKind
import com.xnotes.platform.PdfExports
import java.io.File

/**
 * The explorer's folder as sync's [Folder], over [tree]. What sync changes goes through [host] as
 * the explorer's own changes do: Trash is xnotes Trash, and tabs and tiles follow moves and downloads.
 */
internal class SafFolder(val tree: LocalTree, private val host: () -> SyncHost?) : Folder {

    override fun scan(): Folder.Scan {
        val s = tree.scan()
        return Folder.Scan(s.items, s.unread, s.empty)
    }

    override fun md5(path: String): String? = tree.md5(path)

    override fun stamp(path: String): LocalItem? = tree.stamp(path)?.let { LocalItem(path, false, it.size, it.modified) }

    override fun snapshot(path: String, to: File): Folder.Snap? {
        val uri = tree.uriOf(path) ?: return null
        // An xnotes PDF whose pages are still being drawn goes once the export is in.
        if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF && PdfExports.isWaiting(uri)) return null
        return tree.snapshot(path, to)?.let { Folder.Snap(it.md5, it.size, it.modified) }
    }

    override fun readText(path: String): String? = tree.readText(path)

    override fun create(path: String, from: File): Boolean {
        val (_, landed) = tree.create(path, from) ?: return false
        // The provider picked a name of its own: the path is taken by something the scan did not see.
        if (SyncPaths.key(landed) != SyncPaths.key(path)) {
            tree.delete(landed)
            return false
        }
        changed(path)
        return true
    }

    override fun overwrite(path: String, from: File): Boolean {
        val uri = tree.uriOf(path) ?: return false
        val ok = if (DocumentKind.ofName(SyncPaths.name(path)) == DocumentKind.PDF) PdfExports.locked(uri) { tree.overwrite(path, from) } else tree.overwrite(path, from)
        if (!ok) return false
        host()?.replaced(uri)
        changed(path)
        return true
    }

    override fun move(from: String, to: String): Boolean {
        if (SyncPaths.key(from) != SyncPaths.key(to) && tree.stamp(to) != null) return false
        val old = tree.uriOf(from) ?: return false
        val new = tree.move(from, to) ?: return false
        host()?.moved(old, new, SyncPaths.name(to).takeIf { it != SyncPaths.name(from) })
        changed(to)
        return true
    }

    override fun delete(path: String): Boolean {
        val ok = tree.delete(path)
        if (ok) changed(path)
        return ok
    }

    override fun removeIfEmpty(path: String): Boolean = tree.removeIfEmpty(path)

    override fun trash(path: String): Boolean {
        val uri = tree.uriOf(path) ?: return false
        val ok = host()?.trash(uri) == true
        tree.forget(path)
        return ok
    }

    override fun keepInTrash(file: File, path: String): Boolean =
        host()?.keepInTrash(file, SyncPaths.name(path), SyncPaths.parent(path).split('/').filter { it.isNotEmpty() }) == true

    override fun cover(path: String, modified: Long): ByteArray? {
        val name = SyncPaths.name(path)
        val kind = DocumentKind.ofName(name)
        if (kind != DocumentKind.NOTE && kind != DocumentKind.CANVAS) return null
        val uri = tree.uriOf(path) ?: return null
        return host()?.cover(uri, name, modified)
    }

    private fun changed(path: String) {
        val h = host() ?: return
        h.changed()
        if (SyncPaths.kind(path, false) == SyncPaths.Kind.TEMPLATE) h.templatesChanged()
    }
}
