package com.xnotes.core.sync

/** A question only the user can answer, held on a record until they do; nothing moves for that path meanwhile. */
enum class Question {
    /** Edited here and on another device since the two last agreed, or found different at one path on connecting: Mine, Theirs, Both or Compare. */
    CONFLICT,

    /** Deleted on another device while this one holds edits it never sent: Keep or Delete. */
    DELETED_THERE,

    /** Deleted here while another device sent edits: Keep theirs or Delete. */
    EDITED_THERE,
}

/**
 * What this device and Drive last agreed on about one path: the merge base, as Git's index holds
 * it. Records are keyed by [path]; [id] is Drive's file at that path when they agreed.
 */
data class SyncRecord(
    val path: String,
    val id: String,
    val remotePath: String = path,
    val folder: Boolean = false,
    /** Drive's revision of the file when the two last agreed; "" when they never have. */
    val revision: String = "",
    /** The content's MD5, as both sides last held it. */
    val md5: String = "",
    /** The local file's size and modified time once they agreed: a stamp that moves sends sync to look. */
    val size: Long = -1L,
    val modified: Long = -1L,
    /** Revisions of this file that uploads replaced, still to be deleted from Drive. */
    val drops: List<String> = emptyList(),
    /** Delete from Drive only: kept here, and not on Drive any more. */
    val localOnly: Boolean = false,
    /** Deleted here; the Drive copy is still to go. */
    val deleted: Boolean = false,
    val question: Question? = null,
    /** For a question: the revision on Drive it is about, and the device that made it. */
    val theirRevision: String = "",
    val theirDevice: String = "",
    /** A helper file's text as both sides last agreed on it, for the entry merge. */
    val base: String? = null,
)

/** An item as the local folder holds it now. */
data class LocalItem(val path: String, val folder: Boolean, val size: Long = 0L, val modified: Long = 0L)

/** An item as Drive holds it now, with its path worked out from its parents. */
data class RemoteItem(
    val id: String,
    val path: String,
    val folder: Boolean,
    val md5: String = "",
    val revision: String = "",
    val size: Long = 0L,
    val modified: Long = 0L,
    val created: Long = 0L,
    /** Paused on some device: frozen everywhere until it is resumed. */
    val paused: Boolean = false,
    /** The device that last sent its content, as it names itself. */
    val device: String = "",
)

/** One thing a pass does to bring a path level on both sides; [path] is where it ends up. */
sealed interface Step {
    val path: String

    /** Both sides hold the same content: the record takes Drive's file and [local]'s stamp. */
    data class Link(override val path: String, val remote: RemoteItem, val local: LocalItem?) : Step

    /** The local stamp moved with the content unchanged: the record takes the new stamp. */
    data class Settle(override val path: String, val record: SyncRecord, val size: Long, val modified: Long) : Step

    /** Nothing of [path] is left on either side, or it stopped syncing: its record goes. */
    data class Forget(override val path: String) : Step

    /** Push: the local file goes up, as a new revision of [over], or as a new file when that is null. */
    data class Upload(override val path: String, val over: RemoteItem?) : Step

    /** Pull: Drive's file comes down into [path], over the local file or as a new one. */
    data class Download(override val path: String, val remote: RemoteItem) : Step

    /** A helper changed on both sides: merged entry by entry over [base], the text both last agreed on. */
    data class Merge(override val path: String, val remote: RemoteItem, val base: String?, val mineNewer: Boolean) : Step

    /** Push of a delete: Drive's file goes for good. */
    data class DeleteThere(override val path: String, val remote: RemoteItem) : Step

    /** Pull of a delete: the local note, or a [folder] of them whole, goes to Trash. */
    data class TrashHere(override val path: String, val folder: Boolean = false) : Step

    /** Pull of a helper's delete: the local file is deleted, never put in Trash. */
    data class DeleteHere(override val path: String) : Step

    /** A rename made here, matched by content: Drive's file at [from] moves to [path]. */
    data class MoveThere(override val path: String, val from: String, val remote: RemoteItem) : Step

    /** A rename made on Drive, matched by content: the local file at [from] moves to [path]. */
    data class MoveHere(override val path: String, val from: String, val remote: RemoteItem) : Step

    /** Added on both sides with different content: the local file at [from], the later arrival, takes the numbered name [path]. */
    data class Rename(override val path: String, val from: String) : Step

    /** A second Drive file at [from]: it takes the numbered name [path] there, and with [follow] this device's copy of it does too. */
    data class RenameThere(override val path: String, val from: String, val remote: RemoteItem, val follow: Boolean) : Step

    /** A question for the user, held on the record until they answer. */
    data class Ask(override val path: String, val question: Question, val record: SyncRecord?, val remote: RemoteItem?) : Step

    /** A Drive folder this pass leaves empty: deleted, once it is seen to be empty. */
    data class RemoveFolderThere(override val path: String, val remote: RemoteItem) : Step

    /** A local folder this pass leaves empty: deleted, once it is seen to be empty. */
    data class RemoveFolderHere(override val path: String) : Step

    /** Revisions of the file at [path] that uploads replaced: deleted from Drive. */
    data class DropRevision(override val path: String, val record: SyncRecord) : Step
}

/** A change a pass saw but held back, as the note is open or its folder could not be read: [up] for one made here. */
data class Wait(val path: String, val up: Boolean)

/** What one pass will do, and what it found: Git's status and merge for every path at once. */
class Plan(
    val steps: List<Step>,
    /** Changes held back this pass. */
    val waits: List<Wait> = emptyList(),
    /** Notes only on Drive, not downloaded here: the explorer shows them dimmed. */
    val cloudOnly: List<RemoteItem> = emptyList(),
    /** Local notes the ignore file keeps off Drive. */
    val ignored: List<String> = emptyList(),
)
