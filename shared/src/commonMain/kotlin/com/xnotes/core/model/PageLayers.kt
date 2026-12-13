package com.xnotes.core.model

object PageLayers {

    fun underText(items: List<CanvasItem>): Int {
        var n = 0
        while (n < items.size && (items[n] as? ShapeItem)?.isFill == true) n++
        return n
    }

    inline fun paint(items: List<CanvasItem>, text: () -> Unit, each: (CanvasItem) -> Unit) {
        val n = underText(items)
        for (i in 0 until n) each(items[i])
        text()
        for (i in n until items.size) each(items[i])
    }
}
