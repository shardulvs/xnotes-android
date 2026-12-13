package com.xnotes.core.model

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.pal.Renderer

interface CanvasItem {
    var layerId: String?
        get() = null
        set(_) {}

    val kind: String

    val resizable: Boolean

    val mirrorable: Boolean get() = true

    var locked: Boolean

    var sync: SyncMark?
        get() = null
        set(_) {}

    var group: Int?
        get() = null
        set(_) {}

    val exported: Boolean get() = true

    fun paint(r: Renderer)

    fun bounds(): Rect

    fun paintBounds(): Rect = bounds()

    fun translate(dx: Double, dy: Double)

    fun contains(p: Pt): Boolean

    fun centroid(): Pt

    fun intersectsCircle(cx: Double, cy: Double, radius: Double): Boolean

    fun snapshotGeometry(): GeometrySnapshot

    fun restoreGeometry(snap: GeometrySnapshot)

    fun applyTransform(t: Affine)
}

sealed interface GeometrySnapshot

data object FixedGeometry : GeometrySnapshot

sealed interface GeoHandle

data class RectHandle(val rect: Rect) : GeoHandle
data class TextHandle(val pos: Pt, val width: Double, val autoWidth: Boolean = false) : GeoHandle
data class ShapeHandle(val start: Pt, val end: Pt) : GeoHandle

interface Resizable {
    fun geometry(): GeoHandle
    fun setGeometry(handle: GeoHandle)
}

fun List<CanvasItem>.forExport(): List<CanvasItem> = if (all { it.exported }) this else filter { it.exported }
