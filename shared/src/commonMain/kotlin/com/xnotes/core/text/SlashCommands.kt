package com.xnotes.core.text

import com.xnotes.core.history.Command

object SlashCommands {

    enum class Kind { HEADING, BODY, BULLET, ORDERED, TODO, QUOTE, CALLOUT, CODE, TABLE, PAGE_BREAK, SIZE, COLOR, MATH, DATE, TIME }

    class Entry(
        val kind: Kind,
        val id: String,
        val keys: List<String>,
        val level: Int = 0,
        val needsArg: Boolean = false,
        val markdown: String? = null,
        val param: String? = null,
        val longArg: Boolean = false,
    )

    class Query(val para: Int, val slash: Int, val text: String) {
        val word: String get() = text.substringBefore(' ')

        val arg: String get() = text.substringAfter(' ', "").trim()

        val hasArg: Boolean get() = ' ' in text

        val range: FlowRange get() = FlowRange(FlowPos(para, slash), FlowPos(para, slash + 1 + text.length))
    }

    const val MAX_QUERY = 24

    const val MAX_ARG = 160

    private val ENTRIES: List<Entry> = buildList {
        for (n in 1..Paragraph.MAX_HEADING) {
            add(Entry(Kind.HEADING, "h$n", listOf("h$n", "heading$n"), level = n, markdown = "#".repeat(n)))
        }
        add(Entry(Kind.BODY, "body", listOf("body", "text", "paragraph")))
        add(Entry(Kind.BULLET, "bullet", listOf("bullet", "list", "ul"), markdown = "-"))
        add(Entry(Kind.ORDERED, "number", listOf("number", "ordered", "ol"), markdown = "1."))
        add(Entry(Kind.TODO, "todo", listOf("todo", "task", "check"), markdown = "[]"))
        add(Entry(Kind.QUOTE, "quote", listOf("quote", "blockquote"), markdown = ">"))
        // A callout's level is its kind's ordinal.
        for (kind in CalloutKind.entries) {
            add(Entry(Kind.CALLOUT, kind.id, listOf(kind.id, "callout${kind.id}"), level = kind.ordinal, markdown = "[!${kind.id}]"))
        }
        add(Entry(Kind.CODE, "code", listOf("code", "pre"), markdown = "```", param = "LANG"))
        add(Entry(Kind.TABLE, "table", listOf("table", "grid"), param = "ROWSxCOLS"))
        add(Entry(Kind.PAGE_BREAK, "pagebreak", listOf("pagebreak", "newpage", "break")))
        add(Entry(Kind.SIZE, "size", listOf("size", "fontsize", "pt"), needsArg = true, param = "NUMBER"))
        add(Entry(Kind.COLOR, "color", listOf("color", "colour"), needsArg = true, param = "NAME"))
        add(Entry(
            Kind.MATH, "equation", listOf("equation", "math", "latex", "eq"),
            needsArg = true, markdown = "$", param = "LATEX", longArg = true,
        ))
        add(Entry(Kind.DATE, "date", listOf("date", "today")))
        add(Entry(Kind.TIME, "time", listOf("time", "now")))
    }

    fun entries(): List<Entry> = ENTRIES

    fun queryAt(flow: TextFlow, pos: FlowPos): Query? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        if (para.codeLang != null) return null
        val text = para.plainText()
        if (pos.offset > text.length) return null
        val before = text.take(pos.offset)
        val slash = before.lastIndexOf('/')
        if (slash < 0) return null
        if (slash > 0 && !before[slash - 1].isWhitespace()) return null
        val typed = before.substring(slash + 1)
        if (typed.substringBefore(' ').length > MAX_QUERY) return null
        val q = Query(pos.para, slash, typed)
        val cands = candidates(q)
        if (cands.isEmpty()) return null
        val limit = if (cands.any { it.longArg }) MAX_QUERY + MAX_ARG else MAX_QUERY
        return if (typed.length > limit) null else q
    }

    fun candidates(q: Query): List<Entry> {
        val word = q.word.lowercase()
        if (q.hasArg) return ENTRIES.filter { e -> e.keys.any { it == word } }
        if (word.isEmpty()) return ENTRIES
        return ENTRIES.filter { e -> e.keys.any { it.startsWith(word) } }
    }

    fun ready(q: Query, entry: Entry): Boolean = !entry.needsArg || q.arg.isNotEmpty()

    fun escapeAt(flow: TextFlow, pos: FlowPos): Int? {
        val para = flow.paragraphs.getOrNull(pos.para) ?: return null
        if (para.codeLang != null) return null
        val text = para.plainText()
        if (pos.offset < 2 || pos.offset > text.length) return null
        if (text[pos.offset - 1] != '/' || text[pos.offset - 2] != '/') return null
        if (pos.offset >= 3 && !text[pos.offset - 3].isWhitespace()) return null
        return pos.offset - 1
    }

    fun strip(flow: TextFlow, q: Query): Pair<Command?, FlowPos> =
        FlowEditor(flow).deleteRange(q.range).first to FlowPos(q.para, q.slash)

    fun replace(flow: TextFlow, q: Query, text: String): Pair<Command?, FlowPos> =
        FlowEditor(flow).replaceRange(q.range, text, null)
}
