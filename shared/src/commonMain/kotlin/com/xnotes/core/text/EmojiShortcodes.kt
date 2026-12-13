package com.xnotes.core.text

import com.xnotes.core.history.Command

object EmojiShortcodes {

    private val table: List<Pair<String, String>> by lazy { load() }
    private val byName: Map<String, String> by lazy { table.toMap() }

    private val SHORTCODE = Regex("(?<![A-Za-z0-9]):([a-z0-9_+-]+):(?![A-Za-z0-9])")
    private val TYPED = Regex("(?<![A-Za-z0-9]):([a-z0-9_+-]+):$")
    private val NAME_CHARS = Regex("[a-z0-9_+-]+")

    const val MIN_QUERY = 2

    fun emoji(name: String): String? = byName[name]

    fun complete(prefix: String, limit: Int = MAX_SUGGESTIONS): List<Pair<String, String>> {
        if (prefix.isEmpty()) return emptyList()
        return table.withIndex()
            .filter { it.value.first.startsWith(prefix) }
            .sortedWith(compareBy({ it.value.first != prefix }, { it.value.first.length }, { it.index }))
            .take(limit)
            .map { it.value }
    }

    fun replaceAll(text: String): String =
        if (':' !in text) text else SHORTCODE.replace(text) { m -> byName[m.groupValues[1]] ?: m.value }

    fun closedAt(before: String): Pair<Int, String>? {
        val m = TYPED.find(before) ?: return null
        return m.range.first to (byName[m.groupValues[1]] ?: return null)
    }

    class Query(val para: Int, val colon: Int, val text: String) {
        val range: FlowRange get() = FlowRange(FlowPos(para, colon), FlowPos(para, colon + 1 + text.length))
    }

    fun queryAt(flow: TextFlow, pos: FlowPos): Query? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        if (para.codeLang != null) return null
        val text = para.plainText()
        if (pos.offset > text.length) return null
        val before = text.take(pos.offset)
        val colon = before.lastIndexOf(':')
        if (colon < 0 || (colon > 0 && !before[colon - 1].isWhitespace() && before[colon - 1] !in OPENERS)) return null
        val typed = before.substring(colon + 1)
        if (typed.length < MIN_QUERY || !NAME_CHARS.matches(typed)) return null
        val style = FlowEditor(flow).charStyleAt(FlowPos(pos.para, colon + 1))
        if (style.code || style.math) return null
        return Query(pos.para, colon, typed).takeIf { complete(typed, 1).isNotEmpty() }
    }

    fun replace(flow: TextFlow, q: Query, emoji: String): Pair<Command?, FlowPos> =
        FlowEditor(flow).replaceRange(q.range, emoji, null)

    private const val MAX_SUGGESTIONS = 8

    private const val OPENERS = "([{\"'"

    private fun load(): List<Pair<String, String>> {
        return emojiAliases.lineSequence().let { lines ->
            lines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else line.substring(0, tab) to line.substring(tab + 1)
            }.toList()
        }
    }
}
