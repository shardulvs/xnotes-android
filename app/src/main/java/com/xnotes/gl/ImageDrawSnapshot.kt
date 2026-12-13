package com.xnotes.gl

import com.xnotes.core.geometry.Flip
import com.xnotes.core.geometry.Rect
import com.xnotes.core.model.ImageData
import com.xnotes.core.model.ImageItem

internal data class ImageDrawSnapshot(
    val source: ImageData,
    val rect: Rect,
    val orientation: Int,
    val angle: Double,
    val flip: Flip,
    val part: Rect?,
) {
    companion object {
        fun capture(item: ImageItem) = ImageDrawSnapshot(
            item.image, item.rect, item.orientation, item.angle, item.flip, item.part,
        )
    }
}
