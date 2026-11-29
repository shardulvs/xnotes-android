package com.xnotes.canvas

import com.xnotes.canvas.InteractionController.Companion.CAPTION_GAP
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.AddItem
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.history.EditText
import com.xnotes.core.history.EraseItems
import com.xnotes.core.history.TransformItems
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.FunctionSpec
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.MathOrigin
import com.xnotes.core.model.Page
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TableItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.shapes.ShapeKind
import com.xnotes.core.stroke.Sample
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig

/** Select just [item] on [pageIndex] (used right after inserting a table). */
fun InteractionController.selectSingle(pageIndex: Int, item: CanvasItem) = setSelection(listOf(Selected(pageIndex, item)))

/** The single selected table, or null. */
fun InteractionController.singleSelectedTable(): TableItem? = selection.singleOrNull()?.item as? TableItem

/** The single selected text box, or null (enables the Edit action). */
fun InteractionController.singleSelectedText(): TextItem? = selection.singleOrNull()?.item as? TextItem

/** The single selected item, or the image/shape of a selected captioned pair (backs the Add/Edit link action). */
fun InteractionController.singleSelectedItem(): CanvasItem? = selection.singleOrNull()?.item ?: captionedSelection()?.first?.item

/** Set or clear the single selected item's hyperlink. Not undoable (metadata, not geometry). */
fun InteractionController.setSelectedLink(url: String?) {
    val item = singleSelectedItem() ?: return
    item.link = url
    state.document.dirty = true
    onContentChanged()
    requestRender()
}

/** Retype the selected formula box's LaTeX as one undoable edit; false (unchanged) when it will not set. */
fun InteractionController.setSelectedMath(latex: String): Boolean {
    val item = singleSelectedText()?.takeIf { it.math } ?: return false
    val old = item.text
    item.text = latex
    if (item.mathBox() == null) {
        item.text = old
        return false
    }
    item.mathBox()?.let { item.width = it.width }
    val relearn = item.ocr?.let { origin -> onMathRelearn?.let { f -> { from: String, to: String -> f(origin, from, to) } } }
    history.push(EditText(item, old, latex, relearn))
    relearn?.invoke(old, latex)
    state.document.dirty = true
    selObb = selectionBox()
    onContentChanged()
    refreshSelectionMenu()
    requestRender()
    return true
}

private fun InteractionController.captionable(item: CanvasItem) = (item is ImageItem || item is ShapeItem) && !item.locked

/** A selected group of exactly one image or shape and one text box: the item and its caption. */
private fun InteractionController.captionedSelection(): Pair<Selected, TextItem>? {
    if (selection.size != 2) return null
    val (a, b) = selection
    if (a.pageIndex != b.pageIndex || a.item.group == null || a.item.group != b.item.group) return null
    val text = (a.item as? TextItem ?: b.item as? TextItem) ?: return null
    val main = if (text === a.item) b else a
    return if (captionable(main.item) && !text.locked) main to text else null
}

fun InteractionController.canCaptionSelection(): Boolean = selection.singleOrNull()?.item?.let(::captionable) == true || captionedSelection() != null

fun InteractionController.selectionHasCaption(): Boolean = captionedSelection() != null

/** Edit the selected item's caption, or open a centred draft under it that joins the item's group once typed. */
fun InteractionController.captionSelection() {
    captionedSelection()?.let { (sel, text) ->
        if (state.pageRects.getOrNull(sel.pageIndex) != null) startEditing(text, sel.pageIndex, isNew = false, at = null)
        return
    }
    if (!canCaptionSelection()) return
    val sel = selection.single()
    if (state.pageRects.getOrNull(sel.pageIndex) == null) return
    val b = sel.item.bounds()
    val w = b.w.coerceAtLeast(80.0)
    val d = boxDefaults
    val item = TextItem(Pt(b.center.x - w / 2.0, b.bottom + CAPTION_GAP), w, "", d.color, d.sizePt, d.face, textMeasurer)
    item.flow.paragraphs.first().align = com.xnotes.core.text.ParaAlign.CENTER
    item.reflow()
    startEditing(item, sel.pageIndex, isNew = true, at = null)
    editingCaptionOf = sel.item
}

/** The selected handwriting on one page for an async convert; [strokes] may include [shapes]' outlines. */
class InkSelection(val pageIndex: Int, val strokes: List<Stroke>, val bounds: Rect, val shapes: List<ShapeItem> = emptyList())

/** Selected ink strokes on the primary page, or null. A snapshot, so recognition can run off-thread. */
fun InteractionController.inkSelection(): InkSelection? {
    if (selection.isEmpty()) return null
    val pi = selection.first().pageIndex
    val strokes = selection.filter { it.pageIndex == pi }.mapNotNull { it.item as? Stroke }
    if (strokes.isEmpty()) return null
    val bounds = strokes.map { it.bounds() }.reduce { a, b -> a.union(b) }
    return InkSelection(pi, strokes, bounds)
}

/** [inkSelection] for maths. Selected shapes count too, and their outlines join the strokes as pen lines. */
fun InteractionController.mathInkSelection(): InkSelection? {
    val ink = inkSelection() ?: return null
    val shapes = selection.filter { it.pageIndex == ink.pageIndex }.mapNotNull { it.item as? ShapeItem }
    if (shapes.isEmpty()) return ink
    val outlines = shapes.flatMap { shape ->
        shape.paths().flatMap { path ->
            path.contours.map { c ->
                val pts = com.xnotes.core.vector.PathFlattener.flatten(c, 0.5).let { if (c.closed) it + c.start else it }
                Stroke(Tool.PEN, ToolConfig(), pts.map { Sample(it.x, it.y, 1.0) })
            }
        }
    }
    val bounds = shapes.map { it.bounds() }.fold(ink.bounds) { a, b -> a.union(b) }
    return InkSelection(ink.pageIndex, ink.strokes + outlines, bounds, shapes)
}

/** Replaces [sel]'s strokes with a text box of [text], as one undo step. Strokes gone since the snapshot are skipped. */
fun InteractionController.replaceInkWithText(sel: InkSelection, text: String) {
    val page = state.document.pages.getOrNull(sel.pageIndex) ?: return
    val strokes = sel.strokes.filter { s -> page.items.any { it === s } }
    if (strokes.isEmpty()) return
    val pageRight = state.footprint(page).right
    val maxW = (pageRight - sel.bounds.left - 8.0).coerceAtLeast(40.0)
    val width = sel.bounds.w.coerceIn(40.0, maxW)
    val box = TextItem(Pt(sel.bounds.left, sel.bounds.top), width, text, inkColor, boxDefaults.sizePt, boxDefaults.face, textMeasurer)
    swapInk(page, strokes, box)
}

/** Replace the selected handwriting with a formula box set about as tall as the writing was. */
/** The formula box made, selected, or null when the ink is gone. Shapes in [sel] go with the ink. */
fun InteractionController.replaceInkWithMath(sel: InkSelection, latex: String, origin: MathOrigin? = null): TextItem? {
    val page = state.document.pages.getOrNull(sel.pageIndex) ?: return null
    val strokes = (sel.strokes + sel.shapes).filter { s -> page.items.any { it === s } }
    if (strokes.none { it is Stroke }) return null
    val box = TextItem(Pt(sel.bounds.left, sel.bounds.top), sel.bounds.w, latex, inkColor, textPointSize, textFace, measurer = textMeasurer, math = true)
    box.ocr = origin
    box.mathBox()?.let { m ->
        if (m.height > 0.0) box.pointSize = (textPointSize * sel.bounds.h / m.height).coerceIn(textPointSize, textPointSize * 6.0)
    }
    box.mathBox()?.let { box.width = it.width }
    swapInk(page, strokes, box)
    selectSingle(sel.pageIndex, box)
    refreshSelectionMenu()
    return box
}

private fun InteractionController.swapInk(page: Page, strokes: List<CanvasItem>, box: TextItem) {
    val removals = strokes.map { page to (it as CanvasItem) }
    for (s in strokes) page.items.remove(s)
    page.items.add(box)
    history.push(CompositeCommand(listOf(EraseItems(removals), AddItem(page, box))))
    state.document.dirty = true
    clearSelection()
    state.invalidatePage(page)
    onContentChanged()
    requestRender()
}

/** Apply [mutate] to the single selected table as one undoable edit (add/remove line, etc.). */
fun InteractionController.editSelectedTable(mutate: (TableItem) -> Unit) {
    val t = singleSelectedTable() ?: return
    val before = t.snapshotGeometry()
    mutate(t)
    val after = t.snapshotGeometry()
    if (after == before) return
    history.push(TransformItems(listOf(t), listOf(before), listOf(after)))
    state.document.dirty = true
    selObb = selectionBox()
    onContentChanged()
    refreshSelectionMenu()
    requestRender()
}

fun InteractionController.singleSelectedFunction(): ShapeItem? =
    (selection.singleOrNull()?.item as? ShapeItem)?.takeIf { it.shape == ShapeKind.FUNCTION }

/** Replot the selected function curve as one undoable edit; false when [spec] cannot be drawn. */
fun InteractionController.setSelectedFunction(spec: FunctionSpec): Boolean {
    val fn = singleSelectedFunction() ?: return false
    val before = fn.snapshotGeometry()
    if (!fn.setFunction(spec)) return false
    history.push(TransformItems(listOf(fn), listOf(before), listOf(fn.snapshotGeometry())))
    state.document.dirty = true
    selObb = selectionBox()
    onContentChanged()
    refreshSelectionMenu()
    requestRender()
    return true
}
