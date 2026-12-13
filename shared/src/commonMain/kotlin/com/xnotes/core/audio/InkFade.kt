package com.xnotes.core.audio

import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.SyncMark
import com.xnotes.core.pal.Renderer

class InkFade(val rid: Int, val playheadMs: Int) {

    fun fades(item: CanvasItem): Boolean = fadesSync(item.sync)

    fun fadesSync(mark: SyncMark?): Boolean {
        return mark != null && mark.rid == rid && mark.ms > playheadMs
    }

    companion object {
        const val ALPHA = 0.25

        inline fun paint(
            items: List<CanvasItem>,
            r: Renderer,
            fade: InkFade?,
            include: (CanvasItem) -> Boolean = { true },
            paint: (CanvasItem) -> Unit,
        ) {
            if (fade == null) {
                for (item in items) if (include(item)) paint(item)
                return
            }
            var i = 0
            while (i < items.size) {
                val item = items[i]
                if (!include(item)) {
                    i++
                    continue
                }
                if (!fade.fades(item)) {
                    paint(item)
                    i++
                    continue
                }
                var end = i + 1
                var bounds = item.paintBounds()
                while (end < items.size) {
                    val next = items[end]
                    if (include(next)) {
                        if (!fade.fades(next)) break
                        bounds = bounds.union(next.paintBounds())
                    }
                    end++
                }
                r.saveLayerAlpha(bounds, ALPHA)
                for (k in i until end) if (include(items[k])) paint(items[k])
                r.restore()
                i = end
            }
        }
    }
}
