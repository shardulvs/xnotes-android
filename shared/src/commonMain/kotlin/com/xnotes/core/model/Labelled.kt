package com.xnotes.core.model

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect

interface Labelled : CanvasItem {

    var label: ShapeLabel?

    var labelHidden: Boolean

    val takesLabel: Boolean

    fun labelRect(): Rect?

    fun labelFrame(): Rect?

    fun labelToPage(p: Pt): Pt

    val labelTurn: Double

    fun labelContains(p: Pt): Boolean

    val labelSlides: Boolean

    fun slideLabel(p: Pt)

    val labelInk: Rgba
    val labelBackdrop: Rgba?
}
