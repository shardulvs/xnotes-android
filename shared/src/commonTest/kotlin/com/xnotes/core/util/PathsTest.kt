package com.xnotes.core.util

import com.xnotes.core.testkit.assertEquals
import kotlin.test.Test

class PathsTest {
    @Test fun plainPath() {
        assertEquals("MyNote", Paths.stem("/storage/emulated/0/Documents/MyNote.xnote"))
    }

    @Test fun safExternalStorageUri() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3ADocuments%2FMyNote.xnote"
        assertEquals("MyNote", Paths.stem(uri))
    }

    @Test fun safEncodedSpaces() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3ADocs%2FMy%20Lecture%20Notes.xnote"
        assertEquals("My Lecture Notes", Paths.stem(uri))
    }

    @Test fun documentIdSeparatorStripped() {
        assertEquals("Documents", Paths.baseName("primary%3ADocuments"))
    }

    @Test fun bareName() {
        assertEquals("Note", Paths.stem("Note.xnote"))
    }
}
