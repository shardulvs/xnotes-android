package com.xnotes.core.sync

/** What a tile shows about its note or folder. */
enum class Mark {
    /** Nothing: not synced, or outside the synced folder. */
    NONE,
    SYNCED,

    /** On Drive only, not downloaded here. */
    CLOUD,

    /** Kept out of sync by the ignore file. */
    IGNORED,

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
enum class WaitReason { QUEUED, OPEN, SAVING, EXPORTING, NEXT_CHECK }

/** A note changed here that waits, and why. */
data class Waiting(val path: String, val size: Long, val reason: WaitReason, val delete: Boolean = false)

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
     * upload [queue]d and each note [waiting] here, every note counted once.
     */
    fun uploadLeft(running: Map<String, Long>, queue: List<Queued>, waiting: List<Waiting>): Long {
        val seen = HashSet(running.keys)
        var left = running.values.sumOf { it.coerceAtLeast(0L) }
        for (q in queue) if (q.up && seen.add(SyncPaths.key(q.path))) left += q.size.coerceAtLeast(0L)
        for (w in waiting) if (seen.add(SyncPaths.key(w.path))) left += w.size.coerceAtLeast(0L)
        return left
    }
}

/** What sync did, for the Sync page's log. */
enum class LogKind {
    UPLOADED, DOWNLOADED, MOVED_HERE, MOVED_THERE, TRASHED_HERE, DELETED_THERE, DELETED_HERE, ASKED, MERGED,
    ANSWERED, IGNORED, SYNCED_AGAIN,
}

/**
 * One line of the log: [detail] is the path it came from for a move, the size for an upload, the
 * question for one asked and the answer for one answered; [device] is where a change came from.
 */
data class LogEntry(val at: Long, val kind: LogKind, val path: String, val detail: String = "", val device: String = "")

/** A run of the log read as one thing: what one pass did, or one kind of change the user made in a row; newest first. */
class LogBlock(val entries: List<LogEntry>) {
    val newest: LogEntry get() = entries.first()
    val startedAt: Long get() = entries.last().at
    val byUser: Boolean get() = newest.kind in USER_KINDS

    fun count(vararg kinds: LogKind): Int = entries.count { it.kind in kinds }

    companion object {
        /** How far apart two lines of one block may be. */
        const val GAP_MS = 120_000L

        /** What the user does by hand; the rest is what a pass did. */
        val USER_KINDS = setOf(LogKind.ANSWERED, LogKind.IGNORED, LogKind.SYNCED_AGAIN)

        /** [log], newest first, cut into blocks: a pass's lines, or the user's of one kind, each within [gapMs] of the next. */
        fun of(log: List<LogEntry>, gapMs: Long = GAP_MS): List<LogBlock> {
            val out = ArrayList<LogBlock>()
            var run = ArrayList<LogEntry>()
            for (e in log) {
                val last = run.lastOrNull()
                if (last != null && !(last.at - e.at in 0..gapMs && together(last, e))) {
                    out += LogBlock(run)
                    run = ArrayList()
                }
                run += e
            }
            if (run.isNotEmpty()) out += LogBlock(run)
            return out
        }

        private fun together(a: LogEntry, b: LogEntry): Boolean {
            val user = a.kind in USER_KINDS
            if (user != b.kind in USER_KINDS) return false
            // The top folder's toggle stands alone, apart from a note's or a folder's.
            return !user || a.kind == b.kind && a.path.isEmpty() == b.path.isEmpty()
        }
    }
}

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
        const val MAX = 100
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
