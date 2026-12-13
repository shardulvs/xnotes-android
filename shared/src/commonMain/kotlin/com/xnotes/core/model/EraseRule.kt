package com.xnotes.core.model

import com.xnotes.core.shapes.ShapeKind

object EraseRule {

    fun touchesLine(item: CanvasItem, cx: Double, cy: Double, r: Double): Boolean = when (item) {
        is ShapeItem -> when {
            item.isFill -> false
            item.shape == ShapeKind.GLYPHS -> item.intersectsCircle(cx, cy, r)
            else -> item.outlineMeets(cx, cy, r)
        }
        is Stroke, is ConnectorItem -> item.intersectsCircle(cx, cy, r)
        else -> false
    }

    fun touchesFill(item: CanvasItem, cx: Double, cy: Double, r: Double): Boolean =
        item is ShapeItem && item.shape != ShapeKind.GLYPHS && item.fillMeets(cx, cy, r)

    fun whole(item: CanvasItem): Boolean = (item is ShapeItem && item.isFill) || item is TapeItem

    fun takes(item: CanvasItem, cx: Double, cy: Double, r: Double): Boolean = erasable(item) &&
        (touchesLine(item, cx, cy, r) || wholeTouched(item, cx, cy, r))

    private fun wholeTouched(item: CanvasItem, cx: Double, cy: Double, r: Double): Boolean = when (item) {
        is TapeItem -> item.intersectsCircle(cx, cy, r)
        is ShapeItem -> item.isFill && touchesFill(item, cx, cy, r)
        else -> false
    }

    fun takesFill(item: CanvasItem, cx: Double, cy: Double, r: Double): Boolean =
        item is ShapeItem && !item.isFill && erasable(item) && touchesFill(item, cx, cy, r) && !touchesLine(item, cx, cy, r)

    fun erasable(item: CanvasItem): Boolean = !item.locked && item !is ImageItem && item !is TextItem && item !is AudioItem
}
