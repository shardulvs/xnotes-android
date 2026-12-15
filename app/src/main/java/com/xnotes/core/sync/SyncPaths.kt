package com.xnotes.core.sync

import com.xnotes.core.util.DocumentKind

/**
 * Paths under the synced folder, as sync names things on both sides: '/'-separated, relative to the
 * folder the explorer browses, with no leading slash. The folder itself is "".
 */
object SyncPaths {

    /** The hidden folder beside a folder's items: colour codes there, and in the top folder the rest of the helper files. */
    const val SIDECAR = ".xnote"

    /** Inside the top folder's sidecar: Trash, which never syncs. */
    const val TRASH = "trash"

    /** Inside the top folder's sidecar: the template library. */
    const val TEMPLATES = "templates"

    /** Inside the top folder's sidecar: the ignore file, in Git's gitignore format. */
    const val IGNORE_FILE = "syncignore"
    const val IGNORE_PATH = "$SIDECAR/$IGNORE_FILE"

    /** The small files kept in a sidecar that sync with the notes and merge entry by entry. */
    val HELPER_FILES = setOf("colors.json", "color-names.json", "pins.json")

    /** What a path is to sync. */
    enum class Kind {
        /** A note, canvas or PDF, as the explorer lists them. */
        DOCUMENT,

        /** A folder mirrored as one on Drive. */
        FOLDER,

        /** A sidecar's colours, colour names or pins: merged entry by entry on a clash. */
        HELPER,

        /** A template in the library: the newer copy wins on a clash. */
        TEMPLATE,

        /** Anything else, Trash included: never synced. */
        OTHER,
    }

    fun join(parent: String, name: String): String = if (parent.isEmpty()) name else "$parent/$name"

    fun parent(path: String): String = path.substringBeforeLast('/', "")

    fun name(path: String): String = path.substringAfterLast('/')

    /** How deep [path] lies: 1 for an item in the top folder. */
    fun depth(path: String): Int = if (path.isEmpty()) 0 else path.count { it == '/' } + 1

    /** Paths compare without case: most Android storage takes Note and note for one file. */
    fun key(path: String): String = path.lowercase()

    /** Whether [path] is [folder] or lies under it. */
    fun within(path: String, folder: String): Boolean {
        if (folder.isEmpty()) return true
        val p = key(path)
        val f = key(folder)
        return p == f || p.startsWith("$f/")
    }

    /** Every folder above [path], the top-most first: "a/b/c" gives "a" and "a/b". */
    fun ancestors(path: String): List<String> {
        val out = ArrayList<String>()
        var at = parent(path)
        while (at.isNotEmpty()) {
            out.add(0, at)
            at = parent(at)
        }
        return out
    }

    /** [path] as it is after [from] moved to [to], or null when it does not lie under [from]. */
    fun moved(path: String, from: String, to: String): String? = when {
        key(path) == key(from) -> to
        within(path, from) -> to + path.substring(from.length)
        else -> null
    }

    /** What [path] is to sync; [folder] says whether it names a folder. */
    fun kind(path: String, folder: Boolean): Kind {
        if (path.isEmpty()) return Kind.OTHER
        val parts = path.split('/')
        if (parts.any { it.isEmpty() }) return Kind.OTHER
        val plain = parts.none { it.startsWith(".") }
        if (folder) {
            if (plain) return Kind.FOLDER
            val n = parts.size
            // A folder's sidecar, which holds its colour codes, and the top folder's template library.
            if (parts[n - 1] == SIDECAR && parts.dropLast(1).none { it.startsWith(".") }) return Kind.FOLDER
            if (n == 2 && parts[0] == SIDECAR && parts[1] == TEMPLATES) return Kind.FOLDER
            return Kind.OTHER
        }
        val name = parts.last()
        if (plain) return if (DocumentKind.isDocument(name)) Kind.DOCUMENT else Kind.OTHER
        val n = parts.size
        if (n >= 2 && parts[n - 2] == SIDECAR && name in HELPER_FILES && parts.dropLast(2).none { it.startsWith(".") }) return Kind.HELPER
        if (n == 3 && parts[0] == SIDECAR && parts[1] == TEMPLATES && !name.startsWith(".")) return Kind.TEMPLATE
        if (n == 2 && parts[0] == SIDECAR && name == IGNORE_FILE) return Kind.HELPER
        return Kind.OTHER
    }

    /** Whether a path of [kind] is synced at all. */
    fun synced(kind: Kind): Boolean = kind != Kind.OTHER

    /**
     * The name [name] takes when it is taken: "Name_1.xnote", then "Name_2.xnote", as new notes and
     * forks are numbered. [taken] holds the names in use, lowercased.
     */
    fun numbered(name: String, taken: Set<String>): String {
        if (name.lowercase() !in taken) return name
        val (stem, ext) = split(name)
        var n = 1
        while ("${stem}_$n$ext".lowercase() in taken) n++
        return "${stem}_$n$ext"
    }

    /** The name another device's copy of [name] is kept under: "Name (Pixel 8).xnote", numbered when that is taken too. */
    fun fromDevice(name: String, device: String, taken: Set<String>): String {
        val (stem, ext) = split(name)
        val who = device.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "other device" }
        return numbered("$stem ($who)$ext", taken)
    }

    /** A file name split before its known extension, so numbering never lands inside ".xnote". */
    private fun split(name: String): Pair<String, String> {
        DocumentKind.ofName(name)?.let { kind -> return name.dropLast(kind.suffix.length) to name.takeLast(kind.suffix.length) }
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
    }
}
