package com.xnotes.explorer

import com.xnotes.core.model.Rgba

interface ExplorerEntry {
    val name: String
    val isDir: Boolean
    val size: Long
    val modified: Long
    val created: Long
    val color: Rgba?
}
