package com.xnotes.core.util

import com.xnotes.core.geometry.Rect

/** Where a picture lands on a fresh page: the placement [com.xnotes.ui.Editor.insertImageAt]
 *  uses for its centred case, kept platform-free so it can be tested. */
object ImagePlacement {
    /** The picture scaled to at most 60% of the page in each dimension (never enlarged),
     *  centred on the page. [turn] is the EXIF turn in degrees; a quarter turn swaps the
     *  picture's width and height before fitting. */
    fun centered(pageWidth: Double, pageHeight: Double, imageWidth: Int, imageHeight: Int, turn: Int = 0): Rect {
        val (iw, ih) = if (turn % 180 != 0) imageHeight.toDouble() to imageWidth.toDouble()
        else imageWidth.toDouble() to imageHeight.toDouble()
        val scale = minOf(1.0, pageWidth * 0.6 / iw, pageHeight * 0.6 / ih)
        val w = iw * scale
        val h = ih * scale
        return Rect((pageWidth - w) / 2.0, (pageHeight - h) / 2.0, w, h)
    }
}
