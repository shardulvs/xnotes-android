package com.xnotes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A pane's home, or Home reopening the last folder, starts on that folder and never shows the root first. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class PaneHomeStartFolderTest {
    private val root = "content://com.android.externalstorage.documents/tree/primary%3ANotes"

    @Test fun closedDocumentOpensItsOwnFolder() {
        val document = "$root/document/primary%3ANotes%2FWork%2FPlans%2Fweek.xnote"
        assertEquals("$root/document/primary%3ANotes%2FWork%2FPlans", paneHomeFolder(root, document))
    }

    @Test fun documentAtTheRootOpensTheRoot() {
        assertEquals("$root/document/primary%3ANotes", paneHomeFolder(root, "$root/document/primary%3ANotes%2Fweek.xnote"))
    }

    @Test fun noDocumentOpensNoFolder() {
        assertEquals(null, paneHomeFolder(root, null))
    }

    @Test fun waitsForAFolderPickedBeforeTheExplorerShows() {
        assertTrue(explorerOpensOnFolder("$root/document/primary%3ANotes%2FWork", hasNav = true, homeOpensTo = "top", lastFolder = null))
        assertFalse(explorerOpensOnFolder(null, hasNav = true, homeOpensTo = "last", lastFolder = "$root/document/x"))
    }

    @Test fun waitsForTheLastFolderOnlyWhenHomeReopensIt() {
        assertTrue(explorerOpensOnFolder(null, hasNav = false, homeOpensTo = "last", lastFolder = "$root/document/x"))
        assertFalse(explorerOpensOnFolder(null, hasNav = false, homeOpensTo = "last", lastFolder = null))
        assertFalse(explorerOpensOnFolder(null, hasNav = false, homeOpensTo = "shelves", lastFolder = "$root/document/x"))
    }
}
