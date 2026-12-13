package com.xnotes.core.util

import kotlin.math.abs

data class FileStamp(val size: Long, val modified: Long) {

    fun matches(now: FileStamp): Boolean = size == now.size && abs(modified - now.modified) < MTIME_WINDOW_MS

    companion object {
        const val MTIME_WINDOW_MS = 2_000L
    }
}
