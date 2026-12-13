package com.xnotes.core.model

import kotlin.concurrent.Volatile

class Page(
    var width: Double,
    var height: Double,
    items: MutableList<CanvasItem> = mutableListOf(),
    var pdfPage: Int? = null,
    var style: PageStyle = PageStyle(),
    var margins: PageMargins = PageMargins(),
    @Volatile var markups: List<TextMarkup> = emptyList(),
    var pdfTurn: Int = 0,
    @Volatile var rooms: List<Room> = emptyList(),
) {
    @Volatile internal var referenceBinding=PageReferenceBinding(ReferenceIdentity(),null)
    val referenceIdentity:ReferenceIdentity get()=referenceBinding.identity
    var savedLayerIds: Map<CanvasItem, String?>? = null
        internal set
    fun layerIdForWrite(item: CanvasItem): String? = savedLayerIds?.get(item) ?: item.layerId
    val layers = DrawingLayers()
    val items: MutableList<CanvasItem> = LayerItems(layers, items)
    val visibleItems: List<CanvasItem> get() = layers.ordered(items)
    val editableItems: List<CanvasItem> get() = items.filter(layers::editable)
    val uid: Long = nextUid()

    var cover: Boolean = false

    val pdfKey: Int? get() = pdfPage?.let { PdfKey.of(it, pdfTurn) }

    companion object {
        private val uidCounter = kotlin.concurrent.atomics.AtomicLong(0L)
        private fun nextUid(): Long = uidCounter.addAndFetch(1L)

        fun blank(size: PageSize, orientation: Orientation, dpi: Int): Page {
            val (w, h) = size.pixels(orientation, dpi)
            return Page(w, h)
        }
    }
}

object PdfKey {
    private const val TURN_SHIFT = 28
    private const val INDEX_MASK = (1 shl TURN_SHIFT) - 1

    fun of(index: Int, turn: Int): Int = (index and INDEX_MASK) or (PageTurn.normalize(turn) shl TURN_SHIFT)

    fun index(key: Int): Int = key and INDEX_MASK

    fun turn(key: Int): Int = (key ushr TURN_SHIFT) and 3
}
