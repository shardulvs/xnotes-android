package com.xnotes.platform

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

object ShareFiles {

    fun png(context: Context, bmp: Bitmap, stem: String): File? = runCatching {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        File(dir, "$stem.png").also { file -> FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }.getOrNull()
}
