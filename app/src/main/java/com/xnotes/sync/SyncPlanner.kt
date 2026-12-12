package com.xnotes.sync

/**
 * The pure decision core of Google Drive sync: given what the last successful sync left behind
 * (the ledger), what the notes folder holds now, and what Drive holds now, decide the smallest
 * set of file operations that makes the two sides agree without ever overwriting an edit.
 *
 * Nothing here knows about Android, SAF, or the Drive API. Paths are relative to the notes
 * root and use `/`. A hash is an opaque content identity both sides can produce for the same
 * bytes (in practice MD5, because that is what Drive reports as `md5Checksum`); it is a change
 * detector, not a security boundary.
 *
 * The rules, in the order they matter:
 *
 *  - An edit is never thrown away. When both sides changed the same file, the plan says
 *    [SyncAction.Conflict] and the executor keeps both copies; when one side deleted a file
 *    the other side edited, the edit wins and the file comes back.
 *  - A deletion only travels when the other side is exactly as the ledger left it.
 *  - A clean rename travels as a rename, so trashing a note built from a large PDF does not
 *    re-upload the PDF. Anything less clean falls through to the per-path rules, which may
 *    duplicate a file but cannot lose one.
 *  - A plan that would delete most of the library is refused outright: a notes folder whose
 *    permission was lost and a Drive folder somebody emptied both look like "everything was
 *    deleted", and neither should be believed without the user saying so.
 */

/** One file as the last successful sync left it: where it was, which Drive file it is, and its bytes. */
data class BaseEntry(val path: String, val driveId: String, val hash: String, val size: Long)

/** One file in the notes folder now. */
data class LocalEntry(val path: String, val hash: String, val size: Long)

/** One file on Drive now. Trashed Drive files are absent, not entries: trashing is how a deletion arrives. */
data class RemoteEntry(val path: String, val driveId: String, val hash: String, val size: Long)

enum class ConflictReason { BOTH_EDITED, BOTH_NEW }

sealed interface SyncAction {
    val path: String

    /** A local file Drive has never seen. */
    data class UploadNew(val local: LocalEntry) : SyncAction {
        override val path get() = local.path
    }

    /** The local edit of a file whose Drive copy is still as the ledger left it. */
    data class UploadUpdate(val local: LocalEntry, val driveId: String) : SyncAction {
        override val path get() = local.path
    }

    /** A Drive file the notes folder has never seen. */
    data class DownloadNew(val remote: RemoteEntry) : SyncAction {
        override val path get() = remote.path
    }

    /** The Drive edit of a file whose local copy is still as the ledger left it (or was deleted here). */
    data class DownloadUpdate(val remote: RemoteEntry) : SyncAction {
        override val path get() = remote.path
    }

    /** Deleted on Drive, untouched here: delete the local file. */
    data class DeleteLocal(override val path: String, val driveId: String) : SyncAction

    /** Deleted here, untouched on Drive: trash the Drive file (never hard-delete it). */
    data class TrashRemote(override val path: String, val driveId: String) : SyncAction

    /**
     * Both sides have bytes the other has not seen. The executor downloads [remote] beside the
     * local file under [conflictPath], then uploads [local] over the Drive file and the copy as
     * a new file, so both versions survive on both devices and the next sync is quiet.
     */
    data class Conflict(val local: LocalEntry, val remote: RemoteEntry, val reason: ConflictReason) : SyncAction {
        override val path get() = local.path
    }

    /** A clean local rename: the Drive file keeps its identity and its bytes, only its place changes. */
    data class MoveRemote(val fromPath: String, val toPath: String, val driveId: String, val hash: String, val size: Long) : SyncAction {
        override val path get() = toPath
    }

    /** A clean Drive rename, recognised by the Drive file id surviving it. */
    data class MoveLocal(val fromPath: String, val toPath: String, val driveId: String, val hash: String, val size: Long) : SyncAction {
        override val path get() = toPath
    }

    /** Both sides already hold the same bytes; only the ledger needs to learn it. */
    data class Adopt(override val path: String, val driveId: String, val hash: String, val size: Long) : SyncAction

    /** Gone from both sides; only the ledger still remembers it. */
    data class Forget(override val path: String) : SyncAction
}

/**
 * What one sync should do. [deferred] paths were left alone because a note is open on them;
 * they are decided again next sync. [aborted] is the reason nothing at all should run.
 */
data class SyncPlan(
    val actions: List<SyncAction> = emptyList(),
    val deferred: List<String> = emptyList(),
    val aborted: String? = null,
) {
    val isQuiet: Boolean get() = aborted == null && actions.isEmpty() && deferred.isEmpty()
}

object SyncPlanner {

    /** Below this many ledger files, an empty side is a small library, not evidence of a lost folder. */
    const val MASS_DELETION_MIN_FILES = 10

    fun plan(
        base: Collection<BaseEntry>,
        local: Collection<LocalEntry>,
        remote: Collection<RemoteEntry>,
        /** Paths a note is open on: downloads, deletions and conflicts touching them wait. */
        protectedPaths: Set<String> = emptySet(),
        /** The user has been shown a mass deletion and said to go ahead. */
        allowMassDeletion: Boolean = false,
    ): SyncPlan {
        val baseBy = base.associateBy { it.path }
        val localBy = local.associateBy { it.path }
        val remoteBy = remote.associateBy { it.path }

        if (!allowMassDeletion && baseBy.size >= MASS_DELETION_MIN_FILES) {
            if (localBy.isEmpty()) return SyncPlan(aborted = "local folder is empty but the ledger holds ${baseBy.size} files")
            if (remoteBy.isEmpty()) return SyncPlan(aborted = "Drive folder is empty but the ledger holds ${baseBy.size} files")
        }

        val actions = ArrayList<SyncAction>()
        val deferred = ArrayList<String>()
        val settled = HashSet<String>() // paths a move already decided, on both ends

        planCleanMoves(baseBy, localBy, remoteBy, protectedPaths, actions, deferred, settled)

        val paths = (baseBy.keys + localBy.keys + remoteBy.keys).filterNot { it in settled }.sorted()
        var deferredDeletions = 0
        for (path in paths) {
            val action = decide(path, baseBy[path], localBy[path], remoteBy[path]) ?: continue
            if (path in protectedPaths && touchesLocalFile(action)) {
                deferred.add(path)
                // A deletion held back only because its note is open is still a deletion this
                // plan has decided: counting planned deletions after deferral would let open
                // tabs talk the guard below out of firing, a few files per sync, until the
                // library is gone. The guard counts decisions, not just today's execution.
                if (action is SyncAction.DeleteLocal) deferredDeletions++
            } else actions.add(action)
        }

        if (!allowMassDeletion) {
            val deletions = actions.count { it is SyncAction.DeleteLocal || it is SyncAction.TrashRemote } + deferredDeletions
            if (deletions >= MASS_DELETION_MIN_FILES && deletions * 2 > baseBy.size) {
                return SyncPlan(aborted = "plan would delete $deletions of ${baseBy.size} synced files")
            }
        }
        return SyncPlan(actions, deferred)
    }

    /** Whether running [action] would rewrite, remove or argue with the local file itself. */
    private fun touchesLocalFile(action: SyncAction): Boolean = when (action) {
        is SyncAction.DownloadUpdate, is SyncAction.DeleteLocal, is SyncAction.Conflict -> true
        else -> false
    }

    private fun decide(path: String, base: BaseEntry?, local: LocalEntry?, remote: RemoteEntry?): SyncAction? {
        if (base == null) {
            return when {
                local != null && remote != null ->
                    if (same(local, remote)) SyncAction.Adopt(path, remote.driveId, local.hash, local.size)
                    else SyncAction.Conflict(local, remote, ConflictReason.BOTH_NEW)
                local != null -> SyncAction.UploadNew(local)
                remote != null -> SyncAction.DownloadNew(remote)
                else -> null
            }
        }
        if (local == null && remote == null) return SyncAction.Forget(path)
        if (local == null) {
            // Deleted here. The deletion travels only over an untouched Drive copy; an edit there wins.
            return if (remote!!.unchangedFrom(base)) SyncAction.TrashRemote(path, base.driveId)
            else SyncAction.DownloadUpdate(remote)
        }
        if (remote == null) {
            // Deleted (or trashed) on Drive, the mirror image: an edit here brings the file back,
            // as a new Drive file, because the old id is in Drive's trash.
            return if (local.unchangedFrom(base)) SyncAction.DeleteLocal(path, base.driveId)
            else SyncAction.UploadNew(local)
        }
        val localChanged = !local.unchangedFrom(base)
        val remoteChanged = !remote.unchangedFrom(base)
        return when {
            !localChanged && !remoteChanged -> null
            same(local, remote) -> SyncAction.Adopt(path, remote.driveId, local.hash, local.size)
            localChanged && remoteChanged -> SyncAction.Conflict(local, remote, ConflictReason.BOTH_EDITED)
            localChanged -> SyncAction.UploadUpdate(local, remote.driveId)
            else -> SyncAction.DownloadUpdate(remote)
        }
    }

    /**
     * Renames neither side edited through. A Drive rename is certain (the file id survives it);
     * a local one is inferred from bytes, so it is taken only when exactly one vanished file and
     * exactly one new file share a hash and size. Two identical blank notes are not evidence.
     */
    private fun planCleanMoves(
        baseBy: Map<String, BaseEntry>,
        localBy: Map<String, LocalEntry>,
        remoteBy: Map<String, RemoteEntry>,
        protectedPaths: Set<String>,
        actions: MutableList<SyncAction>,
        deferred: MutableList<String>,
        settled: MutableSet<String>,
    ) {
        // Drive renames first: identity, not inference.
        val remoteById = remoteBy.values.associateBy { it.driveId }
        for (base in baseBy.values.sortedBy { it.path }) {
            val remote = remoteById[base.driveId] ?: continue
            if (remote.path == base.path || remote.path in baseBy || remote.path in localBy) continue
            // Another Drive file now stands at the old path (a chained rename, a -> b while
            // b -> c): the path is occupied, not vacated, so this is no clean move. Leaving
            // it to the main loop keeps the file standing there from being planned away
            // while its replacement is settled as somebody else's move.
            val occupant = remoteBy[base.path]
            if (occupant != null && occupant.driveId != base.driveId) continue
            val local = localBy[base.path] ?: continue
            if (!local.unchangedFrom(base) || remote.hash != base.hash || remote.size != base.size) continue
            // A note open on the old path is not moved out from under its editor.
            if (base.path in protectedPaths) deferred.add(base.path)
            else actions.add(SyncAction.MoveLocal(base.path, remote.path, base.driveId, base.hash, base.size))
            settled.add(base.path); settled.add(remote.path)
        }
        // Local renames: a ledger file gone from here, untouched on Drive, whose bytes turned up
        // at one new path and nowhere else.
        val vanished = baseBy.values.filter { b ->
            b.path !in settled && b.path !in localBy && remoteBy[b.path]?.unchangedFrom(b) == true
        }
        val appeared = localBy.values.filter { it.path !in settled && it.path !in baseBy && it.path !in remoteBy }
        val vanishedByBytes = vanished.groupBy { it.hash to it.size }
        val appearedByBytes = appeared.groupBy { it.hash to it.size }
        for ((bytes, gone) in vanishedByBytes.entries.sortedBy { it.value.first().path }) {
            val came = appearedByBytes[bytes].orEmpty()
            if (gone.size != 1 || came.size != 1) continue
            val base = gone.single(); val local = came.single()
            actions.add(SyncAction.MoveRemote(base.path, local.path, base.driveId, base.hash, base.size))
            settled.add(base.path); settled.add(local.path)
        }
    }

    private fun same(local: LocalEntry, remote: RemoteEntry): Boolean =
        local.hash == remote.hash && local.size == remote.size

    private fun LocalEntry.unchangedFrom(base: BaseEntry): Boolean = hash == base.hash && size == base.size

    /** Same bytes in the same Drive file. A replaced file (new id, same name) counts as changed. */
    private fun RemoteEntry.unchangedFrom(base: BaseEntry): Boolean =
        driveId == base.driveId && hash == base.hash && size == base.size
}

/**
 * Where the Drive copy of a conflicted file lands: beside the local file, named for when and
 * from which device, keeping the extension so the explorer still lists it as a note.
 * [taken] is every path already in use on either side.
 */
fun conflictPath(path: String, dateLabel: String, deviceLabel: String, taken: Set<String>): String {
    val slash = path.lastIndexOf('/')
    val dir = if (slash < 0) "" else path.substring(0, slash + 1)
    val name = path.substring(slash + 1)
    val dot = name.lastIndexOf('.')
    val stem = if (dot > 0) name.substring(0, dot) else name
    // A name that is only an extension (".xnote") has its dot at 0: the whole name is the
    // extension, and a copy named ".xnote (conflict ...)" would end in no extension at all —
    // not a syncable path, and a ledger entry the loader would refuse on the next sync.
    val ext = if (dot > 0) name.substring(dot) else if (dot == 0) name else ""
    val label = listOf(dateLabel, deviceLabel)
        .map { it.replace('/', '-').replace('\\', '-').trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    val first = "$dir$stem (conflict${if (label.isEmpty()) "" else " $label"})$ext"
    if (first !in taken) return first
    var n = 2
    while (true) {
        val next = "$dir$stem (conflict${if (label.isEmpty()) "" else " $label"} $n)$ext"
        if (next !in taken) return next
        n++
    }
}

/**
 * Whether a file under the notes root belongs to sync at all: the documents the explorer lists,
 * and everything inside a `.xnote` sidecar (colours, pins, trash, templates), which the app
 * already keeps beside the notes precisely so it travels with them. Other hidden folders and
 * stray files are somebody else's business and are left alone on both sides.
 */
fun isSyncablePath(path: String): Boolean {
    if (path.isEmpty() || path.startsWith("/") || path.endsWith("/")) return false
    val segments = path.split('/')
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return false
    val sidecar = segments.dropLast(1).indexOfFirst { it == ".xnote" }
    if (sidecar >= 0 && segments.take(sidecar).none { it.startsWith(".") }) return true
    // The explorer hides dot-folders, not dot-named documents, and sync agrees with it.
    if (segments.dropLast(1).any { it.startsWith(".") }) return false
    val name = segments.last().lowercase()
    return name.endsWith(".xnote") || name.endsWith(".xcanvas") || name.endsWith(".pdf")
}
