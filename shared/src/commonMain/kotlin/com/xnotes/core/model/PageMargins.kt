package com.xnotes.core.model

enum class PageEdge(val id: String) {
    LEFT("left"),
    RIGHT("right"),
    TOP("top"),
    BOTTOM("bottom"),
}

data class PageMargins(
    val left: Double? = null,
    val top: Double? = null,
    val right: Double? = null,
    val bottom: Double? = null,
    val color: Rgba? = null,
) {
    val isEmpty: Boolean
        get() = left == null && top == null && right == null && bottom == null && color == null

    fun edge(e: PageEdge): Double? = when (e) {
        PageEdge.LEFT -> left
        PageEdge.RIGHT -> right
        PageEdge.TOP -> top
        PageEdge.BOTTOM -> bottom
    }

    fun withEdge(e: PageEdge, fraction: Double?): PageMargins {
        val f = fraction?.coerceIn(0.0, MAX)
        return when (e) {
            PageEdge.LEFT -> copy(left = f)
            PageEdge.RIGHT -> copy(right = f)
            PageEdge.TOP -> copy(top = f)
            PageEdge.BOTTOM -> copy(bottom = f)
        }
    }

    companion object {
        const val MAX = 1.0
    }
}

data class PageInsets(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {
    val isZero: Boolean get() = left == 0.0 && top == 0.0 && right == 0.0 && bottom == 0.0

    companion object {
        val NONE = PageInsets(0.0, 0.0, 0.0, 0.0)
    }
}

// Mirrors the [PageStyle] hierarchy so the canvas, the thumbnails and PDF export all resolve
// against the document actually being drawn (not necessarily the open one).

fun Page.resolvedMargins(doc: Document): PageMargins {
    val d = doc.margins
    return PageMargins(
        left = margins.left ?: d.left,
        top = margins.top ?: d.top,
        right = margins.right ?: d.right,
        bottom = margins.bottom ?: d.bottom,
        color = margins.color ?: d.color,
    )
}

fun Page.insets(doc: Document): PageInsets {
    if (margins.isEmpty && doc.margins.isEmpty) return PageInsets.NONE
    val m = resolvedMargins(doc)
    fun f(v: Double?, of: Double) = (v ?: 0.0).coerceIn(0.0, PageMargins.MAX) * of
    val w = sourceWidth
    val h = sourceHeight
    return PageInsets(f(m.left, w), f(m.top, h), f(m.right, w), f(m.bottom, h))
}
