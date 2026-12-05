package com.xnotes.core.importing

import com.xnotes.core.FakeTextMeasurer
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.History
import com.xnotes.core.model.BoxDefaults
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.TextItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DropPlacementTest {
    private val area = Rect(0.0, 0.0, 1000.0, 800.0)
    private val color = Rgba(12, 34, 56)
    private val source = ImageData(File("dropped.png"), 2000, 1000)

    private fun place(content: List<DroppedContent>, at: Pt = Pt(200.0, 150.0),
                      constrained: Boolean = true, bounds: Rect = area) =
        DropPlacement.items(content, at, bounds, constrained,
            BoxDefaults(face = TextItem.DEFAULT_FACE, sizePt = 18.0, color = color), FakeTextMeasurer())

    @Test fun textPreservesWordsLineBreaksAndUsesTheDropPoint() {
        val text = "Texto arrastado 📝\nhttps://example.com"
        val item = place(listOf(DroppedContent.Text(text))).single() as TextItem
        assertEquals(text, item.text)
        assertEquals(Pt(200.0, 150.0), item.pos)
        assertEquals(color, item.rgba)
        assertEquals(18.0, item.pointSize, 0.0)
    }

    @Test fun imageIsCenteredAtDropAndScaledWithoutChangingAspect() {
        val item = place(listOf(DroppedContent.Image(source)), Pt(500.0, 400.0)).single() as ImageItem
        assertEquals(Rect(200.0, 250.0, 600.0, 300.0), item.bounds())
    }

    @Test fun rotatedPhotoKeepsItsDisplayAspectAndOrientation() {
        val item = place(listOf(DroppedContent.Image(source, 90)), Pt(500.0, 400.0)).single() as ImageItem
        assertEquals(90, item.orientation)
        assertEquals(Rect(380.0, 160.0, 240.0, 480.0), item.bounds())
    }

    @Test fun pageEdgeAndMarginsKeepDroppedContentOnThePaper() {
        val paper = Rect(-50.0, -80.0, 1100.0, 960.0)
        val items = place(listOf(DroppedContent.Text("text"), DroppedContent.Image(source)),
            Pt(1049.0, 879.0), bounds = paper)
        for (item in items) {
            assertTrue(paper.contains(item.bounds().topLeft))
            assertTrue(paper.contains(Pt(item.bounds().right, item.bounds().bottom)))
        }
    }

    @Test fun infiniteCanvasKeepsNegativeCoordinatesOutsideVisibleArea() {
        val item = place(listOf(DroppedContent.Image(source)), Pt(-600.0, -900.0), constrained = false).single()
        assertEquals(Pt(-600.0, -900.0), item.bounds().center)
    }

    @Test fun mixedDropIsOneUndoStepAndRedoRestoresTheSameItems() {
        val page = Page(1000.0, 800.0)
        val existing = TextItem(Pt.ZERO, text = "existing", measurer = FakeTextMeasurer())
        page.items.add(existing)
        val items = place(listOf(DroppedContent.Text("drop"), DroppedContent.Image(source)))
        assertNotEquals(items[0].bounds().center, items[1].bounds().center)
        page.items.addAll(items)
        val history = History()
        history.push(CompositeCommand(items.map { AddItem(page, it) }))
        history.undo()
        assertEquals(listOf(existing), page.items)
        assertFalse(history.canUndo)
        history.redo()
        assertEquals(listOf(existing) + items, page.items)
    }

    @Test fun longPassagesUseTheAvailableWidthInsteadOfANarrowColumn() {
        val short = place(listOf(DroppedContent.Text("short text"))).single() as TextItem
        val long = place(listOf(DroppedContent.Text("A longer passage with many words. ".repeat(300)))).single() as TextItem
        assertTrue(long.width > short.width)
        assertTrue(long.width > 300.0)
        assertTrue(long.width <= area.w * 0.7)
    }

    @Test fun blankTextAndInvalidImagesDoNotBecomeItems() {
        assertTrue(place(listOf(DroppedContent.Text(" \n"),
            DroppedContent.Image(ImageData(File("bad"), 0, 10)))).isEmpty())
    }
}
