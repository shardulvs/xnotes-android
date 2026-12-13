package com.xnotes.platform

import com.xnotes.core.pal.ImageCodec
import com.xnotes.core.pal.ImageSize

class AndroidImageCodec : ImageCodec {

    override fun probeFile(path: String): ImageSize? = ImageDecoder.probeFile(path)
}
