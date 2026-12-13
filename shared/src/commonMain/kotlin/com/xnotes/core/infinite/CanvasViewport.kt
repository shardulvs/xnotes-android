package com.xnotes.core.infinite

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import kotlin.math.max
import kotlin.math.min

class CanvasViewport {

    var widthPx: Int = 0
    var heightPx: Int = 0

    var zoom: Double = 1.0
        set(value) {
            field = value.coerceIn(minZoom, maxZoom)
        }

    var scrollX: Double = 0.0

    var scrollY: Double = 0.0

    var minZoom: Double = MIN_ZOOM
    var maxZoom: Double = MAX_ZOOM

    var insetLeft: Double = 0.0
    var insetTop: Double = 0.0
    var insetRight: Double = 0.0
    var insetBottom: Double = 0.0
    private val clearW: Double get() = widthPx - insetLeft - insetRight
    private val clearH: Double get() = heightPx - insetTop - insetBottom

    fun clampZoom() {
        zoom = zoom
    }

    fun contentToViewport(p: Pt): Pt = Pt((p.x - scrollX) * zoom, (p.y - scrollY) * zoom)

    fun viewportToContent(p: Pt): Pt = Pt(p.x / zoom + scrollX, p.y / zoom + scrollY)

    fun contentToViewport(r: Rect): Rect =
        Rect((r.x - scrollX) * zoom, (r.y - scrollY) * zoom, r.w * zoom, r.h * zoom)

    fun viewportToContent(r: Rect): Rect =
        Rect(r.x / zoom + scrollX, r.y / zoom + scrollY, r.w / zoom, r.h / zoom)

    fun visibleContentRect(): Rect =
        Rect(scrollX, scrollY, widthPx / zoom, heightPx / zoom)

    fun cullRect(margin: Double = 0.0): Rect = visibleContentRect().outset(margin / zoom)

    val contentPxPerDevicePx: Double get() = 1.0 / zoom

    fun panByViewport(dx: Double, dy: Double) {
        scrollX -= dx / zoom
        scrollY -= dy / zoom
    }

    fun panByContent(dx: Double, dy: Double) {
        scrollX += dx
        scrollY += dy
    }

    fun zoomAround(vx: Double, vy: Double, target: Double): Double {
        val anchor = viewportToContent(Pt(vx, vy))
        zoom = target
        scrollX = anchor.x - vx / zoom
        scrollY = anchor.y - vy / zoom
        return zoom
    }

    fun zoomAroundCenter(target: Double): Double =
        zoomAround(insetLeft + clearW / 2.0, insetTop + clearH / 2.0, target)

    fun centerOn(cx: Double, cy: Double) {
        scrollX = cx - (insetLeft + clearW / 2.0) / zoom
        scrollY = cy - (insetTop + clearH / 2.0) / zoom
    }

    val centerContent: Pt
        get() = Pt(scrollX + (insetLeft + clearW / 2.0) / zoom, scrollY + (insetTop + clearH / 2.0) / zoom)

    fun fit(rect: Rect, padPx: Double = DEFAULT_FIT_PAD_PX) {
        if (widthPx <= 0 || heightPx <= 0) return
        val availW = max(1.0, clearW - 2 * padPx)
        val availH = max(1.0, clearH - 2 * padPx)
        if (rect.w > 0.0 && rect.h > 0.0) {
            zoom = min(availW / rect.w, availH / rect.h)
        } else if (rect.w > 0.0) {
            zoom = availW / rect.w
        } else if (rect.h > 0.0) {
            zoom = availH / rect.h
        }
        centerOn(rect.centerX, rect.centerY)
    }

    fun toWaypoint(name: String = ""): Waypoint =
        Waypoint(name, centerContent.x, centerContent.y, zoom)

    fun apply(w: Waypoint) {
        zoom = w.zoom
        centerOn(w.cx, w.cy)
    }

    companion object {
        const val MIN_ZOOM = 0.02

        const val MAX_ZOOM = 64.0

        const val DEFAULT_FIT_PAD_PX = 48.0
    }
}
