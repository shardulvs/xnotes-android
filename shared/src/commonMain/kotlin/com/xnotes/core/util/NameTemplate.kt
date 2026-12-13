package com.xnotes.core.util

object NameTemplate {

    const val DEFAULT = "untitled_#"

    const val SEQUENCE = "#"

    private val TOKENS = listOf("YYYY", "YY", "MM", "DD", "HH", "mm", "ss")

    fun hasSequence(template: String): Boolean = template.contains(SEQUENCE)

    fun withSequence(expanded: String, n: Int): String = expanded.replace(SEQUENCE, n.toString())

    fun expand(
        template: String,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
    ): String {
        val out = StringBuilder(template.length + 8)
        var i = 0
        var prevWasToken = false
        while (i < template.length) {
            val token = tokenAt(template, i)
            if (token != null && standsAlone(template, i, token.length, prevWasToken)) {
                out.append(valueOf(token, year, month, day, hour, minute, second))
                i += token.length
                prevWasToken = true
            } else {
                out.append(template[i])
                i++
                prevWasToken = false
            }
        }
        return sanitize(out.toString())
    }

    fun sanitize(name: String): String {
        val cleaned = buildString(name.length) {
            for (c in name) {
                when {
                    c.code < 0x20 -> Unit
                    c in "/\\:*?\"<>|" -> Unit
                    else -> append(c)
                }
            }
        }.trim().trim('.').trim()
        return cleaned.ifEmpty { "untitled" }
    }

    private fun tokenAt(s: String, i: Int): String? =
        TOKENS.firstOrNull { s.startsWith(it, i) }

    private fun standsAlone(s: String, i: Int, len: Int, prevWasToken: Boolean): Boolean {
        val leftOk = i == 0 || prevWasToken || !s[i - 1].isLetter()
        val j = i + len
        val rightOk = j >= s.length || !s[j].isLetter() || tokenAt(s, j) != null
        return leftOk && rightOk
    }

    private fun valueOf(token: String, y: Int, mo: Int, d: Int, h: Int, mi: Int, sec: Int): String = when (token) {
        "YYYY" -> pad(y, 4)
        "YY" -> pad(y % 100, 2)
        "MM" -> pad(mo, 2)
        "DD" -> pad(d, 2)
        "HH" -> pad(h, 2)
        "mm" -> pad(mi, 2)
        else -> pad(sec, 2)
    }

    private fun pad(v: Int, width: Int): String = v.toString().padStart(width, '0')
}
