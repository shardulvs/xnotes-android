package com.xnotes.core.infinite

import com.xnotes.core.util.identityMap
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.RefillShapes
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.EraseRule
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke

class EraseSession(private val doc: InfiniteDocument, private val also: Also? = null) {

    interface Also {
        fun erase(cx: Double, cy: Double, radius: Double, area: Boolean): Rect?
        fun command(): Command?
    }

    private class Entry(val at: Int, val original: CanvasItem, val fragments: MutableList<CanvasItem>)

    private val entries = ArrayList<Entry>()
    private val byOriginal = identityMap<CanvasItem, Entry>()

    private val originOf = identityMap<CanvasItem, CanvasItem>()

    private val unfilled = ArrayList<RefillShapes.Entry>()

    val isEmpty: Boolean get() = entries.isEmpty() && unfilled.isEmpty()

    fun erase(cx: Double, cy: Double, radius: Double, area: Boolean): Rect? {
        val box = Rect(cx - radius, cy - radius, radius * 2, radius * 2)
        var dirty: Rect? = also?.erase(cx, cy, radius, area)
        for (item in doc.itemsIn(box)) {
            if (!doc.layers.editable(item) || !EraseRule.erasable(item)) continue
            if (EraseRule.takesFill(item, cx, cy, radius)) {
                val shape = item as ShapeItem
                unfilled.add(RefillShapes.Entry(shape, shape.fillRgba, null))
                shape.fillRgba = null
                doc.itemsChanged(listOf(shape))
                dirty = dirty?.union(shape.paintBounds()) ?: shape.paintBounds()
                continue
            }
            val whole = EraseRule.whole(item)
            val fragments: List<CanvasItem> = if (area && !whole) {
                when (item) {
                    is Stroke -> item.erasedBy(cx, cy, radius) ?: continue
                    // A cut shape's label stays behind as drawn text.
                    is ShapeItem -> item.erasedBy(cx, cy, radius)?.let { it + listOfNotNull(item.labelAsGlyphs()) } ?: continue
                    is ConnectorItem -> item.erasedBy(cx, cy, radius)?.let { it + listOfNotNull(item.labelAsGlyphs()) } ?: continue
                    else -> continue
                }
            } else {
                if (!EraseRule.takes(item, cx, cy, radius)) continue
                emptyList()
            }
            for (f in fragments) {
                f.sync = item.sync // pieces were written when the whole was
                f.group = item.group
                f.layerId = item.layerId
            }
            val touched = item.paintBounds()
            val at = doc.replaceItem(item, fragments)
            if (at < 0) continue
            record(item, at, fragments)
            dirty = dirty?.union(touched) ?: touched
        }
        return dirty
    }

    fun buildCommand(): Command? {
        val parts = ArrayList<Command>(2)
        if (unfilled.isNotEmpty()) parts += OnCanvas(doc, RefillShapes(unfilled.toList()), unfilled.map { it.shape })
        if (entries.isNotEmpty()) parts += SplitCanvasItems(doc, entries.map { SplitCanvasItems.Split(it.at, it.original, it.fragments.toList()) })
        also?.command()?.let { parts += it }
        return when (parts.size) {
            0 -> null
            1 -> parts[0]
            else -> CompositeCommand(parts)
        }
    }

    private fun record(item: CanvasItem, at: Int, fragments: List<CanvasItem>) {
        val original = originOf[item]
        val entry = original?.let { byOriginal[it] }
        if (entry == null) {
            // First contact: this item is itself the original, so the slot recorded is its own.
            val fresh = Entry(at, item, fragments.toMutableList())
            entries.add(fresh)
            byOriginal[item] = fresh
            for (fragment in fragments) originOf[fragment] = item
            return
        }
        // A fragment cut again: swap it for its own fragments inside the entry, in place, so the
        // entry always describes the original's net result rather than a chain of intermediates.
        val slot = entry.fragments.indexOfFirst { it === item }
        if (slot >= 0) {
            entry.fragments.removeAt(slot)
            entry.fragments.addAll(slot, fragments)
        }
        originOf.remove(item)
        for (fragment in fragments) originOf[fragment] = entry.original
    }
}
