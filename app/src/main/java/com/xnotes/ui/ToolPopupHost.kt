package com.xnotes.ui

import com.xnotes.core.model.Rgba
import com.xnotes.core.tools.ShapeConfig
import com.xnotes.core.tools.Tool
import com.xnotes.core.tools.ToolConfig

interface SwatchHost {
    val hostToolbarColors: List<Rgba>
    val hostToolbarColorCount: Int
    val hostRecentColors: List<Rgba>

    fun recolorSwatch(index: Int, color: Rgba)

    fun rememberSwatchColor(index: Int)
}

val SwatchHost.shownSwatches: List<Rgba> get() = hostToolbarColors.take(hostToolbarColorCount)

interface ToolPopupHost : SwatchHost {
    fun toolConfig(tool: Tool): ToolConfig

    fun updateToolConfig(tool: Tool, config: ToolConfig)

    val hostShapeConfig: ShapeConfig

    fun updateShapeConfig(config: ShapeConfig)

    val hostActiveColorIndex: Int

    fun setSwatchColor(index: Int, color: Rgba)

    val hostHasPdf: Boolean get() = false

    val hostPaperColor: Rgba

    val hostZoom: Double

    fun setAllTapePeeled(peeled: Boolean)
}
