package com.xnotes.ui

import com.xnotes.settings.ExplorerLayout
import com.xnotes.settings.ExplorerView
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTreeTest {
    private val root = "root" to "Library"
    private val a = BrowseEntry("Studies", "a", true)
    private val b = BrowseEntry("Work", "b", true)
    private val c = BrowseEntry("Notes", "c", true)
    private val note = BrowseEntry("Lecture.xnote", "note", false)
    private val folders = mapOf("root" to listOf(a, b), "a" to listOf(c, note))

    @Test fun collapsedBranchesAreNotRead() {
        val queried = mutableListOf<String>()
        val rows = visibleTreeRows(root, setOf("root"), false, BrowseEntry::documentUri) {
            queried += it
            folders[it].orEmpty()
        }
        assertEquals(listOf(null, a, b), rows.map { it.entry })
        assertEquals(listOf("root"), queried)
    }

    @Test fun expandedFoldersRetainTheirBreadcrumbPath() {
        val rows = visibleTreeRows(root, setOf("root", "a"), false, BrowseEntry::documentUri) { folders[it].orEmpty() }
        assertEquals(listOf(null, a, c, b), rows.map { it.entry })
        assertEquals(listOf(root, "a" to "Studies", "c" to "Notes"), rows[2].path)
    }

    @Test fun collapsedRootDoesNotReadAnyChildren() {
        assertEquals(listOf(TreeRow(listOf(root))), visibleTreeRows(root, emptySet(), false, BrowseEntry::documentUri) { error("Unexpected query") })
    }

    @Test fun cyclicProviderCannotRepeatAnAncestor() {
        val rows = visibleTreeRows(root, setOf("root", "a"), false, BrowseEntry::documentUri) {
            if (it == "root") listOf(a) else listOf(BrowseEntry("Library", "root", true))
        }
        assertEquals(listOf(null, a), rows.map { it.entry })
    }

    @Test fun filesAppearOnlyWhenEnabledAndRemainLeaves() {
        val queried = mutableListOf<String>()
        val rows = visibleTreeRows(root, setOf("root", "a", "note"), true, BrowseEntry::documentUri) {
            queried += it
            folders[it].orEmpty()
        }
        assertEquals(listOf(null, a, c, note, b), rows.map { it.entry })
        assertEquals(listOf(root, "a" to "Studies"), rows[3].path)
        assertEquals(listOf("root", "a"), queried)
    }

    @Test fun treeLayoutAndFileVisibilityRoundTrip() {
        assertEquals(ExplorerLayout.TREE, ExplorerLayout.fromId("tree"))
        assertFalse(ExplorerView.fromJson(JSONObject().put("layout", "tree")).treeShowFiles)
        val restored = ExplorerView.fromJson(ExplorerView(layout = ExplorerLayout.TREE, treeShowFiles = true).toJson())
        assertEquals(ExplorerLayout.TREE, restored.layout)
        assertTrue(restored.treeShowFiles)
    }
}
