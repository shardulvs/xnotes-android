package com.xnotes.core.text

import com.xnotes.core.util.codePointText

class DeadKeyLatch(private val combine: (accent: Int, ch: Int) -> Int) {

    private var pending = 0

    val armed: Boolean get() = pending != 0

    fun clear() {
        pending = 0
    }

    fun accept(unicodeChar: Int): String? {
        if (unicodeChar and COMBINING_ACCENT != 0) return arm(unicodeChar and COMBINING_ACCENT_MASK)
        val accent = pending
        pending = 0
        val typed = text(unicodeChar) ?: return null
        if (accent == 0) return typed
        val composed = text(combine(accent, unicodeChar))
        // An accent the next character cannot take stands on its own, ahead of it.
        return composed ?: (text(accent).orEmpty() + typed)
    }

    private fun arm(accent: Int): String? {
        val previous = pending
        pending = accent
        if (previous == 0) return null
        // Two accents in a row: either they resolve together, or the first stands alone.
        val composed = text(combine(previous, accent))
        if (composed != null) pending = 0
        return composed ?: text(previous)
    }

    private fun text(codePoint: Int): String? =
        if (codePoint > 0 && codePoint <= 0x10ffff) codePointText(codePoint) else null

    private companion object {
        const val COMBINING_ACCENT = Int.MIN_VALUE // KeyCharacterMap.COMBINING_ACCENT, 0x80000000
        const val COMBINING_ACCENT_MASK = Int.MAX_VALUE // KeyCharacterMap.COMBINING_ACCENT_MASK
    }
}
