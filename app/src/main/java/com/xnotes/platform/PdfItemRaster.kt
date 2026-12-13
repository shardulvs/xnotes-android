package com.xnotes.platform

import android.graphics.Bitmap
import android.graphics.Canvas
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ConnectorItem
import com.xnotes.core.model.ShapeItem
import com.xnotes.core.model.Stroke
import com.xnotes.core.pal.Renderer
import com.xnotes.core.tools.Tool
import kotlin.math.ceil

internal object PdfItemRaster {

    const val MAX_DIM = 4096

    private const val ITEM_SCALE = 2.0

    class Raster(val bmp: Bitmap, val rect: Rect)

    fun needsRaster(item: CanvasItem): Boolean = when (item) {
        // Translucent ink and the highlighter are transparency groups in the PDF, so only the glow stays a picture.
        is Stroke -> item.config.neon && item.tool != Tool.HIGHLIGHTER
        // A shape's fill and outline are single paths, so PDF transparency draws them as on screen.
        is ShapeItem -> item.neon
        is ConnectorItem -> item.neon
        else -> false // text boxes are real text and images are image XObjects, both from the renderer
    }

    fun item(item: CanvasItem, cover: Rect): Raster? {
        // A shape's label stays out of its picture: the exporter writes it on top as real text.
        return region(item.paintBounds(), cover) { r, _ ->
            when (item) {
                is ShapeItem -> item.paintBody(r)
                is ConnectorItem -> item.paintBody(r)
                else -> item.paint(r)
            }
        }
    }

    fun region(want: Rect, cover: Rect, paint: (Renderer, Rect) -> Unit): Raster? {
        val left = want.left.coerceAtLeast(cover.left)
        val top = want.top.coerceAtLeast(cover.top)
        val right = want.right.coerceAtMost(cover.right)
        val bottom = want.bottom.coerceAtMost(cover.bottom)
        val cw = right - left
        val ch = bottom - top
        if (cw <= 0.0 || ch <= 0.0) return null
        val w = ceil(cw * ITEM_SCALE).toInt().coerceIn(1, MAX_DIM)
        val h = ceil(ch * ITEM_SCALE).toInt().coerceIn(1, MAX_DIM)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) // starts fully transparent
        val canvas = Canvas(bmp)
        canvas.scale((w / cw).toFloat(), (h / ch).toFloat()) // content px → bitmap px
        canvas.translate(-left.toFloat(), -top.toFloat())
        val crop = Rect(left, top, cw, ch)
        paint(AndroidRenderer(canvas), crop)
        return Raster(bmp, crop)
    }

    fun releaseInkGeometry(items: List<CanvasItem>) {
        for (item in items) releaseInkGeometry(item)
    }

    fun releaseInkGeometry(item: CanvasItem) {
        if (item is Stroke) item.releaseGeometry()
    }
}
