package com.xnotes.core.util

import com.xnotes.core.testkit.assertEquals
import com.xnotes.core.testkit.assertFalse
import com.xnotes.core.testkit.assertNull
import com.xnotes.core.testkit.assertTrue
import kotlin.test.Test

class DocumentKindTest {

    @Test fun aNameIsTheKindItsExtensionSays() {
        assertEquals(DocumentKind.NOTE, DocumentKind.ofName("Lecture 3.xnote"))
        assertEquals(DocumentKind.CANVAS, DocumentKind.ofName("Board.XCANVAS"))
        assertNull(DocumentKind.ofName("photo.png"))
        assertNull(DocumentKind.ofName("pdf"))
    }

    @Test fun aPdfIsNotADocumentWhilePdfDocumentsAreOff() {
        assertFalse(DocumentKind.PDF_DOCUMENTS_ENABLED)
        assertNull(DocumentKind.ofName("Lecture 3.pdf"))
        assertNull(DocumentKind.ofName("scan.PDF"))
        assertFalse(DocumentKind.isDocument("Lecture 3.pdf"))
        assertFalse(DocumentKind.isDocument("Lecture 3.pdf.bak"))
        assertTrue(DocumentKind.isDocument("Lecture 3.xnote"))
    }

    @Test fun theExtensionComesOffAndGoesOnOnce() {
        assertEquals("Lecture 3", DocumentKind.stripSuffix("Lecture 3.xnote"))
        assertEquals("Lecture 3.pdf", DocumentKind.stripSuffix("Lecture 3.pdf"))
        assertEquals("Lecture 3.pdf", DocumentKind.withSuffix("Lecture 3", DocumentKind.PDF))
        assertEquals("Lecture 3.pdf", DocumentKind.withSuffix("Lecture 3.pdf", DocumentKind.PDF))
        assertEquals("Lecture 3.pdf", DocumentKind.withSuffix(DocumentKind.stripSuffix("Lecture 3.xnote"), DocumentKind.PDF))
    }
}
