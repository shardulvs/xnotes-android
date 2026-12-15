package com.xnotes.core.sync

/** What a tile shows about its note or folder. */
enum class Mark {
    /** Nothing: not synced, or outside the synced folder. */
    NONE,
    SYNCED,

    /** On Drive only, not downloaded here. */
    CLOUD,
    LOCAL_ONLY,
    PAUSED,

    /** Changed here and not sent yet. */
    WAITING,

    /** Newer on Drive, about to come down. */
    BEHIND,
    SENDING,
    FETCHING,
    PROBLEM,
    ;

    val moving: Boolean get() = this == SENDING || this == FETCHING
}

/** Why a note changed here has not gone up yet. */
enum class WaitReason { QUEUED, OPEN, SAVING, EXPORTING, PAUSED, NEXT_CHECK }

/** A note changed here that waits, and why. */
data class Waiting(val path: String, val size: Long, val reason: WaitReason)

/** A transfer a pass has planned, in the order it will run. */
data class Queued(val path: String, val up: Boolean, val size: Long)

/** The queue looked up by note and by folder: built once for each queue, so no tile's mark walks it. */
class QueueIndex(val queue: List<Queued>) {
    private val at = HashMap<String, Queued>()
    private val inside = HashMap<String, Mark>()
    private val counts = HashMap<String, Int>()

    init {
        for (q in queue) {
            at.putIfAbsent(SyncPaths.key(q.path), q)
            val mark = if (q.up) Mark.WAITING else Mark.BEHIND
            for (folder in SyncPaths.ancestors(q.path)) {
                val k = SyncPaths.key(folder)
                inside.putIfAbsent(k, mark)
                counts[k] = (counts[k] ?: 0) + 1
            }
        }
    }

    /** The transfer queued for the note at [key]. */
    operator fun get(key: String): Queued? = at[key]

    /** The mark of the first transfer queued under the folder at [key]. */
    fun inside(key: String): Mark? = inside[key]

    /** How many transfers are queued under the folder at [key], at any depth. */
    fun count(key: String): Int = counts[key] ?: 0
}

object SyncTotals {

    /**
     * Bytes still to go up: the rest of each upload running ([running], bytes left by key), then each
     * upload [queue]d and each note [waiting] here, every note counted once. A note paused on Drive
     * waits on the user rather than on sync, and is left out.
     */
    fun uploadLeft(running: Map<String, Long>, queue: List<Queued>, waiting: List<Waiting>): Long {
        val seen = HashSet(running.keys)
        var left = running.values.sumOf { it.coerceAtLeast(0L) }
        for (q in queue) if (q.up && seen.add(SyncPaths.key(q.path))) left += q.size.coerceAtLeast(0L)
        for (w in waiting) if (w.reason != WaitReason.PAUSED && seen.add(SyncPaths.key(w.path))) left += w.size.coerceAtLeast(0L)
        return left
    }

    /**
     * Notes the next pass brings down, as [remote], Drive's last listing, has them: each changed there
     * and not here ([local] by key), and with [fetchAll] each note only Drive holds. [skip] leaves out
     * a path paused or kept here only. A note changed on both sides is a question, not a fetch.
     */
    fun toFetch(records: Collection<SyncRecord>, remote: Collection<RemoteItem>, local: Map<String, LocalItem>, fetchAll: Boolean, skip: (String) -> Boolean): List<String> {
        val byId = remote.associateBy { it.id }
        val claimed = HashSet<String>()
        val out = ArrayList<String>()
        for (r in records) {
            if (r.id.isNotEmpty()) claimed += r.id
            if (r.folder || r.localOnly || r.deleted || r.question != null || r.id.isEmpty()) continue
            if (SyncPaths.kind(r.path, false) != SyncPaths.Kind.DOCUMENT) continue
            val d = byId[r.id]?.takeIf { !it.folder } ?: continue
            val l = local[SyncPaths.key(r.path)]?.takeIf { !it.folder } ?: continue
            if (l.size != r.size || l.modified != r.modified) continue
            if (LegacyReconciler.remoteChanged(r, d) && !skip(r.path)) out += r.path
        }
        if (fetchAll) {
            // A folder deleted here keeps out what Drive still holds in it, as a pass does.
            val gone = records.filter { it.folder && SyncPaths.key(it.path) !in local }
            for (d in remote) {
                if (d.folder || d.id in claimed || SyncPaths.key(d.path) in local) continue
                if (SyncPaths.kind(d.path, false) != SyncPaths.Kind.DOCUMENT || skip(d.path)) continue
                if (gone.any { SyncPaths.within(d.path, it.path) }) continue
                out += d.path
            }
        }
        return out.sortedBy { it.lowercase() }
    }
}

/** What sync did, for the Sync page's log. */
enum class LogKind {
    UPLOADED, DOWNLOADED, MOVED_HERE, MOVED_THERE, TRASHED_HERE, DELETED_THERE, DELETED_HERE, ASKED, MERGED,
    ANSWERED, IGNORED, SYNCED_AGAIN, TRASHED_THERE, PAUSED, RESUMED, KEPT_HERE,
}

/**
 * One line of the log: [detail] is the path it came from for a move, the size for an upload, the
 * question for one asked and the answer for one answered; [device] is where a change came from.
 */
data class LogEntry(val at: Long, val kind: LogKind, val path: String, val detail: String = "", val device: String = "")

/** What one check did and how long it took. */
data class PassSummary(
    val at: Long,
    val tookMs: Long,
    val up: Int = 0,
    val down: Int = 0,
    val moved: Int = 0,
    val removed: Int = 0,
    val asked: Int = 0,
) {
    val quiet: Boolean get() = up == 0 && down == 0 && moved == 0 && removed == 0 && asked == 0

    /** This summary counting [kind] once more; what the user asked for is not a check's doing. */
    fun counting(kind: LogKind): PassSummary = when (kind) {
        LogKind.UPLOADED -> copy(up = up + 1)
        LogKind.DOWNLOADED -> copy(down = down + 1)
        LogKind.MOVED_HERE, LogKind.MOVED_THERE -> copy(moved = moved + 1)
        LogKind.TRASHED_HERE, LogKind.DELETED_THERE, LogKind.DELETED_HERE -> copy(removed = removed + 1)
        LogKind.ASKED -> copy(asked = asked + 1)
        else -> this
    }
}

/** The newest [max] log lines, newest first. */
class ActivityLog(private val max: Int = MAX) {
    private val lines = ArrayDeque<LogEntry>()

    @Synchronized fun add(e: LogEntry) {
        lines.addFirst(e)
        while (lines.size > max) lines.removeLast()
    }

    @Synchronized fun all(): List<LogEntry> = lines.toList()

    @Synchronized fun clear() = lines.clear()

    /** Takes [saved], newest first, as the log. */
    @Synchronized fun restore(saved: List<LogEntry>) {
        lines.clear()
        for (e in saved.take(max)) lines.addLast(e)
    }

    companion object {
        const val MAX = 500
    }
}

object SyncMarks {

    /** How pressing a state inside a folder is; what does not need the user's eye counts for nothing. */
    private fun weight(m: Mark): Int = when (m) {
        Mark.PROBLEM -> 4
        Mark.SENDING, Mark.FETCHING -> 3
        Mark.WAITING, Mark.BEHIND -> 2
        else -> 0
    }

    /**
     * For every folder above the items in [marks] (paths to their marks), the most pressing state
     * inside it: a question, then a transfer, then a change waiting. Folders with none are left out.
     */
    fun rollUp(marks: Map<String, Mark>): Map<String, Mark> {
        val out = HashMap<String, Mark>()
        for ((path, m) in marks) {
            if (weight(m) == 0) continue
            val shown = if (m == Mark.BEHIND) Mark.WAITING else m
            for (folder in SyncPaths.ancestors(path)) {
                val k = SyncPaths.key(folder)
                val had = out[k]
                if (had == null || weight(shown) > weight(had)) out[k] = shown
            }
        }
        return out
    }

    /** A folder's own mark under the most pressing state inside it, from [rollUp]. */
    fun folder(own: Mark, inside: Mark?): Mark = if (inside != null && weight(inside) > weight(own)) inside else own

    /** The more pressing of [a] and [b]. */
    fun worse(a: Mark?, b: Mark): Mark = if (a == null || weight(b) > weight(a)) b else a
}
