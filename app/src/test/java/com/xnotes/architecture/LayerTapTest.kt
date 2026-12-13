package com.xnotes.architecture

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerTapTest {
    private val panel: File = listOf(File("src/main/java/com/xnotes/ui/LayersPanel.kt"), File("app/src/main/java/com/xnotes/ui/LayersPanel.kt"))
        .first { it.exists() }

    @Test fun layerRowsHaveNoDoubleTapHandler() {
        val source = panel.readText()
        for (slow in listOf("combinedClickable", "onDoubleClick", "onDoubleTap")) {
            assertTrue("LayersPanel uses $slow: a double-tap handler delays every tap; rename from the row's more menu instead",
                slow !in source)
        }
    }
}
