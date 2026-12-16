package com.xnotes.core.sync

import com.xnotes.core.sync.SyncPaths.Kind

/** What one pass is planned from. */
class PlanInputs(
    val records: Collection<SyncRecord>,
    val local: Collection<LocalItem>,
    val remote: Collection<RemoteItem>,
    /** The ignore file, as this pass reads it. */
    val ignore: SyncIgnore = SyncIgnore(""),
    /** The MD5 of the local file at a path, read when asked for; null when it cannot be read. */
    val localMd5: (String) -> String? = { null },
    /** Whether the file at a path is open, being saved or exported, or in a request of the user's. */
    val held: (String) -> Boolean = { false },
    /** Whether a held file has been edited long enough to be sent while still open. */
    val uploadDue: (String) -> Boolean = { false },
    /** Whether a path lies in a local folder that could not be read, so what is missing there is not known to be gone. */
    val unread: (String) -> Boolean = { false },
    /** Whether this device is joining: two different notes at one path are a question, not a clash. */
    val joining: Boolean = false,
    /** Download new notes as they appear, rather than when they are opened. */
    val fetchAll: Boolean = false,
    /** When set, only these paths (by key) are planned: the ignore file before the rest, or one note. */
    val only: Set<String>? = null,
)

/**
 * Plans a pass the way Git merges, one path at a time: what this device holds and what Drive holds
 * at a path are each compared with the record of what the two last agreed on, and only the side
 * that changed since is acted on. Section 3 of `svs_doc/sync-plan.md` is the table it follows.
 *
 * A rename is a delete and a new note, except where content shows the two are one file: a note
 * gone from one path and the same bytes appearing at another in the same pass are moved instead.
 * Moves are planned first and applied to the working state, so the rest of the table sees every
 * path as the moves leave it, and the steps run in that order.
 */
object Planner {

    fun plan(i: PlanInputs): Plan = Pass(i).run()

    /** Whether Drive's copy [d] changed since [r]: by content, or by revision where there is no MD5 to compare. */
    fun remoteChanged(r: SyncRecord, d: RemoteItem): Boolean =
        if (r.md5.isNotEmpty() && d.md5.isNotEmpty()) d.md5 != r.md5 else d.revision != r.revision

    private fun key(path: String) = SyncPaths.key(path)

    private class Pass(private val i: PlanInputs) {
        private val steps = ArrayList<Step>()
        private val waits = ArrayList<Wait>()
        private val cloudOnly = ArrayList<RemoteItem>()
        private val ignored = ArrayList<String>()

        // The working state by key, which the moves rewrite. Files only: folders are not records.
        private val records = HashMap<String, SyncRecord>()
        private val local = HashMap<String, LocalItem>()
        private val remote = HashMap<String, RemoteItem>()
        private val localFolders = ArrayList<LocalItem>()
        private val remoteFolders = ArrayList<RemoteItem>()

        /** Later Drive files at a path an earlier one holds. */
        private val duplicates = ArrayList<RemoteItem>()

        /** Where each local file is on disk until the moves run, by the key it is planned at. */
        private val readAt = HashMap<String, String>()
        private val hashes = HashMap<String, String?>()

        /** Paths left as they are this pass: a rename waiting on an open note. */
        private val frozen = HashSet<String>()

        /** Names given this pass, so two numbered names never meet. */
        private val chosen = HashSet<String>()

        fun run(): Plan {
            load()
            duplicates()
            renames()
            val keys = HashSet<String>().apply {
                addAll(records.keys)
                addAll(local.keys)
                addAll(remote.keys)
            }
            for (k in keys.sortedWith(compareBy({ SyncPaths.depth(it) }, { it }))) decide(k)
            if (i.only == null) folders()
            return Plan(order(), waits, cloudOnly.sortedBy { key(it.path) }, ignored.sortedBy { key(it) })
        }

        private fun wanted(path: String) = i.only == null || key(path) in i.only

        private fun load() {
            for (r in i.records) {
                if (!wanted(r.path)) continue
                records[key(r.path)] = r
                if (r.drops.isNotEmpty()) steps += Step.DropRevision(r.path, r)
            }
            for (l in i.local) {
                if (!wanted(l.path)) continue
                if (l.folder) {
                    localFolders += l
                } else {
                    local[key(l.path)] = l
                    readAt[key(l.path)] = l.path
                }
            }
            for (d in i.remote.sortedWith(compareBy({ it.created }, { it.id }))) {
                if (!wanted(d.path)) continue
                when {
                    d.folder -> remoteFolders += d
                    key(d.path) in remote -> duplicates += d
                    else -> remote[key(d.path)] = d
                }
            }
        }

        // --- two Drive files at one path ---

        /**
         * The earliest file keeps the path; a later one with the same content goes, and a note with
         * other content takes the next number. A helper cannot be numbered: the device that sent the
         * later one merges its copy into the earliest and deletes its own, and others wait for it.
         */
        private fun duplicates() {
            for (d in duplicates) {
                val k = key(d.path)
                val first = remote[k] ?: continue
                val kind = SyncPaths.kind(d.path, false)
                if (!SyncPaths.synced(kind) || ignore(d.path)) continue
                if (d.md5.isNotEmpty() && d.md5 == first.md5) {
                    steps += Step.DeleteThere(d.path, d)
                    continue
                }
                val own = records[k]?.takeIf { it.id == d.id }
                val l = local[k]
                if (kind == Kind.HELPER || kind == Kind.TEMPLATE) {
                    if (own != null && l != null) {
                        // Without the record, the table meets the earliest as a helper added on both sides.
                        records.remove(k)
                        steps += Step.DeleteThere(d.path, d)
                    }
                    continue
                }
                // This device sent the later note: its own copy takes the number with it.
                if (own != null && l != null && i.held(d.path)) {
                    frozen += k
                    continue
                }
                val to = numbered(d.path)
                val follow = own != null && l != null
                steps += Step.RenameThere(to, d.path, d, follow)
                remote[key(to)] = d.copy(path = to)
                if (follow) {
                    records.remove(k)
                    records[key(to)] = own!!.copy(path = to)
                    moveLocal(k, to)
                }
            }
        }

        // --- renames, by content ---

        private fun renames() {
            renamedHere()
            renamedThere()
        }

        /** A note gone from a path here and its bytes at a new path: Drive's file moves with it. */
        private fun renamedHere() {
            val appeared = local.values.filter { key(it.path) !in records && key(it.path) !in remote && movable(it.path) }
            if (appeared.isEmpty()) return
            val claimed = HashSet<String>()
            for (r in records.values.sortedBy { key(it.path) }) {
                val k = key(r.path)
                if (k in local || r.question != null || r.md5.isEmpty() || !movable(r.path) || i.unread(r.path)) continue
                val d = remote[k] ?: continue
                // Only a file of the same size is read, and only then.
                val l = appeared.filter { it.size == r.size && key(it.path) !in claimed }
                    .sortedWith(closest(r.path))
                    .firstOrNull { md5(it.path) == r.md5 } ?: continue
                claimed += key(l.path)
                steps += Step.MoveThere(l.path, r.path, d)
                records.remove(k)
                records[key(l.path)] = r.copy(path = l.path)
                remote.remove(k)
                remote[key(l.path)] = d.copy(path = l.path)
            }
        }

        /** A note gone from a path on Drive and its bytes at a new path there: the local file moves with it. */
        private fun renamedThere() {
            val appeared = remote.values.filter { key(it.path) !in records && key(it.path) !in local && it.md5.isNotEmpty() && movable(it.path) }
            if (appeared.isEmpty()) return
            val claimed = HashSet<String>()
            for (r in records.values.sortedBy { key(it.path) }.toList()) {
                val k = key(r.path)
                if (k in remote || k in frozen || r.question != null || r.md5.isEmpty() || !movable(r.path)) continue
                val l = local[k] ?: continue
                val d = appeared.filter { it.md5 == r.md5 && key(it.path) !in claimed && key(it.path) !in frozen && !i.unread(it.path) }
                    .sortedWith(closest(r.path))
                    .firstOrNull() ?: continue
                claimed += key(d.path)
                if (i.held(r.path)) {
                    // An open note is renamed once it is left; until then neither path moves.
                    frozen += k
                    frozen += key(d.path)
                    waits += Wait(r.path, up = false)
                    continue
                }
                steps += Step.MoveHere(d.path, r.path, d)
                records.remove(k)
                records[key(d.path)] = r.copy(path = d.path)
                moveLocal(k, d.path)
            }
        }

        private fun moveLocal(from: String, to: String) {
            val l = local.remove(from) ?: return
            local[key(to)] = l.copy(path = to)
            readAt[key(to)] = readAt.remove(from) ?: l.path
        }

        /** Whether a note at [path] can be matched as a rename: a document, helper or template that syncs. */
        private fun movable(path: String): Boolean {
            if (key(path) == key(SyncPaths.IGNORE_PATH)) return false
            return SyncPaths.synced(SyncPaths.kind(path, false)) && !ignore(path)
        }

        /** Candidates for a rename of [path], likeliest first: the same name, then the same folder, then by path. */
        private fun closest(path: String): Comparator<Any> {
            val name = SyncPaths.name(path).lowercase()
            val parent = key(SyncPaths.parent(path))
            fun pathOf(x: Any) = if (x is LocalItem) x.path else (x as RemoteItem).path
            return compareBy(
                { if (SyncPaths.name(pathOf(it)).lowercase() == name) 0 else 1 },
                { if (key(SyncPaths.parent(pathOf(it))) == parent) 0 else 1 },
                { key(pathOf(it)) },
            )
        }

        // --- the table ---

        private fun decide(k: String) {
            if (k in frozen) return
            val r = records[k]
            val l = local[k]
            val d = remote[k]
            val path = l?.path ?: r?.path ?: d?.path ?: return
            val kind = SyncPaths.kind(path, false)
            if (!SyncPaths.synced(kind)) {
                if (r != null) steps += Step.Forget(r.path)
                return
            }
            if (ignore(path)) {
                if (l != null && kind == Kind.DOCUMENT) ignored += path
                // A synced note that is ignored now leaves Drive; every device keeps its own copy. The record goes with Drive's file.
                if (r != null) steps += if (d != null) Step.DeleteThere(path, d) else Step.Forget(r.path)
                else if (d != null && kind == Kind.DOCUMENT) takeOff(path, l, d)
                return
            }
            // Missing here in a folder that could not be read: not known to be gone.
            val unknown = l == null && i.unread(path)
            if (r?.question != null) {
                if (l == null && d == null && !unknown) steps += Step.Forget(r.path)
                return
            }
            if (unknown) return
            if (kind == Kind.HELPER || kind == Kind.TEMPLATE) helper(path, r, l, d, kind == Kind.TEMPLATE) else document(path, r, l, d)
        }

        private fun document(p: String, r: SyncRecord?, l: LocalItem?, d: RemoteItem?) {
            when {
                r == null && l == null -> newThere(p, d!!)
                r == null && d == null -> newHere(p, l!!)
                r == null -> met(p, l!!, d!!)
                l == null && d == null -> steps += Step.Forget(r.path)
                l == null -> if (remoteChanged(r, d!!)) ask(p, Question.EDITED_THERE, r, d) else steps += Step.DeleteThere(p, d)
                d == null -> goneThere(p, r, l)
                else -> both(p, r, l, d)
            }
        }

        /** Ignored on Drive but never synced here: Drive's copy comes here first, so leaving Drive loses nothing. */
        private fun takeOff(p: String, l: LocalItem?, d: RemoteItem) {
            if (l != null) {
                if (i.held(p)) return
                val md5 = md5(p) ?: return
                if (md5 != d.md5) {
                    steps += Step.Rename(numbered(p), p)
                    steps += Step.Download(p, d)
                }
            } else {
                steps += Step.Download(p, d)
            }
            steps += Step.DeleteThere(p, d)
        }

        /** Added here only: sent, unless it is open. */
        private fun newHere(p: String, l: LocalItem) {
            if (i.held(p) && !i.uploadDue(p)) waits += Wait(p, up = true) else steps += Step.Upload(p, null)
        }

        /** Added on Drive only: fetched, or with downloads on opening, shown dimmed until it is opened. */
        private fun newThere(p: String, d: RemoteItem) {
            if (i.fetchAll && !i.held(p)) steps += Step.Download(p, d) else cloudOnly += d
        }

        /** Added on both sides: one note when the bytes agree, else a question while joining, else the local one is numbered. */
        private fun met(p: String, l: LocalItem, d: RemoteItem) {
            if (i.held(p)) {
                waits += Wait(p, up = true)
                return
            }
            val md5 = md5(p) ?: return
            when {
                md5 == d.md5 -> steps += Step.Link(p, d, l)
                i.joining -> ask(p, Question.CONFLICT, null, d)
                else -> {
                    val to = numbered(p)
                    steps += Step.Rename(to, p)
                    steps += Step.Upload(to, null)
                    newThere(p, d)
                }
            }
        }

        /** Gone from Drive, still here: the local copy follows to Trash, unless it changed since. */
        private fun goneThere(p: String, r: SyncRecord, l: LocalItem) {
            val held = i.held(p)
            val changed = (if (held) moved(r, l) else localChanged(r, l)) ?: return
            when {
                changed -> ask(p, Question.DELETED_THERE, r, null)
                held -> waits += Wait(p, up = false)
                else -> steps += Step.TrashHere(p)
            }
        }

        private fun both(p: String, r: SyncRecord, l: LocalItem, d: RemoteItem) {
            val there = remoteChanged(r, d)
            val held = i.held(p)
            val due = held && i.uploadDue(p)
            // An open note is never read here: a stamp that moved is taken as a change.
            val here = (if (held) moved(r, l) else localChanged(r, l)) ?: return
            when {
                !here && !there -> relink(p, r, l, d)
                !there -> if (!held || due) steps += Step.Upload(p, d) else waits += Wait(p, up = true)
                !here -> if (!held) steps += Step.Download(p, d) else waits += Wait(p, up = false)
                !held && md5(p) == d.md5 -> steps += Step.Link(p, d, l)
                else -> ask(p, Question.CONFLICT, r, d)
            }
        }

        /** Level, but Drive's file or revision is not the one recorded, with the same bytes: the record follows. */
        private fun relink(p: String, r: SyncRecord, l: LocalItem, d: RemoteItem) {
            if (d.id != r.id || d.revision != r.revision) steps += Step.Link(p, d, l)
        }

        /** Colours, colour names, pins and the ignore file merge entry by entry; a template takes the newer copy. */
        private fun helper(p: String, r: SyncRecord?, l: LocalItem?, d: RemoteItem?, template: Boolean) {
            fun clash(l: LocalItem, d: RemoteItem, base: String?): Step {
                val mineNewer = l.modified >= d.modified
                return if (template) (if (mineNewer) Step.Upload(p, d) else Step.Download(p, d)) else Step.Merge(p, d, base, mineNewer)
            }
            if (r == null) {
                when {
                    l == null -> steps += Step.Download(p, d!!)
                    d == null -> steps += Step.Upload(p, null)
                    else -> {
                        val md5 = md5(p) ?: return
                        steps += if (md5 == d.md5) Step.Link(p, d, l) else clash(l, d, null)
                    }
                }
                return
            }
            when {
                l == null && d == null -> steps += Step.Forget(r.path)
                // Deleted on one side and changed on the other: the change wins, with no question.
                l == null -> steps += if (remoteChanged(r, d!!)) Step.Download(p, d) else Step.DeleteThere(p, d)
                d == null -> {
                    val changed = localChanged(r, l) ?: return
                    steps += if (changed) Step.Upload(p, null) else Step.DeleteHere(p)
                }
                else -> {
                    val there = remoteChanged(r, d)
                    val here = localChanged(r, l) ?: return
                    when {
                        !here && !there -> relink(p, r, l, d)
                        !there -> steps += Step.Upload(p, d)
                        !here -> steps += Step.Download(p, d)
                        md5(p) == d.md5 -> steps += Step.Link(p, d, l)
                        else -> steps += clash(l, d, r.base)
                    }
                }
            }
        }

        private fun ask(p: String, q: Question, r: SyncRecord?, d: RemoteItem?) {
            steps += Step.Ask(p, q, r, d)
        }

        // --- folders ---

        /**
         * Folders this pass leaves empty go, on the side it empties them: a local folder whose notes
         * all went to Trash goes there whole, one whose notes moved away is deleted; a Drive folder
         * is deleted. A folder that was empty before the pass is left alone.
         */
        private fun folders() {
            val localBefore = i.local.filter { !it.folder }.map { it.path }
            val remoteBefore = i.remote.filter { !it.folder }.map { it.path }
            val localGone = HashSet<String>()
            val localCame = ArrayList<String>()
            val trashed = HashSet<String>()
            val remoteGone = HashSet<String>()
            val remoteCame = ArrayList<String>()
            for (s in steps) {
                when (s) {
                    is Step.TrashHere, is Step.DeleteHere -> {
                        localGone += key(s.path)
                        trashed += key(s.path)
                    }
                    is Step.MoveHere -> {
                        localGone += key(s.from)
                        localCame += s.path
                    }
                    is Step.Rename -> {
                        localGone += key(s.from)
                        localCame += s.path
                    }
                    is Step.RenameThere -> {
                        remoteGone += s.remote.id
                        remoteCame += s.path
                        if (s.follow) {
                            localGone += key(s.from)
                            localCame += s.path
                        }
                    }
                    is Step.Download -> localCame += s.path
                    is Step.DeleteThere -> remoteGone += s.remote.id
                    is Step.MoveThere -> {
                        remoteGone += s.remote.id
                        remoteCame += s.path
                    }
                    is Step.Upload -> if (s.over == null) remoteCame += s.path
                    else -> Unit
                }
            }
            val localAfter = localBefore.filter { key(it) !in localGone } + localCame
            val remoteAfter = i.remote.filter { !it.folder && it.id !in remoteGone }.map { it.path } + remoteCame

            // Local: only plain folders, never a sidecar, and never one where something waits.
            val emptiedHere = localFolders.map { it.path }
                .filter { f -> plain(f) && localBefore.any { strictly(it, f) } && localAfter.none { strictly(it, f) } && quiet(f) }
            val tops = emptiedHere.filter { f -> emptiedHere.none { o -> o != f && strictly(f, o) } }
            val whole = HashSet<String>()
            for (f in tops) {
                // Every note in it went to Trash: the folder goes there as one, as the explorer would send it.
                if (localBefore.filter { strictly(it, f) }.all { key(it) in trashed }) whole += key(f)
            }
            if (whole.isNotEmpty()) {
                steps.removeAll { (it is Step.TrashHere || it is Step.DeleteHere) && whole.any { w -> strictly(it.path, w) } }
                for (f in tops) if (key(f) in whole) steps += Step.TrashHere(f, folder = true)
            }
            for (f in emptiedHere) {
                if (whole.any { w -> key(f) == w || strictly(f, w) }) continue
                steps += Step.RemoveFolderHere(f)
            }

            for (g in remoteFolders) {
                if (remoteBefore.any { strictly(it, g.path) } && remoteAfter.none { strictly(it, g.path) }) steps += Step.RemoveFolderThere(g.path, g)
            }
        }

        /** A folder the user sees, not a sidecar or anything inside one. */
        private fun plain(path: String) = path.isNotEmpty() && path.split('/').none { it.startsWith(".") }

        /** Nothing in [folder] waits, is held or asks: it is left as it is. */
        private fun quiet(folder: String): Boolean =
            waits.none { strictly(it.path, folder) } && frozen.none { strictly(it, folder) } &&
                records.values.none { it.question != null && strictly(it.path, folder) } &&
                local.values.none { strictly(it.path, folder) && i.held(it.path) } && !i.unread(folder)

        private fun strictly(path: String, folder: String) = key(path) != key(folder) && SyncPaths.within(path, folder)

        // --- order ---

        private fun order(): List<Step> = steps.withIndex().sortedWith(
            compareBy(
                { rank(it.value) },
                { if (it.value is Step.RemoveFolderHere || it.value is Step.RemoveFolderThere) -SyncPaths.depth(it.value.path) else 0 },
                { it.index },
            ),
        ).map { it.value }

        /** Moves first, as the rest is planned on them; then bookkeeping, transfers, questions, and deletes last of all. */
        private fun rank(s: Step): Int = when (s) {
            is Step.MoveThere, is Step.MoveHere, is Step.Rename, is Step.RenameThere -> 0
            is Step.Link, is Step.Settle, is Step.Forget -> 1
            is Step.Upload, is Step.Download, is Step.Merge -> 2
            is Step.Ask -> 3
            is Step.DeleteThere, is Step.TrashHere, is Step.DeleteHere -> 4
            is Step.RemoveFolderHere, is Step.RemoveFolderThere -> 5
            is Step.DropRevision -> 6
        }

        // --- comparing ---

        private fun ignore(path: String) = !i.ignore.empty && i.ignore.ignored(path, false)

        private fun md5(path: String): String? {
            val at = readAt[key(path)] ?: path
            val k = key(at)
            if (k in hashes) return hashes[k]
            return i.localMd5(at).also { hashes[k] = it }
        }

        /** Whether the local stamp moved since [r]: what an open note, never read, is judged by. */
        private fun moved(r: SyncRecord, l: LocalItem): Boolean = l.size != r.size || l.modified != r.modified

        /** Whether the local file changed since [r]; a stamp that moved alone is settled. Null when it cannot be read. */
        private fun localChanged(r: SyncRecord, l: LocalItem): Boolean? {
            if (!moved(r, l)) return false
            val md5 = md5(l.path) ?: return null
            if (md5 == r.md5) {
                steps += Step.Settle(l.path, r.copy(path = l.path), l.size, l.modified)
                return false
            }
            return true
        }

        /** [path] renamed to the next free number in its folder, on both sides. */
        private fun numbered(path: String): String {
            val parent = SyncPaths.parent(path)
            val pk = key(parent)
            val taken = HashSet<String>()
            fun take(p: String) {
                if (key(SyncPaths.parent(p)) == pk) taken += SyncPaths.name(p).lowercase()
            }
            for (x in local.values) take(x.path)
            for (x in localFolders) take(x.path)
            for (x in remote.values) take(x.path)
            for (x in remoteFolders) take(x.path)
            for (x in duplicates) take(x.path)
            for (x in chosen) take(x)
            val to = SyncPaths.join(parent, SyncPaths.numbered(SyncPaths.name(path), taken))
            chosen += to
            return to
        }
    }
}
