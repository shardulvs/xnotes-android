package com.xnotes.canvas

import com.xnotes.core.geometry.Affine
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.AudioItem
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.deepCopyAll
import com.xnotes.core.pal.TextMeasurer
import java.lang.ref.WeakReference

object ItemClipboard {

    class Clip(
        val items: List<CanvasItem>,
        val dpi: Int,
        home: Any,
        val cut: Boolean,
    ) {
        private val home = WeakReference(home)

        fun isFrom(doc: Any): Boolean = home.get() === doc
    }

    @Volatile
    var clip: Clip? = null

    fun copiesFor(c: Clip, dpi: Int, home: Boolean, measurer: TextMeasurer): List<CanvasItem> {
        val copies = c.items.deepCopyAll(measurer)
        val k = dpi.toDouble() / c.dpi
        if (k != 1.0) {
            val t = Affine.scaleAbout(Pt.ZERO, k, k)
            for (item in copies) item.applyTransform(t)
        }
        if (!home) {
            val rids = copies.filterIsInstance<AudioItem>().mapTo(HashSet()) { it.rid }
            for (item in copies) if (item.sync?.rid?.let { it !in rids } == true) item.sync = null
        }
        return copies
    }
}
