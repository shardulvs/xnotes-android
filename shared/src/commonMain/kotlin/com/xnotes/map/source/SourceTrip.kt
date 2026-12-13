package com.xnotes.map.source

import com.xnotes.map.NodeId
import kotlin.concurrent.atomics.AtomicReference

data class MapReturn(
    val canvasDocumentId: String,
    val canvasLocation: String,
    val node: NodeId,
    val viewX: Double,
    val viewY: Double,
    val zoom: Double,
)

sealed interface ReturnCheck {
    data class Go(val to: MapReturn) : ReturnCheck

    data object CanvasGone : ReturnCheck
}

class SourceTrip {
    private val bookmark = AtomicReference<MapReturn?>(null)
    val pending: MapReturn? get() = bookmark.load()

    fun leave(from: MapReturn): Unit = bookmark.store(from)

    fun forget(): Unit = bookmark.store(null)

    fun back(canvasIdAt: (String) -> String?): ReturnCheck? {
        val to = bookmark.exchange(null) ?: return null
        val id = runCatching { canvasIdAt(to.canvasLocation) }.getOrNull()
        return if (id == to.canvasDocumentId) ReturnCheck.Go(to) else ReturnCheck.CanvasGone
    }
}
