package com.xnotes.sync

import java.io.File
import java.io.IOException

/**
 * One sync, run: the notes folder scanned, Drive listed, [SyncPlanner] asked, and its plan
 * carried out a file at a time with the ledger advanced only behind work that actually landed.
 * The planner decides and this obeys — there is no second opinion in here about whose edit
 * wins, because two places deciding that is how one of them comes to be wrong — but obeying a
 * plan made minutes ago about a library somebody is still writing in takes its own care:
 *
 *  - **Nothing is sent that was not scanned.** An upload is a snapshot copied aside first and
 *    hashed against the scan, so the instant a note's ZIP tail is being swapped, or an edit
 *    saved while Drive was being listed, is never what travels. A snapshot that does not match
 *    leaves the file for the next sync, which will scan the newer bytes and decide about them.
 *  - **Nothing is laid over what moved.** Drive has no conditional update, so a file about to
 *    be overwritten, trashed or moved there is asked after again first, and a local file about
 *    to be overwritten, deleted or moved is hashed again. Either having changed since the scan
 *    puts the file aside for the next sync rather than winning an argument nobody planned.
 *    The window between asking and writing cannot be closed with this API; it can be made
 *    seconds instead of the length of a sync, and the editor's own changed-underneath fork is
 *    still standing behind an open note if even that is lost.
 *  - **A download is verified before it stands anywhere.** Bytes land in a temporary file and
 *    are hashed against Drive's `md5Checksum`; only then are they put in place. A recording
 *    inside a note needs no handling of its own anywhere in this file — it is inside the one
 *    file, which is the whole reason file-at-a-time sync fits this app — but it is why the
 *    transfer underneath resumes rather than restarts.
 *  - **One file failing is one file.** It is named in the report with the reason, the ledger
 *    does not advance for it, and the rest of the library goes on. What stops a sync whole is
 *    only what makes the plan itself untrustworthy: a folder that could not be read, a Drive
 *    listing that cannot be believed, a ledger that will not write, a grant that is gone, or
 *    the planner's mass-deletion guard, which is the user's to overrule and nobody else's.
 *
 * Open notes are the caller's to name, by the identity the editor knows them under, and every
 * tab counts — the one on screen, the ones set aside with their documents still in memory, and
 * a recording still going on in any of them, which is a tab like any other here. The planner
 * holds downloads, deletions, moves and conflicts off those paths; the note's own saved edit
 * uploads as usual, snapshot-checked, and a recording not yet placed in the file is simply not
 * in the bytes that travel. It will be in the next sync's.
 */

/** Where a sync has got to, for a settings screen somebody is watching. */
enum class SyncPhase { READING_FOLDER, ASKING_DRIVE, PLANNING, WORKING }

data class SyncProgress(
    val phase: SyncPhase,
    /** Files read, while scanning; actions settled, while working. */
    val done: Int = 0,
    val total: Int = 0,
    val path: String? = null,
)

data class SyncOptions(
    /** The Drive folder this library syncs into, found or made when the account was connected. */
    val driveRootId: String,
    val fullRescan: Boolean = false,
    /** The user has been shown the mass-deletion guard's refusal and said to go ahead anyway. */
    val allowMassDeletion: Boolean = false,
    /** Open documents, by [LocalFiles.documentKey]: every tab, a recording's included. */
    val protectedKeys: Set<String> = emptySet(),
    /** For naming a conflict copy: the day, and this device as its owner would know it. */
    val dateLabel: String,
    val deviceLabel: String,
    val onProgress: (SyncProgress) -> Unit = {},
)

/** One file that did not sync, and the words for why, shown beside its name rather than logged. */
data class SyncFailure(val path: String, val reason: String)

/**
 * What a sync did, in the counts a settings screen shows and the names behind the ones that
 * matter. [skipped] changed under the sync and will be decided again next time; [deferred] are
 * open; neither is a failure, and calling them one would teach the user to ignore the list
 * that is.
 */
data class SyncReport(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val moved: Int = 0,
    val deletedLocal: Int = 0,
    val trashedRemote: Int = 0,
    val adopted: Int = 0,
    /** The copies conflicts left beside the originals, by path. Both versions, always. */
    val conflicts: List<String> = emptyList(),
    val deferred: List<String> = emptyList(),
    val skipped: List<String> = emptyList(),
    val failures: List<SyncFailure> = emptyList(),
    val warnings: List<String> = emptyList(),
    val finishedAt: Long = 0L,
) {
    val changed: Int get() = uploaded + downloaded + moved + deletedLocal + trashedRemote + conflicts.size
}

/** What asking for a sync got. A refusal and a failure are different answers, and shown differently. */
sealed interface SyncOutcome {
    data class Done(val report: SyncReport) : SyncOutcome

    /**
     * The planner's mass-deletion guard: nothing ran at all. [reason] carries the numbers it
     * tripped on, and running again with [SyncOptions.allowMassDeletion] is the user's explicit
     * word that the library really did shrink like that.
     */
    data class Refused(val reason: String) : SyncOutcome

    /** The ledger is there and cannot be believed, so nothing was planned against it or written over it. */
    data class LedgerCorrupt(val reason: String) : SyncOutcome

    /** The grant is gone. [report] is what landed first, where the sync got that far. */
    data class NeedsReauthorization(val report: SyncReport?) : SyncOutcome

    /** The plan could not be made or trusted whole. [report] is what landed first, if anything did. */
    data class Failed(val reason: String, val report: SyncReport? = null) : SyncOutcome
}

/** A Drive listing that cannot be one library. Stops the sync whole, as a local scan failure does. */
class RemoteScanException(message: String) : Exception(message)

/**
 * Drive's half of the library, as paths: the files, one folder id per folder path for putting
 * uploads in, and where each file was actually found, which is not always that folder — Drive
 * allows two folders of one name, and a file is moved out of the one it is in.
 */
data class RemoteTree(
    val files: List<RemoteEntry>,
    val folders: Map<String, String>,
    val parents: Map<String, String>,
    val warnings: List<String> = emptyList(),
)

/**
 * The tree under [rootId] out of everything this app can see in Drive. Pure, so the awkward
 * shapes Drive permits and a folder does not can be held by tests:
 *
 *  - Two folders of one name — two devices making `Lectures` in the same first sync — are one
 *    path with their contents read together, and the older is where new files go, chosen the
 *    same way on every device. Refusing the library over it would punish exactly the first
 *    sync this feature is for.
 *  - Two files of one path are settled only where there is evidence: the id the ledger already
 *    knows, or bytes that are identical anyway. Two different notes claiming one path, neither
 *    known, stop the sync with both named in the reason, because picking one would plan the
 *    other away and the user can settle it in Drive in a minute.
 *  - A name that cannot be one segment of a path (Drive allows a slash in a name; a folder does
 *    not), and a synced file with no hash, stop the sync too. Skipping either in silence would
 *    tell the planner a file was deleted, which is the one lie this design does not tell.
 *  - What sync does not touch locally it does not touch here: stray files and other hidden
 *    folders are left standing, and an empty folder is a place uploads may go, not a thing
 *    that travels. Empty folders not syncing is a stated limit of this version, not an accident
 *    of this walk.
 *
 * [knownIds] is the ledger's path to Drive id. A file reached by two parents, or a folder that
 * leads back into its own ancestry, is walked once per path and never in a circle.
 */
fun buildRemoteTree(all: List<DriveFile>, rootId: String, knownIds: Map<String, String> = emptyMap()): RemoteTree {
    val children = HashMap<String, MutableList<DriveFile>>()
    for (file in all) {
        if (file.trashed) continue
        for (parent in file.parents) children.getOrPut(parent) { ArrayList() }.add(file)
    }
    val warnings = ArrayList<String>()
    val folderIds = LinkedHashMap<String, MutableList<DriveFile>>()
    val candidates = LinkedHashMap<String, MutableList<Pair<DriveFile, String>>>()

    fun walk(folderId: String, path: String, ancestry: Set<String>) {
        for (child in children[folderId].orEmpty().sortedWith(compareBy({ it.name }, { it.id }))) {
            if (!isUsableSegment(child.name)) {
                throw RemoteScanException(
                    "a name in ${path.ifEmpty { "the Drive folder" }} cannot be part of a sync path: ${child.name}. " +
                        "Rename it in Drive and sync again",
                )
            }
            val at = childPath(path, child.name)
            when (classifyChild(at, child.isFolder)) {
                ChildKind.IGNORE -> Unit
                ChildKind.DESCEND -> {
                    if (child.id in ancestry) {
                        warnings.add("$at leads back into a folder above it in Drive and was not followed")
                        continue
                    }
                    folderIds.getOrPut(at) { ArrayList() }.add(child)
                    walk(child.id, at, ancestry + child.id)
                }
                ChildKind.INCLUDE -> {
                    if (child.md5 == null || child.size == null) {
                        throw RemoteScanException("Drive gives no hash for $at, so sync cannot tell what it holds")
                    }
                    candidates.getOrPut(at) { ArrayList() }.add(child to folderId)
                }
            }
        }
    }
    walk(rootId, "", setOf(rootId))

    val files = ArrayList<RemoteEntry>()
    val parents = LinkedHashMap<String, String>()
    for ((path, held) in candidates) {
        // One file under two parents of one path is one file, however many times the walk met it.
        val distinct = held.distinctBy { it.first.id }
        val kept = when {
            distinct.size == 1 -> distinct.single()
            else -> {
                val known = distinct.firstOrNull { it.first.id == knownIds[path] }
                val sameBytes = distinct.all { it.first.md5 == distinct.first().first.md5 && it.first.size == distinct.first().first.size }
                when {
                    known != null -> known.also {
                        warnings.add("Drive holds ${distinct.size} files at $path; the one this device synced before is the one being synced")
                    }
                    sameBytes -> distinct.minWith(compareBy({ it.first.createdTime ?: "" }, { it.first.id })).also {
                        warnings.add("Drive holds ${distinct.size} identical files at $path; one of them is being synced")
                    }
                    else -> throw RemoteScanException(
                        "Drive holds ${distinct.size} different files at $path and this device knows none of them. " +
                            "Rename or trash the extra ones in Drive and sync again",
                    )
                }
            }
        }
        files.add(RemoteEntry(path, kept.first.id, kept.first.md5!!, kept.first.size!!))
        parents[path] = kept.second
    }
    pathConflict(files.map { it.path })?.let {
        throw RemoteScanException("in Drive, $it. Rename one of them there and sync again")
    }
    // One Drive file standing at two paths (a file or folder with two parents under the
    // root) is not two files: planning it as two would let a deletion at one path trash
    // the bytes the other path still names. Stopping is the honest answer, as with two
    // different files at one path that this device knows neither of.
    files.groupBy { it.driveId }.entries.firstOrNull { it.value.size > 1 }?.let { (id, held) ->
        throw RemoteScanException(
            "one file in Drive (${held.joinToString(" and ") { it.path }}) stands at more than one place in the XNotes folder. " +
                "Remove it from one of them in Drive and sync again",
        )
    }
    val filePaths = files.mapTo(HashSet()) { it.path }
    val folders = LinkedHashMap<String, String>()
    folders[""] = rootId
    for ((path, held) in folderIds) {
        if (path in filePaths) {
            warnings.add("$path is both a file and a folder in Drive; the folder is being left alone")
            continue
        }
        folders[path] = held.minWith(compareBy({ it.createdTime ?: "" }, { it.id })).id
    }
    return RemoteTree(files.sortedBy { it.path }, folders, parents, warnings)
}

/**
 * One library's sync. [tempDir] holds snapshots and downloads on their way through — the cache,
 * in the app, since a half-transferred note is worth nothing across a restart and the system
 * may have the space back whenever it likes. IO throughout; call it off the main thread, and
 * expect a first sync of a large library to take as long as the library takes to travel.
 */
class SyncEngine(
    private val local: LocalFiles,
    private val remote: DriveRemote,
    private val ledger: SyncLedger,
    private val tempDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** A file that changed under the sync. Not a failure: the next sync decides about its new bytes. */
    private class Skipped : Exception()

    fun sync(options: SyncOptions): SyncOutcome {
        val entries = when (val load = ledger.load()) {
            LedgerLoad.Missing -> emptyList()
            is LedgerLoad.Loaded -> load.entries
            is LedgerLoad.Corrupt -> return SyncOutcome.LedgerCorrupt(load.reason)
        }
        val scan = try {
            options.onProgress(SyncProgress(SyncPhase.READING_FOLDER))
            local.scan(entries.hashCache(), options.fullRescan) { files ->
                options.onProgress(SyncProgress(SyncPhase.READING_FOLDER, done = files))
            }
        } catch (e: Exception) {
            // A folder that could not be read whole is not a folder that emptied, and the scan
            // already refused to hand over part of a library. Nothing has been asked of Drive.
            return SyncOutcome.Failed(e.message ?: "the notes folder could not be read whole")
        }
        val tree = try {
            options.onProgress(SyncProgress(SyncPhase.ASKING_DRIVE))
            val root = remote.file(options.driveRootId)
                ?: return SyncOutcome.Failed(
                    "the Drive folder this library syncs into is no longer there. " +
                        "Nothing was synced; disconnect and connect again to choose where it lives now",
                )
            if (root.trashed || !root.isFolder) {
                return SyncOutcome.Failed(
                    "the Drive folder this library syncs into is in Drive's trash. " +
                        "Restore it there, or disconnect and connect again; nothing was synced",
                )
            }
            buildRemoteTree(
                remote.listAll(),
                options.driveRootId,
                entries.mapNotNull { entry -> entry.agreed?.let { entry.path to it.driveId } }.toMap(),
            )
        } catch (e: DriveAuthException) {
            return SyncOutcome.NeedsReauthorization(null)
        } catch (e: Exception) {
            return SyncOutcome.Failed(e.message ?: "Drive could not be read whole")
        }

        options.onProgress(SyncProgress(SyncPhase.PLANNING))
        val protectedPaths = scan.files
            .filter { local.documentKey(it) in options.protectedKeys }
            .mapTo(HashSet()) { it.path }
        val plan = SyncPlanner.plan(
            base = entries.baseEntries(),
            local = scan.files.map { it.toLocalEntry() },
            remote = tree.files,
            protectedPaths = protectedPaths,
            allowMassDeletion = options.allowMassDeletion,
        )
        plan.aborted?.let { return SyncOutcome.Refused(it) }
        return Run(options, entries, scan, tree, plan).carry()
    }

    /** One plan being carried out, with everything it is allowed to remember while it does. */
    private inner class Run(
        private val options: SyncOptions,
        entries: List<LedgerEntry>,
        private val scan: LocalScan,
        private val tree: RemoteTree,
        private val plan: SyncPlan,
    ) {
        private val scanned = scan.files.associateBy { it.path }
        private val remoteBy = tree.files.associateBy { it.path }
        private val remoteFolders = LinkedHashMap(tree.folders)
        private val remoteParents = LinkedHashMap(tree.parents)

        /**
         * The ledger as this sync leaves it, started from what the scan can vouch for and moved
         * only behind work that landed. A file that fails keeps exactly the agreement it had,
         * which is what lets the next sync decide about it from the truth.
         */
        private val held = LinkedHashMap<String, LedgerEntry>().apply {
            for (entry in entriesAfterScan(entries, scan)) put(entry.path, entry)
        }

        /** Every path spoken for on either side, grown as conflict copies are made. */
        private val taken = (scanned.keys + remoteBy.keys + held.keys).toMutableSet()

        private var uploaded = 0
        private var downloaded = 0
        private var moved = 0
        private var deletedLocal = 0
        private var trashedRemote = 0
        private var adopted = 0
        private val conflicts = ArrayList<String>()
        private val skipped = ArrayList<String>()
        private val failures = ArrayList<SyncFailure>()

        fun carry(): SyncOutcome {
            var sinceSaved = 0
            for ((index, action) in plan.actions.withIndex()) {
                options.onProgress(SyncProgress(SyncPhase.WORKING, done = index, total = plan.actions.size, path = action.path))
                try {
                    act(action)
                    sinceSaved++
                } catch (e: Skipped) {
                    skipped.add(action.path)
                } catch (e: DriveAuthException) {
                    // What landed is written down before the user is asked for anything: a grant
                    // renewed tomorrow should meet a ledger that knows about today.
                    return save()?.let { SyncOutcome.Failed(it, report()) }
                        ?: SyncOutcome.NeedsReauthorization(report())
                } catch (e: Exception) {
                    failures.add(SyncFailure(action.path, e.message ?: e.javaClass.simpleName))
                }
                if (sinceSaved >= SAVE_EVERY) {
                    // A ledger that will not write stops the sync where it stands. Carrying on
                    // would do work no future sync could be told about, and the further it went
                    // the less the ledger would resemble either side.
                    save()?.let { return SyncOutcome.Failed(it, report()) }
                    sinceSaved = 0
                }
            }
            options.onProgress(SyncProgress(SyncPhase.WORKING, done = plan.actions.size, total = plan.actions.size))
            save()?.let { return SyncOutcome.Failed(it, report()) }
            return SyncOutcome.Done(report())
        }

        /** The ledger put down whole, or the words for why it would not go. */
        private fun save(): String? = try {
            ledger.save(held.values.filter { it.agreed != null || it.cache != null })
            null
        } catch (e: IOException) {
            "the sync ledger could not be written (${e.message ?: "storage"}), so the sync stopped " +
                "rather than do work no later sync could be told about"
        }

        private fun report(): SyncReport = SyncReport(
            uploaded = uploaded,
            downloaded = downloaded,
            moved = moved,
            deletedLocal = deletedLocal,
            trashedRemote = trashedRemote,
            adopted = adopted,
            conflicts = conflicts.toList(),
            deferred = plan.deferred,
            skipped = skipped.toList(),
            failures = failures.toList(),
            warnings = tree.warnings,
            finishedAt = clock(),
        )

        private fun act(action: SyncAction) {
            when (action) {
                is SyncAction.UploadNew -> {
                    val file = scanned.getValue(action.path)
                    val sent = snapshot(file) { heldBytes ->
                        remote.uploadNew(heldBytes, action.path.substringAfterLast('/'), ensureRemoteFolder(parentPath(action.path)), mimeTypeForPath(action.path))
                    }
                    agree(action.path, sent.id, file.hash, file.size, file.cache)
                    remoteParents[action.path] = remoteFolders.getValue(parentPath(action.path))
                    uploaded++
                }
                is SyncAction.UploadUpdate -> {
                    val file = scanned.getValue(action.path)
                    remoteBy[action.path]?.let { expectRemote(it) }
                    snapshot(file) { heldBytes -> remote.uploadUpdate(action.driveId, heldBytes, mimeTypeForPath(action.path)) }
                    agree(action.path, action.driveId, file.hash, file.size, file.cache)
                    uploaded++
                }
                is SyncAction.DownloadNew -> {
                    bring(action.remote, action.path, existing = null)
                    agree(action.path, action.remote.driveId, action.remote.hash, action.remote.size, cache = null)
                    downloaded++
                }
                is SyncAction.DownloadUpdate -> {
                    // Deleted here and edited there arrives as this too, with nothing standing
                    // at the path; where something does, it is hashed again before it is covered —
                    // and again after the download, before the install: a big PDF or a note with
                    // a recording can be minutes on the wire, and an edit saved in that window
                    // is not the scan's bytes to cover. Skipped here, it conflicts properly
                    // next sync instead of disappearing under the download.
                    val existing = scanned[action.path]
                    if (existing != null && local.hashNow(existing) != existing.hash) throw Skipped()
                    bring(action.remote, action.path, existing) {
                        if (existing != null && local.hashNow(existing) != existing.hash) throw Skipped()
                    }
                    agree(action.path, action.remote.driveId, action.remote.hash, action.remote.size, cache = null)
                    downloaded++
                }
                is SyncAction.DeleteLocal -> {
                    val file = scanned.getValue(action.path)
                    if (local.hashNow(file) != file.hash) throw Skipped()
                    local.delete(file)
                    held.remove(action.path)
                    taken.remove(action.path)
                    deletedLocal++
                }
                is SyncAction.TrashRemote -> {
                    remoteBy[action.path]?.let { expectRemote(it) }
                    remote.trash(action.driveId)
                    held.remove(action.path)
                    taken.remove(action.path)
                    trashedRemote++
                }
                is SyncAction.MoveRemote -> {
                    remoteBy[action.fromPath]?.let { expectRemote(it) }
                    val into = ensureRemoteFolder(parentPath(action.toPath))
                    remote.move(action.driveId, action.toPath.substringAfterLast('/'), into, remoteParents[action.fromPath])
                    held.remove(action.fromPath)
                    agree(action.toPath, action.driveId, action.hash, action.size, scanned[action.toPath]?.cache)
                    remoteParents[action.toPath] = into
                    remoteParents.remove(action.fromPath)
                    moved++
                }
                is SyncAction.MoveLocal -> {
                    val file = scanned.getValue(action.fromPath)
                    if (local.hashNow(file) != file.hash) throw Skipped()
                    local.move(file, action.toPath)
                    held.remove(action.fromPath)
                    // No cache carried over: what time a moved file lists at is the provider's
                    // business, and a cache matched against the wrong time is worse than a re-read.
                    agree(action.toPath, action.driveId, action.hash, action.size, cache = null)
                    moved++
                }
                is SyncAction.Conflict -> conflict(action)
                is SyncAction.Adopt -> {
                    agree(action.path, action.driveId, action.hash, action.size, scanned[action.path]?.cache)
                    adopted++
                }
                is SyncAction.Forget -> held.remove(action.path)
            }
        }

        /**
         * Both versions, in the order that can be interrupted anywhere and lose neither: Drive's
         * copy comes down beside the local file first, verified; only then do the local bytes go
         * over the Drive file; then the copy goes up as a file of its own. Stopped between any
         * two, the next sync finds an original both sides agree on and a copy it has not seen,
         * or the same conflict with one more copy standing by — a duplicate at worst, which is
         * the failure this whole design chooses over a disappearance. The ledger moves only at
         * the end, for both paths together.
         */
        private fun conflict(action: SyncAction.Conflict) {
            val file = scanned.getValue(action.path)
            // Before anything is made: a local file edited since the scan is a conflict about
            // other bytes than these, and the next sync should be the one to name its copy.
            if (local.hashNow(file) != file.hash) throw Skipped()
            val copyPath = conflictPath(action.path, options.dateLabel, options.deviceLabel, taken)
            val downloaded = temporary()
            try {
                fetch(action.remote, downloaded)
                // Asked again after the download, not before it: the file about to be written
                // over is the one Drive holds now, and a third device may have had its say.
                // Asked before the copy is installed, too: a refusal here leaves nothing on
                // disk to be uploaded beside a second conflict copy next sync.
                expectRemote(action.remote)
                local.install(copyPath, downloaded, existing = null)
                taken.add(copyPath)
                snapshot(file) { heldBytes -> remote.uploadUpdate(action.remote.driveId, heldBytes, mimeTypeForPath(action.path)) }
                val into = ensureRemoteFolder(parentPath(copyPath))
                val copy = remote.uploadNew(downloaded, copyPath.substringAfterLast('/'), into, mimeTypeForPath(copyPath))
                if (copy.md5 != action.remote.hash) {
                    throw DriveException("the conflict copy arrived in Drive as different bytes than it left as")
                }
                agree(action.path, action.remote.driveId, file.hash, file.size, file.cache)
                agree(copyPath, copy.id, action.remote.hash, action.remote.size, cache = null)
                remoteParents[copyPath] = into
                conflicts.add(copyPath)
            } finally {
                downloaded.delete()
            }
        }

        /**
         * A scanned file copied aside and proven to be the bytes the scan read, for [send] to
         * travel, and Drive's answer proven the same bytes again. A note saved since the scan —
         * or caught in the instant its ZIP tail was being swapped, which is not a note at all —
         * does not match, and is put aside rather than sent.
         */
        private fun snapshot(file: ScannedFile, send: (File) -> DriveFile): DriveFile {
            val heldBytes = temporary()
            try {
                local.copyOut(file, heldBytes)
                if (heldBytes.length() != file.size || heldBytes.inputStream().use { ContentHash.of(it) } != file.hash) {
                    throw Skipped()
                }
                val sent = send(heldBytes)
                if (sent.md5 != file.hash) {
                    throw DriveException("${file.path} arrived in Drive as different bytes than it left as")
                }
                return sent
            } finally {
                heldBytes.delete()
            }
        }

        /** Drive's bytes at [path], verified in a temporary file before they stand anywhere.
         *  [beforeInstall] runs with the verified bytes in hand and the old file still standing:
         *  the last chance to refuse the covering, after the wire time is spent. */
        private fun bring(entry: RemoteEntry, path: String, existing: ScannedFile?, beforeInstall: () -> Unit = {}) {
            val heldBytes = temporary()
            try {
                fetch(entry, heldBytes)
                beforeInstall()
                local.install(path, heldBytes, existing)
            } finally {
                heldBytes.delete()
            }
        }

        private fun fetch(entry: RemoteEntry, into: File) {
            remote.download(entry.driveId, into, entry.size)
            if (into.length() != entry.size || into.inputStream().use { ContentHash.of(it) } != entry.hash) {
                throw DriveException("${entry.path} arrived as different bytes than Drive listed for it")
            }
        }

        /**
         * The Drive file still as the listing found it, or [Skipped]. Gone counts as changed:
         * a file trashed on another device a minute ago is a decision for the next plan, which
         * will hear about the deletion properly, not for an upload already under way.
         */
        private fun expectRemote(entry: RemoteEntry) {
            val now = remote.file(entry.driveId) ?: throw Skipped()
            if (now.trashed || now.md5 != entry.hash || now.size != entry.size) throw Skipped()
        }

        /** One folder id per path, made on the way down and remembered for the rest of the sync. */
        private fun ensureRemoteFolder(path: String): String {
            remoteFolders[path]?.let { return it }
            var parent = remoteFolders.getValue("")
            var at = ""
            for (segment in path.split('/')) {
                if (segment.isEmpty()) continue
                at = childPath(at, segment)
                parent = remoteFolders[at] ?: remote.createFolder(segment, parent).id.also { remoteFolders[at] = it }
            }
            return parent
        }

        private fun agree(path: String, driveId: String, hash: String, size: Long, cache: HashCacheEntry?) {
            held[path] = LedgerEntry(path, AgreedEntry(driveId, hash, size), cache)
            taken.add(path)
        }

        private fun temporary(): File {
            tempDir.mkdirs()
            return File.createTempFile("xnotes-sync-", ".part", tempDir)
        }
    }

    private companion object {
        /**
         * Actions between ledger writes. Every one would be a flush to storage per file on a
         * first sync of thousands; only the last would leave a long sync's work untold if the
         * app is killed in the middle of it, and re-planning untold work is safe but not free.
         */
        const val SAVE_EVERY = 25
    }
}
