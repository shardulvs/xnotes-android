package com.xnotes.core.sync

/**
 * The ignore file, `.xnote/syncignore` in the top folder: what never syncs, in Git's gitignore
 * format, matched as though it were a `.gitignore` at the top of the synced folder, without case.
 * A line that cannot be read never matches. The ignore file itself always syncs.
 */
class SyncIgnore(text: String) {

    private class Rule(val pattern: String, val negated: Boolean, val folderOnly: Boolean, val anywhere: Boolean)

    private val rules: List<Rule> = parse(text)

    /** Whether nothing is ignored, so callers can skip the matching. */
    val empty: Boolean get() = rules.isEmpty()

    /** Folders already decided, by key. */
    private val folders = HashMap<String, Boolean>()

    /** Whether [path] is ignored, itself or by a folder above it, which no later `!` line can undo. */
    fun ignored(path: String, folder: Boolean): Boolean {
        if (rules.isEmpty() || SyncPaths.key(path) == SyncPaths.key(SyncPaths.IGNORE_PATH)) return false
        for (above in SyncPaths.ancestors(path)) {
            if (folders.getOrPut(SyncPaths.key(above)) { excluded(above, true) }) return true
        }
        return excluded(path, folder)
    }

    /** Whether the last line matching [path] itself ignores it. */
    private fun excluded(path: String, folder: Boolean): Boolean {
        val name = SyncPaths.name(path)
        for (r in rules.asReversed()) {
            if (r.folderOnly && !folder) continue
            val hit = if (r.anywhere) Wildmatch.matches(r.pattern, name, pathname = false, casefold = true)
            else Wildmatch.matches(r.pattern, path, pathname = true, casefold = true)
            if (hit) return !r.negated
        }
        return false
    }

    companion object {

        /** The line Don't sync writes for the top folder: everything in it but the ignore file. */
        const val EVERYTHING = "/*"

        /** The lines of [text] as they are, for seeing which notes and folders have their own. */
        fun lines(text: String): Set<String> = text.split('\n').mapTo(HashSet()) { it.removeSuffix("\r") }

        private fun parse(text: String): List<Rule> {
            val out = ArrayList<Rule>()
            for (raw in text.removePrefix("﻿").split('\n')) {
                var line = raw.removeSuffix("\r")
                if (line.isEmpty() || line.startsWith("#")) continue
                line = trimSpaces(line)
                var negated = false
                if (line.startsWith("!")) {
                    negated = true
                    line = line.substring(1)
                }
                var folderOnly = false
                if (line.endsWith("/")) {
                    folderOnly = true
                    line = line.dropLast(1)
                }
                if (line.isEmpty()) continue
                val anywhere = '/' !in line
                if (line.startsWith("/")) line = line.substring(1)
                if (line.isEmpty()) continue
                out += Rule(line, negated, folderOnly, anywhere)
            }
            return out
        }

        /** [line] without its trailing spaces, but for those a backslash escapes. */
        private fun trimSpaces(line: String): String {
            var lastSpace = -1
            var i = 0
            while (i < line.length) {
                when (line[i]) {
                    ' ' -> if (lastSpace < 0) lastSpace = i
                    '\\' -> {
                        i++
                        if (i >= line.length) return line
                        lastSpace = -1
                    }
                    else -> lastSpace = -1
                }
                i++
            }
            return if (lastSpace >= 0) line.substring(0, lastSpace) else line
        }

        /** The line Don't sync writes for [path]: anchored at the top, wildcards escaped, a folder ending in a slash. */
        fun lineFor(path: String, folder: Boolean): String {
            val sb = StringBuilder("/")
            val trailing = path.length - path.trimEnd(' ').length
            for ((i, c) in path.withIndex()) {
                if (c == '\\' || c == '*' || c == '?' || c == '[' || (c == ' ' && i >= path.length - trailing)) sb.append('\\')
                sb.append(c)
            }
            if (folder) sb.append('/')
            return sb.toString()
        }

        /** [text] with [line] added at the end, on a line of its own. */
        fun adding(text: String, line: String): String {
            if (text.isEmpty()) return "$line\n"
            return if (text.endsWith("\n")) "$text$line\n" else "$text\n$line\n"
        }

        /** [text] without the lines that are exactly [line], every other line kept as it was. */
        fun removing(text: String, line: String): String {
            val lines = text.split('\n')
            val kept = lines.filterIndexed { i, l -> l.removeSuffix("\r") != line || i == lines.lastIndex && l.isEmpty() }
            return kept.joinToString("\n")
        }
    }
}
