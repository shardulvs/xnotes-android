package com.xnotes.core.pal

data class ImageSize(val width: Int, val height: Int)

interface ImageCodec {
    fun probeFile(path: String): ImageSize?
}
