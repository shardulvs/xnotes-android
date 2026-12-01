package com.xnotes.core.tabs

import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.TextFlow

/**
 * A rough count of the heap a document set aside holds, for the tab memory budget. Only the model
 * and its undo count: a parked tab has let its rendered pages, ribbons and GPU geometry go, and its
 * pictures and PDF are files on disk, never pixels in the heap.
 */
object Footprint {
    /** A stroke sample: x, y and pressure, and often time and tilt, as floats. */
    private const val SAMPLE = 20L

    /** What any item costs beyond its contents: the object, its style and its bounds. */
    private const val ITEM = 240L

    /** A character of text with its share of the runs and styles around it. */
    private const val CHAR = 6L

    /** An undo step, beyond the items it pins, which are counted with the document they came from. */
    private const val STEP = 512L

    fun of(doc: Document, undoSteps: Int): Long {
        var bytes = flow(doc.flow)
        for (page in doc.pages) {
            bytes += ITEM
            for (item in page.items) bytes += of(item)
        }
        return bytes + undoSteps * STEP
    }

    fun of(items: List<CanvasItem>, undoSteps: Int): Long = items.sumOf { of(it) } + undoSteps * STEP

    fun of(item: CanvasItem): Long = ITEM + when (item) {
        is Stroke -> item.sampleCount * SAMPLE
        is TextItem -> flow(item.flow)
        else -> 0L
    }

    private fun flow(flow: TextFlow): Long = flow.paragraphs.sumOf { ITEM + it.length * CHAR }
}
