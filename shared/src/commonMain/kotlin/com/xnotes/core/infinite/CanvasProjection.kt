package com.xnotes.core.infinite

import kotlin.math.floor
import kotlin.math.hypot

object CanvasProjection {

    const val CHUNK_SIZE = 4096.0

    const val OFFSET_SCALE = 64.0

    const val MIN_HALF_WIDTH_PX = 0.5

    fun chunkIndex(v: Double): Double {
        if (!v.isFinite()) return 0.0
        return floor(v / CHUNK_SIZE).coerceIn(-32768.0, 32767.0)
    }

    fun localScroll(scroll: Double, camChunk: Double): Double = scroll - camChunk * CHUNK_SIZE

    fun devicePoint(v: Vertex, camera: Camera): Point {
        val world = worldPoint(v, camera)
        return Point(
            (world.x - localScroll(camera.scrollX, camera.camChunkX)) * camera.zoom,
            (world.y - localScroll(camera.scrollY, camera.camChunkY)) * camera.zoom,
        )
    }

    fun clipPoint(v: Vertex, camera: Camera): Point {
        val d = devicePoint(v, camera)
        return Point(
            d.x / camera.viewportW * 2.0 - 1.0,
            1.0 - d.y / camera.viewportH * 2.0,
        )
    }

    fun widthFade(v: Vertex, camera: Camera): Double {
        val reach = hypot(v.offsetX * camera.widthScale, v.offsetY * camera.widthScale) * camera.zoom
        if (reach <= 0.0 || reach >= MIN_HALF_WIDTH_PX) return 1.0
        return reach / MIN_HALF_WIDTH_PX
    }

    private fun worldPoint(v: Vertex, camera: Camera): Point {
        // The vertex sits its own offset out from the line's centre, so the centre is recoverable
        // and the width can be scaled without touching the buffer.
        val centreX = v.localX - v.offsetX
        val centreY = v.localY - v.offsetY
        var spineX = v.offsetX * camera.widthScale
        var spineY = v.offsetY * camera.widthScale

        // A dragged selection is mapped here rather than in the model. The centre goes straight
        // through the map. The spine cannot: the model scales every width by one scalar and lays it
        // across the mapped ribbon, so the shader recovers the ribbon's direction from the spine,
        // maps that, and re-lays the spine across it at the scaled length. For a turn this reduces
        // to turning the spine, and for the identity it changes nothing at all.
        var posX = (v.chunkX - camera.camChunkX) * CHUNK_SIZE + centreX
        var posY = (v.chunkY - camera.camChunkY) * CHUNK_SIZE + centreY
        val relX = posX - camera.pivotX
        val relY = posY - camera.pivotY
        posX = camera.pivotX + camera.linA * relX + camera.linC * relY
        posY = camera.pivotY + camera.linB * relX + camera.linD * relY
        val spineLen = hypot(spineX, spineY)
        if (spineLen > 0.0) {
            val mappedX = camera.linA * spineY - camera.linC * spineX
            val mappedY = camera.linB * spineY - camera.linD * spineX
            val acrossX = -mappedY
            val acrossY = mappedX
            val acrossLen = hypot(acrossX, acrossY)
            if (acrossLen > 0.0) {
                val out = spineLen * camera.linearScale / acrossLen
                spineX = acrossX * out
                spineY = acrossY * out
            }
        }

        val reach = hypot(spineX, spineY) * camera.zoom
        if (reach > 0.0 && reach < MIN_HALF_WIDTH_PX) {
            val push = MIN_HALF_WIDTH_PX / reach
            spineX *= push
            spineY *= push
        }
        return Point(
            posX + spineX + camera.translateX,
            posY + spineY + camera.translateY,
        )
    }

    data class Vertex(
        val chunkX: Double,
        val chunkY: Double,
        val localX: Double,
        val localY: Double,
        val offsetX: Double = 0.0,
        val offsetY: Double = 0.0,
    ) {
        companion object {
            fun of(x: Double, y: Double, offsetX: Double = 0.0, offsetY: Double = 0.0): Vertex {
                val cx = chunkIndex(x)
                val cy = chunkIndex(y)
                return Vertex(cx, cy, x - cx * CHUNK_SIZE, y - cy * CHUNK_SIZE, offsetX, offsetY)
            }
        }
    }

    data class Camera(
        val scrollX: Double,
        val scrollY: Double,
        val zoom: Double,
        val viewportW: Double,
        val viewportH: Double,
        val widthScale: Double = 1.0,
        val translateX: Double = 0.0,
        val translateY: Double = 0.0,
        val linA: Double = 1.0,
        val linB: Double = 0.0,
        val linC: Double = 0.0,
        val linD: Double = 1.0,
        val pivotX: Double = 0.0,
        val pivotY: Double = 0.0,
    ) {
        val camChunkX: Double get() = floor(scrollX / CHUNK_SIZE)
        val camChunkY: Double get() = floor(scrollY / CHUNK_SIZE)

        val linearScale: Double get() = kotlin.math.sqrt(kotlin.math.abs(linA * linD - linB * linC))
    }

    data class Point(val x: Double, val y: Double)
}
