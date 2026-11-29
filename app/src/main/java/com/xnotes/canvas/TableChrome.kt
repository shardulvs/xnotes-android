package com.xnotes.canvas

import com.xnotes.canvas.InteractionController.Companion.HANDLE_HIT
import com.xnotes.canvas.InteractionController.Companion.HANDLE_SIZE
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.history.TransformItems
import com.xnotes.core.model.GeometrySnapshot
import com.xnotes.core.model.TableItem
import com.xnotes.core.pal.Pen
import com.xnotes.core.pal.Renderer

internal class TableChromeState {
    // TABLE_LINE (dragging an interior row/column boundary of the selected table)
    var tableLineItem: TableItem? = null
    var tableLineBefore: GeometrySnapshot? = null
    var tableLineIsColumn = false
    var tableLineIndex = -1
    var tableLinePageIndex = -1

    // The columns and rows picked on the selected table's handle bars; null means all of them.
    var tableColPick: IntRange? = null
    var tableRowPick: IntRange? = null
    // TABLE_GRIP (dragging a bar end, resizing the picked range) and TABLE_PICK (dragging along a bar).
    var tableGripAtEnd = true
    var tablePickAnchor = -1
    var tablePickPrior: IntRange? = null
}

// --- TABLE_LINE (drag one interior row/column line by its tick on the handle bar) ---

internal fun InteractionController.extendTableLine(content: Pt) {
    val t = tableState.tableLineItem ?: return
    if (state.pageRects.getOrNull(tableState.tableLinePageIndex) == null) return
    val local = state.toPageSpace(tableState.tableLinePageIndex, content)
    if (tableState.tableLineIsColumn) t.moveColumnLine(tableState.tableLineIndex, local.x) else t.moveRowLine(tableState.tableLineIndex, local.y)
    requestRender()
}

internal fun InteractionController.endTableLine() {
    val t = tableState.tableLineItem
    val before = tableState.tableLineBefore
    if (t != null && before != null && t.snapshotGeometry() != before) {
        history.push(TransformItems(listOf(t), listOf(before), listOf(t.snapshotGeometry())))
        state.document.dirty = true
        onContentChanged()
    }
    tableState.tableLineItem = null
    tableState.tableLineBefore = null
    selObb = selectionBox()
    mode = PointerMode.IDLE
    refreshSelectionMenu()
    requestRender()
}

/** Page-local geometry of a selected table's handle bars: a bar above the columns and one left
 *  of the rows, each with grips at the ends of the picked range and a -/+ pair past its end. */
class TableChrome(
    val topBar: Rect, val leftBar: Rect,
    val barY: Double, val barX: Double,
    val colStart: Pt, val colEnd: Pt,
    val rowStart: Pt, val rowEnd: Pt,
    val colMinus: Rect, val colPlus: Rect,
    val rowMinus: Rect, val rowPlus: Rect,
)

internal fun InteractionController.colPick(t: TableItem): IntRange = tableState.tableColPick?.takeIf { it.first >= 0 && it.last < t.cols } ?: 0 until t.cols
internal fun InteractionController.rowPick(t: TableItem): IntRange = tableState.tableRowPick?.takeIf { it.first >= 0 && it.last < t.rows } ?: 0 until t.rows

internal fun InteractionController.tableChrome(t: TableItem): TableChrome {
    val gap = HANDLE_SIZE * 0.9 / state.zoom
    val hit = HANDLE_HIT / state.zoom
    val bs = HANDLE_SIZE * 1.1 / state.zoom
    fun sq(cx: Double, cy: Double) = Rect(cx - bs / 2, cy - bs / 2, bs, bs)
    val barY = t.rect.top - gap
    val barX = t.rect.left - gap
    val cols = colPick(t)
    val rows = rowPick(t)
    return TableChrome(
        topBar = Rect(t.rect.left, barY - hit / 2, t.rect.w, hit),
        leftBar = Rect(barX - hit / 2, t.rect.top, hit, t.rect.h),
        barY = barY, barX = barX,
        colStart = Pt(t.colX(cols.first), barY), colEnd = Pt(t.colX(cols.last + 1), barY),
        rowStart = Pt(barX, t.rowY(rows.first)), rowEnd = Pt(barX, t.rowY(rows.last + 1)),
        colMinus = sq(t.rect.right + gap + bs * 0.5, barY), colPlus = sq(t.rect.right + gap + bs * 1.7, barY),
        rowMinus = sq(barX, t.rect.bottom + gap + bs * 0.5), rowPlus = sq(barX, t.rect.bottom + gap + bs * 1.7),
    )
}

/** The selected table and [content] in its page space, or null when the selection isn't one table. */
internal fun InteractionController.tableAt(content: Pt): Pair<TableItem, Pt>? {
    val sel = selection.singleOrNull() ?: return null
    val t = sel.item as? TableItem ?: return null
    if (state.pageRects.getOrNull(sel.pageIndex) == null) return null
    return t to state.toPageSpace(sel.pageIndex, content)
}

/** True when [content] lands on the selected table's bars, grips or -/+ buttons. */
internal fun InteractionController.tableChromeHit(content: Pt): Boolean {
    val (t, local) = tableAt(content) ?: return false
    val c = tableChrome(t)
    val tol = HANDLE_HIT / state.zoom
    return c.topBar.outset(tol / 2).contains(local) || c.leftBar.outset(tol / 2).contains(local) ||
        listOf(c.colMinus, c.colPlus, c.rowMinus, c.rowPlus).any { it.contains(local) }
}

/** Handles a press on the selected table's buttons, grips or bars. Returns false on a miss, so the caller moves or reselects. */
internal fun InteractionController.beginTableChrome(content: Pt): Boolean {
    val (t, local) = tableAt(content) ?: return false
    val c = tableChrome(t)
    val tol = HANDLE_HIT / state.zoom
    when {
        c.colPlus.contains(local) -> {
            val at = tableState.tableColPick?.let { colPick(t).last + 1 } ?: t.cols
            editSelectedTable { it.insertColumn(at) }
            if (tableState.tableColPick != null) tableState.tableColPick = at..at
            return true
        }
        c.colMinus.contains(local) -> {
            val drop = tableState.tableColPick?.let { colPick(t) } ?: (t.cols - 1..t.cols - 1)
            editSelectedTable { it.removeColumns(drop) }
            tableState.tableColPick = null
            return true
        }
        c.rowPlus.contains(local) -> {
            val at = tableState.tableRowPick?.let { rowPick(t).last + 1 } ?: t.rows
            editSelectedTable { it.insertRow(at) }
            if (tableState.tableRowPick != null) tableState.tableRowPick = at..at
            return true
        }
        c.rowMinus.contains(local) -> {
            val drop = tableState.tableRowPick?.let { rowPick(t) } ?: (t.rows - 1..t.rows - 1)
            editSelectedTable { it.removeRows(drop) }
            tableState.tableRowPick = null
            return true
        }
    }
    val grips = listOf(c.colStart, c.colEnd, c.rowStart, c.rowEnd)
    val g = grips.indices.minByOrNull { grips[it].distanceTo(local) }
    if (g != null && grips[g].distanceTo(local) <= tol) {
        tableState.tableLineIsColumn = g < 2
        tableState.tableGripAtEnd = g % 2 == 1
        beginTableDrag(t, PointerMode.TABLE_GRIP)
        return true
    }
    val tickCol = if (c.topBar.contains(local)) t.columnLineNear(Pt(local.x, t.rect.top), tol / 2) else -1
    val tickRow = if (c.leftBar.contains(local)) t.rowLineNear(Pt(t.rect.left, local.y), tol / 2) else -1
    if (tickCol >= 0 || tickRow >= 0) {
        tableState.tableLineIsColumn = tickCol >= 0
        tableState.tableLineIndex = if (tableState.tableLineIsColumn) tickCol else tickRow
        beginTableDrag(t, PointerMode.TABLE_LINE)
        return true
    }
    if (c.topBar.contains(local) || c.leftBar.contains(local)) {
        tableState.tableLineIsColumn = c.topBar.contains(local)
        tableState.tablePickPrior = if (tableState.tableLineIsColumn) tableState.tableColPick else tableState.tableRowPick
        tableState.tablePickAnchor = if (tableState.tableLineIsColumn) columnAt(t, local.x) else rowAt(t, local.y)
        setTablePick(tableState.tablePickAnchor..tableState.tablePickAnchor)
        beginTableDrag(t, PointerMode.TABLE_PICK)
        return true
    }
    return false
}

internal fun InteractionController.beginTableDrag(t: TableItem, dragMode: PointerMode) {
    tableState.tableLineItem = t
    tableState.tableLinePageIndex = selection.single().pageIndex
    tableState.tableLineBefore = t.snapshotGeometry()
    mode = dragMode
    onSelectionMenu(null)
    requestRender()
}

internal fun InteractionController.columnAt(t: TableItem, x: Double): Int = (0 until t.cols).firstOrNull { x < t.colX(it + 1) } ?: (t.cols - 1)
internal fun InteractionController.rowAt(t: TableItem, y: Double): Int = (0 until t.rows).firstOrNull { y < t.rowY(it + 1) } ?: (t.rows - 1)

internal fun InteractionController.setTablePick(range: IntRange?) {
    if (tableState.tableLineIsColumn) tableState.tableColPick = range else tableState.tableRowPick = range
}

/** Drag a bar-end grip: the picked columns (or rows) share the new span, the rest keep their size. */
internal fun InteractionController.extendTableGrip(content: Pt) {
    val t = tableState.tableLineItem ?: return
    if (state.pageRects.getOrNull(tableState.tableLinePageIndex) == null) return
    val local = state.toPageSpace(tableState.tableLinePageIndex, content)
    if (tableState.tableLineIsColumn) {
        val r = colPick(t)
        t.resizeColumnRange(r.first, r.last, local.x, tableState.tableGripAtEnd)
    } else {
        val r = rowPick(t)
        t.resizeRowRange(r.first, r.last, local.y, tableState.tableGripAtEnd)
    }
    selObb = selectionBox()
    requestRender()
}

/** Drag along a bar: pick the columns (or rows) between the press and the pointer. */
internal fun InteractionController.extendTablePick(content: Pt) {
    val t = tableState.tableLineItem ?: return
    if (state.pageRects.getOrNull(tableState.tableLinePageIndex) == null) return
    val local = state.toPageSpace(tableState.tableLinePageIndex, content)
    val at = if (tableState.tableLineIsColumn) columnAt(t, local.x) else rowAt(t, local.y)
    setTablePick(minOf(at, tableState.tablePickAnchor)..maxOf(at, tableState.tablePickAnchor))
    requestRender()
}

/** A pick covering the whole side means all of it; tapping the lone picked segment again clears it. */
internal fun InteractionController.endTablePick() {
    val t = tableState.tableLineItem
    if (t != null) {
        val picked = if (tableState.tableLineIsColumn) tableState.tableColPick else tableState.tableRowPick
        val all = if (tableState.tableLineIsColumn) 0 until t.cols else 0 until t.rows
        if (picked == all || (picked == tableState.tablePickPrior && picked?.first == picked?.last)) setTablePick(null)
    }
    tableState.tableLineItem = null
    tableState.tableLineBefore = null
    mode = PointerMode.IDLE
    refreshSelectionMenu()
    requestRender()
}

/** Draw the selected table's handle bars (content space): each bar with a tick at every line,
 *  the picked range solid between its two grips, and the -/+ pair past the bar's end. */
internal fun InteractionController.drawTableChrome(r: Renderer) {
    val t = singleSelectedTable() ?: return
    val pi = selection.firstOrNull()?.pageIndex ?: return
    if (state.pageRects.getOrNull(pi) == null) return
    val c = tableChrome(t)
    val sel = state.selectionAccent(pi)
    val onSel = state.onSelectionAccent(pi)
    fun at(p: Pt): Pt = state.fromPageSpace(pi, p).let { Pt(it.x + moveOffset.x, it.y + moveOffset.y) }
    val tick = HANDLE_SIZE * 0.3 / state.zoom
    val grip = HANDLE_SIZE * 0.42 / state.zoom
    r.strokePolyline(listOf(at(Pt(t.rect.left, c.barY)), at(Pt(t.rect.right, c.barY))), Pen(sel.withAlpha(110), 4.0, cosmetic = true))
    r.strokePolyline(listOf(at(Pt(c.barX, t.rect.top)), at(Pt(c.barX, t.rect.bottom))), Pen(sel.withAlpha(110), 4.0, cosmetic = true))
    val tickPen = Pen(sel, 1.3, cosmetic = true)
    for (i in 0..t.cols) r.strokePolyline(listOf(at(Pt(t.colX(i), c.barY - tick)), at(Pt(t.colX(i), c.barY + tick))), tickPen)
    for (j in 0..t.rows) r.strokePolyline(listOf(at(Pt(c.barX - tick, t.rowY(j))), at(Pt(c.barX + tick, t.rowY(j)))), tickPen)
    // Interior ticks drag their line, so they get a knob like the grips, only smaller.
    for (i in 1 until t.cols) r.fillCircle(at(Pt(t.colX(i), c.barY)), grip * 0.85, sel)
    for (j in 1 until t.rows) r.fillCircle(at(Pt(c.barX, t.rowY(j))), grip * 0.85, sel)
    if (mode == PointerMode.TABLE_LINE && tableState.tableLineItem === t) {
        val guide = Pen(sel, 2.0, cosmetic = true)
        if (tableState.tableLineIsColumn) r.strokePolyline(listOf(at(Pt(t.colX(tableState.tableLineIndex), c.barY)), at(Pt(t.colX(tableState.tableLineIndex), t.rect.bottom))), guide)
        else r.strokePolyline(listOf(at(Pt(c.barX, t.rowY(tableState.tableLineIndex))), at(Pt(t.rect.right, t.rowY(tableState.tableLineIndex)))), guide)
    }
    r.strokePolyline(listOf(at(c.colStart), at(c.colEnd)), Pen(sel, 4.0, cosmetic = true))
    r.strokePolyline(listOf(at(c.rowStart), at(c.rowEnd)), Pen(sel, 4.0, cosmetic = true))
    for (p in listOf(c.colStart, c.colEnd, c.rowStart, c.rowEnd)) r.fillCircle(at(p), grip, sel)
    fun button(localRect: Rect, plus: Boolean) {
        val tl = at(localRect.topLeft)
        val box = Rect(tl.x, tl.y, localRect.w, localRect.h)
        r.fillRect(box, sel)
        val pad = box.w * 0.28
        val pen = Pen(onSel, 1.6, cosmetic = true)
        r.strokePolyline(listOf(Pt(box.left + pad, box.centerY), Pt(box.right - pad, box.centerY)), pen)
        if (plus) r.strokePolyline(listOf(Pt(box.centerX, box.top + pad), Pt(box.centerX, box.bottom - pad)), pen)
    }
    button(c.colMinus, false)
    button(c.colPlus, true)
    button(c.rowMinus, false)
    button(c.rowPlus, true)
}
