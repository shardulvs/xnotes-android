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
 * What this device last agreed with Drive about one path. [path] is where the item is here and
 * [remotePath] where it was on Drive when the two last agreed, so a move on either side shows as one.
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

/** One thing a pass does to bring a path level on both sides. */
sealed interface Step {
    val path: String

    /** A folder made on Drive, here too. */
    data class MakeFolderHere(override val path: String, val remote: RemoteItem) : Step

    /** A folder made here, on Drive too. */
    data class MakeFolderThere(override val path: String) : Step

    /** Send the local file: over [record]'s, else over [over] when that is set, else as a new one. */
    data class Upload(override val path: String, val record: SyncRecord?, val over: RemoteItem? = null) : Step

    /** Fetch Drive's copy into [path]: a new local file when [record] is null. */
    data class Download(override val path: String, val remote: RemoteItem, val record: SyncRecord?) : Step

    /** Both sides already hold the same thing: it is only recorded. */
    data class Link(override val path: String, val remote: RemoteItem) : Step

    /** The local stamp moved with the content unchanged: the record takes the new stamp. */
    data class Settle(override val path: String, val record: SyncRecord, val size: Long, val modified: Long) : Step

    /** Gone from Drive: the local copy goes to Trash. */
    data class TrashHere(override val path: String, val record: SyncRecord) : Step

    /** A helper file gone from Drive: deleted here, never put in Trash. */
    data class DeleteHere(override val path: String, val record: SyncRecord) : Step

    /** Gone here: Drive's copy goes to its trash. */
    data class TrashThere(override val path: String, val record: SyncRecord) : Step

    /** Moved or renamed on Drive: the local copy follows to [to]. */
    data class MoveHere(override val path: String, val to: String, val record: SyncRecord) : Step

    /** Moved or renamed here: Drive's copy follows from [SyncRecord.remotePath] to [path]. */
    data class MoveThere(override val path: String, val record: SyncRecord) : Step

    /** Two new notes met at one path: the local one, the later arrival, takes the numbered name [to]. */
    data class Rename(override val path: String, val to: String) : Step

    /** A Drive file that lost its path to an earlier one there takes the numbered name [to] on Drive. */
    data class RenameThere(override val path: String, val remote: RemoteItem, val to: String) : Step

    /** A question for the user, recorded on [path]'s record. */
    data class Ask(override val path: String, val question: Question, val record: SyncRecord?, val remote: RemoteItem?) : Step

    /** A helper file changed on both sides: merged entry by entry. */
    data class Merge(override val path: String, val record: SyncRecord?, val remote: RemoteItem) : Step

    /** Nothing is left of [path] on either side: its record goes. */
    data class Forget(override val path: String) : Step
}

/** Sync stopped short of deleting more than it safely may in one pass, for the user to confirm. */
enum class Block {
    /** Many notes are missing here: Drive's copies would go to its trash. */
    GONE_HERE,

    /** Many notes are gone from Drive: the local copies would go to Trash. */
    GONE_THERE,
}

/** A pass's steps, in the order they run; [block] set when it would delete too much at once and runs nothing that deletes. */
class Plan(val steps: List<Step>, val block: Block? = null, val blocked: Int = 0) {
    /** Whether this plan holds moves only, to be made before the rest is planned again. */
    val movesOnly: Boolean get() = steps.isNotEmpty() && steps.all { it is Step.MoveHere || it is Step.MoveThere || it is Step.RenameThere }
}
