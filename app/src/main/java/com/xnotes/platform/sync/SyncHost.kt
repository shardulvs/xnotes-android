package com.xnotes.platform.sync

import java.io.File

/** What sync asks of the app around it: the explorer's folder, the tabs, Trash and covers. */
interface SyncHost {
    /** The folder the explorer browses, as a tree uri, or null with none. */
    val root: String?

    /** Whether the document at [uri] holds edits not yet in its file: set aside unsaved, say. */
    fun busy(uri: String): Boolean

    /** Moves the document or folder at [uri] to Trash as the explorer does, letting go of any tab of it; true when it went. IO. */
    fun trash(uri: String): Boolean

    /** Puts [file], a version of [name] that was not kept, in Trash as though it had been in [folder] (folder names from the top). IO. */
    fun keepInTrash(file: File, name: String, folder: List<String>): Boolean

    /** The file at [uri] was replaced from Drive: a tab's set-aside copy and the cached tile let go of it. */
    fun replaced(uri: String)

    /** Sync moved or renamed a file or folder from [old] to [new], named [name] when the name changed: what is keyed by it follows. */
    fun moved(old: String, new: String, name: String?)

    /** Something the explorer lists changed, colour names and pins included. */
    fun changed()

    /** A template in the library came from Drive. */
    fun templatesChanged()

    /** A small cover of the document at [uri], as PNG, or null. IO. */
    fun cover(uri: String, name: String, modified: Long): ByteArray?
}

/** The files a save is writing right now, by document key: sync copies none of them until the write is out. */
object SavingFiles {
    private val writing = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun begin(uri: String) {
        writing.merge(com.xnotes.platform.PdfExports.keyOf(uri), 1, Int::plus)
    }

    fun end(uri: String) {
        val key = com.xnotes.platform.PdfExports.keyOf(uri)
        writing.computeIfPresent(key) { _, n -> if (n <= 1) null else n - 1 }
        SyncEngine.saved(uri)
    }

    fun isSaving(uri: String): Boolean = writing.containsKey(com.xnotes.platform.PdfExports.keyOf(uri))
}
