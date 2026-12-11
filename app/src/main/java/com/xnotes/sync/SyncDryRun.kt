package com.xnotes.sync

import android.content.ContentResolver
import java.io.File
import java.io.IOException

/**
 * What a sync would do, worked out without a network: the notes folder scanned, the ledger
 * read, and the real [SyncPlanner] run over both. Nothing is uploaded, downloaded, deleted or
 * agreed; the only thing written is the ledger's hash cache, so the next look at a large
 * library is not another read of every byte in it.
 *
 * Drive is the set a dry run cannot have, and the one place it could quietly lie. Passing the
 * planner an empty Drive would not be "unknown", it would be the claim that Drive holds
 * nothing — every synced note decided as deleted there, and the mass-deletion guard tripped
 * by a library in perfect health. So Drive is taken to be exactly as the last successful sync
 * left it, which is what the ledger actually knows, and the plan that comes out is this
 * device's half of the next sync: what it would send, what it would ask Drive to trash, what
 * it moved. What another device did meanwhile is not in it and cannot be — an edit there can
 * still turn an upload here into a conflict, and on a first sync, where the ledger knows
 * nothing, a Drive folder already holding another device's notes can turn most of the plan
 * into downloads and conflicts. The settings screen says so where it shows the numbers; a
 * dry run that read as a promise would be worse than none.
 */

/** Whether [path] is in a `.xnote` sidecar rather than a document in its own right. */
fun isSidecarPath(path: String): Boolean = path.split('/').dropLast(1).any { it == ".xnote" }

/**
 * One dry run, as the settings screen shows it and a test can hold it: what the folder holds,
 * what the ledger had agreed, and the plan between them. The counts are read off [plan] rather
 * than worked out again beside it, so the screen can never describe a different sync from the
 * one the planner decided. Where [SyncPlan.aborted] is set the plan holds no actions, and the
 * counts are honestly none: a refused sync does nothing, not most of something.
 */
data class DryRunReport(
    val scan: LocalScan,
    val base: List<BaseEntry>,
    val plan: SyncPlan,
) {
    /** No sync has ever settled anything in this library, so everything here would go up. */
    val firstSync: Boolean get() = base.isEmpty()

    val notes: Int get() = documents { it.endsWith(".xnote") }
    val canvases: Int get() = documents { it.endsWith(".xcanvas") }
    val pdfs: Int get() = documents { it.endsWith(".pdf") }
    val sidecarFiles: Int get() = scan.files.count { isSidecarPath(it.path) }

    /** Files read through this time, and files the ledger's cache answered for. */
    val hashed: Int get() = scan.files.count { !it.hashFromCache }
    val fromCache: Int get() = scan.files.count { it.hashFromCache }

    val newUploads: List<SyncAction.UploadNew> get() = plan.actions.filterIsInstance<SyncAction.UploadNew>()
    val updatedUploads: List<SyncAction.UploadUpdate> get() = plan.actions.filterIsInstance<SyncAction.UploadUpdate>()
    val moves: List<SyncAction.MoveRemote> get() = plan.actions.filterIsInstance<SyncAction.MoveRemote>()

    /** Deleted here since the last sync, so Drive's copy would be trashed — never erased. */
    val deletions: List<SyncAction.TrashRemote> get() = plan.actions.filterIsInstance<SyncAction.TrashRemote>()

    /** Bytes that would actually travel: a move and a deletion carry none. */
    val uploadBytes: Long get() = newUploads.sumOf { it.local.size } + updatedUploads.sumOf { it.local.size }

    /** Agreed files still here, byte for byte. Counted from the ledger, since a quiet file is no action. */
    val unchanged: Int
        get() {
            val local = scan.files.associateBy { it.path }
            return base.count { agreed -> local[agreed.path]?.let { it.hash == agreed.hash && it.size == agreed.size } == true }
        }

    private fun documents(named: (String) -> Boolean): Int =
        scan.files.count { !isSidecarPath(it.path) && named(it.path.lowercase()) }
}

/** The plan for [scan] against [entries], with Drive taken as the ledger last left it. */
fun dryRunReport(scan: LocalScan, entries: List<LedgerEntry>): DryRunReport {
    val base = entries.baseEntries()
    val assumedDrive = base.map { RemoteEntry(it.path, it.driveId, it.hash, it.size) }
    // No path is protected here: protection holds off downloads and deletions landing on an
    // open note, and a plan made without Drive contains neither. An open note's own edit
    // uploads like any other, in a dry run as in a sync.
    val plan = SyncPlanner.plan(base, scan.files.map { it.toLocalEntry() }, assumedDrive)
    return DryRunReport(scan, base, plan)
}

/**
 * The ledger as a scan leaves it: every agreement exactly as it was — a scan settles nothing,
 * and a file gone from the folder keeps its agreement, which is how its deletion is heard —
 * and the hash cache replaced whole by what this scan can vouch for. A cache for a file no
 * longer there, or one the scan could not cache this time, goes rather than lingers to be
 * matched against a different file that later takes the path.
 */
fun entriesAfterScan(entries: List<LedgerEntry>, scan: LocalScan): List<LedgerEntry> {
    val agreed = entries.mapNotNull { entry -> entry.agreed?.let { entry.path to it } }.toMap()
    val cache = scan.files.mapNotNull { file -> file.cache?.let { file.path to it } }.toMap()
    return (agreed.keys + cache.keys).sorted().map { path -> LedgerEntry(path, agreed[path], cache[path]) }
}

/** What asking for a dry run got. A scan that could not be believed is thrown, not returned. */
sealed interface DryRunOutcome {
    /**
     * The report, and whether the hash cache reached the ledger. A cache that would not write
     * costs the next scan its speed and nothing else, so it is reported beside the plan rather
     * than instead of it — where an executor advancing real agreements must stop, a dry run
     * remembering hashes need not.
     */
    data class Done(val report: DryRunReport, val cacheRemembered: Boolean) : DryRunOutcome

    /** The ledger is there and cannot be believed, so nothing was scanned against it or written over it. */
    data class LedgerCorrupt(val reason: String) : DryRunOutcome
}

/**
 * A dry run of the notes folder at [localRoot]: a scan, a plan, and the cache put back. Before
 * Drive is connected that is the unconnected library's own ledger under [syncDir]; once it is,
 * the caller passes the connected [key], because a preview read against a ledger that has never
 * heard of the account would call a synced library unsynced and offer to upload all of it. IO;
 * call it off the main thread. [onProgress] counts files taken, as [LocalTree.scan] tells it.
 */
@Throws(LocalScanException::class)
fun runDryRun(
    resolver: ContentResolver,
    syncDir: File,
    localRoot: String,
    fullRescan: Boolean = false,
    key: SyncLedgerKey = SyncLedgerKey(account = null, localRoot = localRoot, driveRootId = null),
    onProgress: (Int) -> Unit = {},
): DryRunOutcome {
    val ledger = SyncLedger(syncDir, key)
    val entries = when (val load = ledger.load()) {
        LedgerLoad.Missing -> emptyList()
        is LedgerLoad.Loaded -> load.entries
        is LedgerLoad.Corrupt -> return DryRunOutcome.LedgerCorrupt(load.reason)
    }
    val scan = LocalTree(resolver, localRoot).scan(entries.hashCache(), fullRescan, onProgress)
    val report = dryRunReport(scan, entries)
    val remembered = try {
        ledger.save(entriesAfterScan(entries, scan))
        true
    } catch (_: IOException) {
        false
    }
    return DryRunOutcome.Done(report, remembered)
}
