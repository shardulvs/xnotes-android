package com.xnotes.core.sync

/**
 * Git's wildcard matching, written from the rules in gitignore(5) and fnmatch(3) rather than from
 * Git's source, and held to Git's own test rows (`t3070-wildmatch.sh`). With [pathname] on, as an
 * ignore file matches whole paths, `*`, `?` and `[...]` never cross a `/`, and `**` crosses
 * folders where it stands between slashes; without it every wildcard crosses them. [casefold]
 * compares without case. Characters are Unicode code points.
 */
object Wildmatch {

    fun matches(pattern: String, text: String, pathname: Boolean = true, casefold: Boolean = false): Boolean {
        val tokens = compile(pattern, pathname) ?: return false
        return Matcher(tokens, text.codePoints().toArray(), pathname, casefold).from(0, 0)
    }

    /** One piece of a pattern. */
    private sealed interface Token {
        class Literal(val c: Int) : Token

        /** `?`: any one character. */
        object One : Token

        /** `*`: any run of characters; [crossing] lets it take slashes too. */
        class Run(val crossing: Boolean) : Token

        /** `**` followed by a slash between folders: no folders at all, or any run ending in a slash. */
        object Folders : Token

        class Set(val negated: Boolean, val members: List<Member>) : Token
    }

    private sealed interface Member {
        class Char(val c: Int) : Member
        class Range(val from: Int, val to: Int) : Member
        class Named(val name: String) : Member
    }

    private val CLASSES = setOf("alnum", "alpha", "blank", "cntrl", "digit", "graph", "lower", "print", "punct", "space", "upper", "xdigit")

    /** [pattern] as tokens, or null when it can never match: a trailing backslash or a set left open. */
    private fun compile(pattern: String, pathname: Boolean): List<Token>? {
        val p = pattern.codePoints().toArray()
        val out = ArrayList<Token>()
        var i = 0
        while (i < p.size) {
            when (p[i]) {
                '\\'.code -> {
                    if (i + 1 >= p.size) return null
                    out += Token.Literal(p[i + 1])
                    i += 2
                }
                '?'.code -> {
                    out += Token.One
                    i++
                }
                '*'.code -> {
                    val start = i
                    while (i < p.size && p[i] == '*'.code) i++
                    val double = i - start >= 2
                    val afterSlash = start == 0 || p[start - 1] == '/'.code
                    val beforeSlash = i == p.size || p[i] == '/'.code || (p[i] == '\\'.code && i + 1 < p.size && p[i + 1] == '/'.code)
                    when {
                        !pathname -> out += Token.Run(crossing = true)
                        !double || !afterSlash || !beforeSlash -> out += Token.Run(crossing = false)
                        // An escaped slash after it gets no "no folders at all" case: the slash is then a literal.
                        i == p.size || p[i] == '\\'.code -> out += Token.Run(crossing = true)
                        else -> {
                            out += Token.Folders
                            i++
                        }
                    }
                }
                '['.code -> {
                    val (set, next) = set(p, i) ?: return null
                    out += set
                    i = next
                }
                else -> {
                    out += Token.Literal(p[i])
                    i++
                }
            }
        }
        return out
    }

    /** The set opening at [open], and where the pattern goes on after it; null when it never closes or names no known class. */
    private fun set(p: IntArray, open: Int): Pair<Token.Set, Int>? {
        var i = open + 1
        if (i >= p.size) return null
        val negated = p[i] == '!'.code || p[i] == '^'.code
        if (negated) i++
        val members = ArrayList<Member>()
        // A member that can start a range; a range or a named class cannot.
        var last: Int? = null
        var first = true
        while (true) {
            if (i >= p.size) return null
            val c = p[i]
            if (c == ']'.code && !first) return Token.Set(negated, members) to i + 1
            first = false
            when {
                c == '\\'.code -> {
                    if (i + 1 >= p.size) return null
                    members += Member.Char(p[i + 1])
                    last = p[i + 1]
                    i += 2
                }
                c == '-'.code && last != null && i + 1 < p.size && p[i + 1] != ']'.code -> {
                    var to = p[i + 1]
                    var step = 2
                    if (to == '\\'.code) {
                        if (i + 2 >= p.size) return null
                        to = p[i + 2]
                        step = 3
                    }
                    members.removeAt(members.size - 1)
                    members += Member.Range(last, to)
                    last = null
                    i += step
                }
                c == '['.code && i + 1 < p.size && p[i + 1] == ':'.code -> {
                    var end = i + 2
                    while (end < p.size && p[end] != ']'.code) end++
                    if (end >= p.size) return null
                    if (end - 1 < i + 2 || p[end - 1] != ':'.code) {
                        // No ":]": the bracket is an ordinary member.
                        members += Member.Char(c)
                        last = c
                        i++
                    } else {
                        val name = String(p, i + 2, end - 1 - (i + 2))
                        if (name !in CLASSES) return null
                        members += Member.Named(name)
                        last = null
                        i = end + 1
                    }
                }
                else -> {
                    members += Member.Char(c)
                    last = c
                    i++
                }
            }
        }
    }

    private class Matcher(val tokens: List<Token>, val text: IntArray, val pathname: Boolean, val casefold: Boolean) {
        /** What each (token, character) pair came to: 0 not tried, 1 matches, 2 does not. */
        private val seen = ByteArray((tokens.size + 1) * (text.size + 1))

        fun from(t: Int, at: Int): Boolean {
            val slot = t * (text.size + 1) + at
            when (seen[slot].toInt()) {
                1 -> return true
                2 -> return false
            }
            val ok = step(t, at)
            seen[slot] = if (ok) 1 else 2
            return ok
        }

        private fun step(t: Int, at: Int): Boolean {
            if (t == tokens.size) return at == text.size
            val slash = '/'.code
            return when (val tok = tokens[t]) {
                is Token.Literal -> at < text.size && same(text[at], tok.c) && from(t + 1, at + 1)
                Token.One -> at < text.size && !(pathname && text[at] == slash) && from(t + 1, at + 1)
                is Token.Set -> at < text.size && !(pathname && text[at] == slash) && inSet(tok, text[at]) && from(t + 1, at + 1)
                is Token.Run -> {
                    var k = at
                    while (!from(t + 1, k)) {
                        if (k == text.size || !tok.crossing && text[k] == slash) return false
                        k++
                    }
                    true
                }
                Token.Folders -> {
                    if (from(t + 1, at)) return true
                    for (k in at until text.size) if (text[k] == slash && from(t + 1, k + 1)) return true
                    false
                }
            }
        }

        private fun fold(c: Int): Int = if (casefold) Character.toLowerCase(c) else c

        private fun same(a: Int, b: Int): Boolean = a == b || casefold && fold(a) == fold(b)

        private fun inSet(s: Token.Set, c: Int): Boolean {
            var hit = false
            for (m in s.members) {
                hit = when (m) {
                    is Member.Char -> same(c, m.c)
                    is Member.Range -> c in m.from..m.to || casefold && (fold(c) in m.from..m.to || Character.toUpperCase(c) in m.from..m.to)
                    is Member.Named -> named(m.name, c)
                }
                if (hit) break
            }
            return hit != s.negated
        }

        /** The POSIX classes, for ASCII as Git has them; [:upper:] and [:lower:] take either case when [casefold] is on. */
        private fun named(name: String, c: Int): Boolean {
            if (c > 127) return false
            val ch = c.toChar()
            return when (name) {
                "alnum" -> ch.isLetterOrDigit()
                "alpha" -> ch.isLetter()
                "blank" -> ch == ' ' || ch == '\t'
                "cntrl" -> c < 32 || c == 127
                "digit" -> ch in '0'..'9'
                "graph" -> c in 33..126
                "lower" -> ch in 'a'..'z' || casefold && ch in 'A'..'Z'
                "print" -> c in 32..126
                "punct" -> c in 33..126 && !ch.isLetterOrDigit()
                "space" -> ch == ' ' || c in 9..13
                "upper" -> ch in 'A'..'Z' || casefold && ch in 'a'..'z'
                "xdigit" -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
                else -> false
            }
        }
    }
}
