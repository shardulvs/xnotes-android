package com.xnotes.zotero

private val unsafeNameChars = Regex("""[/\\:*?"<>|\p{Cc} ]+""")

private fun String.takeUtf8(maxBytes: Int): String {
    var bytes = 0
    var end = 0
    while (end < length) {
        val cp = codePointAt(end)
        val size = when { cp < 0x80 -> 1; cp < 0x800 -> 2; cp < 0x10000 -> 3; else -> 4 }
        if (bytes + size > maxBytes) break
        bytes += size
        end += Character.charCount(cp)
    }
    return substring(0, end)
}

private fun cleanName(raw: String, maxBytes: Int): String {
    fun tidy(s: String) = s.trim().trim('.').trim()
    return tidy(tidy(raw.replace(unsafeNameChars, " ")).takeUtf8(maxBytes))
}

const val ZOTERO_NOTE_NAME_BYTES = 180

const val ZOTERO_FOLDER_NAME_BYTES = 120

const val ZOTERO_MAX_DEPTH = 8

fun zoteroNoteName(item: ZoteroItem, fallback: String): String =
    cleanName(item.title, ZOTERO_NOTE_NAME_BYTES).ifBlank { fallback }

fun zoteroFolderName(name: String, fallback: String): String =
    cleanName(name, ZOTERO_FOLDER_NAME_BYTES).ifBlank { fallback }

fun zoteroFolderPath(library: ZoteroLibrary, collections: List<ZoteroCollection>, item: ZoteroItem, openedFrom: String?): List<String> {
    val byKey = collections.associateBy { it.key }
    fun chain(key: String): List<String> {
        val names = ArrayList<String>()
        val seen = HashSet<String>()
        var at = byKey[key]
        while (at != null && seen.add(at.key)) {
            names += zoteroFolderName(at.name, "collection_${at.key}")
            at = at.parentKey?.let(byKey::get)
        }
        names.reverse()
        return if (names.size <= ZOTERO_MAX_DEPTH) names else names.take(ZOTERO_MAX_DEPTH - 1) + names.last()
    }
    val root = if (library.group) listOf(zoteroFolderName(library.name, "group_${library.id}")) else emptyList()
    val target = openedFrom?.takeIf(byKey::containsKey)
        ?: item.collections.filter(byKey::containsKey).distinct()
            .minWithOrNull(compareBy<String>({ chain(it).joinToString("/") }, { it }))
    return root + (target?.let(::chain) ?: emptyList())
}
