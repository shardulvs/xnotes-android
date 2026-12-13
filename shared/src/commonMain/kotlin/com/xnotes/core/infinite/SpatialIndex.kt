package com.xnotes.core.infinite

import com.xnotes.core.util.identityMap
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import kotlin.math.ceil
import kotlin.math.floor

class SpatialIndex(val cellSize: Double = DEFAULT_CELL_SIZE) {

    private val cells = HashMap<Long, MutableList<CanvasItem>>()

    private val spans = identityMap<CanvasItem, IntArray>()

    private val oversized = ArrayList<CanvasItem>()

    val size: Int get() = spans.size + oversized.size

    fun isEmpty(): Boolean = size == 0

    fun clear() {
        cells.clear()
        spans.clear()
        oversized.clear()
    }

    fun insert(item: CanvasItem) {
        if (spans.containsKey(item) || containsOversized(item)) return
        val span = spanOf(item.paintBounds())
        if (span == null) {
            oversized.add(item)
            return
        }
        spans[item] = span
        forEachCell(span) { key -> cells.getOrPut(key) { ArrayList(4) }.add(item) }
    }

    fun remove(item: CanvasItem) {
        val span = spans.remove(item)
        if (span == null) {
            removeOversized(item)
            return
        }
        forEachCell(span) { key ->
            val bucket = cells[key] ?: return@forEachCell
            bucket.removeRef(item)
            if (bucket.isEmpty()) cells.remove(key)
        }
    }

    fun update(item: CanvasItem) {
        val old = spans[item]
        val new = spanOf(item.paintBounds())
        if (old != null && new != null && old.contentEquals(new)) return
        remove(item)
        insert(item)
    }

    fun queryRaw(rect: Rect, out: MutableList<CanvasItem>) {
        for (item in oversized) if (item.paintBounds().intersects(rect)) out.add(item)
        val span = cellRange(rect)
        for (cy in span[1]..span[3]) {
            for (cx in span[0]..span[2]) {
                val bucket = cells[key(cx, cy)] ?: continue
                for (item in bucket) if (item.paintBounds().intersects(rect)) out.add(item)
            }
        }
    }

    fun query(rect: Rect): List<CanvasItem> {
        val raw = ArrayList<CanvasItem>()
        queryRaw(rect, raw)
        if (raw.size < 2) return raw
        val seen = identityMap<CanvasItem, Unit>(raw.size * 2)
        val out = ArrayList<CanvasItem>(raw.size)
        for (item in raw) if (seen.put(item, Unit) == null) out.add(item)
        return out
    }

    private fun spanOf(r: Rect): IntArray? {
        if (!r.isFinite()) return null
        val s = cellRange(r)
        val w = s[2].toLong() - s[0] + 1
        val h = s[3].toLong() - s[1] + 1
        if (w > MAX_SPAN_CELLS || h > MAX_SPAN_CELLS) return null
        return s
    }

    private fun cellRange(r: Rect): IntArray = intArrayOf(
        cellIndex(r.left, floorMode = true),
        cellIndex(r.top, floorMode = true),
        cellIndex(r.right, floorMode = false),
        cellIndex(r.bottom, floorMode = false),
    )

    private fun cellIndex(v: Double, floorMode: Boolean): Int {
        if (v.isNaN()) return 0
        val q = v / cellSize
        val raw = if (floorMode) floor(q) else ceil(q) - 1.0
        return raw.coerceIn(MIN_CELL.toDouble(), MAX_CELL.toDouble()).toInt()
    }

    private inline fun forEachCell(span: IntArray, body: (Long) -> Unit) {
        for (cy in span[1]..span[3]) for (cx in span[0]..span[2]) body(key(cx, cy))
    }

    private fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)

    private fun containsOversized(item: CanvasItem): Boolean = oversized.any { it === item }

    private fun removeOversized(item: CanvasItem) {
        oversized.removeRef(item)
    }

    companion object {
        const val DEFAULT_CELL_SIZE = 512.0

        const val MAX_SPAN_CELLS = 64

        private const val MIN_CELL = Int.MIN_VALUE / 2
        private const val MAX_CELL = Int.MAX_VALUE / 2
    }
}

fun Rect.isFinite(): Boolean =
    x.isFinite() && y.isFinite() && w.isFinite() && h.isFinite()

internal fun <T> MutableList<T>.removeRef(target: T): Boolean {
    val i = indexOfFirst { it === target }
    if (i < 0) return false
    removeAt(i)
    return true
}
