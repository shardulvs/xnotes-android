package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.min

/** A page's top-right corner: a finger tap there bookmarks it, and a bookmarked page wears a ribbon there. All in viewport px. */
object BookmarkCorner {

    /** The tap target's side, in dp, before a small page shrinks it. */
    const val ZONE_DP = 48.0

    /** The ribbon's width and length, how far it sits in from the page's right edge and how deep its notch cuts, in dp. */
    const val RIBBON_W_DP = 14.0
    const val RIBBON_H_DP = 22.0
    const val RIBBON_INSET_DP = 16.0
    const val RIBBON_NOTCH_DP = 5.0

    /** Pages narrower than this on screen draw a smaller ribbon and take a smaller zone, in dp. */
    private const val FULL_PAGE_DP = 160.0

    private fun scale(page: Rect, dp: Double) = min(1.0, page.w / (FULL_PAGE_DP * dp))

    /** The square in [page]'s top-right corner that a tap toggles its bookmark from. */
    fun zone(page: Rect, dp: Double): Rect {
        val side = min(ZONE_DP * dp * scale(page, dp), page.h)
        return Rect(page.right - side, page.top, side, side)
    }

    /** The ribbon hanging from [page]'s top edge near its right corner, as a notched outline. */
    fun ribbon(page: Rect, dp: Double): List<Pt> {
        val k = dp * scale(page, dp)
        val right = page.right - RIBBON_INSET_DP * k
        val left = right - RIBBON_W_DP * k
        val bottom = page.top + RIBBON_H_DP * k
        return listOf(
            Pt(left, page.top),
            Pt(right, page.top),
            Pt(right, bottom),
            Pt((left + right) / 2.0, bottom - RIBBON_NOTCH_DP * k),
            Pt(left, bottom),
        )
    }
}
