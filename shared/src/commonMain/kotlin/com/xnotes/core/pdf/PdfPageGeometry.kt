package com.xnotes.core.pdf

import com.xnotes.core.geometry.Pt

class PdfPageGeometry(val a: Double, val b: Double, val c: Double, val d: Double, val e: Double, val f: Double) {

    fun toDisplay(x: Double, y: Double): Pt = Pt(a * x + c * y + e, b * x + d * y + f)

    fun toUser(x: Double, y: Double): Pt {
        val det = a * d - b * c
        val dx = x - e
        val dy = y - f
        return Pt((d * dx - c * dy) / det, (a * dy - b * dx) / det)
    }

    companion object {
        fun of(left: Double, bottom: Double, right: Double, top: Double, rotation: Int): PdfPageGeometry =
            when (((rotation % 360) + 360) % 360) {
                90 -> PdfPageGeometry(0.0, 1.0, 1.0, 0.0, -bottom, -left)
                180 -> PdfPageGeometry(-1.0, 0.0, 0.0, 1.0, right, -bottom)
                270 -> PdfPageGeometry(0.0, -1.0, -1.0, 0.0, top, right)
                else -> PdfPageGeometry(1.0, 0.0, 0.0, -1.0, -left, top)
            }

        fun flipped(height: Double): PdfPageGeometry = PdfPageGeometry(1.0, 0.0, 0.0, -1.0, 0.0, height)
    }
}
