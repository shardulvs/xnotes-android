package com.xnotes.platform

import android.app.Activity
import android.content.ClipDescription
import android.content.Context
import android.content.ContextWrapper
import android.view.DragEvent
import androidx.core.text.HtmlCompat
import com.xnotes.core.geometry.Pt
import com.xnotes.core.importing.DroppedContent
import com.xnotes.core.model.ImageData
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Receive content from another app without using the clipboard. */
object ExternalDrop {
    class Target(val imageDir: File, val insert: (List<DroppedContent>) -> Boolean)
    class Receiver(
        val accepts: (ClipDescription?) -> Boolean,
        val canDrop: (Pt) -> Boolean,
        val drop: (DragEvent, Pt) -> Boolean,
    )

    fun create(
        scope: CoroutineScope, context: Context,
        prepare: (Pt) -> Target?, onFailure: () -> Unit,
        acceptsDrop: (ClipDescription?) -> Boolean = ::accepts,
    ): Receiver = Receiver(acceptsDrop, { prepare(it) != null }) { event, at ->
        val target = prepare(at)
        val clip = event.clipData
        if (target == null || clip == null) false else {
            // URI grants must be requested during ACTION_DROP, before copying off-thread.
            val grant = runCatching { activity(context)?.requestDragAndDropPermissions(event) }.getOrNull()
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val content = mutableListOf<DroppedContent>()
                var inserted = false
                try {
                    withContext(Dispatchers.IO) {
                        for (i in 0 until minOf(clip.itemCount, 32)) {
                            val item = clip.getItemAt(i)
                            val image = item.uri?.takeIf { it.scheme == "content" }?.let { uri ->
                                readImage(context, uri, target.imageDir)
                            }
                            if (image != null) content.add(image)
                            else {
                                val text = item.text?.toString()
                                    ?: item.htmlText?.let { HtmlCompat.fromHtml(it, HtmlCompat.FROM_HTML_MODE_LEGACY).toString() }
                                    ?: item.uri?.takeIf { it.scheme == "http" || it.scheme == "https" }?.toString()
                                if (!text.isNullOrBlank() && text.length <= 64_000) content.add(DroppedContent.Text(text))
                            }
                        }
                    }
                    if (content.isNotEmpty()) inserted = target.insert(content)
                    if (!inserted) onFailure()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    onFailure()
                } finally {
                    grant?.release()
                    if (!inserted) content.filterIsInstance<DroppedContent.Image>().forEach { it.data.file.delete() }
                }
            }
            true
        }
    }

    private tailrec fun activity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> if (context.baseContext !== context) activity(context.baseContext) else null
        else -> null
    }

    fun accepts(description: ClipDescription?): Boolean = acceptsImages(description) ||
        description?.hasMimeType("text/plain") == true || description?.hasMimeType("text/html") == true

    fun acceptsImages(description: ClipDescription?): Boolean =
        description?.hasMimeType("image/*") == true || description?.hasMimeType("text/uri-list") == true

    private fun readImage(context: Context, uri: android.net.Uri, dir: File): DroppedContent.Image? {
        val resolver = context.contentResolver
        var file: File? = null
        return try {
            val type = resolver.getType(uri)
            if (type != null && !type.startsWith("image/")) return null
            val copied = File.createTempFile("drop", null, dir)
            file = copied
            resolver.openInputStream(uri)?.use { input ->
                copied.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 32L * 1024 * 1024)
                        output.write(buffer, 0, n)
                    }
                }
            } ?: return null
            val size = ImageDecoder.probeFile(copied.path) ?: return null
            if (size.width <= 0 || size.height <= 0) return null
            DroppedContent.Image(ImageData(copied, size.width, size.height), ImageDecoder.exifTurn(copied.path))
                .also { file = null }
        } catch (_: Exception) {
            null
        } finally {
            file?.delete()
        }
    }
}
