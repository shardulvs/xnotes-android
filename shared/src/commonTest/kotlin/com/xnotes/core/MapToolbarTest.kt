package com.xnotes.core

import com.xnotes.core.tools.*
import com.xnotes.core.testkit.*
import kotlin.test.Test

/** The canvas's mind map tool: a canvas-only edit tool. */
class MapToolbarTest {
    private fun items(layout: ToolbarLayout) = layout.visibleSections.flatMap { it.visibleEntries }.map { it.item }

    @Test fun theCanvasBarHasTheMapToolAndThePagedBarNever() {
        assertTrue(ToolbarItem.MAP in items(ToolbarLayout.CANVAS_DEFAULT))
        assertTrue(ToolbarItem.MAP in ToolbarLayout.CANVAS_ITEMS)
        assertFalse(ToolbarItem.MAP in items(ToolbarLayout.DEFAULT))
        assertFalse(ToolbarItem.MAP in ToolbarLayout.NOTE_ITEMS)
        assertEquals(Tool.MAP, Tool.fromId(ToolbarItem.MAP.id))
    }

    @Test fun aStoredCanvasBarGainsTheMapToolBesideShapes() {
        val stored = listOf(listOf("pen" to true, "shape" to true, "text" to true))
        val layout = ToolbarLayout.fromRaw(stored, ToolbarLayout.CANVAS_ITEMS, ToolbarLayout.CANVAS_DEFAULT)
        val order = items(layout)
        assertEquals(order.indexOf(ToolbarItem.SHAPE) + 1, order.indexOf(ToolbarItem.MAP))
    }

    @Test fun aStoredPagedBarDropsTheMapTool() {
        val stored = listOf(listOf("pen" to true, "map" to true))
        assertFalse(ToolbarItem.MAP in items(ToolbarLayout.fromRaw(stored)))
    }
}
