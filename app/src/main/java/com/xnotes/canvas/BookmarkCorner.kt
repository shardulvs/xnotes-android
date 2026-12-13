package com.xnotes.canvas

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.min

object BookmarkCorner {

    const val ZONE_DP = 48.0

    const val RIBBON_W_DP = 14.0
    const val RIBBON_H_DP = 22.0
    const val RIBBON_INSET_DP = 16.0
    const val RIBBON_NOTCH_DP = 5.0

    private const val FULL_PAGE_DP = 160.0

    private fun scale(page: Rect, dp: Double) = min(1.0, page.w / (FULL_PAGE_DP * dp))

    fun zone(page: Rect, dp: Double): Rect {
        val side = min(ZONE_DP * dp * scale(page, dp), page.h)
        return Rect(page.right - side, page.top, side, side)
    }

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
