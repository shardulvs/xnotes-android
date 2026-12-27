package com.xnotes.ui

import com.xnotes.core.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ImageInsertTest {

    private fun staged(w: Int, h: Int, turn: Int = 0) = StagedImage(File("img"), w, h, turn)

    @Test
    fun gridTilesEveryImageInsideTheAreaWithoutOverlap() {
        val images = List(7) { staged(400, 300) }
        val area = Rect(0.0, 0.0, 1240.0, 1754.0)
        val rects = imageGridRects(images, area, gap = 24.0, ImageInsertSize.FIT)
        assertEquals(images.size, rects.size)
        for (rect in rects) {
            assertTrue(rect.left >= area.left && rect.right <= area.right)
            assertTrue(rect.top >= area.top && rect.bottom <= area.bottom)
            assertEquals(400.0 / 300.0, rect.w / rect.h, 0.001)
        }
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            val a = rects[i]
            val b = rects[j]
            val overlap = a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
            assertTrue("rects $i and $j overlap", !overlap)
        }
        // Reading order: each row runs left to right, rows run top to bottom.
        assertTrue(rects[0].left < rects[1].left)
        assertTrue(rects[0].top < rects[3].top)
    }

    @Test
    fun originalSizeNeverGrowsPastThePixelsButFitFillsTheCell() {
        val small = listOf(staged(100, 50), staged(100, 50))
        val area = Rect(0.0, 0.0, 1000.0, 1000.0)
        val original = imageGridRects(small, area, gap = 10.0, ImageInsertSize.ORIGINAL)
        assertTrue(original.all { it.w == 100.0 && it.h == 50.0 })
        val fit = imageGridRects(small, area, gap = 10.0, ImageInsertSize.FIT)
        assertTrue(fit.all { it.w > 100.0 })
    }

    @Test
    fun aTurnedPhotoTilesAtItsShownShape() {
        val rects = imageGridRects(
            listOf(staged(300, 400, turn = 90), staged(300, 400, turn = 90)),
            Rect(0.0, 0.0, 1000.0, 1000.0),
            gap = 10.0,
            ImageInsertSize.FIT,
        )
        assertTrue(rects.all { it.w > it.h })
        assertEquals(400.0 / 300.0, rects[0].w / rects[0].h, 0.001)
    }

    @Test
    fun noImagesNoRects() {
        assertTrue(imageGridRects(emptyList(), Rect(0.0, 0.0, 100.0, 100.0), 10.0, ImageInsertSize.FIT).isEmpty())
    }
}
