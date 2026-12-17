package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

/** Fitting an image into an area the user swept out, keeping the image's shape. */
object ImageFit {

    /**
     * The largest [w] by [h] rect that fits inside [area] at the image's aspect ratio, pushed into
     * the corner of [area] nearest [anchor] (where the drag began), so the image starts where the
     * pen went down. Null when the area or the image has no size.
     */
    fun into(area: Rect, w: Double, h: Double, anchor: Pt): Rect? {
        if (area.w <= 0.0 || area.h <= 0.0 || w <= 0.0 || h <= 0.0) return null
        val scale = minOf(area.w / w, area.h / h)
        val fw = w * scale
        val fh = h * scale
        val x = if (anchor.x > area.centerX) area.right - fw else area.left
        val y = if (anchor.y > area.centerY) area.bottom - fh else area.top
        return Rect(x, y, fw, fh)
    }
}
