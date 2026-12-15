package com.xnotes.core.sync

import com.xnotes.core.sync.SyncPaths.Kind

/** What one pass is planned from. */
class LegacyInputs(
    val records: Collection<SyncRecord>,
    val local: Collection<LocalItem>,
    val remote: Collection<RemoteItem>,
    /** The MD5 of the local file at a path, read when asked for; null when it cannot be read. */
    val localMd5: (String) -> String? = { null },
    /** Whether the file at a path is open, being saved or exported: nothing touches it but what [uploadDue] lets through. */
    val held: (String) -> Boolean = { false },
    /** Whether a held file has been edited long enough to be sent while still open. */
    val uploadDue: (String) -> Boolean = { false },
    /** Whether a path lies in a local folder that could not be read, so what is missing there is not known to be gone. */
    val unread: (String) -> Boolean = { false },
    /** Whether this device has been through its first pass; after it two new notes at one path are a clash, not a question. */
    val settled: Boolean = true,
    /** Download new notes as they appear, rather than when they are opened. */
    val fetchAll: Boolean = false,
    /** Deletions past the safety limit go ahead, the user having said so. */
    val allowMassDelete: Boolean = false,
)

/**
 * Brings the records, the local folder and Drive together into the steps of one pass. Three-way:
 * each side is compared with what the record says both last agreed on, so only the side that moved
 * since is acted on, and a path that moved on both sides becomes a question rather than a loss.
 *
 * Moves come first and alone: a plan holding moves is carried out, and the rest planned again.
 */
object LegacyReconciler {

    /** A pass that would delete more than this many notes on one side, and more than [MASS_DELETE_SHARE] of them, stops to ask. */
    const val MASS_DELETE_MIN = 10
    const val MASS_DELETE_SHARE = 0.3

    /** Whether Drive's copy [d] changed since [r] was last level with it. */
    fun remoteChanged(r: SyncRecord, d: RemoteItem): Boolean = d.revision != r.revision && (d.md5.isEmpty() || d.md5 != r.md5)

    /** The steps for [i]; with [moves] off, moves still pending are left for a later pass. */
    fun plan(i: LegacyInputs, moves: Boolean = true): LegacyPlan {
        if (moves) {
            val found = moves(i)
            if (found.isNotEmpty()) return LegacyPlan(found)
        }
        return Pass(i).run()
    }

    // --- moves ---

    private fun moves(i: LegacyInputs): List<LegacyStep> {
        val byId = i.remote.associateBy { it.id }
        val localKeys = i.local.mapTo(HashSet()) { SyncPaths.key(it.path) }
        val out = ArrayList<LegacyStep>()
        // A folder moving carries what is in it, on either side.
        val movedHere = ArrayList<Pair<String, String>>()
        val movedThere = ArrayList<Pair<String, String>>()
        for (r in i.records.sortedBy { SyncPaths.depth(it.path) }) {
            if (r.localOnly || r.deleted || r.question != null) continue
            val d = byId[r.id] ?: continue
            if (d.folder != r.folder) continue
            val localMoved = SyncPaths.key(r.path) != SyncPaths.key(r.remotePath)
            val remoteMoved = SyncPaths.key(d.path) != SyncPaths.key(r.remotePath)
            if (localMoved) {
                if (movedThere.any { (from, to) -> SyncPaths.moved(r.remotePath, from, to)?.let { SyncPaths.key(it) == SyncPaths.key(r.path) } == true }) continue
                out += LegacyStep.MoveThere(r.path, r)
                if (r.folder) movedThere += r.remotePath to r.path
            } else if (remoteMoved) {
                if (movedHere.any { (from, to) -> SyncPaths.moved(r.path, from, to)?.let { SyncPaths.key(it) == SyncPaths.key(d.path) } == true }) continue
                if (SyncPaths.key(r.path) !in localKeys || i.held(r.path)) continue
                val parent = SyncPaths.parent(d.path)
                val taken = i.local.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) && SyncPaths.key(it.path) != SyncPaths.key(r.path) }
                    .mapTo(HashSet()) { SyncPaths.name(it.path).lowercase() }
                val to = SyncPaths.join(parent, SyncPaths.numbered(SyncPaths.name(d.path), taken))
                out += LegacyStep.MoveHere(r.path, to, r)
                if (r.folder) movedHere += r.path to d.path
            }
        }
        // A Drive file that met an earlier one at its path takes the next free number there.
        val seen = HashMap<String, RemoteItem>()
        val taken = HashMap<String, HashSet<String>>()
        for (d in i.remote.sortedWith(compareBy({ it.created }, { it.id }))) {
            val k = SyncPaths.key(d.path)
            val first = seen[k]
            if (first == null) {
                seen[k] = d
                continue
            }
            if (first.folder && d.folder) continue
            val parent = SyncPaths.parent(d.path)
            val names = taken.getOrPut(SyncPaths.key(parent)) {
                HashSet<String>().also { set ->
                    i.remote.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) }.mapTo(set) { SyncPaths.name(it.path).lowercase() }
                    i.local.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) }.mapTo(set) { SyncPaths.name(it.path).lowercase() }
                }
            }
            val name = SyncPaths.numbered(SyncPaths.name(d.path), names)
            names += name.lowercase()
            out += LegacyStep.RenameThere(d.path, d, SyncPaths.join(parent, name))
        }
        return out
    }

    // --- the rest ---

    private class Pass(private val i: LegacyInputs) {
        private val byId = i.remote.associateBy { it.id }
        private val local = i.local.associateBy { SyncPaths.key(it.path) }

        /** The earliest item at each path; folders sharing a path are one folder. */
        private val remoteByPath = HashMap<String, RemoteItem>().also { map ->
            for (d in i.remote.sortedWith(compareBy({ it.created }, { it.id }))) map.putIfAbsent(SyncPaths.key(d.path), d)
        }

        private val records = i.records.sortedBy { SyncPaths.depth(it.path) }
        private val recordKeys = records.mapTo(HashSet()) { SyncPaths.key(it.path) }
        private val localOnlyFolders = records.filter { it.folder && it.localOnly }.map { it.path }
        private val claimed = HashSet<String>()
        private val handled = HashSet<String>()
        private val steps = ArrayList<LegacyStep>()
        private val hashes = HashMap<String, String?>()

        /** Notes found missing here, and gone from Drive, that the steps would delete. */
        private var goneHere = 0
        private var goneThere = 0

        fun run(): LegacyPlan {
            for (r in records) {
                val k = SyncPaths.key(r.path)
                val l = local[k]?.takeIf { it.folder == r.folder }
                if (l != null) handled += k
                val d = if (r.folder) (remoteByPath[k]?.takeIf { it.folder } ?: byId[r.id]?.takeIf { it.folder }) else byId[r.id]?.takeIf { !it.folder }
                if (d != null) claimed += d.id
                when {
                    r.folder -> Unit
                    SyncPaths.kind(r.path, false).let { it == Kind.HELPER || it == Kind.TEMPLATE } -> helper(r, l, d)
                    else -> file(r, l, d)
                }
            }
            folders()
            newHere()
            newThere()
            return finish()
        }

        // --- files with a record ---

        private fun file(r: SyncRecord, l: LocalItem?, d: RemoteItem?) {
            when {
                r.localOnly -> if (l == null) steps += LegacyStep.Forget(r.path)
                r.question != null -> if (l == null && d == null) steps += LegacyStep.Forget(r.path)
                l == null -> if (r.deleted || !i.unread(r.path)) goneHere(r, d)
                d == null -> goneThere(r, l)
                else -> both(r, l, d)
            }
        }

        /** Deleted here, or missing from the folder: Drive's copy follows unless it changed since. */
        private fun goneHere(r: SyncRecord, d: RemoteItem?) {
            when {
                d == null -> steps += LegacyStep.Forget(r.path)
                paused(r.path, d) -> Unit
                remoteChanged(r, d) -> steps += LegacyStep.Ask(r.path, Question.EDITED_THERE, r, d)
                else -> {
                    steps += LegacyStep.TrashThere(r.path, r)
                    if (!r.deleted) goneHere++
                }
            }
        }

        /** Gone from Drive, still here: the local copy follows to Trash unless it holds edits never sent. */
        private fun goneThere(r: SyncRecord, l: LocalItem) {
            if (paused(r.path, null)) return
            val changed = localChanged(r, l) ?: return
            when {
                changed -> steps += LegacyStep.Ask(r.path, Question.DELETED_THERE, r, null)
                // An open note goes once it is left.
                i.held(r.path) -> Unit
                else -> {
                    steps += LegacyStep.TrashHere(r.path, r)
                    goneThere++
                }
            }
        }

        private fun both(r: SyncRecord, l: LocalItem, d: RemoteItem) {
            if (paused(r.path, d)) return
            val remote = remoteChanged(r, d)
            val held = i.held(r.path)
            val due = held && i.uploadDue(r.path)
            // An open note's own edits wait for it to be left; only a change on Drive needs a look now.
            if (held && !remote && !due) return
            val changed = localChanged(r, l) ?: return
            when {
                !changed && !remote -> Unit
                changed && !remote -> if (!held || due) steps += LegacyStep.Upload(r.path, r)
                !changed -> if (!held) steps += LegacyStep.Download(r.path, d, r)
                md5(r.path).let { it != null && it == d.md5 } -> steps += LegacyStep.Link(r.path, d)
                else -> steps += LegacyStep.Ask(r.path, Question.CONFLICT, r, d)
            }
        }

        // --- helper files with a record ---

        private fun helper(r: SyncRecord, l: LocalItem?, d: RemoteItem?) {
            if (r.localOnly) {
                if (l == null) steps += LegacyStep.Forget(r.path)
                return
            }
            if (paused(r.path, d)) return
            val template = SyncPaths.kind(r.path, false) == Kind.TEMPLATE
            when {
                l == null && d == null -> steps += LegacyStep.Forget(r.path)
                l == null -> if (!i.unread(r.path)) steps += if (remoteChanged(r, d!!)) LegacyStep.Download(r.path, d, r) else LegacyStep.TrashThere(r.path, r)
                d == null -> {
                    val changed = localChanged(r, l) ?: return
                    steps += if (changed) LegacyStep.Upload(r.path, null) else LegacyStep.DeleteHere(r.path, r)
                }
                else -> {
                    val remote = remoteChanged(r, d)
                    val changed = localChanged(r, l) ?: return
                    when {
                        !changed && !remote -> Unit
                        !remote -> steps += LegacyStep.Upload(r.path, r)
                        !changed -> steps += LegacyStep.Download(r.path, d, r)
                        !template -> steps += LegacyStep.Merge(r.path, r, d)
                        // A template is whole: the copy changed last wins.
                        l.modified >= d.modified -> steps += LegacyStep.Upload(r.path, r)
                        else -> steps += LegacyStep.Download(r.path, d, r)
                    }
                }
            }
        }

        // --- folders with a record ---

        private fun folders() {
            val done = ArrayList<String>()
            for (r in records) {
                if (!r.folder || r.localOnly) continue
                if (done.any { SyncPaths.within(r.path, it) }) continue
                val k = SyncPaths.key(r.path)
                val l = local[k]?.takeIf { it.folder }
                val d = remoteByPath[k]?.takeIf { it.folder } ?: byId[r.id]?.takeIf { it.folder }
                if (l != null && d != null) continue
                if (l == null && d == null) {
                    steps += LegacyStep.Forget(r.path)
                    continue
                }
                if (paused(r.path, d)) continue
                // A question waiting inside, or a note open there, keeps the folder as it is for now.
                if (i.held(r.path) || records.any { strictlyWithin(it.path, r.path) && (it.question != null || i.held(it.path)) }) continue
                val inside = steps.filter { strictlyWithin(it.path, r.path) }
                if (l == null) {
                    if (!r.deleted && i.unread(r.path)) continue
                    // Gone here: Drive's folder goes whole when all in it was to go, else it comes back for what stays.
                    val unknown = i.remote.any { strictlyWithin(it.path, r.path) && it.id !in claimed }
                    if (!unknown && inside.all { it is LegacyStep.TrashThere || it is LegacyStep.Forget }) {
                        steps.removeAll { strictlyWithin(it.path, r.path) && it is LegacyStep.TrashThere }
                        steps += LegacyStep.TrashThere(r.path, r)
                        done += r.path
                    } else {
                        steps += LegacyStep.MakeFolderHere(r.path, d!!)
                    }
                } else {
                    // Gone from Drive: the local folder goes to Trash whole when all in it was to go.
                    val unknown = i.local.any { strictlyWithin(it.path, r.path) && SyncPaths.synced(SyncPaths.kind(it.path, it.folder)) && SyncPaths.key(it.path) !in recordKeys }
                    if (!unknown && inside.all { it is LegacyStep.TrashHere || it is LegacyStep.DeleteHere || it is LegacyStep.Forget || it is LegacyStep.Settle }) {
                        steps.removeAll { strictlyWithin(it.path, r.path) && (it is LegacyStep.TrashHere || it is LegacyStep.DeleteHere) }
                        steps += LegacyStep.TrashHere(r.path, r)
                        done += r.path
                    } else {
                        steps += LegacyStep.MakeFolderThere(r.path)
                    }
                }
            }
        }

        // --- what only one side has ---

        /** Local items with no record: sent, linked to what Drive already holds at that path, or a clash. */
        private fun newHere() {
            for (l in i.local.sortedBy { SyncPaths.depth(it.path) }) {
                val k = SyncPaths.key(l.path)
                if (k in handled || k in recordKeys) continue
                val kind = SyncPaths.kind(l.path, l.folder)
                if (!SyncPaths.synced(kind)) continue
                // What is made in a folder kept on this device only stays here with it.
                if (localOnlyFolders.any { SyncPaths.within(l.path, it) }) continue
                val d = remoteByPath[k]?.takeIf { it.id !in claimed }
                if (d != null) {
                    claimed += d.id
                    met(l, d, kind)
                    continue
                }
                if (paused(l.path, null)) continue
                when {
                    // A sidecar goes to Drive only for the helpers in it: one holding Trash alone stays here.
                    l.folder -> if (!sidecar(l.path) || holdsSynced(l.path)) steps += LegacyStep.MakeFolderThere(l.path)
                    // A new note on screen is sent once it is left, like any other.
                    i.held(l.path) && !i.uploadDue(l.path) -> Unit
                    else -> steps += LegacyStep.Upload(l.path, null)
                }
            }
        }

        /** A local item with no record, and an item at its path on Drive that no record claims. */
        private fun met(l: LocalItem, d: RemoteItem, kind: Kind) {
            if (l.folder || d.folder) {
                if (l.folder && d.folder) steps += LegacyStep.Link(l.path, d)
                return
            }
            if (paused(l.path, d)) return
            val md5 = md5(l.path) ?: return
            when {
                md5 == d.md5 -> steps += LegacyStep.Link(l.path, d)
                kind == Kind.HELPER -> steps += LegacyStep.Merge(l.path, null, d)
                kind == Kind.TEMPLATE -> steps += if (l.modified >= d.modified) LegacyStep.Upload(l.path, null, d) else LegacyStep.Download(l.path, d, null)
                // A device joining finds the same path holding different notes: the user compares them.
                !i.settled -> steps += LegacyStep.Ask(l.path, Question.CONFLICT, null, d)
                i.held(l.path) -> Unit
                // Two new notes met at one path after both were made: the local one, the later arrival, takes the next number.
                else -> {
                    val parent = SyncPaths.parent(l.path)
                    val taken = HashSet<String>()
                    i.local.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) }.mapTo(taken) { SyncPaths.name(it.path).lowercase() }
                    i.remote.filter { SyncPaths.parent(it.path).equals(parent, ignoreCase = true) }.mapTo(taken) { SyncPaths.name(it.path).lowercase() }
                    steps += LegacyStep.Rename(l.path, SyncPaths.join(parent, SyncPaths.numbered(SyncPaths.name(l.path), taken)))
                }
            }
        }

        /** Drive items no record claims and nothing here matches: made here, or waiting to be opened. */
        private fun newThere() {
            for (d in remoteByPath.values.sortedBy { SyncPaths.depth(it.path) }) {
                if (d.id in claimed) continue
                if (SyncPaths.key(d.path) in local) continue
                val kind = SyncPaths.kind(d.path, d.folder)
                if (!SyncPaths.synced(kind)) continue
                if (paused(d.path, d)) continue
                // A folder deleted here keeps out what Drive still holds in it until that folder is settled.
                if (records.any { r -> r.folder && SyncPaths.within(d.path, r.path) && local[SyncPaths.key(r.path)] == null }) continue
                when {
                    d.folder -> steps += LegacyStep.MakeFolderHere(d.path, d)
                    kind == Kind.HELPER || kind == Kind.TEMPLATE -> steps += LegacyStep.Download(d.path, d, null)
                    i.fetchAll -> steps += LegacyStep.Download(d.path, d, null)
                    // Otherwise it waits on Drive, shown here as a note to download when opened.
                }
            }
        }

        // --- the plan ---

        private fun finish(): LegacyPlan {
            val files = i.records.count { !it.folder && !it.localOnly }.coerceAtLeast(1)
            fun tooMany(n: Int) = !i.allowMassDelete && n > MASS_DELETE_MIN && n > files * MASS_DELETE_SHARE
            var block: LegacyBlock? = null
            var blocked = 0
            if (tooMany(goneHere)) {
                block = LegacyBlock.GONE_HERE
                blocked = goneHere
                steps.removeAll { it is LegacyStep.TrashThere && !it.record.deleted }
            }
            if (tooMany(goneThere)) {
                if (block == null) {
                    block = LegacyBlock.GONE_THERE
                    blocked = goneThere
                }
                steps.removeAll { it is LegacyStep.TrashHere }
            }
            val order = steps.sortedWith(compareBy({ rank(it) }, { if (it is LegacyStep.MakeFolderHere || it is LegacyStep.MakeFolderThere) SyncPaths.depth(it.path) else 0 }))
            return LegacyPlan(order, block, blocked)
        }

        private fun rank(s: LegacyStep): Int = when (s) {
            is LegacyStep.Settle, is LegacyStep.Link, is LegacyStep.Forget -> 0
            is LegacyStep.MakeFolderHere, is LegacyStep.MakeFolderThere -> 1
            is LegacyStep.Rename -> 2
            is LegacyStep.Merge, is LegacyStep.Upload, is LegacyStep.Download -> 3
            is LegacyStep.Ask -> 4
            else -> 5
        }

        // --- comparing ---

        private fun md5(path: String): String? {
            val k = SyncPaths.key(path)
            if (k in hashes) return hashes[k]
            return i.localMd5(path).also { hashes[k] = it }
        }

        /** Whether the local file changed since the record; settles a stamp that moved alone. Null when it cannot be read. */
        private fun localChanged(r: SyncRecord, l: LocalItem): Boolean? {
            if (l.size == r.size && l.modified == r.modified) return false
            val md5 = md5(l.path) ?: return null
            if (md5 == r.md5) {
                steps += LegacyStep.Settle(r.path, r, l.size, l.modified)
                return false
            }
            return true
        }

        /** Whether [path] or a folder above it is paused on Drive. */
        private fun paused(path: String, d: RemoteItem?): Boolean =
            d?.paused == true || SyncPaths.ancestors(path).any { remoteByPath[SyncPaths.key(it)]?.paused == true }

        private fun sidecar(path: String): Boolean =
            SyncPaths.name(path) == SyncPaths.SIDECAR || SyncPaths.key(path) == SyncPaths.key("${SyncPaths.SIDECAR}/${SyncPaths.TEMPLATES}")

        private fun holdsSynced(folder: String): Boolean =
            i.local.any { !it.folder && strictlyWithin(it.path, folder) && SyncPaths.synced(SyncPaths.kind(it.path, false)) }

        private fun strictlyWithin(path: String, folder: String): Boolean =
            SyncPaths.key(path) != SyncPaths.key(folder) && SyncPaths.within(path, folder)
    }
}

/** One thing a pass does to bring a path level on both sides. */
sealed interface LegacyStep {
    val path: String

    /** A folder made on Drive, here too. */
    data class MakeFolderHere(override val path: String, val remote: RemoteItem) : LegacyStep

    /** A folder made here, on Drive too. */
    data class MakeFolderThere(override val path: String) : LegacyStep

    /** Send the local file: over [record]'s, else over [over] when that is set, else as a new one. */
    data class Upload(override val path: String, val record: SyncRecord?, val over: RemoteItem? = null) : LegacyStep

    /** Fetch Drive's copy into [path]: a new local file when [record] is null. */
    data class Download(override val path: String, val remote: RemoteItem, val record: SyncRecord?) : LegacyStep

    /** Both sides already hold the same thing: it is only recorded. */
    data class Link(override val path: String, val remote: RemoteItem) : LegacyStep

    /** The local stamp moved with the content unchanged: the record takes the new stamp. */
    data class Settle(override val path: String, val record: SyncRecord, val size: Long, val modified: Long) : LegacyStep

    /** Gone from Drive: the local copy goes to Trash. */
    data class TrashHere(override val path: String, val record: SyncRecord) : LegacyStep

    /** A helper file gone from Drive: deleted here, never put in Trash. */
    data class DeleteHere(override val path: String, val record: SyncRecord) : LegacyStep

    /** Gone here: Drive's copy goes to its trash. */
    data class TrashThere(override val path: String, val record: SyncRecord) : LegacyStep

    /** Moved or renamed on Drive: the local copy follows to [to]. */
    data class MoveHere(override val path: String, val to: String, val record: SyncRecord) : LegacyStep

    /** Moved or renamed here: Drive's copy follows from [SyncRecord.remotePath] to [path]. */
    data class MoveThere(override val path: String, val record: SyncRecord) : LegacyStep

    /** Two new notes met at one path: the local one, the later arrival, takes the numbered name [to]. */
    data class Rename(override val path: String, val to: String) : LegacyStep

    /** A Drive file that lost its path to an earlier one there takes the numbered name [to] on Drive. */
    data class RenameThere(override val path: String, val remote: RemoteItem, val to: String) : LegacyStep

    /** A question for the user, recorded on [path]'s record. */
    data class Ask(override val path: String, val question: Question, val record: SyncRecord?, val remote: RemoteItem?) : LegacyStep

    /** A helper file changed on both sides: merged entry by entry. */
    data class Merge(override val path: String, val record: SyncRecord?, val remote: RemoteItem) : LegacyStep

    /** Nothing is left of [path] on either side: its record goes. */
    data class Forget(override val path: String) : LegacyStep
}

/** Sync stopped short of deleting more than it safely may in one pass, for the user to confirm. */
enum class LegacyBlock {
    /** Many notes are missing here: Drive's copies would go to its trash. */
    GONE_HERE,

    /** Many notes are gone from Drive: the local copies would go to Trash. */
    GONE_THERE,
}

/** A pass's steps, in the order they run; [block] set when it would delete too much at once and runs nothing that deletes. */
class LegacyPlan(val steps: List<LegacyStep>, val block: LegacyBlock? = null, val blocked: Int = 0) {
    /** Whether this plan holds moves only, to be made before the rest is planned again. */
    val movesOnly: Boolean get() = steps.isNotEmpty() && steps.all { it is LegacyStep.MoveHere || it is LegacyStep.MoveThere || it is LegacyStep.RenameThere }
}
