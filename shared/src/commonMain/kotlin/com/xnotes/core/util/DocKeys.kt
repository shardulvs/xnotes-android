package com.xnotes.core.util

object DocKeys {

    fun moved(key: String, from: String, to: String): String? = when {
        key == from -> to
        key.startsWith("$from/") -> to + key.substring(from.length)
        else -> null
    }

    fun chain(top: String, child: String): List<String>? {
        if (!within(child, top)) return null
        val ids = ArrayList<String>()
        var id = child
        while (true) {
            ids.add(0, id)
            if (id == top) return ids
            id = id.substringBeforeLast('/', top)
        }
    }

    fun within(key: String, of: String): Boolean = key == of || key.startsWith("$of/")

    fun inferCreated(firstSeen: Long?, modified: Long?): Long? =
        listOfNotNull(firstSeen?.takeIf { it > 0 }, modified?.takeIf { it > 0 }).minOrNull()
}
