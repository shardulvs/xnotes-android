package com.xnotes.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FontCatalogTest {

    @Test
    fun sanitizeFamilyStripsPathCharsAndRejectsDotNames() {
        assertNull(sanitizeFontFamily("."))
        assertNull(sanitizeFontFamily(".."))
        assertNull(sanitizeFontFamily("..."))
        assertNull(sanitizeFontFamily(" /\\ "))
        assertEquals("Inter", sanitizeFontFamily("..Inter"))
        assertEquals("JetBrains Mono", sanitizeFontFamily("JetBrains/Mono"))
    }
}
