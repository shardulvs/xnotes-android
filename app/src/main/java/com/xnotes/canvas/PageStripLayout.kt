package com.xnotes.canvas

import com.xnotes.core.geometry.Rect
import kotlin.math.min

/** Pure row grouping and page-strip geometry for [CanvasState], extracted for unit testing and readability. */
internal object PageStripLayout {

    data class Result(
        val rows: List<IntRange>,
        val pageRects: List<Rect>,
        val contentW: Double,
        val contentH: Double,
    )

    fun rowRanges(pageCount: Int, viewingMode: ViewingMode): List<IntRange> {
        if (pageCount == 0) return emptyList()
        return when (viewingMode) {
            ViewingMode.SINGLE -> (0 until pageCount).map { it..it }
            ViewingMode.DOUBLE -> (0 until pageCount step 2).map { it..min(it + 1, pageCount - 1) }
            ViewingMode.COVER -> buildList {
                add(0..0)
                var i = 1
                while (i < pageCount) {
                    add(i..min(i + 1, pageCount - 1))
                    i += 2
                }
            }
        }
    }

    fun rowOf(pageIndex: Int, pageCount: Int, viewingMode: ViewingMode): IntRange {
        val last = pageCount - 1
        val i = pageIndex.coerceIn(0, last)
        return when (viewingMode) {
            ViewingMode.SINGLE -> i..i
            ViewingMode.DOUBLE -> (i - i % 2).let { it..min(it + 1, last) }
            ViewingMode.COVER ->
                if (i == 0) 0..0 else (if (i % 2 == 1) i else i - 1).let { it..min(it + 1, last) }
        }
    }

    fun compute(
        pageCount: Int,
        viewingMode: ViewingMode,
        verticalScroll: Boolean,
        sideMargin: Double,
        vertMargin: Double,
        pageGap: Double,
        widthAt: (Int) -> Double,
        heightAt: (Int) -> Double,
    ): Result {
        if (pageCount == 0) {
            return Result(
                rows = emptyList(),
                pageRects = emptyList(),
                contentW = 2 * sideMargin,
                contentH = 2 * vertMargin,
            )
        }
        val widths = DoubleArray(pageCount) { widthAt(it) }
        val heights = DoubleArray(pageCount) { heightAt(it) }
        val rows = rowRanges(pageCount, viewingMode)
        val rowWidths = rows.map { r -> r.sumOf { widths[it] } + (r.last - r.first) * pageGap }
        val rowHeights = rows.map { r -> r.maxOf { heights[it] } }
        val rects = arrayOfNulls<Rect>(pageCount)
        val contentW: Double
        val contentH: Double
        if (verticalScroll) {
            val maxW = rowWidths.max()
            var y = vertMargin
            for ((ri, row) in rows.withIndex()) {
                var x = sideMargin + (maxW - rowWidths[ri]) / 2.0
                for (i in row) {
                    rects[i] = Rect(x, y + (rowHeights[ri] - heights[i]) / 2.0, widths[i], heights[i])
                    x += widths[i] + pageGap
                }
                y += rowHeights[ri] + pageGap
            }
            contentW = maxW + 2 * sideMargin
            contentH = (y - pageGap) + vertMargin
        } else {
            val maxH = rowHeights.max()
            var x = sideMargin
            for ((ri, row) in rows.withIndex()) {
                var rx = x
                for (i in row) {
                    rects[i] = Rect(rx, vertMargin + (rowHeights[ri] - heights[i]) / 2.0, widths[i], heights[i])
                    rx += widths[i] + pageGap
                }
                x += rowWidths[ri] + pageGap
            }
            contentW = (x - pageGap) + sideMargin
            contentH = maxH + 2 * vertMargin
        }
        return Result(
            rows = rows,
            pageRects = rects.map { it!! },
            contentW = contentW,
            contentH = contentH,
        )
    }
}
