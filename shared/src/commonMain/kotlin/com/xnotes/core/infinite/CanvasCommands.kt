package com.xnotes.core.infinite

import com.xnotes.core.history.Command
import com.xnotes.core.model.CanvasItem

class AddCanvasItem(
    private val doc: InfiniteDocument,
    private val item: CanvasItem,
) : Command {
    override fun redo() {
        if (!doc.containsRef(item)) doc.add(item)
    }

    override fun undo() {
        doc.remove(item)
    }

    override fun added() = listOf(item)
}

class InsertCanvasItem(
    private val doc: InfiniteDocument,
    private val item: CanvasItem,
    private val at: Int,
) : Command {
    override fun redo() {
        if (!doc.containsRef(item)) doc.add(at.coerceIn(0, doc.itemCount), item)
    }

    override fun undo() {
        doc.remove(item)
    }

    override fun added() = listOf(item)
}

class AddCanvasItems(
    private val doc: InfiniteDocument,
    private val items: List<CanvasItem>,
) : Command {
    override fun redo() {
        for (item in items) if (!doc.containsRef(item)) doc.add(item)
    }

    override fun undo() {
        doc.removeAll(items)
    }

    override fun added() = items
}

class EraseCanvasItems private constructor(
    private val doc: InfiniteDocument,
    private val slots: List<Pair<Int, CanvasItem>>,
) : Command {
    override fun redo() {
        doc.removeAll(slots.map { it.second })
    }

    override fun undo() {
        for ((at, item) in slots) if (!doc.containsRef(item)) doc.add(at, item)
    }

    companion object {
        fun capture(doc: InfiniteDocument, items: List<CanvasItem>): EraseCanvasItems {
            val slots = items
                .map { doc.indexOfRef(it) to it }
                .filter { it.first >= 0 }
                .sortedBy { it.first }
            return EraseCanvasItems(doc, slots)
        }
    }
}

class ReplaceCanvasItems(
    private val doc: InfiniteDocument,
    private val before: List<CanvasItem>,
    private val after: List<CanvasItem>,
) : Command {
    override fun redo() = doc.replaceAll(after)
    override fun undo() = doc.replaceAll(before)
}

fun sameOrder(a: List<CanvasItem>, b: List<CanvasItem>): Boolean =
    a.size == b.size && a.indices.all { a[it] === b[it] }

class SplitCanvasItems(
    private val doc: InfiniteDocument,
    private val splits: List<Split>,
) : Command {

    class Split(val at: Int, val original: CanvasItem, val fragments: List<CanvasItem>)

    override fun redo() {
        for (split in splits) doc.replaceItem(split.original, split.fragments)
    }

    override fun undo() {
        // Reverse order, so each recorded slot is read against the state it was captured in.
        for (split in splits.asReversed()) doc.restoreItem(split.original, split.fragments, split.at)
    }
}

class OnCanvas(
    private val doc: InfiniteDocument,
    private val inner: Command,
    private val touched: List<CanvasItem>,
) : Command {
    override fun redo() {
        inner.redo()
        doc.itemsChanged(touched)
    }

    override fun undo() {
        inner.undo()
        doc.itemsChanged(touched)
    }
}

class OnCanvasSync(
    private val doc: InfiniteDocument,
    private val inner: Command,
    touched: List<CanvasItem>,
) : Command by inner {
    private val touched = touched.toList()

    override fun redo() {
        inner.redo()
        doc.syncChanged(touched)
    }

    override fun undo() {
        inner.undo()
        doc.syncChanged(touched)
    }
}
