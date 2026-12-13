package com.xnotes.core.pal

import com.xnotes.core.model.Rgba

interface RasterSurface {
    val width: Int
    val height: Int

    val devicePixelRatio: Double

    fun fill(color: Rgba)

    fun renderer(): Renderer

    fun recycle() {}
}

interface SurfaceFactory {
    fun create(widthPx: Int, heightPx: Int, devicePixelRatio: Double = 1.0): RasterSurface
}
