package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WildmatchTest {

    private class Row(val expect: String, val text: String, val pattern: String)

    private fun rows(): List<Row> {
        val stream = javaClass.getResourceAsStream("git-wildmatch.txt") ?: error("missing rows")
        return stream.bufferedReader().readLines().filter { !it.startsWith("#") && it.isNotEmpty() }.map { line ->
            val parts = line.split('\t')
            Row(parts[0], parts[1], parts[2])
        }
    }

    @Test fun everyRowOfGitsOwnTestsHolds() {
        val rows = rows()
        assertEquals(190, rows.size)
        val wrong = ArrayList<String>()
        for (r in rows) {
            val got = listOf(
                Wildmatch.matches(r.pattern, r.text, pathname = true, casefold = false),
                Wildmatch.matches(r.pattern, r.text, pathname = true, casefold = true),
                Wildmatch.matches(r.pattern, r.text, pathname = false, casefold = false),
                Wildmatch.matches(r.pattern, r.text, pathname = false, casefold = true),
            ).joinToString("") { if (it) "1" else "0" }
            if (got != r.expect) wrong += "'${r.text}' '${r.pattern}': expected ${r.expect}, got $got"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun manyStarsStayQuick() {
        val text = "a".repeat(60) + "b"
        val pattern = "*a".repeat(16)
        val start = System.nanoTime()
        assertEquals(false, Wildmatch.matches(pattern, text))
        assertTrue(System.nanoTime() - start < 1_000_000_000L)
    }

    @Test fun charactersAreCodePoints() {
        assertTrue(Wildmatch.matches("?.xnote", "é.xnote"))
        assertTrue(Wildmatch.matches("??.xnote", "😀a.xnote"))
        assertTrue(Wildmatch.matches("ÉTÉ*", "été.xnote", casefold = true))
    }
}
