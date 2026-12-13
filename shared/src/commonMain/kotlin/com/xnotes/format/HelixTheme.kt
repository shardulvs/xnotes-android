package com.xnotes.format

import com.xnotes.core.model.Rgba
import com.xnotes.core.text.HighlightTheme

object HelixTheme {

    private val SLOTS: Map<String, List<String>> = mapOf(
        "keyword" to listOf("keyword"),
        "function" to listOf("function"),
        "type" to listOf("type"),
        "string" to listOf("string"),
        "escape" to listOf("constant.character.escape", "escape", "string.special"),
        "number" to listOf("constant.numeric", "number"),
        "constant" to listOf("constant"),
        "comment" to listOf("comment"),
        "operator" to listOf("operator"),
        "property" to listOf("variable.other.member", "property"),
        "variable" to listOf("variable"),
        "punctuation" to listOf("punctuation"),
        "tag" to listOf("tag"),
        "diff.plus" to listOf("diff.plus"),
        "diff.minus" to listOf("diff.minus"),
        "diff.delta" to listOf("diff.delta"),
    )

    private const val MIN_SLOTS = 4

    fun parse(text: String): HighlightTheme? {
        val palette = HashMap<String, String>()
        val fg = HashMap<String, String>()
        val bg = HashMap<String, String>()
        var section = ""

        for (raw in text.lines()) {
            val line = stripComment(raw).trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[")) {
                section = line.trim('[', ']').trim().trim('"')
                continue
            }
            val eq = indexOfTopLevel(line, '=') ?: continue
            val key = line.substring(0, eq).trim().trim('"')
            val value = line.substring(eq + 1).trim()
            if (key.isEmpty() || value.isEmpty()) continue
            if (section == "palette") {
                unquote(value)?.let { palette[key] = it }
            } else if (section.isEmpty()) {
                when {
                    value.startsWith("{") -> {
                        tableEntry(value, "fg")?.let { fg[key] = it }
                        tableEntry(value, "bg")?.let { bg[key] = it }
                    }
                    else -> unquote(value)?.let { fg[key] = it }
                }
            }
        }

        fun resolve(raw: String?): Rgba? = hex(raw?.let { palette[it] ?: it })
        fun lookup(map: Map<String, String>, scope: String): Rgba? =
            resolve(map[scope])
                ?: map.keys.filter { it.startsWith("$scope.") }.sorted().firstNotNullOfOrNull { resolve(map[it]) }

        val colors = HashMap<String, Rgba>()
        for ((slot, candidates) in SLOTS) {
            val color = candidates.firstNotNullOfOrNull { lookup(fg, it) } ?: continue
            colors[slot] = color
        }
        if (colors.size < MIN_SLOTS) return null
        return HighlightTheme(colors, background = lookup(bg, "ui.background"))
    }

    private fun stripComment(line: String): String {
        var inString = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inString = !inString
                '#' -> if (!inString) return line.substring(0, i)
            }
        }
        return line
    }

    private fun indexOfTopLevel(line: String, ch: Char): Int? {
        var inString = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> inString = !inString
                ch -> if (!inString) return i
            }
        }
        return null
    }

    private fun unquote(value: String): String? {
        val v = value.trim()
        return if (v.length >= 2 && v.startsWith("\"") && v.endsWith("\"")) v.substring(1, v.length - 1) else null
    }

    private fun tableEntry(table: String, key: String): String? =
        Regex("""(^|[{,\s])$key\s*=\s*"([^"]*)"""").find(table)?.groupValues?.get(2)

    private fun hex(s: String?): Rgba? {
        if (s == null || !s.startsWith("#")) return null
        val body = s.substring(1)
        return when (body.length) {
            6 -> body.toIntOrNull(16)?.let { Rgba((it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF, 255) }
            3 -> body.toIntOrNull(16)?.let {
                val r = (it shr 8) and 0xF
                val g = (it shr 4) and 0xF
                val b = it and 0xF
                Rgba(r * 17, g * 17, b * 17, 255)
            }
            else -> null
        }
    }
}
