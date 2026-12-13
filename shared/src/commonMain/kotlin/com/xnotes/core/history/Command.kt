package com.xnotes.core.history

import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.BoxStyle
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Document
import com.xnotes.core.model.DrawStyle
import com.xnotes.core.model.GeoHandle
import com.xnotes.core.model.GeometrySnapshot
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Labelled
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageMarks
import com.xnotes.core.model.PageShape
import com.xnotes.core.model.Resizable
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.ShapeLabel
import com.xnotes.core.model.TapeItem
import com.xnotes.core.model.TapePattern
import com.xnotes.core.model.TextItem
import com.xnotes.core.model.TextMarkup

interface Command {
    fun redo()
    fun undo()

    fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>>? = null

    fun touchedMarkups(): List<Pair<Page, TextMarkup>> = emptyList()

    fun added(): List<CanvasItem> = emptyList()

    fun reshaped(): List<Page> = emptyList()
}

class AddItem(private val page: Page, private val item: CanvasItem) : Command {
    override fun redo() {
        if (!page.items.containsRef(item)) page.items.add(item)
    }

    override fun undo() {
        page.items.removeRef(item)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = listOf(page to item)

    override fun added() = listOf(item)
}

class InsertItem(private val page: Page, private val item: CanvasItem, private val at: Int) : Command {
    override fun redo() {
        if (!page.items.containsRef(item)) page.items.add(at.coerceIn(0, page.items.size), item)
    }

    override fun undo() {
        page.items.removeRef(item)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = listOf(page to item)

    override fun added() = listOf(item)
}

class AddItems(private val page: Page, private val items: List<CanvasItem>) : Command {
    override fun redo() {
        for (item in items) if (!page.items.containsRef(item)) page.items.add(item)
    }

    override fun undo() {
        for (item in items) page.items.removeRef(item)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = items.map { page to it }

    override fun added() = items
}

class EraseItems(private val removals: List<Pair<Page, CanvasItem>>) : Command {
    override fun redo() {
        for ((page, item) in removals) page.items.removeRef(item)
    }

    override fun undo() {
        for ((page, item) in removals) if (!page.items.containsRef(item)) page.items.add(item)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = removals
}

class ReplacePageItems(
    private val page: Page,
    private val before: List<CanvasItem>,
    private val after: List<CanvasItem>,
) : Command {
    override fun redo() = page.items.replaceWith(after)
    override fun undo() = page.items.replaceWith(before)

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>> {
        val out = ArrayList<Pair<Page, CanvasItem>>()
        val kept = identitySetOf(after)
        for (item in before) if (item !in kept) out.add(page to item)
        val was = identitySetOf(before)
        for (item in after) if (item !in was) out.add(page to item)
        return out
    }
}

class MoveItems(
    private val items: List<CanvasItem>,
    private val dx: Double,
    private val dy: Double,
) : Command {
    override fun redo() {
        for (it in items) it.translate(dx, dy)
    }

    override fun undo() {
        for (it in items) it.translate(-dx, -dy)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(items, locate)
}

class TransferItems(private val transfers: List<Transfer>) : Command {
    class Transfer(
        val from: Page,
        val to: Page,
        val item: CanvasItem,
        val dx: Double,
        val dy: Double,
    ) {
        val fromLayer = item.layerId
        val toLayer = to.layers.activeId
    }

    override fun redo() {
        for (t in transfers) {
            if (!t.from.items.removeRef(t.item)) continue
            t.item.translate(t.dx, t.dy)
            t.item.layerId = t.toLayer
            if (!t.to.items.containsRef(t.item)) t.to.items.add(t.item)
        }
    }

    override fun undo() {
        for (t in transfers.asReversed()) {
            if (!t.to.items.removeRef(t.item)) continue
            t.item.translate(-t.dx, -t.dy)
            t.item.layerId = t.fromLayer
            if (!t.from.items.containsRef(t.item)) t.from.items.add(t.item)
        }
    }

    override fun touched(locate: (CanvasItem) -> Page?) =
        transfers.flatMap { listOf(it.from to it.item, it.to to it.item) }
}

class ResizeItem(
    private val item: Resizable,
    private val oldGeom: GeoHandle,
    private val newGeom: GeoHandle,
) : Command {
    override fun redo() = item.setGeometry(newGeom)
    override fun undo() = item.setGeometry(oldGeom)

    override fun touched(locate: (CanvasItem) -> Page?) =
        (item as? CanvasItem)?.let { pagedItems(listOf(it), locate) }
}

class TransformItems(
    private val items: List<CanvasItem>,
    private val before: List<GeometrySnapshot>,
    private val after: List<GeometrySnapshot>,
) : Command {
    override fun redo() = items.forEachIndexed { i, it -> it.restoreGeometry(after[i]) }
    override fun undo() = items.forEachIndexed { i, it -> it.restoreGeometry(before[i]) }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(items, locate)
}

class BoxEdit(val item: TextItem, private val edit: Command) : Command {
    override fun redo() {
        edit.redo()
        item.retype()
    }

    override fun undo() {
        edit.undo()
        item.retype()
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(listOf(item), locate)
}

data class BoxBase(val color: Rgba?, val sizePt: Double, val face: com.xnotes.core.pal.FontFace) {
    companion object {
        fun of(t: TextItem) = BoxBase(t.color, t.pointSize, t.face)
    }
}

class RebaseBox(private val item: TextItem, private val old: BoxBase, private val new: BoxBase) : Command {
    private fun put(b: BoxBase) {
        item.flow.defaultColor = b.color
        item.flow.defaultSizePt = b.sizePt
        item.flow.defaultFace = b.face
    }

    override fun redo() = put(new)
    override fun undo() = put(old)
}

class RestyleBox(private val item: TextItem, private val old: BoxStyle, private val new: BoxStyle) : Command {
    override fun redo() {
        item.box = new
    }

    override fun undo() {
        item.box = old
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(listOf(item), locate)
}

class EditLabel(
    private val item: Labelled,
    private val oldLabel: ShapeLabel?,
    private val newLabel: ShapeLabel?,
) : Command {
    override fun redo() {
        item.label = newLabel
    }

    override fun undo() {
        item.label = oldLabel
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(listOf(item), locate)
}

class RestyleItems(private val entries: List<Entry>) : Command {
    class Entry(val item: CanvasItem, val before: DrawStyle, val after: DrawStyle)

    override fun redo() {
        for (e in entries) e.after.applyTo(e.item)
    }

    override fun undo() {
        for (e in entries) e.before.applyTo(e.item)
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(entries.map { it.item }, locate)
}

class RepatternTape(private val entries: List<Entry>) : Command {
    class Entry(val tape: TapeItem, val before: TapePattern, val after: TapePattern)

    override fun redo() {
        for (e in entries) e.tape.pattern = e.after
    }

    override fun undo() {
        for (e in entries) e.tape.pattern = e.before
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(entries.map { it.tape }, locate)

    companion object {
        fun of(tapes: List<TapeItem>, pattern: TapePattern): List<Entry> =
            tapes.filter { it.pattern != pattern }.map { Entry(it, it.pattern, pattern) }
    }
}

class RefillShapes(private val entries: List<Entry>) : Command {
    class Entry(val shape: ShapeItem, val before: Rgba?, val after: Rgba?)

    override fun redo() {
        for (e in entries) e.shape.fillRgba = e.after
    }

    override fun undo() {
        for (e in entries) e.shape.fillRgba = e.before
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(entries.map { it.shape }, locate)

    companion object {
        fun of(shapes: List<ShapeItem>, color: Rgba?): List<Entry> = shapes.mapNotNull { s ->
            val f = s.fillRgba ?: return@mapNotNull null
            if (color == null && s.isFill) return@mapNotNull null
            val next = (color ?: s.strokeRgba).copy(a = f.a)
            if (next == f) null else Entry(s, f, next)
        }
    }
}

class LockItems(private val items: List<CanvasItem>, private val locked: Boolean) : Command {
    override fun redo() {
        for (item in items) item.locked = locked
    }

    override fun undo() {
        for (item in items) item.locked = !locked
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(items, locate)
}

class ReorderItems(
    private val page: Page,
    private val oldOrder: List<CanvasItem>,
    private val newOrder: List<CanvasItem>,
) : Command {
    override fun redo() = page.items.replaceWith(newOrder)
    override fun undo() = page.items.replaceWith(oldOrder)

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>> {
        val out = ArrayList<Pair<Page, CanvasItem>>()
        for (i in 0 until maxOf(oldOrder.size, newOrder.size)) {
            val was = oldOrder.getOrNull(i)
            val now = newOrder.getOrNull(i)
            if (was === now) continue
            if (was != null) out.add(page to was)
            if (now != null) out.add(page to now)
        }
        return out
    }
}

class AddPage(
    private val document: Document,
    private val page: Page,
    private val index: Int,
) : Command {
    private var marks = PageMarks.NONE

    override fun redo() {
        if (!document.pages.containsRef(page)) document.insertPage(page, index, marks)
    }

    override fun undo() {
        marks = document.removePage(page)
    }
}

class CompositeCommand(private val commands: List<Command>) : Command {
    override fun redo() {
        for (c in commands) c.redo()
    }

    override fun undo() {
        for (c in commands.asReversed()) c.undo()
    }

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>>? {
        val out = ArrayList<Pair<Page, CanvasItem>>()
        for (c in commands) out.addAll(c.touched(locate) ?: return null)
        return out
    }

    override fun touchedMarkups(): List<Pair<Page, TextMarkup>> = commands.flatMap { it.touchedMarkups() }

    override fun added(): List<CanvasItem> = commands.flatMap { it.added() }

    override fun reshaped(): List<Page> = commands.flatMap { it.reshaped() }
}

class Regroup(private val items: List<CanvasItem>, private val group: Int?) : Command {
    private val before = items.map { it.group }

    override fun redo() {
        for (item in items) item.group = group
    }

    override fun undo() {
        items.forEachIndexed { i, item -> item.group = before[i] }
    }

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>> = emptyList()
}

class ReplaceImage(
    private val item: ImageItem,
    private val before: Pair<ImageData, Rect>,
    private val after: Pair<ImageData, Rect>,
) : Command {
    private val partBefore = item.part

    override fun redo() {
        item.image = after.first
        item.rect = after.second
        item.part = null
    }

    override fun undo() {
        item.image = before.first
        item.rect = before.second
        item.part = partBefore
    }

    override fun touched(locate: (CanvasItem) -> Page?) = pagedItems(listOf(item), locate)
}

class ReshapePages(
    private val pages: List<Page>,
    private val before: List<PageShape>,
    private val after: List<PageShape>,
) : Command {
    override fun redo() = pages.forEachIndexed { i, page -> after[i].restore(page) }
    override fun undo() = pages.forEachIndexed { i, page -> before[i].restore(page) }

    override fun touched(locate: (CanvasItem) -> Page?): List<Pair<Page, CanvasItem>> = emptyList()

    override fun reshaped(): List<Page> = pages
}

class DeletePage(
    private val document: Document,
    private val page: Page,
    private val index: Int,
) : Command {
    private var marks = PageMarks.NONE

    override fun redo() {
        if (document.pages.containsRef(page)) marks = document.removePage(page)
    }

    override fun undo() {
        if (!document.pages.containsRef(page)) document.insertPage(page, index, marks)
    }
}

class MovePages(
    private val document: Document,
    private val before: List<Page>,
    private val after: List<Page>,
) : Command {
    override fun redo() = arrange(after)

    override fun undo() = arrange(before)

    private fun arrange(order: List<Page>) {
        val pages = document.pages
        val marks = document.bookmarks.mapNotNull { mark -> pages.getOrNull(mark.page)?.let { mark to it } }
        val breaks = document.flow.paragraphs.mapNotNull { para -> para.breakToPage?.let { pages.getOrNull(it) }?.let { para to it } }
        // Pages never override equals, so these sets compare by reference. A page this move never
        // knew stays in the note, after the rest.
        val present = HashSet(pages)
        val known = HashSet(order)
        val next = order.filter { it in present } + pages.filter { it !in known }
        pages.clear()
        pages.addAll(next)
        for ((mark, page) in marks) next.indexOf(page).takeIf { it >= 0 }?.let { mark.page = it }
        for ((para, page) in breaks) next.indexOf(page).takeIf { it >= 0 }?.let { para.breakToPage = it }
    }

    companion object {
        fun <T> order(pages: List<T>, moving: Collection<T>, gap: Int): List<T> {
            val carried = HashSet(moving)
            val stay = pages.filter { it !in carried }
            val at = pages.subList(0, gap.coerceIn(0, pages.size)).count { it !in carried }
            return stay.subList(0, at) + pages.filter { it in carried } + stay.subList(at, stay.size)
        }
    }
}

private fun pagedItems(
    items: List<CanvasItem>,
    locate: (CanvasItem) -> Page?,
): List<Pair<Page, CanvasItem>> = items.mapNotNull { item -> locate(item)?.let { it to item } }

private fun identitySetOf(items: List<CanvasItem>): Set<CanvasItem> = HashSet(items)

private fun <T> List<T>.containsRef(target: T): Boolean = any { it === target }

private fun <T> MutableList<T>.removeRef(target: T): Boolean {
    val i = indexOfFirst { it === target }
    if (i < 0) return false
    removeAt(i)
    return true
}

private fun <T> MutableList<T>.replaceWith(items: List<T>) {
    clear()
    addAll(items)
}
