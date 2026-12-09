package com.xnotes.ui

import android.content.Context
import android.net.Uri
import com.xnotes.core.pal.ImageCodec
import com.xnotes.platform.ImageDecoder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/** An image file streamed to disk off the main thread with its probed dimensions and EXIF turn. */
internal class StagedImage(
    val file: File,
    val width: Int,
    val height: Int,
    val turn: Int,
)

/**
 * Streams user-picked media and resource files onto disk off the main thread so large photos,
 * stickers, fonts, and themes never pass through a UI-thread `readBytes()` allocation.
 */
internal object MediaStaging {

    private const val BUFFER_BYTES = 64 * 1024
    const val MAX_THEME_BYTES = 4 * 1024 * 1024
    const val MAX_FONT_BYTES = 32 * 1024 * 1024

    fun stageImageFromUri(context: Context, uri: Uri, destDir: File, codec: ImageCodec): StagedImage? {
        val file = streamToTemp(context, uri, "img", destDir) ?: return null
        return probeAndKeep(file, codec)
    }

    fun stageImageFromFile(source: File, deleteSource: Boolean, destDir: File, codec: ImageCodec): StagedImage? {
        val dest = runCatching { File.createTempFile("img", null, destDir) }.getOrNull()
        if (dest == null) {
            if (deleteSource) source.delete()
            return null
        }
        val moved = try {
            if (deleteSource && source.renameTo(dest)) {
                true
            } else {
                source.inputStream().use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out, BUFFER_BYTES) }
                }
                true
            }
        } catch (_: Exception) {
            dest.delete()
            false
        } finally {
            if (deleteSource) source.delete()
        }
        if (!moved) return null
        return probeAndKeep(dest, codec)
    }

    fun stageStickerFromUri(context: Context, uri: Uri, stickerDir: File, codec: ImageCodec): File? {
        val file = streamToTemp(context, uri, "stamp-${System.currentTimeMillis()}-", stickerDir) ?: return null
        val size = codec.probeFile(file.path)
        if (size == null || size.width <= 0 || size.height <= 0) {
            file.delete()
            return null
        }
        return file
    }

    fun readBytesCapped(context: Context, uri: Uri, maxBytes: Int): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(BUFFER_BYTES)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private fun streamToTemp(context: Context, uri: Uri, prefix: String, destDir: File): File? {
        val file = runCatching { File.createTempFile(prefix, null, destDir) }.getOrNull() ?: return null
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { out -> input.copyTo(out, BUFFER_BYTES) }
                true
            } ?: false
        }.getOrDefault(false)
        if (!ok) {
            file.delete()
            return null
        }
        return file
    }

    private fun probeAndKeep(file: File, codec: ImageCodec): StagedImage? {
        val size = codec.probeFile(file.path)
        if (size == null || size.width <= 0 || size.height <= 0) {
            file.delete()
            return null
        }
        val turn = ImageDecoder.exifTurn(file.path)
        return StagedImage(file, size.width, size.height, turn)
    }
}
