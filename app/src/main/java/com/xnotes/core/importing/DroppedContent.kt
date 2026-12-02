package com.xnotes.core.importing

import com.xnotes.core.geometry.Pt
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.BoxDefaults
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.TextItem
import com.xnotes.core.pal.TextMeasurer
import com.xnotes.core.pal.FontSpec
import kotlin.math.sqrt

/** Content copied from another app; image files are owned by the note after insertion. */
sealed interface DroppedContent {
    data class Text(val value: String) : DroppedContent
    data class Image(val data: ImageData, val orientation: Int = 0) : DroppedContent
}

/** Shared placement for paged notes and infinite canvases, in their content coordinates. */
object DropPlacement {
    fun items(
        content: List<DroppedContent>, at: Pt, area: Rect, constrainToArea: Boolean,
        defaults: BoxDefaults, measurer: TextMeasurer,
    ): List<CanvasItem> = content.mapIndexedNotNull { index, entry ->
        val target = at + Pt(index * 24.0, index * 24.0)
        val item = when (entry) {
            is DroppedContent.Text -> {
                if (entry.value.isBlank()) return@mapIndexedNotNull null
                val font = FontSpec(defaults.sizePt, defaults.face)
                val lineHeight = measurer.lineHeight(font)
                // Aim for a readable block, widening longer passages to the available view.
                // Advances measure all words without repeatedly laying out a long paragraph.
                val advance = measurer.advances(entry.value, font).sum()
                val preferred = maxOf(lineHeight * 12, sqrt(advance * lineHeight * 1.6))
                val width = minOf(preferred, area.w * 0.7).coerceAtLeast(1.0)
                TextItem(target, width, text = entry.value,
                    rgba = defaults.color, pointSize = defaults.sizePt, face = defaults.face, measurer = measurer)
                    .apply { box = defaults.box }
            }
            is DroppedContent.Image -> {
                val image = entry.data
                if (image.width <= 0 || image.height <= 0) return@mapIndexedNotNull null
                ImageItem.fitted(image, target, area.w * 0.6, area.h * 0.6, entry.orientation)
            }
        }
        if (constrainToArea) {
            val bounds = item.bounds()
            val x = bounds.x.coerceIn(area.left, (area.right - bounds.w).coerceAtLeast(area.left))
            val y = bounds.y.coerceIn(area.top, (area.bottom - bounds.h).coerceAtLeast(area.top))
            item.translate(x - bounds.x, y - bounds.y)
        }
        item
    }
}
