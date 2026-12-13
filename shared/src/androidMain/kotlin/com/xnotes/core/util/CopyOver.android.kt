package com.xnotes.core.util

import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import okio.sink
import okio.source

fun copyOver(temp: File, bufferSize: Int, open: () -> OutputStream?): Boolean =
    copyOver(bufferSize, { FileInputStream(temp).source() }) { open()?.sink() }
